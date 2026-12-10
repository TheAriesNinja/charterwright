package com.ariesninja.charterwright.zone;

import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.entity.GuardPosture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Persistent record tracking automatic settlement garrison guard UUIDs, names, stances, and
 * death respawn timers per settlement/zone inside {@link CharterZoneSavedData} ({@code charterwright_zones.dat}).
 */
public record GarrisonRecord(
        UUID settlementId,
        ResourceKey<Level> dimension,
        BlockPos anchorPos,
        SettlementTier tier,
        Map<Integer, UUID> slotGuardUuids,
        Map<Integer, Long> slotRespawnAtMillis,
        Map<Integer, String> slotGuardNames,
        Map<Integer, GuardPosture> slotGuardPostures
) {
    public GarrisonRecord {
        Objects.requireNonNull(settlementId, "settlementId");
        Objects.requireNonNull(dimension, "dimension");
        anchorPos = Objects.requireNonNull(anchorPos, "anchorPos").immutable();
        tier = tier == null ? SettlementTier.OUTPOST : tier;
        slotGuardUuids = slotGuardUuids == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(slotGuardUuids));
        slotRespawnAtMillis = slotRespawnAtMillis == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(slotRespawnAtMillis));
        slotGuardNames = slotGuardNames == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(slotGuardNames));
        slotGuardPostures = slotGuardPostures == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(slotGuardPostures));
    }

    public GarrisonRecord(
            UUID settlementId,
            ResourceKey<Level> dimension,
            BlockPos anchorPos,
            SettlementTier tier,
            Map<Integer, UUID> slotGuardUuids,
            Map<Integer, Long> slotRespawnAtMillis
    ) {
        this(settlementId, dimension, anchorPos, tier, slotGuardUuids, slotRespawnAtMillis, Map.of(), Map.of());
    }

    public GarrisonRecord(
            UUID settlementId,
            ResourceKey<Level> dimension,
            BlockPos anchorPos,
            SettlementTier tier,
            Map<Integer, UUID> slotGuardUuids,
            Map<Integer, Long> slotRespawnAtMillis,
            Map<Integer, String> slotGuardNames
    ) {
        this(settlementId, dimension, anchorPos, tier, slotGuardUuids, slotRespawnAtMillis, slotGuardNames, Map.of());
    }

    public static GarrisonRecord empty(UUID settlementId, ResourceKey<Level> dimension, BlockPos anchorPos, SettlementTier tier) {
        return new GarrisonRecord(settlementId, dimension, anchorPos, tier, Map.of(), Map.of(), Map.of(), Map.of());
    }

    public Collection<UUID> activeGuardUuids() {
        return slotGuardUuids.values();
    }

    public GuardPosture postureForSlot(int slot) {
        return slotGuardPostures.getOrDefault(slot, GuardPosture.PATROL_POST);
    }

    public GarrisonRecord withGuardPosture(int slot, GuardPosture posture) {
        Map<Integer, GuardPosture> next = new LinkedHashMap<>(this.slotGuardPostures);
        next.put(slot, posture == null ? GuardPosture.PATROL_POST : posture);
        return new GarrisonRecord(
                settlementId,
                dimension,
                anchorPos,
                tier,
                slotGuardUuids,
                slotRespawnAtMillis,
                slotGuardNames,
                next
        );
    }

    public GarrisonRecord withUpdates(
            BlockPos nextAnchor,
            SettlementTier nextTier,
            Map<Integer, UUID> nextGuards,
            Map<Integer, Long> nextRespawnTimers
    ) {
        return withUpdates(nextAnchor, nextTier, nextGuards, nextRespawnTimers, this.slotGuardNames, this.slotGuardPostures);
    }

    public GarrisonRecord withUpdates(
            BlockPos nextAnchor,
            SettlementTier nextTier,
            Map<Integer, UUID> nextGuards,
            Map<Integer, Long> nextRespawnTimers,
            Map<Integer, String> nextGuardNames
    ) {
        return withUpdates(nextAnchor, nextTier, nextGuards, nextRespawnTimers, nextGuardNames, this.slotGuardPostures);
    }

    public GarrisonRecord withUpdates(
            BlockPos nextAnchor,
            SettlementTier nextTier,
            Map<Integer, UUID> nextGuards,
            Map<Integer, Long> nextRespawnTimers,
            Map<Integer, String> nextGuardNames,
            Map<Integer, GuardPosture> nextGuardPostures
    ) {
        return new GarrisonRecord(
                settlementId,
                dimension,
                nextAnchor,
                nextTier,
                nextGuards,
                nextRespawnTimers,
                nextGuardNames,
                nextGuardPostures
        );
    }
}
