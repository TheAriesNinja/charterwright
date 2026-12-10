package com.ariesninja.charterwright.zone;

import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.block.CharterStoneBlock;
import com.ariesninja.charterwright.block.ConstructionControllerBlock;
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
