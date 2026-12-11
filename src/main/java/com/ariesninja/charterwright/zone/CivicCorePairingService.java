package com.ariesninja.charterwright.zone;

import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.block.CharterStoneBlock;
import com.ariesninja.charterwright.block.ConstructionControllerBlock;
import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity;
import com.ariesninja.charterwright.entity.SettlementCitizenManager;
import com.ariesninja.charterwright.entity.SettlementGarrisonManager;
import com.ariesninja.charterwright.entity.SettlementLeaderManager;
import com.ariesninja.charterwright.registry.CWBlocks;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Coordinates orthogonal pairing between {@link CharterStoneBlock} and {@link ConstructionControllerBlock}
 * to activate a 144x144x144 build cube centered on their midpoint, plus automatic Civic Core placement
 * when single-step commands run outside an existing zone.
 */
public final class CivicCorePairingService {

    public record PairingResult(boolean paired, @Nullable CivicZoneRecord zone, String message) {
        public static PairingResult ok(CivicZoneRecord zone, String message) {
            return new PairingResult(true, zone, message);
        }

        public static PairingResult fail(String message) {
            return new PairingResult(false, null, message);
        }
    }

    private CivicCorePairingService() {
    }

    /**
     * Checks all 6 orthogonal faces around {@code placedPos} and activates a paired 144x144x144
     * {@link CivicZoneRecord} when a {@link CharterStoneBlock} touches a {@link ConstructionControllerBlock}.
     */
    public static PairingResult pairIfAdjacent(
            ServerLevel level,
            BlockPos placedPos,
            UUID ownerUuid,
            String ownerName
    ) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(placedPos, "placedPos");
        if (level.getServer() == null) {
            return PairingResult.fail("Missing MinecraftServer.");
        }

        Block placedBlock = level.getBlockState(placedPos).getBlock();
        boolean placedIsStone = placedBlock instanceof CharterStoneBlock;
        boolean placedIsController = placedBlock instanceof ConstructionControllerBlock;
        if (!placedIsStone && !placedIsController) {
            return PairingResult.fail("Placed block is not part of a Civic Core pair.");
        }

        BlockPos stonePos = placedIsStone ? placedPos.immutable() : null;
        BlockPos controllerPos = placedIsController ? placedPos.immutable() : null;

        for (Direction dir : Direction.values()) {
            BlockPos neighbor = placedPos.relative(dir);
            if (!level.isLoaded(neighbor)) {
                continue;
            }
            Block neighborBlock = level.getBlockState(neighbor).getBlock();
            if (placedIsStone && neighborBlock instanceof ConstructionControllerBlock) {
                controllerPos = neighbor.immutable();
                break;
            }
            if (placedIsController && neighborBlock instanceof CharterStoneBlock) {
                stonePos = neighbor.immutable();
                break;
            }
        }

        if (stonePos == null || controllerPos == null) {
            return PairingResult.fail("Place a touching Construction Controller or Charter Stone orthogonally adjacent to activate the 144x144x144 Civic Core.");
        }

        CharterZoneSavedData zoneData = CharterZoneSavedData.get(level.getServer());
        CharterSavedData settlementData = CharterSavedData.get(level.getServer());
        PairingResult result = pairExplicitPositions(zoneData, settlementData, level.dimension(), stonePos, controllerPos, ownerUuid, ownerName);
        if (result.paired() && result.zone() != null) {
            settlementData.getById(result.zone().zoneId())
                    .ifPresent(s -> {
                        SettlementGarrisonManager.syncForServerLevel(level, s);
                        SettlementLeaderManager.syncForServerLevel(level, s, false);
                        SettlementCitizenManager.syncForServerLevel(level, s);
                    });
            InformationPodiumService.placePodiumBesideCivicCore(level, result.zone().charterStonePos(), result.zone().zoneId());
        }
        return result;
    }

    /**
     * Pure/headless-safe pairing implementation usable both live and in offline tests.
     */
    public static PairingResult pairExplicitPositions(
            CharterZoneSavedData zoneData,
            @Nullable CharterSavedData settlementData,
            net.minecraft.resources.ResourceKey<Level> dimension,
            BlockPos stonePos,
            BlockPos controllerPos,
            UUID ownerUuid,
            String ownerName
    ) {
        if (!CivicZoneRecord.areOrthogonallyAdjacent(stonePos, controllerPos)) {
            return PairingResult.fail("Charter Stone and Construction Controller must touch on an orthogonal face.");
        }

        BoundingBox cube = CivicZoneRecord.computePairedCubeBounds(stonePos, controllerPos);
        Optional<CivicZoneRecord> existingOpt = zoneData.findByAnchorPos(dimension, stonePos)
                .or(() -> zoneData.findByAnchorPos(dimension, controllerPos));
        UUID selfId = existingOpt.map(CivicZoneRecord::zoneId).orElse(null);

        Optional<CivicZoneRecord> overlap = zoneData.findOverlappingCube(dimension, cube, selfId);
        if (overlap.isPresent()) {
            return PairingResult.fail(
                    "144x144x144 Civic Core bounds overlap existing zone '" + overlap.get().name() + "'.");
        }

        SettlementTier tier = SettlementTier.OUTPOST;
        String zoneName = (ownerName == null || ownerName.isBlank()) ? "Civic Core" : ownerName + "'s Settlement";
        UUID zoneId = selfId != null ? selfId : UUID.randomUUID();

        if (settlementData != null) {
            Optional<SettlementRecord> settlementOpt = SettlementManager.findByCharterStone(settlementData, dimension, stonePos);
            if (settlementOpt.isPresent()) {
                SettlementRecord sRec = settlementOpt.get();
                tier = sRec.tier();
                zoneName = sRec.name();
                zoneId = sRec.settlementId();
            } else {
                SettlementManager.OperationResult founded = SettlementManager.foundSettlement(
                        settlementData, zoneName, ownerUuid, dimension, stonePos);
                if (founded.success() && founded.settlement() != null) {
                    tier = founded.settlement().tier();
                    zoneName = founded.settlement().name();
                    zoneId = founded.settlement().settlementId();
                }
            }
        }

        CivicZoneRecord pairedRecord = existingOpt.isPresent()
                ? existingOpt.get().withPairing(controllerPos, true, cube).withTier(tier)
                : new CivicZoneRecord(
                        zoneId,
                        zoneName,
                        ownerUuid,
                        dimension,
                        stonePos,
                        controllerPos,
                        true,
                        false,
                        tier,
                        CivicZoneRecord.computeMidpoint(stonePos, controllerPos),
                        cube.minX(), cube.minY(), cube.minZ(),
                        cube.maxX(), cube.maxY(), cube.maxZ(),
                        List.of()
                );

        zoneData.upsertZone(pairedRecord);
        return PairingResult.ok(
                pairedRecord,
                "Paired Civic Core activated! 144x144x144 build cube ready centered at ("
                        + pairedRecord.centerPos().toShortString() + ")."
        );
    }

    /**
     * Pairs orthogonally if touching, or binds a Construction Controller placed anywhere inside
     * an existing settlement's territory so individual blueprints can be placed zone-wide.
     */
    public static PairingResult pairOrBindInSettlement(
            ServerLevel level,
            BlockPos placedPos,
            UUID ownerUuid,
            String ownerName
    ) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(placedPos, "placedPos");
        if (level.getServer() == null) {
            return PairingResult.fail("Missing MinecraftServer.");
        }

        PairingResult adjacent = pairIfAdjacent(level, placedPos, ownerUuid, ownerName);
        if (adjacent.paired()) {
            if (adjacent.zone() != null && adjacent.zone().controllerPos() != null
                    && level.getBlockEntity(adjacent.zone().controllerPos()) instanceof ConstructionControllerBlockEntity ctrl) {
                ctrl.setBoundZoneId(adjacent.zone().zoneId());
            }
            return adjacent;
        }

        CharterZoneSavedData zoneData = CharterZoneSavedData.get(level.getServer());
        CharterSavedData settlementData = CharterSavedData.get(level.getServer());
        Block placedBlock = level.getBlockState(placedPos).getBlock();

        if (placedBlock instanceof ConstructionControllerBlock) {
            PairingResult bound = bindControllerToSettlement(
                    zoneData, settlementData, level.dimension(), placedPos, ownerUuid, ownerName);
            if (bound.paired() && bound.zone() != null
                    && level.getBlockEntity(placedPos) instanceof ConstructionControllerBlockEntity ctrl) {
                ctrl.setBoundZoneId(bound.zone().zoneId());
                settlementData.getById(bound.zone().zoneId())
                        .ifPresent(s -> {
                            SettlementGarrisonManager.syncForServerLevel(level, s);
                            SettlementLeaderManager.syncForServerLevel(level, s, false);
                            SettlementCitizenManager.syncForServerLevel(level, s);
                        });
            }
            return bound;
        }

        if (placedBlock instanceof CharterStoneBlock) {
            Optional<SettlementRecord> sOpt = SettlementManager.findByCharterStone(settlementData, level.dimension(), placedPos)
                    .or(() -> SettlementManager.findAt(settlementData, level.dimension(), placedPos));
            if (sOpt.isPresent()) {
                SettlementRecord s = sOpt.get();
                BlockPos existingCtrl = findLoadedControllerInTerritory(level, s);
                if (existingCtrl != null) {
                    PairingResult bound = bindControllerToSettlement(
                            zoneData, settlementData, level.dimension(), existingCtrl, ownerUuid, ownerName);
                    if (bound.paired() && bound.zone() != null
                            && level.getBlockEntity(existingCtrl) instanceof ConstructionControllerBlockEntity ctrl) {
                        ctrl.setBoundZoneId(bound.zone().zoneId());
                    }
                    return bound;
                }
            }
        }
        return adjacent;
    }

    /**
     * Pure/headless-safe settlement binding for a {@link ConstructionControllerBlock} placed anywhere
     * inside a settlement's territory bounds.
     */
    public static PairingResult bindControllerToSettlement(
            CharterZoneSavedData zoneData,
            @Nullable CharterSavedData settlementData,
            net.minecraft.resources.ResourceKey<Level> dimension,
            BlockPos controllerPos,
            UUID ownerUuid,
            String ownerName
    ) {
        Objects.requireNonNull(zoneData, "zoneData");
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(controllerPos, "controllerPos");

        Optional<SettlementRecord> settlementOpt = settlementData != null
                ? SettlementManager.findAt(settlementData, dimension, controllerPos)
                : Optional.empty();
        Optional<CivicZoneRecord> existingZoneOpt = zoneData.findContainingPos(dimension, controllerPos)
                .or(() -> settlementOpt.flatMap(s -> zoneData.getById(s.settlementId())));

        if (settlementOpt.isEmpty() && existingZoneOpt.isEmpty()) {
            return PairingResult.fail(
                    "Place near a Charter Stone or inside a settlement territory to enable zone-wide Blueprint Book placement.");
        }

        if (settlementOpt.isPresent()) {
            SettlementRecord settlement = settlementOpt.get();
            if (!settlement.ownerUuid().equals(ownerUuid)
                    && !settlement.authorizedPlayers().contains(ownerUuid)) {
                return PairingResult.fail(
                        "You are not authorized to bind a Construction Controller inside '" + settlement.name() + "'.");
            }
            BoundingBox targetBounds = existingZoneOpt.isPresent()
                    ? existingZoneOpt.get().cubeBounds()
                    : CivicZoneRecord.computeTerritoryBounds(settlement);
            CivicZoneRecord boundZone = existingZoneOpt.isPresent()
                    ? existingZoneOpt.get().withPairing(controllerPos, true, targetBounds).withTier(settlement.tier())
                    : new CivicZoneRecord(
                            settlement.settlementId(),
                            settlement.name(),
                            settlement.ownerUuid(),
                            dimension,
                            settlement.charterStonePos(),
                            controllerPos,
                            true,
                            false,
                            settlement.tier(),
                            settlement.charterStonePos(),
                            targetBounds.minX(), targetBounds.minY(), targetBounds.minZ(),
                            targetBounds.maxX(), targetBounds.maxY(), targetBounds.maxZ(),
                            List.of()
                    );
            zoneData.upsertZone(boundZone);
            int spanX = boundZone.cubeBounds().getXSpan();
            int spanZ = boundZone.cubeBounds().getZSpan();
            return PairingResult.ok(
                    boundZone,
                    "Bound Construction Controller to settlement '" + boundZone.name()
                            + "' (" + spanX + "x" + spanZ + " zone-wide building enabled)."
            );
        }

        CivicZoneRecord existing = existingZoneOpt.get();
        CivicZoneRecord updated = existing.withPairing(controllerPos, true, existing.cubeBounds());
        zoneData.upsertZone(updated);
        int spanX = updated.cubeBounds().getXSpan();
        int spanZ = updated.cubeBounds().getZSpan();
        return PairingResult.ok(
                updated,
                "Bound Construction Controller to settlement '" + updated.name()
                        + "' (" + spanX + "x" + spanZ + " zone-wide building enabled)."
        );
    }

    @Nullable
    private static BlockPos findLoadedControllerInTerritory(ServerLevel level, SettlementRecord settlement) {
        int minChunkX = settlement.minX() >> 4;
        int maxChunkX = settlement.maxX() >> 4;
        int minChunkZ = settlement.minZ() >> 4;
        int maxChunkZ = settlement.maxZ() >> 4;
        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    continue;
                }
                for (var be : level.getChunk(cx, cz).getBlockEntities().values()) {
                    if (be instanceof ConstructionControllerBlockEntity ctrl
                            && settlement.containsBlock(ctrl.getBlockPos())) {
                        return ctrl.getBlockPos().immutable();
                    }
                }
            }
        }
        return null;
    }

    public static void unpairAnchor(ServerLevel level, BlockPos removedPos) {
        if (level == null || removedPos == null || level.getServer() == null) {
            return;
        }
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(level.getServer());
        Optional<CivicZoneRecord> zoneOpt = zoneData.findByAnchorPos(level.dimension(), removedPos);
        if (zoneOpt.isEmpty()) {
            return;
        }
        CivicZoneRecord rec = zoneOpt.get();
        if (removedPos.equals(rec.controllerPos())) {
            zoneData.upsertZone(rec.withPairing(null, false, rec.cubeBounds()));
        } else if (removedPos.equals(rec.charterStonePos())) {
            zoneData.upsertZone(rec.withPairing(rec.controllerPos(), false, rec.cubeBounds()));
        }
    }

    /**
     * Auto-places a touching Charter Stone + Construction Controller pair adjacent to {@code buildBounds}
     * without overlapping or burying either block, and activates their 144x144x144 Civic Core zone.
     */
    public static PairingResult autoPlaceCivicCoreForBuild(
            ServerLevel level,
            BoundingBox buildBounds,
            Direction facing,
            UUID ownerUuid,
            String ownerName
    ) {
        return autoPlaceCivicCoreForBuild(level, buildBounds, facing, ownerUuid, ownerName, false);
    }

    public static PairingResult autoPlaceCivicCoreForBuild(
            ServerLevel level,
            BoundingBox buildBounds,
            Direction facing,
            UUID ownerUuid,
            String ownerName,
            boolean singleBuildingCommandMode
    ) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(buildBounds, "buildBounds");

        Direction outward = (facing == null || facing.getAxis() == Direction.Axis.Y) ? Direction.NORTH : facing;
        Direction right = outward.getClockWise();
        int groundY = buildBounds.minY();
        BlockPos frontCenter = switch (outward) {
            case NORTH -> new BlockPos((buildBounds.minX() + buildBounds.maxX()) / 2, groundY, buildBounds.minZ());
            case SOUTH -> new BlockPos((buildBounds.minX() + buildBounds.maxX()) / 2, groundY, buildBounds.maxZ());
            case WEST -> new BlockPos(buildBounds.minX(), groundY, (buildBounds.minZ() + buildBounds.maxZ()) / 2);
            case EAST -> new BlockPos(buildBounds.maxX(), groundY, (buildBounds.minZ() + buildBounds.maxZ()) / 2);
            default -> new BlockPos((buildBounds.minX() + buildBounds.maxX()) / 2, groundY, buildBounds.minZ());
        };

        // Scan all 4 horizontal directions at safe exterior offsets (never overwriting existing structures/BlockEntities)
        BlockPos chosenController = null;
        BlockPos chosenStone = null;
        Direction[] scanDirs = {outward, right, right.getOpposite(), outward.getOpposite()};
        for (Direction dir : scanDirs) {
            Direction lateral = dir.getClockWise();
            BlockPos dirCenter = switch (dir) {
                case NORTH -> new BlockPos((buildBounds.minX() + buildBounds.maxX()) / 2, groundY, buildBounds.minZ());
                case SOUTH -> new BlockPos((buildBounds.minX() + buildBounds.maxX()) / 2, groundY, buildBounds.maxZ());
                case WEST -> new BlockPos(buildBounds.minX(), groundY, (buildBounds.minZ() + buildBounds.maxZ()) / 2);
                case EAST -> new BlockPos(buildBounds.maxX(), groundY, (buildBounds.minZ() + buildBounds.maxZ()) / 2);
                default -> frontCenter;
            };
            BlockPos[] offsets = {
                    dirCenter.relative(dir, 2),
                    dirCenter.relative(dir, 2).relative(lateral, 2),
                    dirCenter.relative(dir, 3)
            };
            for (BlockPos cPos : offsets) {
                BlockPos sPos = cPos.relative(lateral, 1);
                if (!buildBounds.isInside(cPos) && !buildBounds.isInside(sPos)
                        && level.isInWorldBounds(cPos) && level.isInWorldBounds(sPos)
                        && canReplaceForCivicCore(level, cPos) && canReplaceForCivicCore(level, sPos)) {
                    chosenController = cPos;
                    chosenStone = sPos;
                    break;
                }
            }
            if (chosenController != null) {
                break;
            }
        }
        if (chosenController == null) {
            return PairingResult.fail(
                    "No safe clear ground space adjacent to build footprint for auto-placing a Civic Core.");
        }

        // Ensure solid ground pad immediately beneath both placed blocks
        ensureSolidBase(level, chosenController.below());
        ensureSolidBase(level, chosenStone.below());

        level.setBlock(chosenStone, CWBlocks.CHARTER_STONE.get().defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(chosenController, CWBlocks.CONSTRUCTION_CONTROLLER.get().defaultBlockState(), Block.UPDATE_ALL);

        CharterZoneSavedData zoneData = CharterZoneSavedData.get(level.getServer());
        CharterSavedData settlementData = CharterSavedData.get(level.getServer());
        PairingResult result = pairExplicitPositions(
                zoneData,
                settlementData,
                level.dimension(),
                chosenStone,
                chosenController,
                ownerUuid,
                ownerName
        );
        if (result.paired() && result.zone() != null) {
            CivicZoneRecord finalZone = result.zone();
            if (singleBuildingCommandMode) {
                finalZone = finalZone.withSingleBuildingCommandMode(true);
                zoneData.upsertZone(finalZone);
                return PairingResult.ok(finalZone, result.message());
            }
            settlementData.getById(finalZone.zoneId())
                    .ifPresent(s -> {
                        SettlementLeaderManager.syncForServerLevel(level, s, false);
                        SettlementGarrisonManager.syncForServerLevel(level, s);
                        SettlementCitizenManager.syncForServerLevel(level, s);
                    });
        }
        return result;
    }

    private static boolean canReplaceForCivicCore(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos) || !level.isInWorldBounds(pos)) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        return (state.isAir() || state.canBeReplaced()) && level.getBlockEntity(pos) == null;
    }

    private static void ensureSolidBase(ServerLevel level, BlockPos belowPos) {
        if (level.isLoaded(belowPos) && level.isInWorldBounds(belowPos)) {
            BlockState state = level.getBlockState(belowPos);
            if (state.isAir() || !state.blocksMotion()) {
                level.setBlock(belowPos, net.minecraft.world.level.block.Blocks.COBBLESTONE.defaultBlockState(), Block.UPDATE_ALL);
            }
        }
    }
}
