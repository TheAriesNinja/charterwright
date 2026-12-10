package com.ariesninja.charterwright.client.gui;

import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.client.ClientZoneStateCache;
import com.ariesninja.charterwright.entity.CitizenProfession;
import com.ariesninja.charterwright.entity.GuardLoadout;
import com.ariesninja.charterwright.entity.LeaderGender;
import com.ariesninja.charterwright.entity.LeaderRank;
import com.ariesninja.charterwright.menu.CharterStoneMenu;
import com.ariesninja.charterwright.network.CivicGuiActionPayload;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload.ZoneSummary;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * MenuProvider client GUI for {@code charterwright:charter_stone}:
 * lists all Charter Stones in the dimension, provides an always-interactive 4-tier selector
 * ({@code Outpost}, {@code Hamlet}, {@code Village}, {@code Town}) for the selected settlement,
 * toggles zone bounds wireframe, configures leader titles, and supports remote two-step Destroy.
 */
public class CharterStoneScreen extends AbstractContainerScreen<CharterStoneMenu> {

    private static final int ROWS_PER_PAGE = 4;

    private int page = 0;
    @Nullable
    private UUID selectedZoneId = null;
    private LeaderRank selectedRank = LeaderRank.LORD;
    private LeaderGender selectedGender = LeaderGender.MALE;
    @Nullable
    private UUID pendingDestroyId = null;

    private final Map<SettlementTier, Button> tierButtons = new EnumMap<>(SettlementTier.class);
    private Button showBoundsButton;
    private Button rankSelectorButton;
    private Button genderToggleButton;
    private Button applyTitleButton;
    private Button prevPageButton;
    private Button nextPageButton;
    private final List<Button> selectButtons = new ArrayList<>();
    private final List<Button> destroyButtons = new ArrayList<>();

    public CharterStoneScreen(CharterStoneMenu menu, Inventory inv, Component title) {
        super(menu, inv, Component.literal("Charter Stone Directory"));
        this.imageWidth = 388;
        this.imageHeight = 252;
    }

    @Override
    protected void init() {
        super.init();
        int left = this.leftPos;
        int top = this.topPos;

        this.showBoundsButton = addRenderableWidget(Button.builder(
                        boundsToggleLabel(),
                        btn -> {
                            ClientZoneStateCache.toggleShowZoneBounds();
                            btn.setMessage(boundsToggleLabel());
                        })
                .bounds(left + 12, top + 24, 142, 18)
                .build());

        this.prevPageButton = addRenderableWidget(Button.builder(Component.literal("<"), btn -> {
                    if (page > 0) {
                        page--;
                        refreshRowButtons();
                    }
                })
                .bounds(left + imageWidth - 52, top + 24, 18, 18)
                .build());

        this.nextPageButton = addRenderableWidget(Button.builder(Component.literal(">"), btn -> {
                    page++;
                    refreshRowButtons();
                })
                .bounds(left + imageWidth - 30, top + 24, 18, 18)
                .build());

        // Explicit always-interactive 4-Tier Selector Bar
        this.tierButtons.clear();
        int[] tierWidths = {86, 84, 98, 84};
        int cursorX = left + 12;
        SettlementTier[] allTiers = SettlementTier.values();
        for (int i = 0; i < allTiers.length; i++) {
            SettlementTier tier = allTiers[i];
            int w = tierWidths[i];
            Button btn = addRenderableWidget(Button.builder(
                            tierButtonLabel(tier, false),
                            b -> onSelectTier(tier))
                    .bounds(cursorX, top + 62, w, 18)
                    .build());
            this.tierButtons.put(tier, btn);
            cursorX += w + 4;
        }

        this.selectButtons.clear();
        this.destroyButtons.clear();
        for (int i = 0; i < ROWS_PER_PAGE; i++) {
            final int row = i;
            int y = top + 92 + i * 28;
            this.selectButtons.add(addRenderableWidget(
                    Button.builder(Component.literal("Select"), btn -> onSelectRow(row))
                            .bounds(left + imageWidth - 134, y, 56, 18)
                            .build()));
            this.destroyButtons.add(addRenderableWidget(
                    Button.builder(Component.literal("Destroy"), btn -> onDestroyRow(row))
                            .bounds(left + imageWidth - 72, y, 58, 18)
                            .build()));
        }

        addRenderableWidget(Button.builder(Component.literal("Close"), btn -> onClose())
                .bounds(left + imageWidth - 64, top + imageHeight - 24, 52, 18)
                .build());

        this.rankSelectorButton = addRenderableWidget(Button.builder(rankButtonLabel(), btn -> {
                    LeaderRank[] ranks = LeaderRank.values();
                    selectedRank = ranks[(selectedRank.ordinal() + 1) % ranks.length];
                    btn.setMessage(rankButtonLabel());
                })
                .bounds(left + 12, top + imageHeight - 24, 146, 18)
                .build());

        this.genderToggleButton = addRenderableWidget(Button.builder(genderButtonLabel(), btn -> {
                    selectedGender = selectedGender.toggle();
                    btn.setMessage(genderButtonLabel());
                    this.rankSelectorButton.setMessage(rankButtonLabel());
                })
                .bounds(left + 162, top + imageHeight - 24, 58, 18)
                .build());

        this.applyTitleButton = addRenderableWidget(Button.builder(Component.literal("Set Title"), btn -> onApplyTitle())
                .bounds(left + 224, top + imageHeight - 24, 80, 18)
                .build());

        refreshRowButtons();
    }

    /**
     * Called immediately when {@code SyncCivicGuiStatePayload} updates {@link ClientZoneStateCache}
     * so open screens reflect new tier, zone bounds, leader rank, garrison, and citizen counts at once.
     */
    public void onServerStateSynced() {
        refreshRowButtons();
    }

    @Nullable
    private ZoneSummary resolveSelectedZone(List<ZoneSummary> zones) {
        if (zones.isEmpty()) {
            this.selectedZoneId = null;
            return null;
        }
        if (this.selectedZoneId != null) {
            for (ZoneSummary z : zones) {
                if (z.zoneId().equals(this.selectedZoneId)) {
                    return z;
                }
            }
        }
        BlockPos anchor = menu.getBlockPos();
        for (ZoneSummary z : zones) {
            if (anchor.equals(z.charterStonePos()) || z.contains(anchor)) {
                this.selectedZoneId = z.zoneId();
                return z;
            }
        }
        this.selectedZoneId = zones.getFirst().zoneId();
        return zones.getFirst();
    }

    private Component rankButtonLabel() {
        return Component.literal("Title: " + selectedRank.titleFor(selectedGender));
    }

    private Component genderButtonLabel() {
        return Component.literal(selectedGender == LeaderGender.FEMALE ? "Female" : "Male");
    }

    private static Component tierButtonLabel(SettlementTier tier, boolean active) {
        String text = String.format("%s (%dx%d)",
                tier.displayName(),
                tier.configuredBlockWidth(),
                tier.configuredBlockWidth());
        return Component.literal(text);
    }

    private Component boundsToggleLabel() {
        return Component.literal("Show Zone Bounds: " + (ClientZoneStateCache.isShowZoneBounds() ? "ON" : "OFF"));
    }

    private void onSelectTier(SettlementTier targetTier) {
        List<ZoneSummary> zones = ClientZoneStateCache.getZones();
        ZoneSummary selected = resolveSelectedZone(zones);
        if (selected == null || selected.tier() == targetTier) {
            return;
        }
        this.pendingDestroyId = null;
        PacketDistributor.sendToServer(new CivicGuiActionPayload(
                CivicGuiActionPayload.Action.UPGRADE_SETTLEMENT_TIER,
                selected.charterStonePos(),
                selected.zoneId(),
                targetTier.name(),
                true
        ));
    }

    private void onSelectRow(int row) {
        List<ZoneSummary> zones = ClientZoneStateCache.getZones();
        int idx = page * ROWS_PER_PAGE + row;
        if (idx < 0 || idx >= zones.size()) {
            return;
        }
        ZoneSummary zone = zones.get(idx);
        this.selectedZoneId = zone.zoneId();
        this.selectedRank = zone.leaderRank();
        this.selectedGender = zone.leaderGender();
        this.pendingDestroyId = null;
        refreshRowButtons();
    }

    private void onApplyTitle() {
        ZoneSummary target = resolveSelectedZone(ClientZoneStateCache.getZones());
        if (target == null) {
            return;
        }
        PacketDistributor.sendToServer(new CivicGuiActionPayload(
                CivicGuiActionPayload.Action.SET_LEADER_TITLE,
                target.charterStonePos(),
                target.zoneId(),
                selectedRank.name() + ":" + selectedGender.name(),
                true
        ));
    }

    private void onDestroyRow(int row) {
        List<ZoneSummary> zones = ClientZoneStateCache.getZones();
        int idx = page * ROWS_PER_PAGE + row;
        if (idx < 0 || idx >= zones.size()) {
            return;
        }
        ZoneSummary zone = zones.get(idx);
        if (!zone.zoneId().equals(pendingDestroyId)) {
            this.pendingDestroyId = zone.zoneId();
            refreshRowButtons();
            return;
        }
        this.pendingDestroyId = null;
        PacketDistributor.sendToServer(new CivicGuiActionPayload(
                CivicGuiActionPayload.Action.DESTROY_CHARTER_STONE,
                zone.charterStonePos(),
                zone.zoneId(),
                "",
                true
        ));
    }

    private void refreshRowButtons() {
        List<ZoneSummary> zones = ClientZoneStateCache.getZones();
        ZoneSummary selected = resolveSelectedZone(zones);

        for (SettlementTier tier : SettlementTier.values()) {
            Button tierBtn = this.tierButtons.get(tier);
            if (tierBtn != null) {
                boolean isCurrent = selected != null && selected.tier() == tier;
                tierBtn.setMessage(tierButtonLabel(tier, isCurrent));
                tierBtn.active = (selected != null && !isCurrent);
            }
        }

        if (this.showBoundsButton != null) {
            this.showBoundsButton.setMessage(boundsToggleLabel());
        }
        if (this.rankSelectorButton != null) {
            this.rankSelectorButton.setMessage(rankButtonLabel());
        }
        if (this.genderToggleButton != null) {
            this.genderToggleButton.setMessage(genderButtonLabel());
        }
        if (this.applyTitleButton != null) {
            this.applyTitleButton.active = selected != null;
        }

        int maxPage = Math.max(0, (int) Math.ceil(zones.size() / (double) ROWS_PER_PAGE) - 1);
        this.page = Math.max(0, Math.min(this.page, maxPage));
        if (this.prevPageButton != null) {
            this.prevPageButton.active = this.page > 0;
        }
        if (this.nextPageButton != null) {
            this.nextPageButton.active = this.page < maxPage;
        }

        for (int i = 0; i < ROWS_PER_PAGE; i++) {
            int idx = page * ROWS_PER_PAGE + i;
            Button sel = selectButtons.get(i);
            Button dst = destroyButtons.get(i);
            if (idx >= zones.size()) {
                sel.visible = false;
                dst.visible = false;
                continue;
            }
            ZoneSummary z = zones.get(idx);
            boolean isRowSelected = selected != null && z.zoneId().equals(selected.zoneId());
            sel.visible = true;
            sel.active = !isRowSelected;
            sel.setMessage(Component.literal(isRowSelected ? "Active" : "Select"));
            dst.visible = true;
            dst.active = true;
            dst.setMessage(Component.literal(z.zoneId().equals(pendingDestroyId) ? "Confirm?" : "Destroy"));
        }
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        refreshRowButtons();
    }

    @Override
    protected void renderBg(GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY) {
        int left = this.leftPos;
        int top = this.topPos;
        guiGraphics.fill(left, top, left + imageWidth, top + imageHeight, 0xEA12161E);
        guiGraphics.renderOutline(left, top, imageWidth, imageHeight, 0xFF8C744A);
        guiGraphics.fill(left + 10, top + 86, left + imageWidth - 10, top + imageHeight - 30, 0x800A0D12);
    }

    @Override
    protected void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        super.render(guiGraphics, mouseX, mouseY, partialTick);
        int left = this.leftPos;
        int top = this.topPos;

        guiGraphics.drawString(this.font, this.title, left + 12, top + 8, 0xFFE8C872);

        List<ZoneSummary> zones = ClientZoneStateCache.getZones();
        ZoneSummary selected = resolveSelectedZone(zones);
        if (selected != null) {
            int guards = GuardLoadout.garrisonTotal(selected.tier());
            int citizens = CitizenProfession.rosterFor(selected.tier(), selected.cityPlannerZone()).size();
            String selectedHeader = String.format("Selected: %s | %s (%dx%d) | %s | Guards:%d Citizens:%d",
                    selected.name(),
                    selected.tier().displayName(),
                    selected.tier().configuredBlockWidth(),
                    selected.tier().configuredBlockWidth(),
                    selected.leaderRank().titleFor(selected.leaderGender()),
                    guards,
                    citizens);
            guiGraphics.drawString(this.font, Component.literal(selectedHeader), left + 12, top + 48, 0xFFFFE082);

            Button activeTierBtn = this.tierButtons.get(selected.tier());
            if (activeTierBtn != null) {
                guiGraphics.renderOutline(
                        activeTierBtn.getX() - 1,
                        activeTierBtn.getY() - 1,
                        activeTierBtn.getWidth() + 2,
                        activeTierBtn.getHeight() + 2,
                        0xFFFFD54A
                );
            }
        } else {
            guiGraphics.drawString(this.font,
                    Component.literal("Select Tier: place a Charter Stone in this dimension to begin."),
                    left + 12, top + 48, 0xFF98A4B4);
        }

        if (zones.isEmpty()) {
            guiGraphics.drawString(this.font,
                    Component.literal("No active zones in this dimension. Place a Charter Stone!"),
                    left + 16, top + 98, 0xFF98A4B4);
        } else {
            BlockPos viewerPos = menu.getBlockPos();
            int start = page * ROWS_PER_PAGE;
            int end = Math.min(zones.size(), start + ROWS_PER_PAGE);
            for (int i = start; i < end; i++) {
                ZoneSummary z = zones.get(i);
                int rowY = top + 92 + (i - start) * 28;
                boolean isSelected = selected != null && z.zoneId().equals(selected.zoneId());
                if (isSelected) {
                    guiGraphics.fill(left + 12, rowY - 2, left + imageWidth - 138, rowY + 21, 0x40FFD54A);
                }
                int dist = (int) Math.round(Math.sqrt(z.charterStonePos().distSqr(viewerPos)));
                String line1 = z.name() + " [" + z.tier().displayName() + " | "
                        + z.leaderRank().titleFor(z.leaderGender()) + "]"
                        + (z.paired() ? " (144^3)" : "");
                String line2 = String.format("@ (%d, %d, %d) | Dist: %dm | Structures: %d",
                        z.charterStonePos().getX(), z.charterStonePos().getY(), z.charterStonePos().getZ(),
                        dist, z.structures().size());
                guiGraphics.drawString(this.font, Component.literal(line1), left + 14, rowY, isSelected ? 0xFFFFE57F : 0xFFFFFFFF);
                guiGraphics.drawString(this.font, Component.literal(line2), left + 14, rowY + 10, 0xFFA8B4C4);
            }
        }
        renderTooltip(guiGraphics, mouseX, mouseY);
    }
}
