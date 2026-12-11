package com.ariesninja.charterwright.engine;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.city.RoadNetworkPlanner;
import com.ariesninja.charterwright.city.RoadNetworkPlanner.RoadBlockOp;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Generates outward-facing exterior entry stairs/steps in front of elevated building doorways so
 * players and NPCs can walk smoothly between street/terrain level and doorway thresholds.
 */
public final class ExteriorDoorwayStairPlanner {

    public static final int MAX_EXTERIOR_DOORWAY_DROP = 16;

    private ExteriorDoorwayStairPlanner() {
    }

    public static List<RoadBlockOp> planDoorwayStairs(
            StructuralSanitizer.WorldView world,
            BlueprintDefinition transformedBlueprint,
            BlockPos worldOrigin,
            @Nullable RegionalPalette palette,
            @Nullable BlockPos protectedAnchor
    ) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(transformedBlueprint, "transformedBlueprint");
        Objects.requireNonNull(worldOrigin, "worldOrigin");

        int localMinX = Integer.MAX_VALUE;
        int localMaxX = Integer.MIN_VALUE;
        int localMinZ = Integer.MAX_VALUE;
        int localMaxZ = Integer.MIN_VALUE;
        for (BlockPos rel : transformedBlueprint.blocks().keySet()) {
            localMinX = Math.min(localMinX, rel.getX());
            localMaxX = Math.max(localMaxX, rel.getX());
            localMinZ = Math.min(localMinZ, rel.getZ());
            localMaxZ = Math.max(localMaxZ, rel.getZ());
        }
        if (localMinX == Integer.MAX_VALUE) {
            return List.of();
        }

        BlockState stairBase = stairForPalette(palette);
        BlockState supportFill = RoadNetworkPlanner.selectFoundationBlock(palette, 64, 64, true);
        Map<BlockPos, RoadBlockOp> opsByPos = new LinkedHashMap<>();

        for (Map.Entry<BlockPos, BlockState> entry : transformedBlueprint.blocks().entrySet()) {
            BlockState state = entry.getValue();
            if (!(state.getBlock() instanceof DoorBlock)
                    || !state.hasProperty(DoorBlock.HALF)
                    || state.getValue(DoorBlock.HALF) != DoubleBlockHalf.LOWER
                    || !state.hasProperty(DoorBlock.FACING)) {
                continue;
            }
            BlockPos rel = entry.getKey();
            Direction outward = resolveExteriorDirection(
                    transformedBlueprint.blocks(), rel, state.getValue(DoorBlock.FACING),
                    localMinX, localMaxX, localMinZ, localMaxZ);
            if (outward == null) {
                continue;
            }

            BlockPos thresholdPos = worldOrigin.offset(rel);
            int stepY = thresholdPos.getY() - 1;
            BlockState inwardStair = stairBase
                    .setValue(StairBlock.FACING, outward.getOpposite())
                    .setValue(StairBlock.HALF, Half.BOTTOM);

            for (int step = 1; step <= MAX_EXTERIOR_DOORWAY_DROP; step++) {
                int targetY = stepY - (step - 1);
                if (targetY < world.getMinBuildHeight()) {
                    break;
                }
                BlockPos treadPos = thresholdPos.relative(outward, step).atY(targetY).immutable();
                if (!world.isInWorldBounds(treadPos) || treadPos.equals(protectedAnchor)) {
                    break;
                }
                BlockState existing = world.getBlockState(treadPos);
                if (StructuralSanitizer.isProtectedCoreBlock(existing) || world.hasBlockEntity(treadPos)) {
                    break;
                }

                // Clear 2-block headroom above tread so NPCs/players can walk freely
                for (int hy = 1; hy <= 2; hy++) {
                    BlockPos headPos = treadPos.above(hy);
                    if (world.isInWorldBounds(headPos)
                            && !headPos.equals(protectedAnchor)
                            && !world.hasBlockEntity(headPos)
                            && !StructuralSanitizer.isProtectedCoreBlock(world.getBlockState(headPos))) {
                        BlockState existingHead = world.getBlockState(headPos);
                        if (!existingHead.isAir()
                                && StructuralSanitizer.isInteriorClearableFoliageOrClutter(existingHead)) {
                            opsByPos.put(headPos, new RoadBlockOp(headPos, Blocks.AIR.defaultBlockState(), false));
                        }
                    }
                }

                // Support under tread if floating or submerged
                for (int dy = 1; dy <= 6; dy++) {
                    BlockPos under = treadPos.below(dy);
                    if (!world.isInWorldBounds(under) || under.equals(protectedAnchor)) {
                        break;
                    }
                    BlockState underState = world.getBlockState(under);
                    if (StructuralSanitizer.isProtectedFromSitePrep(underState, world.hasBlockEntity(under))
                            || !StructuralSanitizer.isVoidOrFluidSupportTarget(underState)) {
                        break;
                    }
                    opsByPos.put(under, new RoadBlockOp(under, supportFill, false));
                }

                if (existing.isAir()
                        || StructuralSanitizer.isFluid(existing)
                        || StructuralSanitizer.isInteriorClearableFoliageOrClutter(existing)) {
                    opsByPos.put(treadPos, new RoadBlockOp(treadPos, inwardStair, false));
                    continue;
                }

                // Step into solid terrain only at step 1 if we haven't placed stairs yet; stop once solid ground reached
                if (step == 1 && !existing.isAir()) {
                    break;
                }
                break;
            }
        }
        return List.copyOf(opsByPos.values());
    }

    public static List<BlockPos> applyToServerLevel(ServerLevel level, List<RoadBlockOp> ops) {
        if (level == null || ops == null || ops.isEmpty()) {
            return List.of();
        }
        List<BlockPos> placed = new ArrayList<>(ops.size());
        for (RoadBlockOp op : ops) {
            BlockPos pos = op.pos();
            if (!level.isLoaded(pos) || !level.isInWorldBounds(pos)) {
                continue;
            }
            if (level.getBlockEntity(pos) != null || StructuralSanitizer.isProtectedCoreBlock(level.getBlockState(pos))) {
                continue;
            }
            level.setBlock(pos, op.state(), Block.UPDATE_ALL);
            if (!op.state().isAir()) {
                placed.add(pos.immutable());
            }
        }
        return placed;
    }

    @Nullable
    private static Direction resolveExteriorDirection(
            Map<BlockPos, BlockState> blocks,
            BlockPos doorRel,
            Direction doorFacing,
            int minX,
            int maxX,
            int minZ,
            int maxZ
    ) {
        if (doorRel.getZ() == minZ) return Direction.NORTH;
        if (doorRel.getZ() == maxZ) return Direction.SOUTH;
        if (doorRel.getX() == minX) return Direction.WEST;
        if (doorRel.getX() == maxX) return Direction.EAST;

        // Check porch/recessed exterior face where outside cell has no blueprint block & no interior roof
        for (Direction candidate : new Direction[]{doorFacing, doorFacing.getOpposite()}) {
            BlockPos outside = doorRel.relative(candidate);
            if (!blocks.containsKey(outside) && !blocks.containsKey(outside.above(2))) {
                return candidate;
            }
        }
        return null;
    }

    private static BlockState stairForPalette(@Nullable RegionalPalette palette) {
        RegionalPalette effective = palette != null ? palette : RegionalPalette.DEFAULT;
        return switch (effective) {
            case DEFAULT, OAK_COBBLE, DARK_OAK_STONE_BRICK -> Blocks.STONE_BRICK_STAIRS.defaultBlockState();
            case SPRUCE_DEEPSLATE -> Blocks.DEEPSLATE_BRICK_STAIRS.defaultBlockState();
            case BIRCH_SANDSTONE -> Blocks.SANDSTONE_STAIRS.defaultBlockState();
            case CHERRY_CALCITE -> Blocks.POLISHED_ANDESITE_STAIRS.defaultBlockState();
            case MANGROVE_COPPER -> Blocks.MUD_BRICK_STAIRS.defaultBlockState();
            case ACACIA_TERRACOTTA -> Blocks.RED_SANDSTONE_STAIRS.defaultBlockState();
            case BAMBOO_PURPUR -> Blocks.END_STONE_BRICK_STAIRS.defaultBlockState();
            case WARPED_PRISMARINE -> Blocks.PRISMARINE_BRICK_STAIRS.defaultBlockState();
            case CRIMSON_BLACKSTONE -> Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS.defaultBlockState();
            case PROGRAMMER_ART_HERITAGE -> Blocks.MOSSY_COBBLESTONE_STAIRS.defaultBlockState();
            case HIGH_CONTRAST_CITADEL -> Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS.defaultBlockState();
            case WINTER_DROP_FROST -> Blocks.DEEPSLATE_BRICK_STAIRS.defaultBlockState();
            case TRADE_REBALANCE_GUILD -> Blocks.MUD_BRICK_STAIRS.defaultBlockState();
        };
    }
}
