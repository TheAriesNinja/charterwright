package com.ariesninja.charterwright.economy;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.wrapper.InvWrapper;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Scans and atomically consumes survival materials across multiple NeoForge {@link IItemHandler}
 * capabilities and wrapped vanilla {@link Container}s.
 */
public final class SupplyInventoryService {

    public record MissingMaterialEntry(Item item, int required, int available, int missing) {
        public MissingMaterialEntry {
            Objects.requireNonNull(item, "item");
            if (required < 0 || available < 0 || missing < 0) {
                throw new IllegalArgumentException(
                        "Material counts must be non-negative: required=" + required
                                + ", available=" + available + ", missing=" + missing);
            }
        }
    }

    public record MaterialCheckResult(boolean sufficient, List<MissingMaterialEntry> missingItems) {
        public MaterialCheckResult {
            missingItems = missingItems == null ? List.of() : List.copyOf(missingItems);
        }
    }

    private record ExtractionStep(IItemHandler handler, int slot, int count) {}

    private record ExtractedChunk(IItemHandler handler, int slot, ItemStack stack) {}

    private SupplyInventoryService() {}

    /**
     * Wraps a vanilla {@link Container} as a NeoForge {@link IItemHandler}.
     */
    public static IItemHandler wrapContainer(Container container) {
        return new InvWrapper(Objects.requireNonNull(container, "container"));
    }

    /**
     * Wraps all non-null vanilla {@link Container}s into {@link IItemHandler}s.
     */
    public static List<IItemHandler> fromContainers(Collection<? extends Container> containers) {
        Objects.requireNonNull(containers, "containers");
        List<IItemHandler> handlers = new ArrayList<>(containers.size());
        for (Container container : containers) {
            if (container != null) {
                handlers.add(wrapContainer(container));
            }
        }
        return List.copyOf(handlers);
    }

    /**
     * Counts extractable matching items across all supplied handlers without mutating inventories.
     */
    public static int countAvailable(@Nullable List<IItemHandler> handlers, @Nullable Item item) {
        if (handlers == null || handlers.isEmpty() || item == null || item == Items.AIR) {
            return 0;
        }
        long total = 0L;
        for (IItemHandler handler : handlers) {
            if (handler == null) {
                continue;
            }
            int slots = handler.getSlots();
            for (int slot = 0; slot < slots; slot++) {
                ItemStack inSlot = handler.getStackInSlot(slot);
                if (inSlot.isEmpty() || !inSlot.is(item)) {
                    continue;
                }
                ItemStack simulated = handler.extractItem(slot, inSlot.getCount(), true);
                if (!simulated.isEmpty() && simulated.is(item)) {
                    total += simulated.getCount();
                    if (total >= Integer.MAX_VALUE) {
                        return Integer.MAX_VALUE;
                    }
                }
            }
        }
        return (int) total;
    }

    /**
     * Verifies whether {@code handlers} contain all required item counts without mutating inventories.
     */
    public static MaterialCheckResult checkMaterials(
            @Nullable List<IItemHandler> handlers,
            @Nullable Map<Item, Integer> remainingNeeds
    ) {
        if (remainingNeeds == null || remainingNeeds.isEmpty()) {
            return new MaterialCheckResult(true, List.of());
        }

        List<MissingMaterialEntry> missing = new ArrayList<>();
        for (Map.Entry<Item, Integer> entry : remainingNeeds.entrySet()) {
            Item item = entry.getKey();
            Integer reqObj = entry.getValue();
            if (item == null || item == Items.AIR || reqObj == null || reqObj <= 0) {
                continue;
            }
            int required = reqObj;
            int available = countAvailable(handlers, item);
            if (available < required) {
                missing.add(new MissingMaterialEntry(item, required, available, required - available));
            }
        }

        missing.sort(Comparator.comparing(entry -> BuiltInRegistries.ITEM.getKey(entry.item()).toString()));
        return new MaterialCheckResult(missing.isEmpty(), missing);
    }

    /**
     * Atomically extracts {@code amount} of {@code item} across {@code handlers}.
     * Simulates availability first; if any live extraction falls short, rolls back prior extractions.
     */
    public static boolean tryConsumeSingleItem(
            @Nullable List<IItemHandler> handlers,
            @Nullable Item item,
            int amount
    ) {
        if (item == null || item == Items.AIR || amount < 0) {
            return false;
        }
        if (amount == 0) {
            return true;
        }
        if (handlers == null || handlers.isEmpty()) {
            return false;
        }

        // Phase 1: Simulate full extraction plan across handlers before any mutation
        List<ExtractionStep> plan = new ArrayList<>();
        int remaining = amount;

        for (IItemHandler handler : handlers) {
            if (handler == null) {
                continue;
            }
            int slots = handler.getSlots();
            for (int slot = 0; slot < slots && remaining > 0; slot++) {
                ItemStack inSlot = handler.getStackInSlot(slot);
                if (inSlot.isEmpty() || !inSlot.is(item)) {
                    continue;
                }
                int maxRequest = Math.min(remaining, inSlot.getCount());
                ItemStack simulated = handler.extractItem(slot, maxRequest, true);
                if (!simulated.isEmpty() && simulated.is(item)) {
                    int plannedCount = Math.min(remaining, simulated.getCount());
                    if (plannedCount > 0) {
                        plan.add(new ExtractionStep(handler, slot, plannedCount));
                        remaining -= plannedCount;
                    }
                }
            }
        }

        if (remaining > 0) {
            return false;
        }

        // Phase 2: Execute planned extractions and rollback atomically on any mismatch/shortfall
        List<ExtractedChunk> extractedHistory = new ArrayList<>(plan.size());
        int extractedTotal = 0;

        for (ExtractionStep step : plan) {
            ItemStack extracted = step.handler().extractItem(step.slot(), step.count(), false);
            if (!extracted.isEmpty() && extracted.is(item)) {
                extractedHistory.add(new ExtractedChunk(step.handler(), step.slot(), extracted.copy()));
                extractedTotal += extracted.getCount();
            }
            if (extracted.isEmpty() || !extracted.is(item) || extracted.getCount() != step.count()) {
                rollbackExtractions(extractedHistory);
                return false;
            }
        }

        if (extractedTotal != amount) {
            rollbackExtractions(extractedHistory);
            return false;
        }
        return true;
    }

    private static void rollbackExtractions(List<ExtractedChunk> extractedHistory) {
        for (int i = extractedHistory.size() - 1; i >= 0; i--) {
            ExtractedChunk chunk = extractedHistory.get(i);
            ItemStack remainder = chunk.handler().insertItem(chunk.slot(), chunk.stack().copy(), false);
            if (!remainder.isEmpty()) {
                int slots = chunk.handler().getSlots();
                for (int slot = 0; slot < slots && !remainder.isEmpty(); slot++) {
                    if (slot == chunk.slot()) {
                        continue;
                    }
                    remainder = chunk.handler().insertItem(slot, remainder, false);
                }
            }
        }
    }
}
