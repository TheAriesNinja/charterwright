package com.ariesninja.charterwright.client.gui;

import com.ariesninja.charterwright.client.ClientPodiumRosterCache;
import com.ariesninja.charterwright.menu.InformationPodiumMenu;
import com.ariesninja.charterwright.network.PodiumActionPayload;
import com.ariesninja.charterwright.zone.InformationPodiumService;
import com.ariesninja.charterwright.zone.InformationPodiumService.CensusCategory;
import com.ariesninja.charterwright.zone.InformationPodiumService.CensusEntry;
import com.ariesninja.charterwright.zone.InformationPodiumService.PodiumFilterTab;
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
 * 2-Page interactive GUI for {@code charterwright:information_podium}:
 * Page 1 shows settlement census summary, 5 filter tabs (All / Workers / Guards / Residents / Low Morale),
 * and the paginated resident roster;
 * Page 2 shows full resident details with Refocus on Task/Plot and Recall to Home/Bed controls.
 */
public class InformationPodiumScreen extends AbstractContainerScreen<InformationPodiumMenu> {

    private static final int ROWS_PER_PAGE = 5;

    private PodiumFilterTab activeTab = PodiumFilterTab.ALL;
    private int scrollOffset = 0;
    @Nullable
    private UUID selectedEntityUuid = null;

    private final Map<PodiumFilterTab, Button> tabButtons = new EnumMap<>(PodiumFilterTab.class);
    private Button prevPageButton;
    private Button nextPageButton;
    private Button refreshButton;
    private final List<Button> inspectButtons = new ArrayList<>();

    private Button refocusButton;
    private Button recallButton;
    private Button backToRosterButton;

    public InformationPodiumScreen(InformationPodiumMenu menu, Inventory inv, Component title) {
        super(menu, inv, Component.literal("Civic Information Podium"));
        this.imageWidth = 376;
        this.imageHeight = 264;
    }

    @Override
    protected void init() {
        super.init();
        int left = this.leftPos;
        int top = this.topPos;

        this.tabButtons.clear();
        PodiumFilterTab[] tabs = PodiumFilterTab.values();
        int[] widths = {44, 64, 62, 74, 80};
        int cursorX = left + 12;
        for (int i = 0; i < tabs.length; i++) {
            PodiumFilterTab tab = tabs[i];
            Button btn = addRenderableWidget(Button.builder(
                            Component.literal(tab.displayName()),
                            b -> {
                                this.activeTab = tab;
                                this.scrollOffset = 0;
                                refreshWidgetState();
                            })
                    .bounds(cursorX, top + 40, widths[i], 18)
                    .build());
            this.tabButtons.put(tab, btn);
            cursorX += widths[i] + 4;
        }

        this.refreshButton = addRenderableWidget(Button.builder(
                        Component.literal("Refresh"),
                        btn -> sendAction(PodiumActionPayload.Action.REFRESH, PodiumActionPayload.EMPTY_UUID))
                .bounds(left + imageWidth - 74, top + 14, 62, 18)
                .build());

        this.prevPageButton = addRenderableWidget(Button.builder(Component.literal("<"), btn -> {
                    if (scrollOffset > 0) {
                        scrollOffset--;
                        refreshWidgetState();
                    }
                })
                .bounds(left + 12, top + imageHeight - 24, 22, 18)
                .build());

        this.nextPageButton = addRenderableWidget(Button.builder(Component.literal(">"), btn -> {
                    scrollOffset++;
                    refreshWidgetState();
                })
                .bounds(left + 38, top + imageHeight - 24, 22, 18)
                .build());

        this.inspectButtons.clear();
        for (int i = 0; i < ROWS_PER_PAGE; i++) {
            final int row = i;
            this.inspectButtons.add(addRenderableWidget(
                    Button.builder(Component.literal("Inspect"), btn -> onInspectRow(row))
                            .bounds(left + imageWidth - 76, top + 68 + i * 32, 62, 18)
                            .build()));
        }

        this.refocusButton = addRenderableWidget(Button.builder(
                        Component.literal("Refocus on Task / Plot"),
                        btn -> {
                            if (selectedEntityUuid != null) {
                                sendAction(PodiumActionPayload.Action.REFOCUS_TASK, selectedEntityUuid);
                            }
                        })
                .bounds(left + 14, top + 188, 162, 20)
                .build());

        this.recallButton = addRenderableWidget(Button.builder(
                        Component.literal("Recall to Home / Bed"),
                        btn -> {
                            if (selectedEntityUuid != null) {
                                sendAction(PodiumActionPayload.Action.RECALL_HOME, selectedEntityUuid);
                            }
                        })
                .bounds(left + 184, top + 188, 162, 20)
                .build());

        this.backToRosterButton = addRenderableWidget(Button.builder(
                        Component.literal("Back to Roster"),
                        btn -> {
                            this.selectedEntityUuid = null;
                            refreshWidgetState();
                        })
                .bounds(left + 12, top + imageHeight - 24, 108, 18)
                .build());

        addRenderableWidget(Button.builder(Component.literal("Close"), btn -> onClose())
                .bounds(left + imageWidth - 64, top + imageHeight - 24, 52, 18)
                .build());

        refreshWidgetState();
    }

    public void onRosterSynced() {
        refreshWidgetState();
    }

    private void sendAction(PodiumActionPayload.Action action, UUID entityUuid) {
        PacketDistributor.sendToServer(new PodiumActionPayload(
                action,
                menu.getBlockPos(),
                ClientPodiumRosterCache.getZoneId(),
                entityUuid
        ));
    }

    private List<CensusEntry> filteredEntries() {
        return InformationPodiumService.filterEntries(ClientPodiumRosterCache.getEntries(), activeTab);
    }

    @Nullable
    private CensusEntry resolveSelectedDetail() {
        if (selectedEntityUuid == null) {
            return null;
        }
        for (CensusEntry entry : ClientPodiumRosterCache.getEntries()) {
            if (entry.entityUuid().equals(selectedEntityUuid)) {
                return entry;
            }
        }
        return null;
    }

    private void onInspectRow(int row) {
        List<CensusEntry> list = filteredEntries();
        int idx = scrollOffset * ROWS_PER_PAGE + row;
        if (idx < 0 || idx >= list.size()) {
            return;
        }
        this.selectedEntityUuid = list.get(idx).entityUuid();
        refreshWidgetState();
    }

    private void refreshWidgetState() {
        CensusEntry detail = resolveSelectedDetail();
        boolean detailMode = detail != null;
        if (this.selectedEntityUuid != null && detail == null) {
            this.selectedEntityUuid = null;
            detailMode = false;
        }

        for (Map.Entry<PodiumFilterTab, Button> entry : tabButtons.entrySet()) {
            Button btn = entry.getValue();
            btn.visible = !detailMode;
            btn.active = (entry.getKey() != activeTab);
        }

        List<CensusEntry> filtered = filteredEntries();
        int maxPage = Math.max(0, (int) Math.ceil(filtered.size() / (double) ROWS_PER_PAGE) - 1);
        this.scrollOffset = Math.max(0, Math.min(this.scrollOffset, maxPage));

        if (this.prevPageButton != null) {
            this.prevPageButton.visible = !detailMode;
            this.prevPageButton.active = this.scrollOffset > 0;
        }
        if (this.nextPageButton != null) {
            this.nextPageButton.visible = !detailMode;
            this.nextPageButton.active = this.scrollOffset < maxPage;
        }

        for (int i = 0; i < ROWS_PER_PAGE; i++) {
            Button btn = inspectButtons.get(i);
            if (detailMode) {
                btn.visible = false;
                continue;
            }
            int idx = scrollOffset * ROWS_PER_PAGE + i;
            btn.visible = idx < filtered.size();
            btn.active = btn.visible;
        }

        if (this.refocusButton != null) {
            this.refocusButton.visible = detailMode;
            this.refocusButton.active = detailMode;
        }
        if (this.recallButton != null) {
            this.recallButton.visible = detailMode;
            this.recallButton.active = detailMode;
        }
        if (this.backToRosterButton != null) {
            this.backToRosterButton.visible = detailMode;
            this.backToRosterButton.active = detailMode;
        }
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        refreshWidgetState();
    }

    @Override
    protected void renderBg(GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY) {
        int left = this.leftPos;
        int top = this.topPos;
        guiGraphics.fill(left, top, left + imageWidth, top + imageHeight, 0xEA12161E);
        guiGraphics.renderOutline(left, top, imageWidth, imageHeight, 0xFF8C744A);
        guiGraphics.fill(left + 10, top + 62, left + imageWidth - 10, top + imageHeight - 30, 0x800A0D12);
    }

    @Override
    protected void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        super.render(guiGraphics, mouseX, mouseY, partialTick);
        int left = this.leftPos;
        int top = this.topPos;

        guiGraphics.drawString(this.font, this.title, left + 12, top + 9, 0xFFE8C872);

        List<CensusEntry> all = ClientPodiumRosterCache.getEntries();
        long leaders = all.stream().filter(e -> e.category() == CensusCategory.LEADER).count();
        long guards = all.stream().filter(e -> e.category() == CensusCategory.GUARD).count();
        long workers = all.stream().filter(e -> e.category() == CensusCategory.WORKER).count();
        long residents = all.stream().filter(e -> e.category() == CensusCategory.RESIDENT).count();

        String tierSuffix = ClientPodiumRosterCache.getTierName().isBlank()
                ? ""
                : " [" + ClientPodiumRosterCache.getTierName() + "]";
        String censusHeader = String.format("%s%s | Pop:%d (L:%d G:%d W:%d R:%d)",
                ClientPodiumRosterCache.getZoneName(), tierSuffix,
                all.size(), leaders, guards, workers, residents);
        guiGraphics.drawString(this.font, Component.literal(censusHeader), left + 12, top + 24, 0xFFA0E8B8);

        CensusEntry detail = resolveSelectedDetail();
        if (detail != null) {
            renderDetailPage(guiGraphics, left, top, detail);
        } else {
            renderRosterPage(guiGraphics, left, top);
        }
        renderTooltip(guiGraphics, mouseX, mouseY);
    }

    private void renderRosterPage(GuiGraphics guiGraphics, int left, int top) {
        List<CensusEntry> filtered = filteredEntries();
        if (filtered.isEmpty()) {
            guiGraphics.drawString(this.font,
                    Component.literal("No NPCs match the '" + activeTab.displayName() + "' filter."),
                    left + 16, top + 78, 0xFF98A4B4);
            return;
        }
        int start = scrollOffset * ROWS_PER_PAGE;
        int end = Math.min(filtered.size(), start + ROWS_PER_PAGE);
        for (int i = start; i < end; i++) {
            CensusEntry entry = filtered.get(i);
            int rowY = top + 67 + (i - start) * 32;
            String moraleTag = (entry.category() == CensusCategory.WORKER || entry.category() == CensusCategory.RESIDENT)
                    ? ("Morale " + entry.morale() + (entry.housed() ? " [Housed]" : " [Unhoused]"))
                    : ("HP " + (int) Math.ceil(entry.health()) + "/" + (int) Math.ceil(entry.maxHealth()));
            String line1 = entry.name() + " — " + entry.roleLabel() + " | " + moraleTag;
            String line2 = String.format("%s @ (%d, %d, %d)",
                    entry.activity(),
                    entry.currentPos().getX(), entry.currentPos().getY(), entry.currentPos().getZ());
            int nameColor = entry.morale() < 50 ? 0xFFFFB070 : 0xFFFFFFFF;
            guiGraphics.drawString(this.font, Component.literal(line1), left + 16, rowY, nameColor);
            guiGraphics.drawString(this.font, Component.literal(line2), left + 16, rowY + 11, 0xFFA8B4C4);
        }
        int maxPage = Math.max(1, (int) Math.ceil(filtered.size() / (double) ROWS_PER_PAGE));
        guiGraphics.drawString(this.font,
                Component.literal("Page " + (scrollOffset + 1) + "/" + maxPage),
                left + 68, top + imageHeight - 19, 0xFFD0D8E4);
    }

    private void renderDetailPage(GuiGraphics guiGraphics, int left, int top, CensusEntry e) {
        guiGraphics.drawString(this.font,
                Component.literal("Resident Detail: " + e.name() + " (" + e.roleLabel() + ")"),
                left + 16, top + 70, 0xFFFFE57F);
        guiGraphics.drawString(this.font,
                Component.literal(String.format("Category: %s | HP: %.0f/%.0f | Morale: %d/100 | Housing: %s",
                        e.category().displayName(), e.health(), e.maxHealth(), e.morale(),
                        e.housed() ? "Housed" : "Unhoused")),
                left + 16, top + 90, 0xFFFFFFFF);
        guiGraphics.drawString(this.font,
                Component.literal("Current Activity: " + e.activity()),
                left + 16, top + 108, 0xFFA0E8B8);
        guiGraphics.drawString(this.font,
                Component.literal("Live Position: " + formatPos(e.currentPos())),
                left + 16, top + 126, 0xFFA8B4C4);
        guiGraphics.drawString(this.font,
                Component.literal("Assigned Task / Post: " + formatPos(e.taskPos())),
                left + 16, top + 144, 0xFFA8B4C4);
        guiGraphics.drawString(this.font,
                Component.literal("Assigned Home / Bed: " + formatPos(e.homePos())),
                left + 16, top + 162, 0xFFA8B4C4);
    }

    private static String formatPos(@Nullable BlockPos pos) {
        return pos == null ? "Unassigned" : "(" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + ")";
    }
}
