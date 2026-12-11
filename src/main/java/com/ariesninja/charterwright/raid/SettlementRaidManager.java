package com.ariesninja.charterwright.raid;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.entity.GuardNpcEntity;
import com.ariesninja.charterwright.entity.SettlementCitizenEntity;
import com.ariesninja.charterwright.entity.SettlementLeaderEntity;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import com.ariesninja.charterwright.zone.ZoneStructureRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Coordinates tier-scaled scheduled and manually triggered settlement raids, outer-perimeter
 * raider spawning, dynamic gate rally tracking, and automatic post-raid repair handoff.
 */
@EventBusSubscriber(modid = Charterwright.MODID)
public final class SettlementRaidManager {

    public static final String RAIDER_TAG = "charterwright_raider";
    public static final String RAID_ZONE_TAG_PREFIX = "charterwright_raid_zone:";
    public static final double PLAYER_SPAWN_SAFETY_DISTANCE = 8.0D;
    private static final int TICK_INTERVAL = 20;

    private static int tickCounter = 0;

    private record RaiderProgress(BlockPos lastPos, int stagnantChecks) {
    }

    private static final Map<UUID, RaiderProgress> RAIDER_STUCK_TRACKER = new java.util.concurrent.ConcurrentHashMap<>();

    public interface RaidWorld {
        ResourceKey<Level> dimension();

        boolean isLoaded(BlockPos pos);

        default boolean isPassable(BlockPos pos) {
            return true;
        }

        default boolean isSolidGround(BlockPos pos) {
            return true;
        }

        Optional<BlockPos> findSurfaceStandPos(BlockPos candidate);

        boolean isInsidePlayerSafetyBubble(BlockPos candidate, double minDistanceBlocks);

        boolean isEntityAlive(UUID entityUuid);

        Optional<BlockPos> getEntityPos(UUID entityUuid);

        default void redirectRaider(UUID entityUuid, @Nullable BlockPos teleportPos, BlockPos attackTarget) {
        }

        Optional<UUID> spawnRaider(UUID zoneId, RaidWaveConfig.RaiderKind kind, BlockPos spawnPos, BlockPos attackTarget);

        void discardRaider(UUID entityUuid);

        void discardAllRaidersForZone(UUID zoneId, @Nullable BoundingBox bounds);

        void notifyZonePlayers(BlockPos center, String message);

        default void syncDimensionGui() {
        }

        default void enqueueAutoRepair(UUID zoneId) {
        }

        static RaidWorld fromServerLevel(ServerLevel level) {
            return new RaidWorld() {
                @Override
                public ResourceKey<Level> dimension() {
                    return level.dimension();
                }

                @Override
                public boolean isLoaded(BlockPos pos) {
                    return level.isLoaded(pos);
                }

                @Override
                public boolean isPassable(BlockPos pos) {
                    if (!level.isLoaded(pos) || !level.isInWorldBounds(pos)) {
                        return false;
                    }
                    BlockState s = level.getBlockState(pos);
                    return s.getCollisionShape(level, pos).isEmpty() && s.getFluidState().isEmpty();
                }

                @Override
                public boolean isSolidGround(BlockPos pos) {
                    if (!level.isLoaded(pos) || !level.isInWorldBounds(pos)) {
                        return false;
                    }
                    BlockState s = level.getBlockState(pos);
                    return !s.isAir() && s.getFluidState().isEmpty() && !s.getCollisionShape(level, pos).isEmpty();
                }

                @Override
                public Optional<BlockPos> findSurfaceStandPos(BlockPos candidate) {
                    if (!level.isLoaded(candidate)) {
                        return Optional.empty();
                    }
                    int topY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, candidate.getX(), candidate.getZ());
                    int minY = Math.max(level.getMinBuildHeight() + 1, topY - 6);
                    int maxY = Math.min(level.getMaxBuildHeight() - 2, topY + 4);
                    for (int y = maxY; y >= minY; y--) {
                        BlockPos stand = new BlockPos(candidate.getX(), y, candidate.getZ());
                        BlockState below = level.getBlockState(stand.below());
                        BlockState feet = level.getBlockState(stand);
                        BlockState head = level.getBlockState(stand.above());
                        if (!below.isAir()
                                && below.getFluidState().isEmpty()
                                && feet.getCollisionShape(level, stand).isEmpty()
                                && feet.getFluidState().isEmpty()
                                && head.getCollisionShape(level, stand.above()).isEmpty()) {
                            return Optional.of(stand);
                        }
                    }
                    return Optional.of(new BlockPos(candidate.getX(), Math.max(level.getMinBuildHeight() + 1, topY), candidate.getZ()));
                }

                @Override
                public boolean isInsidePlayerSafetyBubble(BlockPos candidate, double minDistanceBlocks) {
                    double minSq = minDistanceBlocks * minDistanceBlocks;
                    for (ServerPlayer player : level.players()) {
                        if (!player.isSpectator() && player.blockPosition().distSqr(candidate) < minSq) {
                            return true;
                        }
                    }
                    return false;
                }

                @Override
                public boolean isEntityAlive(UUID entityUuid) {
                    Entity e = level.getEntity(entityUuid);
                    return e != null && e.isAlive();
                }

                @Override
                public Optional<BlockPos> getEntityPos(UUID entityUuid) {
                    Entity e = level.getEntity(entityUuid);
                    return (e != null && e.isAlive()) ? Optional.of(e.blockPosition()) : Optional.empty();
                }

                @Override
                public void redirectRaider(UUID entityUuid, @Nullable BlockPos tpPos, BlockPos attackTarget) {
                    Entity e = level.getEntity(entityUuid);
                    if (e instanceof Mob mob && mob.isAlive()) {
                        if (tpPos != null) {
                            mob.getNavigation().stop();
                            mob.moveTo(tpPos.getX() + 0.5D, tpPos.getY(), tpPos.getZ() + 0.5D, mob.getYRot(), mob.getXRot());
                        }
                        mob.getNavigation().moveTo(
                                attackTarget.getX() + 0.5D, attackTarget.getY(), attackTarget.getZ() + 0.5D, 1.15D);
                    }
                }

                @Override
                public Optional<UUID> spawnRaider(
                        UUID zoneId,
                        RaidWaveConfig.RaiderKind kind,
                        BlockPos spawnPos,
                        BlockPos attackTarget
                ) {
                    Monster mob = kind.entityType().create(level);
                    if (mob == null) {
                        return Optional.empty();
                    }
                    mob.moveTo(spawnPos.getX() + 0.5D, spawnPos.getY(), spawnPos.getZ() + 0.5D, 0.0F, 0.0F);
                    mob.finalizeSpawn(
                            level,
                            level.getCurrentDifficultyAt(spawnPos),
                            MobSpawnType.EVENT,
                            null
                    );
                    mob.addTag(RAIDER_TAG);
                    mob.addTag(RAID_ZONE_TAG_PREFIX + zoneId);
                    mob.setPersistenceRequired();
                    attachRaiderDefenderGoals(mob);
                    if (!level.addFreshEntity(mob)) {
                        return Optional.empty();
                    }
                    mob.getNavigation().moveTo(
                            attackTarget.getX() + 0.5D,
                            attackTarget.getY(),
                            attackTarget.getZ() + 0.5D,
                            1.1D
                    );
                    return Optional.of(mob.getUUID());
                }

                @Override
                public void discardRaider(UUID entityUuid) {
                    Entity e = level.getEntity(entityUuid);
                    if (e != null && e.getTags().contains(RAIDER_TAG)) {
                        e.discard();
                    }
                }

                @Override
                public void discardAllRaidersForZone(UUID zoneId, @Nullable BoundingBox bounds) {
                    String tag = RAID_ZONE_TAG_PREFIX + zoneId;
                    AABB search = bounds != null
                            ? AABB.of(bounds).inflate(32.0D)
                            : new AABB(-30000000, level.getMinBuildHeight(), -30000000, 30000000, level.getMaxBuildHeight(), 30000000);
                    for (Mob mob : level.getEntitiesOfClass(Mob.class, search,
                            m -> m.isAlive() && m.getTags().contains(tag))) {
                        mob.discard();
                    }
                }

                @Override
                public void notifyZonePlayers(BlockPos center, String message) {
                    for (ServerPlayer player : level.players()) {
                        if (player.blockPosition().distSqr(center) <= 160.0D * 160.0D) {
                            player.sendSystemMessage(Component.literal(message));
                        }
                    }
                }

                @Override
                public void syncDimensionGui() {
                    SyncCivicGuiStatePayload syncPayload = SyncCivicGuiStatePayload.captureForDimension(level);
                    for (ServerPlayer player : level.players()) {
                        PacketDistributor.sendToPlayer(player, syncPayload);
                    }
                }

                @Override
                public void enqueueAutoRepair(UUID zoneId) {
                    SettlementRepairEngine.enqueueRepair(level, zoneId, false);
                }
            };
        }
    }

    public record RaidTriggerResult(boolean triggered, String message, @Nullable RaidRecord raid) {
        public static RaidTriggerResult ok(String message, RaidRecord raid) {
            return new RaidTriggerResult(true, message, raid);
        }

        public static RaidTriggerResult fail(String message) {
            return new RaidTriggerResult(false, message, null);
        }
    }

    private SettlementRaidManager() {
    }

    /**
     * Equips raid-spawned hostile mobs with AI target goals against Charterwright settlement defenders
     * so combat stays active even when nearby players are in Creative or Spectator mode.
     */
    public static void attachRaiderDefenderGoals(Mob mob) {
        if (mob == null) {
            return;
        }
        mob.targetSelector.addGoal(1, new NearestAttackableTargetGoal<>(mob, GuardNpcEntity.class, false));
        mob.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(mob, SettlementLeaderEntity.class, false));
        mob.targetSelector.addGoal(3, new NearestAttackableTargetGoal<>(mob, SettlementCitizenEntity.class, false));
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (++tickCounter < TICK_INTERVAL) {
            return;
        }
        int elapsed = tickCounter;
        tickCounter = 0;

        MinecraftServer server = event.getServer();
        if (server == null) {
            return;
        }
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(server);
        CharterSavedData settlementData = CharterSavedData.get(server);
        long nowMillis = System.currentTimeMillis();

        for (ServerLevel level : server.getAllLevels()) {
            tickRaids(RaidWorld.fromServerLevel(level), zoneData, settlementData, nowMillis, elapsed);
        }
    }

    public static RaidTriggerResult triggerManualRaid(
            RaidWorld world,
            CharterZoneSavedData zoneData,
            @Nullable CharterSavedData settlementData,
            UUID zoneId,
            @Nullable SettlementTier overrideTier,
            long nowMillis
    ) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(zoneData, "zoneData");
        Objects.requireNonNull(zoneId, "zoneId");

        if (zoneData.isDemolishing(zoneId)) {
            return RaidTriggerResult.fail("[Charterwright] Cannot trigger raid while settlement is demolishing.");
        }
        Optional<CivicZoneRecord> zoneOpt = zoneData.getById(zoneId);
        if (zoneOpt.isEmpty()) {
            return RaidTriggerResult.fail("[Charterwright] Settlement zone not found.");
        }
        CivicZoneRecord zone = zoneOpt.get();
        if (zone.singleBuildingCommandMode()) {
            return RaidTriggerResult.fail("[Charterwright] Single-building command placements cannot host raids.");
        }
        if (zone.cityPlannerZone() && !zone.cityStarted()) {
            return RaidTriggerResult.fail("[Charterwright] Start city generation before triggering a settlement raid.");
        }

        Optional<RaidRecord> existingOpt = zoneData.getRaid(zoneId);
        if (existingOpt.isPresent() && existingOpt.get().status().isOngoing()) {
            return RaidTriggerResult.fail("[Charterwright] A raid is already " + existingOpt.get().status().displayName()
                    + " at '" + zone.name() + "'.");
        }

        SettlementTier effectiveTier = overrideTier != null ? overrideTier : zone.tier();
        RaidWaveConfig waveConfig = RaidWaveConfig.forTier(effectiveTier);
        SettlementRecord settlement = settlementData != null ? settlementData.getById(zoneId).orElse(null) : null;
        Direction approachDir = selectOpenApproachDirection(world, zone, settlement, 1);
        BlockPos gateApproach = computeApproachGatePoint(zone, settlement, approachDir);
        int warningTicks = Config.getRaidWarningSeconds() * 20;

        boolean periodicEnabled = existingOpt.map(RaidRecord::periodicRaidsEnabled).orElse(true);

        RaidRecord raid = new RaidRecord(
                zoneId,
                zone.dimension(),
                effectiveTier,
                RaidStatus.WARNING,
                0,
                waveConfig.totalWaves(),
                Set.of(),
                gateApproach,
                nowMillis,
                nowMillis,
                nowMillis + Config.getRaidIntervalMinutes() * 60_000L,
                warningTicks,
                true,
                periodicEnabled
        );
        zoneData.upsertRaid(raid);
        world.notifyZonePlayers(zone.charterStonePos(), String.format(
                "[Charterwright] Raid Warning: Hostile scouts spotted outside '%s' (%s tier, %d wave%s). Guards rallying!",
                zone.name(), effectiveTier.displayName(), waveConfig.totalWaves(), waveConfig.totalWaves() == 1 ? "" : "s"));
        world.syncDimensionGui();
        return RaidTriggerResult.ok("Raid warning started for '" + zone.name() + "' (" + effectiveTier.displayName() + ").", raid);
    }

    public static boolean cancelRaid(RaidWorld world, CharterZoneSavedData zoneData, UUID zoneId) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(zoneData, "zoneData");
        if (zoneId == null) {
            return false;
        }
        Optional<RaidRecord> raidOpt = zoneData.getRaid(zoneId);
        CivicZoneRecord zone = zoneData.getById(zoneId).orElse(null);
        if (raidOpt.isPresent()) {
            for (UUID raider : raidOpt.get().activeRaiderUuids()) {
                world.discardRaider(raider);
            }
        }
        world.discardAllRaidersForZone(zoneId, zone != null ? zone.cubeBounds() : null);
        boolean existed = raidOpt.isPresent();
        if (raidOpt.isPresent()) {
            zoneData.upsertRaid(new RaidRecord(
                    zoneId,
                    world.dimension(),
                    raidOpt.get().raidTier(),
                    RaidStatus.IDLE,
                    0,
                    0,
                    Set.of(),
                    null,
                    0L,
                    System.currentTimeMillis(),
                    raidOpt.get().nextScheduledEpochMillis(),
                    0,
                    false,
                    raidOpt.get().periodicRaidsEnabled()
            ));
            world.syncDimensionGui();
        }
        return existed;
    }

    public static void tickRaids(
            RaidWorld world,
            CharterZoneSavedData zoneData,
            @Nullable CharterSavedData settlementData,
            long nowMillis,
            int elapsedTicks
    ) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(zoneData, "zoneData");

        boolean guiDirty = false;
        boolean raidsEnabled = Config.isRaidsEnabled();
        long intervalMillis = Config.getRaidIntervalMinutes() * 60_000L;
        long maxDurationMillis = Config.getRaidMaxDurationSeconds() * 1000L;

        for (CivicZoneRecord zone : zoneData.findInDimension(world.dimension())) {
            UUID zoneId = zone.zoneId();
            if (zoneData.isDemolishing(zoneId)
                    || zone.singleBuildingCommandMode()
                    || (zone.cityPlannerZone() && !zone.cityStarted())) {
                continue;
            }
            if (!world.isLoaded(zone.charterStonePos())) {
                continue;
            }

            SettlementRecord settlement = settlementData != null ? settlementData.getById(zoneId).orElse(null) : null;
            RaidRecord raid = zoneData.getRaid(zoneId).orElse(null);

            if (raid == null || raid.status() == RaidStatus.IDLE || raid.status().isTerminal()) {
                if (!raidsEnabled) {
                    continue;
                }
                if (raid != null && !raid.periodicRaidsEnabled()) {
                    continue;
                }
                if (zone.tier() == SettlementTier.OUTPOST && !Config.isOutpostScheduledRaidsEnabled()) {
                    continue;
                }
                long nextAt = raid != null ? raid.nextScheduledEpochMillis() : 0L;
                if (nextAt <= 0L) {
                    RaidRecord scheduled = new RaidRecord(
                            zoneId,
                            zone.dimension(),
                            zone.tier(),
                            raid != null ? raid.status() : RaidStatus.IDLE,
                            raid != null ? raid.currentWave() : 0,
                            raid != null ? raid.totalWaves() : 0,
                            Set.of(),
                            null,
                            raid != null ? raid.startedEpochMillis() : 0L,
                            nowMillis,
                            nowMillis + intervalMillis,
                            0,
                            false,
                            raid == null || raid.periodicRaidsEnabled()
                    );
                    zoneData.upsertRaid(scheduled);
                    continue;
                }
                if (nowMillis >= nextAt) {
                    RaidWaveConfig config = RaidWaveConfig.forTier(zone.tier());
                    Direction approachDir = selectOpenApproachDirection(world, zone, settlement, 1);
                    BlockPos gatePoint = computeApproachGatePoint(zone, settlement, approachDir);
                    RaidRecord warning = new RaidRecord(
                            zoneId,
                            zone.dimension(),
                            zone.tier(),
                            RaidStatus.WARNING,
                            0,
                            config.totalWaves(),
                            Set.of(),
                            gatePoint,
                            nowMillis,
                            nowMillis,
                            nowMillis + intervalMillis,
                            Config.getRaidWarningSeconds() * 20,
                            false,
                            raid == null || raid.periodicRaidsEnabled()
                    );
                    zoneData.upsertRaid(warning);
                    world.notifyZonePlayers(zone.charterStonePos(), String.format(
                            "[Charterwright] Raid Warning: Raiders spotted approaching '%s'!",
                            zone.name()));
                    guiDirty = true;
                }
                continue;
            }

            if (raid.status() == RaidStatus.WARNING) {
                int remainingWarning = Math.max(0, raid.warningTicksRemaining() - Math.max(1, elapsedTicks));
                if (remainingWarning > 0) {
                    zoneData.upsertRaid(raid.withWarningTicks(remainingWarning));
                    continue;
                }
                RaidWaveConfig config = RaidWaveConfig.forTier(raid.raidTier());
                Direction approachDir = selectOpenApproachDirection(world, zone, settlement, 1);
                BlockPos gatePoint = computeApproachGatePoint(zone, settlement, approachDir);
                Set<UUID> spawned = spawnWave(world, zone, settlement, config.wave(1), approachDir, gatePoint);
                RaidRecord active = new RaidRecord(
                        zoneId,
                        zone.dimension(),
                        raid.raidTier(),
                        RaidStatus.ACTIVE,
                        1,
                        config.totalWaves(),
                        spawned,
                        gatePoint,
                        nowMillis,
                        nowMillis,
                        raid.nextScheduledEpochMillis(),
                        0,
                        raid.manualTrigger(),
                        raid.periodicRaidsEnabled()
                );
                zoneData.upsertRaid(active);
                world.notifyZonePlayers(zone.charterStonePos(), String.format(
                        "[Charterwright] Raid Active at '%s': Wave 1/%d approaching from the %s!",
                        zone.name(), config.totalWaves(), approachDir.getName()));
                guiDirty = true;
                continue;
            }

            if (raid.status() == RaidStatus.ACTIVE) {
                Set<UUID> alive = new LinkedHashSet<>();
                BlockPos closestThreat = null;
                double closestDistSq = Double.MAX_VALUE;
                for (UUID rUuid : raid.activeRaiderUuids()) {
                    if (world.isEntityAlive(rUuid)) {
                        alive.add(rUuid);
                        Optional<BlockPos> posOpt = world.getEntityPos(rUuid);
                        if (posOpt.isPresent()) {
                            BlockPos curPos = posOpt.get();
                            double dSq = curPos.distSqr(zone.charterStonePos());
                            if (dSq < closestDistSq) {
                                closestDistSq = dSq;
                                closestThreat = curPos;
                            }
                            RaiderProgress prev = RAIDER_STUCK_TRACKER.get(rUuid);
                            if (prev == null || prev.lastPos().distSqr(curPos) >= 2.25D) {
                                RAIDER_STUCK_TRACKER.put(rUuid, new RaiderProgress(curPos, 0));
                            } else {
                                int stuck = prev.stagnantChecks() + 1;
                                if (stuck >= 3 && curPos.distSqr(zone.charterStonePos()) > 64.0D) {
                                    List<BlockPos> cavernFallback = computeCavernInteriorSpawnPositions(world, zone, settlement, 1);
                                    BlockPos tpPos = cavernFallback.isEmpty() ? null : cavernFallback.getFirst();
                                    world.redirectRaider(rUuid, tpPos, zone.charterStonePos());
                                    RAIDER_STUCK_TRACKER.put(rUuid, new RaiderProgress(tpPos != null ? tpPos : curPos, 0));
                                } else {
                                    RAIDER_STUCK_TRACKER.put(rUuid, new RaiderProgress(prev.lastPos(), stuck));
                                }
                            }
                        }
                    } else {
                        RAIDER_STUCK_TRACKER.remove(rUuid);
                    }
                }

                if ((nowMillis - raid.startedEpochMillis()) >= maxDurationMillis) {
                    for (UUID rUuid : alive) {
                        world.discardRaider(rUuid);
                    }
                    world.discardAllRaidersForZone(zoneId, zone.cubeBounds());
                    RaidRecord defeated = new RaidRecord(
                            zoneId,
                            zone.dimension(),
                            raid.raidTier(),
                            RaidStatus.DEFEATED,
                            raid.currentWave(),
                            raid.totalWaves(),
                            Set.of(),
                            null,
                            raid.startedEpochMillis(),
                            nowMillis,
                            nowMillis + intervalMillis,
                            0,
                            raid.manualTrigger(),
                            raid.periodicRaidsEnabled()
                    );
                    zoneData.upsertRaid(defeated);
                    world.notifyZonePlayers(zone.charterStonePos(), String.format(
                            "[Charterwright] Raid ended (DEFEATED) at '%s': Raiders withdrew after siege timeout.",
                            zone.name()));
                    triggerPostRaidRepairIfConfigured(world, zoneData, zoneId);
                    guiDirty = true;
                    continue;
                }

                if (!alive.isEmpty()) {
                    BlockPos nextRally = closestThreat != null ? closestThreat : raid.rallyTargetPos();
                    if (!Objects.equals(alive, raid.activeRaiderUuids())
                            || !Objects.equals(nextRally, raid.rallyTargetPos())) {
                        zoneData.upsertRaid(new RaidRecord(
                                zoneId, zone.dimension(), raid.raidTier(), RaidStatus.ACTIVE,
                                raid.currentWave(), raid.totalWaves(), alive, nextRally,
                                raid.startedEpochMillis(), raid.stateChangedEpochMillis(),
                                raid.nextScheduledEpochMillis(), 0, raid.manualTrigger(),
                                raid.periodicRaidsEnabled()
                        ));
                    }
                    continue;
                }

                RaidWaveConfig config = RaidWaveConfig.forTier(raid.raidTier());
                if (raid.currentWave() < config.totalWaves()) {
                    int nextWave = raid.currentWave() + 1;
                    Direction approachDir = selectOpenApproachDirection(world, zone, settlement, nextWave);
                    BlockPos gatePoint = computeApproachGatePoint(zone, settlement, approachDir);
                    Set<UUID> nextRaiders = spawnWave(world, zone, settlement, config.wave(nextWave), approachDir, gatePoint);
                    RaidRecord updated = raid.withWave(nextWave, nextRaiders, gatePoint, nowMillis);
                    zoneData.upsertRaid(updated);
                    world.notifyZonePlayers(zone.charterStonePos(), String.format(
                            "[Charterwright] Raid Wave %d/%d attacking '%s' from the %s!",
                            nextWave, config.totalWaves(), zone.name(), approachDir.getName()));
                    guiDirty = true;
                } else {
                    RaidRecord victory = new RaidRecord(
                            zoneId,
                            zone.dimension(),
                            raid.raidTier(),
                            RaidStatus.VICTORY,
                            raid.currentWave(),
                            raid.totalWaves(),
                            Set.of(),
                            null,
                            raid.startedEpochMillis(),
                            nowMillis,
                            nowMillis + intervalMillis,
                            0,
                            raid.manualTrigger(),
                            raid.periodicRaidsEnabled()
                    );
                    zoneData.upsertRaid(victory);
                    world.notifyZonePlayers(zone.charterStonePos(), String.format(
                            "[Charterwright] Victory! '%s' defenders repelled all %d raid wave(s).",
                            zone.name(), config.totalWaves()));
                    triggerPostRaidRepairIfConfigured(world, zoneData, zoneId);
                    guiDirty = true;
                }
            }
        }

        if (guiDirty) {
            world.syncDimensionGui();
        }
    }

    private static void triggerPostRaidRepairIfConfigured(
            RaidWorld world,
            CharterZoneSavedData zoneData,
            UUID zoneId
    ) {
        if (!Config.isAutoRepairAfterRaidEnabled()) {
            return;
        }
        Optional<RepairLedgerRecord> ledgerOpt = zoneData.getRepairLedger(zoneId);
        if (ledgerOpt.isPresent() && !ledgerOpt.get().isEmpty()) {
            world.enqueueAutoRepair(zoneId);
        }
    }

    private static Set<UUID> spawnWave(
            RaidWorld world,
            CivicZoneRecord zone,
            @Nullable SettlementRecord settlement,
            RaidWaveConfig.WaveComposition wave,
            Direction approachDir,
            BlockPos gateTarget
    ) {
        List<Direction> openDirs = findOpenCardinalApproaches(world, zone, settlement);
        List<BlockPos> candidates = openDirs.contains(approachDir)
                ? computePerimeterSpawnPositions(world, zone, settlement, approachDir, Math.max(1, wave.totalRaiders()))
                : List.of();
        if (candidates.isEmpty()) {
            for (Direction altDir : openDirs) {
                if (altDir == approachDir) {
                    continue;
                }
                candidates = computePerimeterSpawnPositions(
                        world, zone, settlement, altDir, Math.max(1, wave.totalRaiders()));
                if (!candidates.isEmpty()) {
                    break;
                }
            }
        }
        if (candidates.isEmpty()) {
            candidates = computeCavernInteriorSpawnPositions(world, zone, settlement, Math.max(1, wave.totalRaiders()));
        }
        BlockPos safeGateFallback = world.findSurfaceStandPos(gateTarget).orElse(zone.charterStonePos());
        BlockPos attackDest = candidates.isEmpty() ? zone.charterStonePos() : gateTarget;
        Set<UUID> spawned = new LinkedHashSet<>();
        int idx = 0;
        for (Map.Entry<RaidWaveConfig.RaiderKind, Integer> entry : wave.counts().entrySet()) {
            int count = Math.max(0, entry.getValue());
            for (int c = 0; c < count; c++) {
                BlockPos spawnPos = candidates.isEmpty()
                        ? safeGateFallback
                        : candidates.get(idx % candidates.size());
                world.spawnRaider(zone.zoneId(), entry.getKey(), spawnPos, attackDest)
                        .ifPresent(spawned::add);
                idx++;
            }
        }
        return spawned;
    }

    public static Direction selectOpenApproachDirection(
            RaidWorld world,
            CivicZoneRecord zone,
            @Nullable SettlementRecord settlement,
            int waveNumber
    ) {
        List<Direction> open = findOpenCardinalApproaches(world, zone, settlement);
        if (open.isEmpty()) {
            return approachDirectionForWave(waveNumber);
        }
        return open.get(Math.floorMod(waveNumber - 1, open.size()));
    }

    public static List<Direction> findOpenCardinalApproaches(
            RaidWorld world,
            CivicZoneRecord zone,
            @Nullable SettlementRecord settlement
    ) {
        List<Direction> open = new ArrayList<>(4);
        for (Direction dir : new Direction[]{Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST}) {
            if (isCardinalGatePassable(world, zone, settlement, dir)) {
                open.add(dir);
            }
        }
        return List.copyOf(open);
    }

    /**
     * Checks that a cardinal gate threshold and its inward/outward corridor are passable with
     * walkable ground and unobstructed 2-block headroom (excluding solid rock/cave-blocked sides).
     */
    public static boolean isCardinalGatePassable(
            RaidWorld world,
            CivicZoneRecord zone,
            @Nullable SettlementRecord settlement,
            Direction dir
    ) {
        BlockPos gatePos = computeApproachGatePoint(zone, settlement, dir);
        int baseY = gatePos.getY();
        int passableSteps = 0;
        for (int step = -1; step <= 6; step++) {
            BlockPos col = gatePos.relative(dir, step);
            if (!world.isLoaded(col)) {
                return false;
            }
            boolean stepWalkable = false;
            for (int dy = -2; dy <= 2; dy++) {
                BlockPos stand = col.atY(baseY + dy);
                if (world.isSolidGround(stand.below())
                        && world.isPassable(stand)
                        && world.isPassable(stand.above())) {
                    stepWalkable = true;
                    break;
                }
            }
            if (!stepWalkable) {
                return false;
            }
            passableSteps++;
        }
        return passableSteps >= 7;
    }

    /**
     * Fallback spawn finder for fully rock-enclosed underground cities/vaults where all 4 cardinal
     * exterior gates are sealed: locates open interior cavern pockets away from buildings and players.
     */
    public static List<BlockPos> computeCavernInteriorSpawnPositions(
            RaidWorld world,
            CivicZoneRecord zone,
            @Nullable SettlementRecord settlement,
            int neededCount
    ) {
        int[] b = resolvePerimeterXZBounds(zone, settlement);
        int cx = zone.centerPos().getX();
        int cz = zone.centerPos().getZ();
        int groundY = zone.charterStonePos().getY();
        List<BlockPos> pockets = new ArrayList<>();
        int maxRadius = Math.max(8, Math.min((b[1] - b[0]) / 2 - 2, (b[3] - b[2]) / 2 - 2));

        for (int r = Math.min(maxRadius, 18); r >= 6 && pockets.size() < neededCount; r -= 4) {
            int[][] probes = {
                    {cx + r, cz}, {cx - r, cz}, {cx, cz + r}, {cx, cz - r},
                    {cx + r, cz + r}, {cx - r, cz + r}, {cx + r, cz - r}, {cx - r, cz - r}
            };
            for (int[] p : probes) {
                if (p[0] < b[0] + 1 || p[0] > b[1] - 1 || p[1] < b[2] + 1 || p[1] > b[3] - 1) {
                    continue;
                }
                for (int dy = -2; dy <= 2; dy++) {
                    BlockPos candidate = new BlockPos(p[0], groundY + dy, p[1]);
                    if (!world.isLoaded(candidate) || isInsideAnyStructure(zone, candidate)) {
                        continue;
                    }
                    if (world.isSolidGround(candidate.below())
                            && world.isPassable(candidate)
                            && world.isPassable(candidate.above())
                            && !world.isInsidePlayerSafetyBubble(candidate, PLAYER_SPAWN_SAFETY_DISTANCE)) {
                        pockets.add(candidate);
                        break;
                    }
                }
                if (pockets.size() >= neededCount) {
                    return pockets;
                }
            }
        }
        return pockets;
    }

    public static Direction approachDirectionForWave(int waveNumber) {
        Direction[] cardinals = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
        return cardinals[Math.floorMod(waveNumber - 1, cardinals.length)];
    }

    public static int[] resolvePerimeterXZBounds(CivicZoneRecord zone, @Nullable SettlementRecord settlement) {
        if (settlement != null) {
            return new int[]{settlement.minX(), settlement.maxX(), settlement.minZ(), settlement.maxZ()};
        }
        int half = zone.tier().configuredHalfExtent();
        int cx = zone.centerPos().getX();
        int cz = zone.centerPos().getZ();
        return new int[]{
                Math.max(zone.minX(), cx - half),
                Math.min(zone.maxX(), cx + half),
                Math.max(zone.minZ(), cz - half),
                Math.min(zone.maxZ(), cz + half)
        };
    }

    public static BlockPos computeApproachGatePoint(
            CivicZoneRecord zone,
            @Nullable SettlementRecord settlement,
            Direction approachDir
    ) {
        int[] b = resolvePerimeterXZBounds(zone, settlement);
        int midX = Math.floorDiv(b[0] + b[1], 2);
        int midZ = Math.floorDiv(b[2] + b[3], 2);
        int y = zone.charterStonePos().getY();
        return switch (approachDir) {
            case NORTH -> new BlockPos(midX, y, b[2]);
            case SOUTH -> new BlockPos(midX, y, b[3]);
            case WEST -> new BlockPos(b[0], y, midZ);
            case EAST -> new BlockPos(b[1], y, midZ);
            default -> new BlockPos(midX, y, b[2]);
        };
    }

    /**
     * Computes outer-perimeter spawn positions outside buildings, sealed rooms, and player bubbles.
     */
    public static List<BlockPos> computePerimeterSpawnPositions(
            RaidWorld world,
            CivicZoneRecord zone,
            @Nullable SettlementRecord settlement,
            Direction approachDir,
            int neededCount
    ) {
        int[] b = resolvePerimeterXZBounds(zone, settlement);
        int midX = Math.floorDiv(b[0] + b[1], 2);
        int midZ = Math.floorDiv(b[2] + b[3], 2);
        int groundY = zone.charterStonePos().getY();

        List<BlockPos> result = new ArrayList<>();
        int[] outwardSteps = {4, 6, 8, 10};
        int[] lateralOffsets = {0, -2, 2, -4, 4, -6, 6};

        for (int outward : outwardSteps) {
            for (int lateral : lateralOffsets) {
                int sx;
                int sz;
                switch (approachDir) {
                    case NORTH -> {
                        sx = midX + lateral;
                        sz = b[2] - outward;
                    }
                    case SOUTH -> {
                        sx = midX + lateral;
                        sz = b[3] + outward;
                    }
                    case WEST -> {
                        sx = b[0] - outward;
                        sz = midZ + lateral;
                    }
                    case EAST -> {
                        sx = b[1] + outward;
                        sz = midZ + lateral;
                    }
                    default -> {
                        sx = midX + lateral;
                        sz = b[2] - outward;
                    }
                }
                BlockPos raw = new BlockPos(sx, groundY, sz);
                if (!world.isLoaded(raw)) {
                    continue;
                }
                Optional<BlockPos> stood = world.findSurfaceStandPos(raw);
                if (stood.isEmpty()) {
                    continue;
                }
                BlockPos finalPos = stood.get();
                if (isInsideAnyStructure(zone, finalPos)) {
                    continue;
                }
                if (world.isInsidePlayerSafetyBubble(finalPos, PLAYER_SPAWN_SAFETY_DISTANCE)) {
                    continue;
                }
                result.add(finalPos);
                if (result.size() >= neededCount) {
                    return result;
                }
            }
        }
        return result;
    }

    private static boolean isInsideAnyStructure(CivicZoneRecord zone, BlockPos pos) {
        for (ZoneStructureRecord st : zone.structures()) {
            if (!st.status().isOccupant()) {
                continue;
            }
            BoundingBox b = st.bounds();
            if (pos.getX() >= b.minX() && pos.getX() <= b.maxX()
                    && pos.getZ() >= b.minZ() && pos.getZ() <= b.maxZ()
                    && pos.getY() >= b.minY() && pos.getY() <= b.maxY() + 2) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    public static BlockPos getActiveRallyPoint(@Nullable ServerLevel level, @Nullable UUID settlementId) {
        if (level == null || level.getServer() == null || settlementId == null) {
            return null;
        }
        Optional<RaidRecord> raidOpt = CharterZoneSavedData.get(level.getServer()).getRaid(settlementId);
        if (raidOpt.isEmpty() || !raidOpt.get().status().isOngoing()) {
            return null;
        }
        return raidOpt.get().rallyTargetPos();
    }

    public static boolean isRaidActive(@Nullable ServerLevel level, @Nullable UUID settlementId) {
        if (level == null || level.getServer() == null || settlementId == null) {
            return false;
        }
        return CharterZoneSavedData.get(level.getServer())
                .getRaid(settlementId)
                .map(r -> r.status().isOngoing())
                .orElse(false);
    }

    public static void clearZoneRaidAndRepairState(@Nullable ServerLevel level, @Nullable UUID zoneId) {
        if (zoneId == null) {
            return;
        }
        SettlementRepairEngine.cancelRepairForZone(zoneId);
        if (level != null && level.getServer() != null) {
            CharterZoneSavedData zoneData = CharterZoneSavedData.get(level.getServer());
            Optional<RaidRecord> raidOpt = zoneData.getRaid(zoneId);
            CivicZoneRecord zone = zoneData.getById(zoneId).orElse(null);
            RaidWorld world = RaidWorld.fromServerLevel(level);
            if (raidOpt.isPresent()) {
                for (UUID u : raidOpt.get().activeRaiderUuids()) {
                    world.discardRaider(u);
                }
            }
            world.discardAllRaidersForZone(zoneId, zone != null ? zone.cubeBounds() : null);
            zoneData.removeRaid(zoneId);
            zoneData.removeRepairLedger(zoneId);
        }
    }
}
