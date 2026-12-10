package com.ariesninja.charterwright.entity;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity;
import com.ariesninja.charterwright.block.ControllerState;
import com.ariesninja.charterwright.city.CityBuildQueueManager;
import com.ariesninja.charterwright.engine.ZoneBuildJobEngine;
import com.ariesninja.charterwright.registry.CWEntities;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Centralized zone-level coordinator for physical {@link BuilderNpcEntity} instances.
 * <p>
 * Enforces {@link Config#getMaxVisibleBuilders()} strictly per {@code zoneId} across all concurrent
 * sub-jobs (roads, site grading, landmarks, and district buildings), prevents duplicate spawn loops,
 * immediately discards builders on job/zone completion or cancellation, and sweeps orphaned entities
 * on load and every 20 ticks.
 */
@EventBusSubscriber(modid = Charterwright.MODID)
public final class BuilderNpcManager {

    private static final ConcurrentHashMap<UUID, Set<UUID>> TRACKED_BUILDERS_BY_ZONE = new ConcurrentHashMap<>();

    public interface BuilderHandle {
        UUID entityUuid();

        boolean isAlive();

        @Nullable
        UUID zoneId();

        @Nullable
        UUID jobId();

        boolean isVirtualManaged();

        void assignToJob(UUID zoneId, UUID jobId, BlockPos targetPos, @Nullable UUID ownerUuid, BuilderWorkStage stage);

        void retarget(BlockPos targetPos, BuilderWorkStage stage);

        void discard();
    }

    public interface BuilderWorld {
        List<BuilderHandle> findAliveBuildersForZone(UUID zoneId, @Nullable BoundingBox zoneBounds, Set<UUID> trackedUuids);

        List<BuilderHandle> findAliveBuildersForJob(UUID jobId);

        Optional<BuilderHandle> spawnBuilder(
                UUID zoneId,
                UUID jobId,
                BlockPos targetPos,
                @Nullable UUID ownerUuid,
                BuilderWorkStage stage
        );

        static BuilderWorld fromServerLevel(ServerLevel level) {
            Objects.requireNonNull(level, "level");
            return new BuilderWorld() {
                @Override
                public List<BuilderHandle> findAliveBuildersForZone(
                        UUID zoneId,
                        @Nullable BoundingBox zoneBounds,
                        Set<UUID> trackedUuids
                ) {
                    Map<UUID, BuilderHandle> unique = new LinkedHashMap<>();
                    if (trackedUuids != null) {
                        for (UUID uuid : trackedUuids) {
                            if (uuid == null) {
                                continue;
                            }
                            Entity entity = level.getEntity(uuid);
                            if (entity instanceof BuilderNpcEntity builder && builder.isAlive()) {
                                unique.putIfAbsent(builder.getUUID(), new LiveBuilderHandle(builder));
                            }
                        }
                    }
                    List<? extends BuilderNpcEntity> scanned = level.getEntities(
                            CWEntities.BUILDER_NPC.get(),
                            entity -> entity.isAlive()
                                    && (zoneId.equals(entity.getSettlementId())
                                    || zoneId.equals(entity.getAssignedJobId())
                                    || (zoneBounds != null && zoneBounds.isInside(entity.blockPosition())))
                    );
                    for (BuilderNpcEntity builder : scanned) {
                        unique.putIfAbsent(builder.getUUID(), new LiveBuilderHandle(builder));
                    }
                    return List.copyOf(unique.values());
                }

                @Override
                public List<BuilderHandle> findAliveBuildersForJob(UUID jobId) {
                    List<? extends BuilderNpcEntity> scanned = level.getEntities(
                            CWEntities.BUILDER_NPC.get(),
                            entity -> entity.isAlive() && jobId.equals(entity.getAssignedJobId())
                    );
                    List<BuilderHandle> handles = new ArrayList<>(scanned.size());
                    for (BuilderNpcEntity builder : scanned) {
                        handles.add(new LiveBuilderHandle(builder));
                    }
                    return handles;
                }

                @Override
                public Optional<BuilderHandle> spawnBuilder(
                        UUID zoneId,
                        UUID jobId,
                        BlockPos targetPos,
                        @Nullable UUID ownerUuid,
                        BuilderWorkStage stage
                ) {
                    BlockPos spawnPos = BuilderNpcEntity.findSafePerimeterStandPos(
                                    BuilderNpcEntity.BlockGridView.fromLevel(level), targetPos)
                            .orElse(targetPos.above());
                    BuilderNpcEntity spawned = CWEntities.BUILDER_NPC.get().create(level);
                    if (spawned == null) {
                        return Optional.empty();
                    }
                    spawned.moveTo(spawnPos.getX() + 0.5D, spawnPos.getY(), spawnPos.getZ() + 0.5D, 0.0F, 0.0F);
                    spawned.setVirtualManaged(true);
                    spawned.assignToWorksite(jobId, targetPos, ownerUuid, zoneId);
                    spawned.setBuilderState(BuilderState.WORKING);
                    spawned.setWorkStage(stage);
                    if (!level.addFreshEntity(spawned)) {
                        return Optional.empty();
                    }
                    return Optional.of(new LiveBuilderHandle(spawned));
                }
            };
        }
    }

    private record LiveBuilderHandle(BuilderNpcEntity entity) implements BuilderHandle {
        @Override
        public UUID entityUuid() {
            return entity.getUUID();
        }

        @Override
        public boolean isAlive() {
            return entity.isAlive();
        }

        @Override
        @Nullable
        public UUID zoneId() {
            return entity.getSettlementId();
        }

        @Override
        @Nullable
        public UUID jobId() {
            return entity.getAssignedJobId();
        }

        @Override
        public boolean isVirtualManaged() {
            return entity.isVirtualManaged();
        }

        @Override
        public void assignToJob(UUID zoneId, UUID jobId, BlockPos targetPos, @Nullable UUID ownerUuid, BuilderWorkStage stage) {
            entity.setVirtualManaged(true);
            entity.assignToWorksite(jobId, targetPos, ownerUuid, zoneId);
            entity.setBuilderState(BuilderState.WORKING);
            entity.setWorkStage(stage);
            moveOrAnimate(targetPos);
        }

        @Override
        public void retarget(BlockPos targetPos, BuilderWorkStage stage) {
            entity.setVirtualManaged(true);
            entity.setBuilderState(BuilderState.WORKING);
            entity.setWorkStage(stage);
            moveOrAnimate(targetPos);
        }

        private void moveOrAnimate(BlockPos targetPos) {
            if (entity.blockPosition().distSqr(targetPos) > 16.0D) {
                entity.getNavigation().moveTo(
                        targetPos.getX() + 0.5D, targetPos.getY(), targetPos.getZ() + 0.5D, 1.0D);
            } else {
                entity.performWorkAnimation(targetPos);
            }
        }

        @Override
        public void discard() {
            entity.clearWorksiteAssignment();
            entity.discard();
        }
    }

    private BuilderNpcManager() {
    }

    public static void clearTracking() {
        TRACKED_BUILDERS_BY_ZONE.clear();
    }

    public static void trackBuilder(@Nullable UUID zoneId, @Nullable UUID builderUuid) {
        if (zoneId != null && builderUuid != null) {
            TRACKED_BUILDERS_BY_ZONE
                    .computeIfAbsent(zoneId, k -> ConcurrentHashMap.newKeySet())
                    .add(builderUuid);
        }
    }

    public static void untrackBuilder(@Nullable UUID zoneId, @Nullable UUID builderUuid) {
        if (builderUuid == null) {
            return;
        }
        if (zoneId != null) {
            Set<UUID> set = TRACKED_BUILDERS_BY_ZONE.get(zoneId);
            if (set != null) {
                set.remove(builderUuid);
                if (set.isEmpty()) {
                    TRACKED_BUILDERS_BY_ZONE.remove(zoneId, set);
                }
            }
            return;
        }
        TRACKED_BUILDERS_BY_ZONE.forEach((zId, set) -> {
            if (set.remove(builderUuid) && set.isEmpty()) {
                TRACKED_BUILDERS_BY_ZONE.remove(zId, set);
            }
        });
    }

    public static int trackedCount(@Nullable UUID zoneId) {
        if (zoneId == null) {
            return 0;
        }
        Set<UUID> set = TRACKED_BUILDERS_BY_ZONE.get(zoneId);
        return set == null ? 0 : set.size();
    }

    /**
     * Synchronizes visible builders strictly at the {@code zoneId} level across all sub-jobs.
     * Never spawns more than {@code min(configuredCap, Config.getMaxVisibleBuilders())} alive builders
     * for the entire zone; if at cap, existing builders are retargeted round-robin onto {@code activeTargets}.
     */
    public static int syncZoneBuilders(
            BuilderWorld world,
            UUID zoneId,
            UUID jobId,
            @Nullable BoundingBox zoneBounds,
            List<BlockPos> activeTargets,
            int configuredCap,
            @Nullable UUID ownerUuid,
            BuilderWorkStage stage
    ) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(zoneId, "zoneId");
        Objects.requireNonNull(jobId, "jobId");
        if (activeTargets == null || activeTargets.isEmpty()) {
            return 0;
        }

        int globalCap = Math.max(1, Config.getMaxVisibleBuilders());
        int effectiveCap = Math.max(1, Math.min(configuredCap, globalCap));
        Set<UUID> trackedSet = TRACKED_BUILDERS_BY_ZONE.computeIfAbsent(zoneId, k -> ConcurrentHashMap.newKeySet());

        List<BuilderHandle> alive = new ArrayList<>();
        for (BuilderHandle handle : world.findAliveBuildersForZone(zoneId, zoneBounds, trackedSet)) {
            if (handle.isAlive()) {
                alive.add(handle);
            }
        }

        // Prune dead UUIDs from tracked map and enforce hard cap if excess builders exist
        trackedSet.clear();
        while (alive.size() > effectiveCap) {
            BuilderHandle excess = alive.remove(alive.size() - 1);
            excess.discard();
        }

        int desired = Math.min(effectiveCap, Math.max(1, activeTargets.size()));
        while (alive.size() < desired && alive.size() < effectiveCap) {
            BlockPos anchor = activeTargets.get(alive.size() % activeTargets.size());
            Optional<BuilderHandle> spawnedOpt = world.spawnBuilder(zoneId, jobId, anchor, ownerUuid, stage);
            if (spawnedOpt.isEmpty()) {
                break;
            }
            alive.add(spawnedOpt.get());
        }

        for (int i = 0; i < alive.size(); i++) {
            BuilderHandle handle = alive.get(i);
            BlockPos target = activeTargets.get(i % activeTargets.size());
            if (!jobId.equals(handle.jobId()) || !zoneId.equals(handle.zoneId())) {
                handle.assignToJob(zoneId, jobId, target, ownerUuid, stage);
            } else {
                handle.retarget(target, stage);
            }
            trackedSet.add(handle.entityUuid());
        }

        return alive.size();
    }

    /**
     * Immediately discards every builder bound to {@code terminalJobId}, or reassigns up to
     * {@code Config.getMaxVisibleBuilders()} if another active job in the same {@code zoneId} is provided.
     */
    public static int releaseOrReassignJobBuilders(
            BuilderWorld world,
            @Nullable UUID zoneId,
            UUID terminalJobId,
            @Nullable UUID nextActiveJobId,
            @Nullable BlockPos nextTargetPos,
            BuilderWorkStage nextStage
    ) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(terminalJobId, "terminalJobId");

        List<BuilderHandle> bound = world.findAliveBuildersForJob(terminalJobId);
        if (bound.isEmpty()) {
            return 0;
        }

        int cap = Math.max(1, Config.getMaxVisibleBuilders());
        int zoneAliveAlreadyOnNext = 0;
        if (zoneId != null && nextActiveJobId != null) {
            Set<UUID> trackedSet = TRACKED_BUILDERS_BY_ZONE.getOrDefault(zoneId, Set.of());
            for (BuilderHandle existing : world.findAliveBuildersForZone(zoneId, null, trackedSet)) {
                if (existing.isAlive() && nextActiveJobId.equals(existing.jobId())) {
                    zoneAliveAlreadyOnNext++;
                }
            }
        }

        int affected = 0;
        for (BuilderHandle handle : bound) {
            if (!handle.isAlive()) {
                continue;
            }
            if (zoneId != null
                    && nextActiveJobId != null
                    && nextTargetPos != null
                    && zoneAliveAlreadyOnNext < cap) {
                handle.assignToJob(zoneId, nextActiveJobId, nextTargetPos, null, nextStage);
                trackBuilder(zoneId, handle.entityUuid());
                zoneAliveAlreadyOnNext++;
            } else {
                untrackBuilder(zoneId != null ? zoneId : handle.zoneId(), handle.entityUuid());
                handle.discard();
            }
            affected++;
        }
        return affected;
    }

    /**
     * Unconditionally discards every alive builder associated with {@code zoneId} and clears tracking.
     */
    public static int discardAllBuildersForZone(
            BuilderWorld world,
            UUID zoneId,
            @Nullable BoundingBox zoneBounds
    ) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(zoneId, "zoneId");
        Set<UUID> tracked = TRACKED_BUILDERS_BY_ZONE.remove(zoneId);
        List<BuilderHandle> alive = world.findAliveBuildersForZone(zoneId, zoneBounds, tracked == null ? Set.of() : tracked);
        int discarded = 0;
        for (BuilderHandle handle : alive) {
            if (handle.isAlive()) {
                handle.discard();
                discarded++;
            }
        }
        return discarded;
    }

    @SubscribeEvent
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof BuilderNpcEntity builder) {
            builder.markNeedsImmediateValidation();
        }
    }

    /**
     * Validates whether {@code builder}'s assigned {@code zoneId} and {@code jobId} are actively
     * running right now. Used by {@link BuilderNpcEntity#tick()} every 20 ticks and on chunk load.
     */
    public static boolean isBuilderJobActive(ServerLevel level, BuilderNpcEntity builder) {
        if (level == null || builder == null) {
            return false;
        }
        UUID jobId = builder.getAssignedJobId();
        UUID zoneId = builder.getSettlementId();
        if (jobId == null) {
            return false;
        }

        if (builder.isVirtualManaged()) {
            if (zoneId == null) {
                return false;
            }
            return ZoneBuildJobEngine.isJobActivelyRunning(zoneId, jobId)
                    || CityBuildQueueManager.isJobActivelyRunning(zoneId, jobId);
        }

        if (zoneId != null
                && (ZoneBuildJobEngine.isJobActivelyRunning(zoneId, jobId)
                || CityBuildQueueManager.isJobActivelyRunning(zoneId, jobId))) {
            return true;
        }

        BlockPos controllerPos = builder.getAssignedControllerPos();
        if (controllerPos != null
                && level.isLoaded(controllerPos)
                && level.getBlockEntity(controllerPos) instanceof ConstructionControllerBlockEntity ctrl) {
            if (!jobId.equals(ctrl.getJobId())) {
                return false;
            }
            ControllerState state = ctrl.getState();
            if (state != ControllerState.SITE_PREP
                    && state != ControllerState.BUILDING
                    && state != ControllerState.DECONSTRUCTING) {
                return false;
            }
            if (zoneId != null && level.getServer() != null) {
                boolean hasZone = CharterZoneSavedData.get(level.getServer()).getById(zoneId).isPresent()
                        || CharterSavedData.get(level.getServer()).getById(zoneId).isPresent();
                if (!hasZone) {
                    return false;
                }
            }
            return true;
        }

        return false;
    }

    /**
     * Deterministic watchdog evaluation helper for offline unit verification and shared cleanup logic.
     */
    public static boolean evaluateWatchdogAndDiscardIfOrphaned(
            BuilderHandle handle,
            boolean zoneValid,
            boolean jobActivelyRunning
    ) {
        Objects.requireNonNull(handle, "handle");
        if (!handle.isAlive()) {
            untrackBuilder(handle.zoneId(), handle.entityUuid());
            return true;
        }
        if (handle.zoneId() == null || handle.jobId() == null || !zoneValid || !jobActivelyRunning) {
            untrackBuilder(handle.zoneId(), handle.entityUuid());
            handle.discard();
            return true;
        }
        return false;
    }
}
