package com.ariesninja.charterwright.city;

import com.ariesninja.charterwright.blueprint.RegionalPalette;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable city masterplan containing zoned district lots and the connecting road/lantern/wall network.
 */
public record CityLayoutPlan(
        UUID cityJobId,
        String presetName,
        CityPreset preset,
        RegionalPalette palette,
        BlockPos centerOrigin,
        BoundingBox cityBounds,
        int roadWidth,
        int lotSpacing,
        boolean includePerimeterWall,
        List<ZonedLot> lots,
        RoadNetworkPlanner.RoadNetworkPlan roadNetwork
) {
    public CityLayoutPlan {
        Objects.requireNonNull(cityJobId, "cityJobId");
        presetName = (presetName == null || presetName.isBlank())
                ? (preset != null ? preset.displayName() : "Custom City")
                : presetName.trim();
        Objects.requireNonNull(preset, "preset");
        Objects.requireNonNull(palette, "palette");
        centerOrigin = Objects.requireNonNull(centerOrigin, "centerOrigin").immutable();
        Objects.requireNonNull(cityBounds, "cityBounds");
        Objects.requireNonNull(roadNetwork, "roadNetwork");
        lots = lots == null ? List.of() : List.copyOf(lots);
    }

    public List<ZonedLot> lotsInStage(CityBuildStage stage) {
        return lots.stream().filter(l -> l.buildStage() == stage).toList();
    }

    public List<ZonedLot> lotsInDistrict(CityDistrict district) {
        return lots.stream().filter(l -> l.district() == district).toList();
    }
}
