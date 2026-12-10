package com.ariesninja.charterwright.settlement;

import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.SettlementTier;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Domain coordinator for settlement founding, territory math, non-overlapping claim enforcement,
 * tier progression, authorization updates, Charter Stone relocation, and deliberate abandonment.
 */
public final class SettlementManager {

    public record TerritoryBounds(int minX, int minZ, int maxX, int maxZ) {}

    public record OperationResult(boolean success, @Nullable SettlementRecord settlement, String message) {
        public static OperationResult ok(SettlementRecord settlement, String message) {
            return new OperationResult(true, settlement, message);
        }

        public static OperationResult ok(String message) {
            return new OperationResult(true, null, message);
        }

        public static OperationResult fail(String message) {
            return new OperationResult(false, null, message);
        }
    }

    private SettlementManager() {}

    /**
     * Computes centered square XZ bounds from {@code charterStonePos} and the configured {@link SettlementTier} half-extent.
     */
    public static TerritoryBounds computeCenteredBounds(BlockPos charterStonePos, SettlementTier tier) {
        Objects.requireNonNull(charterStonePos, "charterStonePos");
        Objects.requireNonNull(tier, "tier");
        return computeCenteredBounds(charterStonePos, tier.configuredHalfExtent());
    }

    /**
     * Computes centered square XZ bounds {@code [cx - halfExtent .. cx + halfExtent]} x {@code [cz - halfExtent .. cz + halfExtent]}.
     */
    public static TerritoryBounds computeCenteredBounds(BlockPos charterStonePos, int halfExtent) {
        Objects.requireNonNull(charterStonePos, "charterStonePos");
        if (halfExtent < 1) {
            throw new IllegalArgumentException("halfExtent must be >= 1, got " + halfExtent);
        }
        int cx = charterStonePos.getX();
        int cz = charterStonePos.getZ();
        return new TerritoryBounds(cx - halfExtent, cz - halfExtent, cx + halfExtent, cz + halfExtent);
    }

    public static OperationResult foundSettlement(
            MinecraftServer server,
            String name,
            UUID ownerUuid,
            ResourceKey<Level> dimension,
            BlockPos charterStonePos
    ) {
        Objects.requireNonNull(server, "server");
        return foundSettlement(CharterSavedData.get(server), name, ownerUuid, dimension, charterStonePos, Optional.empty());
    }

    public static OperationResult foundSettlement(
            CharterSavedData data,
            String name,
            UUID ownerUuid,
            ResourceKey<Level> dimension,
            BlockPos charterStonePos
    ) {
        return foundSettlement(data, name, ownerUuid, dimension, charterStonePos, Optional.empty());
    }

    public static OperationResult foundSettlement(
            CharterSavedData data,
            String name,
            UUID ownerUuid,
            ResourceKey<Level> dimension,
            BlockPos charterStonePos,
            Optional<UUID> parentNationId
    ) {
        Objects.requireNonNull(data, "data");
        if (name == null || name.isBlank()) {
            return OperationResult.fail("Settlement name must not be blank.");
        }
        if (ownerUuid == null || dimension == null || charterStonePos == null) {
            return OperationResult.fail("Owner, dimension, and Charter Stone position are required.");
        }

        int maxPerPlayer = Config.getMaxSettlementsPerPlayer();
        if (maxPerPlayer >= 0) {
            int currentOwned = findByOwner(data, ownerUuid).size();
            if (currentOwned >= maxPerPlayer) {
                return OperationResult.fail(
                        "Settlement limit reached: maximum " + maxPerPlayer + " settlement(s) per player.");
            }
        }

        SettlementTier startingTier = SettlementTier.OUTPOST;
        TerritoryBounds bounds = computeCenteredBounds(charterStonePos, startingTier);
        Optional<SettlementRecord> conflict = findOverlapping(
                data, dimension, bounds.minX(), bounds.minZ(), bounds.maxX(), bounds.maxZ(), null);
        if (conflict.isPresent()) {
            SettlementRecord existing = conflict.get();
            return OperationResult.fail(
                    "Territory overlaps existing settlement '" + existing.name() + "' (" + existing.settlementId() + ").");
        }

        SettlementRecord created = new SettlementRecord(
                UUID.randomUUID(),
                name.trim(),
                ownerUuid,
                Set.of(),
                dimension,
                charterStonePos.immutable(),
                startingTier,
                bounds.minX(),
                bounds.minZ(),
                bounds.maxX(),
                bounds.maxZ(),
                parentNationId == null ? Optional.empty() : parentNationId,
                System.currentTimeMillis()
        );
        data.put(created);
        return OperationResult.ok(created, "Founded settlement '" + created.name() + "' (" + startingTier.displayName() + ").");
    }

    public static OperationResult upgradeTier(MinecraftServer server, UUID settlementId) {
        Objects.requireNonNull(server, "server");
        return upgradeTier(CharterSavedData.get(server), settlementId);
    }

    public static OperationResult upgradeTier(CharterSavedData data, UUID settlementId) {
        Objects.requireNonNull(data, "data");
        Optional<SettlementRecord> found = data.getById(settlementId);
        if (found.isEmpty()) {
            return OperationResult.fail("Unknown settlement ID: " + settlementId);
        }

        SettlementRecord current = found.get();
        Optional<SettlementTier> nextOpt = current.tier().nextTier();
        if (nextOpt.isEmpty()) {
            return OperationResult.fail(
                    "Settlement '" + current.name() + "' is already at maximum tier (" + current.tier().displayName() + ").");
        }
        return upgradeToTier(data, settlementId, nextOpt.get());
    }

    /**
     * Upgrades (or sets) a settlement to {@code targetTier}, enforcing only non-overlapping XZ bounds
     * with no restrictive per-player or global settlement count limits.
     */
    public static OperationResult upgradeToTier(CharterSavedData data, UUID settlementId, SettlementTier targetTier) {
        return setTier(data, settlementId, targetTier);
    }

    /**
     * Directly sets a settlement's {@link SettlementTier} across any of the 4 tiers
     * ({@code OUTPOST}, {@code HAMLET}, {@code VILLAGE}, {@code TOWN}), updating centered bounds while
     * enforcing non-overlapping XZ territory checks.
     */
    public static OperationResult setTier(CharterSavedData data, UUID settlementId, SettlementTier targetTier) {
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(targetTier, "targetTier");
        Optional<SettlementRecord> found = data.getById(settlementId);
        if (found.isEmpty()) {
            return OperationResult.fail("Unknown settlement ID: " + settlementId);
        }

        SettlementRecord current = found.get();
        if (targetTier == current.tier()) {
            return OperationResult.ok(current,
                    "Settlement '" + current.name() + "' is already at tier " + targetTier.displayName() + ".");
        }

        TerritoryBounds resized = computeCenteredBounds(current.charterStonePos(), targetTier);
        Optional<SettlementRecord> conflict = findOverlapping(
                data,
                current.dimension(),
                resized.minX(),
                resized.minZ(),
                resized.maxX(),
                resized.maxZ(),
                current.settlementId()
        );
        if (conflict.isPresent()) {
            SettlementRecord neighbor = conflict.get();
            return OperationResult.fail(
                    "Cannot change '" + current.name() + "' to " + targetTier.displayName()
                            + ": resized bounds overlap '" + neighbor.name() + "'.");
        }

        SettlementRecord updated = current.withTierAndBounds(
                targetTier, resized.minX(), resized.minZ(), resized.maxX(), resized.maxZ());
        data.put(updated);
        String verb = targetTier.ordinal() > current.tier().ordinal() ? "Upgraded" : "Changed";
        return OperationResult.ok(updated, verb + " '" + updated.name() + "' to " + targetTier.displayName() + ".");
    }

    public static OperationResult addAuthorizedPlayer(CharterSavedData data, UUID settlementId, UUID playerUuid) {
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(playerUuid, "playerUuid");
        Optional<SettlementRecord> found = data.getById(settlementId);
        if (found.isEmpty()) {
            return OperationResult.fail("Unknown settlement ID: " + settlementId);
        }
        SettlementRecord updated = found.get().withAuthorizedPlayer(playerUuid);
        data.put(updated);
        return OperationResult.ok(updated, "Added authorized member to '" + updated.name() + "'.");
    }

    public static OperationResult removeAuthorizedPlayer(CharterSavedData data, UUID settlementId, UUID playerUuid) {
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(playerUuid, "playerUuid");
        Optional<SettlementRecord> found = data.getById(settlementId);
        if (found.isEmpty()) {
            return OperationResult.fail("Unknown settlement ID: " + settlementId);
        }
        SettlementRecord current = found.get();
        if (current.ownerUuid().equals(playerUuid)) {
            return OperationResult.fail("Cannot remove the settlement owner from authorization.");
        }
        SettlementRecord updated = current.withoutAuthorizedPlayer(playerUuid);
        data.put(updated);
        return OperationResult.ok(updated, "Removed authorized member from '" + updated.name() + "'.");
    }

    /**
     * Relocates a settlement's Charter Stone position within its existing territory bounds without erasing settlement data.
     */
    public static OperationResult relocateCharterStone(CharterSavedData data, UUID settlementId, BlockPos newPos) {
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(newPos, "newPos");
        Optional<SettlementRecord> found = data.getById(settlementId);
        if (found.isEmpty()) {
            return OperationResult.fail("Unknown settlement ID: " + settlementId);
        }
        SettlementRecord current = found.get();
        if (!current.containsBlock(newPos)) {
            return OperationResult.fail(
                    "New Charter Stone position " + newPos.toShortString()
                            + " lies outside settlement '" + current.name() + "' territory bounds.");
        }
        SettlementRecord relocated = current.withCharterStonePos(newPos);
        data.put(relocated);
        return OperationResult.ok(relocated, "Relocated Charter Stone for '" + relocated.name() + "' to " + newPos.toShortString() + ".");
    }

    /**
     * Deliberately abandons and removes a settlement record (requiring owner match or {@code adminOverride}).
     */
    public static OperationResult abandonSettlement(
            MinecraftServer server,
            UUID settlementId,
            @Nullable UUID actorUuid,
            boolean adminOverride
    ) {
        Objects.requireNonNull(server, "server");
        return abandonSettlement(CharterSavedData.get(server), settlementId, actorUuid, adminOverride);
    }

    public static OperationResult abandonSettlement(
            CharterSavedData data,
            UUID settlementId,
            @Nullable UUID actorUuid,
            boolean adminOverride
    ) {
        Objects.requireNonNull(data, "data");
        Optional<SettlementRecord> found = data.getById(settlementId);
        if (found.isEmpty()) {
            return OperationResult.fail("Unknown settlement ID: " + settlementId);
        }
        SettlementRecord current = found.get();
        if (!adminOverride && (actorUuid == null || !current.ownerUuid().equals(actorUuid))) {
            return OperationResult.fail("Only the settlement owner or an administrator may abandon '" + current.name() + "'.");
        }
        data.remove(settlementId);
        return OperationResult.ok(current, "Abandoned settlement '" + current.name() + "'.");
    }

    public static Collection<SettlementRecord> all(CharterSavedData data) {
        return data.all();
    }

    public static Optional<SettlementRecord> getById(CharterSavedData data, UUID settlementId) {
        return data.getById(settlementId);
    }

    public static Optional<SettlementRecord> findAt(CharterSavedData data, ResourceKey<Level> dimension, BlockPos pos) {
        if (pos == null) {
            return Optional.empty();
        }
        return findAtXZ(data, dimension, pos.getX(), pos.getZ());
    }

    public static Optional<SettlementRecord> findAtXZ(
            CharterSavedData data,
            ResourceKey<Level> dimension,
            int x,
            int z
    ) {
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(dimension, "dimension");
        for (SettlementRecord record : data.all()) {
            if (record.dimension().equals(dimension) && record.containsXZ(x, z)) {
                return Optional.of(record);
            }
        }
        return Optional.empty();
    }

    public static List<SettlementRecord> findByOwner(CharterSavedData data, UUID ownerUuid) {
        Objects.requireNonNull(data, "data");
        if (ownerUuid == null) {
            return List.of();
        }
        return data.all().stream()
                .filter(record -> record.ownerUuid().equals(ownerUuid))
                .toList();
    }

    public static Optional<SettlementRecord> findByCharterStone(
            CharterSavedData data,
            ResourceKey<Level> dimension,
            BlockPos pos
    ) {
        Objects.requireNonNull(data, "data");
        if (dimension == null || pos == null) {
            return Optional.empty();
        }
        for (SettlementRecord record : data.all()) {
            if (record.dimension().equals(dimension) && record.charterStonePos().equals(pos)) {
                return Optional.of(record);
            }
        }
        return Optional.empty();
    }

    public static Optional<SettlementRecord> findOverlappingBox(
            CharterSavedData data,
            ResourceKey<Level> dimension,
            BoundingBox box
    ) {
        Objects.requireNonNull(box, "box");
        return findOverlapping(data, dimension, box.minX(), box.minZ(), box.maxX(), box.maxZ(), null);
    }

    public static List<SettlementRecord> findAllOverlappingBox(
            MinecraftServer server,
            ResourceKey<Level> dimension,
            BoundingBox box
    ) {
        Objects.requireNonNull(server, "server");
        return findAllOverlappingBox(CharterSavedData.get(server), dimension, box);
    }

    public static List<SettlementRecord> findAllOverlappingBox(
            CharterSavedData data,
            ResourceKey<Level> dimension,
            BoundingBox box
    ) {
        Objects.requireNonNull(box, "box");
        return findAllOverlapping(data, dimension, box.minX(), box.minZ(), box.maxX(), box.maxZ());
    }

    public static List<SettlementRecord> findAllOverlapping(
            CharterSavedData data,
            ResourceKey<Level> dimension,
            int minX,
            int minZ,
            int maxX,
            int maxZ
    ) {
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(dimension, "dimension");
        List<SettlementRecord> matches = new ArrayList<>();
        for (SettlementRecord record : data.all()) {
            if (!record.dimension().equals(dimension)) {
                continue;
            }
            if (record.intersectsXZ(minX, minZ, maxX, maxZ)) {
                matches.add(record);
            }
        }
        return List.copyOf(matches);
    }

    public static Optional<SettlementRecord> findOverlapping(
            CharterSavedData data,
            ResourceKey<Level> dimension,
            int minX,
            int minZ,
            int maxX,
            int maxZ,
            @Nullable UUID excludeSettlementId
    ) {
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(dimension, "dimension");
        for (SettlementRecord record : data.all()) {
            if (!record.dimension().equals(dimension)) {
                continue;
            }
            if (excludeSettlementId != null && record.settlementId().equals(excludeSettlementId)) {
                continue;
            }
            if (record.intersectsXZ(minX, minZ, maxX, maxZ)) {
                return Optional.of(record);
            }
        }
        return Optional.empty();
    }
}
