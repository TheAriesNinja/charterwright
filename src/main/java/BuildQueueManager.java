package com.ariesninja.charterwright.engine;

import com.ariesninja.charterwright.api.TemplateRegistry.PlacedBlock;
import com.ariesninja.charterwright.api.TemplateRegistry.StructureTemplate;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.UUID;

@EventBusSubscriber(modid = "charterwright")
public final class BuildQueueManager {

    public static final int DEFAULT_BLOCKS_PER_TICK = 32;

    public static final class ActiveBuildJob {
        public final UUID jobId;
        public final ResourceKey<Level> dimension;
        public final BlockPos origin;
        public final StructureTemplate template;
        public final Deque<PlacedBlock> remainingBlocks;
        public final int totalBlocks;

        public ActiveBuildJob(UUID jobId, ResourceKey<Level> dimension, BlockPos origin,
                              StructureTemplate template, Deque<PlacedBlock> remainingBlocks) {
            this.jobId = jobId;
            this.dimension = dimension;
            this.origin = origin.immutable();
            this.template = template;
            this.remainingBlocks = remainingBlocks;
            this.totalBlocks = remainingBlocks.size();
        }

        public int placedCount() {
            return totalBlocks - remainingBlocks.size();
        }
    }

    private static final Deque<ActiveBuildJob> QUEUE = new ArrayDeque<>();
    private static int blocksPerTick = DEFAULT_BLOCKS_PER_TICK;

    private BuildQueueManager() {}

    public static ActiveBuildJob enqueue(ServerLevel level, BlockPos origin, StructureTemplate template,
                                         StructuralSanitizer.SanitizationResult sanitized) {
        ActiveBuildJob job = new ActiveBuildJob(
                UUID.randomUUID(),
                level.dimension(),
                origin,
                template,
                new ArrayDeque<>(sanitized.safeBlocks())
        );
        QUEUE.addLast(job);
        return job;
    }

    public static int pendingJobCount() {
        return QUEUE.size();
    }

    public static int clearQueue() {
        int count = QUEUE.size();
        QUEUE.clear();
        return count;
    }

    public static int getBlocksPerTick() {
        return blocksPerTick;
    }

    public static void setBlocksPerTick(int budget) {
        blocksPerTick = Math.max(1, Math.min(256, budget));
    }

    @SubscribeEvent
    public static void onServerTickPost(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (QUEUE.isEmpty()) {
            return;
        }

        int budgetRemaining = blocksPerTick;
        Iterator<ActiveBuildJob> iterator = QUEUE.iterator();

        while (iterator.hasNext() && budgetRemaining > 0) {
            ActiveBuildJob job = iterator.next();
            ServerLevel targetLevel = server.getLevel(job.dimension);
            if (targetLevel == null) {
                iterator.remove();
                continue;
            }

            while (budgetRemaining > 0 && !job.remainingBlocks.isEmpty()) {
                PlacedBlock next = job.remainingBlocks.pollFirst();
                BlockPos worldPos = job.origin.offset(next.relativePos());
                if (targetLevel.isLoaded(worldPos)) {
                    targetLevel.setBlock(worldPos, next.state(), Block.UPDATE_ALL);
                    budgetRemaining--;
                }
            }

            if (job.remainingBlocks.isEmpty()) {
                iterator.remove();
            }
        }
    }
}