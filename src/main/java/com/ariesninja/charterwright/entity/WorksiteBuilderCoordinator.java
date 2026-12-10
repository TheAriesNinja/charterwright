package com.ariesninja.charterwright.entity;

import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity;
import com.ariesninja.charterwright.registry.CWEntities;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Coordinates assigning, reusing, auto-spawning, and releasing {@link BuilderNpcEntity}
 * instances for active Construction Controller worksites without spawning duplicates.
 */
public final class WorksiteBuilderCoordinator {

    public static final double IDLE_REUSE_RADIUS = 48.0D;
    public static final double IDLE_REUSE_RADIUS_SQ = IDLE_REUSE_RADIUS * IDLE_REUSE_RADIUS;

    public interface BuilderHandle {
        boolean isAssignedTo(UUID jobId);

        boolean isIdleAndUnassigned();

        Vec3 position();

        void assignToWorksite(UUID jobId, BlockPos controllerPos, @Nullable UUID ownerUuid, @Nullable UUID settlementId);

        void clearWorksiteAssignment();

        void dismiss();
    }

    public interface CoordinatorWorld<T extends BuilderHandle> {
        List<T> findRelevantBuilders(UUID jobId, BlockPos controllerPos, double idleRadius);

        Optional<BlockPos> findSafeSpawnPos(BlockPos controllerPos);

        @Nullable
        T spawnBuilderAt(BlockPos spawnPos);

        default int countActiveBuildersForSettlement(UUID settlementId) {
            return 0;
        }
    }

    private record LiveBuilderHandle(BuilderNpcEntity entity) implements BuilderHandle {
        @Override
        public boolean isAssignedTo(UUID jobId) {
            return entity.isAssignedTo(jobId);
        }

        @Override
        public boolean isIdleAndUnassigned() {
            return entity.isAlive()
                    && entity.getBuilderState() == BuilderState.IDLE
                    && entity.getAssignedJobId() == null;
        }

        @Override
        public Vec3 position() {
            return entity.position();
        }

        @Override
        public void assignToWorksite(
                UUID jobId,
                BlockPos controllerPos,
                @Nullable UUID ownerUuid,
                @Nullable UUID settlementId
        ) {
            entity.assignToWorksite(jobId, controllerPos, ownerUuid, settlementId);
        }

        @Override
        public void clearWorksiteAssignment() {
            entity.clearWorksiteAssignment();
        }

        @Override
        public void dismiss() {
            entity.discard();
        }
    }

    private WorksiteBuilderCoordinator() {
    }

    /**
     * Ensures at most one builder is assigned to {@code controller}'s active job, reusing nearby
     * idle builders within 48 blocks before optionally auto-spawning a new {@link BuilderNpcEntity}.
     */
    public static Optional<BuilderNpcEntity> ensureBuilderAssigned(
            ServerLevel level,
            ConstructionControllerBlockEntity controller
    ) {
        if (level == null || controller == null) {
            return Optional.empty();
        }
        UUID jobId = controller.getJobId();
        BlockPos controllerPos = controller.getBlockPos();
        if (jobId == null || controllerPos == null) {
            return Optional.empty();
        }

        CoordinatorWorld<LiveBuilderHandle> worldAdapter = new CoordinatorWorld<>() {
            @Override
            public List<LiveBuilderHandle> findRelevantBuilders(UUID id, BlockPos pos, double idleRadius) {
                double radiusSq = idleRadius * idleRadius;
                List<? extends BuilderNpcEntity> entities = level.getEntities(
                        CWEntities.BUILDER_NPC.get(),
                        entity -> entity.isAlive()
                                && (entity.isAssignedTo(id) || entity.blockPosition().distSqr(pos) <= radiusSq)
                );
                return entities.stream().map(LiveBuilderHandle::new).toList();
            }

            @Override
            public Optional<BlockPos> findSafeSpawnPos(BlockPos pos) {
                return BuilderNpcEntity.findSafePerimeterStandPos(BuilderNpcEntity.BlockGridView.fromLevel(level), pos);
            }

            @Override
            @Nullable
            public LiveBuilderHandle spawnBuilderAt(BlockPos spawnPos) {
                BuilderNpcEntity spawned = CWEntities.BUILDER_NPC.get().create(level);
                if (spawned == null) {
                    return null;
                }
                spawned.moveTo(spawnPos.getX() + 0.5D, spawnPos.getY(), spawnPos.getZ() + 0.5D, 0.0F, 0.0F);
                level.addFreshEntity(spawned);
                return new LiveBuilderHandle(spawned);
            }

            @Override
            public int countActiveBuildersForSettlement(UUID settlementId) {
                if (settlementId == null) {
                    return 0;
                }
                return level.getEntities(
                        CWEntities.BUILDER_NPC.get(),
                        entity -> entity.isAlive()
                                && (settlementId.equals(entity.getSettlementId())
                                || settlementId.equals(entity.getAssignedJobId()))
                ).size();
            }
        };

        int maxConcurrentBuilders = resolveMaxConcurrentBuilders(level, controller.getSettlementId());
        Optional<LiveBuilderHandle> assigned = ensureBuilderAssigned(
                worldAdapter,
                jobId,
                controllerPos,
                controller.getOwnerUuid(),
                controller.getSettlementId(),
                Config.isBuilderAutoSpawnEnabled(),
                maxConcurrentBuilders
        );
        assigned.ifPresent(h -> {
            if (controller.getSettlementId() != null) {
                BuilderNpcManager.trackBuilder(controller.getSettlementId(), h.entity().getUUID());
            }
        });
        return assigned.map(LiveBuilderHandle::entity);
    }

    private static int resolveMaxConcurrentBuilders(ServerLevel level, @Nullable UUID settlementId) {
        int visibleCap = Config.getMaxVisibleBuilders();
        if (settlementId == null || level.getServer() == null) {
            return visibleCap;
        }
        Optional<SettlementRecord> settlement = CharterSavedData.get(level.getServer()).getById(settlementId);
        return settlement.map(record -> Math.min(record.tier().configuredMaxConcurrentBuilders(), visibleCap))
                .orElse(visibleCap);
    }

    public static <T extends BuilderHandle> Optional<T> ensureBuilderAssigned(
            CoordinatorWorld<T> world,
            UUID jobId,
            BlockPos controllerPos,
            @Nullable UUID ownerUuid,
            @Nullable UUID settlementId,
            boolean autoSpawn
    ) {
        return ensureBuilderAssigned(world, jobId, controllerPos, ownerUuid, settlementId, autoSpawn, Integer.MAX_VALUE);
    }

    public static <T extends BuilderHandle> Optional<T> ensureBuilderAssigned(
            CoordinatorWorld<T> world,
            UUID jobId,
            BlockPos controllerPos,
            @Nullable UUID ownerUuid,
            @Nullable UUID settlementId,
            boolean autoSpawn,
            int maxConcurrentBuildersForSettlement
    ) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(jobId, "jobId");
        Objects.requireNonNull(controllerPos, "controllerPos");

        List<T> relevant = world.findRelevantBuilders(jobId, controllerPos, IDLE_REUSE_RADIUS);
        for (T candidate : relevant) {
            if (candidate.isAssignedTo(jobId)) {
                return Optional.of(candidate);
            }
        }

        if (settlementId != null
                && maxConcurrentBuildersForSettlement > 0
                && maxConcurrentBuildersForSettlement < Integer.MAX_VALUE
                && world.countActiveBuildersForSettlement(settlementId) >= maxConcurrentBuildersForSettlement) {
            return Optional.empty();
        }

        Vec3 siteCenter = Vec3.atCenterOf(controllerPos);
        T nearestIdle = null;
        double bestDistSq = Double.MAX_VALUE;
        for (T candidate : relevant) {
            if (!candidate.isIdleAndUnassigned()) {
                continue;
            }
            double distSq = candidate.position().distanceToSqr(siteCenter);
            if (distSq <= IDLE_REUSE_RADIUS_SQ && distSq < bestDistSq) {
                bestDistSq = distSq;
                nearestIdle = candidate;
            }
        }

        if (nearestIdle != null) {
            nearestIdle.assignToWorksite(jobId, controllerPos, ownerUuid, settlementId);
            return Optional.of(nearestIdle);
        }

        if (!autoSpawn) {
            return Optional.empty();
        }

        BlockPos spawnPos = world.findSafeSpawnPos(controllerPos).orElse(controllerPos.above());
        T spawned = world.spawnBuilderAt(spawnPos);
        if (spawned == null) {
            return Optional.empty();
        }
        spawned.assignToWorksite(jobId, controllerPos, ownerUuid, settlementId);
        return Optional.of(spawned);
    }

    public static void releaseBuildersForJob(ServerLevel level, @Nullable UUID jobId, boolean dismiss) {
        if (level == null || jobId == null) {
            return;
        }
        List<? extends BuilderNpcEntity> assigned = level.getEntities(
                CWEntities.BUILDER_NPC.get(),
                entity -> entity.isAlive() && entity.isAssignedTo(jobId)
        );
        for (BuilderNpcEntity builder : assigned) {
            BuilderNpcManager.untrackBuilder(builder.getSettlementId(), builder.getUUID());
            builder.clearWorksiteAssignment();
            if (dismiss) {
                builder.discard();
            }
        }
    }

    public static <T extends BuilderHandle> int releaseBuildersForJob(
            Collection<T> builders,
            @Nullable UUID jobId,
            boolean dismiss
    ) {
        if (builders == null || jobId == null) {
            return 0;
        }
        int released = 0;
        for (T builder : builders) {
            if (builder != null && builder.isAssignedTo(jobId)) {
                builder.clearWorksiteAssignment();
                if (dismiss) {
                    builder.dismiss();
                }
                released++;
            }
        }
        return released;
    }
}
