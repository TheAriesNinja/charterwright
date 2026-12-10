package com.ariesninja.charterwright.engine;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.TemplateRegistry.PlacedBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Snapshot-isolated two-pass build queue executing {@link JobSnapshot} records under a per-tick block budget
 * while coordinating spatial bounds with {@link ActiveReservationTracker}.
 */
@EventBusSubscriber(modid = Charterwright.MODID)
public final class BuildQueueManager {

    public static final int DEFAULT_BLOCKS_PER_TICK = 32;
    public static final int DEFAULT_MAX_CONCURRENT_JOBS = 16;
    public static final UUID SYSTEM_OWNER_ID = new UUID(0L, 0L);

    public interface TickWorld {
        boolean isLoaded(BlockPos pos);

        void applyApprovedClearing(List<BlockPos> clearablePositions);

        void setBlock(BlockPos pos, BlockState state);

        static TickWorld fromServerLevel(ServerLevel level) {
            return new TickWorld() {
                @Override
                public boolean isLoaded(BlockPos pos) {
                    return level.isLoaded(pos);
                }

                @Override
                public void applyApprovedClearing(List<BlockPos> clearablePositions) {
                    StructuralSanitizer.applyApprovedClearing(level, clearablePositions);
                }

                @Override
                public void setBlock(BlockPos pos, BlockState state) {
                    level.setBlock(pos, state, Block.UPDATE_ALL);
                }
            };
        }
    }

    @FunctionalInterface
    public interface TickWorldProvider {
        @Nullable
        TickWorld getWorld(ResourceKey<Level> dimension);
    }

    public static final class ActiveBuildJob {
        public final JobSnapshot snapshot;
        public final UUID jobId;
        public final ResourceKey<Level> dimension;
        public final BlockPos origin;
        public final int totalBlocks;

        private int primaryIndex = 0;
        private int secondaryIndex = 0;
        private boolean clearingApplied = false;
        private JobLifecycle state = JobLifecycle.PENDING;
        @Nullable
        private String failureReason;

        public ActiveBuildJob(JobSnapshot snapshot) {
            this.snapshot = Objects.requireNonNull(snapshot, "snapshot");
            this.jobId = snapshot.jobId();
            this.dimension = snapshot.dimension();
            this.origin = snapshot.worldOrigin();
            this.totalBlocks = snapshot.totalBlocks();
        }

        public JobSnapshot snapshot() {
            return snapshot;
        }

        public JobLifecycle state() {
            return state;
        }

        public int primaryIndex() {
            return primaryIndex;
        }

        public int secondaryIndex() {
            return secondaryIndex;
        }

        public boolean clearingApplied() {
            return clearingApplied;
        }

        public int placedCount() {
            return primaryIndex + secondaryIndex;
        }

        public int remainingCount() {
            return totalBlocks - placedCount();
        }

        public boolean isComplete() {
            return primaryIndex >= snapshot.primaryPassBlocks().size()
                    && secondaryIndex >= snapshot.secondaryPassBlocks().size();
        }

        @Nullable
        public String failureReason() {
            return failureReason;
        }
    }

    private static final Object QUEUE_LOCK = new Object();
    private static final Deque<ActiveBuildJob> QUEUE = new ArrayDeque<>();
    private static volatile int blocksPerTick = DEFAULT_BLOCKS_PER_TICK;
    private static volatile int maxConcurrentJobs = DEFAULT_MAX_CONCURRENT_JOBS;

    private BuildQueueManager() {}

    /**
     * Enqueues a sanitized blueprint build under the system owner ID.
     */
    public static ActiveBuildJob enqueue(
            ServerLevel level,
            BlockPos origin,
            BlueprintDefinition blueprint,
            StructuralSanitizer.SanitizationResult sanitized
    ) {
        return enqueue(level, SYSTEM_OWNER_ID, Optional.empty(), origin, blueprint, sanitized, JobType.BUILD);
    }

    /**
     * Creates an immutable {@link JobSnapshot}, reserves its bounding box, and enqueues it for execution.
     */
    public static ActiveBuildJob enqueue(
            ServerLevel level,
            UUID ownerId,
            Optional<UUID> settlementId,
            BlockPos worldOrigin,
            BlueprintDefinition blueprint,
            StructuralSanitizer.SanitizationResult sanitized,
            JobType jobType
    ) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(settlementId, "settlementId");
        Objects.requireNonNull(worldOrigin, "worldOrigin");
        Objects.requireNonNull(blueprint, "blueprint");
        Objects.requireNonNull(sanitized, "sanitized");
        Objects.requireNonNull(jobType, "jobType");

        if (!sanitized.valid()) {
            throw new IllegalArgumentException("Cannot enqueue rejected sanitization result: " + sanitized.reason());
        }

        BoundingBox bounds = sanitized.boundingBox() != null
                ? sanitized.boundingBox()
                : StructuralSanitizer.computeBoundingBox(worldOrigin, blueprint);
        PlacementSorter.SortedPasses passes = PlacementSorter.partition(sanitized.safeBlocks());

        JobSnapshot snapshot = new JobSnapshot(
                UUID.randomUUID(),
                ownerId,
                settlementId,
                blueprint.id(),
                level.dimension(),
                worldOrigin,
                bounds,
                jobType,
                sanitized.clearablePositions(),
                passes.primaryPass(),
                passes.secondaryPass()
        );
        return enqueue(snapshot);
    }

    /**
     * Reserves the snapshot's bounding box in {@link ActiveReservationTracker} and adds the job to the queue.
     */
    public static ActiveBuildJob enqueue(JobSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        synchronized (QUEUE_LOCK) {
            boolean reserved = ActiveReservationTracker.reserve(snapshot.dimension(), snapshot.jobId(), snapshot.bounds());
            if (!reserved) {
                throw new IllegalStateException(
                        "Unable to reserve bounding box for job " + snapshot.jobId() + " in " + snapshot.dimension().location());
            }
            ActiveBuildJob job = new ActiveBuildJob(snapshot);
            QUEUE.addLast(job);
            return job;
        }
    }

    public static int pendingJobCount() {
        synchronized (QUEUE_LOCK) {
            return QUEUE.size();
        }
    }

    public static List<ActiveBuildJob> activeJobs() {
        synchronized (QUEUE_LOCK) {
            return List.copyOf(QUEUE);
        }
    }

    /**
     * Cancels a specific queued/active job and releases its spatial reservation.
     */
    public static boolean cancelJob(@Nullable UUID jobId) {
        if (jobId == null) {
            return false;
        }
        synchronized (QUEUE_LOCK) {
            Iterator<ActiveBuildJob> iterator = QUEUE.iterator();
            while (iterator.hasNext()) {
                ActiveBuildJob job = iterator.next();
                if (job.jobId.equals(jobId)) {
                    job.state = JobLifecycle.CANCELLED;
                    ActiveReservationTracker.release(job.dimension, job.jobId);
                    iterator.remove();
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * Cancels all queued/active jobs and releases all spatial reservations.
     */
    public static int clearQueue() {
        synchronized (QUEUE_LOCK) {
            int count = QUEUE.size();
            for (ActiveBuildJob job : QUEUE) {
                job.state = JobLifecycle.CANCELLED;
                ActiveReservationTracker.release(job.dimension, job.jobId);
            }
            QUEUE.clear();
            ActiveReservationTracker.clearAll();
            return count;
        }
    }

    public static int getBlocksPerTick() {
        return Math.max(1, blocksPerTick);
    }

    public static void setBlocksPerTick(int budget) {
        blocksPerTick = Math.max(1, Math.min(256, budget));
    }

    public static int getMaxConcurrentJobs() {
        return Math.max(1, maxConcurrentJobs);
    }

    public static void setMaxConcurrentJobs(int limit) {
        maxConcurrentJobs = Math.max(1, Math.min(128, limit));
    }

    @SubscribeEvent
    public static void onServerTickPost(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        int effectiveBudget = Config.isAutoBuildThrottlingEnabled()
                ? ServerHealthMonitor.getEffectiveBlocksPerTick()
                : blocksPerTick;
        tick(dimension -> {
            ServerLevel level = server.getLevel(dimension);
            return level == null ? null : TickWorld.fromServerLevel(level);
        }, effectiveBudget);
    }

    public static void tick(@Nullable TickWorldProvider worldProvider) {
        tick(worldProvider, blocksPerTick);
    }

    public static void tick(@Nullable TickWorldProvider worldProvider, int budgetPerTick) {
        if (worldProvider == null) {
            return;
        }
        synchronized (QUEUE_LOCK) {
            if (QUEUE.isEmpty()) {
                return;
            }

            int budgetRemaining = Math.max(1, budgetPerTick);
            int jobsAllowed = Math.max(1, maxConcurrentJobs);
            int jobsProcessed = 0;
            Iterator<ActiveBuildJob> iterator = QUEUE.iterator();

            while (iterator.hasNext() && budgetRemaining > 0 && jobsProcessed < jobsAllowed) {
                ActiveBuildJob job = iterator.next();
                jobsProcessed++;
                try {
                    TickWorld world = worldProvider.getWorld(job.dimension);
                    if (world == null) {
                        failJob(job, iterator, "Target dimension unavailable: " + job.dimension.location());
                        continue;
                    }

                    if (job.state == JobLifecycle.PENDING) {
                        job.state = JobLifecycle.RUNNING;
                    } else if (job.state == JobLifecycle.PAUSED) {
                        if (!isNextStepLoaded(world, job)) {
                            continue;
                        }
                        job.state = JobLifecycle.RUNNING;
                    } else if (job.state != JobLifecycle.RUNNING) {
                        ActiveReservationTracker.release(job.dimension, job.jobId);
                        iterator.remove();
                        continue;
                    }

                    // First-tick approved clutter clearing
                    if (!job.clearingApplied) {
                        if (!areAllPositionsLoaded(world, job.snapshot.clearablePositions())) {
                            job.state = JobLifecycle.PAUSED;
                            continue;
                        }
                        if (!job.snapshot.clearablePositions().isEmpty()) {
                            world.applyApprovedClearing(job.snapshot.clearablePositions());
                        }
                        job.clearingApplied = true;
                    }

                    // Pass 1: Structural blocks
                    List<PlacedBlock> primary = job.snapshot.primaryPassBlocks();
                    boolean pausedOnUnloadedChunk = false;
                    while (budgetRemaining > 0 && job.primaryIndex < primary.size()) {
                        PlacedBlock next = primary.get(job.primaryIndex);
                        BlockPos worldPos = job.origin.offset(next.relativePos());
                        if (!world.isLoaded(worldPos)) {
                            job.state = JobLifecycle.PAUSED;
                            pausedOnUnloadedChunk = true;
                            break;
                        }
                        world.setBlock(worldPos, next.state());
                        job.primaryIndex++;
                        budgetRemaining--;
                    }
                    if (pausedOnUnloadedChunk) {
                        continue;
                    }

                    // Pass 2: Attached & multipart blocks (only after Pass 1 finishes)
                    List<PlacedBlock> secondary = job.snapshot.secondaryPassBlocks();
                    while (budgetRemaining > 0 && job.primaryIndex >= primary.size() && job.secondaryIndex < secondary.size()) {
                        PlacedBlock next = secondary.get(job.secondaryIndex);
                        BlockPos worldPos = job.origin.offset(next.relativePos());
                        if (!world.isLoaded(worldPos)) {
                            job.state = JobLifecycle.PAUSED;
                            pausedOnUnloadedChunk = true;
                            break;
                        }
                        world.setBlock(worldPos, next.state());
                        job.secondaryIndex++;
                        budgetRemaining--;
                    }
                    if (pausedOnUnloadedChunk) {
                        continue;
                    }

                    if (job.isComplete()) {
                        job.state = JobLifecycle.COMPLETED;
                        ActiveReservationTracker.release(job.dimension, job.jobId);
                        iterator.remove();
                    }
                } catch (RuntimeException ex) {
                    failJob(job, iterator, ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName());
                    Charterwright.LOGGER.warn("Build job '{}' failed during execution: {}", job.jobId, job.failureReason, ex);
                }
            }
        }
    }

    private static void failJob(ActiveBuildJob job, Iterator<ActiveBuildJob> iterator, String reason) {
        job.state = JobLifecycle.FAILED;
        job.failureReason = reason;
        ActiveReservationTracker.release(job.dimension, job.jobId);
        iterator.remove();
    }

    private static boolean areAllPositionsLoaded(TickWorld world, List<BlockPos> positions) {
        for (BlockPos pos : positions) {
            if (!world.isLoaded(pos)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isNextStepLoaded(TickWorld world, ActiveBuildJob job) {
        if (!job.clearingApplied) {
            return areAllPositionsLoaded(world, job.snapshot.clearablePositions());
        }
        List<PlacedBlock> primary = job.snapshot.primaryPassBlocks();
        if (job.primaryIndex < primary.size()) {
            return world.isLoaded(job.origin.offset(primary.get(job.primaryIndex).relativePos()));
        }
        List<PlacedBlock> secondary = job.snapshot.secondaryPassBlocks();
        if (job.secondaryIndex < secondary.size()) {
            return world.isLoaded(job.origin.offset(secondary.get(job.secondaryIndex).relativePos()));
        }
        return true;
    }
}
