package com.ariesninja.charterwright.city;

import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity.SitePrepOp;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.state.BlockState;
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
            List<RoadBlockOp> perimeterWallBlocks
    ) {
        public RoadNetworkPlan {
            corridorCells = corridorCells == null ? List.of() : List.copyOf(corridorCells);
            roadBlocks = roadBlocks == null ? List.of() : List.copyOf(roadBlocks);
            lampBlocks = lampBlocks == null ? List.of() : List.copyOf(lampBlocks);
            perimeterWallBlocks = perimeterWallBlocks == null ? List.of() : List.copyOf(perimeterWallBlocks);
        }

        public List<RoadBlockOp> allOrderedOps() {
            List<RoadBlockOp> combined = new ArrayList<>(
                    roadBlocks.size() + lampBlocks.size() + perimeterWallBlocks.size());
            combined.addAll(roadBlocks);
            combined.addAll(lampBlocks);
            combined.addAll(perimeterWallBlocks);
            return List.copyOf(combined);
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
            BlockState lampPostFence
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
                        Blocks.OAK_FENCE.defaultBlockState()
                );
                case SPRUCE_DEEPSLATE -> new RoadPalette(
                        Blocks.COBBLED_DEEPSLATE.defaultBlockState(),
                        Blocks.GRAVEL.defaultBlockState(),
                        Blocks.CHISELED_DEEPSLATE.defaultBlockState(),
                        Blocks.DEEPSLATE_BRICKS.defaultBlockState(),
                        Blocks.DEEPSLATE_BRICK_WALL.defaultBlockState(),
                        Blocks.DEEPSLATE_BRICK_SLAB.defaultBlockState(),
                        Blocks.COBBLED_DEEPSLATE_WALL.defaultBlockState(),
                        Blocks.SPRUCE_FENCE.defaultBlockState()
                );
                case BIRCH_SANDSTONE -> new RoadPalette(
                        Blocks.SMOOTH_SANDSTONE.defaultBlockState(),
                        Blocks.GRAVEL.defaultBlockState(),
                        Blocks.CHISELED_SANDSTONE.defaultBlockState(),
                        Blocks.CUT_SANDSTONE.defaultBlockState(),
                        Blocks.SANDSTONE_WALL.defaultBlockState(),
                        Blocks.SANDSTONE_SLAB.defaultBlockState(),
                        Blocks.SANDSTONE_WALL.defaultBlockState(),
                        Blocks.BIRCH_FENCE.defaultBlockState()
                );
                case DARK_OAK_STONE_BRICK -> new RoadPalette(
                        Blocks.STONE_BRICKS.defaultBlockState(),
                        Blocks.GRAVEL.defaultBlockState(),
                        Blocks.POLISHED_ANDESITE.defaultBlockState(),
                        Blocks.MOSSY_STONE_BRICKS.defaultBlockState(),
                        Blocks.STONE_BRICK_WALL.defaultBlockState(),
                        Blocks.STONE_BRICK_SLAB.defaultBlockState(),
                        Blocks.STONE_BRICK_WALL.defaultBlockState(),
                        Blocks.DARK_OAK_FENCE.defaultBlockState()
                );
            };
        }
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

        int wallInset = includePerimeterWall ? 1 : 0;
        int roadMinX = cityBounds.minX() + wallInset;
        int roadMaxX = cityBounds.maxX() - wallInset;
        int roadMinZ = cityBounds.minZ() + wallInset;
        int roadMaxZ = cityBounds.maxZ() - wallInset;

        // 1. Central square plaza (radius 4)
        for (int x = cx - 4; x <= cx + 4; x++) {
            for (int z = cz - 4; z <= cz + 4; z++) {
                if (x < cityBounds.minX() || x > cityBounds.maxX() || z < cityBounds.minZ() || z > cityBounds.maxZ()) {
                    continue;
                }
                if (x == cx && z == cz) {
                    continue; // Preserve center anchor (e.g., Charter Stone)
                }
                if (isInsideAnyLotXZ(lots, x, z)) {
                    continue;
                }
                boolean isCornerOrEdge = Math.abs(x - cx) == 4 || Math.abs(z - cz) == 4;
                BlockState surf = isCornerOrEdge
                        ? roadPalette.curbBlock()
                        : ((Math.abs(x + z) % 3 == 0) ? roadPalette.intersectionSurface() : roadPalette.primarySurface());
                BlockPos cell = new BlockPos(x, groundY, z);
                roadXZFootprint.add(cell);
                surfaceMap.put(new BlockPos(x, surfaceY, z), new RoadBlockOp(new BlockPos(x, surfaceY, z), surf, false));
            }
        }

        // 2. Main N-S and E-W avenues
        for (int z = roadMinZ; z <= roadMaxZ; z++) {
            for (int x = cx - halfRoadNeg - 1; x <= cx + halfRoadPos + 1; x++) {
                if (x == cx && z == cz) {
                    continue;
                }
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
                if (x == cx && z == cz) {
                    continue;
                }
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

        // Periodic avenue lamps every 10 blocks outward along curbs
        for (int offset = 12; offset <= Math.max(cityBounds.getXSpan(), cityBounds.getZSpan()) / 2 - 3; offset += 10) {
            tryPlaceLamp(cx - halfRoadNeg - 2, groundY, cz - offset, cityBounds, lots, roadXZFootprint, occupiedDecor, roadPalette, lampBlocks);
            tryPlaceLamp(cx + halfRoadPos + 2, groundY, cz + offset, cityBounds, lots, roadXZFootprint, occupiedDecor, roadPalette, lampBlocks);
            tryPlaceLamp(cx - offset, groundY, cz + halfRoadPos + 2, cityBounds, lots, roadXZFootprint, occupiedDecor, roadPalette, lampBlocks);
            tryPlaceLamp(cx + offset, groundY, cz - halfRoadNeg - 2, cityBounds, lots, roadXZFootprint, occupiedDecor, roadPalette, lampBlocks);
        }

        // 5. Optional perimeter defensive wall along cityBounds edge with 5-wide N/S/E/W gate archways
        List<RoadBlockOp> wallBlocks = new ArrayList<>();
        if (includePerimeterWall) {
            int pMinX = cityBounds.minX();
            int pMaxX = cityBounds.maxX();
            int pMinZ = cityBounds.minZ();
            int pMaxZ = cityBounds.maxZ();
            int gateHalf = Math.max(2, halfRoadPos + 1);

            for (int x = pMinX; x <= pMaxX; x++) {
                for (int z = pMinZ; z <= pMaxZ; z++) {
                    boolean onEdge = x == pMinX || x == pMaxX || z == pMinZ || z == pMaxZ;
                    if (!onEdge || isInsideAnyLotXZ(lots, x, z)) {
                        continue;
                    }
                    boolean inGateGap = (Math.abs(x - cx) <= gateHalf) || (Math.abs(z - cz) <= gateHalf);
                    if (inGateGap) {
                        continue;
                    }
                    BlockPos base = new BlockPos(x, groundY, z);
                    if (occupiedDecor.contains(base)) {
                        continue;
                    }
                    roadXZFootprint.add(base);
                    wallBlocks.add(new RoadBlockOp(base, roadPalette.curbBlock(), false));
                    wallBlocks.add(new RoadBlockOp(base.above(1), roadPalette.curbBlock(), false));
                    wallBlocks.add(new RoadBlockOp(base.above(2), roadPalette.wallBlock(), false));
                    if ((Math.abs(x + z) % 2) == 0) {
                        wallBlocks.add(new RoadBlockOp(base.above(3), roadPalette.battlementBlock(), false));
                    }
                }
            }
        }

        List<BlockPos> corridorCells = new ArrayList<>(roadXZFootprint);
        for (RoadBlockOp lamp : lampBlocks) {
            BlockPos xz = new BlockPos(lamp.pos().getX(), groundY, lamp.pos().getZ());
            if (roadXZFootprint.add(xz)) {
                corridorCells.add(xz);
            }
        }

        return new RoadNetworkPlan(
                corridorCells,
                new ArrayList<>(surfaceMap.values()),
                lampBlocks,
                wallBlocks
        );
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
        int clampedDepth = Math.max(1, Math.min(32, maxFoundationFillDepth));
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
                boolean replaceable = existing.isAir()
                        || !existing.getFluidState().isEmpty()
                        || existing.canBeReplaced();
                if (!replaceable) {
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
        if (x <= cityBounds.minX() || x >= cityBounds.maxX() || z <= cityBounds.minZ() || z >= cityBounds.maxZ()) {
            return;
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
