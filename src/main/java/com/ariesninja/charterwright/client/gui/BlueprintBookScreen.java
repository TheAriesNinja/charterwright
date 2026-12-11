package com.ariesninja.charterwright.client.gui;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.blueprint.BlueprintShareCodec;
import com.ariesninja.charterwright.blueprint.StructureScannerService;
import com.ariesninja.charterwright.client.ClientBlueprintCatalogCache;
import com.ariesninja.charterwright.client.ClientResourcePackPalettes;
import com.ariesninja.charterwright.client.ClientZoneStateCache;
import com.ariesninja.charterwright.engine.ServerHealthMonitor;
import com.ariesninja.charterwright.item.BlueprintBookSelection;
import com.ariesninja.charterwright.network.BlueprintCatalogEntry;
import com.ariesninja.charterwright.network.ImportBlueprintPayload;
import com.ariesninja.charterwright.network.RequestAiBlueprintPayload;
import com.ariesninja.charterwright.network.SaveScannedBlueprintPayload;
import com.ariesninja.charterwright.network.UpdateBlueprintBookPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Client-only GUI for browsing registered blueprints, configuring rotation/mirror/terrain policy/palette,
 * reviewing survival material requirements, exporting/importing share codes, and submitting optional AI prompts.
 */
public class BlueprintBookScreen extends Screen {

    private static final int PANEL_WIDTH = 340;
    private static final int PANEL_HEIGHT = 258;
    private static final int MATERIALS_PER_PAGE = 5;

    private int left;
    private int top;

    private Button prevTemplateButton;
    private Button nextTemplateButton;
    private Button rotationButton;
    private Button mirrorButton;
    private Button terrainButton;
    private Button paletteButton;
    private Button copyShareButton;
    private Button prevMatPageButton;
    private Button nextMatPageButton;
    private EditBox promptInput;
    private Button generateButton;
    private Button importButton;
    private Button modeToggleButton;
    private Button saveScanButton;
    private Button clearScanButton;

    private int materialPage = 0;
    private String aiStatusText = "";

    public BlueprintBookScreen() {
        super(Component.literal("Architect's Blueprint Book"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        this.left = (this.width - PANEL_WIDTH) / 2;
        this.top = (this.height - PANEL_HEIGHT) / 2;

        // Template selector row
        this.prevTemplateButton = addRenderableWidget(Button.builder(Component.literal("< Prev"), btn -> cycleTemplate(-1))
                .bounds(left + 12, top + 26, 52, 20)
                .build());
        this.nextTemplateButton = addRenderableWidget(Button.builder(Component.literal("Next >"), btn -> cycleTemplate(1))
                .bounds(left + PANEL_WIDTH - 64, top + 26, 52, 20)
                .build());

        // Transform controls row
        int btnY = top + 54;
        this.rotationButton = addRenderableWidget(Button.builder(Component.literal("Rot"), btn -> {
                    BlueprintBookSelection updated = ClientBlueprintCatalogCache.getCurrentSelection().rotateClockwise();
                    pushSelectionUpdate(updated);
                })
                .bounds(left + 12, btnY, 96, 20)
                .build());

        this.mirrorButton = addRenderableWidget(Button.builder(Component.literal("Mirror"), btn -> {
                    BlueprintBookSelection updated = ClientBlueprintCatalogCache.getCurrentSelection().cycleMirror();
                    pushSelectionUpdate(updated);
                })
                .bounds(left + 114, btnY, 92, 20)
                .build());

        this.terrainButton = addRenderableWidget(Button.builder(Component.literal("Terrain"), btn -> {
                    BlueprintBookSelection updated = ClientBlueprintCatalogCache.getCurrentSelection().cycleTerrainPolicy();
                    pushSelectionUpdate(updated);
                })
                .bounds(left + 212, btnY, 116, 20)
                .build());

        // Regional Palette + Copy Share row
        int row2Y = top + 78;
        this.paletteButton = addRenderableWidget(Button.builder(Component.literal("Palette"), btn -> {
                    BlueprintBookSelection updated = ClientBlueprintCatalogCache.getCurrentSelection()
                            .cyclePalette(ClientResourcePackPalettes.getEnabledPackIds());
                    pushSelectionUpdate(updated);
                })
                .bounds(left + 12, row2Y, 214, 20)
                .build());

        this.copyShareButton = addRenderableWidget(Button.builder(Component.literal("Copy Share"), btn -> copyShareCode())
                .bounds(left + 232, row2Y, 96, 20)
                .build());

        // Material pagination buttons
        int matFooterY = top + 178;
        this.prevMatPageButton = addRenderableWidget(Button.builder(Component.literal("<"), btn -> {
                    if (materialPage > 0) {
                        materialPage--;
                        updateControlLabels();
                    }
                })
                .bounds(left + PANEL_WIDTH - 58, matFooterY, 20, 16)
                .build());

        this.nextMatPageButton = addRenderableWidget(Button.builder(Component.literal(">"), btn -> {
                    materialPage++;
                    updateControlLabels();
                })
                .bounds(left + PANEL_WIDTH - 34, matFooterY, 20, 16)
                .build());

        // AI prompt / Share Code import bar
        int aiY = top + 202;
        this.promptInput = addRenderableWidget(new EditBox(
                this.font,
                left + 12,
                aiY,
                194,
                18,
                Component.literal("AI Prompt or CW1 Share Code")
        ));
        this.promptInput.setMaxLength(BlueprintShareCodec.MAX_SHARE_CODE_LENGTH);
        this.promptInput.setHint(Component.literal("AI prompt, scan name, or CW1:..."));

        this.generateButton = addRenderableWidget(Button.builder(Component.literal("Generate"), btn -> submitAiRequest())
                .bounds(left + 212, aiY - 1, 56, 20)
                .build());

        this.importButton = addRenderableWidget(Button.builder(Component.literal("Import"), btn -> submitImportCode())
                .bounds(left + 272, aiY - 1, 56, 20)
                .build());

        // Scanner footer + Done button
        int footerY = top + PANEL_HEIGHT - 24;
        this.modeToggleButton = addRenderableWidget(Button.builder(Component.literal("Mode: Build"), btn -> {
                    BlueprintBookSelection updated = ClientBlueprintCatalogCache.getCurrentSelection().toggleScanMode();
                    pushSelectionUpdate(updated);
                })
                .bounds(left + 12, footerY, 88, 18)
                .build());

        this.saveScanButton = addRenderableWidget(Button.builder(Component.literal("Save Scan"), btn -> submitSaveScan())
                .bounds(left + 104, footerY, 82, 18)
                .build());

        this.clearScanButton = addRenderableWidget(Button.builder(Component.literal("Clear Box"), btn -> {
                    BlueprintBookSelection updated = ClientBlueprintCatalogCache.getCurrentSelection().clearScanCorners();
                    pushSelectionUpdate(updated);
                })
                .bounds(left + 190, footerY, 68, 18)
                .build());

        addRenderableWidget(Button.builder(Component.literal("Done"), btn -> onClose())
                .bounds(left + PANEL_WIDTH - 64, footerY, 52, 18)
                .build());

        refreshFromCache();
    }

    public void refreshFromCache() {
        this.aiStatusText = ClientBlueprintCatalogCache.isAiEnabled()
                ? ""
                : "AI disabled in config (offline palette & share codes active)";
        updateControlLabels();
    }

    private void cycleTemplate(int delta) {
        List<BlueprintCatalogEntry> entries = ClientBlueprintCatalogCache.getEntries();
        if (entries.isEmpty()) {
            return;
        }
        BlueprintBookSelection current = ClientBlueprintCatalogCache.getCurrentSelection();
        int idx = 0;
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).id().equals(current.selectedBlueprintId())) {
                idx = i;
                break;
            }
        }
        int nextIdx = Math.floorMod(idx + delta, entries.size());
        BlueprintBookSelection updated = current.withSelectedBlueprint(entries.get(nextIdx).id());
        this.materialPage = 0;
        pushSelectionUpdate(updated);
    }

    private void pushSelectionUpdate(BlueprintBookSelection updated) {
        ClientBlueprintCatalogCache.setCurrentSelection(updated);
        PacketDistributor.sendToServer(new UpdateBlueprintBookPayload(updated));
        updateControlLabels();
    }

    private void submitAiRequest() {
        if (!ClientBlueprintCatalogCache.isAiEnabled()) {
            return;
        }
        String sanitized = RequestAiBlueprintPayload.sanitizePrompt(this.promptInput.getValue());
        if (sanitized.isBlank()) {
            this.aiStatusText = "Enter a prompt first";
            return;
        }
        this.aiStatusText = "Generating...";
        PacketDistributor.sendToServer(new RequestAiBlueprintPayload(sanitized));
    }

    private void submitImportCode() {
        String raw = this.promptInput.getValue();
        if (raw == null || raw.isBlank()) {
            this.aiStatusText = "Paste a CW1: share code or JSON first";
            return;
        }
        String name = "shared_" + (System.currentTimeMillis() % 100000L);
        this.aiStatusText = "Importing share code...";
        PacketDistributor.sendToServer(new ImportBlueprintPayload(name, raw));
    }

    private void submitSaveScan() {
        BlueprintBookSelection sel = ClientBlueprintCatalogCache.getCurrentSelection();
        if (sel.scanCorner1() == null || sel.scanCorner2() == null) {
            this.aiStatusText = "Set Corner 1 & Corner 2 in-world first";
            return;
        }
        if (!sel.isScanVolumeValid()) {
            this.aiStatusText = "Selection exceeds max " + StructureScannerService.MAX_SCAN_DIM + "^3";
            return;
        }
        String rawName = this.promptInput.getValue();
        String name = (rawName == null || rawName.isBlank())
                ? "scan_" + (System.currentTimeMillis() % 100000L)
                : rawName.trim();
        this.aiStatusText = "Saving scanned blueprint '" + name + "'...";
        PacketDistributor.sendToServer(new SaveScannedBlueprintPayload(
                name, "custom", sel.scanCorner1(), sel.scanCorner2()));
    }

    private void copyShareCode() {
        Optional<BlueprintCatalogEntry> selected = ClientBlueprintCatalogCache.getSelectedEntry();
        if (selected.isEmpty()) {
            this.aiStatusText = "No blueprint selected";
            return;
        }
        Optional<BlueprintDefinition> defOpt = TemplateRegistry.get(selected.get().id());
        if (defOpt.isEmpty()) {
            this.aiStatusText = "Use /charterwright export on server for full JSON";
            return;
        }
        String code = BlueprintShareCodec.encodeShareCode(defOpt.get());
        Minecraft.getInstance().keyboardHandler.setClipboard(code);
        this.aiStatusText = "Copied share code (" + code.length() + " chars)";
    }

    private void updateControlLabels() {
        if (this.rotationButton == null) {
            return;
        }
        BlueprintBookSelection sel = ClientBlueprintCatalogCache.getCurrentSelection();
        this.rotationButton.setMessage(Component.literal("Rot: " + sel.rotationDegrees() + "°"));
        this.mirrorButton.setMessage(Component.literal("Mirror: " + sel.mirrorMode().name()));

        String policyShort = switch (sel.terrainPolicy()) {
            case STRICT_AIR_ONLY -> "STRICT_AIR";
            case SURFACE_CLEARING -> "SURFACE_CLR";
            case TERRAIN_REPLACEMENT -> "TERRAIN_REP";
        };
        this.terrainButton.setMessage(Component.literal("Policy: " + policyShort));
        this.paletteButton.setMessage(Component.literal("Palette: " + sel.palette().displayName()));

        boolean hasMultiple = ClientBlueprintCatalogCache.getEntries().size() > 1;
        this.prevTemplateButton.active = hasMultiple;
        this.nextTemplateButton.active = hasMultiple;
        this.copyShareButton.active = ClientBlueprintCatalogCache.getSelectedEntry().isPresent();

        boolean aiEnabled = ClientBlueprintCatalogCache.isAiEnabled();
        this.promptInput.setEditable(true);
        this.generateButton.active = aiEnabled;
        this.importButton.active = true;
        if (this.modeToggleButton != null) {
            this.modeToggleButton.setMessage(Component.literal(sel.scanMode() ? "Mode: Scan" : "Mode: Build"));
        }
        if (this.saveScanButton != null) {
            this.saveScanButton.active = sel.isScanVolumeValid();
        }
        if (this.clearScanButton != null) {
            this.clearScanButton.active = sel.scanCorner1() != null || sel.scanCorner2() != null;
        }

        List<Map.Entry<Item, Integer>> mats = sortedMaterials();
        int totalPages = Math.max(1, (int) Math.ceil(mats.size() / (double) MATERIALS_PER_PAGE));
        this.materialPage = Math.max(0, Math.min(this.materialPage, totalPages - 1));
        this.prevMatPageButton.active = this.materialPage > 0;
        this.nextMatPageButton.active = this.materialPage + 1 < totalPages;
    }

    private List<Map.Entry<Item, Integer>> sortedMaterials() {
        Optional<BlueprintCatalogEntry> entryOpt = ClientBlueprintCatalogCache.getSelectedEntry();
        if (entryOpt.isEmpty()) {
            return List.of();
        }
        return entryOpt.get().materialCounts().entrySet().stream()
                .sorted(Comparator.comparing(e -> BuiltInRegistries.ITEM.getKey(e.getKey()).toString()))
                .toList();
    }

    @Override
    public void renderBackground(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(guiGraphics, mouseX, mouseY, partialTick);
        guiGraphics.fill(left, top, left + PANEL_WIDTH, top + PANEL_HEIGHT, 0xE0141820);
        guiGraphics.renderOutline(left, top, PANEL_WIDTH, PANEL_HEIGHT, 0xFF8C744A);
        guiGraphics.fill(left + 12, top + 104, left + PANEL_WIDTH - 12, top + 174, 0x800B0E14);
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        super.render(guiGraphics, mouseX, mouseY, partialTick);

        guiGraphics.drawCenteredString(this.font, this.title, left + PANEL_WIDTH / 2, top + 10, 0xFFE8C872);

        Optional<BlueprintCatalogEntry> selectedOpt = ClientBlueprintCatalogCache.getSelectedEntry();
        if (selectedOpt.isPresent()) {
            BlueprintCatalogEntry entry = selectedOpt.get();
            String header = entry.displayName() + " (" + entry.width() + "x" + entry.height() + "x" + entry.length() + ")";
            guiGraphics.drawCenteredString(this.font, Component.literal(header), left + PANEL_WIDTH / 2, top + 27, 0xFFFFFFFF);
            guiGraphics.drawCenteredString(this.font, Component.literal(entry.id().toString()), left + PANEL_WIDTH / 2, top + 38, 0xFFA8B4C4);
        } else {
            guiGraphics.drawCenteredString(this.font, Component.literal("No blueprints synced"), left + PANEL_WIDTH / 2, top + 32, 0xFFFF8888);
        }

        // Material shopping list
        guiGraphics.drawString(this.font, Component.literal("Survival Materials:"), left + 16, top + 108, 0xFFD9C08B);
        List<Map.Entry<Item, Integer>> mats = sortedMaterials();
        int totalPages = Math.max(1, (int) Math.ceil(mats.size() / (double) MATERIALS_PER_PAGE));
        if (mats.isEmpty()) {
            guiGraphics.drawString(this.font, Component.literal("None required"), left + 20, top + 122, 0xFFA0A8B0);
        } else {
            int start = this.materialPage * MATERIALS_PER_PAGE;
            int end = Math.min(mats.size(), start + MATERIALS_PER_PAGE);
            for (int i = start; i < end; i++) {
                Map.Entry<Item, Integer> mat = mats.get(i);
                int row = i - start;
                String line = mat.getKey().getDescription().getString() + " x" + mat.getValue();
                guiGraphics.drawString(this.font, Component.literal(line), left + 20, top + 120 + row * 10, 0xFFE6ECF2);
            }
        }
        guiGraphics.drawString(
                this.font,
                Component.literal("Page " + (this.materialPage + 1) + "/" + totalPages),
                left + 16,
                top + 182,
                0xFFA8B4C4
        );

        BlueprintBookSelection sel = ClientBlueprintCatalogCache.getCurrentSelection();
        if (sel.scanMode()) {
            String scanMsg = sel.scanBoundingBox()
                    .map(b -> "Scan Box: " + b.getXSpan() + "x" + b.getYSpan() + "x" + b.getZSpan()
                            + (sel.isScanVolumeValid() ? " (Ready to Save)" : " (Exceeds 48^3)"))
                    .orElseGet(() -> sel.scanCorner1() != null
                            ? "Scan C1=" + sel.scanCorner1().toShortString() + " (Pick C2)"
                            : "Scan Mode: Right-click C1 & C2 in world");
            guiGraphics.drawString(this.font, Component.literal(scanMsg), left + 12, top + 223,
                    sel.isScanVolumeValid() ? 0xFF70E088 : 0xFFFFD060);
        } else if (!this.aiStatusText.isEmpty()) {
            int statusColor = ClientBlueprintCatalogCache.isAiEnabled() ? 0xFF8BE0A4 : 0xFFFFB070;
            guiGraphics.drawString(this.font, Component.literal(this.aiStatusText), left + 12, top + 223, statusColor);
        }

        ServerHealthMonitor.ServerLoadSnapshot load = ClientZoneStateCache.getLoadSnapshot();
        int loadColor = switch (load.level()) {
            case LOW -> 0xFF70E088;
            case MODERATE -> 0xFFFFD060;
            case HIGH_RISK -> 0xFFFF6868;
        };
        guiGraphics.drawString(this.font,
                Component.literal("Server: " + load.level().displayName()),
                left + 110, top + 182, loadColor);
    }
}
