package com.ariesninja.charterwright.client.render;

import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.Objects;

/**
 * Pure-Java bounding-box and entrance-face calculator for lightweight wireframe blueprint previews.
 */
public final class PreviewBoundsCalculator {

    private static final double ENTRANCE_THICKNESS = 0.12D;

    public record PreviewBox(AABB footprintBox, AABB entranceMarkerBox, Direction effectiveFacing) {
    }

    private PreviewBoundsCalculator() {
    }

    /**
     * Computes wireframe bounds matching {@link ConstructionControllerBlockEntity} outward ground-level placement
     * when aiming at a Construction Controller block.
     */
    public static PreviewBox calculateForController(
            BlockPos controllerPos,
            int width,
            int height,
            int length,
            @Nullable Direction baseFacing,
            int rotationSteps
    ) {
        Objects.requireNonNull(controllerPos, "controllerPos");
        int w = Math.max(1, width);
        int h = Math.max(1, height);
        int l = Math.max(1, length);

        Direction effectiveFacing = ConstructionControllerBlockEntity.computeEffectiveFacing(baseFacing, rotationSteps);
        boolean swapped = effectiveFacing.getAxis() == Direction.Axis.X;
        int spanX = swapped ? l : w;
        int spanZ = swapped ? w : l;

        BlockPos footprintMin = ConstructionControllerBlockEntity.computeFootprintMin(
                controllerPos, effectiveFacing, spanX, spanZ);
        return calculate(footprintMin, w, h, l, baseFacing, rotationSteps);
    }

    public static PreviewBox calculate(
            BlockPos anchorOrigin,
            int width,
            int height,
            int length,
            @Nullable Direction baseFacing,
            int rotationSteps
    ) {
        Objects.requireNonNull(anchorOrigin, "anchorOrigin");
        int w = Math.max(1, width);
        int h = Math.max(1, height);
        int l = Math.max(1, length);

        Direction startFacing = (baseFacing == null || baseFacing.getAxis() == Direction.Axis.Y)
                ? Direction.NORTH
                : baseFacing;
        int steps = Math.floorMod(rotationSteps, 4);
        Direction effectiveFacing = startFacing;
        for (int i = 0; i < steps; i++) {
            effectiveFacing = effectiveFacing.getClockWise();
        }

        // Default unrotated orientation aligns length along Z (North/South) and width along X
        boolean swapped = effectiveFacing.getAxis() == Direction.Axis.X;
        int spanX = swapped ? l : w;
        int spanZ = swapped ? w : l;

        double minX = anchorOrigin.getX();
        double minY = anchorOrigin.getY();
        double minZ = anchorOrigin.getZ();
        double maxX = minX + spanX;
        double maxY = minY + h;
        double maxZ = minZ + spanZ;

        AABB footprint = new AABB(minX, minY, minZ, maxX, maxY, maxZ);
        double markerMaxY = minY + Math.min(1.0D, h);

        AABB entranceMarker = switch (effectiveFacing) {
            case NORTH -> new AABB(minX, minY, minZ, maxX, markerMaxY, minZ + ENTRANCE_THICKNESS);
            case SOUTH -> new AABB(minX, minY, maxZ - ENTRANCE_THICKNESS, maxX, markerMaxY, maxZ);
            case WEST -> new AABB(minX, minY, minZ, minX + ENTRANCE_THICKNESS, markerMaxY, maxZ);
            case EAST -> new AABB(maxX - ENTRANCE_THICKNESS, minY, minZ, maxX, markerMaxY, maxZ);
            default -> new AABB(minX, minY, minZ, maxX, markerMaxY, minZ + ENTRANCE_THICKNESS);
        };

        return new PreviewBox(footprint, entranceMarker, effectiveFacing);
    }
}
