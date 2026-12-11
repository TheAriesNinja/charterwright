package com.ariesninja.charterwright.entity;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.city.RoadNetworkPlanner;
import com.ariesninja.charterwright.registry.CWEntities;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.GarrisonRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Coordinates automatic tier-scaled settlement garrisons (Outpost 2, Hamlet 4, Village 6, Town 8),
 * in-place tier upgrades, death respawn cooldowns, and clean despawn on Charter Stone removal.
 */
@EventBusSubscriber(modid = Charterwright.MODID)
public final class SettlementGarrisonManager {

    private static final int SYNC_INTERVAL_TICKS = 100;
    private static int tickCounter = 0;

    public interface GarrisonWorld {
        boolean isLoaded(BlockPos pos);

        boolean isGuardAlive(UUID guardUuid);

        boolean isManualGuard(UUID guardUuid);

        void promoteGuard(UUID guardUuid, SettlementTier tier, GuardCombatStyle style, int patrolRadius);

        Optional<UUID> spawnGuard(
                UUID settlementId,
                BlockPos anchorPos,
                int slotIndex,
                SettlementTier tier,
                GuardCombatStyle style,
                int patrolRadius
        );

        default Optional<UUID> spawnGuard(
                UUID settlementId,
                BlockPos anchorPos,
                int slotIndex,
                SettlementTier tier,
                GuardCombatStyle style,
                int patrolRadius,
                @Nullable String guardName
        ) {
            return spawnGuard(settlementId, anchorPos, slotIndex, tier, style, patrolRadius);
        }

        void despawnGuard(UUID guardUuid);

        static GarrisonWorld fromServerLevel(ServerLevel level) {
            return new GarrisonWorld() {
                @Override
                public boolean isLoaded(BlockPos pos) {
                    return level.isLoaded(pos);
                }

                @Override
                public boolean isGuardAlive(UUID guardUuid) {
                    Entity entity = level.getEntity(guardUuid);
                    return entity instanceof GuardNpcEntity guard && guard.isAlive();
                }

                @Override
                public boolean isManualGuard(UUID guardUuid) {
                    Entity entity = level.getEntity(guardUuid);
                    return entity instanceof GuardNpcEntity guard && guard.isManualSpawn();
                }

                @Override
                public void promoteGuard(UUID guardUuid, SettlementTier tier, GuardCombatStyle style, int patrolRadius) {
                    Entity entity = level.getEntity(guardUuid);
                    if (entity instanceof GuardNpcEntity guard && guard.isAlive() && !guard.isManualSpawn()) {
                        if (guard.getGuardTier() != tier || guard.getCombatStyle() != style) {
                            guard.promoteAutomaticGuard(tier, style, patrolRadius);
                        }
                    }
                }

                @Override
                public Optional<UUID> spawnGuard(
                        UUID settlementId,
                        BlockPos anchorPos,
                        int slotIndex,
                        SettlementTier tier,
                        GuardCombatStyle style,
                        int patrolRadius
                ) {
                    return spawnGuard(settlementId, anchorPos, slotIndex, tier, style, patrolRadius, null);
                }

                @Override
                public Optional<UUID> spawnGuard(
                        UUID settlementId,
                        BlockPos anchorPos,
                        int slotIndex,
                        SettlementTier tier,
                        GuardCombatStyle style,
                        int patrolRadius,
                        @Nullable String guardName
                ) {
                    GuardNpcEntity guard = CWEntities.GUARD_NPC.get().create(level);
                    if (guard == null) {
                        return Optional.empty();
                    }
                    BlockPos targetAnchor = anchorPos;
                    if (style == GuardCombatStyle.RANGED && level.getServer() != null) {
                        var zoneOpt = CharterZoneSavedData.get(level.getServer()).getById(settlementId);
                        if (zoneOpt.isPresent() && zoneOpt.get().cityPlannerZone()) {
                            var towers = RoadNetworkPlanner.computeCornerWatchtowerPatrolPosts(
                                    zoneOpt.get().cubeBounds(), zoneOpt.get().charterStonePos().getY());
                            if (!towers.isEmpty()) {
                                BlockPos towerPos = towers.get(Math.floorMod(slotIndex, towers.size()));
                                if (level.isLoaded(towerPos)) {
                                    targetAnchor = towerPos;
                                }
                            }
                        }
                    }
                    int[][] ringOffsets = {
                            {2, 0}, {-2, 0}, {0, 2}, {0, -2},
                            {3, 2}, {-3, 2}, {3, -2}, {-3, -2}
                    };
                    final BlockPos resolvedAnchor = targetAnchor;
                    int[] offset = ringOffsets[Math.floorMod(slotIndex, ringOffsets.length)];
                    BlockPos preferredCenter = resolvedAnchor.equals(anchorPos)
                            ? anchorPos.offset(offset[0], 0, offset[1])
                            : resolvedAnchor;
                    BlockPos spawnPos = BuilderNpcEntity.findSafePerimeterStandPos(
                            BuilderNpcEntity.BlockGridView.fromLevel(level), preferredCenter)
                            .or(() -> BuilderNpcEntity.findSafePerimeterStandPos(
                                    BuilderNpcEntity.BlockGridView.fromLevel(level), resolvedAnchor))
                            .orElse(resolvedAnchor.above());

                    guard.moveTo(spawnPos.getX() + 0.5D, spawnPos.getY(), spawnPos.getZ() + 0.5D, 0.0F, 0.0F);
                    guard.initializeGarrisonAssignment(settlementId, resolvedAnchor, tier, style, patrolRadius, guardName);
                    if (!level.addFreshEntity(guard)) {
                        return Optional.empty();
                    }
                    return Optional.of(guard.getUUID());
                }

                @Override
                public void despawnGuard(UUID guardUuid) {
                    Entity entity = level.getEntity(guardUuid);
                    if (entity instanceof GuardNpcEntity guard && !guard.isManualSpawn()) {
                        guard.discard();
                    }
                }
            };
        }
    }

    private SettlementGarrisonManager() {
    }

    @SubscribeEvent
    public static void onServerTickPost(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server == null || !Config.isAutoSettlementGuardsEnabled()) {
            return;
        }
        tickCounter++;
        if ((tickCounter % SYNC_INTERVAL_TICKS) != 0) {
            return;
        }
        CharterSavedData settlementData = CharterSavedData.get(server);
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(server);
        long now = System.currentTimeMillis();
        int respawnSeconds = Config.getGuardRespawnSeconds();

        for (SettlementRecord settlement : SettlementManager.all(settlementData)) {
            ServerLevel level = server.getLevel(settlement.dimension());
            if (level == null || !level.isLoaded(settlement.charterStonePos())) {
                continue;
            }
            syncGarrison(
                    GarrisonWorld.fromServerLevel(level),
                    zoneData,
                    settlement.settlementId(),
                    settlement.dimension(),
                    settlement.charterStonePos(),
                    settlement.tier(),
                    now,
                    respawnSeconds,
                    true
            );
        }
    }

    public static void syncForServerLevel(ServerLevel level, SettlementRecord settlement) {
        if (level == null || settlement == null || level.getServer() == null) {
            return;
        }
        syncGarrison(
                GarrisonWorld.fromServerLevel(level),
                CharterZoneSavedData.get(level.getServer()),
                settlement.settlementId(),
                settlement.dimension(),
                settlement.charterStonePos(),
                settlement.tier(),
                System.currentTimeMillis(),
                Config.getGuardRespawnSeconds(),
                Config.isAutoSettlementGuardsEnabled()
        );
    }

    public static void despawnForServerLevel(ServerLevel level, UUID settlementId) {
        if (level == null || settlementId == null || level.getServer() == null) {
            return;
        }
        despawnGarrison(
                GarrisonWorld.fromServerLevel(level),
                CharterZoneSavedData.get(level.getServer()),
                settlementId
        );
    }

    public static GarrisonRecord syncGarrison(
            GarrisonWorld world,
            CharterZoneSavedData zoneData,
            UUID settlementId,
            ResourceKey<Level> dimension,
            BlockPos anchorPos,
            SettlementTier tier,
            long nowMillis,
            int respawnSeconds,
            boolean autoEnabled
    ) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(zoneData, "zoneData");
        Objects.requireNonNull(settlementId, "settlementId");

        GarrisonRecord existing = zoneData.getGarrison(settlementId)
                .orElseGet(() -> GarrisonRecord.empty(settlementId, dimension, anchorPos, tier));
        if (!autoEnabled || !zoneData.isNpcSpawningAllowed(settlementId) || !world.isLoaded(anchorPos)) {
            return existing;
        }

        int cap = GuardLoadout.garrisonTotal(tier);
        int patrolRadius = Math.max(20, Math.min(48, tier.configuredHalfExtent() - 4));
        long cooldownMillis = Math.max(10L, respawnSeconds) * 1000L;

        Map<Integer, UUID> nextGuards = new LinkedHashMap<>(existing.slotGuardUuids());
        Map<Integer, Long> nextTimers = new LinkedHashMap<>(existing.slotRespawnAtMillis());
        Map<Integer, String> nextGuardNames = new LinkedHashMap<>(existing.slotGuardNames());
        Map<Integer, GuardPosture> nextGuardPostures = new LinkedHashMap<>(existing.slotGuardPostures());
        Set<String> claimedFirstNames = SettlementNameGenerator.collectLeaderAndCitizenFirstNames(zoneData, settlementId);

        // Despawn any excess automatic slots if tier shrank (safe guard)
        for (Integer slot : existing.slotGuardUuids().keySet()) {
            if (slot >= cap) {
                UUID excessUuid = nextGuards.remove(slot);
                if (excessUuid != null && !world.isManualGuard(excessUuid)) {
                    world.despawnGuard(excessUuid);
                }
                nextTimers.remove(slot);
                nextGuardNames.remove(slot);
                nextGuardPostures.remove(slot);
            }
        }

        for (int slot = 0; slot < cap; slot++) {
            GuardCombatStyle slotStyle = GuardLoadout.combatStyleForSlot(tier, slot);
            UUID currentUuid = nextGuards.get(slot);
            String slotName = nextGuardNames.get(slot);
            String normSlotFirst = SettlementNameGenerator.normalizeFirstName(slotName);
            boolean validUniqueName = !normSlotFirst.isEmpty() && !claimedFirstNames.contains(normSlotFirst);
            if (!validUniqueName) {
                slotName = SettlementNameGenerator.pickUniqueName(
                        settlementId, "guard", slot, null, claimedFirstNames, false);
                nextGuardNames.put(slot, slotName);
            } else {
                claimedFirstNames.add(normSlotFirst);
            }

            if (currentUuid != null && world.isGuardAlive(currentUuid)) {
                world.promoteGuard(currentUuid, tier, slotStyle, patrolRadius);
                nextTimers.remove(slot);
                continue;
            }

            if (currentUuid == null) {
                // Newly founded or newly unlocked tier slot -> spawn immediately
                Optional<UUID> spawned = world.spawnGuard(
                        settlementId, anchorPos, slot, tier, slotStyle, patrolRadius, slotName);
                if (spawned.isPresent()) {
                    nextGuards.put(slot, spawned.get());
                    nextTimers.remove(slot);
                }
                continue;
            }

            // Tracked automatic guard died or disappeared -> apply guardRespawnSeconds cooldown
            Long respawnAt = nextTimers.get(slot);
            if (respawnAt == null) {
                nextTimers.put(slot, nowMillis + cooldownMillis);
            } else if (nowMillis >= respawnAt) {
                Optional<UUID> replacement = world.spawnGuard(
                        settlementId, anchorPos, slot, tier, slotStyle, patrolRadius, slotName);
                if (replacement.isPresent()) {
                    nextGuards.put(slot, replacement.get());
                    nextTimers.remove(slot);
                }
            }
        }

        GarrisonRecord updated = existing.withUpdates(
                anchorPos, tier, nextGuards, nextTimers, nextGuardNames, nextGuardPostures);
        zoneData.upsertGarrison(updated);
        return updated;
    }

    public static int despawnGarrison(
            GarrisonWorld world,
            CharterZoneSavedData zoneData,
            @Nullable UUID settlementId
    ) {
        if (settlementId == null) {
            return 0;
        }
        Optional<GarrisonRecord> existingOpt = zoneData.removeGarrison(settlementId);
        if (existingOpt.isEmpty()) {
            return 0;
        }
        int despawned = 0;
        for (UUID guardUuid : existingOpt.get().activeGuardUuids()) {
            if (guardUuid != null && !world.isManualGuard(guardUuid)) {
                world.despawnGuard(guardUuid);
                despawned++;
            }
        }
        return despawned;
    }
}
