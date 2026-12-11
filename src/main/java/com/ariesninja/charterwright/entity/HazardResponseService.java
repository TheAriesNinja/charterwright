package com.ariesninja.charterwright.entity;

import com.ariesninja.charterwright.engine.StructuralSanitizer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.StainedGlassBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import javax.annotation.Nullable;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Pure, deterministic fire, exposed-lava, and floodwater hazard classification and scanning
 * for {@link CitizenProfession#FIRE_WARDEN} settlement responders.
 */
public final class HazardResponseService {

    public enum HazardKind {
        FIRE,
        LAVA,
        FLOODWATER
    }

    public record HazardTarget(
            BlockPos pos,
            HazardKind kind,
            BlockState currentState,
            BlockState replacementState
    ) {
        public HazardTarget {
            pos = Objects.requireNonNull(pos, "pos").immutable();
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(currentState, "currentState");
            Objects.requireNonNull(replacementState, "replacementState");
        }
    }

    public interface HazardWorldView {
        boolean isLoaded(BlockPos pos);

        boolean isInWorldBounds(BlockPos pos);

        BlockState getBlockState(BlockPos pos);

        boolean hasBlockEntity(BlockPos pos);

        static HazardWorldView fromLevel(Level level) {
            Objects.requireNonNull(level, "level");
            return new HazardWorldView() {
                @Override
                public boolean isLoaded(BlockPos pos) {
                    return level.isLoaded(pos);
                }

                @Override
                public boolean isInWorldBounds(BlockPos pos) {
                    return level.isInWorldBounds(pos);
                }

                @Override
                public BlockState getBlockState(BlockPos pos) {
                    return level.getBlockState(pos);
                }

                @Override
                public boolean hasBlockEntity(BlockPos pos) {
                    return level.getBlockEntity(pos) != null;
                }
            };
        }
    }

    private static final Set<Block> FORGE_CONTAINMENT_BLOCKS = Set.of(
            Blocks.COBBLESTONE,
            Blocks.MOSSY_COBBLESTONE,
            Blocks.STONE,
            Blocks.STONE_BRICKS,
            Blocks.SMOOTH_STONE,
            Blocks.DEEPSLATE,
            Blocks.COBBLED_DEEPSLATE,
            Blocks.DEEPSLATE_BRICKS,
            Blocks.POLISHED_DEEPSLATE,
            Blocks.BRICKS,
            Blocks.NETHER_BRICKS,
            Blocks.BLACKSTONE,
            Blocks.POLISHED_BLACKSTONE,
            Blocks.POLISHED_BLACKSTONE_BRICKS,
            Blocks.IRON_BARS,
            Blocks.IRON_BLOCK,
            Blocks.CAULDRON,
            Blocks.LAVA_CAULDRON
    );

    private HazardResponseService() {
    }

    public static boolean isSuppressibleFire(@Nullable BlockState state) {
        if (state == null || state.isAir()) {
            return false;
        }
        Block block = state.getBlock();
        if (block instanceof CampfireBlock
                || block instanceof AbstractFurnaceBlock
                || block instanceof LanternBlock) {
            return false;
        }
        return state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE);
    }

    public static boolean isContainedForgeOrCauldron(HazardWorldView world, BlockPos pos) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(pos, "pos");
        BlockState here = world.getBlockState(pos);
        if (here.is(Blocks.LAVA_CAULDRON) || here.is(Blocks.CAULDRON)) {
            return true;
        }
        int walledSides = 0;
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos adj = pos.relative(dir);
            if (!world.isInWorldBounds(adj)) {
                continue;
            }
            BlockState adjState = world.getBlockState(adj);
            if (FORGE_CONTAINMENT_BLOCKS.contains(adjState.getBlock())
                    || adjState.getBlock() instanceof AbstractFurnaceBlock) {
                walledSides++;
            }
        }
        return walledSides == 4;
    }

    public static boolean isExposedHazardLava(HazardWorldView world, BlockPos pos) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(pos, "pos");
        BlockState state = world.getBlockState(pos);
        if (!state.is(Blocks.LAVA)) {
            return false;
        }
        return !isContainedForgeOrCauldron(world, pos);
    }

    public static boolean isDeliberateWaterFeature(HazardWorldView world, BlockPos pos) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(pos, "pos");

        // 1. Glass-covered street channel or courtyard well basin
        BlockState above = world.getBlockState(pos.above());
        if (above.is(Blocks.GLASS) || above.getBlock() instanceof TransparentBlock || above.getBlock() instanceof StainedGlassBlock) {
            return true;
        }

        // 2. Irrigation water near farmland / crops (e.g. CityCropFarm or village farm plots)
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = 0; dy <= 1; dy++) {
                    BlockPos check = pos.offset(dx, dy, dz);
                    if (!world.isInWorldBounds(check)) {
                        continue;
                    }
                    if (world.getBlockState(check).getBlock() instanceof FarmBlock) {
                        return true;
                    }
                }
            }
        }

        // 3. Contained 4-sided stone/brick cistern, fountain basin, or well curb
        int containedSides = 0;
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos adj = pos.relative(dir);
            if (!world.isInWorldBounds(adj)) {
                continue;
            }
            BlockState adjState = world.getBlockState(adj);
            if (adjState.is(Blocks.WATER) || FORGE_CONTAINMENT_BLOCKS.contains(adjState.getBlock())
                    || adjState.is(Blocks.SANDSTONE) || adjState.is(Blocks.PRISMARINE_BRICKS)
                    || adjState.is(Blocks.QUARTZ_BLOCK)) {
                // Only treat as contained if at least 1 solid wall/curb blocks overflow nearby
                if (!adjState.is(Blocks.WATER)) {
                    containedSides++;
                }
            }
        }
        return containedSides >= 4;
    }

    public static boolean isFloodwaterHazard(HazardWorldView world, BlockPos pos) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(pos, "pos");
        BlockState state = world.getBlockState(pos);
        if (!state.is(Blocks.WATER)) {
            return false;
        }
        return !isDeliberateWaterFeature(world, pos);
    }

    public static BlockState suppressionReplacement(BlockState hazardState) {
        Objects.requireNonNull(hazardState, "hazardState");
        if (hazardState.is(Blocks.LAVA)) {
            return hazardState.getFluidState().isSource()
                    ? Blocks.OBSIDIAN.defaultBlockState()
                    : Blocks.COBBLESTONE.defaultBlockState();
        }
        return Blocks.AIR.defaultBlockState();
    }

    public static Optional<HazardTarget> classifyHazard(HazardWorldView world, BlockPos pos) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(pos, "pos");
        if (!world.isInWorldBounds(pos) || !world.isLoaded(pos)) {
            return Optional.empty();
        }
        BlockState state = world.getBlockState(pos);
        if (StructuralSanitizer.isProtectedFromSitePrep(state, world.hasBlockEntity(pos))) {
            return Optional.empty();
        }
        if (isSuppressibleFire(state)) {
            return Optional.of(new HazardTarget(pos, HazardKind.FIRE, state, suppressionReplacement(state)));
        }
        if (isExposedHazardLava(world, pos)) {
            return Optional.of(new HazardTarget(pos, HazardKind.LAVA, state, suppressionReplacement(state)));
        }
        if (isFloodwaterHazard(world, pos)) {
            return Optional.of(new HazardTarget(pos, HazardKind.FLOODWATER, state, suppressionReplacement(state)));
        }
        return Optional.empty();
    }

    public static Optional<HazardTarget> scanNearestHazard(
            HazardWorldView world,
            @Nullable BoundingBox zoneBounds,
            BlockPos origin,
            int maxHorizontalRadius
    ) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(origin, "origin");
        int radius = Math.max(4, Math.min(48, maxHorizontalRadius));

        int minX = origin.getX() - radius;
        int maxX = origin.getX() + radius;
        int minZ = origin.getZ() - radius;
        int maxZ = origin.getZ() + radius;
        int minY = origin.getY() - 6;
        int maxY = origin.getY() + 14;
        if (zoneBounds != null) {
            minX = Math.max(minX, zoneBounds.minX());
            maxX = Math.min(maxX, zoneBounds.maxX());
            minZ = Math.max(minZ, zoneBounds.minZ());
            maxZ = Math.min(maxZ, zoneBounds.maxZ());
            minY = Math.max(minY, zoneBounds.minY());
            maxY = Math.min(maxY, zoneBounds.maxY());
        }

        HazardTarget bestFire = null;
        double bestFireDist = Double.MAX_VALUE;
        HazardTarget bestLava = null;
        double bestLavaDist = Double.MAX_VALUE;
        HazardTarget bestFlood = null;
        double bestFloodDist = Double.MAX_VALUE;

        for (int y = minY; y <= maxY; y++) {
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    Optional<HazardTarget> foundOpt = classifyHazard(world, pos);
                    if (foundOpt.isEmpty()) {
                        continue;
                    }
                    HazardTarget target = foundOpt.get();
                    double distSq = pos.distSqr(origin);
                    switch (target.kind()) {
                        case FIRE -> {
                            if (distSq < bestFireDist) {
                                bestFireDist = distSq;
                                bestFire = target;
                            }
                        }
                        case LAVA -> {
                            if (distSq < bestLavaDist) {
                                bestLavaDist = distSq;
                                bestLava = target;
                            }
                        }
                        case FLOODWATER -> {
                            if (distSq < bestFloodDist) {
                                bestFloodDist = distSq;
                                bestFlood = target;
                            }
                        }
                    }
                }
            }
        }

        if (bestFire != null) return Optional.of(bestFire);
        if (bestLava != null) return Optional.of(bestLava);
        return Optional.ofNullable(bestFlood);
    }
}
