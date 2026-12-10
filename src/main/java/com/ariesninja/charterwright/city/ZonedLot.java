package com.ariesninja.charterwright.city;

import com.ariesninja.charterwright.blueprint.RegionalPalette;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.Objects;

/**
 * Planned urban building parcel inside a {@link CityLayoutPlan}.
 */
public record ZonedLot(
        String lotId,
        CityDistrict district,
        CityBuildStage buildStage,
        ResourceLocation templateId,
        BlockPos worldOrigin,
        Direction facing,
        BoundingBox footprint,
        RegionalPalette palette,
        BlockPos roadConnectionPoint
) {
    public ZonedLot {
        Objects.requireNonNull(lotId, "lotId");
        Objects.requireNonNull(district, "district");
        Objects.requireNonNull(buildStage, "buildStage");
        Objects.requireNonNull(templateId, "templateId");
        worldOrigin = Objects.requireNonNull(worldOrigin, "worldOrigin").immutable();
        Objects.requireNonNull(facing, "facing");
        Objects.requireNonNull(footprint, "footprint");
        Objects.requireNonNull(palette, "palette");
        roadConnectionPoint = Objects.requireNonNull(roadConnectionPoint, "roadConnectionPoint").immutable();
    }
}
