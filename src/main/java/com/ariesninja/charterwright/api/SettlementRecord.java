package com.ariesninja.charterwright.api;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Immutable persistent record of a player-founded settlement, its territory bounds,
 * authorized members, and optional parent nation link for future Kingdom Mod integration.
 */
public record SettlementRecord(
        UUID settlementId,
        String name,
        UUID ownerUuid,
        Set<UUID> authorizedPlayers,
        ResourceKey<Level> dimension,
        BlockPos charterStonePos,
        SettlementTier tier,
        int minX,
        int minZ,
        int maxX,
        int maxZ,
        Optional<UUID> parentNationId,
        long createdEpochMillis
) {
    public SettlementRecord {
        Objects.requireNonNull(settlementId, "settlementId");
        Objects.requireNonNull(ownerUuid, "ownerUuid");
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(charterStonePos, "charterStonePos");
        Objects.requireNonNull(tier, "tier");

        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Settlement name must not be blank");
        }
        name = name.trim();
        if (minX > maxX || minZ > maxZ) {
            throw new IllegalArgumentException(
                    "Invalid XZ territory bounds: [" + minX + ".." + maxX + ", " + minZ + ".." + maxZ + "]");
        }

        authorizedPlayers = authorizedPlayers == null ? Set.of() : Set.copyOf(authorizedPlayers);
        charterStonePos = charterStonePos.immutable();
        parentNationId = parentNationId == null ? Optional.empty() : parentNationId;
    }

    public boolean containsXZ(int x, int z) {
        return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
    }

    public boolean containsBlock(@Nullable BlockPos pos) {
        return pos != null && containsXZ(pos.getX(), pos.getZ());
    }

    public boolean intersectsXZ(int otherMinX, int otherMinZ, int otherMaxX, int otherMaxZ) {
        return maxX >= otherMinX && minX <= otherMaxX && maxZ >= otherMinZ && minZ <= otherMaxZ;
    }

    public boolean isAuthorized(@Nullable UUID playerUuid) {
        if (playerUuid == null) {
            return false;
        }
        return ownerUuid.equals(playerUuid) || authorizedPlayers.contains(playerUuid);
    }

    public SettlementRecord withTierAndBounds(SettlementTier newTier, int minX, int minZ, int maxX, int maxZ) {
        return new SettlementRecord(
                settlementId,
                name,
                ownerUuid,
                authorizedPlayers,
                dimension,
                charterStonePos,
                newTier,
                minX,
                minZ,
                maxX,
                maxZ,
                parentNationId,
                createdEpochMillis
        );
    }

    public SettlementRecord withCharterStonePos(BlockPos newPos) {
        return new SettlementRecord(
                settlementId,
                name,
                ownerUuid,
                authorizedPlayers,
                dimension,
                newPos,
                tier,
                minX,
                minZ,
                maxX,
                maxZ,
                parentNationId,
                createdEpochMillis
        );
    }

    public SettlementRecord withAuthorizedPlayer(UUID playerUuid) {
        Objects.requireNonNull(playerUuid, "playerUuid");
        Set<UUID> updated = new LinkedHashSet<>(authorizedPlayers);
        updated.add(playerUuid);
        return new SettlementRecord(
                settlementId, name, ownerUuid, updated, dimension, charterStonePos,
                tier, minX, minZ, maxX, maxZ, parentNationId, createdEpochMillis
        );
    }

    public SettlementRecord withoutAuthorizedPlayer(UUID playerUuid) {
        Objects.requireNonNull(playerUuid, "playerUuid");
        Set<UUID> updated = new LinkedHashSet<>(authorizedPlayers);
        updated.remove(playerUuid);
        return new SettlementRecord(
                settlementId, name, ownerUuid, updated, dimension, charterStonePos,
                tier, minX, minZ, maxX, maxZ, parentNationId, createdEpochMillis
        );
    }

    public SettlementRecord withParentNationId(@Nullable Optional<UUID> nationId) {
        return new SettlementRecord(
                settlementId,
                name,
                ownerUuid,
                authorizedPlayers,
                dimension,
                charterStonePos,
                tier,
                minX,
                minZ,
                maxX,
                maxZ,
                nationId == null ? Optional.empty() : nationId,
                createdEpochMillis
        );
    }
}
