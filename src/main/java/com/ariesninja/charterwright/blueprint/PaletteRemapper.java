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
 * to any of the 10 selected {@link RegionalPalette} themes while preserving block-state properties
 * and leaving interior functional blocks (beds, workstations, storage, lighting) intact.
 */
public final class PaletteRemapper {

    private static final Set<Block> WOOD_PLANKS = Set.of(
            Blocks.OAK_PLANKS, Blocks.SPRUCE_PLANKS, Blocks.BIRCH_PLANKS, Blocks.DARK_OAK_PLANKS,
            Blocks.JUNGLE_PLANKS, Blocks.ACACIA_PLANKS, Blocks.MANGROVE_PLANKS, Blocks.CHERRY_PLANKS,
            Blocks.BAMBOO_PLANKS, Blocks.WARPED_PLANKS, Blocks.CRIMSON_PLANKS
    );
    private static final Set<Block> WOOD_LOGS = Set.of(
            Blocks.OAK_LOG, Blocks.SPRUCE_LOG, Blocks.BIRCH_LOG, Blocks.DARK_OAK_LOG,
            Blocks.JUNGLE_LOG, Blocks.ACACIA_LOG, Blocks.MANGROVE_LOG, Blocks.CHERRY_LOG,
            Blocks.BAMBOO_BLOCK, Blocks.WARPED_STEM, Blocks.CRIMSON_STEM
    );
    private static final Set<Block> STRIPPED_WOOD_LOGS = Set.of(
            Blocks.STRIPPED_OAK_LOG, Blocks.STRIPPED_SPRUCE_LOG, Blocks.STRIPPED_BIRCH_LOG,
            Blocks.STRIPPED_DARK_OAK_LOG, Blocks.STRIPPED_JUNGLE_LOG, Blocks.STRIPPED_ACACIA_LOG,
            Blocks.STRIPPED_MANGROVE_LOG, Blocks.STRIPPED_CHERRY_LOG,
            Blocks.STRIPPED_BAMBOO_BLOCK, Blocks.STRIPPED_WARPED_STEM, Blocks.STRIPPED_CRIMSON_STEM
    );
    private static final Set<Block> WOOD_STAIRS = Set.of(
            Blocks.OAK_STAIRS, Blocks.SPRUCE_STAIRS, Blocks.BIRCH_STAIRS, Blocks.DARK_OAK_STAIRS,
            Blocks.JUNGLE_STAIRS, Blocks.ACACIA_STAIRS, Blocks.MANGROVE_STAIRS, Blocks.CHERRY_STAIRS,
            Blocks.BAMBOO_STAIRS, Blocks.WARPED_STAIRS, Blocks.CRIMSON_STAIRS
    );
    private static final Set<Block> WOOD_SLABS = Set.of(
            Blocks.OAK_SLAB, Blocks.SPRUCE_SLAB, Blocks.BIRCH_SLAB, Blocks.DARK_OAK_SLAB,
            Blocks.JUNGLE_SLAB, Blocks.ACACIA_SLAB, Blocks.MANGROVE_SLAB, Blocks.CHERRY_SLAB,
            Blocks.BAMBOO_SLAB, Blocks.WARPED_SLAB, Blocks.CRIMSON_SLAB
    );
    private static final Set<Block> WOOD_FENCES = Set.of(
            Blocks.OAK_FENCE, Blocks.SPRUCE_FENCE, Blocks.BIRCH_FENCE, Blocks.DARK_OAK_FENCE,
            Blocks.JUNGLE_FENCE, Blocks.ACACIA_FENCE, Blocks.MANGROVE_FENCE, Blocks.CHERRY_FENCE,
            Blocks.BAMBOO_FENCE, Blocks.WARPED_FENCE, Blocks.CRIMSON_FENCE
    );
    private static final Set<Block> WOOD_FENCE_GATES = Set.of(
            Blocks.OAK_FENCE_GATE, Blocks.SPRUCE_FENCE_GATE, Blocks.BIRCH_FENCE_GATE, Blocks.DARK_OAK_FENCE_GATE,
            Blocks.JUNGLE_FENCE_GATE, Blocks.ACACIA_FENCE_GATE, Blocks.MANGROVE_FENCE_GATE, Blocks.CHERRY_FENCE_GATE,
            Blocks.BAMBOO_FENCE_GATE, Blocks.WARPED_FENCE_GATE, Blocks.CRIMSON_FENCE_GATE
    );
    private static final Set<Block> WOOD_DOORS = Set.of(
            Blocks.OAK_DOOR, Blocks.SPRUCE_DOOR, Blocks.BIRCH_DOOR, Blocks.DARK_OAK_DOOR,
            Blocks.JUNGLE_DOOR, Blocks.ACACIA_DOOR, Blocks.MANGROVE_DOOR, Blocks.CHERRY_DOOR,
            Blocks.BAMBOO_DOOR, Blocks.WARPED_DOOR, Blocks.CRIMSON_DOOR
    );

    private static final Set<Block> MASONRY_BLOCKS = Set.of(
            Blocks.COBBLESTONE, Blocks.MOSSY_COBBLESTONE, Blocks.STONE_BRICKS,
            Blocks.CRACKED_STONE_BRICKS, Blocks.DEEPSLATE_BRICKS, Blocks.POLISHED_ANDESITE,
            Blocks.SMOOTH_STONE, Blocks.WHITE_TERRACOTTA, Blocks.RED_TERRACOTTA,
            Blocks.SANDSTONE, Blocks.SMOOTH_SANDSTONE,
            Blocks.CALCITE, Blocks.CUT_COPPER, Blocks.TERRACOTTA,
            Blocks.PURPUR_BLOCK, Blocks.PRISMARINE_BRICKS, Blocks.POLISHED_BLACKSTONE_BRICKS
    );
    private static final Set<Block> CHISELED_MASONRY_BLOCKS = Set.of(
            Blocks.CHISELED_STONE_BRICKS, Blocks.CHISELED_DEEPSLATE, Blocks.CHISELED_SANDSTONE,
            Blocks.SMOOTH_QUARTZ, Blocks.OXIDIZED_CUT_COPPER, Blocks.MUD_BRICKS,
            Blocks.PURPUR_PILLAR, Blocks.DARK_PRISMARINE, Blocks.GILDED_BLACKSTONE
    );
    private static final Set<Block> MASONRY_STAIRS = Set.of(
            Blocks.COBBLESTONE_STAIRS, Blocks.MOSSY_COBBLESTONE_STAIRS, Blocks.STONE_BRICK_STAIRS,
            Blocks.DEEPSLATE_BRICK_STAIRS, Blocks.SANDSTONE_STAIRS, Blocks.SMOOTH_SANDSTONE_STAIRS,
            Blocks.POLISHED_ANDESITE_STAIRS, Blocks.CUT_COPPER_STAIRS, Blocks.RED_SANDSTONE_STAIRS,
            Blocks.PURPUR_STAIRS, Blocks.PRISMARINE_BRICK_STAIRS, Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS
    );
    private static final Set<Block> MASONRY_SLABS = Set.of(
            Blocks.COBBLESTONE_SLAB, Blocks.MOSSY_COBBLESTONE_SLAB, Blocks.STONE_BRICK_SLAB,
            Blocks.DEEPSLATE_BRICK_SLAB, Blocks.SANDSTONE_SLAB, Blocks.SMOOTH_STONE_SLAB,
            Blocks.POLISHED_ANDESITE_SLAB, Blocks.CUT_COPPER_SLAB, Blocks.RED_SANDSTONE_SLAB,
            Blocks.PURPUR_SLAB, Blocks.PRISMARINE_BRICK_SLAB, Blocks.POLISHED_BLACKSTONE_BRICK_SLAB
    );
    private static final Set<Block> MASONRY_WALLS = Set.of(
            Blocks.COBBLESTONE_WALL, Blocks.MOSSY_COBBLESTONE_WALL, Blocks.STONE_BRICK_WALL,
            Blocks.DEEPSLATE_BRICK_WALL, Blocks.SANDSTONE_WALL,
            Blocks.ANDESITE_WALL, Blocks.MUD_BRICK_WALL, Blocks.RED_SANDSTONE_WALL,
            Blocks.END_STONE_BRICK_WALL, Blocks.PRISMARINE_WALL, Blocks.POLISHED_BLACKSTONE_BRICK_WALL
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

    private static final Map<RegionalPalette, ThemeSet> THEMES = Map.ofEntries(
            Map.entry(RegionalPalette.OAK_COBBLE, new ThemeSet(
                    Blocks.OAK_PLANKS, Blocks.OAK_LOG, Blocks.STRIPPED_OAK_LOG,
                    Blocks.OAK_STAIRS, Blocks.OAK_SLAB, Blocks.OAK_FENCE, Blocks.OAK_FENCE_GATE, Blocks.OAK_DOOR,
                    Blocks.COBBLESTONE, Blocks.CHISELED_STONE_BRICKS,
                    Blocks.COBBLESTONE_STAIRS, Blocks.COBBLESTONE_SLAB, Blocks.COBBLESTONE_WALL
            )),
            Map.entry(RegionalPalette.SPRUCE_DEEPSLATE, new ThemeSet(
                    Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_LOG, Blocks.STRIPPED_SPRUCE_LOG,
                    Blocks.SPRUCE_STAIRS, Blocks.SPRUCE_SLAB, Blocks.SPRUCE_FENCE, Blocks.SPRUCE_FENCE_GATE, Blocks.SPRUCE_DOOR,
                    Blocks.DEEPSLATE_BRICKS, Blocks.CHISELED_DEEPSLATE,
                    Blocks.DEEPSLATE_BRICK_STAIRS, Blocks.DEEPSLATE_BRICK_SLAB, Blocks.DEEPSLATE_BRICK_WALL
            )),
            Map.entry(RegionalPalette.BIRCH_SANDSTONE, new ThemeSet(
                    Blocks.BIRCH_PLANKS, Blocks.BIRCH_LOG, Blocks.STRIPPED_BIRCH_LOG,
                    Blocks.BIRCH_STAIRS, Blocks.BIRCH_SLAB, Blocks.BIRCH_FENCE, Blocks.BIRCH_FENCE_GATE, Blocks.BIRCH_DOOR,
                    Blocks.SANDSTONE, Blocks.CHISELED_SANDSTONE,
                    Blocks.SANDSTONE_STAIRS, Blocks.SANDSTONE_SLAB, Blocks.SANDSTONE_WALL
            )),
            Map.entry(RegionalPalette.DARK_OAK_STONE_BRICK, new ThemeSet(
                    Blocks.DARK_OAK_PLANKS, Blocks.DARK_OAK_LOG, Blocks.STRIPPED_DARK_OAK_LOG,
                    Blocks.DARK_OAK_STAIRS, Blocks.DARK_OAK_SLAB, Blocks.DARK_OAK_FENCE, Blocks.DARK_OAK_FENCE_GATE, Blocks.DARK_OAK_DOOR,
                    Blocks.STONE_BRICKS, Blocks.CHISELED_STONE_BRICKS,
                    Blocks.STONE_BRICK_STAIRS, Blocks.STONE_BRICK_SLAB, Blocks.STONE_BRICK_WALL
            )),
            Map.entry(RegionalPalette.CHERRY_CALCITE, new ThemeSet(
                    Blocks.CHERRY_PLANKS, Blocks.CHERRY_LOG, Blocks.STRIPPED_CHERRY_LOG,
                    Blocks.CHERRY_STAIRS, Blocks.CHERRY_SLAB, Blocks.CHERRY_FENCE, Blocks.CHERRY_FENCE_GATE, Blocks.CHERRY_DOOR,
                    Blocks.CALCITE, Blocks.SMOOTH_QUARTZ,
                    Blocks.POLISHED_ANDESITE_STAIRS, Blocks.POLISHED_ANDESITE_SLAB, Blocks.ANDESITE_WALL
            )),
            Map.entry(RegionalPalette.MANGROVE_COPPER, new ThemeSet(
                    Blocks.MANGROVE_PLANKS, Blocks.MANGROVE_LOG, Blocks.STRIPPED_MANGROVE_LOG,
                    Blocks.MANGROVE_STAIRS, Blocks.MANGROVE_SLAB, Blocks.MANGROVE_FENCE, Blocks.MANGROVE_FENCE_GATE, Blocks.MANGROVE_DOOR,
                    Blocks.CUT_COPPER, Blocks.OXIDIZED_CUT_COPPER,
                    Blocks.CUT_COPPER_STAIRS, Blocks.CUT_COPPER_SLAB, Blocks.MUD_BRICK_WALL
            )),
            Map.entry(RegionalPalette.ACACIA_TERRACOTTA, new ThemeSet(
                    Blocks.ACACIA_PLANKS, Blocks.ACACIA_LOG, Blocks.STRIPPED_ACACIA_LOG,
                    Blocks.ACACIA_STAIRS, Blocks.ACACIA_SLAB, Blocks.ACACIA_FENCE, Blocks.ACACIA_FENCE_GATE, Blocks.ACACIA_DOOR,
                    Blocks.TERRACOTTA, Blocks.RED_TERRACOTTA,
                    Blocks.RED_SANDSTONE_STAIRS, Blocks.RED_SANDSTONE_SLAB, Blocks.RED_SANDSTONE_WALL
            )),
            Map.entry(RegionalPalette.BAMBOO_PURPUR, new ThemeSet(
                    Blocks.BAMBOO_PLANKS, Blocks.BAMBOO_BLOCK, Blocks.STRIPPED_BAMBOO_BLOCK,
                    Blocks.BAMBOO_STAIRS, Blocks.BAMBOO_SLAB, Blocks.BAMBOO_FENCE, Blocks.BAMBOO_FENCE_GATE, Blocks.BAMBOO_DOOR,
                    Blocks.PURPUR_BLOCK, Blocks.PURPUR_PILLAR,
                    Blocks.PURPUR_STAIRS, Blocks.PURPUR_SLAB, Blocks.END_STONE_BRICK_WALL
            )),
            Map.entry(RegionalPalette.WARPED_PRISMARINE, new ThemeSet(
                    Blocks.WARPED_PLANKS, Blocks.WARPED_STEM, Blocks.STRIPPED_WARPED_STEM,
                    Blocks.WARPED_STAIRS, Blocks.WARPED_SLAB, Blocks.WARPED_FENCE, Blocks.WARPED_FENCE_GATE, Blocks.WARPED_DOOR,
                    Blocks.PRISMARINE_BRICKS, Blocks.DARK_PRISMARINE,
                    Blocks.PRISMARINE_BRICK_STAIRS, Blocks.PRISMARINE_BRICK_SLAB, Blocks.PRISMARINE_WALL
            )),
            Map.entry(RegionalPalette.CRIMSON_BLACKSTONE, new ThemeSet(
                    Blocks.CRIMSON_PLANKS, Blocks.CRIMSON_STEM, Blocks.STRIPPED_CRIMSON_STEM,
                    Blocks.CRIMSON_STAIRS, Blocks.CRIMSON_SLAB, Blocks.CRIMSON_FENCE, Blocks.CRIMSON_FENCE_GATE, Blocks.CRIMSON_DOOR,
                    Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.GILDED_BLACKSTONE,
                    Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS, Blocks.POLISHED_BLACKSTONE_BRICK_SLAB, Blocks.POLISHED_BLACKSTONE_BRICK_WALL
            )),
            Map.entry(RegionalPalette.PROGRAMMER_ART_HERITAGE, new ThemeSet(
                    Blocks.OAK_PLANKS, Blocks.OAK_LOG, Blocks.STRIPPED_OAK_LOG,
                    Blocks.OAK_STAIRS, Blocks.OAK_SLAB, Blocks.OAK_FENCE, Blocks.OAK_FENCE_GATE, Blocks.OAK_DOOR,
                    Blocks.MOSSY_COBBLESTONE, Blocks.BRICKS,
                    Blocks.MOSSY_COBBLESTONE_STAIRS, Blocks.MOSSY_COBBLESTONE_SLAB, Blocks.MOSSY_COBBLESTONE_WALL
            )),
            Map.entry(RegionalPalette.HIGH_CONTRAST_CITADEL, new ThemeSet(
                    Blocks.BIRCH_PLANKS, Blocks.BIRCH_LOG, Blocks.STRIPPED_BIRCH_LOG,
                    Blocks.BIRCH_STAIRS, Blocks.BIRCH_SLAB, Blocks.BIRCH_FENCE, Blocks.BIRCH_FENCE_GATE, Blocks.BIRCH_DOOR,
                    Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.QUARTZ_BLOCK,
                    Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS, Blocks.POLISHED_BLACKSTONE_BRICK_SLAB, Blocks.POLISHED_BLACKSTONE_BRICK_WALL
            )),
            Map.entry(RegionalPalette.WINTER_DROP_FROST, new ThemeSet(
                    Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_LOG, Blocks.STRIPPED_SPRUCE_LOG,
                    Blocks.SPRUCE_STAIRS, Blocks.SPRUCE_SLAB, Blocks.SPRUCE_FENCE, Blocks.SPRUCE_FENCE_GATE, Blocks.SPRUCE_DOOR,
                    Blocks.CALCITE, Blocks.DEEPSLATE_BRICKS,
                    Blocks.DEEPSLATE_BRICK_STAIRS, Blocks.DEEPSLATE_BRICK_SLAB, Blocks.DEEPSLATE_BRICK_WALL
            )),
            Map.entry(RegionalPalette.TRADE_REBALANCE_GUILD, new ThemeSet(
                    Blocks.JUNGLE_PLANKS, Blocks.JUNGLE_LOG, Blocks.STRIPPED_JUNGLE_LOG,
                    Blocks.JUNGLE_STAIRS, Blocks.JUNGLE_SLAB, Blocks.JUNGLE_FENCE, Blocks.JUNGLE_FENCE_GATE, Blocks.JUNGLE_DOOR,
                    Blocks.MUD_BRICKS, Blocks.CUT_COPPER,
                    Blocks.MUD_BRICK_STAIRS, Blocks.MUD_BRICK_SLAB, Blocks.MUD_BRICK_WALL
            ))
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
