package com.ariesninja.charterwright.client;

import com.ariesninja.charterwright.client.gui.BlueprintBookScreen;
import com.ariesninja.charterwright.item.BlueprintBookSelection;
import com.ariesninja.charterwright.network.BlueprintCatalogEntry;
import com.ariesninja.charterwright.network.SyncBlueprintCatalogPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Client-side cache of synced blueprint catalog summaries, AI availability, and active selection.
 */
public final class ClientBlueprintCatalogCache {

    private static List<BlueprintCatalogEntry> entries = List.of();
    private static boolean aiEnabled = false;
    private static BlueprintBookSelection currentSelection = BlueprintBookSelection.DEFAULT;

    private ClientBlueprintCatalogCache() {
    }

    public static synchronized void updateFromPayload(SyncBlueprintCatalogPayload payload) {
        Objects.requireNonNull(payload, "payload");
        entries = payload.entries();
        aiEnabled = payload.aiEnabled();
        currentSelection = payload.selection();
    }

    public static synchronized List<BlueprintCatalogEntry> getEntries() {
        return entries;
    }

    public static synchronized boolean isAiEnabled() {
        return aiEnabled;
    }

    public static synchronized BlueprintBookSelection getCurrentSelection() {
        return currentSelection;
    }

    public static synchronized void setCurrentSelection(BlueprintBookSelection selection) {
        currentSelection = Objects.requireNonNull(selection, "selection");
    }

    public static synchronized Optional<BlueprintCatalogEntry> getEntry(@Nullable ResourceLocation id) {
        if (id == null) {
            return Optional.empty();
        }
        for (BlueprintCatalogEntry entry : entries) {
            if (entry.id().equals(id)) {
                return Optional.of(entry);
            }
        }
        return Optional.empty();
    }

    public static synchronized Optional<BlueprintCatalogEntry> getSelectedEntry() {
        Optional<BlueprintCatalogEntry> exact = getEntry(currentSelection.selectedBlueprintId());
        if (exact.isPresent()) {
            return exact;
        }
        return entries.isEmpty() ? Optional.empty() : Optional.of(entries.getFirst());
    }

    public static synchronized void clear() {
        entries = List.of();
        aiEnabled = false;
        currentSelection = BlueprintBookSelection.DEFAULT;
    }

    /**
     * Client handler invoked when {@link SyncBlueprintCatalogPayload} arrives on the client thread.
     */
    public static void handleClientSync(SyncBlueprintCatalogPayload payload) {
        updateFromPayload(payload);
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof BlueprintBookScreen openScreen) {
            openScreen.refreshFromCache();
        } else {
            mc.setScreen(new BlueprintBookScreen());
        }
    }
}
