package com.ariesninja.charterwright.zone;

import com.ariesninja.charterwright.blueprint.MirrorMode;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Persistent manifest entry for an active or completed structure inside a {@link CivicZoneRecord}.
 */
public record ZoneStructureRecord(
        UUID structureId,
        UUID zoneId,
        ResourceLocation blueprintId,
        String displayName,
        RegionalPalette palette,
        BlockPos worldOrigin,
        Direction facing,
        MirrorMode mirrorMode,
        BoundingBox bounds,
        ZoneStructureStatus status,
        int placedBlocks,
        int totalBlocks,
        boolean creativeMode,
        Map<Item, Integer> consumedMaterials
) {
    public ZoneStructureRecord {
        Objects.requireNonNull(structureId, "structureId");
        Objects.requireNonNull(zoneId, "zoneId");
        Objects.requireNonNull(blueprintId, "blueprintId");
        displayName = (displayName == null || displayName.isBlank()) ? blueprintId.getPath() : displayName.trim();
        palette = palette == null ? RegionalPalette.DEFAULT : palette;
        worldOrigin = Objects.requireNonNull(worldOrigin, "worldOrigin").immutable();
        facing = (facing == null || facing.getAxis() == Direction.Axis.Y) ? Direction.NORTH : facing;
        mirrorMode = mirrorMode == null ? MirrorMode.NONE : mirrorMode;
        Objects.requireNonNull(bounds, "bounds");
        status = status == null ? ZoneStructureStatus.QUEUED : status;
        placedBlocks = Math.max(0, placedBlocks);
        totalBlocks = Math.max(0, totalBlocks);
        consumedMaterials = consumedMaterials == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(consumedMaterials));
    }

    public int progressPercent() {
        if (totalBlocks <= 0) {
            return status == ZoneStructureStatus.COMPLETED ? 100 : 0;
        }
        return (int) Math.min(100L, Math.round((100.0D * placedBlocks) / totalBlocks));
    }

    public ZoneStructureRecord withStatusAndProgress(ZoneStructureStatus nextStatus, int nextPlaced, int nextTotal) {
        return new ZoneStructureRecord(
                structureId, zoneId, blueprintId, displayName, palette, worldOrigin,
                facing, mirrorMode, bounds, nextStatus, nextPlaced, nextTotal, creativeMode, consumedMaterials
        );
    }

    public ZoneStructureRecord withConsumedMaterials(Map<Item, Integer> updatedMaterials) {
        return new ZoneStructureRecord(
                structureId, zoneId, blueprintId, displayName, palette, worldOrigin,
                facing, mirrorMode, bounds, status, placedBlocks, totalBlocks, creativeMode, updatedMaterials
        );
    }
}
