package com.ariesninja.charterwright.city;

import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity.SitePrepOp;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Generates connecting cobblestone/gravel roads, central plaza intersections, streetlamps,
 * optional perimeter defensive walls with gate openings, and corridor/lot site-prep ops.
 */
public final class RoadNetworkPlanner {

    public record RoadBlockOp(BlockPos pos, BlockState state, boolean isLamp) {
        public RoadBlockOp {
            pos = Objects.requireNonNull(pos, "pos").immutable();
            Objects.requireNonNull(state, "state");
        }
    }

    public record RoadNetworkPlan(
            List<BlockPos> corridorCells,
            List<RoadBlockOp> roadBlocks,
            List<RoadBlockOp> lampBlocks,
            List<RoadBlockOp> perimeterWallBlocks,
            List<RoadBlockOp> decorBlocks
    ) {
        public RoadNetworkPlan(
                List<BlockPos> corridorCells,
                List<RoadBlockOp> roadBlocks,
                List<RoadBlockOp> lampBlocks,
                List<RoadBlockOp> perimeterWallBlocks
        ) {
            this(corridorCells, roadBlocks, lampBlocks, perimeterWallBlocks, List.of());
        }

        public RoadNetworkPlan {
            corridorCells = corridorCells == null ? List.of() : List.copyOf(corridorCells);
            roadBlocks = roadBlocks == null ? List.of() : List.copyOf(roadBlocks);
            lampBlocks = lampBlocks == null ? List.of() : List.copyOf(lampBlocks);
            perimeterWallBlocks = perimeterWallBlocks == null ? List.of() : List.copyOf(perimeterWallBlocks);
            decorBlocks = decorBlocks == null ? List.of() : List.copyOf(decorBlocks);
        }

        public List<RoadBlockOp> allOrderedOps() {
            List<RoadBlockOp> combined = new ArrayList<>(
                    roadBlocks.size() + lampBlocks.size() + perimeterWallBlocks.size() + decorBlocks.size());
            combined.addAll(roadBlocks);
            combined.addAll(lampBlocks);
            combined.addAll(perimeterWallBlocks);
            combined.addAll(decorBlocks);
            return List.copyOf(combined);
        }
    }

    public record CityTerrainPrepResult(
            List<SitePrepOp> sitePrepOps,
            List<RoadBlockOp> gateApproachOps
    ) {
        public CityTerrainPrepResult {
            sitePrepOps = sitePrepOps == null ? List.of() : List.copyOf(sitePrepOps);
            gateApproachOps = gateApproachOps == null ? List.of() : List.copyOf(gateApproachOps);
        }
    }

    private record RoadPalette(
            BlockState primarySurface,
            BlockState secondarySurface,
            BlockState intersectionSurface,
            BlockState curbBlock,
            BlockState wallBlock,
            BlockState battlementBlock,
            BlockState lampBaseWall,
            BlockState lampPostFence,
            BlockState stairBlock,
            BlockState pillarBlock,
            BlockState supportFillBlock
    ) {
        static RoadPalette forPalette(@Nullable RegionalPalette palette) {
            RegionalPalette effective = palette != null ? palette : RegionalPalette.DEFAULT;
            return switch (effective) {
                case DEFAULT, OAK_COBBLE -> new RoadPalette(
                        Blocks.COBBLESTONE.defaultBlockState(),
                        Blocks.GRAVEL.defaultBlockState(),
                        Blocks.CHISELED_STONE_BRICKS.defaultBlockState(),
                        Blocks.STONE_BRICKS.defaultBlockState(),
                        Blocks.COBBLESTONE_WALL.defaultBlockState(),
                        Blocks.STONE_BRICK_SLAB.defaultBlockState(),
                        Blocks.COBBLESTONE_WALL.defaultBlockState(),
                        Blocks.OAK_FENCE.defaultBlockState(),
                        Blocks.STONE_BRICK_STAIRS.defaultBlockState(),
                        Blocks.STONE_BRICKS.defaultBlockState(),
                        Blocks.COBBLESTONE.defaultBlockState()
                );
                case SPRUCE_DEEPSLATE -> new RoadPalette(
                        Blocks.COBBLED_DEEPSLATE.defaultBlockState(),
                        Blocks.GRAVEL.defaultBlockState(),
                        Blocks.CHISELED_DEEPSLATE.defaultBlockState(),
                        Blocks.DEEPSLATE_BRICKS.defaultBlockState(),
                        Blocks.DEEPSLATE_BRICK_WALL.defaultBlockState(),
                        Blocks.DEEPSLATE_BRICK_SLAB.defaultBlockState(),
                        Blocks.COBBLED_DEEPSLATE_WALL.defaultBlockState(),
                        Blocks.SPRUCE_FENCE.defaultBlockState(),
                        Blocks.DEEPSLATE_BRICK_STAIRS.defaultBlockState(),
                        Blocks.DEEPSLATE_BRICKS.defaultBlockState(),
                        Blocks.COBBLED_DEEPSLATE.defaultBlockState()
                );
                case BIRCH_SANDSTONE -> new RoadPalette(
                        Blocks.SMOOTH_SANDSTONE.defaultBlockState(),
                        Blocks.GRAVEL.defaultBlockState(),
                        Blocks.CHISELED_SANDSTONE.defaultBlockState(),
                        Blocks.CUT_SANDSTONE.defaultBlockState(),
                        Blocks.SANDSTONE_WALL.defaultBlockState(),
                        Blocks.SANDSTONE_SLAB.defaultBlockState(),
                        Blocks.SANDSTONE_WALL.defaultBlockState(),
                        Blocks.BIRCH_FENCE.defaultBlockState(),
                        Blocks.SANDSTONE_STAIRS.defaultBlockState(),
                        Blocks.CHISELED_SANDSTONE.defaultBlockState(),
                        Blocks.SANDSTONE.defaultBlockState()
                );
                case DARK_OAK_STONE_BRICK -> new RoadPalette(
                        Blocks.STONE_BRICKS.defaultBlockState(),
                        Blocks.GRAVEL.defaultBlockState(),
                        Blocks.POLISHED_ANDESITE.defaultBlockState(),
                        Blocks.MOSSY_STONE_BRICKS.defaultBlockState(),
                        Blocks.STONE_BRICK_WALL.defaultBlockState(),
                        Blocks.STONE_BRICK_SLAB.defaultBlockState(),
                        Blocks.STONE_BRICK_WALL.defaultBlockState(),
                        Blocks.DARK_OAK_FENCE.defaultBlockState(),
                        Blocks.STONE_BRICK_STAIRS.defaultBlockState(),
                        Blocks.STONE_BRICKS.defaultBlockState(),
                        Blocks.STONE.defaultBlockState()
                );
                case CHERRY_CALCITE -> new RoadPalette(
                        Blocks.CALCITE.defaultBlockState(),
                        Blocks.GRAVEL.defaultBlockState(),
                        Blocks.SMOOTH_QUARTZ.defaultBlockState(),
                        Blocks.POLISHED_ANDESITE.defaultBlockState(),
                        Blocks.ANDESITE_WALL.defaultBlockState(),
                        Blocks.POLISHED_ANDESITE_SLAB.defaultBlockState(),
                        Blocks.ANDESITE_WALL.defaultBlockState(),
                        Blocks.CHERRY_FENCE.defaultBlockState(),
                        Blocks.POLISHED_ANDESITE_STAIRS.defaultBlockState(),
                        Blocks.POLISHED_ANDESITE.defaultBlockState(),
                        Blocks.ANDESITE.defaultBlockState()
                );
                case MANGROVE_COPPER -> new RoadPalette(
                        Blocks.MUD_BRICKS.defaultBlockState(),
                        Blocks.GRAVEL.defaultBlockState(),
                        Blocks.OXIDIZED_CUT_COPPER.defaultBlockState(),
                        Blocks.CUT_COPPER.defaultBlockState(),
                        Blocks.MUD_BRICK_WALL.defaultBlockState(),
                        Blocks.CUT_COPPER_SLAB.defaultBlockState(),
                        Blocks.MUD_BRICK_WALL.defaultBlockState(),
                        Blocks.MANGROVE_FENCE.defaultBlockState(),
                        Blocks.MUD_BRICK_STAIRS.defaultBlockState(),
                        Blocks.MUD_BRICKS.defaultBlockState(),
                        Blocks.MUD_BRICKS.defaultBlockState()
                );
                case ACACIA_TERRACOTTA -> new RoadPalette(
                        Blocks.RED_SANDSTONE.defaultBlockState(),
                        Blocks.GRAVEL.defaultBlockState(),
                        Blocks.TERRACOTTA.defaultBlockState(),
                        Blocks.RED_TERRACOTTA.defaultBlockState(),
                        Blocks.RED_SANDSTONE_WALL.defaultBlockState(),
                        Blocks.RED_SANDSTONE_SLAB.defaultBlockState(),
                        Blocks.RED_SANDSTONE_WALL.defaultBlockState(),
                        Blocks.ACACIA_FENCE.defaultBlockState(),
                        Blocks.RED_SANDSTONE_STAIRS.defaultBlockState(),
                        Blocks.RED_SANDSTONE.defaultBlockState(),
                        Blocks.RED_SANDSTONE.defaultBlockState()
                );
                case BAMBOO_PURPUR -> new RoadPalette(
                        Blocks.END_STONE_BRICKS.defaultBlockState(),
                        Blocks.GRAVEL.defaultBlockState(),
                        Blocks.PURPUR_PILLAR.defaultBlockState(),
                        Blocks.PURPUR_BLOCK.defaultBlockState(),
                        Blocks.END_STONE_BRICK_WALL.defaultBlockState(),
                        Blocks.PURPUR_SLAB.defaultBlockState(),
                        Blocks.END_STONE_BRICK_WALL.defaultBlockState(),
                        Blocks.BAMBOO_FENCE.defaultBlockState(),
                        Blocks.END_STONE_BRICK_STAIRS.defaultBlockState(),
                        Blocks.END_STONE_BRICKS.defaultBlockState(),
                        Blocks.END_STONE_BRICKS.defaultBlockState()
                );
                case WARPED_PRISMARINE -> new RoadPalette(
                        Blocks.PRISMARINE.defaultBlockState(),
                        Blocks.GRAVEL.defaultBlockState(),
                        Blocks.DARK_PRISMARINE.defaultBlockState(),
                        Blocks.PRISMARINE_BRICKS.defaultBlockState(),
                        Blocks.PRISMARINE_WALL.defaultBlockState(),
                        Blocks.PRISMARINE_BRICK_SLAB.defaultBlockState(),
                        Blocks.PRISMARINE_WALL.defaultBlockState(),
                        Blocks.WARPED_FENCE.defaultBlockState(),
                        Blocks.PRISMARINE_BRICK_STAIRS.defaultBlockState(),
                        Blocks.PRISMARINE_BRICKS.defaultBlockState(),
                        Blocks.PRISMARINE.defaultBlockState()
                );
                case CRIMSON_BLACKSTONE -> new RoadPalette(
                        Blocks.POLISHED_BLACKSTONE.defaultBlockState(),
                        Blocks.GRAVEL.defaultBlockState(),
                        Blocks.GILDED_BLACKSTONE.defaultBlockState(),
                        Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState(),
                        Blocks.POLISHED_BLACKSTONE_BRICK_WALL.defaultBlockState(),
                        Blocks.POLISHED_BLACKSTONE_BRICK_SLAB.defaultBlockState(),
                        Blocks.POLISHED_BLACKSTONE_BRICK_WALL.defaultBlockState(),
                        Blocks.CRIMSON_FENCE.defaultBlockState(),
                        Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS.defaultBlockState(),
                        Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState(),
                        Blocks.BLACKSTONE.defaultBlockState()
                );
                case PROGRAMMER_ART_HERITAGE -> new RoadPalette(
                        Blocks.COBBLESTONE.defaultBlockState(),
                        Blocks.GRAVEL.defaultBlockState(),
                        Blocks.BRICKS.defaultBlockState(),
                        Blocks.MOSSY_COBBLESTONE.defaultBlockState(),
                        Blocks.MOSSY_COBBLESTONE_WALL.defaultBlockState(),
                        Blocks.MOSSY_COBBLESTONE_SLAB.defaultBlockState(),
                        Blocks.OAK_FENCE.defaultBlockState(),
                        Blocks.OAK_FENCE.defaultBlockState(),
                        Blocks.MOSSY_COBBLESTONE_STAIRS.defaultBlockState(),
                        Blocks.OAK_PLANKS.defaultBlockState(),
                        Blocks.COBBLESTONE.defaultBlockState()
                );
                case HIGH_CONTRAST_CITADEL -> new RoadPalette(
                        Blocks.POLISHED_ANDESITE.defaultBlockState(),
                        Blocks.GRAVEL.defaultBlockState(),
                        Blocks.QUARTZ_BLOCK.defaultBlockState(),
                        Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState(),
                        Blocks.POLISHED_BLACKSTONE_BRICK_WALL.defaultBlockState(),
                        Blocks.POLISHED_BLACKSTONE_BRICK_SLAB.defaultBlockState(),
                        Blocks.POLISHED_BLACKSTONE_BRICK_WALL.defaultBlockState(),
                        Blocks.BIRCH_FENCE.defaultBlockState(),
                        Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS.defaultBlockState(),
                        Blocks.BIRCH_PLANKS.defaultBlockState(),
                        Blocks.POLISHED_BLACKSTONE.defaultBlockState()
                );
                case WINTER_DROP_FROST -> new RoadPalette(
                        Blocks.DEEPSLATE_TILES.defaultBlockState(),
                        Blocks.GRAVEL.defaultBlockState(),
                        Blocks.CALCITE.defaultBlockState(),
                        Blocks.DEEPSLATE_BRICKS.defaultBlockState(),
                        Blocks.DEEPSLATE_BRICK_WALL.defaultBlockState(),
                        Blocks.DEEPSLATE_BRICK_SLAB.defaultBlockState(),
                        Blocks.DEEPSLATE_BRICK_WALL.defaultBlockState(),
                        Blocks.SPRUCE_FENCE.defaultBlockState(),
                        Blocks.DEEPSLATE_BRICK_STAIRS.defaultBlockState(),
                        Blocks.SPRUCE_PLANKS.defaultBlockState(),
                        Blocks.COBBLED_DEEPSLATE.defaultBlockState()
                );
                case TRADE_REBALANCE_GUILD -> new RoadPalette(
                        Blocks.PACKED_MUD.defaultBlockState(),
                        Blocks.GRAVEL.defaultBlockState(),
                        Blocks.CUT_COPPER.defaultBlockState(),
                        Blocks.MUD_BRICKS.defaultBlockState(),
                        Blocks.MUD_BRICK_WALL.defaultBlockState(),
                        Blocks.MUD_BRICK_SLAB.defaultBlockState(),
                        Blocks.JUNGLE_FENCE.defaultBlockState(),
                        Blocks.JUNGLE_FENCE.defaultBlockState(),
                        Blocks.MUD_BRICK_STAIRS.defaultBlockState(),
                        Blocks.JUNGLE_PLANKS.defaultBlockState(),
                        Blocks.PACKED_MUD.defaultBlockState()
                );
            };
        }
    }

    public static BlockState selectFoundationBlock(
            @Nullable RegionalPalette palette,
            int targetY,
            int surfaceY,
            boolean pavedOrStructural
    ) {
        if (targetY < 0) {
            return Blocks.DEEPSLATE.defaultBlockState();
        }
        int depthBelowSurface = surfaceY - targetY;
        if (pavedOrStructural || depthBelowSurface > 3) {
            return RoadPalette.forPalette(palette).supportFillBlock();
        }
        return Blocks.DIRT.defaultBlockState();
    }

    private RoadNetworkPlanner() {
    }

    public static RoadNetworkPlan planNetwork(
            BlockPos centerOrigin,
            BoundingBox cityBounds,
            List<ZonedLot> lots,
            int roadWidth,
            @Nullable RegionalPalette palette,
            boolean includePerimeterWall
    ) {
        return planNetwork(centerOrigin, cityBounds, lots, roadWidth, palette, includePerimeterWall, null);
    }

    public static RoadNetworkPlan planNetwork(
            BlockPos centerOrigin,
            BoundingBox cityBounds,
            List<ZonedLot> lots,
            int roadWidth,
            @Nullable RegionalPalette palette,
            boolean includePerimeterWall,
            @Nullable CityPreset preset
    ) {
        Objects.requireNonNull(centerOrigin, "centerOrigin");
        Objects.requireNonNull(cityBounds, "cityBounds");
        Objects.requireNonNull(lots, "lots");

        int clampedRoadWidth = Math.max(2, Math.min(5, roadWidth));
        int halfRoadNeg = (clampedRoadWidth - 1) / 2;
        int halfRoadPos = clampedRoadWidth / 2;
        int cx = centerOrigin.getX();
        int cz = centerOrigin.getZ();
        int groundY = centerOrigin.getY();
        int surfaceY = groundY - 1;
        RoadPalette roadPalette = RoadPalette.forPalette(palette);

        Map<BlockPos, RoadBlockOp> surfaceMap = new LinkedHashMap<>();
        Set<BlockPos> roadXZFootprint = new LinkedHashSet<>();

        int wallInset = includePerimeterWall ? 0 : 0;
        int roadMinX = cityBounds.minX() + wallInset;
        int roadMaxX = cityBounds.maxX() - wallInset;
        int roadMinZ = cityBounds.minZ() + wallInset;
        int roadMaxZ = cityBounds.maxZ() - wallInset;

        // 1. Central square plaza (radius 4) — keep center surface paved beneath Charter Stone / anchor
        for (int x = cx - 4; x <= cx + 4; x++) {
            for (int z = cz - 4; z <= cz + 4; z++) {
                if (x < cityBounds.minX() || x > cityBounds.maxX() || z < cityBounds.minZ() || z > cityBounds.maxZ()) {
                    continue;
                }
                if (isInsideAnyLotXZ(lots, x, z)) {
                    continue;
                }
                boolean isCornerOrEdge = Math.abs(x - cx) == 4 || Math.abs(z - cz) == 4;
                BlockState surf = (x == cx && z == cz)
                        ? roadPalette.intersectionSurface()
                        : (isCornerOrEdge
                                ? roadPalette.curbBlock()
                                : ((Math.abs(x + z) % 3 == 0) ? roadPalette.intersectionSurface() : roadPalette.primarySurface()));
                addRoadSurface(surfaceMap, roadXZFootprint, x, groundY, surfaceY, z, surf);
            }
        }

        // 2. Main N-S and E-W avenues (extend cleanly through gate gaps to perimeter edge)
        for (int z = roadMinZ; z <= roadMaxZ; z++) {
            for (int x = cx - halfRoadNeg - 1; x <= cx + halfRoadPos + 1; x++) {
                if (isInsideAnyLotXZ(lots, x, z)) {
                    continue;
                }
                boolean isCurb = (x == cx - halfRoadNeg - 1) || (x == cx + halfRoadPos + 1);
                BlockState surf = selectAvenueSurface(x, z, cx, cz, halfRoadNeg, halfRoadPos, isCurb, roadPalette);
                addRoadSurface(surfaceMap, roadXZFootprint, x, groundY, surfaceY, z, surf);
            }
        }

        for (int x = roadMinX; x <= roadMaxX; x++) {
            for (int z = cz - halfRoadNeg - 1; z <= cz + halfRoadPos + 1; z++) {
                if (isInsideAnyLotXZ(lots, x, z)) {
                    continue;
                }
                boolean isCurb = (z == cz - halfRoadNeg - 1) || (z == cz + halfRoadPos + 1);
                BlockState surf = selectAvenueSurface(x, z, cx, cz, halfRoadNeg, halfRoadPos, isCurb, roadPalette);
                addRoadSurface(surfaceMap, roadXZFootprint, x, groundY, surfaceY, z, surf);
            }
        }

        // 3. Connecting spur paths from each lot's entrance to nearest main avenue
        for (ZonedLot lot : lots) {
            BlockPos start = lot.roadConnectionPoint();
            int distToEw = Math.abs(start.getZ() - cz);
            int distToNs = Math.abs(start.getX() - cx);
            if (distToEw <= distToNs) {
                int zStep = start.getZ() <= cz ? 1 : -1;
                for (int z = start.getZ(); z != cz; z += zStep) {
                    carveSpurSegment(surfaceMap, roadXZFootprint, lots, cx, cz, start.getX(), z, groundY, surfaceY, true, roadPalette);
                }
            } else {
                int xStep = start.getX() <= cx ? 1 : -1;
                for (int x = start.getX(); x != cx; x += xStep) {
                    carveSpurSegment(surfaceMap, roadXZFootprint, lots, cx, cz, x, start.getZ(), groundY, surfaceY, false, roadPalette);
                }
            }
        }

        // 4. Streetlamp posts along plaza corners & avenues (placed at groundY .. groundY + 3)
        List<RoadBlockOp> lampBlocks = new ArrayList<>();
        Set<BlockPos> occupiedDecor = new LinkedHashSet<>();
        occupiedDecor.add(new BlockPos(cx, groundY, cz));

        // Plaza corner lamps at (±5, ±5)
        int[][] plazaCorners = {{-5, -5}, {5, -5}, {-5, 5}, {5, 5}};
        for (int[] offset : plazaCorners) {
            tryPlaceLamp(cx + offset[0], groundY, cz + offset[1], cityBounds, lots, roadXZFootprint, occupiedDecor, roadPalette, lampBlocks);
        }

        // Periodic avenue lamps every 10 blocks outward along curbs (kept strictly inside wall inner edge)
        int maxLampOffset = includePerimeterWall
                ? Math.max(cityBounds.getXSpan(), cityBounds.getZSpan()) / 2 - 4
                : Math.max(cityBounds.getXSpan(), cityBounds.getZSpan()) / 2 - 3;
        for (int offset = 12; offset <= maxLampOffset; offset += 10) {
            tryPlaceLamp(cx - halfRoadNeg - 2, groundY, cz - offset, cityBounds, lots, roadXZFootprint, occupiedDecor, roadPalette, lampBlocks, includePerimeterWall);
            tryPlaceLamp(cx + halfRoadPos + 2, groundY, cz + offset, cityBounds, lots, roadXZFootprint, occupiedDecor, roadPalette, lampBlocks, includePerimeterWall);
            tryPlaceLamp(cx - offset, groundY, cz + halfRoadPos + 2, cityBounds, lots, roadXZFootprint, occupiedDecor, roadPalette, lampBlocks, includePerimeterWall);
            tryPlaceLamp(cx + offset, groundY, cz - halfRoadNeg - 2, cityBounds, lots, roadXZFootprint, occupiedDecor, roadPalette, lampBlocks, includePerimeterWall);
        }

        // 5. Walkable 3-wide perimeter patrol wall with 4 furnished Corner Watchtowers & gate openings
        List<RoadBlockOp> wallBlocks = new ArrayList<>();
        BlockState standingLantern = Blocks.LANTERN.defaultBlockState().hasProperty(LanternBlock.HANGING)
                ? Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false)
                : Blocks.LANTERN.defaultBlockState();
        if (includePerimeterWall) {
            int pMinX = cityBounds.minX();
            int pMaxX = cityBounds.maxX();
            int pMinZ = cityBounds.minZ();
            int pMaxZ = cityBounds.maxZ();
            int gateHalf = Math.max(2, halfRoadPos + 1);

            for (int x = pMinX; x <= pMaxX; x++) {
                for (int z = pMinZ; z <= pMaxZ; z++) {
                    int distX = Math.min(x - pMinX, pMaxX - x);
                    int distZ = Math.min(z - pMinZ, pMaxZ - z);
                    int ring = Math.min(distX, distZ);
                    if (ring < 0 || ring > 2 || isInsideAnyLotXZ(lots, x, z)) {
                        continue;
                    }
                    if (isInsideAnyCornerWatchtowerXZ(x, z, pMinX, pMaxX, pMinZ, pMaxZ)) {
                        continue;
                    }
                    boolean inGateGap = (Math.abs(x - cx) <= gateHalf) || (Math.abs(z - cz) <= gateHalf);
                    if (inGateGap) {
                        continue;
                    }
                    BlockPos base = new BlockPos(x, groundY, z);
                    roadXZFootprint.add(base);
                    occupiedDecor.add(base);
                    wallBlocks.add(new RoadBlockOp(new BlockPos(x, surfaceY, z), roadPalette.curbBlock(), false));
                    if (ring == 0) {
                        // Outer crenellated shield face
                        wallBlocks.add(new RoadBlockOp(base, roadPalette.curbBlock(), false));
                        wallBlocks.add(new RoadBlockOp(base.above(1), roadPalette.curbBlock(), false));
                        wallBlocks.add(new RoadBlockOp(base.above(2), roadPalette.curbBlock(), false));
                        wallBlocks.add(new RoadBlockOp(base.above(3), roadPalette.wallBlock(), false));
                        if ((Math.abs(x + z) % 2) == 0) {
                            wallBlocks.add(new RoadBlockOp(base.above(4), roadPalette.battlementBlock(), false));
                        }
                        if (preset == CityPreset.SKY_FORTRESS
                                && (((x == pMinX || x == pMaxX) && Math.floorMod(z - cz, 10) == 0)
                                || ((z == pMinZ || z == pMaxZ) && Math.floorMod(x - cx, 10) == 0))) {
                            wallBlocks.add(new RoadBlockOp(base.above(4), roadPalette.pillarBlock(), false));
                            wallBlocks.add(new RoadBlockOp(base.above(5), standingLantern, true));
                        }
                    } else if (ring == 1) {
                        // Walkable elevated patrol catwalk deck at groundY + 2
                        wallBlocks.add(new RoadBlockOp(base, roadPalette.supportFillBlock(), false));
                        wallBlocks.add(new RoadBlockOp(base.above(1), roadPalette.supportFillBlock(), false));
                        wallBlocks.add(new RoadBlockOp(base.above(2), roadPalette.primarySurface(), false));
                    } else {
                        // Inner wall face (ring == 2): solid inner course groundY..groundY+2 + continuous curb parapet & ladder ascents
                        boolean isAccessLadder = ((x == cx - gateHalf - 3 || x == cx + gateHalf + 3) && (z == pMinZ + 2 || z == pMaxZ - 2))
                                || ((z == cz - gateHalf - 3 || z == cz + gateHalf + 3) && (x == pMinX + 2 || x == pMaxX - 2));
                        wallBlocks.add(new RoadBlockOp(base, roadPalette.curbBlock(), false));
                        wallBlocks.add(new RoadBlockOp(base.above(1), roadPalette.curbBlock(), false));
                        wallBlocks.add(new RoadBlockOp(base.above(2), roadPalette.curbBlock(), false));
                        if (isAccessLadder) {
                            Direction climbDir = (z == pMinZ + 2) ? Direction.NORTH
                                    : (z == pMaxZ - 2 ? Direction.SOUTH : (x == pMinX + 2 ? Direction.WEST : Direction.EAST));
                            BlockState ladder = Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, climbDir.getOpposite());
                            BlockPos inward = base.relative(climbDir.getOpposite());
                            roadXZFootprint.add(inward);
                            wallBlocks.add(new RoadBlockOp(inward, ladder, true));
                            wallBlocks.add(new RoadBlockOp(inward.above(1), ladder, true));
                            wallBlocks.add(new RoadBlockOp(inward.above(2), ladder, true));
                        } else {
                            wallBlocks.add(new RoadBlockOp(base.above(3), roadPalette.wallBlock(), false));
                            if ((Math.abs(x + z) % 12) == 0) {
                                wallBlocks.add(new RoadBlockOp(base.above(3), roadPalette.pillarBlock(), false));
                                wallBlocks.add(new RoadBlockOp(base.above(4), standingLantern, true));
                            }
                        }
                    }
                }
            }

            // 4 Furnished Corner Watchtowers integrated cleanly into wall catwalks
            appendCornerWatchtowers(
                    cityBounds, groundY, surfaceY, lots, roadXZFootprint, occupiedDecor,
                    roadPalette, standingLantern, wallBlocks
            );
        }

        // 5B. Guaranteed Civic Beacon Monument / Shrine if no Grand Clocktower lot is present
        boolean hasClocktower = lots.stream()
                .anyMatch(l -> "city_grand_clocktower".equals(l.templateId().getPath()));
        if (!hasClocktower) {
            BlockPos beaconPos = findFallbackBeaconPadCenter(centerOrigin, cityBounds, lots);
            appendCivicBeaconMonument(
                    beaconPos, groundY, surfaceY, lots, roadXZFootprint, occupiedDecor,
                    roadPalette, standingLantern, lampBlocks, surfaceMap
            );
        }

        if (preset == CityPreset.UNDERGROUND_CITY) {
            BlockState hangingLantern = Blocks.LANTERN.defaultBlockState().hasProperty(LanternBlock.HANGING)
                    ? Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true)
                    : Blocks.LANTERN.defaultBlockState();
            int maxArm = Math.max(cityBounds.getXSpan(), cityBounds.getZSpan()) / 2 - 4;
            for (int offset = 10; offset <= maxArm; offset += 12) {
                addCavernAvenueArch(cx, cz - offset, groundY, true, halfRoadNeg, halfRoadPos,
                        cityBounds, lots, roadPalette, hangingLantern, lampBlocks);
                addCavernAvenueArch(cx, cz + offset, groundY, true, halfRoadNeg, halfRoadPos,
                        cityBounds, lots, roadPalette, hangingLantern, lampBlocks);
                addCavernAvenueArch(cx - offset, cz, groundY, false, halfRoadNeg, halfRoadPos,
                        cityBounds, lots, roadPalette, hangingLantern, lampBlocks);
                addCavernAvenueArch(cx + offset, cz, groundY, false, halfRoadNeg, halfRoadPos,
                        cityBounds, lots, roadPalette, hangingLantern, lampBlocks);
            }
        }

        // Snapshot true street/plaza/beacon-pad cells before landscaping & lamps are folded into grading corridors
        Set<BlockPos> streetSurfaceCells = new LinkedHashSet<>(roadXZFootprint);

        // 6. Outdoor city landscaping & decorative features (wells, sculpted trees, benches, flowers, market cargo)
        CityLandscapingPlanner.LandscapingResult landscaping = CityLandscapingPlanner.planOutdoorDecor(
                centerOrigin,
                cityBounds,
                lots,
                roadXZFootprint,
                occupiedDecor,
                halfRoadNeg,
                halfRoadPos,
                palette,
                includePerimeterWall
        );

        List<BlockPos> corridorCells = new ArrayList<>(roadXZFootprint);
        for (RoadBlockOp lamp : lampBlocks) {
            BlockPos xz = new BlockPos(lamp.pos().getX(), groundY, lamp.pos().getZ());
            if (roadXZFootprint.add(xz)) {
                corridorCells.add(xz);
            }
        }
        for (BlockPos decorCell : landscaping.groundCells()) {
            BlockPos xz = new BlockPos(decorCell.getX(), groundY, decorCell.getZ());
            if (roadXZFootprint.add(xz)) {
                corridorCells.add(xz);
            }
        }

        // 7. Solid Street Integrity Pass: guarantee zero open air/fluid gaps on any road/plaza surface tile
        for (BlockPos cell : streetSurfaceCells) {
            BlockPos surfPos = new BlockPos(cell.getX(), surfaceY, cell.getZ());
            RoadBlockOp existing = surfaceMap.get(surfPos);
            if (existing == null || existing.state().isAir() || StructuralSanitizer.isFluid(existing.state())) {
                surfaceMap.put(surfPos, new RoadBlockOp(surfPos, roadPalette.primarySurface(), false));
            }
        }

        return new RoadNetworkPlan(
                corridorCells,
                new ArrayList<>(surfaceMap.values()),
                lampBlocks,
                wallBlocks,
                landscaping.decorBlocks()
        );
    }

    /**
     * Plans full city terrain grading, deep under-foundations + shoreline skirts, mountain-preserving
     * interior clearing, and 4 cardinal Grand Gate Staircases &amp; Approach Causeways.
     */
    public static CityTerrainPrepResult planCitySitePrepAndGateApproaches(
            StructuralSanitizer.WorldView world,
            CityLayoutPlan plan,
            int maxFoundationFillDepth,
            @Nullable BlockState foundationFillBlock
    ) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(plan, "plan");

        BlockPos centerOrigin = plan.centerOrigin();
        int groundY = centerOrigin.getY();
        int surfaceY = groundY - 1;
        int supportDepth = Math.max(1, Math.min(128, maxFoundationFillDepth));
        RegionalPalette palette = plan.palette();
        RoadPalette roadPalette = RoadPalette.forPalette(palette);

        List<SitePrepOp> sitePrepOps = new ArrayList<>();
        List<RoadBlockOp> gateApproachOps = new ArrayList<>();
        Set<BlockPos> directColumns = new LinkedHashSet<>();

        // Collect all direct placement columns: road corridors, walls, plazas, and building lots
        int roadClearHeight = plan.preset() == CityPreset.UNDERGROUND_CITY ? 8 : 6;
        Map<BlockPos, Integer> directClearHeights = new LinkedHashMap<>();
        for (BlockPos cell : plan.roadNetwork().corridorCells()) {
            BlockPos col = new BlockPos(cell.getX(), groundY, cell.getZ());
            directClearHeights.merge(col, roadClearHeight, Math::max);
            directColumns.add(col);
        }
        for (ZonedLot lot : plan.lots()) {
            BoundingBox box = lot.footprint();
            int lotClearHeight = Math.max(6, box.getYSpan());
            for (int x = box.minX(); x <= box.maxX(); x++) {
                for (int z = box.minZ(); z <= box.maxZ(); z++) {
                    BlockPos col = new BlockPos(x, groundY, z);
                    directClearHeights.merge(col, lotClearHeight, Math::max);
                    directColumns.add(col);
                }
            }
        }

        // 1. Clear direct placement volumes top-down & enforce deep solid under-foundations (up to 32 blocks)
        for (Map.Entry<BlockPos, Integer> entry : directClearHeights.entrySet()) {
            BlockPos col = entry.getKey();
            clearColumnAboveGrade(world, col.getX(), groundY, col.getZ(), entry.getValue(), centerOrigin, false, sitePrepOps);
            appendSolidSupportColumn(world, col.getX(), surfaceY, col.getZ(), supportDepth, centerOrigin,
                    palette, roadPalette.supportFillBlock(), true, sitePrepOps);
        }

        // 2. Full-Compound Interior Grading Pass (wallMinX + 1 .. wallMaxX - 1, wallMinZ + 1 .. wallMaxZ - 1)
        BoundingBox cb = plan.cityBounds();
        int intMinX = cb.minX() + 1;
        int intMaxX = cb.maxX() - 1;
        int intMinZ = cb.minZ() + 1;
        int intMaxZ = cb.maxZ() - 1;
        int cx = centerOrigin.getX();
        int cz = centerOrigin.getZ();

        for (int x = intMinX; x <= intMaxX; x++) {
            for (int z = intMinZ; z <= intMaxZ; z++) {
                BlockPos col = new BlockPos(x, groundY, z);
                if (directColumns.contains(col)) {
                    continue;
                }
                // Clear trees, logs, leaves, vines, grass, bamboo, snow layers, and clutter up to +32,
                // while preserving natural mountain/cliff stone/dirt rising above cityGroundY.
                clearColumnAboveGrade(world, x, groundY, z, 32, centerOrigin, true, sitePrepOps);

                // Fill water/air depressions up to groundY - 1, capping interior yards with grass (or plaza stone near center)
                boolean inCentralApron = Math.abs(x - cx) <= 6 && Math.abs(z - cz) <= 6;
                BlockState yardCap = inCentralApron
                        ? (((Math.abs(x + z) % 2) == 0) ? roadPalette.intersectionSurface() : roadPalette.primarySurface())
                        : Blocks.GRASS_BLOCK.defaultBlockState();
                appendSolidSupportColumn(world, x, surfaceY, z, supportDepth, centerOrigin,
                        palette, yardCap, inCentralApron, sitePrepOps);
            }
        }

        // 3. 2-block solid shoreline/foundation skirt outside perimeter walls (never clears natural mountains above ground
        //    and leaves gate staircase corridors open so descending stairs are never covered by skirt fill)
        int clampedRoadWidth = Math.max(2, Math.min(5, plan.roadWidth()));
        int gateHalf = Math.max(2, (clampedRoadWidth / 2) + 1); // 5..7 blocks wide walkable tread
        if (plan.includePerimeterWall()) {
            for (int x = cb.minX() - 2; x <= cb.maxX() + 2; x++) {
                for (int z = cb.minZ() - 2; z <= cb.maxZ() + 2; z++) {
                    if (x >= cb.minX() && x <= cb.maxX() && z >= cb.minZ() && z <= cb.maxZ()) {
                        continue;
                    }
                    boolean inGateCorridor = Math.abs(x - cx) <= gateHalf + 1 || Math.abs(z - cz) <= gateHalf + 1;
                    if (inGateCorridor) {
                        continue;
                    }
                    int distX = x < cb.minX() ? (cb.minX() - x) : (x > cb.maxX() ? (x - cb.maxX()) : 0);
                    int distZ = z < cb.minZ() ? (cb.minZ() - z) : (z > cb.maxZ() ? (z - cb.maxZ()) : 0);
                    int ringDist = Math.max(distX, distZ);
                    int skirtTopY = ringDist <= 1 ? surfaceY : surfaceY - 1;
                    boolean waterAtEdge = StructuralSanitizer.isFluid(
                            world.getBlockState(new BlockPos(x, surfaceY, z)))
                            || StructuralSanitizer.isFluid(world.getBlockState(new BlockPos(x, skirtTopY, z)));
                    BlockState skirtCap = (ringDist <= 1 || waterAtEdge)
                            ? (ringDist <= 1 ? roadPalette.curbBlock() : roadPalette.supportFillBlock())
                            : Blocks.GRASS_BLOCK.defaultBlockState();
                    appendSolidSupportColumn(world, x, skirtTopY, z, supportDepth, centerOrigin,
                            palette, skirtCap, ringDist <= 1 || waterAtEdge, sitePrepOps);
                }
            }
        }

        // 4. Grand Gate Staircases & Approach Causeways at all 4 cardinal gates (NORTH, SOUTH, WEST, EAST)
        // Grand staircases descend all the way to natural solid ground independently of maxFoundationDepth.
        int staircaseSupportDepth = Math.max(256, supportDepth);
        for (Direction gateDir : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST}) {
            planCardinalGateStaircaseAndCauseway(
                    world, plan, gateDir, gateHalf, staircaseSupportDepth, roadPalette, sitePrepOps, gateApproachOps
            );
        }

        // 5. Underground City Beacon Skybeam Shaft (carve vertical skylight above beacon so beam reaches sky)
        if (plan.preset() == CityPreset.UNDERGROUND_CITY) {
            BlockPos beaconPos = resolveCityBeaconBlockPos(plan);
            for (int y = beaconPos.getY() + 1; y < world.getMaxBuildHeight() - 1; y++) {
                BlockPos target = new BlockPos(beaconPos.getX(), y, beaconPos.getZ());
                if (!world.isInWorldBounds(target)) {
                    break;
                }
                BlockState existing = world.getBlockState(target);
                if (StructuralSanitizer.isProtectedFromSitePrep(existing, world.hasBlockEntity(target))) {
                    continue;
                }
                if (!existing.isAir()) {
                    sitePrepOps.add(new SitePrepOp(target, Blocks.AIR.defaultBlockState()));
                }
            }
        }

        return new CityTerrainPrepResult(sitePrepOps, gateApproachOps);
    }

    private static void clearColumnAboveGrade(
            StructuralSanitizer.WorldView world,
            int x,
            int groundY,
            int z,
            int clearHeight,
            BlockPos centerOrigin,
            boolean foliageOnlyPreservingTerrain,
            List<SitePrepOp> ops
    ) {
        int maxClearY = Math.min(world.getMaxBuildHeight() - 1, groundY + Math.max(1, clearHeight));
        for (int y = maxClearY; y >= groundY; y--) {
            BlockPos target = new BlockPos(x, y, z);
            if (target.equals(centerOrigin) || !world.isInWorldBounds(target)) {
                continue;
            }
            BlockState existing = world.getBlockState(target);
            if (existing.isAir() || StructuralSanitizer.isProtectedFromSitePrep(existing, world.hasBlockEntity(target))) {
                continue;
            }
            if (foliageOnlyPreservingTerrain && !StructuralSanitizer.isInteriorClearableFoliageOrClutter(existing)) {
                continue;
            }
            ops.add(new SitePrepOp(target, Blocks.AIR.defaultBlockState()));
        }
    }

    private static void appendSolidSupportColumn(
            StructuralSanitizer.WorldView world,
            int x,
            int topY,
            int z,
            int depthLimit,
            BlockPos centerOrigin,
            @Nullable RegionalPalette palette,
            BlockState topCapState,
            boolean pavedOrStructural,
            List<SitePrepOp> ops
    ) {
        boolean columnHasWater = false;
        List<BlockPos> fillColumn = new ArrayList<>();
        for (int dy = 0; dy < depthLimit; dy++) {
            int checkY = topY - dy;
            if (checkY < world.getMinBuildHeight()) {
                break;
            }
            BlockPos target = new BlockPos(x, checkY, z);
            if (!world.isInWorldBounds(target) || target.equals(centerOrigin)) {
                break;
            }
            BlockState existing = world.getBlockState(target);
            if (StructuralSanitizer.isProtectedFromSitePrep(existing, world.hasBlockEntity(target))) {
                break;
            }
            if (!StructuralSanitizer.isVoidOrFluidSupportTarget(existing)) {
                break;
            }
            if (StructuralSanitizer.isFluid(existing)) {
                columnHasWater = true;
            }
            fillColumn.add(target.immutable());
        }
        boolean layeredMasonry = pavedOrStructural || columnHasWater || fillColumn.size() > 3;
        for (int i = fillColumn.size() - 1; i >= 0; i--) {
            BlockPos pos = fillColumn.get(i);
            int depth = topY - pos.getY();
            BlockState fillState;
            if (pos.getY() == topY) {
                fillState = topCapState;
            } else if (columnHasWater && depth <= 2) {
                fillState = RoadPalette.forPalette(palette).supportFillBlock();
            } else {
                fillState = selectFoundationBlock(palette, pos.getY(), topY, layeredMasonry);
            }
            ops.add(new SitePrepOp(pos, fillState));
        }
    }

    private static void appendSolidSupportToRoadOps(
            StructuralSanitizer.WorldView world,
            int x,
            int topY,
            int z,
            int depthLimit,
            BlockPos centerOrigin,
            @Nullable RegionalPalette palette,
            BlockState topState,
            List<RoadBlockOp> outOps
    ) {
        List<BlockPos> fillColumn = new ArrayList<>();
        for (int dy = 1; dy <= depthLimit; dy++) {
            int checkY = topY - dy;
            if (checkY < world.getMinBuildHeight()) {
                break;
            }
            BlockPos pos = new BlockPos(x, checkY, z);
            if (!world.isInWorldBounds(pos) || pos.equals(centerOrigin)) {
                break;
            }
            BlockState existing = world.getBlockState(pos);
            if (StructuralSanitizer.isProtectedFromSitePrep(existing, world.hasBlockEntity(pos))) {
                break;
            }
            if (!StructuralSanitizer.isVoidOrFluidSupportTarget(existing)) {
                break;
            }
            fillColumn.add(pos.immutable());
        }
        for (int i = fillColumn.size() - 1; i >= 0; i--) {
            BlockPos pos = fillColumn.get(i);
            BlockState fill = selectFoundationBlock(palette, pos.getY(), topY, true);
            outOps.add(new RoadBlockOp(pos, fill, false));
        }
        BlockPos topPos = new BlockPos(x, topY, z);
        if (world.isInWorldBounds(topPos) && !topPos.equals(centerOrigin)
                && !StructuralSanitizer.isProtectedFromSitePrep(world.getBlockState(topPos), world.hasBlockEntity(topPos))) {
            outOps.add(new RoadBlockOp(topPos, topState, false));
        }
    }

    private record ColumnProbe(int solidGroundY, int waterTopY) {
        boolean isWaterAtSurface() {
            return waterTopY != Integer.MIN_VALUE && waterTopY > solidGroundY;
        }
    }

    private static ColumnProbe probeColumnSurface(
            StructuralSanitizer.WorldView world,
            int x,
            int z,
            int referenceSurfaceY
    ) {
        int maxScanY = Math.min(world.getMaxBuildHeight() - 1, referenceSurfaceY + 14);
        int minScanY = world.getMinBuildHeight();
        int waterTop = Integer.MIN_VALUE;
        int solidTop = Integer.MIN_VALUE;
        for (int y = maxScanY; y >= minScanY; y--) {
            BlockPos pos = new BlockPos(x, y, z);
            if (!world.isInWorldBounds(pos)) {
                continue;
            }
            BlockState state = world.getBlockState(pos);
            if (waterTop == Integer.MIN_VALUE && StructuralSanitizer.isFluid(state)) {
                waterTop = y;
            }
            if (StructuralSanitizer.isSolidGround(state)) {
                solidTop = y;
                break;
            }
        }
        return new ColumnProbe(solidTop, waterTop);
    }

    /**
     * Scans downward from sky level above an underground site to find the natural open-air surface ground Y.
     */
    public static int probeNaturalSurfaceTopY(
            StructuralSanitizer.WorldView world,
            int x,
            int z,
            int undergroundGroundY
    ) {
        int maxScanY = Math.min(world.getMaxBuildHeight() - 3, undergroundGroundY + 128);
        int minScanY = Math.max(world.getMinBuildHeight(), undergroundGroundY);
        for (int y = maxScanY; y >= minScanY; y--) {
            BlockPos pos = new BlockPos(x, y, z);
            if (!world.isInWorldBounds(pos)) {
                continue;
            }
            BlockState state = world.getBlockState(pos);
            BlockState above = world.getBlockState(pos.above());
            if (StructuralSanitizer.isSolidGround(state) && (above.isAir() || above.canBeReplaced())) {
                return y;
            }
        }
        return Integer.MIN_VALUE;
    }

    private static void planUndergroundUpwardTunnelStaircase(
            StructuralSanitizer.WorldView world,
            int thresholdX,
            int thresholdZ,
            int groundY,
            int surfaceY,
            int outX,
            int outZ,
            int latX,
            int latZ,
            Direction gateDir,
            int gateHalf,
            int supportDepth,
            BlockPos centerOrigin,
            @Nullable RegionalPalette palette,
            RoadPalette roadPalette,
            BlockState standingLantern,
            int initialTargetSurfaceY,
            List<SitePrepOp> sitePrepOps,
            List<RoadBlockOp> outOps
    ) {
        BlockState upwardStair = roadPalette.stairBlock()
                .setValue(StairBlock.FACING, gateDir)
                .setValue(StairBlock.HALF, Half.BOTTOM);
        BlockState hangingLantern = Blocks.LANTERN.defaultBlockState().hasProperty(LanternBlock.HANGING)
                ? Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true)
                : Blocks.LANTERN.defaultBlockState();

        int curY = surfaceY + 1;
        int step = 1;
        int climbCount = 0;
        int maxSteps = 160;
        int finalStep = 1;
        int finalDeckY = curY;

        while (step <= maxSteps && curY < world.getMaxBuildHeight() - 7) {
            int sx = thresholdX + outX * step;
            int sz = thresholdZ + outZ * step;
            int localSurfaceY = probeNaturalSurfaceTopY(world, sx, sz, groundY);
            int targetSurfaceY = localSurfaceY != Integer.MIN_VALUE ? localSurfaceY : initialTargetSurfaceY;
            boolean reachedSurface = curY >= targetSurfaceY;

            emitUpwardTunnelRow(
                    world, sx, curY, sz, latX, latZ, gateHalf, supportDepth,
                    centerOrigin, palette, roadPalette,
                    reachedSurface ? roadPalette.primarySurface() : upwardStair,
                    (step % 4) == 1, hangingLantern,
                    !reachedSurface, sitePrepOps, outOps
            );
            finalStep = step;
            finalDeckY = curY;

            if (reachedSurface) {
                // Surface landing apron & flanking portal arch pillars
                int apX = thresholdX + outX * (step + 1);
                int apZ = thresholdZ + outZ * (step + 1);
                emitStairOrDeckRow(world, apX, curY, apZ, latX, latZ, gateHalf, supportDepth, centerOrigin,
                        palette, roadPalette, roadPalette.primarySurface(), true, true, standingLantern, sitePrepOps, outOps);
                finalStep = step + 1;
                finalDeckY = curY;
                break;
            }

            climbCount++;
            if (climbCount % 12 == 0) {
                // Mid-staircase stone landing for easy walking
                int lx = thresholdX + outX * (step + 1);
                int lz = thresholdZ + outZ * (step + 1);
                emitUpwardTunnelRow(
                        world, lx, curY, lz, latX, latZ, gateHalf, supportDepth,
                        centerOrigin, palette, roadPalette, roadPalette.primarySurface(),
                        true, hangingLantern, true, sitePrepOps, outOps
                );
                step++;
            }
            curY++;
            step++;
        }

        // Clear head height ahead of the surface portal exit
        for (int ahead = 1; ahead <= 4; ahead++) {
            int s = finalStep + ahead;
            int ax = thresholdX + outX * s;
            int az = thresholdZ + outZ * s;
            for (int lat = -(gateHalf + 1); lat <= gateHalf + 1; lat++) {
                int cx = ax + lat * latX;
                int cz = az + lat * latZ;
                clearColumnAboveGrade(world, cx, finalDeckY + 1, cz, 6, centerOrigin, true, sitePrepOps);
            }
        }
    }

    private static void emitUpwardTunnelRow(
            StructuralSanitizer.WorldView world,
            int centerX,
            int treadY,
            int centerZ,
            int latX,
            int latZ,
            int gateHalf,
            int supportDepth,
            BlockPos centerOrigin,
            @Nullable RegionalPalette palette,
            RoadPalette roadPalette,
            BlockState treadBlock,
            boolean placeLantern,
            BlockState hangingLantern,
            boolean capTunnelRoof,
            List<SitePrepOp> sitePrepOps,
            List<RoadBlockOp> outOps
    ) {
        for (int lat = -gateHalf; lat <= gateHalf; lat++) {
            int x = centerX + lat * latX;
            int z = centerZ + lat * latZ;
            // Carve clear 5-block tunnel headroom above each stair tread
            clearColumnAboveGrade(world, x, treadY + 1, z, 5, centerOrigin, false, sitePrepOps);
            BlockState surf = (treadBlock.getBlock() instanceof StairBlock || Math.abs(lat) < gateHalf)
                    ? treadBlock
                    : roadPalette.curbBlock();
            appendSolidSupportToRoadOps(world, x, treadY, z, supportDepth, centerOrigin, palette, surf, outOps);
            if (capTunnelRoof) {
                BlockPos roofPos = new BlockPos(x, treadY + 6, z);
                if (world.isInWorldBounds(roofPos)
                        && !StructuralSanitizer.isProtectedFromSitePrep(world.getBlockState(roofPos), world.hasBlockEntity(roofPos))) {
                    outOps.add(new RoadBlockOp(roofPos, roadPalette.curbBlock(), false));
                }
            }
        }
        // Tunnel side lining walls (curb masonry)
        for (int side : new int[]{-(gateHalf + 1), gateHalf + 1}) {
            int wx = centerX + side * latX;
            int wz = centerZ + side * latZ;
            for (int dy = 0; dy <= (capTunnelRoof ? 6 : 2); dy++) {
                BlockPos wp = new BlockPos(wx, treadY + dy, wz);
                if (world.isInWorldBounds(wp)
                        && !StructuralSanitizer.isProtectedFromSitePrep(world.getBlockState(wp), world.hasBlockEntity(wp))) {
                    outOps.add(new RoadBlockOp(wp, (dy == 0 || dy >= 5) ? roadPalette.pillarBlock() : roadPalette.curbBlock(), false));
                }
            }
        }
        if (placeLantern && capTunnelRoof) {
            BlockPos lampPos = new BlockPos(centerX, treadY + 5, centerZ);
            if (world.isInWorldBounds(lampPos)) {
                outOps.add(new RoadBlockOp(lampPos, hangingLantern, true));
            }
        }
    }

    private static void planCardinalGateStaircaseAndCauseway(
            StructuralSanitizer.WorldView world,
            CityLayoutPlan plan,
            Direction gateDir,
            int gateHalf,
            int supportDepth,
            RoadPalette roadPalette,
            List<SitePrepOp> sitePrepOps,
            List<RoadBlockOp> gateApproachOps
    ) {
        BlockPos centerOrigin = plan.centerOrigin();
        BoundingBox cb = plan.cityBounds();
        int groundY = centerOrigin.getY();
        int surfaceY = groundY - 1;
        RegionalPalette palette = plan.palette();

        int outX = gateDir.getStepX();
        int outZ = gateDir.getStepZ();
        Direction lateralDir = gateDir.getClockWise();
        int latX = lateralDir.getStepX();
        int latZ = lateralDir.getStepZ();

        int thresholdX = switch (gateDir) {
            case NORTH, SOUTH -> centerOrigin.getX();
            case WEST -> cb.minX();
            case EAST -> cb.maxX();
            default -> centerOrigin.getX();
        };
        int thresholdZ = switch (gateDir) {
            case WEST, EAST -> centerOrigin.getZ();
            case NORTH -> cb.minZ();
            case SOUTH -> cb.maxZ();
            default -> centerOrigin.getZ();
        };

        BlockState standingLantern = Blocks.LANTERN.defaultBlockState().hasProperty(LanternBlock.HANGING)
                ? Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false)
                : Blocks.LANTERN.defaultBlockState();

        // Ensure threshold row at wall edge (step = 0) has paved surface, solid foundation, and gate lanterns
        for (int lat = -gateHalf; lat <= gateHalf; lat++) {
            int tx = thresholdX + lat * latX;
            int tz = thresholdZ + lat * latZ;
            clearColumnAboveGrade(world, tx, groundY, tz, 6, centerOrigin, false, sitePrepOps);
            BlockState thresholdSurf = (Math.abs(lat) == gateHalf) ? roadPalette.curbBlock() : roadPalette.primarySurface();
            appendSolidSupportToRoadOps(world, tx, surfaceY, tz, supportDepth, centerOrigin, palette, thresholdSurf, gateApproachOps);
        }
        for (int side : new int[]{-(gateHalf + 1), gateHalf + 1}) {
            int px = thresholdX + side * latX;
            int pz = thresholdZ + side * latZ;
            appendSolidSupportToRoadOps(world, px, surfaceY, pz, supportDepth, centerOrigin, palette, roadPalette.pillarBlock(), gateApproachOps);
            gateApproachOps.add(new RoadBlockOp(new BlockPos(px, surfaceY + 1, pz), roadPalette.pillarBlock(), false));
            gateApproachOps.add(new RoadBlockOp(new BlockPos(px, surfaceY + 2, pz), roadPalette.wallBlock(), false));
            gateApproachOps.add(new RoadBlockOp(new BlockPos(px, surfaceY + 3, pz), standingLantern, true));
        }

        // Probe terrain 1..4 blocks outward from gate threshold to classify Underground Tunnel Ascent vs Water vs Dry Drop vs Flat/Rise
        if (plan.preset() == CityPreset.UNDERGROUND_CITY) {
            int overheadSurfaceY = Integer.MIN_VALUE;
            for (int probeStep = 2; probeStep <= 10; probeStep++) {
                int detected = probeNaturalSurfaceTopY(
                        world, thresholdX + outX * probeStep, thresholdZ + outZ * probeStep, groundY);
                if (detected > groundY + 2) {
                    overheadSurfaceY = Math.max(overheadSurfaceY, detected);
                    break;
                }
            }
            if (overheadSurfaceY > groundY + 2) {
                planUndergroundUpwardTunnelStaircase(
                        world, thresholdX, thresholdZ, groundY, surfaceY,
                        outX, outZ, latX, latZ, gateDir, gateHalf,
                        supportDepth, centerOrigin, palette, roadPalette, standingLantern,
                        overheadSurfaceY, sitePrepOps, gateApproachOps
                );
                return;
            }
        }

        boolean waterAhead = false;
        int detectedWaterTopY = Integer.MIN_VALUE;
        int firstStepGroundY = surfaceY;
        for (int s = 1; s <= 4; s++) {
            ColumnProbe probe = probeColumnSurface(world, thresholdX + outX * s, thresholdZ + outZ * s, surfaceY);
            if (s == 1 && probe.solidGroundY() != Integer.MIN_VALUE) {
                firstStepGroundY = probe.solidGroundY();
            }
            if (probe.isWaterAtSurface()) {
                waterAhead = true;
                detectedWaterTopY = Math.max(detectedWaterTopY, probe.waterTopY());
            }
        }

        int finalStep = 1;
        int finalDeckY = surfaceY;

        if (waterAhead && detectedWaterTopY != Integer.MIN_VALUE) {
            // WATER / PIER LANDING MODE
            int pierDeckY = Math.min(surfaceY, detectedWaterTopY + 1);
            int descentSteps = Math.max(1, surfaceY - pierDeckY);
            BlockState inwardStair = roadPalette.stairBlock()
                    .setValue(StairBlock.FACING, gateDir.getOpposite())
                    .setValue(StairBlock.HALF, Half.BOTTOM);

            int curStep = 1;
            for (int d = 0; d < descentSteps; d++) {
                int stepY = (pierDeckY < surfaceY) ? (surfaceY - d) : pierDeckY;
                int sx = thresholdX + outX * curStep;
                int sz = thresholdZ + outZ * curStep;
                emitStairOrDeckRow(world, sx, stepY, sz, latX, latZ, gateHalf, supportDepth, centerOrigin, palette,
                        roadPalette, inwardStair, true, d == descentSteps - 1, standingLantern, sitePrepOps, gateApproachOps);
                curStep++;
            }

            // Build 3-block supported Harbor Pier Landing at pierDeckY
            int pierStart = curStep;
            int pierEnd = pierStart + 2;
            for (int s = pierStart; s <= pierEnd; s++) {
                int sx = thresholdX + outX * s;
                int sz = thresholdZ + outZ * s;
                emitStairOrDeckRow(world, sx, pierDeckY, sz, latX, latZ, gateHalf, supportDepth, centerOrigin, palette,
                        roadPalette, roadPalette.primarySurface(), false, s == pierEnd, standingLantern, sitePrepOps, gateApproachOps);
            }
            finalStep = pierEnd;
            finalDeckY = pierDeckY;

            // Scan up to 16 blocks past pier for nearest shore or shallow landing
            int shoreStep = -1;
            int shoreGroundY = pierDeckY;
            for (int scan = 1; scan <= 16; scan++) {
                int s = pierEnd + scan;
                ColumnProbe probe = probeColumnSurface(world, thresholdX + outX * s, thresholdZ + outZ * s, surfaceY);
                if (probe.solidGroundY() != Integer.MIN_VALUE && !probe.isWaterAtSurface()) {
                    shoreStep = s;
                    shoreGroundY = probe.solidGroundY();
                    break;
                }
            }

            if (shoreStep > pierEnd) {
                // Span stone bridge/causeway out to shore with solid seabed pillars
                for (int s = pierEnd + 1; s < shoreStep; s++) {
                    int sx = thresholdX + outX * s;
                    int sz = thresholdZ + outZ * s;
                    boolean pillarRow = ((s - pierEnd) % 4 == 0) || (s == shoreStep - 1);
                    emitBridgeSpanRow(world, sx, pierDeckY, sz, latX, latZ, gateHalf, supportDepth, centerOrigin,
                            palette, roadPalette, pillarRow, s == shoreStep - 1, standingLantern, sitePrepOps, gateApproachOps);
                }
                // Connect smoothly if shore elevation differs from pierDeckY
                if (shoreGroundY < pierDeckY) {
                    int s = shoreStep;
                    for (int y = pierDeckY; y > shoreGroundY + 1 && (s - shoreStep) < 8; y--) {
                        int sx = thresholdX + outX * s;
                        int sz = thresholdZ + outZ * s;
                        emitStairOrDeckRow(world, sx, y, sz, latX, latZ, gateHalf, supportDepth, centerOrigin, palette,
                                roadPalette, inwardStair, false, false, standingLantern, sitePrepOps, gateApproachOps);
                        s++;
                    }
                    finalStep = s - 1;
                    finalDeckY = Math.max(shoreGroundY + 1, pierDeckY - (finalStep - shoreStep));
                } else if (shoreGroundY > pierDeckY) {
                    BlockState climbShoreStair = roadPalette.stairBlock()
                            .setValue(StairBlock.FACING, gateDir)
                            .setValue(StairBlock.HALF, Half.BOTTOM);
                    int s = shoreStep;
                    for (int y = pierDeckY + 1; y <= shoreGroundY && (s - shoreStep) < 6; y++) {
                        int sx = thresholdX + outX * s;
                        int sz = thresholdZ + outZ * s;
                        emitStairOrDeckRow(world, sx, y, sz, latX, latZ, gateHalf, supportDepth, centerOrigin, palette,
                                roadPalette, climbShoreStair, false, y == shoreGroundY, standingLantern, sitePrepOps, gateApproachOps);
                        s++;
                    }
                    finalStep = s - 1;
                    finalDeckY = Math.min(shoreGroundY, pierDeckY + (s - shoreStep));
                } else {
                    finalStep = shoreStep - 1;
                    finalDeckY = pierDeckY;
                }
            }
        } else if (firstStepGroundY < surfaceY) {
            // DRY SLOPE / DROP-OFF MODE: step downward until reaching natural solid ground
            BlockState inwardStair = roadPalette.stairBlock()
                    .setValue(StairBlock.FACING, gateDir.getOpposite())
                    .setValue(StairBlock.HALF, Half.BOTTOM);
            int curY = surfaceY;
            int s = 1;
            int descentCount = 0;
            int maxDescentSteps = 256;
            while (s <= maxDescentSteps && curY >= world.getMinBuildHeight() + 2) {
                int sx = thresholdX + outX * s;
                int sz = thresholdZ + outZ * s;
                ColumnProbe probe = probeColumnSurface(world, sx, sz, surfaceY);
                int targetGround = probe.solidGroundY() != Integer.MIN_VALUE ? probe.solidGroundY() : world.getMinBuildHeight();
                emitStairOrDeckRow(world, sx, curY, sz, latX, latZ, gateHalf, supportDepth, centerOrigin, palette,
                        roadPalette, inwardStair, s == 1, false, standingLantern, sitePrepOps, gateApproachOps);
                finalStep = s;
                finalDeckY = curY;
                if (curY <= targetGround + 1) {
                    // Add 1 bottom landing row with lanterns
                    int lx = thresholdX + outX * (s + 1);
                    int lz = thresholdZ + outZ * (s + 1);
                    int landingY = Math.max(world.getMinBuildHeight() + 1, curY - 1);
                    emitStairOrDeckRow(world, lx, landingY, lz, latX, latZ, gateHalf, supportDepth, centerOrigin, palette,
                            roadPalette, roadPalette.primarySurface(), false, true, standingLantern, sitePrepOps, gateApproachOps);
                    finalStep = s + 1;
                    finalDeckY = landingY;
                    break;
                }
                descentCount++;
                if (descentCount % 12 == 0) {
                    int l1x = thresholdX + outX * (s + 1);
                    int l1z = thresholdZ + outZ * (s + 1);
                    int l2x = thresholdX + outX * (s + 2);
                    int l2z = thresholdZ + outZ * (s + 2);
                    int midLandingY = Math.max(world.getMinBuildHeight() + 1, curY - 1);
                    emitStairOrDeckRow(world, l1x, midLandingY, l1z, latX, latZ, gateHalf, supportDepth, centerOrigin, palette,
                            roadPalette, roadPalette.primarySurface(), false, true, standingLantern, sitePrepOps, gateApproachOps);
                    emitStairOrDeckRow(world, l2x, midLandingY, l2z, latX, latZ, gateHalf, supportDepth, centerOrigin, palette,
                            roadPalette, roadPalette.primarySurface(), false, false, standingLantern, sitePrepOps, gateApproachOps);
                    finalStep = s + 2;
                    finalDeckY = midLandingY;
                    s += 3;
                    curY = midLandingY - 1;
                    continue;
                }
                curY--;
                s++;
            }
        } else {
            // DRY FLAT / GENTLE RISE MODE
            BlockState thresholdStair = roadPalette.stairBlock()
                    .setValue(StairBlock.FACING, gateDir.getOpposite())
                    .setValue(StairBlock.HALF, Half.BOTTOM);
            if (firstStepGroundY > groundY) {
                // Gentle rise outward: step upward toward higher terrain
                BlockState outwardClimbStair = roadPalette.stairBlock()
                        .setValue(StairBlock.FACING, gateDir)
                        .setValue(StairBlock.HALF, Half.BOTTOM);
                int stepsUp = Math.min(6, firstStepGroundY - surfaceY);
                for (int s = 1; s <= stepsUp; s++) {
                    int sx = thresholdX + outX * s;
                    int sz = thresholdZ + outZ * s;
                    int stepY = surfaceY + s;
                    emitStairOrDeckRow(world, sx, stepY, sz, latX, latZ, gateHalf, supportDepth, centerOrigin, palette,
                            roadPalette, outwardClimbStair, s == 1, s == stepsUp, standingLantern, sitePrepOps, gateApproachOps);
                    finalStep = s;
                    finalDeckY = stepY;
                }
            } else {
                // Flat terrain: flush grand entry stair + 1-block paved apron with flanking lanterns
                int s1x = thresholdX + outX;
                int s1z = thresholdZ + outZ;
                emitStairOrDeckRow(world, s1x, surfaceY, s1z, latX, latZ, gateHalf, supportDepth, centerOrigin, palette,
                        roadPalette, thresholdStair, true, false, standingLantern, sitePrepOps, gateApproachOps);
                int s2x = thresholdX + outX * 2;
                int s2z = thresholdZ + outZ * 2;
                emitStairOrDeckRow(world, s2x, surfaceY, s2z, latX, latZ, gateHalf, supportDepth, centerOrigin, palette,
                        roadPalette, roadPalette.primarySurface(), false, true, standingLantern, sitePrepOps, gateApproachOps);
                finalStep = 2;
                finalDeckY = surfaceY;
            }
        }

        // Clear overhanging trees/leaves/clutter 4 blocks beyond final landing so every gate entrance is unobstructed
        for (int ahead = 1; ahead <= 4; ahead++) {
            int s = finalStep + ahead;
            int ax = thresholdX + outX * s;
            int az = thresholdZ + outZ * s;
            for (int lat = -(gateHalf + 1); lat <= gateHalf + 1; lat++) {
                int cx = ax + lat * latX;
                int cz = az + lat * latZ;
                clearColumnAboveGrade(world, cx, finalDeckY + 1, cz, 6, centerOrigin, true, sitePrepOps);
            }
        }
    }

    private static void emitStairOrDeckRow(
            StructuralSanitizer.WorldView world,
            int centerX,
            int deckY,
            int centerZ,
            int latX,
            int latZ,
            int gateHalf,
            int supportDepth,
            BlockPos centerOrigin,
            @Nullable RegionalPalette palette,
            RoadPalette roadPalette,
            BlockState treadBlock,
            boolean topLanterns,
            boolean bottomLanterns,
            BlockState lanternState,
            List<SitePrepOp> sitePrepOps,
            List<RoadBlockOp> outOps
    ) {
        for (int lat = -gateHalf; lat <= gateHalf; lat++) {
            int x = centerX + lat * latX;
            int z = centerZ + lat * latZ;
            clearColumnAboveGrade(world, x, deckY + 1, z, 6, centerOrigin, false, sitePrepOps);
            BlockState surf = (treadBlock.getBlock() instanceof StairBlock || Math.abs(lat) < gateHalf)
                    ? treadBlock
                    : roadPalette.curbBlock();
            appendSolidSupportToRoadOps(world, x, deckY, z, supportDepth, centerOrigin, palette, surf, outOps);
        }
        for (int side : new int[]{-(gateHalf + 1), gateHalf + 1}) {
            int bx = centerX + side * latX;
            int bz = centerZ + side * latZ;
            clearColumnAboveGrade(world, bx, deckY + 1, bz, 6, centerOrigin, false, sitePrepOps);
            appendSolidSupportToRoadOps(world, bx, deckY, bz, supportDepth, centerOrigin, palette, roadPalette.pillarBlock(), outOps);
            outOps.add(new RoadBlockOp(new BlockPos(bx, deckY + 1, bz), roadPalette.wallBlock(), false));
            if (topLanterns || bottomLanterns) {
                outOps.add(new RoadBlockOp(new BlockPos(bx, deckY + 2, bz), lanternState, true));
            }
        }
    }

    private static void emitBridgeSpanRow(
            StructuralSanitizer.WorldView world,
            int centerX,
            int deckY,
            int centerZ,
            int latX,
            int latZ,
            int gateHalf,
            int supportDepth,
            BlockPos centerOrigin,
            @Nullable RegionalPalette palette,
            RoadPalette roadPalette,
            boolean placePillarSupports,
            boolean lanterns,
            BlockState lanternState,
            List<SitePrepOp> sitePrepOps,
            List<RoadBlockOp> outOps
    ) {
        for (int lat = -gateHalf; lat <= gateHalf; lat++) {
            int x = centerX + lat * latX;
            int z = centerZ + lat * latZ;
            clearColumnAboveGrade(world, x, deckY + 1, z, 6, centerOrigin, false, sitePrepOps);
            BlockState surf = (Math.abs(lat) == gateHalf) ? roadPalette.curbBlock() : roadPalette.primarySurface();
            if (placePillarSupports || Math.abs(lat) == gateHalf) {
                appendSolidSupportToRoadOps(world, x, deckY, z, supportDepth, centerOrigin, palette, surf, outOps);
            } else {
                BlockPos deckPos = new BlockPos(x, deckY, z);
                BlockPos subPos = new BlockPos(x, deckY - 1, z);
                if (world.isInWorldBounds(subPos)
                        && !StructuralSanitizer.isProtectedFromSitePrep(world.getBlockState(subPos), world.hasBlockEntity(subPos))) {
                    outOps.add(new RoadBlockOp(subPos, roadPalette.supportFillBlock(), false));
                }
                if (world.isInWorldBounds(deckPos)
                        && !StructuralSanitizer.isProtectedFromSitePrep(world.getBlockState(deckPos), world.hasBlockEntity(deckPos))) {
                    outOps.add(new RoadBlockOp(deckPos, surf, false));
                }
            }
        }
        for (int side : new int[]{-(gateHalf + 1), gateHalf + 1}) {
            int bx = centerX + side * latX;
            int bz = centerZ + side * latZ;
            clearColumnAboveGrade(world, bx, deckY + 1, bz, 6, centerOrigin, false, sitePrepOps);
            if (placePillarSupports) {
                appendSolidSupportToRoadOps(world, bx, deckY, bz, supportDepth, centerOrigin, palette, roadPalette.pillarBlock(), outOps);
            } else {
                outOps.add(new RoadBlockOp(new BlockPos(bx, deckY, bz), roadPalette.pillarBlock(), false));
            }
            outOps.add(new RoadBlockOp(new BlockPos(bx, deckY + 1, bz), roadPalette.wallBlock(), false));
            if (lanterns) {
                outOps.add(new RoadBlockOp(new BlockPos(bx, deckY + 2, bz), lanternState, true));
            }
        }
    }

    /**
     * Plans above-grade terrain/vegetation clearing and below-grade foundation fill across
     * all road corridors and zoned building lots.
     */
    public static List<SitePrepOp> planCorridorAndLotSitePrep(
            StructuralSanitizer.WorldView world,
            BlockPos centerOrigin,
            List<BlockPos> corridorCells,
            List<ZonedLot> lots,
            int maxFoundationFillDepth,
            @Nullable BlockState foundationFillBlock
    ) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(centerOrigin, "centerOrigin");
        Objects.requireNonNull(corridorCells, "corridorCells");
        Objects.requireNonNull(lots, "lots");

        int anchorY = centerOrigin.getY();
        Map<BlockPos, Integer> columnClearHeights = new LinkedHashMap<>();

        for (BlockPos cell : corridorCells) {
            BlockPos col = new BlockPos(cell.getX(), anchorY, cell.getZ());
            columnClearHeights.merge(col, 4, Math::max);
        }
        for (ZonedLot lot : lots) {
            BoundingBox box = lot.footprint();
            int lotClearHeight = Math.max(4, box.getYSpan());
            for (int x = box.minX(); x <= box.maxX(); x++) {
                for (int z = box.minZ(); z <= box.maxZ(); z++) {
                    BlockPos col = new BlockPos(x, anchorY, z);
                    columnClearHeights.merge(col, lotClearHeight, Math::max);
                }
            }
        }

        List<SitePrepOp> ops = new ArrayList<>();
        // 1. Clear Above Grade top-down
        for (Map.Entry<BlockPos, Integer> entry : columnClearHeights.entrySet()) {
            BlockPos col = entry.getKey();
            int maxClearY = Math.min(world.getMaxBuildHeight() - 1, anchorY + entry.getValue());
            for (int y = maxClearY; y >= anchorY; y--) {
                BlockPos target = new BlockPos(col.getX(), y, col.getZ());
                if (target.equals(centerOrigin) || !world.isInWorldBounds(target)) {
                    continue;
                }
                BlockState existing = world.getBlockState(target);
                if (existing.isAir()
                        || StructuralSanitizer.isProtectedFromSitePrep(existing, world.hasBlockEntity(target))) {
                    continue;
                }
                ops.add(new SitePrepOp(target, Blocks.AIR.defaultBlockState()));
            }
        }

        // 2. Fill Low Spots & Water Below Grade bottom-up
        int clampedDepth = Math.max(1, Math.min(128, maxFoundationFillDepth));
        BlockState subFill = (foundationFillBlock == null
                || foundationFillBlock.isAir()
                || foundationFillBlock.getBlock().defaultDestroyTime() < 0.0F
                || foundationFillBlock.hasBlockEntity())
                ? Blocks.DIRT.defaultBlockState()
                : foundationFillBlock;
        BlockState capFill = Blocks.COBBLESTONE.defaultBlockState();

        for (BlockPos col : columnClearHeights.keySet()) {
            List<BlockPos> fillColumn = new ArrayList<>();
            for (int dy = 1; dy <= clampedDepth; dy++) {
                int checkY = anchorY - dy;
                if (checkY < world.getMinBuildHeight()) {
                    break;
                }
                BlockPos target = new BlockPos(col.getX(), checkY, col.getZ());
                if (!world.isInWorldBounds(target) || target.equals(centerOrigin)) {
                    break;
                }
                BlockState existing = world.getBlockState(target);
                if (StructuralSanitizer.isProtectedFromSitePrep(existing, world.hasBlockEntity(target))) {
                    break;
                }
                if (!StructuralSanitizer.isVoidOrFluidSupportTarget(existing)) {
                    break;
                }
                fillColumn.add(target.immutable());
            }

            for (int i = fillColumn.size() - 1; i >= 0; i--) {
                BlockPos targetPos = fillColumn.get(i);
                BlockState fillState = (targetPos.getY() == anchorY - 1) ? capFill : subFill;
                ops.add(new SitePrepOp(targetPos, fillState));
            }
        }

        return List.copyOf(ops);
    }

    private static void addCavernAvenueArch(
            int archCenterX,
            int archCenterZ,
            int groundY,
            boolean nsAvenue,
            int halfRoadNeg,
            int halfRoadPos,
            BoundingBox cityBounds,
            List<ZonedLot> lots,
            RoadPalette roadPalette,
            BlockState hangingLantern,
            List<RoadBlockOp> outOps
    ) {
        if (!cityBounds.isInside(new BlockPos(archCenterX, groundY, archCenterZ))) {
            return;
        }
        int minSide = -(halfRoadNeg + 1);
        int maxSide = halfRoadPos + 1;
        for (int lat = minSide; lat <= maxSide; lat++) {
            int x = nsAvenue ? (archCenterX + lat) : archCenterX;
            int z = nsAvenue ? archCenterZ : (archCenterZ + lat);
            if (!cityBounds.isInside(new BlockPos(x, groundY, z)) || isInsideAnyLotXZ(lots, x, z)) {
                return;
            }
        }
        for (int side : new int[]{minSide, maxSide}) {
            int px = nsAvenue ? (archCenterX + side) : archCenterX;
            int pz = nsAvenue ? archCenterZ : (archCenterZ + side);
            for (int dy = 0; dy <= 4; dy++) {
                outOps.add(new RoadBlockOp(new BlockPos(px, groundY + dy, pz), roadPalette.pillarBlock(), false));
            }
        }
        for (int lat = minSide; lat <= maxSide; lat++) {
            int x = nsAvenue ? (archCenterX + lat) : archCenterX;
            int z = nsAvenue ? archCenterZ : (archCenterZ + lat);
            outOps.add(new RoadBlockOp(new BlockPos(x, groundY + 5, z), roadPalette.supportFillBlock(), false));
        }
        outOps.add(new RoadBlockOp(new BlockPos(archCenterX, groundY + 4, archCenterZ), hangingLantern, true));
    }

    public static List<BlockPos> computeCornerWatchtowerPatrolPosts(BoundingBox cityBounds, int groundY) {
        if (cityBounds == null || cityBounds.getXSpan() < 16 || cityBounds.getZSpan() < 16) {
            return List.of();
        }
        int pMinX = cityBounds.minX();
        int pMaxX = cityBounds.maxX();
        int pMinZ = cityBounds.minZ();
        int pMaxZ = cityBounds.maxZ();
        return List.of(
                new BlockPos(pMinX + 2, groundY + 3, pMinZ + 2),
                new BlockPos(pMaxX - 2, groundY + 3, pMinZ + 2),
                new BlockPos(pMinX + 2, groundY + 3, pMaxZ - 2),
                new BlockPos(pMaxX - 2, groundY + 3, pMaxZ - 2)
        );
    }

    public static BlockPos resolveCityBeaconBlockPos(CityLayoutPlan plan) {
        Objects.requireNonNull(plan, "plan");
        for (ZonedLot lot : plan.lots()) {
            if ("city_grand_clocktower".equals(lot.templateId().getPath())) {
                int bx = (lot.footprint().minX() + lot.footprint().maxX()) / 2;
                int bz = (lot.footprint().minZ() + lot.footprint().maxZ()) / 2;
                int by = lot.footprint().minY() + 16;
                return new BlockPos(bx, by, bz);
            }
        }
        return findFallbackBeaconPadCenter(plan.centerOrigin(), plan.cityBounds(), plan.lots());
    }

    private static BlockPos findFallbackBeaconPadCenter(
            BlockPos centerOrigin,
            BoundingBox cityBounds,
            List<ZonedLot> lots
    ) {
        int cx = centerOrigin.getX();
        int cz = centerOrigin.getZ();
        int groundY = centerOrigin.getY();
        int[][] candidates = {
                {cx + 5, cz - 5}, {cx - 5, cz - 5}, {cx + 5, cz + 5}, {cx - 5, cz + 5},
                {cx + 3, cz - 3}, {cx - 3, cz - 3}, {cx + 3, cz + 3}, {cx - 3, cz + 3}
        };
        for (int[] c : candidates) {
            int bx = c[0];
            int bz = c[1];
            boolean clear = bx - 1 > cityBounds.minX() + 3 && bx + 1 < cityBounds.maxX() - 3
                    && bz - 1 > cityBounds.minZ() + 3 && bz + 1 < cityBounds.maxZ() - 3;
            for (int x = bx - 1; x <= bx + 1 && clear; x++) {
                for (int z = bz - 1; z <= bz + 1; z++) {
                    if ((x == cx && z == cz) || isInsideAnyLotXZ(lots, x, z)) {
                        clear = false;
                        break;
                    }
                }
            }
            if (clear) {
                return new BlockPos(bx, groundY, bz);
            }
        }
        return new BlockPos(cx + 3, groundY, cz - 3);
    }

    private static void appendCivicBeaconMonument(
            BlockPos beaconPos,
            int groundY,
            int surfaceY,
            List<ZonedLot> lots,
            Set<BlockPos> roadXZFootprint,
            Set<BlockPos> occupiedDecor,
            RoadPalette roadPalette,
            BlockState standingLantern,
            List<RoadBlockOp> outMonumentOps,
            Map<BlockPos, RoadBlockOp> surfaceMap
    ) {
        int bx = beaconPos.getX();
        int bz = beaconPos.getZ();
        for (int x = bx - 1; x <= bx + 1; x++) {
            for (int z = bz - 1; z <= bz + 1; z++) {
                if (isInsideAnyLotXZ(lots, x, z)) {
                    continue;
                }
                BlockPos cell = new BlockPos(x, groundY, z);
                roadXZFootprint.add(cell);
                occupiedDecor.add(cell);
                BlockPos basePos = new BlockPos(x, surfaceY, z);
                surfaceMap.put(basePos, new RoadBlockOp(basePos, Blocks.IRON_BLOCK.defaultBlockState(), false));
                boolean isCorner = (x != bx && z != bz);
                if (isCorner) {
                    outMonumentOps.add(new RoadBlockOp(cell, roadPalette.pillarBlock(), false));
                    outMonumentOps.add(new RoadBlockOp(cell.above(1), standingLantern, true));
                }
            }
        }
        outMonumentOps.add(new RoadBlockOp(new BlockPos(bx, groundY, bz), Blocks.BEACON.defaultBlockState(), true));
    }

    private static boolean isInsideAnyCornerWatchtowerXZ(
            int x, int z, int pMinX, int pMaxX, int pMinZ, int pMaxZ
    ) {
        boolean nearWest = x >= pMinX && x <= pMinX + 4;
        boolean nearEast = x >= pMaxX - 4 && x <= pMaxX;
        boolean nearNorth = z >= pMinZ && z <= pMinZ + 4;
        boolean nearSouth = z >= pMaxZ - 4 && z <= pMaxZ;
        return (nearWest && nearNorth) || (nearEast && nearNorth) || (nearWest && nearSouth) || (nearEast && nearSouth);
    }

    private static void appendCornerWatchtowers(
            BoundingBox cityBounds,
            int groundY,
            int surfaceY,
            List<ZonedLot> lots,
            Set<BlockPos> roadXZFootprint,
            Set<BlockPos> occupiedDecor,
            RoadPalette roadPalette,
            BlockState standingLantern,
            List<RoadBlockOp> wallBlocks
    ) {
        if (cityBounds.getXSpan() < 24 || cityBounds.getZSpan() < 24) {
            return;
        }
        int pMinX = cityBounds.minX();
        int pMaxX = cityBounds.maxX();
        int pMinZ = cityBounds.minZ();
        int pMaxZ = cityBounds.maxZ();
        int[][] corners = {
                {pMinX, pMinZ, 1, 1},
                {pMaxX - 4, pMinZ, -1, 1},
                {pMinX, pMaxZ - 4, 1, -1},
                {pMaxX - 4, pMaxZ - 4, -1, -1}
        };
        for (int[] cor : corners) {
            int x1 = cor[0];
            int z1 = cor[1];
            int inXDir = cor[2];
            int inZDir = cor[3];
            boolean overlapsLot = false;
            for (int x = x1; x <= x1 + 4 && !overlapsLot; x++) {
                for (int z = z1; z <= z1 + 4; z++) {
                    if (isInsideAnyLotXZ(lots, x, z)) {
                        overlapsLot = true;
                        break;
                    }
                }
            }
            if (overlapsLot) {
                continue;
            }
            int doorX = (inXDir > 0) ? x1 + 4 : x1;
            int doorZ = z1 + 2;
            int catwalkZ = (inZDir > 0) ? z1 + 4 : z1;
            int catwalkX = (inXDir > 0) ? x1 + 4 : x1;
            for (int x = x1; x <= x1 + 4; x++) {
                for (int z = z1; z <= z1 + 4; z++) {
                    BlockPos floorCell = new BlockPos(x, groundY, z);
                    roadXZFootprint.add(floorCell);
                    occupiedDecor.add(floorCell);
                    wallBlocks.add(new RoadBlockOp(new BlockPos(x, surfaceY, z), roadPalette.curbBlock(), false));
                    boolean onEdge = x == x1 || x == x1 + 4 || z == z1 || z == z1 + 4;
                    boolean isCornerPillar = (x == x1 || x == x1 + 4) && (z == z1 || z == z1 + 4);
                    // Catwalk arch openings at groundY + 3..4 where wall ring=1 intersects watchtower
                    boolean inCatwalkPortal = ((x == catwalkX && z >= z1 + 1 && z <= z1 + 3)
                            || (z == catwalkZ && x >= x1 + 1 && x <= x1 + 3));
                    boolean inGroundDoor = (x == doorX && z == doorZ);
                    if (onEdge) {
                        for (int dy = 0; dy <= 5; dy++) {
                            if (inGroundDoor && dy <= 1) {
                                continue;
                            }
                            if (inCatwalkPortal && dy >= 3 && dy <= 4) {
                                continue;
                            }
                            BlockState st = isCornerPillar ? roadPalette.pillarBlock()
                                    : (dy >= 4 ? roadPalette.wallBlock() : roadPalette.curbBlock());
                            wallBlocks.add(new RoadBlockOp(new BlockPos(x, groundY + dy, z), st, false));
                        }
                        if (isCornerPillar) {
                            wallBlocks.add(new RoadBlockOp(new BlockPos(x, groundY + 6, z), roadPalette.battlementBlock(), false));
                            wallBlocks.add(new RoadBlockOp(new BlockPos(x, groundY + 7, z), standingLantern, true));
                        } else if ((Math.abs(x + z) % 2) == 0) {
                            wallBlocks.add(new RoadBlockOp(new BlockPos(x, groundY + 6, z), roadPalette.battlementBlock(), false));
                        }
                    } else {
                        // Interior patrol deck at groundY + 2 and upper lookout floor at groundY + 5
                        wallBlocks.add(new RoadBlockOp(new BlockPos(x, groundY + 2, z), roadPalette.primarySurface(), false));
                        wallBlocks.add(new RoadBlockOp(new BlockPos(x, groundY + 5, z), roadPalette.primarySurface(), false));
                    }
                }
            }
            // Watchtower interior furnishings: barrel, chest, ladder & deck lanterns
            int lx = x1 + 1;
            int lz = z1 + 1;
            BlockState ladder = Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.SOUTH);
            for (int dy = 0; dy <= 5; dy++) {
                wallBlocks.add(new RoadBlockOp(new BlockPos(lx, groundY + dy, lz), ladder, true));
            }
            wallBlocks.add(new RoadBlockOp(new BlockPos(x1 + 3, groundY, z1 + 1), Blocks.BARREL.defaultBlockState(), true));
            wallBlocks.add(new RoadBlockOp(new BlockPos(x1 + 1, groundY, z1 + 3), Blocks.CHEST.defaultBlockState(), true));
            wallBlocks.add(new RoadBlockOp(new BlockPos(x1 + 2, groundY + 3, z1 + 2), standingLantern, true));
            wallBlocks.add(new RoadBlockOp(new BlockPos(x1 + 2, groundY + 6, z1 + 2), standingLantern, true));
        }
    }

    private static BlockState selectAvenueSurface(
            int x,
            int z,
            int cx,
            int cz,
            int halfRoadNeg,
            int halfRoadPos,
            boolean isCurb,
            RoadPalette palette
    ) {
        if (isCurb) {
            return palette.curbBlock();
        }
        boolean inNsCenter = x >= cx - halfRoadNeg && x <= cx + halfRoadPos;
        boolean inEwCenter = z >= cz - halfRoadNeg && z <= cz + halfRoadPos;
        if (inNsCenter && inEwCenter) {
            return palette.intersectionSurface();
        }
        return ((Math.abs(x * 3 + z * 5) % 4) == 0) ? palette.secondarySurface() : palette.primarySurface();
    }

    private static void addRoadSurface(
            Map<BlockPos, RoadBlockOp> surfaceMap,
            Set<BlockPos> roadXZFootprint,
            int x,
            int groundY,
            int surfaceY,
            int z,
            BlockState state
    ) {
        BlockPos groundCell = new BlockPos(x, groundY, z);
        roadXZFootprint.add(groundCell);
        BlockPos surfacePos = new BlockPos(x, surfaceY, z);
        surfaceMap.putIfAbsent(surfacePos, new RoadBlockOp(surfacePos, state, false));
    }

    private static void carveSpurSegment(
            Map<BlockPos, RoadBlockOp> surfaceMap,
            Set<BlockPos> roadXZFootprint,
            List<ZonedLot> lots,
            int cx,
            int cz,
            int x,
            int z,
            int groundY,
            int surfaceY,
            boolean verticalSpur,
            RoadPalette palette
    ) {
        for (int w = -1; w <= 1; w++) {
            int px = verticalSpur ? x + w : x;
            int pz = verticalSpur ? z : z + w;
            if (px == cx && pz == cz) {
                continue;
            }
            if (isInsideAnyLotXZ(lots, px, pz)) {
                continue;
            }
            BlockState surf = (w == 0) ? palette.primarySurface() : palette.secondarySurface();
            addRoadSurface(surfaceMap, roadXZFootprint, px, groundY, surfaceY, pz, surf);
        }
    }

    private static void tryPlaceLamp(
            int x,
            int groundY,
            int z,
            BoundingBox cityBounds,
            List<ZonedLot> lots,
            Set<BlockPos> roadXZFootprint,
            Set<BlockPos> occupiedDecor,
            RoadPalette palette,
            List<RoadBlockOp> outLamps
    ) {
        tryPlaceLamp(x, groundY, z, cityBounds, lots, roadXZFootprint, occupiedDecor, palette, outLamps, false);
    }

    private static void tryPlaceLamp(
            int x,
            int groundY,
            int z,
            BoundingBox cityBounds,
            List<ZonedLot> lots,
            Set<BlockPos> roadXZFootprint,
            Set<BlockPos> occupiedDecor,
            RoadPalette palette,
            List<RoadBlockOp> outLamps,
            boolean excludeWallPerimeter
    ) {
        if (x <= cityBounds.minX() || x >= cityBounds.maxX() || z <= cityBounds.minZ() || z >= cityBounds.maxZ()) {
            return;
        }
        if (excludeWallPerimeter) {
            int ring = Math.min(Math.min(x - cityBounds.minX(), cityBounds.maxX() - x),
                    Math.min(z - cityBounds.minZ(), cityBounds.maxZ() - z));
            if (ring <= 2) {
                return;
            }
        }
        if (isInsideAnyLotXZ(lots, x, z)) {
            return;
        }
        BlockPos base = new BlockPos(x, groundY, z);
        if (roadXZFootprint.contains(base) || occupiedDecor.contains(base)) {
            return;
        }
        BlockState standingLantern = Blocks.LANTERN.defaultBlockState().hasProperty(LanternBlock.HANGING)
                ? Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false)
                : Blocks.LANTERN.defaultBlockState();

        occupiedDecor.add(base);
        outLamps.add(new RoadBlockOp(base, palette.lampBaseWall(), true));
        outLamps.add(new RoadBlockOp(base.above(1), palette.lampPostFence(), true));
        outLamps.add(new RoadBlockOp(base.above(2), palette.lampPostFence(), true));
        outLamps.add(new RoadBlockOp(base.above(3), standingLantern, true));
    }

    private static boolean isInsideAnyLotXZ(List<ZonedLot> lots, int x, int z) {
        for (ZonedLot lot : lots) {
            BoundingBox box = lot.footprint();
            if (x >= box.minX() && x <= box.maxX() && z >= box.minZ() && z <= box.maxZ()) {
                return true;
            }
        }
        return false;
    }
}
