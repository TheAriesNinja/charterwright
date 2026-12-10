package com.ariesninja.charterwright.zone;

import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.entity.CitizenProfession;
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
 * Persistent record tracking functional settlement townsfolk UUIDs, names, professions,
 * bound workstation coordinates, and death respawn timers inside {@link CharterZoneSavedData}.
 */
public record CitizenRosterRecord(
        UUID settlementId,
        ResourceKey<Level> dimension,
        BlockPos anchorPos,
        SettlementTier tier,
        boolean cityPlannerZone,
        Map<Integer, CitizenSlotEntry> slots,
        Map<Integer, Long> slotRespawnAtMillis
) {
    public record CitizenSlotEntry(
            int slot,
            UUID citizenUuid,
            CitizenProfession profession,
            String citizenName,
            BlockPos workstationPos
    ) {
        public CitizenSlotEntry {
            Objects.requireNonNull(citizenUuid, "citizenUuid");
            profession = profession == null ? CitizenProfession.WOODCUTTER : profession;
            citizenName = (citizenName == null || citizenName.isBlank()) ? "Aldric" : citizenName.trim();
            workstationPos = Objects.requireNonNull(workstationPos, "workstationPos").immutable();
        }
    }

    public CitizenRosterRecord {
        Objects.requireNonNull(settlementId, "settlementId");
        Objects.requireNonNull(dimension, "dimension");
        anchorPos = Objects.requireNonNull(anchorPos, "anchorPos").immutable();
        tier = tier == null ? SettlementTier.OUTPOST : tier;
        slots = slots == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(slots));
        slotRespawnAtMillis = slotRespawnAtMillis == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(slotRespawnAtMillis));
    }

    public static CitizenRosterRecord empty(
            UUID settlementId,
            ResourceKey<Level> dimension,
            BlockPos anchorPos,
            SettlementTier tier,
            boolean cityPlannerZone
    ) {
        return new CitizenRosterRecord(settlementId, dimension, anchorPos, tier, cityPlannerZone, Map.of(), Map.of());
    }

    public Collection<CitizenSlotEntry> entries() {
        return slots.values();
    }
}
