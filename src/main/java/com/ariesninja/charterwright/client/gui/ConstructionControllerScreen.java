package com.ariesninja.charterwright.client.gui;

import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.client.ClientZoneStateCache;
import com.ariesninja.charterwright.engine.ServerHealthMonitor;
import com.ariesninja.charterwright.menu.ConstructionControllerMenu;
import com.ariesninja.charterwright.network.CivicGuiActionPayload;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload.StructureSummary;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload.ZoneSummary;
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
 * MenuProvider client GUI for {@code charterwright:construction_controller}:
 * displays Civic Core pairing & 144x144x144 cube bounds, Server Load badge, Show Zone Bounds toggle,
 * and a scrollable list of all zone structures with Cancel / two-step Deconstruct actions.
 */
public class ConstructionControllerScreen extends AbstractContainerScreen<ConstructionControllerMenu> {

    private static final int ROWS_PER_PAGE = 5;

    private int scrollOffset = 0;
    private int foundationDepth = Config.getMaxFoundationFillDepth();
    private UUID pendingConfirmId = null;

    private Button showBoundsButton;
    private Button repairButton;
    private Button depthMinusButton;
    private Button depthPlusButton;
    private Button prevPageButton;
    private Button nextPageButton;
    private final List<Button> rowActionButtons = new ArrayList<>();

    public ConstructionControllerScreen(ConstructionControllerMenu menu, Inventory inv, Component title) {
        super(menu, inv, Component.literal("Construction Controller"));
        this.imageWidth = 344;
        this.imageHeight = 236;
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
                .bounds(left + 12, top + 52, 134, 18)
                .build());

        addRenderableWidget(Button.builder(
                        Component.literal("Refresh"),
                        btn -> PacketDistributor.sendToServer(new CivicGuiActionPayload(
                                CivicGuiActionPayload.Action.REFRESH, menu.getBlockPos(),
                                CivicGuiActionPayload.EMPTY_UUID, "", false)))
                .bounds(left + 152, top + 52, 62, 18)
                .build());

        this.repairButton = addRenderableWidget(Button.builder(
                        Component.literal("Repair (0)"),
                        btn -> onRepairZone())
                .bounds(left + 218, top + 52, 64, 18)
                .build());

        this.prevPageButton = addRenderableWidget(Button.builder(Component.literal("<"), btn -> {
                    if (scrollOffset > 0) {
                        scrollOffset--;
                        refreshRowButtons();
                    }
                })
                .bounds(left + imageWidth - 58, top + 52, 20, 18)
                .build());

        this.nextPageButton = addRenderableWidget(Button.builder(Component.literal(">"), btn -> {
                    scrollOffset++;
                    refreshRowButtons();
                })
                .bounds(left + imageWidth - 34, top + 52, 20, 18)
                .build());

        this.rowActionButtons.clear();
        for (int i = 0; i < ROWS_PER_PAGE; i++) {
            final int row = i;
            Button actionBtn = addRenderableWidget(Button.builder(Component.literal("Action"), btn -> onRowAction(row))
                    .bounds(left + imageWidth - 94, top + 82 + i * 26, 80, 18)
                    .build());
            this.rowActionButtons.add(actionBtn);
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

        refreshRowButtons();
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

    private void onRepairZone() {
        Optional<ZoneSummary> zoneOpt = ClientZoneStateCache.findZoneByAnchor(menu.getBlockPos())
                .or(() -> ClientZoneStateCache.findZoneAt(menu.getBlockPos()));
        if (zoneOpt.isEmpty() || zoneOpt.get().pendingRepairBlocks() <= 0
                || zoneOpt.get().raidStatus().isOngoing()) {
            return;
        }
        ZoneSummary z = zoneOpt.get();
        PacketDistributor.sendToServer(new CivicGuiActionPayload(
                CivicGuiActionPayload.Action.REPAIR_SETTLEMENT,
                menu.getBlockPos(),
                z.zoneId(),
                "",
                true
        ));
    }

    private Component boundsToggleLabel() {
        return Component.literal("Show Zone Bounds: " + (ClientZoneStateCache.isShowZoneBounds() ? "ON" : "OFF"));
    }

    private List<StructureSummary> currentStructures() {
        Optional<ZoneSummary> zoneOpt = ClientZoneStateCache.findZoneByAnchor(menu.getBlockPos())
                .or(() -> ClientZoneStateCache.findZoneAt(menu.getBlockPos()));
        return zoneOpt.map(ZoneSummary::structures).orElse(List.of());
    }

    private void onRowAction(int rowIndex) {
        List<StructureSummary> list = currentStructures();
        int idx = scrollOffset * ROWS_PER_PAGE + rowIndex;
        if (idx < 0 || idx >= list.size()) {
            return;
        }
        StructureSummary st = list.get(idx);
        if (st.status().isInProgress()) {
            this.pendingConfirmId = null;
            PacketDistributor.sendToServer(new CivicGuiActionPayload(
                    CivicGuiActionPayload.Action.CANCEL_STRUCTURE,
                    menu.getBlockPos(),
                    st.structureId(),
                    "",
                    true
            ));
        } else {
            if (!st.structureId().equals(this.pendingConfirmId)) {
                this.pendingConfirmId = st.structureId();
                refreshRowButtons();
                return;
            }
            this.pendingConfirmId = null;
            PacketDistributor.sendToServer(new CivicGuiActionPayload(
                    CivicGuiActionPayload.Action.DECONSTRUCT_STRUCTURE,
                    menu.getBlockPos(),
                    st.structureId(),
                    "",
                    true
            ));
        }
    }

    private void refreshRowButtons() {
        if (this.showBoundsButton != null) {
            this.showBoundsButton.setMessage(boundsToggleLabel());
        }
        if (this.repairButton != null) {
            Optional<ZoneSummary> zoneOpt = ClientZoneStateCache.findZoneByAnchor(menu.getBlockPos())
                    .or(() -> ClientZoneStateCache.findZoneAt(menu.getBlockPos()));
            int dmg = zoneOpt.map(ZoneSummary::pendingRepairBlocks).orElse(0);
            boolean ongoing = zoneOpt.map(z -> z.raidStatus().isOngoing()).orElse(false);
            this.repairButton.active = dmg > 0 && !ongoing;
            this.repairButton.setMessage(Component.literal("Repair (" + dmg + ")"));
        }
        List<StructureSummary> list = currentStructures();
        int maxPage = Math.max(0, (int) Math.ceil(list.size() / (double) ROWS_PER_PAGE) - 1);
        this.scrollOffset = Math.max(0, Math.min(this.scrollOffset, maxPage));
        this.prevPageButton.active = this.scrollOffset > 0;
        this.nextPageButton.active = this.scrollOffset < maxPage;

        for (int i = 0; i < ROWS_PER_PAGE; i++) {
            int idx = scrollOffset * ROWS_PER_PAGE + i;
            Button btn = rowActionButtons.get(i);
            if (idx >= list.size()) {
                btn.visible = false;
                btn.active = false;
                continue;
            }
            StructureSummary st = list.get(idx);
            btn.visible = true;
            btn.active = st.status() != com.ariesninja.charterwright.zone.ZoneStructureStatus.CANCELLED
                    && st.status() != com.ariesninja.charterwright.zone.ZoneStructureStatus.DECONSTRUCTING;
            if (st.status().isInProgress()) {
                btn.setMessage(Component.literal("Cancel"));
            } else if (st.structureId().equals(pendingConfirmId)) {
                btn.setMessage(Component.literal("Confirm?"));
            } else {
                btn.setMessage(Component.literal("Deconstruct"));
            }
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
        guiGraphics.fill(left + 10, top + 76, left + imageWidth - 10, top + imageHeight - 28, 0x800A0D12);
    }

    @Override
    protected void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        // Rendered explicitly inside render() to avoid vanilla player inventory title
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
        guiGraphics.drawString(this.font, Component.literal(load.formatBadgeText()), left + 12, top + 24, badgeColor);

        Optional<ZoneSummary> zoneOpt = ClientZoneStateCache.findZoneByAnchor(menu.getBlockPos())
                .or(() -> ClientZoneStateCache.findZoneAt(menu.getBlockPos()));
        if (zoneOpt.isPresent()) {
            ZoneSummary z = zoneOpt.get();
            String status = z.paired()
                    ? String.format("Paired 144x144x144 Cube: X[%d..%d] Y[%d..%d] Z[%d..%d]",
                    z.cubeBounds().minX(), z.cubeBounds().maxX(),
                    z.cubeBounds().minY(), z.cubeBounds().maxY(),
                    z.cubeBounds().minZ(), z.cubeBounds().maxZ())
                    : "Unpaired (place touching Charter Stone to activate 144x144x144 cube)";
            guiGraphics.drawString(this.font, Component.literal(status), left + 12, top + 37,
                    z.paired() ? 0xFFA0E8B8 : 0xFFFFB070);
        } else {
            guiGraphics.drawString(this.font,
                    Component.literal("No Civic Core paired yet (place Charter Stone beside controller)"),
                    left + 12, top + 37, 0xFFFFB070);
        }

        List<StructureSummary> list = currentStructures();
        if (list.isEmpty()) {
            guiGraphics.drawString(this.font, Component.literal("No structures recorded in this zone yet."),
                    left + 18, top + 90, 0xFF98A4B4);
        } else {
            int start = scrollOffset * ROWS_PER_PAGE;
            int end = Math.min(list.size(), start + ROWS_PER_PAGE);
            for (int i = start; i < end; i++) {
                StructureSummary st = list.get(i);
                int rowY = top + 82 + (i - start) * 26;
                String line1 = st.displayName() + " [" + st.palette().displayName() + "]";
                String line2 = String.format("%s (%d%%) @ (%d, %d, %d)",
                        st.status().displayName(), st.progressPercent(),
                        st.bounds().minX(), st.bounds().minY(), st.bounds().minZ());
                guiGraphics.drawString(this.font, Component.literal(line1), left + 16, rowY, 0xFFFFFFFF);
                guiGraphics.drawString(this.font, Component.literal(line2), left + 16, rowY + 10, 0xFFA8B4C4);
            }
        }
        guiGraphics.drawString(this.font,
                Component.literal("Foundation Depth: " + currentFoundationDepth()),
                left + 35, top + imageHeight - 19, 0xFFD9E6F2);
        renderTooltip(guiGraphics, mouseX, mouseY);
    }
}
