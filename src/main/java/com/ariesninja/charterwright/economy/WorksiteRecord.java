package com.ariesninja.charterwright.economy;

import com.ariesninja.charterwright.block.ControllerState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Immutable persistence record representing a Construction Controller worksite.
 */
public record WorksiteRecord(
        UUID jobId,
        ResourceKey<Level> dimension,
        BlockPos controllerPos,
        ResourceLocation blueprintId,
        UUID ownerUuid,
        Optional<UUID> settlementId,
        Direction facing,
        boolean creativeBypass,
        ControllerState state,
        int cursorIndex,
        int totalBlocks,
        BlockPos minBound,
        BlockPos maxBound
) {
    public WorksiteRecord {
        Objects.requireNonNull(jobId, "jobId");
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(controllerPos, "controllerPos");
        Objects.requireNonNull(blueprintId, "blueprintId");
        Objects.requireNonNull(ownerUuid, "ownerUuid");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(minBound, "minBound");
        Objects.requireNonNull(maxBound, "maxBound");

        controllerPos = controllerPos.immutable();
        settlementId = settlementId == null ? Optional.empty() : settlementId;
        facing = (facing == null || facing.getAxis() == Direction.Axis.Y) ? Direction.NORTH : facing;
        totalBlocks = Math.max(0, totalBlocks);
        cursorIndex = totalBlocks > 0
                ? Math.max(0, Math.min(cursorIndex, totalBlocks))
                : Math.max(0, cursorIndex);

        int normMinX = Math.min(minBound.getX(), maxBound.getX());
        int normMinY = Math.min(minBound.getY(), maxBound.getY());
        int normMinZ = Math.min(minBound.getZ(), maxBound.getZ());
        int normMaxX = Math.max(minBound.getX(), maxBound.getX());
        int normMaxY = Math.max(minBound.getY(), maxBound.getY());
        int normMaxZ = Math.max(minBound.getZ(), maxBound.getZ());
        minBound = new BlockPos(normMinX, normMinY, normMinZ);
        maxBound = new BlockPos(normMaxX, normMaxY, normMaxZ);
    }

    /**
     * Returns {@code true} if the worksite is actively executing or waiting for materials
     * and therefore holds a spatial reservation across restarts.
     */
    public boolean isActive() {
        return state == ControllerState.SITE_PREP
                || state == ControllerState.BUILDING
                || state == ControllerState.WAITING_FOR_RESOURCES
                || state == ControllerState.DECONSTRUCTING;
    }

    public BoundingBox toBoundingBox() {
        return new BoundingBox(
                minBound.getX(), minBound.getY(), minBound.getZ(),
                maxBound.getX(), maxBound.getY(), maxBound.getZ()
        );
    }

    public double progressPercent() {
        if (totalBlocks <= 0) {
            return state == ControllerState.COMPLETED ? 100.0 : 0.0;
        }
        return (100.0 * cursorIndex) / totalBlocks;
    }
}
