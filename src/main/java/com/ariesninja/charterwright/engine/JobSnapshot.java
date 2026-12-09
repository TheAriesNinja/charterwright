package com.ariesninja.charterwright.engine;

import com.ariesninja.charterwright.api.TemplateRegistry.PlacedBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Immutable self-contained snapshot of a sanitized and dependency-sorted build job.
 * Once created, executing this snapshot does not consult {@code TemplateRegistry}.
 */
public record JobSnapshot(
        UUID jobId,
        UUID ownerId,
        Optional<UUID> settlementId,
        ResourceLocation templateId,
        ResourceKey<Level> dimension,
        BlockPos worldOrigin,
        BoundingBox bounds,
        JobType jobType,
        List<BlockPos> clearablePositions,
        List<PlacedBlock> primaryPassBlocks,
        List<PlacedBlock> secondaryPassBlocks
) {
    public JobSnapshot {
        Objects.requireNonNull(jobId, "jobId");
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(settlementId, "settlementId");
        Objects.requireNonNull(templateId, "templateId");
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(worldOrigin, "worldOrigin");
        Objects.requireNonNull(bounds, "bounds");
        Objects.requireNonNull(jobType, "jobType");
        Objects.requireNonNull(clearablePositions, "clearablePositions");
        Objects.requireNonNull(primaryPassBlocks, "primaryPassBlocks");
        Objects.requireNonNull(secondaryPassBlocks, "secondaryPassBlocks");

        worldOrigin = worldOrigin.immutable();
        bounds = copyBox(bounds);
        clearablePositions = clearablePositions.stream()
                .map(pos -> Objects.requireNonNull(pos, "clearable position").immutable())
                .toList();
        primaryPassBlocks = List.copyOf(primaryPassBlocks);
        secondaryPassBlocks = List.copyOf(secondaryPassBlocks);
    }

    @Override
    public BoundingBox bounds() {
        return copyBox(bounds);
    }

    public int totalBlocks() {
        return primaryPassBlocks.size() + secondaryPassBlocks.size();
    }

    private static BoundingBox copyBox(BoundingBox box) {
        return new BoundingBox(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
    }
}
