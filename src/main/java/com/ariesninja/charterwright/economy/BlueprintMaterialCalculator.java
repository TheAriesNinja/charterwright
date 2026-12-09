package com.ariesninja.charterwright.economy;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.TemplateRegistry.PlacedBlock;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.GameMasterBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * Derives exact survival item requirements directly from {@link BlueprintDefinition} block states,
 * folding multipart blocks (doors, beds, double plants, double slabs) and filtering unobtainables.
 */
public final class BlueprintMaterialCalculator {

    private static final Set<Block> SKIPPED_UNOBTAINABLE_BLOCKS = Set.of(
            Blocks.STRUCTURE_VOID,
            Blocks.BARRIER,
            Blocks.BEDROCK,
            Blocks.LIGHT,
            Blocks.COMMAND_BLOCK,
            Blocks.CHAIN_COMMAND_BLOCK,
            Blocks.REPEATING_COMMAND_BLOCK,
            Blocks.STRUCTURE_BLOCK,
            Blocks.JIGSAW,
            Blocks.NETHER_PORTAL,
            Blocks.END_PORTAL,
            Blocks.END_PORTAL_FRAME,
            Blocks.END_GATEWAY,
            Blocks.SPAWNER,
            Blocks.TRIAL_SPAWNER,
            Blocks.VAULT,
            Blocks.REINFORCED_DEEPSLATE,
            Blocks.WATER,
            Blocks.LAVA,
            Blocks.BUBBLE_COLUMN
    );

    private BlueprintMaterialCalculator() {}

    /**
     * Calculates aggregated survival item requirements for all blocks in {@code blueprint}.
     */
    public static Map<Item, Integer> calculateRequirements(BlueprintDefinition blueprint) {
        Objects.requireNonNull(blueprint, "blueprint");
        return calculateRequirements(blueprint.blocks().values());
    }

    /**
     * Calculates aggregated survival item requirements from placed blocks.
     */
    public static Map<Item, Integer> calculateRequirementsFromPlacedBlocks(Collection<PlacedBlock> placedBlocks) {
        Objects.requireNonNull(placedBlocks, "placedBlocks");
        return calculateRequirements(placedBlocks.stream().map(PlacedBlock::state).toList());
    }

    /**
     * Calculates deterministically ordered survival item requirements across {@code blockStates}.
     */
    public static Map<Item, Integer> calculateRequirements(Collection<BlockState> blockStates) {
        Objects.requireNonNull(blockStates, "blockStates");
        Map<Item, Integer> sortedCounts = new TreeMap<>(
                Comparator.comparing(item -> BuiltInRegistries.ITEM.getKey(item).toString())
        );

        for (BlockState state : blockStates) {
            resolveBlockRequirement(state).ifPresent(req ->
                    sortedCounts.merge(req.item(), req.count(), Integer::sum)
            );
        }

        return Collections.unmodifiableMap(new LinkedHashMap<>(sortedCounts));
    }

    /**
     * Converts an item-count map into a deterministically ordered list of {@link MaterialRequirement}.
     */
    public static List<MaterialRequirement> toRequirementList(Map<Item, Integer> requirements) {
        Objects.requireNonNull(requirements, "requirements");
        return requirements.entrySet().stream()
                .filter(entry -> entry.getKey() != null && entry.getKey() != Items.AIR
                        && entry.getValue() != null && entry.getValue() > 0)
                .sorted(Comparator.comparing(entry -> BuiltInRegistries.ITEM.getKey(entry.getKey()).toString()))
                .map(entry -> new MaterialRequirement(entry.getKey(), entry.getValue()))
                .toList();
    }

    /**
     * Resolves a single {@link BlockState} to its required item and count, or empty if skipped/unobtainable.
     */
    public static Optional<MaterialRequirement> resolveBlockRequirement(@Nullable BlockState state) {
        if (state == null || state.isAir()) {
            return Optional.empty();
        }

        Block block = state.getBlock();
        if (SKIPPED_UNOBTAINABLE_BLOCKS.contains(block)
                || block instanceof GameMasterBlock
                || block instanceof LiquidBlock) {
            return Optional.empty();
        }

        // Fold two-block doors cleanly to their lower half (1 door item per door)
        if (block instanceof DoorBlock
                && state.hasProperty(DoorBlock.HALF)
                && state.getValue(DoorBlock.HALF) != DoubleBlockHalf.LOWER) {
            return Optional.empty();
        }

        // Fold two-block beds cleanly to their foot part (1 bed item per bed)
        if (block instanceof BedBlock
                && state.hasProperty(BedBlock.PART)
                && state.getValue(BedBlock.PART) != BedPart.FOOT) {
            return Optional.empty();
        }

        // Fold two-block tall plants cleanly to their lower half
        if (block instanceof DoublePlantBlock
                && state.hasProperty(DoublePlantBlock.HALF)
                && state.getValue(DoublePlantBlock.HALF) != DoubleBlockHalf.LOWER) {
            return Optional.empty();
        }

        int count = 1;
        if (block instanceof SlabBlock
                && state.hasProperty(SlabBlock.TYPE)
                && state.getValue(SlabBlock.TYPE) == SlabType.DOUBLE) {
            count = 2;
        }

        Item item = resolveItemForBlock(block);
        if (item == null || item == Items.AIR || !item.isEnabled(FeatureFlags.DEFAULT_FLAGS)) {
            return Optional.empty();
        }

        ItemStack testStack = new ItemStack(item);
        if (testStack.isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(new MaterialRequirement(item, count));
    }

    private static Item resolveItemForBlock(Block block) {
        Item direct = block.asItem();
        if (direct != Items.AIR) {
            return direct;
        }
        if (block == Blocks.WALL_TORCH) {
            return Items.TORCH;
        }
        if (block == Blocks.SOUL_WALL_TORCH) {
            return Items.SOUL_TORCH;
        }
        if (block == Blocks.REDSTONE_WALL_TORCH) {
            return Items.REDSTONE_TORCH;
        }
        return Items.AIR;
    }
}
