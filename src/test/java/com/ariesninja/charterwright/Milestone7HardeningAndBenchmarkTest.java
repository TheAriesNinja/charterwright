package com.ariesninja.charterwright;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.FoundationMode;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TemplateRegistry.PlacedBlock;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity;
import com.ariesninja.charterwright.block.ControllerState;
import com.ariesninja.charterwright.blueprint.MirrorMode;
import com.ariesninja.charterwright.economy.ConstructionSavedData;
import com.ariesninja.charterwright.engine.ActiveReservationTracker;
import com.ariesninja.charterwright.engine.BuildQueueManager;
import com.ariesninja.charterwright.engine.JobLifecycle;
import com.ariesninja.charterwright.engine.JobSnapshot;
import com.ariesninja.charterwright.engine.JobType;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.TorchBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class Milestone7HardeningAndBenchmarkTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    @AfterEach
    void resetState() {
        BuildQueueManager.clearQueue();
        BuildQueueManager.setBlocksPerTick(BuildQueueManager.DEFAULT_BLOCKS_PER_TICK);
        BuildQueueManager.setMaxConcurrentJobs(BuildQueueManager.DEFAULT_MAX_CONCURRENT_JOBS);
        ActiveReservationTracker.clearAll();
        TemplateRegistry.registerDefaults();
    }

    @Test
    void multiWorksiteThroughputBenchmarkCompletesTwelveJobsOverThreeThousandBlocksInOrder() {
        final int jobCount = 12;
        final int primaryPerJob = 240;
        final int secondaryPerJob = 20;
        final int totalExpectedBlocks = jobCount * (primaryPerJob + secondaryPerJob); // 3,120 blocks

        List<PlacedBlock> primaryTemplate = new ArrayList<>(primaryPerJob);
        for (int i = 0; i < primaryPerJob; i++) {
            primaryTemplate.add(new PlacedBlock(new BlockPos(i % 10, i / 100, (i / 10) % 10), Blocks.COBBLESTONE.defaultBlockState()));
        }
        List<PlacedBlock> secondaryTemplate = new ArrayList<>(secondaryPerJob);
        for (int i = 0; i < secondaryPerJob; i++) {
            secondaryTemplate.add(new PlacedBlock(new BlockPos(i % 10, 4, (i / 10) % 2), Blocks.TORCH.defaultBlockState()));
        }

        UUID owner = UUID.randomUUID();
        ResourceLocation tplId = ResourceLocation.fromNamespaceAndPath("charterwright", "bench_structure");
        List<BuildQueueManager.ActiveBuildJob> jobs = new ArrayList<>(jobCount);
        Map<BlockPos, BlockState> placedBlocks = new HashMap<>(totalExpectedBlocks);
        List<BlockPos> placementSequence = new ArrayList<>(totalExpectedBlocks);

        for (int j = 0; j < jobCount; j++) {
            BlockPos origin = new BlockPos(j * 32, 64, 0);
            BoundingBox bounds = new BoundingBox(origin.getX(), 64, 0, origin.getX() + 12, 70, 12);
            JobSnapshot snapshot = new JobSnapshot(
                    UUID.randomUUID(),
                    owner,
                    Optional.empty(),
                    tplId,
                    Level.OVERWORLD,
                    origin,
                    bounds,
                    JobType.BUILD,
                    List.of(),
                    primaryTemplate,
                    secondaryTemplate
            );
            jobs.add(BuildQueueManager.enqueue(snapshot));
        }

        assertEquals(jobCount, BuildQueueManager.pendingJobCount());
        assertEquals(jobCount, ActiveReservationTracker.count());

        BuildQueueManager.TickWorld benchWorld = new BuildQueueManager.TickWorld() {
            @Override
            public boolean isLoaded(BlockPos pos) {
                return true;
            }

            @Override
            public void applyApprovedClearing(List<BlockPos> clearablePositions) {
            }

            @Override
            public void setBlock(BlockPos pos, BlockState state) {
                BlockPos imm = pos.immutable();
                placedBlocks.put(imm, state);
                placementSequence.add(imm);
            }
        };

        BuildQueueManager.setBlocksPerTick(64);
        long startNanos = System.nanoTime();
        int ticks = 0;
        while (BuildQueueManager.pendingJobCount() > 0 && ticks < 500) {
            BuildQueueManager.tick(dim -> dim.equals(Level.OVERWORLD) ? benchWorld : null);
            ticks++;
        }
        long elapsedMillis = (System.nanoTime() - startNanos) / 1_000_000L;

        assertEquals(0, BuildQueueManager.pendingJobCount(), "All 12 jobs should finish draining");
        assertEquals(0, ActiveReservationTracker.count(), "All spatial reservations must be released");
        assertEquals(totalExpectedBlocks, placementSequence.size());
        assertTrue(elapsedMillis < 1000L,
                "3,120-block multi-worksite execution exceeded CI latency bound: " + elapsedMillis + " ms");

        for (BuildQueueManager.ActiveBuildJob job : jobs) {
            assertEquals(JobLifecycle.COMPLETED, job.state());
            assertTrue(job.isComplete());

            // Verify every job placed all Pass 1 structural blocks before any Pass 2 torch
            int minTorchIndex = Integer.MAX_VALUE;
            int maxCobbleIndex = -1;
            int baseX = job.origin.getX();
            for (int idx = 0; idx < placementSequence.size(); idx++) {
                BlockPos p = placementSequence.get(idx);
                if (p.getX() >= baseX && p.getX() < baseX + 16) {
                    BlockState state = placedBlocks.get(p);
                    if (state.getBlock() instanceof TorchBlock) {
                        minTorchIndex = Math.min(minTorchIndex, idx);
                    } else {
                        maxCobbleIndex = Math.max(maxCobbleIndex, idx);
                    }
                }
            }
            assertTrue(maxCobbleIndex < minTorchIndex,
                    "Pass 1 structural blocks must finish before Pass 2 torches for job at X=" + baseX);
        }
    }

    @Test
    void crossDimensionIsolationKeepsOverworldNetherAndEndClaimsAndLocksSeparate() {
        UUID jobOverworld = UUID.randomUUID();
        UUID jobNether = UUID.randomUUID();
        UUID jobEnd = UUID.randomUUID();
        BoundingBox sharedBox = new BoundingBox(0, 64, 0, 10, 74, 10);

        assertTrue(ActiveReservationTracker.reserve(Level.OVERWORLD, jobOverworld, sharedBox));
        assertTrue(ActiveReservationTracker.reserve(Level.NETHER, jobNether, sharedBox));
        assertTrue(ActiveReservationTracker.reserve(Level.END, jobEnd, sharedBox));
        assertEquals(3, ActiveReservationTracker.count());
        assertEquals(1, ActiveReservationTracker.countInDimension(Level.OVERWORLD));
        assertEquals(1, ActiveReservationTracker.countInDimension(Level.NETHER));
        assertEquals(1, ActiveReservationTracker.countInDimension(Level.END));

        ActiveReservationTracker.release(Level.OVERWORLD, jobOverworld);
        assertFalse(ActiveReservationTracker.isOverlapping(Level.OVERWORLD, sharedBox));
        assertTrue(ActiveReservationTracker.isOverlapping(Level.NETHER, sharedBox));
        assertTrue(ActiveReservationTracker.isOverlapping(Level.END, sharedBox));
        ActiveReservationTracker.clearAll();

        // SettlementManager & StructuralSanitizer enforce territory per-dimension
        CharterSavedData settlements = new CharterSavedData();
        UUID ownerOverworld = UUID.randomUUID();
        UUID ownerNether = UUID.randomUUID();
        BlockPos claimPos = new BlockPos(0, 64, 0);

        assertTrue(SettlementManager.foundSettlement(
                settlements, "SurfaceHold", ownerOverworld, Level.OVERWORLD, claimPos).success());
        assertTrue(SettlementManager.foundSettlement(
                settlements, "BastionCamp", ownerNether, Level.NETHER, claimPos).success());

        BlueprintDefinition hut = boxBlueprint("dim_hut", 1, 1, 1);
        StructuralSanitizer.WorldView overworldView = boundedWorld(Level.OVERWORLD, -64, 320);
        StructuralSanitizer.WorldView netherView = boundedWorld(Level.NETHER, 0, 128);
        StructuralSanitizer.WorldView endView = boundedWorld(Level.END, 0, 256);

        // Overworld owner allowed in Overworld, rejected in Nether; Nether owner allowed in Nether, rejected in Overworld; End remains unclaimed
        assertTrue(StructuralSanitizer.sanitize(
                overworldView, claimPos, hut, TerrainPolicy.STRICT_AIR_ONLY, ownerOverworld, settlements).valid());
        assertFalse(StructuralSanitizer.sanitize(
                netherView, claimPos, hut, TerrainPolicy.STRICT_AIR_ONLY, ownerOverworld, settlements).valid());
        assertTrue(StructuralSanitizer.sanitize(
                netherView, claimPos, hut, TerrainPolicy.STRICT_AIR_ONLY, ownerNether, settlements).valid());
        assertFalse(StructuralSanitizer.sanitize(
                overworldView, claimPos, hut, TerrainPolicy.STRICT_AIR_ONLY, ownerNether, settlements).valid());
        StructuralSanitizer.SanitizationResult endFree = StructuralSanitizer.sanitize(
                endView, claimPos, hut, TerrainPolicy.STRICT_AIR_ONLY, ownerOverworld, settlements);
        assertTrue(endFree.valid());
        assertEquals(Optional.empty(), endFree.settlementId());
    }

    @Test
    void buildHeightBoundaryValidationRejectsBelowMinAndAboveMaxWithClearReason() {
        BlueprintDefinition tower = boxBlueprint("height_tower", 1, 5, 1); // y offsets 0..4 (height 5)

        StructuralSanitizer.WorldView overworld = boundedWorld(Level.OVERWORLD, -64, 320);
        // Too low: origin y=-65 -> minY=-65 < -64
        StructuralSanitizer.SanitizationResult tooLow = StructuralSanitizer.sanitize(
                overworld, new BlockPos(0, -65, 0), tower, TerrainPolicy.STRICT_AIR_ONLY);
        assertFalse(tooLow.valid());
        assertTrue(tooLow.reason().contains("minimum build height"));

        // Exact lower boundary y=-64 -> minY=-64, maxY=-60 -> valid
        assertTrue(StructuralSanitizer.sanitize(
                overworld, new BlockPos(0, -64, 0), tower, TerrainPolicy.STRICT_AIR_ONLY).valid());

        // Too high: origin y=316 -> maxY=320 >= 320
        StructuralSanitizer.SanitizationResult tooHigh = StructuralSanitizer.sanitize(
                overworld, new BlockPos(0, 316, 0), tower, TerrainPolicy.STRICT_AIR_ONLY);
        assertFalse(tooHigh.valid());
        assertTrue(tooHigh.reason().contains("maximum build height"));

        // Exact upper boundary y=315 -> maxY=319 < 320 -> valid
        assertTrue(StructuralSanitizer.sanitize(
                overworld, new BlockPos(0, 315, 0), tower, TerrainPolicy.STRICT_AIR_ONLY).valid());

        // Nether [0, 128) boundaries
        StructuralSanitizer.WorldView nether = boundedWorld(Level.NETHER, 0, 128);
        assertFalse(StructuralSanitizer.sanitize(
                nether, new BlockPos(0, -1, 0), tower, TerrainPolicy.STRICT_AIR_ONLY).valid());
        assertFalse(StructuralSanitizer.sanitize(
                nether, new BlockPos(0, 124, 0), tower, TerrainPolicy.STRICT_AIR_ONLY).valid());
        assertTrue(StructuralSanitizer.sanitize(
                nether, new BlockPos(0, 123, 0), tower, TerrainPolicy.STRICT_AIR_ONLY).valid());
    }

    @Test
    void idempotentCancelCompleteConfigClampingAndTenConcurrentWaitingControllers() {
        // Zero/negative runtime config clamping & null-safe tick
        BuildQueueManager.setBlocksPerTick(0);
        assertEquals(1, BuildQueueManager.getBlocksPerTick());
        BuildQueueManager.setBlocksPerTick(-42);
        assertEquals(1, BuildQueueManager.getBlocksPerTick());

        BuildQueueManager.setMaxConcurrentJobs(0);
        assertEquals(1, BuildQueueManager.getMaxConcurrentJobs());
        BuildQueueManager.setMaxConcurrentJobs(-10);
        assertEquals(1, BuildQueueManager.getMaxConcurrentJobs());

        assertTrue(Config.getBlocksPerTick() >= 1);
        assertTrue(Config.getMaxConcurrentJobs() >= 1);
        assertDoesNotThrow(() -> BuildQueueManager.tick(null));

        // Idempotent cancellation, queue clear, restoreReservations, and abandonment
        assertFalse(BuildQueueManager.cancelJob(null));
        assertFalse(BuildQueueManager.cancelJob(UUID.randomUUID()));
        assertEquals(0, BuildQueueManager.clearQueue());
        assertEquals(0, ConstructionSavedData.load(new net.minecraft.nbt.CompoundTag(), net.minecraft.core.RegistryAccess.EMPTY)
                .restoreReservations(null));

        CharterSavedData settlements = new CharterSavedData();
        UUID owner = UUID.randomUUID();
        UUID settlementId = SettlementManager.foundSettlement(
                settlements, "IdempotentHold", owner, Level.OVERWORLD, BlockPos.ZERO).settlement().settlementId();
        assertTrue(SettlementManager.abandonSettlement(settlements, settlementId, owner, false).success());
        assertFalse(SettlementManager.abandonSettlement(settlements, settlementId, owner, false).success());

        // 10 concurrent ConstructionControllers entering WAITING_FOR_RESOURCES with empty chests + throttled scans
        BlueprintDefinition mini = boxBlueprint("m7_ctrl_mini", 1, 1, 1);
        List<ConstructionControllerBlockEntity> controllers = new ArrayList<>(10);
        List<CountingControllerWorld> worlds = new ArrayList<>(10);

        for (int i = 0; i < 10; i++) {
            BlockPos ctrlPos = new BlockPos(i * 10, 64, 0);
            CountingControllerWorld ctrlWorld = new CountingControllerWorld();
            ConstructionControllerBlockEntity ctrl = new ConstructionControllerBlockEntity(
                    BlockEntityType.BARREL, ctrlPos, Blocks.BARREL.defaultBlockState());
            assertTrue(ctrl.assignAndStart(mini, Direction.NORTH, MirrorMode.NONE, TerrainPolicy.STRICT_AIR_ONLY,
                    owner, false, ctrlWorld, null));
            // Tick 1: attempts block placement, missing cobblestone -> WAITING_FOR_RESOURCES (1 inventory query)
            ctrl.tickWork(ctrlWorld, 32);
            assertEquals(ControllerState.WAITING_FOR_RESOURCES, ctrl.getState());
            assertEquals(1, ctrlWorld.inventoryQueries);
            controllers.add(ctrl);
            worlds.add(ctrlWorld);
        }
        assertEquals(10, ActiveReservationTracker.count());

        // 19 cooldown ticks across all 10 controllers -> zero extra inventory queries
        for (int t = 0; t < ConstructionControllerBlockEntity.RESOURCE_RETRY_INTERVAL_TICKS - 1; t++) {
            for (int i = 0; i < 10; i++) {
                controllers.get(i).tickWork(worlds.get(i), 32);
            }
        }
        for (CountingControllerWorld w : worlds) {
            assertEquals(1, w.inventoryQueries, "Controllers in cooldown must perform zero inventory scans");
        }

        // Tick 20 -> each controller performs exactly 1 throttled inventory re-check
        for (int i = 0; i < 10; i++) {
            controllers.get(i).tickWork(worlds.get(i), 32);
            assertEquals(2, worlds.get(i).inventoryQueries);
        }

        // Idempotent double cancellation releases all 10 reservations cleanly
        for (ConstructionControllerBlockEntity ctrl : controllers) {
            ctrl.cancelAndRelease();
            ctrl.cancelAndRelease();
            assertEquals(ControllerState.CANCELLED, ctrl.getState());
        }
        assertEquals(0, ActiveReservationTracker.count());
    }

    private static BlueprintDefinition boxBlueprint(String path, int sizeX, int sizeY, int sizeZ) {
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        for (int x = 0; x < sizeX; x++) {
            for (int y = 0; y < sizeY; y++) {
                for (int z = 0; z < sizeZ; z++) {
                    blocks.put(new BlockPos(x, y, z), Blocks.COBBLESTONE.defaultBlockState());
                }
            }
        }
        return new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("charterwright", path),
                path,
                "test",
                new Vec3i(sizeX, sizeY, sizeZ),
                BlockPos.ZERO,
                Direction.NORTH,
                TerrainPolicy.STRICT_AIR_ONLY,
                FoundationMode.NONE,
                blocks,
                Map.of()
        );
    }

    private static StructuralSanitizer.WorldView boundedWorld(ResourceKey<Level> dim, int minY, int maxY) {
        return new StructuralSanitizer.WorldView() {
            @Override
            public ResourceKey<Level> dimension() {
                return dim;
            }

            @Override
            public int getMinBuildHeight() {
                return minY;
            }

            @Override
            public int getMaxBuildHeight() {
                return maxY;
            }

            @Override
            public boolean isInWorldBounds(BlockPos pos) {
                return pos.getY() >= minY && pos.getY() < maxY;
            }

            @Override
            public boolean isWithinWorldBorder(BoundingBox box) {
                return true;
            }

            @Override
            public boolean hasChunksAt(BoundingBox box) {
                return true;
            }

            @Override
            public BlockState getBlockState(BlockPos pos) {
                return Blocks.AIR.defaultBlockState();
            }

            @Override
            public boolean hasBlockEntity(BlockPos pos) {
                return false;
            }
        };
    }

    private static final class CountingControllerWorld
            implements StructuralSanitizer.WorldView, ConstructionControllerBlockEntity.ControllerWorldOps {
        final ItemStackHandler emptyChest = new ItemStackHandler(1);
        int inventoryQueries = 0;

        @Override
        public ResourceKey<Level> dimension() {
            return Level.OVERWORLD;
        }

        @Override
        public int getMinBuildHeight() {
            return -64;
        }

        @Override
        public int getMaxBuildHeight() {
            return 320;
        }

        @Override
        public boolean isInWorldBounds(BlockPos pos) {
            return pos.getY() >= -64 && pos.getY() < 320;
        }

        @Override
        public boolean isWithinWorldBorder(BoundingBox box) {
            return true;
        }

        @Override
        public boolean hasChunksAt(BoundingBox box) {
            return true;
        }

        @Override
        public boolean isLoaded(BlockPos pos) {
            return true;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return Blocks.AIR.defaultBlockState();
        }

        @Override
        public boolean hasBlockEntity(BlockPos pos) {
            return false;
        }

        @Override
        public void applyApprovedClearing(List<BlockPos> clearablePositions) {}

        @Override
        public void setBlock(BlockPos pos, BlockState state) {}

        @Override
        public List<IItemHandler> getAdjacentInventories() {
            inventoryQueries++;
            return List.of(emptyChest);
        }
    }
}
