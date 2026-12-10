package com.ariesninja.charterwright.entity;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.registry.CWEntities;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import com.ariesninja.charterwright.zone.LeaderRecord;
import com.ariesninja.charterwright.zone.ZoneStructureRecord;
import com.ariesninja.charterwright.zone.ZoneStructureStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Coordinates each settlement's appointed {@link SettlementLeaderEntity}, ensuring 1 persistent
 * leader per Charter Stone without duplication on reload, automatic rank advancement on tier
 * promotion, manual title customization with immediate outfit/crown updates & gold particle pulse,
 * and clean despawn on Charter Stone removal.
 */
@EventBusSubscriber(modid = Charterwright.MODID)
public final class SettlementLeaderManager {

    private static final int SYNC_INTERVAL_TICKS = 120;
    private static int tickCounter = 0;

    public interface LeaderWorld {
        boolean isLoaded(BlockPos pos);

        boolean isLeaderAlive(UUID leaderUuid);

        Optional<UUID> spawnLeader(
                UUID settlementId,
                BlockPos anchorPos,
                LeaderRank rank,
                LeaderGender gender,
                String baseName,
                boolean customRankLocked
        );

        default Optional<UUID> spawnLeader(
                UUID settlementId,
                BlockPos homePost,
                @Nullable BlockPos charterStonePos,
                LeaderRank rank,
                LeaderGender gender,
                String baseName,
                boolean customRankLocked
        ) {
            return spawnLeader(settlementId, homePost, rank, gender, baseName, customRankLocked);
        }

        default void updateLeaderHome(UUID leaderUuid, BlockPos homePost, @Nullable BlockPos charterStonePos) {
        }

        void updateLeaderAppearance(
                UUID leaderUuid,
                LeaderRank rank,
                LeaderGender gender,
                String baseName,
                boolean customRankLocked,
                boolean emitGoldPulse
        );

        void despawnLeader(UUID leaderUuid);

        static LeaderWorld fromServerLevel(ServerLevel level) {
            return new LeaderWorld() {
                @Override
                public boolean isLoaded(BlockPos pos) {
                    return level.isLoaded(pos);
                }

                @Override
                public boolean isLeaderAlive(UUID leaderUuid) {
                    Entity e = level.getEntity(leaderUuid);
                    return e instanceof SettlementLeaderEntity leader && leader.isAlive();
                }

                @Override
                public Optional<UUID> spawnLeader(
                        UUID settlementId,
                        BlockPos anchorPos,
                        LeaderRank rank,
                        LeaderGender gender,
                        String baseName,
                        boolean customRankLocked
                ) {
                    return spawnLeader(
                            settlementId, anchorPos, anchorPos, rank, gender, baseName, customRankLocked);
                }

                @Override
                public Optional<UUID> spawnLeader(
                        UUID settlementId,
                        BlockPos homePost,
                        @Nullable BlockPos charterStonePos,
                        LeaderRank rank,
                        LeaderGender gender,
                        String baseName,
                        boolean customRankLocked
                ) {
                    SettlementLeaderEntity leader = CWEntities.SETTLEMENT_LEADER.get().create(level);
                    if (leader == null) {
                        return Optional.empty();
                    }
                    BuilderNpcEntity.BlockGridView grid = BuilderNpcEntity.BlockGridView.fromLevel(level);
                    BoundingBox indoorWindow = new BoundingBox(
                            homePost.getX() - 3,
                            Math.max(level.getMinBuildHeight(), homePost.getY() - 1),
                            homePost.getZ() - 3,
                            homePost.getX() + 3,
                            homePost.getY() + 3,
                            homePost.getZ() + 3
                    );
                    BlockPos spawnPos = SettlementCitizenManager.findSafeInteriorStandPos(grid, indoorWindow, homePost)
                            .or(() -> BuilderNpcEntity.findSafePerimeterStandPos(grid, homePost))
                            .or(() -> findSurfaceStandPos(level, grid, homePost))
                            .or(() -> charterStonePos != null
                                    ? BuilderNpcEntity.findSafePerimeterStandPos(grid, charterStonePos)
                                    : Optional.empty())
                            .orElse(homePost.above());

                    leader.moveTo(spawnPos.getX() + 0.5D, spawnPos.getY(), spawnPos.getZ() + 0.5D, 0.0F, 0.0F);
                    leader.initializeLeader(
                            settlementId, homePost, charterStonePos, rank, gender, baseName, customRankLocked);
                    if (!level.addFreshEntity(leader)) {
                        return Optional.empty();
                    }
                    return Optional.of(leader.getUUID());
                }

                private static Optional<BlockPos> findSurfaceStandPos(
                        ServerLevel level,
                        BuilderNpcEntity.BlockGridView grid,
                        BlockPos xzTarget
                ) {
                    if (!level.isLoaded(xzTarget)) {
                        return Optional.empty();
                    }
                    int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, xzTarget.getX(), xzTarget.getZ());
                    BlockPos candidate = new BlockPos(xzTarget.getX(), surfaceY, xzTarget.getZ());
                    if (BuilderNpcEntity.isSafeStandPosition(grid, candidate)) {
                        return Optional.of(candidate);
                    }
                    return BuilderNpcEntity.findSafePerimeterStandPos(grid, candidate);
                }

                @Override
                public void updateLeaderHome(UUID leaderUuid, BlockPos homePost, @Nullable BlockPos charterStonePos) {
                    Entity e = level.getEntity(leaderUuid);
                    if (e instanceof SettlementLeaderEntity leader && leader.isAlive()) {
                        leader.updateHomeAnchor(homePost, charterStonePos);
                    }
                }

                @Override
                public void updateLeaderAppearance(
                        UUID leaderUuid,
                        LeaderRank rank,
                        LeaderGender gender,
                        String baseName,
                        boolean customRankLocked,
                        boolean emitGoldPulse
                ) {
                    Entity e = level.getEntity(leaderUuid);
                    if (e instanceof SettlementLeaderEntity leader && leader.isAlive()) {
                        leader.getLeaderData().setCustomRankLocked(customRankLocked);
                        leader.applyRankAppearance(rank, gender, baseName, emitGoldPulse);
                    }
                }

                @Override
                public void despawnLeader(UUID leaderUuid) {
                    Entity e = level.getEntity(leaderUuid);
                    if (e instanceof SettlementLeaderEntity leader) {
                        leader.discard();
                    }
                }
            };
        }
    }

    private SettlementLeaderManager() {
    }

    @SubscribeEvent
    public static void onServerTickPost(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server == null || !Config.isSettlementLeadersEnabled()) {
            return;
        }
        tickCounter++;
        if ((tickCounter % SYNC_INTERVAL_TICKS) != 0) {
            return;
        }
        CharterSavedData settlementData = CharterSavedData.get(server);
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(server);
        long now = System.currentTimeMillis();
        int respawnSeconds = Config.getLeaderRespawnSeconds();
        for (SettlementRecord settlement : SettlementManager.all(settlementData)) {
            ServerLevel level = server.getLevel(settlement.dimension());
            if (level == null || !level.isLoaded(settlement.charterStonePos())) {
                continue;
            }
            syncLeader(
                    LeaderWorld.fromServerLevel(level),
                    zoneData,
                    settlement.settlementId(),
                    settlement.dimension(),
                    settlement.charterStonePos(),
                    settlement.tier(),
                    false,
                    now,
                    respawnSeconds,
                    true
            );
        }
    }

    public static void syncForServerLevel(ServerLevel level, SettlementRecord settlement, boolean emitPulseOnRankChange) {
        if (level == null || settlement == null || level.getServer() == null || !Config.isSettlementLeadersEnabled()) {
            return;
        }
        syncLeader(
                LeaderWorld.fromServerLevel(level),
                CharterZoneSavedData.get(level.getServer()),
                settlement.settlementId(),
                settlement.dimension(),
                settlement.charterStonePos(),
                settlement.tier(),
                emitPulseOnRankChange,
                System.currentTimeMillis(),
                Config.getLeaderRespawnSeconds(),
                true
        );
    }

    public static LeaderRecord setTitleForServerLevel(
            ServerLevel level,
            UUID settlementId,
            BlockPos fallbackAnchor,
            LeaderRank rank,
            LeaderGender gender
    ) {
        Objects.requireNonNull(level, "level");
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(level.getServer());
        return setTitle(
                LeaderWorld.fromServerLevel(level),
                zoneData,
                settlementId,
                level.dimension(),
                fallbackAnchor,
                rank,
                gender
        );
    }

    public static void despawnForServerLevel(ServerLevel level, UUID settlementId) {
        if (level == null || settlementId == null || level.getServer() == null) {
            return;
        }
        despawnLeader(
                LeaderWorld.fromServerLevel(level),
                CharterZoneSavedData.get(level.getServer()),
                settlementId
        );
    }

    public static LeaderRecord syncLeader(
            LeaderWorld world,
            CharterZoneSavedData zoneData,
            UUID settlementId,
            ResourceKey<Level> dimension,
            BlockPos anchorPos,
            SettlementTier tier,
            boolean emitPulseOnRankChange
    ) {
        return syncLeader(
                world,
                zoneData,
                settlementId,
                dimension,
                anchorPos,
                tier,
                emitPulseOnRankChange,
                System.currentTimeMillis(),
                Config.getLeaderRespawnSeconds(),
                Config.isSettlementLeadersEnabled()
        );
    }

    public static LeaderRecord syncLeader(
            LeaderWorld world,
            CharterZoneSavedData zoneData,
            UUID settlementId,
            ResourceKey<Level> dimension,
            BlockPos anchorPos,
            SettlementTier tier,
            boolean emitPulseOnRankChange,
            long nowMillis,
            int respawnSeconds,
            boolean enabled
    ) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(zoneData, "zoneData");
        Objects.requireNonNull(settlementId, "settlementId");

        LeaderRank tierDefault = LeaderRank.defaultForTier(tier);
        Optional<LeaderRecord> existingOpt = zoneData.getLeader(settlementId);
        if (!enabled || !zoneData.isNpcSpawningAllowed(settlementId)) {
            return existingOpt.orElseGet(() -> new LeaderRecord(
                    settlementId,
                    dimension,
                    anchorPos,
                    null,
                    tierDefault,
                    LeaderGender.MALE,
                    defaultBaseName(settlementId, LeaderGender.MALE),
                    false,
                    0L
            ));
        }

        LeaderRecord record = existingOpt.orElseGet(() -> {
            Set<String> usedNames = SettlementNameGenerator.collectUsedFirstNames(zoneData, settlementId);
            String leaderName = SettlementNameGenerator.pickUniqueName(
                    settlementId, "leader", 0, LeaderGender.MALE, usedNames, true);
            return new LeaderRecord(
                    settlementId,
                    dimension,
                    anchorPos,
                    null,
                    tierDefault,
                    LeaderGender.MALE,
                    leaderName,
                    false,
                    0L
            );
        });

        LeaderRank targetRank = record.rank();
        boolean rankChanged = false;
        if (existingOpt.isPresent()) {
            if (!record.customRankLocked() && record.rank() != tierDefault) {
                targetRank = tierDefault;
                rankChanged = true;
            } else if (record.customRankLocked() && tierDefault.ordinal() > record.rank().ordinal()) {
                targetRank = tierDefault;
                rankChanged = true;
            }
        }

        if (!world.isLoaded(anchorPos)) {
            if (existingOpt.isEmpty() || rankChanged) {
                record = record.withTitle(targetRank, record.gender(), record.customRankLocked());
                zoneData.upsertLeader(record);
            }
            return record;
        }

        List<ZoneStructureRecord> structures = zoneData.getById(settlementId)
                .map(CivicZoneRecord::structures)
                .orElse(List.of());
        BlockPos leaderHome = resolveLeaderAnchor(anchorPos, tier, structures);

        UUID entityUuid = record.leaderEntityUuid();
        if (entityUuid != null && world.isLeaderAlive(entityUuid)) {
            world.updateLeaderHome(entityUuid, leaderHome, anchorPos);
            if (rankChanged || record.respawnAtMillis() != 0L) {
                record = record.withTitle(targetRank, record.gender(), record.customRankLocked())
                        .withRespawnAtMillis(0L);
                if (rankChanged) {
                    world.updateLeaderAppearance(
                            entityUuid, targetRank, record.gender(), record.baseName(),
                            record.customRankLocked(), emitPulseOnRankChange);
                }
                zoneData.upsertLeader(record);
            }
            return record;
        }

        // If previously spawned leader died, wait leaderRespawnSeconds before respawning
        if (entityUuid != null) {
            long cooldownMillis = Math.max(10L, respawnSeconds) * 1000L;
            long respawnAt = record.respawnAtMillis();
            if (respawnAt == 0L) {
                record = record.withTitle(targetRank, record.gender(), record.customRankLocked())
                        .withRespawnAtMillis(nowMillis + cooldownMillis);
                zoneData.upsertLeader(record);
                return record;
            }
            if (nowMillis < respawnAt) {
                if (rankChanged) {
                    record = record.withTitle(targetRank, record.gender(), record.customRankLocked());
                    zoneData.upsertLeader(record);
                }
                return record;
            }
        }

        Optional<UUID> spawned = world.spawnLeader(
                settlementId, leaderHome, anchorPos, targetRank, record.gender(), record.baseName(), record.customRankLocked());
        record = new LeaderRecord(
                settlementId, dimension, anchorPos,
                spawned.orElse(entityUuid),
                targetRank, record.gender(), record.baseName(), record.customRankLocked(),
                0L
        );
        zoneData.upsertLeader(record);
        return record;
    }

    /**
     * Dedicated court/plaza anchor offset cleanly north of the Charter Stone so a leader
     * patrols an independent court rather than standing on top of the stone with citizens.
     */
    public static BlockPos computeLeaderCourtAnchor(BlockPos charterStonePos, @Nullable SettlementTier tier) {
        Objects.requireNonNull(charterStonePos, "charterStonePos");
        int halfExtent = tier != null ? Math.max(12, tier.configuredBlockWidth() / 2) : 24;
        int offset = Math.min(16, Math.max(10, halfExtent - 6));
        return charterStonePos.offset(0, 0, -offset).immutable();
    }

    /**
     * Resolves the leader's interior anchor inside the settlement's primary hall/keep if built,
     * falling back to {@link #computeLeaderCourtAnchor(BlockPos, SettlementTier)}.
     */
    public static BlockPos resolveLeaderAnchor(
            BlockPos charterStonePos,
            @Nullable SettlementTier tier,
            @Nullable List<ZoneStructureRecord> structures
    ) {
        Objects.requireNonNull(charterStonePos, "charterStonePos");
        if (structures != null && !structures.isEmpty()) {
            List<String> priorityKeywords = List.of(
                    "castle_keep",
                    "guildhall_manor",
                    "city_civic_forum",
                    "charter_hall",
                    "library_archive",
                    "market_hall",
                    "tavern_inn"
            );
            for (String keyword : priorityKeywords) {
                for (ZoneStructureRecord st : structures) {
                    if (st.status() != ZoneStructureStatus.COMPLETED) {
                        continue;
                    }
                    String path = st.blueprintId().getPath().toLowerCase(Locale.ROOT);
                    if (path.contains(keyword)) {
                        BlockPos center = st.bounds().getCenter();
                        return new BlockPos(center.getX(), st.bounds().minY() + 1, center.getZ());
                    }
                }
            }
        }
        return computeLeaderCourtAnchor(charterStonePos, tier);
    }

    public static LeaderRecord setTitle(
            LeaderWorld world,
            CharterZoneSavedData zoneData,
            UUID settlementId,
            ResourceKey<Level> dimension,
            BlockPos anchorPos,
            LeaderRank rank,
            LeaderGender gender
    ) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(zoneData, "zoneData");
        Objects.requireNonNull(settlementId, "settlementId");

        LeaderRecord current = zoneData.getLeader(settlementId).orElseGet(() -> {
            Set<String> usedNames = SettlementNameGenerator.collectUsedFirstNames(zoneData, settlementId);
            String initialName = SettlementNameGenerator.pickUniqueName(
                    settlementId, "leader", 0, gender, usedNames, true);
            return new LeaderRecord(
                    settlementId,
                    dimension,
                    anchorPos,
                    null,
                    rank,
                    gender,
                    initialName,
                    true
            );
        });

        String updatedName = current.baseName();
        if (current.gender() != gender && isDefaultGeneratedName(current.baseName())) {
            Set<String> usedNames = SettlementNameGenerator.collectUsedFirstNames(zoneData, settlementId);
            usedNames.remove(SettlementNameGenerator.normalizeFirstName(current.baseName()));
            updatedName = SettlementNameGenerator.pickUniqueName(
                    settlementId, "leader", 0, gender, usedNames, true);
        }

        LeaderRecord updated = new LeaderRecord(
                settlementId,
                current.dimension(),
                current.anchorPos(),
                current.leaderEntityUuid(),
                rank,
                gender,
                updatedName,
                true
        );

        if (zoneData.isNpcSpawningAllowed(settlementId) && world.isLoaded(updated.anchorPos())) {
            if (updated.leaderEntityUuid() != null && world.isLeaderAlive(updated.leaderEntityUuid())) {
                world.updateLeaderAppearance(updated.leaderEntityUuid(), rank, gender, updated.baseName(), true, true);
            } else {
                List<ZoneStructureRecord> structures = zoneData.getById(settlementId)
                        .map(CivicZoneRecord::structures)
                        .orElse(List.of());
                BlockPos leaderHome = resolveLeaderAnchor(updated.anchorPos(), SettlementTier.OUTPOST, structures);
                Optional<UUID> spawned = world.spawnLeader(
                        settlementId, leaderHome, updated.anchorPos(), rank, gender, updated.baseName(), true);
                if (spawned.isPresent()) {
                    updated = updated.withEntityUuid(spawned.get());
                }
            }
        }
        zoneData.upsertLeader(updated);
        return updated;
    }

    public static boolean despawnLeader(
            LeaderWorld world,
            CharterZoneSavedData zoneData,
            @Nullable UUID settlementId
    ) {
        if (settlementId == null) {
            return false;
        }
        Optional<LeaderRecord> removed = zoneData.removeLeader(settlementId);
        if (removed.isEmpty()) {
            return false;
        }
        if (removed.get().leaderEntityUuid() != null) {
            world.despawnLeader(removed.get().leaderEntityUuid());
        }
        return true;
    }

    public static String defaultBaseName(UUID settlementId, LeaderGender gender) {
        return SettlementNameGenerator.pickUniqueName(settlementId, "leader", 0, gender, null, true);
    }

    private static boolean isDefaultGeneratedName(String name) {
        return SettlementNameGenerator.isKnownGeneratedFirstName(name);
    }
}
