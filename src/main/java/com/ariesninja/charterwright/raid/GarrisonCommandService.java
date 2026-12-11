package com.ariesninja.charterwright.raid;

import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.entity.GuardNpcEntity;
import com.ariesninja.charterwright.entity.GuardPosture;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import com.ariesninja.charterwright.zone.GarrisonRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Orchestrates Garrison Command Post operations: per-zone periodic raid toggles,
 * tactical gate rallying for {@link GuardPosture#PATROL_POST} guards, recalling
 * guards to the Command Post, and toggling garrison defense posture.
 */
public final class GarrisonCommandService {

    public interface GuardCommandWorld {
        List<UUID> findZoneGuardUuids(UUID zoneId, @Nullable BoundingBox bounds);

        @Nullable
        GuardPosture getGuardPosture(UUID guardUuid);

        boolean directGuardToRally(UUID guardUuid, BlockPos targetPos, double speed);

        boolean recallGuardToPost(UUID guardUuid, BlockPos commandPostPos, double speed);

        boolean setGuardPosture(UUID guardUuid, GuardPosture posture);

        static GuardCommandWorld fromServerLevel(ServerLevel level, CharterZoneSavedData zoneData) {
            return new GuardCommandWorld() {
                @Override
                public List<UUID> findZoneGuardUuids(UUID zoneId, @Nullable BoundingBox bounds) {
                    Set<UUID> ids = new LinkedHashSet<>();
                    zoneData.getGarrison(zoneId).ifPresent(g -> ids.addAll(g.activeGuardUuids()));
                    AABB search = bounds != null
                            ? AABB.of(bounds).inflate(32.0D)
                            : new AABB(-30000000, level.getMinBuildHeight(), -30000000, 30000000, level.getMaxBuildHeight(), 30000000);
                    for (GuardNpcEntity guard : level.getEntitiesOfClass(GuardNpcEntity.class, search,
                            g -> g.isAlive() && zoneId.equals(g.getSettlementId()))) {
                        ids.add(guard.getUUID());
                    }
                    return List.copyOf(ids);
                }

                @Override
                @Nullable
                public GuardPosture getGuardPosture(UUID guardUuid) {
                    Entity entity = level.getEntity(guardUuid);
                    return (entity instanceof GuardNpcEntity guard && guard.isAlive()) ? guard.getPosture() : null;
                }

                @Override
                public boolean directGuardToRally(UUID guardUuid, BlockPos targetPos, double speed) {
                    Entity entity = level.getEntity(guardUuid);
                    if (!(entity instanceof GuardNpcEntity guard) || !guard.isAlive()) {
                        return false;
                    }
                    if (guard.getPosture() != GuardPosture.PATROL_POST) {
                        return false;
                    }
                    guard.getGuardData().setHomePost(targetPos);
                    guard.getNavigation().moveTo(
                            targetPos.getX() + 0.5D,
                            targetPos.getY(),
                            targetPos.getZ() + 0.5D,
                            speed
                    );
                    return true;
                }

                @Override
                public boolean recallGuardToPost(UUID guardUuid, BlockPos commandPostPos, double speed) {
                    Entity entity = level.getEntity(guardUuid);
                    if (!(entity instanceof GuardNpcEntity guard) || !guard.isAlive()) {
                        return false;
                    }
                    guard.getGuardData().setHomePost(commandPostPos);
                    if (guard.getPosture() == GuardPosture.HOLD_POSITION) {
                        guard.getGuardData().setHoldPos(commandPostPos);
                    }
                    guard.getNavigation().moveTo(
                            commandPostPos.getX() + 0.5D,
                            commandPostPos.getY(),
                            commandPostPos.getZ() + 0.5D,
                            speed
                    );
                    return true;
                }

                @Override
                public boolean setGuardPosture(UUID guardUuid, GuardPosture posture) {
                    Entity entity = level.getEntity(guardUuid);
                    if (!(entity instanceof GuardNpcEntity guard) || !guard.isAlive()) {
                        return false;
                    }
                    guard.getGuardData().setPosture(posture);
                    if (posture == GuardPosture.HOLD_POSITION) {
                        guard.getGuardData().setHoldPos(guard.blockPosition());
                        guard.getNavigation().stop();
                    } else {
                        guard.getGuardData().setHoldPos(null);
                    }
                    return true;
                }
            };
        }
    }

    private GarrisonCommandService() {
    }

    public static boolean togglePeriodicRaids(
            CharterZoneSavedData zoneData,
            ResourceKey<Level> dimension,
            UUID zoneId,
            @Nullable SettlementTier tier
    ) {
        Objects.requireNonNull(zoneData, "zoneData");
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(zoneId, "zoneId");

        Optional<RaidRecord> existingOpt = zoneData.getRaid(zoneId);
        if (existingOpt.isPresent()) {
            RaidRecord existing = existingOpt.get();
            boolean next = !existing.periodicRaidsEnabled();
            zoneData.upsertRaid(existing.withPeriodicRaidsEnabled(next));
            return next;
        }
        SettlementTier effectiveTier = tier != null
                ? tier
                : zoneData.getById(zoneId).map(CivicZoneRecord::tier).orElse(SettlementTier.OUTPOST);
        boolean next = false;
        zoneData.upsertRaid(new RaidRecord(
                zoneId,
                dimension,
                effectiveTier,
                RaidStatus.IDLE,
                0,
                0,
                Set.of(),
                null,
                0L,
                System.currentTimeMillis(),
                0L,
                0,
                false,
                next
        ));
        return next;
    }

    public static int rallyPatrolGuardsToGates(
            GuardCommandWorld world,
            CharterZoneSavedData zoneData,
            @Nullable CharterSavedData settlementData,
            UUID zoneId
    ) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(zoneData, "zoneData");
        if (zoneId == null) {
            return 0;
        }
        CivicZoneRecord zone = zoneData.getById(zoneId).orElse(null);
        if (zone == null) {
            return 0;
        }
        SettlementRecord settlement = settlementData != null ? settlementData.getById(zoneId).orElse(null) : null;
        Optional<RaidRecord> raidOpt = zoneData.getRaid(zoneId);
        BlockPos targetGate = (raidOpt.isPresent() && raidOpt.get().status().isOngoing() && raidOpt.get().rallyTargetPos() != null)
                ? raidOpt.get().rallyTargetPos()
                : SettlementRaidManager.computeApproachGatePoint(zone, settlement, Direction.NORTH);

        if (raidOpt.isPresent() && raidOpt.get().status().isOngoing() && raidOpt.get().rallyTargetPos() == null) {
            zoneData.upsertRaid(raidOpt.get().withRallyTarget(targetGate));
        }

        int rallied = 0;
        for (UUID guardUuid : world.findZoneGuardUuids(zoneId, zone.cubeBounds())) {
            GuardPosture posture = world.getGuardPosture(guardUuid);
            if (posture == GuardPosture.PATROL_POST && world.directGuardToRally(guardUuid, targetGate, 1.2D)) {
                rallied++;
            }
        }
        return rallied;
    }

    public static int recallGuardsToCommandPost(
            GuardCommandWorld world,
            CharterZoneSavedData zoneData,
            UUID zoneId,
            BlockPos commandPostPos
    ) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(zoneData, "zoneData");
        Objects.requireNonNull(commandPostPos, "commandPostPos");
        if (zoneId == null) {
            return 0;
        }
        BoundingBox bounds = zoneData.getById(zoneId).map(CivicZoneRecord::cubeBounds).orElse(null);
        int recalled = 0;
        for (UUID guardUuid : world.findZoneGuardUuids(zoneId, bounds)) {
            if (world.recallGuardToPost(guardUuid, commandPostPos, 1.15D)) {
                recalled++;
            }
        }
        return recalled;
    }

    public static int setGarrisonPosture(
            GuardCommandWorld world,
            CharterZoneSavedData zoneData,
            UUID zoneId,
            GuardPosture posture
    ) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(zoneData, "zoneData");
        Objects.requireNonNull(posture, "posture");
        if (zoneId == null) {
            return 0;
        }
        Optional<GarrisonRecord> garrisonOpt = zoneData.getGarrison(zoneId);
        if (garrisonOpt.isPresent()) {
            GarrisonRecord updated = garrisonOpt.get();
            for (Integer slot : updated.slotGuardUuids().keySet()) {
                updated = updated.withGuardPosture(slot, posture);
            }
            zoneData.upsertGarrison(updated);
        }
        BoundingBox bounds = zoneData.getById(zoneId).map(CivicZoneRecord::cubeBounds).orElse(null);
        int count = 0;
        for (UUID guardUuid : world.findZoneGuardUuids(zoneId, bounds)) {
            if (world.setGuardPosture(guardUuid, posture)) {
                count++;
            }
        }
        return count;
    }

    public static GuardPosture resolveEffectiveGarrisonPosture(CharterZoneSavedData zoneData, @Nullable UUID zoneId) {
        if (zoneData == null || zoneId == null) {
            return GuardPosture.PATROL_POST;
        }
        Optional<GarrisonRecord> garrisonOpt = zoneData.getGarrison(zoneId);
        if (garrisonOpt.isEmpty()) {
            return GuardPosture.PATROL_POST;
        }
        GarrisonRecord garrison = garrisonOpt.get();
        int holdCount = 0;
        int total = 0;
        if (!garrison.slotGuardUuids().isEmpty()) {
            for (Integer slot : garrison.slotGuardUuids().keySet()) {
                total++;
                if (garrison.postureForSlot(slot) == GuardPosture.HOLD_POSITION) {
                    holdCount++;
                }
            }
        } else {
            for (GuardPosture p : garrison.slotGuardPostures().values()) {
                total++;
                if (p == GuardPosture.HOLD_POSITION) {
                    holdCount++;
                }
            }
        }
        return (total > 0 && holdCount == total) ? GuardPosture.HOLD_POSITION : GuardPosture.PATROL_POST;
    }
}
