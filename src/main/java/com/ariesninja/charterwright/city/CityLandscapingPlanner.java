package com.ariesninja.charterwright.city;

import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.city.RoadNetworkPlanner.RoadBlockOp;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Generates non-overlapping outdoor city landscaping & decorative props (courtyard wells,
 * sculpted trees, street benches, flower beds, hedges, and market cargo clusters) anchored
 * strictly inside open plaza margins and yard pockets without blocking roads, gates, or doors.
 */
public final class CityLandscapingPlanner {

    private CityLandscapingPlanner() {}

    public record LandscapingResult(
            List<RoadBlockOp> decorBlocks,
            List<BlockPos> groundCells
    ) {
        public LandscapingResult {
            decorBlocks = decorBlocks == null ? List.of() : List.copyOf(decorBlocks);
            groundCells = groundCells == null ? List.of() : List.copyOf(groundCells);
        }
    }

    private record DecorPalette(
            BlockState stoneCurb,
            BlockState slabRoof,
            BlockState fencePost,
            BlockState benchStair,
            BlockState treeLog,
            BlockState treeLeaves,
            BlockState hedgeLeaves,
            BlockState primaryFlower,
            BlockState accentFlower
    ) {
        static DecorPalette forPalette(@Nullable RegionalPalette palette) {
            RegionalPalette effective = palette != null ? palette : RegionalPalette.DEFAULT;
            return switch (effective) {
                case DEFAULT, OAK_COBBLE -> new DecorPalette(
                        Blocks.STONE_BRICKS.defaultBlockState(),
                        Blocks.OAK_SLAB.defaultBlockState(),
                        Blocks.OAK_FENCE.defaultBlockState(),
                        Blocks.OAK_STAIRS.defaultBlockState(),
                        Blocks.OAK_LOG.defaultBlockState(),
                        persistentLeaves(Blocks.OAK_LEAVES.defaultBlockState()),
                        persistentLeaves(Blocks.AZALEA_LEAVES.defaultBlockState()),
                        Blocks.POPPY.defaultBlockState(),
                        Blocks.DANDELION.defaultBlockState()
                );
                case SPRUCE_DEEPSLATE -> new DecorPalette(
                        Blocks.DEEPSLATE_BRICKS.defaultBlockState(),
                        Blocks.SPRUCE_SLAB.defaultBlockState(),
                        Blocks.SPRUCE_FENCE.defaultBlockState(),
                        Blocks.SPRUCE_STAIRS.defaultBlockState(),
                        Blocks.SPRUCE_LOG.defaultBlockState(),
                        persistentLeaves(Blocks.SPRUCE_LEAVES.defaultBlockState()),
                        persistentLeaves(Blocks.SPRUCE_LEAVES.defaultBlockState()),
                        Blocks.CORNFLOWER.defaultBlockState(),
                        Blocks.LILY_OF_THE_VALLEY.defaultBlockState()
                );
                case BIRCH_SANDSTONE -> new DecorPalette(
                        Blocks.CUT_SANDSTONE.defaultBlockState(),
                        Blocks.BIRCH_SLAB.defaultBlockState(),
                        Blocks.BIRCH_FENCE.defaultBlockState(),
                        Blocks.BIRCH_STAIRS.defaultBlockState(),
                        Blocks.BIRCH_LOG.defaultBlockState(),
                        persistentLeaves(Blocks.BIRCH_LEAVES.defaultBlockState()),
                        persistentLeaves(Blocks.FLOWERING_AZALEA_LEAVES.defaultBlockState()),
                        Blocks.AZURE_BLUET.defaultBlockState(),
                        Blocks.OXEYE_DAISY.defaultBlockState()
                );
                case DARK_OAK_STONE_BRICK -> new DecorPalette(
                        Blocks.STONE_BRICKS.defaultBlockState(),
                        Blocks.DARK_OAK_SLAB.defaultBlockState(),
                        Blocks.DARK_OAK_FENCE.defaultBlockState(),
                        Blocks.DARK_OAK_STAIRS.defaultBlockState(),
                        Blocks.DARK_OAK_LOG.defaultBlockState(),
                        persistentLeaves(Blocks.DARK_OAK_LEAVES.defaultBlockState()),
                        persistentLeaves(Blocks.OAK_LEAVES.defaultBlockState()),
                        Blocks.ALLIUM.defaultBlockState(),
                        Blocks.CORNFLOWER.defaultBlockState()
                );
                case CHERRY_CALCITE -> new DecorPalette(
                        Blocks.CALCITE.defaultBlockState(),
                        Blocks.CHERRY_SLAB.defaultBlockState(),
                        Blocks.CHERRY_FENCE.defaultBlockState(),
                        Blocks.CHERRY_STAIRS.defaultBlockState(),
                        Blocks.CHERRY_LOG.defaultBlockState(),
                        persistentLeaves(Blocks.CHERRY_LEAVES.defaultBlockState()),
                        persistentLeaves(Blocks.FLOWERING_AZALEA_LEAVES.defaultBlockState()),
                        Blocks.PINK_TULIP.defaultBlockState(),
                        Blocks.WHITE_TULIP.defaultBlockState()
                );
                case MANGROVE_COPPER -> new DecorPalette(
                        Blocks.CUT_COPPER.defaultBlockState(),
                        Blocks.MANGROVE_SLAB.defaultBlockState(),
                        Blocks.MANGROVE_FENCE.defaultBlockState(),
                        Blocks.MANGROVE_STAIRS.defaultBlockState(),
                        Blocks.MANGROVE_LOG.defaultBlockState(),
                        persistentLeaves(Blocks.MANGROVE_LEAVES.defaultBlockState()),
                        persistentLeaves(Blocks.AZALEA_LEAVES.defaultBlockState()),
                        Blocks.RED_TULIP.defaultBlockState(),
                        Blocks.ORANGE_TULIP.defaultBlockState()
                );
                case ACACIA_TERRACOTTA -> new DecorPalette(
                        Blocks.BRICKS.defaultBlockState(),
                        Blocks.ACACIA_SLAB.defaultBlockState(),
                        Blocks.ACACIA_FENCE.defaultBlockState(),
                        Blocks.ACACIA_STAIRS.defaultBlockState(),
                        Blocks.ACACIA_LOG.defaultBlockState(),
                        persistentLeaves(Blocks.ACACIA_LEAVES.defaultBlockState()),
                        persistentLeaves(Blocks.OAK_LEAVES.defaultBlockState()),
                        Blocks.ORANGE_TULIP.defaultBlockState(),
                        Blocks.DANDELION.defaultBlockState()
                );
                case BAMBOO_PURPUR -> new DecorPalette(
                        Blocks.PURPUR_BLOCK.defaultBlockState(),
                        Blocks.BAMBOO_SLAB.defaultBlockState(),
                        Blocks.BAMBOO_FENCE.defaultBlockState(),
                        Blocks.BAMBOO_STAIRS.defaultBlockState(),
                        Blocks.OAK_LOG.defaultBlockState(),
                        persistentLeaves(Blocks.FLOWERING_AZALEA_LEAVES.defaultBlockState()),
                        persistentLeaves(Blocks.AZALEA_LEAVES.defaultBlockState()),
                        Blocks.ALLIUM.defaultBlockState(),
                        Blocks.CORNFLOWER.defaultBlockState()
                );
                case WARPED_PRISMARINE -> new DecorPalette(
                        Blocks.PRISMARINE_BRICKS.defaultBlockState(),
                        Blocks.WARPED_SLAB.defaultBlockState(),
                        Blocks.WARPED_FENCE.defaultBlockState(),
                        Blocks.WARPED_STAIRS.defaultBlockState(),
                        Blocks.BIRCH_LOG.defaultBlockState(),
                        persistentLeaves(Blocks.AZALEA_LEAVES.defaultBlockState()),
                        persistentLeaves(Blocks.SPRUCE_LEAVES.defaultBlockState()),
                        Blocks.BLUE_ORCHID.defaultBlockState(),
                        Blocks.CORNFLOWER.defaultBlockState()
                );
                case CRIMSON_BLACKSTONE -> new DecorPalette(
                        Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState(),
                        Blocks.CRIMSON_SLAB.defaultBlockState(),
                        Blocks.CRIMSON_FENCE.defaultBlockState(),
                        Blocks.CRIMSON_STAIRS.defaultBlockState(),
                        Blocks.DARK_OAK_LOG.defaultBlockState(),
                        persistentLeaves(Blocks.DARK_OAK_LEAVES.defaultBlockState()),
                        persistentLeaves(Blocks.MANGROVE_LEAVES.defaultBlockState()),
                        Blocks.POPPY.defaultBlockState(),
                        Blocks.RED_TULIP.defaultBlockState()
                );
                case PROGRAMMER_ART_HERITAGE -> new DecorPalette(
                        Blocks.MOSSY_COBBLESTONE.defaultBlockState(),
                        Blocks.OAK_SLAB.defaultBlockState(),
                        Blocks.OAK_FENCE.defaultBlockState(),
                        Blocks.OAK_STAIRS.defaultBlockState(),
                        Blocks.OAK_LOG.defaultBlockState(),
                        persistentLeaves(Blocks.OAK_LEAVES.defaultBlockState()),
                        persistentLeaves(Blocks.OAK_LEAVES.defaultBlockState()),
                        Blocks.POPPY.defaultBlockState(),
                        Blocks.DANDELION.defaultBlockState()
                );
                case HIGH_CONTRAST_CITADEL -> new DecorPalette(
                        Blocks.QUARTZ_BLOCK.defaultBlockState(),
                        Blocks.BIRCH_SLAB.defaultBlockState(),
                        Blocks.BIRCH_FENCE.defaultBlockState(),
                        Blocks.BIRCH_STAIRS.defaultBlockState(),
                        Blocks.BIRCH_LOG.defaultBlockState(),
                        persistentLeaves(Blocks.BIRCH_LEAVES.defaultBlockState()),
                        persistentLeaves(Blocks.CHERRY_LEAVES.defaultBlockState()),
                        Blocks.OXEYE_DAISY.defaultBlockState(),
                        Blocks.BLUE_ORCHID.defaultBlockState()
                );
                case WINTER_DROP_FROST -> new DecorPalette(
                        Blocks.CALCITE.defaultBlockState(),
                        Blocks.SPRUCE_SLAB.defaultBlockState(),
                        Blocks.SPRUCE_FENCE.defaultBlockState(),
                        Blocks.SPRUCE_STAIRS.defaultBlockState(),
                        Blocks.SPRUCE_LOG.defaultBlockState(),
                        persistentLeaves(Blocks.SPRUCE_LEAVES.defaultBlockState()),
                        persistentLeaves(Blocks.AZALEA_LEAVES.defaultBlockState()),
                        Blocks.WHITE_TULIP.defaultBlockState(),
                        Blocks.LILY_OF_THE_VALLEY.defaultBlockState()
                );
                case TRADE_REBALANCE_GUILD -> new DecorPalette(
                        Blocks.MUD_BRICKS.defaultBlockState(),
                        Blocks.JUNGLE_SLAB.defaultBlockState(),
                        Blocks.JUNGLE_FENCE.defaultBlockState(),
                        Blocks.JUNGLE_STAIRS.defaultBlockState(),
                        Blocks.JUNGLE_LOG.defaultBlockState(),
                        persistentLeaves(Blocks.JUNGLE_LEAVES.defaultBlockState()),
                        persistentLeaves(Blocks.FLOWERING_AZALEA_LEAVES.defaultBlockState()),
                        Blocks.ORANGE_TULIP.defaultBlockState(),
                        Blocks.ALLIUM.defaultBlockState()
                );
            };
        }

        private static BlockState persistentLeaves(BlockState state) {
            return state.hasProperty(LeavesBlock.PERSISTENT)
                    ? state.setValue(LeavesBlock.PERSISTENT, true)
                    : state;
        }
    }

    public static LandscapingResult planOutdoorDecor(
            BlockPos centerOrigin,
            BoundingBox cityBounds,
            List<ZonedLot> lots,
            Set<BlockPos> roadXZFootprint,
            Set<BlockPos> occupiedDecor,
            int halfRoadNeg,
            int halfRoadPos,
            @Nullable RegionalPalette palette,
            boolean includePerimeterWall
    ) {
        Objects.requireNonNull(centerOrigin, "centerOrigin");
        Objects.requireNonNull(cityBounds, "cityBounds");
        Objects.requireNonNull(lots, "lots");
        Objects.requireNonNull(roadXZFootprint, "roadXZFootprint");
        Objects.requireNonNull(occupiedDecor, "occupiedDecor");

        int cx = centerOrigin.getX();
        int cz = centerOrigin.getZ();
        int groundY = centerOrigin.getY();
        int surfaceY = groundY - 1;
        int wallInset = includePerimeterWall ? 2 : 1;
        int avenueClear = Math.max(halfRoadNeg, halfRoadPos) + 2;
        int span = Math.min(cityBounds.getXSpan(), cityBounds.getZSpan());
        DecorPalette dp = DecorPalette.forPalette(palette);

        Map<BlockPos, RoadBlockOp> blockMap = new LinkedHashMap<>();
        Set<BlockPos> placedXZ = new LinkedHashSet<>();

        // 1. Courtyard stone & timber wells near plaza quadrants
        int maxWells = span >= 100 ? 2 : 1;
        placeCourtyardWells(cx, cz, groundY, surfaceY, cityBounds, wallInset, avenueClear, lots,
                roadXZFootprint, occupiedDecor, placedXZ, blockMap, dp, maxWells);

        // 2. Sculpted trees strictly clear of buildings, roads, lamps, and gates
        int maxTrees = span >= 120 ? 8 : (span >= 80 ? 5 : 3);
        placeSculptedTrees(cx, cz, groundY, surfaceY, cityBounds, wallInset, avenueClear, lots,
                roadXZFootprint, occupiedDecor, placedXZ, blockMap, dp, maxTrees);

        // 3. Avenue-facing resting benches
        int maxBenches = span >= 112 ? 6 : (span >= 76 ? 4 : 2);
        placeAvenueBenches(cx, cz, groundY, surfaceY, cityBounds, wallInset, avenueClear, lots,
                roadXZFootprint, occupiedDecor, placedXZ, blockMap, dp, maxBenches);

        // 4. Market & artisan district cargo clusters (barrels, hay bales, chests)
        int maxCargo = span >= 96 ? 4 : 2;
        placeMarketCargoClusters(cx, cz, groundY, surfaceY, cityBounds, wallInset, avenueClear, lots,
                roadXZFootprint, occupiedDecor, placedXZ, blockMap, dp, maxCargo);

        // 5. Flower beds and clipped foliage shrubs across remaining open lawns
        int maxBeds = span >= 120 ? 14 : (span >= 80 ? 9 : 5);
        placeFlowerBedsAndShrubs(cx, cz, groundY, surfaceY, cityBounds, wallInset, avenueClear, lots,
                roadXZFootprint, occupiedDecor, placedXZ, blockMap, dp, maxBeds);

        // Sort operations so solid structural supports precede lamps/secondary props, then bottom-up
        List<RoadBlockOp> ordered = new ArrayList<>(blockMap.values());
        ordered.sort(Comparator
                .comparing((RoadBlockOp op) -> op.isLamp()
                        || com.ariesninja.charterwright.engine.PlacementSorter.isSecondaryPassBlock(op.state()))
                .thenComparingInt(op -> op.pos().getY())
                .thenComparingInt(op -> op.pos().getX())
                .thenComparingInt(op -> op.pos().getZ()));

        return new LandscapingResult(ordered, new ArrayList<>(placedXZ));
    }

    private static void placeCourtyardWells(
            int cx, int cz, int groundY, int surfaceY,
            BoundingBox cityBounds, int wallInset, int avenueClear,
            List<ZonedLot> lots, Set<BlockPos> roadXZ, Set<BlockPos> occupiedDecor,
            Set<BlockPos> placedXZ, Map<BlockPos, RoadBlockOp> blockMap, DecorPalette dp, int maxWells
    ) {
        int[][] quadrants = {{1, 1}, {-1, -1}, {1, -1}, {-1, 1}};
        int placed = 0;
        for (int[] q : quadrants) {
            if (placed >= maxWells) {
                break;
            }
            boolean found = false;
            for (int dist = 8; dist <= 22 && !found; dist += 2) {
                for (int dx = -2; dx <= 2 && !found; dx += 2) {
                    int fx = cx + q[0] * (dist + dx);
                    int fz = cz + q[1] * dist;
                    if (!isRectOpen(fx - 1, fz - 1, fx + 1, fz + 1, groundY, cityBounds, wallInset,
                            cx, cz, avenueClear, lots, roadXZ, occupiedDecor, 1, 2)) {
                        continue;
                    }
                    // Reserve 3x3 base + place enclosed fountain well (glazed top + solid curb so NPCs/players never fall in)
                    for (int x = fx - 1; x <= fx + 1; x++) {
                        for (int z = fz - 1; z <= fz + 1; z++) {
                            claimGroundCell(x, groundY, z, occupiedDecor, placedXZ);
                            putOp(blockMap, new BlockPos(x, surfaceY - 1, z), dp.stoneCurb(), false);
                            boolean center = (x == fx && z == fz);
                            putOp(blockMap, new BlockPos(x, surfaceY, z),
                                    center ? Blocks.WATER.defaultBlockState() : dp.stoneCurb(), false);
                            putOp(blockMap, new BlockPos(x, groundY, z),
                                    center ? Blocks.LIGHT_BLUE_STAINED_GLASS.defaultBlockState() : dp.stoneCurb(), false);
                            putOp(blockMap, new BlockPos(x, groundY + 3, z), dp.slabRoof(), false);
                        }
                    }
                    // Corner canopy posts
                    for (int[] c : new int[][]{{fx - 1, fz - 1}, {fx + 1, fz + 1}}) {
                        putOp(blockMap, new BlockPos(c[0], groundY + 1, c[1]), dp.fencePost(), false);
                        putOp(blockMap, new BlockPos(c[0], groundY + 2, c[1]), dp.fencePost(), false);
                    }
                    putOp(blockMap, new BlockPos(fx, groundY + 2, fz),
                            Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true), true);
                    placed++;
                    found = true;
                }
            }
        }
    }

    private static void placeSculptedTrees(
            int cx, int cz, int groundY, int surfaceY,
            BoundingBox cityBounds, int wallInset, int avenueClear,
            List<ZonedLot> lots, Set<BlockPos> roadXZ, Set<BlockPos> occupiedDecor,
            Set<BlockPos> placedXZ, Map<BlockPos, RoadBlockOp> blockMap, DecorPalette dp, int maxTrees
    ) {
        int placed = 0;
        int minX = cityBounds.minX() + wallInset + 2;
        int maxX = cityBounds.maxX() - wallInset - 2;
        int minZ = cityBounds.minZ() + wallInset + 2;
        int maxZ = cityBounds.maxZ() - wallInset - 2;

        for (int z = minZ; z <= maxZ && placed < maxTrees; z += 9) {
            for (int x = minX; x <= maxX && placed < maxTrees; x += 9) {
                int tx = x + ((Math.abs(z) % 3) == 0 ? 1 : -1);
                int tz = z + ((Math.abs(x) % 3) == 0 ? 1 : -1);
                if (!isRectOpen(tx - 1, tz - 1, tx + 1, tz + 1, groundY, cityBounds, wallInset,
                        cx, cz, avenueClear, lots, roadXZ, occupiedDecor, 1, 2)) {
                    continue;
                }
                for (int lx = tx - 1; lx <= tx + 1; lx++) {
                    for (int lz = tz - 1; lz <= tz + 1; lz++) {
                        claimGroundCell(lx, groundY, lz, occupiedDecor, placedXZ);
                    }
                }
                // Turf base under trunk
                putOp(blockMap, new BlockPos(tx, surfaceY, tz), Blocks.GRASS_BLOCK.defaultBlockState(), false);
                for (int dy = 0; dy <= 3; dy++) {
                    putOp(blockMap, new BlockPos(tx, groundY + dy, tz), dp.treeLog(), false);
                }
                // Lush persistent canopy (radius 1 inside verified 3x3 clearance)
                for (int lx = tx - 1; lx <= tx + 1; lx++) {
                    for (int lz = tz - 1; lz <= tz + 1; lz++) {
                        if (lx != tx || lz != tz) {
                            putOp(blockMap, new BlockPos(lx, groundY + 3, lz), dp.treeLeaves(), false);
                        }
                        if (Math.abs(lx - tx) + Math.abs(lz - tz) <= 1) {
                            putOp(blockMap, new BlockPos(lx, groundY + 4, lz), dp.treeLeaves(), false);
                        }
                    }
                }
                putOp(blockMap, new BlockPos(tx, groundY + 5, tz), dp.treeLeaves(), false);
                placed++;
            }
        }
    }

    private static void placeAvenueBenches(
            int cx, int cz, int groundY, int surfaceY,
            BoundingBox cityBounds, int wallInset, int avenueClear,
            List<ZonedLot> lots, Set<BlockPos> roadXZ, Set<BlockPos> occupiedDecor,
            Set<BlockPos> placedXZ, Map<BlockPos, RoadBlockOp> blockMap, DecorPalette dp, int maxBenches
    ) {
        int placed = 0;
        int maxReach = Math.min(cityBounds.getXSpan(), cityBounds.getZSpan()) / 2 - wallInset - 3;
        for (int offset = 10; offset <= maxReach && placed < maxBenches; offset += 14) {
            // West curb side along North/South avenue (stairs face EAST toward road)
            placed += tryPlaceTwoWideBench(cx - avenueClear - 1, cz - offset, true, Direction.EAST,
                    groundY, surfaceY, cityBounds, wallInset, cx, cz, avenueClear, lots, roadXZ,
                    occupiedDecor, placedXZ, blockMap, dp) ? 1 : 0;
            if (placed >= maxBenches) break;
            // East curb side along South avenue (stairs face WEST toward road)
            placed += tryPlaceTwoWideBench(cx + avenueClear + 1, cz + offset, true, Direction.WEST,
                    groundY, surfaceY, cityBounds, wallInset, cx, cz, avenueClear, lots, roadXZ,
                    occupiedDecor, placedXZ, blockMap, dp) ? 1 : 0;
            if (placed >= maxBenches) break;
            // North curb side along East/West avenue (stairs face SOUTH toward road)
            placed += tryPlaceTwoWideBench(cx + offset, cz - avenueClear - 1, false, Direction.SOUTH,
                    groundY, surfaceY, cityBounds, wallInset, cx, cz, avenueClear, lots, roadXZ,
                    occupiedDecor, placedXZ, blockMap, dp) ? 1 : 0;
            if (placed >= maxBenches) break;
            // South curb side along West avenue (stairs face NORTH toward road)
            placed += tryPlaceTwoWideBench(cx - offset, cz + avenueClear + 1, false, Direction.NORTH,
                    groundY, surfaceY, cityBounds, wallInset, cx, cz, avenueClear, lots, roadXZ,
                    occupiedDecor, placedXZ, blockMap, dp) ? 1 : 0;
        }
    }

    private static boolean tryPlaceTwoWideBench(
            int x, int z, boolean alongZ, Direction facing,
            int groundY, int surfaceY, BoundingBox cityBounds, int wallInset,
            int cx, int cz, int avenueClear, List<ZonedLot> lots,
            Set<BlockPos> roadXZ, Set<BlockPos> occupiedDecor,
            Set<BlockPos> placedXZ, Map<BlockPos, RoadBlockOp> blockMap, DecorPalette dp
    ) {
        int x2 = alongZ ? x : x + 1;
        int z2 = alongZ ? z + 1 : z;
        if (!isRectOpen(x, z, x2, z2, groundY, cityBounds, wallInset,
                cx, cz, avenueClear, lots, roadXZ, occupiedDecor, 1, 2)) {
            return false;
        }
        BlockState stairState = dp.benchStair()
                .setValue(StairBlock.FACING, facing)
                .setValue(StairBlock.HALF, Half.BOTTOM);
        claimGroundCell(x, groundY, z, occupiedDecor, placedXZ);
        claimGroundCell(x2, groundY, z2, occupiedDecor, placedXZ);
        putOp(blockMap, new BlockPos(x, surfaceY, z), dp.stoneCurb(), false);
        putOp(blockMap, new BlockPos(x2, surfaceY, z2), dp.stoneCurb(), false);
        putOp(blockMap, new BlockPos(x, groundY, z), stairState, false);
        putOp(blockMap, new BlockPos(x2, groundY, z2), stairState, false);
        return true;
    }

    private static void placeMarketCargoClusters(
            int cx, int cz, int groundY, int surfaceY,
            BoundingBox cityBounds, int wallInset, int avenueClear,
            List<ZonedLot> lots, Set<BlockPos> roadXZ, Set<BlockPos> occupiedDecor,
            Set<BlockPos> placedXZ, Map<BlockPos, RoadBlockOp> blockMap, DecorPalette dp, int maxCargo
    ) {
        int placed = 0;
        for (ZonedLot lot : lots) {
            if (placed >= maxCargo) {
                break;
            }
            if (lot.district() != CityDistrict.ARTISAN_MARKET) {
                continue;
            }
            BoundingBox box = lot.footprint();
            int[][] candidates = {
                    {box.minX() - 3, box.minZ()},
                    {box.maxX() + 2, box.minZ()},
                    {box.minX(), box.maxZ() + 2}
            };
            for (int[] c : candidates) {
                int x = c[0];
                int z = c[1];
                if (!isRectOpen(x, z, x + 1, z, groundY, cityBounds, wallInset,
                        cx, cz, avenueClear, lots, roadXZ, occupiedDecor, 1, 2)) {
                    continue;
                }
                claimGroundCell(x, groundY, z, occupiedDecor, placedXZ);
                claimGroundCell(x + 1, groundY, z, occupiedDecor, placedXZ);
                putOp(blockMap, new BlockPos(x, surfaceY, z), dp.stoneCurb(), false);
                putOp(blockMap, new BlockPos(x + 1, surfaceY, z), dp.stoneCurb(), false);
                putOp(blockMap, new BlockPos(x, groundY, z), Blocks.BARREL.defaultBlockState(), false);
                putOp(blockMap, new BlockPos(x + 1, groundY, z), Blocks.HAY_BLOCK.defaultBlockState(), false);
                putOp(blockMap, new BlockPos(x, groundY + 1, z),
                        Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false), true);
                placed++;
                break;
            }
        }
    }

    private static void placeFlowerBedsAndShrubs(
            int cx, int cz, int groundY, int surfaceY,
            BoundingBox cityBounds, int wallInset, int avenueClear,
            List<ZonedLot> lots, Set<BlockPos> roadXZ, Set<BlockPos> occupiedDecor,
            Set<BlockPos> placedXZ, Map<BlockPos, RoadBlockOp> blockMap, DecorPalette dp, int maxBeds
    ) {
        int placed = 0;
        int minX = cityBounds.minX() + wallInset + 1;
        int maxX = cityBounds.maxX() - wallInset - 2;
        int minZ = cityBounds.minZ() + wallInset + 1;
        int maxZ = cityBounds.maxZ() - wallInset - 1;

        for (int z = minZ; z <= maxZ && placed < maxBeds; z += 6) {
            for (int x = minX; x <= maxX && placed < maxBeds; x += 6) {
                if (!isRectOpen(x, z, x + 1, z, groundY, cityBounds, wallInset,
                        cx, cz, avenueClear, lots, roadXZ, occupiedDecor, 1, 2)) {
                    continue;
                }
                claimGroundCell(x, groundY, z, occupiedDecor, placedXZ);
                claimGroundCell(x + 1, groundY, z, occupiedDecor, placedXZ);
                putOp(blockMap, new BlockPos(x, surfaceY, z), Blocks.GRASS_BLOCK.defaultBlockState(), false);
                putOp(blockMap, new BlockPos(x + 1, surfaceY, z), Blocks.GRASS_BLOCK.defaultBlockState(), false);
                if ((placed % 3) == 0) {
                    // Clipped ornamental shrub
                    putOp(blockMap, new BlockPos(x, groundY, z), dp.hedgeLeaves(), false);
                    putOp(blockMap, new BlockPos(x + 1, groundY, z), dp.hedgeLeaves(), false);
                } else {
                    // Flower pair
                    putOp(blockMap, new BlockPos(x, groundY, z), dp.primaryFlower(), false);
                    putOp(blockMap, new BlockPos(x + 1, groundY, z), dp.accentFlower(), false);
                }
                placed++;
            }
        }
    }

    private static boolean isRectOpen(
            int minX, int minZ, int maxX, int maxZ, int groundY,
            BoundingBox bounds, int wallInset, int cx, int cz, int avenueClear,
            List<ZonedLot> lots, Set<BlockPos> roadXZ, Set<BlockPos> occupiedDecor,
            int lotPadding, int entranceClear
    ) {
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (!isColumnOpen(x, z, groundY, bounds, wallInset, cx, cz, avenueClear,
                        lots, roadXZ, occupiedDecor, lotPadding, entranceClear)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean isColumnOpen(
            int x, int z, int groundY,
            BoundingBox bounds, int wallInset, int cx, int cz, int avenueClear,
            List<ZonedLot> lots, Set<BlockPos> roadXZ, Set<BlockPos> occupiedDecor,
            int lotPadding, int entranceClear
    ) {
        if (x < bounds.minX() + wallInset || x > bounds.maxX() - wallInset
                || z < bounds.minZ() + wallInset || z > bounds.maxZ() - wallInset) {
            return false;
        }
        // Keep central square plaza clear
        if (Math.abs(x - cx) <= 5 && Math.abs(z - cz) <= 5) {
            return false;
        }
        // Keep main N/S/E/W avenues, curbs, lamp lines, and gate passages clear
        if (Math.abs(x - cx) <= avenueClear || Math.abs(z - cz) <= avenueClear) {
            return false;
        }
        BlockPos cell = new BlockPos(x, groundY, z);
        if (roadXZ.contains(cell) || occupiedDecor.contains(cell)) {
            return false;
        }
        for (ZonedLot lot : lots) {
            BoundingBox b = lot.footprint();
            if (x >= b.minX() - lotPadding && x <= b.maxX() + lotPadding
                    && z >= b.minZ() - lotPadding && z <= b.maxZ() + lotPadding) {
                return false;
            }
            BlockPos conn = lot.roadConnectionPoint();
            if (Math.abs(x - conn.getX()) <= entranceClear && Math.abs(z - conn.getZ()) <= entranceClear) {
                return false;
            }
        }
        return true;
    }

    private static void claimGroundCell(
            int x, int groundY, int z,
            Set<BlockPos> occupiedDecor, Set<BlockPos> placedXZ
    ) {
        BlockPos cell = new BlockPos(x, groundY, z);
        occupiedDecor.add(cell);
        placedXZ.add(cell);
    }

    private static void putOp(
            Map<BlockPos, RoadBlockOp> blockMap, BlockPos pos, BlockState state, boolean isLamp
    ) {
        BlockPos immutable = pos.immutable();
        blockMap.put(immutable, new RoadBlockOp(immutable, state, isLamp));
    }
}
