package com.ariesninja.charterwright.blueprint;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Deterministically remaps structural wood and masonry blocks of a {@link BlueprintDefinition}
 * to a selected {@link RegionalPalette} while preserving block-state properties and leaving
 * interior functional blocks (beds, workstations, storage, lighting) intact.
 */
public final class PaletteRemapper {

    private static final Set<Block> WOOD_PLANKS = Set.of(
            Blocks.OAK_PLANKS, Blocks.SPRUCE_PLANKS, Blocks.BIRCH_PLANKS, Blocks.DARK_OAK_PLANKS,
            Blocks.JUNGLE_PLANKS, Blocks.ACACIA_PLANKS, Blocks.MANGROVE_PLANKS, Blocks.CHERRY_PLANKS
    );
    private static final Set<Block> WOOD_LOGS = Set.of(
            Blocks.OAK_LOG, Blocks.SPRUCE_LOG, Blocks.BIRCH_LOG, Blocks.DARK_OAK_LOG,
            Blocks.JUNGLE_LOG, Blocks.ACACIA_LOG, Blocks.MANGROVE_LOG, Blocks.CHERRY_LOG
    );
    private static final Set<Block> STRIPPED_WOOD_LOGS = Set.of(
            Blocks.STRIPPED_OAK_LOG, Blocks.STRIPPED_SPRUCE_LOG, Blocks.STRIPPED_BIRCH_LOG,
            Blocks.STRIPPED_DARK_OAK_LOG, Blocks.STRIPPED_JUNGLE_LOG, Blocks.STRIPPED_ACACIA_LOG,
            Blocks.STRIPPED_MANGROVE_LOG, Blocks.STRIPPED_CHERRY_LOG
    );
    private static final Set<Block> WOOD_STAIRS = Set.of(
            Blocks.OAK_STAIRS, Blocks.SPRUCE_STAIRS, Blocks.BIRCH_STAIRS, Blocks.DARK_OAK_STAIRS,
            Blocks.JUNGLE_STAIRS, Blocks.ACACIA_STAIRS, Blocks.MANGROVE_STAIRS, Blocks.CHERRY_STAIRS
    );
    private static final Set<Block> WOOD_SLABS = Set.of(
            Blocks.OAK_SLAB, Blocks.SPRUCE_SLAB, Blocks.BIRCH_SLAB, Blocks.DARK_OAK_SLAB,
            Blocks.JUNGLE_SLAB, Blocks.ACACIA_SLAB, Blocks.MANGROVE_SLAB, Blocks.CHERRY_SLAB
    );
    private static final Set<Block> WOOD_FENCES = Set.of(
            Blocks.OAK_FENCE, Blocks.SPRUCE_FENCE, Blocks.BIRCH_FENCE, Blocks.DARK_OAK_FENCE,
            Blocks.JUNGLE_FENCE, Blocks.ACACIA_FENCE, Blocks.MANGROVE_FENCE, Blocks.CHERRY_FENCE
    );
    private static final Set<Block> WOOD_FENCE_GATES = Set.of(
            Blocks.OAK_FENCE_GATE, Blocks.SPRUCE_FENCE_GATE, Blocks.BIRCH_FENCE_GATE, Blocks.DARK_OAK_FENCE_GATE,
            Blocks.JUNGLE_FENCE_GATE, Blocks.ACACIA_FENCE_GATE, Blocks.MANGROVE_FENCE_GATE, Blocks.CHERRY_FENCE_GATE
    );
    private static final Set<Block> WOOD_DOORS = Set.of(
            Blocks.OAK_DOOR, Blocks.SPRUCE_DOOR, Blocks.BIRCH_DOOR, Blocks.DARK_OAK_DOOR,
            Blocks.JUNGLE_DOOR, Blocks.ACACIA_DOOR, Blocks.MANGROVE_DOOR, Blocks.CHERRY_DOOR
    );

    private static final Set<Block> MASONRY_BLOCKS = Set.of(
            Blocks.COBBLESTONE, Blocks.MOSSY_COBBLESTONE, Blocks.STONE_BRICKS,
            Blocks.CRACKED_STONE_BRICKS, Blocks.DEEPSLATE_BRICKS, Blocks.POLISHED_ANDESITE,
            Blocks.SMOOTH_STONE, Blocks.WHITE_TERRACOTTA, Blocks.RED_TERRACOTTA,
            Blocks.SANDSTONE, Blocks.SMOOTH_SANDSTONE
    );
    private static final Set<Block> CHISELED_MASONRY_BLOCKS = Set.of(
            Blocks.CHISELED_STONE_BRICKS, Blocks.CHISELED_DEEPSLATE, Blocks.CHISELED_SANDSTONE
    );
    private static final Set<Block> MASONRY_STAIRS = Set.of(
            Blocks.COBBLESTONE_STAIRS, Blocks.MOSSY_COBBLESTONE_STAIRS, Blocks.STONE_BRICK_STAIRS,
            Blocks.DEEPSLATE_BRICK_STAIRS, Blocks.SANDSTONE_STAIRS, Blocks.SMOOTH_SANDSTONE_STAIRS,
            Blocks.POLISHED_ANDESITE_STAIRS
    );
    private static final Set<Block> MASONRY_SLABS = Set.of(
            Blocks.COBBLESTONE_SLAB, Blocks.MOSSY_COBBLESTONE_SLAB, Blocks.STONE_BRICK_SLAB,
            Blocks.DEEPSLATE_BRICK_SLAB, Blocks.SANDSTONE_SLAB, Blocks.SMOOTH_STONE_SLAB,
            Blocks.POLISHED_ANDESITE_SLAB
    );
    private static final Set<Block> MASONRY_WALLS = Set.of(
            Blocks.COBBLESTONE_WALL, Blocks.MOSSY_COBBLESTONE_WALL, Blocks.STONE_BRICK_WALL,
            Blocks.DEEPSLATE_BRICK_WALL, Blocks.SANDSTONE_WALL
    );

    private record ThemeSet(
            Block plank,
            Block log,
            Block strippedLog,
            Block woodStairs,
            Block woodSlab,
            Block woodFence,
            Block woodFenceGate,
            Block woodDoor,
            Block masonry,
            Block chiseledMasonry,
            Block masonryStairs,
            Block masonrySlab,
            Block masonryWall
    ) {}

    private static final Map<RegionalPalette, ThemeSet> THEMES = Map.of(
            RegionalPalette.OAK_COBBLE, new ThemeSet(
                    Blocks.OAK_PLANKS, Blocks.OAK_LOG, Blocks.STRIPPED_OAK_LOG,
                    Blocks.OAK_STAIRS, Blocks.OAK_SLAB, Blocks.OAK_FENCE, Blocks.OAK_FENCE_GATE, Blocks.OAK_DOOR,
                    Blocks.COBBLESTONE, Blocks.CHISELED_STONE_BRICKS,
                    Blocks.COBBLESTONE_STAIRS, Blocks.COBBLESTONE_SLAB, Blocks.COBBLESTONE_WALL
            ),
            RegionalPalette.SPRUCE_DEEPSLATE, new ThemeSet(
                    Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_LOG, Blocks.STRIPPED_SPRUCE_LOG,
                    Blocks.SPRUCE_STAIRS, Blocks.SPRUCE_SLAB, Blocks.SPRUCE_FENCE, Blocks.SPRUCE_FENCE_GATE, Blocks.SPRUCE_DOOR,
                    Blocks.DEEPSLATE_BRICKS, Blocks.CHISELED_DEEPSLATE,
                    Blocks.DEEPSLATE_BRICK_STAIRS, Blocks.DEEPSLATE_BRICK_SLAB, Blocks.DEEPSLATE_BRICK_WALL
            ),
            RegionalPalette.BIRCH_SANDSTONE, new ThemeSet(
                    Blocks.BIRCH_PLANKS, Blocks.BIRCH_LOG, Blocks.STRIPPED_BIRCH_LOG,
                    Blocks.BIRCH_STAIRS, Blocks.BIRCH_SLAB, Blocks.BIRCH_FENCE, Blocks.BIRCH_FENCE_GATE, Blocks.BIRCH_DOOR,
                    Blocks.SANDSTONE, Blocks.CHISELED_SANDSTONE,
                    Blocks.SANDSTONE_STAIRS, Blocks.SANDSTONE_SLAB, Blocks.SANDSTONE_WALL
            ),
            RegionalPalette.DARK_OAK_STONE_BRICK, new ThemeSet(
                    Blocks.DARK_OAK_PLANKS, Blocks.DARK_OAK_LOG, Blocks.STRIPPED_DARK_OAK_LOG,
                    Blocks.DARK_OAK_STAIRS, Blocks.DARK_OAK_SLAB, Blocks.DARK_OAK_FENCE, Blocks.DARK_OAK_FENCE_GATE, Blocks.DARK_OAK_DOOR,
                    Blocks.STONE_BRICKS, Blocks.CHISELED_STONE_BRICKS,
                    Blocks.STONE_BRICK_STAIRS, Blocks.STONE_BRICK_SLAB, Blocks.STONE_BRICK_WALL
            )
    );

    private PaletteRemapper() {}

    /**
     * Returns a transformed copy of {@code blueprint} with structural blocks remapped to {@code palette}.
     * When {@code palette} is {@code null} or {@link RegionalPalette#DEFAULT}, returns {@code blueprint} unchanged.
     */
    public static BlueprintDefinition apply(BlueprintDefinition blueprint, @Nullable RegionalPalette palette) {
        Objects.requireNonNull(blueprint, "blueprint");
        if (palette == null || palette == RegionalPalette.DEFAULT) {
            return blueprint;
        }
        ThemeSet theme = THEMES.get(palette);
        if (theme == null) {
            return blueprint;
        }

        Map<BlockPos, BlockState> remapped = new LinkedHashMap<>(blueprint.blocks().size());
        for (Map.Entry<BlockPos, BlockState> entry : blueprint.blocks().entrySet()) {
            remapped.put(entry.getKey(), remapState(entry.getValue(), theme));
        }

        return new BlueprintDefinition(
                blueprint.id(),
                blueprint.displayName(),
                blueprint.category(),
                blueprint.size(),
                blueprint.anchorOffset(),
                blueprint.defaultFacing(),
                blueprint.defaultTerrainPolicy(),
                blueprint.foundationMode(),
                remapped,
                blueprint.markers()
        );
    }

    public static BlockState remapState(BlockState state, @Nullable RegionalPalette palette) {
        Objects.requireNonNull(state, "state");
        if (palette == null || palette == RegionalPalette.DEFAULT) {
            return state;
        }
        ThemeSet theme = THEMES.get(palette);
        return theme != null ? remapState(state, theme) : state;
    }

    private static BlockState remapState(BlockState source, ThemeSet theme) {
        Block block = source.getBlock();
        Block replacement = resolveReplacementBlock(block, theme);
        if (replacement == null || replacement == block) {
            return source;
        }
        return copySharedProperties(source, replacement.defaultBlockState());
    }

    @Nullable
    private static Block resolveReplacementBlock(Block block, ThemeSet theme) {
        if (WOOD_PLANKS.contains(block)) return theme.plank();
        if (WOOD_LOGS.contains(block)) return theme.log();
        if (STRIPPED_WOOD_LOGS.contains(block)) return theme.strippedLog();
        if (WOOD_STAIRS.contains(block)) return theme.woodStairs();
        if (WOOD_SLABS.contains(block)) return theme.woodSlab();
        if (WOOD_FENCES.contains(block)) return theme.woodFence();
        if (WOOD_FENCE_GATES.contains(block)) return theme.woodFenceGate();
        if (WOOD_DOORS.contains(block)) return theme.woodDoor();
        if (MASONRY_BLOCKS.contains(block)) return theme.masonry();
        if (CHISELED_MASONRY_BLOCKS.contains(block)) return theme.chiseledMasonry();
        if (MASONRY_STAIRS.contains(block)) return theme.masonryStairs();
        if (MASONRY_SLABS.contains(block)) return theme.masonrySlab();
        if (MASONRY_WALLS.contains(block)) return theme.masonryWall();
        return null;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static BlockState copySharedProperties(BlockState source, BlockState target) {
        BlockState result = target;
        for (Property prop : source.getProperties()) {
            if (result.hasProperty(prop)) {
                result = result.setValue(prop, source.getValue(prop));
            }
        }
        return result;
    }
}
