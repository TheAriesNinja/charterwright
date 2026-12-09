package com.ariesninja.charterwright.client.gui;

import com.ariesninja.charterwright.client.ClientBlueprintCatalogCache;
import com.ariesninja.charterwright.item.BlueprintBookSelection;
import com.ariesninja.charterwright.network.BlueprintCatalogEntry;
import com.ariesninja.charterwright.network.RequestAiBlueprintPayload;
import com.ariesninja.charterwright.network.UpdateBlueprintBookPayload;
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
 * Client-only GUI for browsing registered blueprints, configuring rotation/mirror/terrain policy,
 * reviewing survival material requirements, and submitting optional AI generation prompts.
 */
public class BlueprintBookScreen extends Screen {

    private static final int PANEL_WIDTH = 324;
    private static final int PANEL_HEIGHT = 232;
    private static final int MATERIALS_PER_PAGE = 6;

    private int left;
    private int top;

    private Button prevTemplateButton;
    private Button nextTemplateButton;
    private Button rotationButton;
    private Button mirrorButton;
    private Button terrainButton;
    private Button prevMatPageButton;
    private Button nextMatPageButton;
    private EditBox promptInput;
    private Button generateButton;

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
                .bounds(left + 12, top + 28, 52, 20)
                .build());
        this.nextTemplateButton = addRenderableWidget(Button.builder(Component.literal("Next >"), btn -> cycleTemplate(1))
                .bounds(left + PANEL_WIDTH - 64, top + 28, 52, 20)
                .build());

        // Transform controls row
        int btnY = top + 58;
        this.rotationButton = addRenderableWidget(Button.builder(Component.literal("Rot"), btn -> {
                    BlueprintBookSelection updated = ClientBlueprintCatalogCache.getCurrentSelection().rotateClockwise();
                    pushSelectionUpdate(updated);
                })
                .bounds(left + 12, btnY, 92, 20)
                .build());

        this.mirrorButton = addRenderableWidget(Button.builder(Component.literal("Mirror"), btn -> {
                    BlueprintBookSelection updated = ClientBlueprintCatalogCache.getCurrentSelection().cycleMirror();
                    pushSelectionUpdate(updated);
                })
                .bounds(left + 110, btnY, 82, 20)
                .build());

        this.terrainButton = addRenderableWidget(Button.builder(Component.literal("Terrain"), btn -> {
                    BlueprintBookSelection updated = ClientBlueprintCatalogCache.getCurrentSelection().cycleTerrainPolicy();
                    pushSelectionUpdate(updated);
                })
                .bounds(left + 198, btnY, 114, 20)
                .build());

        // Material pagination buttons
        int matFooterY = top + 160;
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

        // AI prompt bar
        int aiY = top + 184;
        this.promptInput = addRenderableWidget(new EditBox(
                this.font,
                left + 12,
                aiY,
                222,
                18,
                Component.literal("AI Architectural Prompt")
        ));
        this.promptInput.setMaxLength(RequestAiBlueprintPayload.MAX_PROMPT_LENGTH);
        this.promptInput.setHint(Component.literal("Describe a building..."));

        this.generateButton = addRenderableWidget(Button.builder(Component.literal("Generate"), btn -> submitAiRequest())
                .bounds(left + 240, aiY - 1, 72, 20)
                .build());

        // Done button
        addRenderableWidget(Button.builder(Component.literal("Done"), btn -> onClose())
                .bounds(left + PANEL_WIDTH - 64, top + PANEL_HEIGHT - 24, 52, 18)
                .build());

        refreshFromCache();
    }

    public void refreshFromCache() {
        this.aiStatusText = ClientBlueprintCatalogCache.isAiEnabled()
                ? ""
                : "AI disabled in server config";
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

        boolean hasMultiple = ClientBlueprintCatalogCache.getEntries().size() > 1;
        this.prevTemplateButton.active = hasMultiple;
        this.nextTemplateButton.active = hasMultiple;

        boolean aiEnabled = ClientBlueprintCatalogCache.isAiEnabled();
        this.promptInput.setEditable(aiEnabled);
        this.generateButton.active = aiEnabled;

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
        guiGraphics.fill(left + 12, top + 84, left + PANEL_WIDTH - 12, top + 156, 0x800B0E14);
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        super.render(guiGraphics, mouseX, mouseY, partialTick);

        guiGraphics.drawCenteredString(this.font, this.title, left + PANEL_WIDTH / 2, top + 10, 0xFFE8C872);

        Optional<BlueprintCatalogEntry> selectedOpt = ClientBlueprintCatalogCache.getSelectedEntry();
        if (selectedOpt.isPresent()) {
            BlueprintCatalogEntry entry = selectedOpt.get();
            String header = entry.displayName() + " (" + entry.width() + "x" + entry.height() + "x" + entry.length() + ")";
            guiGraphics.drawCenteredString(this.font, Component.literal(header), left + PANEL_WIDTH / 2, top + 29, 0xFFFFFFFF);
            guiGraphics.drawCenteredString(this.font, Component.literal(entry.id().toString()), left + PANEL_WIDTH / 2, top + 40, 0xFFA8B4C4);
        } else {
            guiGraphics.drawCenteredString(this.font, Component.literal("No blueprints synced"), left + PANEL_WIDTH / 2, top + 34, 0xFFFF8888);
        }

        // Material shopping list
        guiGraphics.drawString(this.font, Component.literal("Survival Materials:"), left + 16, top + 88, 0xFFD9C08B);
        List<Map.Entry<Item, Integer>> mats = sortedMaterials();
        int totalPages = Math.max(1, (int) Math.ceil(mats.size() / (double) MATERIALS_PER_PAGE));
        if (mats.isEmpty()) {
            guiGraphics.drawString(this.font, Component.literal("None required"), left + 20, top + 102, 0xFFA0A8B0);
        } else {
            int start = this.materialPage * MATERIALS_PER_PAGE;
            int end = Math.min(mats.size(), start + MATERIALS_PER_PAGE);
            for (int i = start; i < end; i++) {
                Map.Entry<Item, Integer> mat = mats.get(i);
                int row = i - start;
                String line = mat.getKey().getDescription().getString() + " x" + mat.getValue();
                guiGraphics.drawString(this.font, Component.literal(line), left + 20, top + 100 + row * 9, 0xFFE6ECF2);
            }
        }
        guiGraphics.drawString(
                this.font,
                Component.literal("Page " + (this.materialPage + 1) + "/" + totalPages),
                left + 16,
                top + 164,
                0xFFA8B4C4
        );

        if (!this.aiStatusText.isEmpty()) {
            int statusColor = ClientBlueprintCatalogCache.isAiEnabled() ? 0xFF8BE0A4 : 0xFFFF9880;
            guiGraphics.drawString(this.font, Component.literal(this.aiStatusText), left + 12, top + 208, statusColor);
        }
    }
}
