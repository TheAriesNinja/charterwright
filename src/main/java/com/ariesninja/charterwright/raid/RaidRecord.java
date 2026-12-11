package com.ariesninja.charterwright.raid;

import com.ariesninja.charterwright.api.SettlementTier;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Persistent state of a settlement raid stored in {@code CharterZoneSavedData}.
 */
public record RaidRecord(
        UUID zoneId,
        ResourceKey<Level> dimension,
        SettlementTier raidTier,
        RaidStatus status,
        int currentWave,
        int totalWaves,
        Set<UUID> activeRaiderUuids,
        @Nullable BlockPos rallyTargetPos,
        long startedEpochMillis,
        long stateChangedEpochMillis,
        long nextScheduledEpochMillis,
        int warningTicksRemaining,
        boolean manualTrigger,
        boolean periodicRaidsEnabled
) {
    public RaidRecord(
            UUID zoneId,
            ResourceKey<Level> dimension,
            SettlementTier raidTier,
            RaidStatus status,
            int currentWave,
            int totalWaves,
            Set<UUID> activeRaiderUuids,
            @Nullable BlockPos rallyTargetPos,
            long startedEpochMillis,
            long stateChangedEpochMillis,
            long nextScheduledEpochMillis,
            int warningTicksRemaining,
            boolean manualTrigger
    ) {
        this(zoneId, dimension, raidTier, status, currentWave, totalWaves, activeRaiderUuids, rallyTargetPos,
                startedEpochMillis, stateChangedEpochMillis, nextScheduledEpochMillis, warningTicksRemaining,
                manualTrigger, true);
    }

    public RaidRecord {
        Objects.requireNonNull(zoneId, "zoneId");
        Objects.requireNonNull(dimension, "dimension");
        raidTier = raidTier == null ? SettlementTier.OUTPOST : raidTier;
        status = status == null ? RaidStatus.IDLE : status;
        currentWave = Math.max(0, currentWave);
        totalWaves = Math.max(0, totalWaves);
        activeRaiderUuids = activeRaiderUuids == null
                ? Set.of()
                : Collections.unmodifiableSet(new LinkedHashSet<>(activeRaiderUuids));
        rallyTargetPos = rallyTargetPos != null ? rallyTargetPos.immutable() : null;
        warningTicksRemaining = Math.max(0, warningTicksRemaining);
    }

    public int remainingRaiders() {
        return activeRaiderUuids.size();
    }

    public RaidRecord withStatus(RaidStatus nextStatus, long stateChangedEpochMillis) {
        return new RaidRecord(
                zoneId, dimension, raidTier, nextStatus, currentWave, totalWaves,
                activeRaiderUuids, rallyTargetPos, startedEpochMillis, stateChangedEpochMillis,
                nextScheduledEpochMillis, warningTicksRemaining, manualTrigger, periodicRaidsEnabled
        );
    }

    public RaidRecord withWave(int nextWave, Collection<UUID> nextRaiders, @Nullable BlockPos nextRallyPos, long stateChangedEpochMillis) {
        Set<UUID> copy = nextRaiders == null ? Set.of() : new LinkedHashSet<>(nextRaiders);
        return new RaidRecord(
                zoneId, dimension, raidTier, status, nextWave, totalWaves,
                copy, nextRallyPos, startedEpochMillis, stateChangedEpochMillis,
                nextScheduledEpochMillis, warningTicksRemaining, manualTrigger, periodicRaidsEnabled
        );
    }

    public RaidRecord withRallyTarget(@Nullable BlockPos nextRallyPos) {
        return new RaidRecord(
                zoneId, dimension, raidTier, status, currentWave, totalWaves,
                activeRaiderUuids, nextRallyPos, startedEpochMillis, stateChangedEpochMillis,
                nextScheduledEpochMillis, warningTicksRemaining, manualTrigger, periodicRaidsEnabled
        );
    }

    public RaidRecord withActiveRaiders(Collection<UUID> nextRaiders) {
        Set<UUID> copy = nextRaiders == null ? Set.of() : new LinkedHashSet<>(nextRaiders);
        return new RaidRecord(
                zoneId, dimension, raidTier, status, currentWave, totalWaves,
                copy, rallyTargetPos, startedEpochMillis, stateChangedEpochMillis,
                nextScheduledEpochMillis, warningTicksRemaining, manualTrigger, periodicRaidsEnabled
        );
    }

    public RaidRecord withNextScheduled(long nextScheduledEpochMillis) {
        return new RaidRecord(
                zoneId, dimension, raidTier, status, currentWave, totalWaves,
                activeRaiderUuids, rallyTargetPos, startedEpochMillis, stateChangedEpochMillis,
                nextScheduledEpochMillis, warningTicksRemaining, manualTrigger, periodicRaidsEnabled
        );
    }

    public RaidRecord withWarningTicks(int nextWarningTicks) {
        return new RaidRecord(
                zoneId, dimension, raidTier, status, currentWave, totalWaves,
                activeRaiderUuids, rallyTargetPos, startedEpochMillis, stateChangedEpochMillis,
                nextScheduledEpochMillis, nextWarningTicks, manualTrigger, periodicRaidsEnabled
        );
    }

    public RaidRecord withPeriodicRaidsEnabled(boolean enabled) {
        return new RaidRecord(
                zoneId, dimension, raidTier, status, currentWave, totalWaves,
                activeRaiderUuids, rallyTargetPos, startedEpochMillis, stateChangedEpochMillis,
                nextScheduledEpochMillis, warningTicksRemaining, manualTrigger, enabled
        );
    }
}
