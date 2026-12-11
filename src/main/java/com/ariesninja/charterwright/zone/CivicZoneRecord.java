package com.ariesninja.charterwright.zone;

import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.SettlementTier;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Persistent record for a paired Charter Stone + Construction Controller 144x144x144 Civic Core cube
 * (or unified City Planner zone) and its structure manifest.
 */
public record CivicZoneRecord(
        UUID zoneId,
        String name,
        UUID ownerUuid,
        ResourceKey<Level> dimension,
        BlockPos charterStonePos,
        @Nullable BlockPos controllerPos,
        boolean paired,
        boolean cityPlannerZone,
        SettlementTier tier,
        BlockPos centerPos,
        int minX,
        int minY,
        int minZ,
        int maxX,
        int maxY,
        int maxZ,
        List<ZoneStructureRecord> structures,
        boolean cityStarted,
        boolean singleBuildingCommandMode,
        List<BlockPos> cityInfrastructureBlocks,
        int maxFoundationDepth
) {
    public static final int CUBE_SIDE_LENGTH = 144;
    public static final int CUBE_HALF_NEG = 72;
    public static final int CUBE_HALF_POS = 71;

    public CivicZoneRecord(
            UUID zoneId,
            String name,
            UUID ownerUuid,
            ResourceKey<Level> dimension,
            BlockPos charterStonePos,
            @Nullable BlockPos controllerPos,
            boolean paired,
            boolean cityPlannerZone,
            SettlementTier tier,
            BlockPos centerPos,
            int minX,
            int minY,
            int minZ,
            int maxX,
            int maxY,
            int maxZ,
            List<ZoneStructureRecord> structures
    ) {
        this(zoneId, name, ownerUuid, dimension, charterStonePos, controllerPos, paired, cityPlannerZone,
                tier, centerPos, minX, minY, minZ, maxX, maxY, maxZ, structures, !cityPlannerZone, false, List.of(),
                Config.getMaxFoundationFillDepth());
    }

    public CivicZoneRecord(
            UUID zoneId,
            String name,
            UUID ownerUuid,
            ResourceKey<Level> dimension,
            BlockPos charterStonePos,
            @Nullable BlockPos controllerPos,
            boolean paired,
            boolean cityPlannerZone,
            SettlementTier tier,
            BlockPos centerPos,
            int minX,
            int minY,
            int minZ,
            int maxX,
            int maxY,
            int maxZ,
            List<ZoneStructureRecord> structures,
            boolean cityStarted
    ) {
        this(zoneId, name, ownerUuid, dimension, charterStonePos, controllerPos, paired, cityPlannerZone,
                tier, centerPos, minX, minY, minZ, maxX, maxY, maxZ, structures, cityStarted, false, List.of(),
                Config.getMaxFoundationFillDepth());
    }

    public CivicZoneRecord(
            UUID zoneId,
            String name,
            UUID ownerUuid,
            ResourceKey<Level> dimension,
            BlockPos charterStonePos,
            @Nullable BlockPos controllerPos,
            boolean paired,
            boolean cityPlannerZone,
            SettlementTier tier,
            BlockPos centerPos,
            int minX,
            int minY,
            int minZ,
            int maxX,
            int maxY,
            int maxZ,
            List<ZoneStructureRecord> structures,
            boolean cityStarted,
            boolean singleBuildingCommandMode
    ) {
        this(zoneId, name, ownerUuid, dimension, charterStonePos, controllerPos, paired, cityPlannerZone,
                tier, centerPos, minX, minY, minZ, maxX, maxY, maxZ, structures, cityStarted, singleBuildingCommandMode, List.of(),
                Config.getMaxFoundationFillDepth());
    }

    public CivicZoneRecord(
            UUID zoneId,
            String name,
            UUID ownerUuid,
            ResourceKey<Level> dimension,
            BlockPos charterStonePos,
            @Nullable BlockPos controllerPos,
            boolean paired,
            boolean cityPlannerZone,
            SettlementTier tier,
            BlockPos centerPos,
            int minX,
            int minY,
            int minZ,
            int maxX,
            int maxY,
            int maxZ,
            List<ZoneStructureRecord> structures,
            boolean cityStarted,
            boolean singleBuildingCommandMode,
            List<BlockPos> cityInfrastructureBlocks
    ) {
        this(zoneId, name, ownerUuid, dimension, charterStonePos, controllerPos, paired, cityPlannerZone,
                tier, centerPos, minX, minY, minZ, maxX, maxY, maxZ, structures, cityStarted,
                singleBuildingCommandMode, cityInfrastructureBlocks, Config.getMaxFoundationFillDepth());
    }

    public CivicZoneRecord {
        Objects.requireNonNull(zoneId, "zoneId");
        name = (name == null || name.isBlank()) ? "Charter Zone" : name.trim();
        Objects.requireNonNull(ownerUuid, "ownerUuid");
        Objects.requireNonNull(dimension, "dimension");
        charterStonePos = Objects.requireNonNull(charterStonePos, "charterStonePos").immutable();
        controllerPos = controllerPos != null ? controllerPos.immutable() : null;
        tier = tier == null ? SettlementTier.OUTPOST : tier;
        centerPos = Objects.requireNonNull(centerPos, "centerPos").immutable();
        if (minX > maxX || minY > maxY || minZ > maxZ) {
            throw new IllegalArgumentException("Invalid cube bounds on CivicZoneRecord");
        }
        structures = structures == null ? List.of() : List.copyOf(structures);
        cityInfrastructureBlocks = cityInfrastructureBlocks == null ? List.of() : List.copyOf(cityInfrastructureBlocks);
        maxFoundationDepth = maxFoundationDepth <= 0
                ? Config.getMaxFoundationFillDepth()
                : Math.max(1, Math.min(128, maxFoundationDepth));
    }

    public static boolean areOrthogonallyAdjacent(@Nullable BlockPos a, @Nullable BlockPos b) {
        return a != null && b != null && a.distManhattan(b) == 1;
    }

    /**
     * Computes an exact 144 x 144 x 144 cube centered on the midpoint between {@code stonePos} and {@code controllerPos}.
     */
    public static BoundingBox computePairedCubeBounds(BlockPos stonePos, BlockPos controllerPos) {
        Objects.requireNonNull(stonePos, "stonePos");
        Objects.requireNonNull(controllerPos, "controllerPos");
        int midX = Math.floorDiv(stonePos.getX() + controllerPos.getX(), 2);
        int midY = Math.floorDiv(stonePos.getY() + controllerPos.getY(), 2);
        int midZ = Math.floorDiv(stonePos.getZ() + controllerPos.getZ(), 2);
        return new BoundingBox(
                midX - CUBE_HALF_NEG, midY - CUBE_HALF_NEG, midZ - CUBE_HALF_NEG,
                midX + CUBE_HALF_POS, midY + CUBE_HALF_POS, midZ + CUBE_HALF_POS
        );
    }

    public static BoundingBox computeSingleAnchorCubeBounds(BlockPos anchorPos) {
        Objects.requireNonNull(anchorPos, "anchorPos");
        return new BoundingBox(
                anchorPos.getX() - CUBE_HALF_NEG, anchorPos.getY() - CUBE_HALF_NEG, anchorPos.getZ() - CUBE_HALF_NEG,
                anchorPos.getX() + CUBE_HALF_POS, anchorPos.getY() + CUBE_HALF_POS, anchorPos.getZ() + CUBE_HALF_POS
        );
    }

    public static BoundingBox computeTerritoryBounds(SettlementRecord settlement) {
        Objects.requireNonNull(settlement, "settlement");
        int baseY = settlement.charterStonePos().getY();
        return new BoundingBox(
                settlement.minX(), baseY - CUBE_HALF_NEG, settlement.minZ(),
                settlement.maxX(), baseY + CUBE_HALF_POS, settlement.maxZ()
        );
    }

    public CivicZoneRecord withBounds(BoundingBox nextBounds) {
        Objects.requireNonNull(nextBounds, "nextBounds");
        return new CivicZoneRecord(
                zoneId, name, ownerUuid, dimension, charterStonePos, controllerPos, paired,
                cityPlannerZone, tier, centerPos,
                nextBounds.minX(), nextBounds.minY(), nextBounds.minZ(),
                nextBounds.maxX(), nextBounds.maxY(), nextBounds.maxZ(),
                structures, cityStarted, singleBuildingCommandMode, cityInfrastructureBlocks, maxFoundationDepth
        );
    }

    public static BlockPos computeMidpoint(BlockPos a, BlockPos b) {
        return new BlockPos(
                Math.floorDiv(a.getX() + b.getX(), 2),
                Math.floorDiv(a.getY() + b.getY(), 2),
                Math.floorDiv(a.getZ() + b.getZ(), 2)
        );
    }

    public BoundingBox cubeBounds() {
        return new BoundingBox(minX, minY, minZ, maxX, maxY, maxZ);
    }

    public boolean containsPos(@Nullable BlockPos pos) {
        return pos != null
                && pos.getX() >= minX && pos.getX() <= maxX
                && pos.getY() >= minY && pos.getY() <= maxY
                && pos.getZ() >= minZ && pos.getZ() <= maxZ;
    }

    public boolean containsBox(@Nullable BoundingBox box) {
        return box != null
                && box.minX() >= minX && box.maxX() <= maxX
                && box.minY() >= minY && box.maxY() <= maxY
                && box.minZ() >= minZ && box.maxZ() <= maxZ;
    }

    public boolean intersectsBoxXZ(@Nullable BoundingBox box) {
        return box != null && maxX >= box.minX() && minX <= box.maxX() && maxZ >= box.minZ() && minZ <= box.maxZ();
    }

    public boolean intersectsCube(@Nullable BoundingBox box) {
        return box != null && cubeBounds().intersects(box);
    }

    public boolean intersectsAnyActiveStructure(@Nullable BoundingBox candidate, @Nullable UUID ignoreStructureId) {
        if (candidate == null) {
            return false;
        }
        for (ZoneStructureRecord rec : structures) {
            if (ignoreStructureId != null && rec.structureId().equals(ignoreStructureId)) {
                continue;
            }
            if (rec.status().isOccupant() && rec.bounds().intersects(candidate)) {
                return true;
            }
        }
        return false;
    }

    public CivicZoneRecord withPairing(@Nullable BlockPos nextControllerPos, boolean isPaired, BoundingBox cube) {
        BlockPos center = nextControllerPos != null ? computeMidpoint(charterStonePos, nextControllerPos) : charterStonePos;
        return new CivicZoneRecord(
                zoneId, name, ownerUuid, dimension, charterStonePos, nextControllerPos, isPaired,
                cityPlannerZone, tier, center,
                cube.minX(), cube.minY(), cube.minZ(), cube.maxX(), cube.maxY(), cube.maxZ(),
                structures, cityStarted, singleBuildingCommandMode, cityInfrastructureBlocks, maxFoundationDepth
        );
    }

    public CivicZoneRecord withTier(SettlementTier nextTier) {
        return new CivicZoneRecord(
                zoneId, name, ownerUuid, dimension, charterStonePos, controllerPos, paired,
                cityPlannerZone, nextTier, centerPos, minX, minY, minZ, maxX, maxY, maxZ,
                structures, cityStarted, singleBuildingCommandMode, cityInfrastructureBlocks, maxFoundationDepth
        );
    }

    public CivicZoneRecord withCityStarted(boolean nextCityStarted) {
        return new CivicZoneRecord(
                zoneId, name, ownerUuid, dimension, charterStonePos, controllerPos, paired,
                cityPlannerZone, tier, centerPos, minX, minY, minZ, maxX, maxY, maxZ,
                structures, nextCityStarted, singleBuildingCommandMode, cityInfrastructureBlocks, maxFoundationDepth
        );
    }

    public CivicZoneRecord withSingleBuildingCommandMode(boolean nextSingleBuildingMode) {
        return new CivicZoneRecord(
                zoneId, name, ownerUuid, dimension, charterStonePos, controllerPos, paired,
                cityPlannerZone, tier, centerPos, minX, minY, minZ, maxX, maxY, maxZ,
                structures, cityStarted, nextSingleBuildingMode, cityInfrastructureBlocks, maxFoundationDepth
        );
    }

    public CivicZoneRecord withMaxFoundationDepth(int nextDepth) {
        int clamped = Math.max(1, Math.min(128, nextDepth));
        return new CivicZoneRecord(
                zoneId, name, ownerUuid, dimension, charterStonePos, controllerPos, paired,
                cityPlannerZone, tier, centerPos, minX, minY, minZ, maxX, maxY, maxZ,
                structures, cityStarted, singleBuildingCommandMode, cityInfrastructureBlocks, clamped
        );
    }

    public CivicZoneRecord withCityInfrastructureBlocks(@Nullable List<BlockPos> nextInfra) {
        List<BlockPos> immutable = nextInfra == null
                ? List.of()
                : nextInfra.stream().filter(Objects::nonNull).map(BlockPos::immutable).toList();
        return new CivicZoneRecord(
                zoneId, name, ownerUuid, dimension, charterStonePos, controllerPos, paired,
                cityPlannerZone, tier, centerPos, minX, minY, minZ, maxX, maxY, maxZ,
                structures, cityStarted, singleBuildingCommandMode, immutable, maxFoundationDepth
        );
    }

    public CivicZoneRecord withAppendedInfrastructureBlocks(@Nullable Collection<BlockPos> extra) {
        if (extra == null || extra.isEmpty()) {
            return this;
        }
        LinkedHashSet<BlockPos> merged = new LinkedHashSet<>(cityInfrastructureBlocks);
        for (BlockPos p : extra) {
            if (p != null) {
                merged.add(p.immutable());
            }
        }
        return withCityInfrastructureBlocks(List.copyOf(merged));
    }

    public CivicZoneRecord withUpsertedStructure(ZoneStructureRecord structure) {
        List<ZoneStructureRecord> updated = new ArrayList<>(structures.size() + 1);
        boolean replaced = false;
        for (ZoneStructureRecord existing : structures) {
            if (existing.structureId().equals(structure.structureId())) {
                updated.add(structure);
                replaced = true;
            } else {
                updated.add(existing);
            }
        }
        if (!replaced) {
            updated.add(structure);
        }
        return new CivicZoneRecord(
                zoneId, name, ownerUuid, dimension, charterStonePos, controllerPos, paired,
                cityPlannerZone, tier, centerPos, minX, minY, minZ, maxX, maxY, maxZ,
                updated, cityStarted, singleBuildingCommandMode, cityInfrastructureBlocks, maxFoundationDepth
        );
    }

    public CivicZoneRecord withoutStructure(UUID structureId) {
        List<ZoneStructureRecord> updated = structures.stream()
                .filter(s -> !s.structureId().equals(structureId))
                .toList();
        return new CivicZoneRecord(
                zoneId, name, ownerUuid, dimension, charterStonePos, controllerPos, paired,
                cityPlannerZone, tier, centerPos, minX, minY, minZ, maxX, maxY, maxZ,
                updated, cityStarted, singleBuildingCommandMode, cityInfrastructureBlocks, maxFoundationDepth
        );
    }
}
