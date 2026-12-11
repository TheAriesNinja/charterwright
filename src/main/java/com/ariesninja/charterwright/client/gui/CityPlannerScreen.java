package com.ariesninja.charterwright.client.gui;

import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.city.CityPreset;
import com.ariesninja.charterwright.client.ClientResourcePackPalettes;
import com.ariesninja.charterwright.client.ClientZoneStateCache;
import com.ariesninja.charterwright.engine.ServerHealthMonitor;
import com.ariesninja.charterwright.menu.CityPlannerMenu;
import com.ariesninja.charterwright.network.CivicGuiActionPayload;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload.CityProgressSummary;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload.StructureSummary;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload.ZoneSummary;
import com.ariesninja.charterwright.zone.ZoneStructureStatus;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * MenuProvider client GUI for the unified {@code charterwright:city_planner} block:
 * preset & 10-palette selection, Server Load risk badge, Generate City button, live stage/progress bar,
 * Show City Bounds wireframe toggle, per-building Deconstruct, and two-step Demolish City.
 */
public class CityPlannerScreen extends AbstractContainerScreen<CityPlannerMenu> {

    private static final int ROWS_PER_PAGE = 4;

    private CityPreset selectedPreset = CityPreset.MEDIEVAL_MARKET_TOWN;
    private RegionalPalette selectedPalette = RegionalPalette.DARK_OAK_STONE_BRICK;
    private int scrollOffset = 0;
    private int foundationDepth = Config.getMaxFoundationFillDepth();
    private boolean pendingHighRiskConfirm = false;
    private boolean pendingDemolishConfirm = false;
    private UUID pendingLotDeconstructId = null;

    private Button presetButton;
    private Button paletteButton;
    private Button generateButton;
    private Button demolishButton;
    private Button showBoundsButton;
    private Button depthMinusButton;
    private Button depthPlusButton;
    private Button prevPageButton;
    private Button nextPageButton;
    private final List<Button> lotButtons = new ArrayList<>();

    public CityPlannerScreen(CityPlannerMenu menu, Inventory inv, Component title) {
        super(menu, inv, Component.literal("City Planner"));
        this.imageWidth = 356;
        this.imageHeight = 252;
    }

    @Override
    protected void init() {
        super.init();
        int left = this.leftPos;
        int top = this.topPos;

        this.presetButton = addRenderableWidget(Button.builder(
                        Component.literal("Preset: " + selectedPreset.displayName()),
                        btn -> {
                            CityPreset[] all = CityPreset.values();
                            selectedPreset = all[(selectedPreset.ordinal() + 1) % all.length];
                            btn.setMessage(Component.literal("Preset: " + selectedPreset.displayName()));
                            PacketDistributor.sendToServer(new CivicGuiActionPayload(
                                    CivicGuiActionPayload.Action.CITY_SELECT_PRESET,
                                    menu.getBlockPos(),
                                    CivicGuiActionPayload.EMPTY_UUID,
                                    selectedPreset.name(),
                                    false
                            ));
                        })
                .bounds(left + 12, top + 36, 168, 18)
                .build());

        this.paletteButton = addRenderableWidget(Button.builder(
                        Component.literal("Palette: " + selectedPalette.displayName()),
                        btn -> {
                            selectedPalette = ClientResourcePackPalettes.nextPalette(selectedPalette);
                            btn.setMessage(Component.literal("Palette: " + selectedPalette.displayName()));
                            PacketDistributor.sendToServer(new CivicGuiActionPayload(
                                    CivicGuiActionPayload.Action.CITY_SELECT_PALETTE,
                                    menu.getBlockPos(),
                                    CivicGuiActionPayload.EMPTY_UUID,
                                    selectedPalette.name(),
                                    false
                            ));
                        })
                .bounds(left + 184, top + 36, 160, 18)
                .build());

        this.generateButton = addRenderableWidget(Button.builder(
                        Component.literal("Generate City"),
                        btn -> onGenerateClicked())
                .bounds(left + 12, top + 58, 108, 18)
                .build());

        this.demolishButton = addRenderableWidget(Button.builder(
                        Component.literal("Demolish City"),
                        btn -> onDemolishClicked())
                .bounds(left + 124, top + 58, 96, 18)
                .build());

        this.showBoundsButton = addRenderableWidget(Button.builder(
                        boundsToggleLabel(),
                        btn -> {
                            ClientZoneStateCache.toggleShowCityBounds();
                            btn.setMessage(boundsToggleLabel());
                        })
                .bounds(left + 224, top + 58, 120, 18)
                .build());

        this.prevPageButton = addRenderableWidget(Button.builder(Component.literal("<"), btn -> {
                    if (scrollOffset > 0) {
                        scrollOffset--;
                        refreshState();
                    }
                })
                .bounds(left + imageWidth - 52, top + 104, 18, 16)
                .build());

        this.nextPageButton = addRenderableWidget(Button.builder(Component.literal(">"), btn -> {
                    scrollOffset++;
                    refreshState();
                })
                .bounds(left + imageWidth - 30, top + 104, 18, 16)
                .build());

        this.lotButtons.clear();
        for (int i = 0; i < ROWS_PER_PAGE; i++) {
            final int row = i;
            this.lotButtons.add(addRenderableWidget(
                    Button.builder(Component.literal("Deconstruct"), btn -> onDeconstructLot(row))
                            .bounds(left + imageWidth - 94, top + 124 + i * 24, 80, 18)
                            .build()));
        }

        this.depthMinusButton = addRenderableWidget(Button.builder(Component.literal("-"), btn -> stepFoundationDepth(-1))
                .bounds(left + 12, top + imageHeight - 24, 18, 18)
                .build());

        this.depthPlusButton = addRenderableWidget(Button.builder(Component.literal("+"), btn -> stepFoundationDepth(1))
                .bounds(left + 150, top + imageHeight - 24, 18, 18)
                .build());

        addRenderableWidget(Button.builder(Component.literal("Close"), btn -> onClose())
                .bounds(left + imageWidth - 64, top + imageHeight - 24, 52, 18)
                .build());

        refreshState();
    }

    private void stepFoundationDepth(int dir) {
        int delta = dir * (Screen.hasShiftDown() ? 4 : 1);
        this.foundationDepth = Config.clampFoundationDepth(currentFoundationDepth() + delta);
        UUID zoneId = ClientZoneStateCache.findZoneByAnchor(menu.getBlockPos())
                .or(() -> ClientZoneStateCache.findZoneAt(menu.getBlockPos()))
                .map(ZoneSummary::zoneId)
                .orElse(CivicGuiActionPayload.EMPTY_UUID);
        PacketDistributor.sendToServer(new CivicGuiActionPayload(
                CivicGuiActionPayload.Action.SET_FOUNDATION_DEPTH,
                menu.getBlockPos(),
                zoneId,
                Integer.toString(this.foundationDepth),
                false
        ));
    }

    private int currentFoundationDepth() {
        return ClientZoneStateCache.findZoneByAnchor(menu.getBlockPos())
                .or(() -> ClientZoneStateCache.findZoneAt(menu.getBlockPos()))
                .map(ZoneSummary::maxFoundationDepth)
                .orElse(this.foundationDepth);
    }

    private Component boundsToggleLabel() {
        return Component.literal("Show City Bounds: " + (ClientZoneStateCache.isShowCityBounds() ? "ON" : "OFF"));
    }

    private void onGenerateClicked() {
        ServerHealthMonitor.ServerLoadSnapshot load = ClientZoneStateCache.getLoadSnapshot();
        if (load.level() == ServerHealthMonitor.ServerLoadLevel.HIGH_RISK && !pendingHighRiskConfirm) {
            pendingHighRiskConfirm = true;
            refreshState();
            return;
        }
        boolean confirmed = pendingHighRiskConfirm || load.level() != ServerHealthMonitor.ServerLoadLevel.HIGH_RISK;
        pendingHighRiskConfirm = false;
        PacketDistributor.sendToServer(new CivicGuiActionPayload(
                CivicGuiActionPayload.Action.CITY_GENERATE,
                menu.getBlockPos(),
                CivicGuiActionPayload.EMPTY_UUID,
                selectedPreset.name(),
                confirmed
        ));
    }

    private void onDemolishClicked() {
        if (!pendingDemolishConfirm) {
            pendingDemolishConfirm = true;
            refreshState();
            return;
        }
        pendingDemolishConfirm = false;
        PacketDistributor.sendToServer(new CivicGuiActionPayload(
                CivicGuiActionPayload.Action.CITY_DEMOLISH,
                menu.getBlockPos(),
                CivicGuiActionPayload.EMPTY_UUID,
                "",
                true
        ));
    }

    private void onDeconstructLot(int row) {
        List<StructureSummary> list = cityStructures();
        int idx = scrollOffset * ROWS_PER_PAGE + row;
        if (idx < 0 || idx >= list.size()) {
            return;
        }
        StructureSummary st = list.get(idx);
        if (!st.structureId().equals(pendingLotDeconstructId)) {
            pendingLotDeconstructId = st.structureId();
            refreshState();
            return;
        }
        pendingLotDeconstructId = null;
        PacketDistributor.sendToServer(new CivicGuiActionPayload(
                CivicGuiActionPayload.Action.DECONSTRUCT_STRUCTURE,
                menu.getBlockPos(),
                st.structureId(),
                "",
                true
        ));
    }

    private List<StructureSummary> cityStructures() {
        Optional<ZoneSummary> zone = ClientZoneStateCache.findZoneByAnchor(menu.getBlockPos())
                .or(() -> ClientZoneStateCache.findZoneAt(menu.getBlockPos()));
        return zone.map(ZoneSummary::structures).orElse(List.of());
    }

    private void refreshState() {
        if (this.showBoundsButton != null) {
            this.showBoundsButton.setMessage(boundsToggleLabel());
        }
        if (this.generateButton != null) {
            this.generateButton.setMessage(Component.literal(
                    pendingHighRiskConfirm ? "Confirm High Risk?" : "Generate City"));
        }
        if (this.demolishButton != null) {
            this.demolishButton.setMessage(Component.literal(
                    pendingDemolishConfirm ? "Confirm Demolish?" : "Demolish City"));
        }

        List<StructureSummary> list = cityStructures();
        int maxPage = Math.max(0, (int) Math.ceil(list.size() / (double) ROWS_PER_PAGE) - 1);
        scrollOffset = Math.max(0, Math.min(scrollOffset, maxPage));
        prevPageButton.active = scrollOffset > 0;
        nextPageButton.active = scrollOffset < maxPage;

        for (int i = 0; i < ROWS_PER_PAGE; i++) {
            int idx = scrollOffset * ROWS_PER_PAGE + i;
            Button btn = lotButtons.get(i);
            if (idx >= list.size()) {
                btn.visible = false;
                continue;
            }
            StructureSummary st = list.get(idx);
            btn.visible = true;
            btn.active = st.status() != ZoneStructureStatus.CANCELLED
                    && st.status() != ZoneStructureStatus.DECONSTRUCTING;
            btn.setMessage(Component.literal(
                    st.structureId().equals(pendingLotDeconstructId) ? "Confirm?" : "Deconstruct"));
        }
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        refreshState();
    }

    @Override
    protected void renderBg(GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY) {
        int left = this.leftPos;
        int top = this.topPos;
        guiGraphics.fill(left, top, left + imageWidth, top + imageHeight, 0xEA12161E);
        guiGraphics.renderOutline(left, top, imageWidth, imageHeight, 0xFF8C744A);
        guiGraphics.fill(left + 10, top + 120, left + imageWidth - 10, top + imageHeight - 28, 0x800A0D12);
    }

    @Override
    protected void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        super.render(guiGraphics, mouseX, mouseY, partialTick);
        int left = this.leftPos;
        int top = this.topPos;

        guiGraphics.drawString(this.font, this.title, left + 12, top + 10, 0xFFE8C872);

        ServerHealthMonitor.ServerLoadSnapshot load = ClientZoneStateCache.getLoadSnapshot();
        int badgeColor = switch (load.level()) {
            case LOW -> 0xFF70E088;
            case MODERATE -> 0xFFFFD060;
            case HIGH_RISK -> 0xFFFF6868;
        };
        guiGraphics.drawString(this.font, Component.literal(load.formatBadgeText()), left + 12, top + 22, badgeColor);

        // Live city progress readout + bar
        CityProgressSummary active = ClientZoneStateCache.getActiveCity();
        if (active != null) {
            String progressLine = String.format("Stage: %s | %.1f%% (%d/%d ops) | Lots: %d | Cap: %d Builders",
                    active.stage().displayName(), active.progressPercent(),
                    active.completedOps(), active.totalOps(), active.lotCount(), active.maxConcurrentBuilders());
            guiGraphics.drawString(this.font, Component.literal(progressLine), left + 12, top + 82, 0xFFA0E8B8);
            int barW = imageWidth - 24;
            guiGraphics.fill(left + 12, top + 93, left + 12 + barW, top + 99, 0xFF28303E);
            int fillW = (int) Math.round((barW * active.progressPercent()) / 100.0D);
            guiGraphics.fill(left + 12, top + 93, left + 12 + fillW, top + 99, 0xFF4CD97B);
        } else {
            String previewInfo = String.format("Plot: %dx%d | Districts: Square, Defense, Artisan, Residential | Walls: %s",
                    selectedPreset.defaultCityWidth(), selectedPreset.defaultCityWidth(),
                    selectedPreset.includePerimeterWall() ? "Yes" : "No");
            guiGraphics.drawString(this.font, Component.literal(previewInfo), left + 12, top + 84, 0xFFA8B4C4);
        }

        guiGraphics.drawString(this.font, Component.literal("Generated City Lots:"), left + 12, top + 107, 0xFFD9C08B);

        List<StructureSummary> list = cityStructures();
        if (list.isEmpty()) {
            guiGraphics.drawString(this.font,
                    Component.literal("Click Generate City to stage roads, lamps, landmarks & homes."),
                    left + 16, top + 134, 0xFF98A4B4);
        } else {
            int start = scrollOffset * ROWS_PER_PAGE;
            int end = Math.min(list.size(), start + ROWS_PER_PAGE);
            for (int i = start; i < end; i++) {
                StructureSummary st = list.get(i);
                int rowY = top + 125 + (i - start) * 24;
                String line = String.format("%s | %s (%d%%) [%s]",
                        st.displayName(), st.status().displayName(), st.progressPercent(), st.palette().displayName());
                guiGraphics.drawString(this.font, Component.literal(line), left + 16, rowY + 4, 0xFFFFFFFF);
            }
        }
        guiGraphics.drawString(this.font,
                Component.literal("Foundation Depth: " + currentFoundationDepth()),
                left + 35, top + imageHeight - 19, 0xFFD9E6F2);
        renderTooltip(guiGraphics, mouseX, mouseY);
    }
}
