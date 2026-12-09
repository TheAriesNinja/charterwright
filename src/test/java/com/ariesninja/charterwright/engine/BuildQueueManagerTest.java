package com.ariesninja.charterwright.engine;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TemplateRegistry.PlacedBlock;
import com.ariesninja.charterwright.blueprint.BlueprintReloadListener;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BuildQueueManagerTest {

    private static final BlockPos ORIGIN = new BlockPos(10, 64, 10);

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
        ActiveReservationTracker.clearAll();
    }

    @Test
    void executesClearingThenPass1ThenPass2UnderBudgetAndReleasesReservationOnComplete() {
        PlacedBlock stoneFloor = new PlacedBlock(new BlockPos(0, 0, 0), Blocks.STONE.defaultBlockState());
        PlacedBlock oakWall = new PlacedBlock(new BlockPos(0, 1, 0), Blocks.OAK_PLANKS.defaultBlockState());
        PlacedBlock doorUpper = new PlacedBlock(
                new BlockPos(1, 2, 0),
                Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER)
        );
        PlacedBlock doorLower = new PlacedBlock(
                new BlockPos(1, 1, 0),
                Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER)
        );
        PlacedBlock bedHead = new PlacedBlock(
                new BlockPos(2, 1, 0),
                Blocks.RED_BED.defaultBlockState().setValue(BedBlock.PART, BedPart.HEAD)
        );
        PlacedBlock bedFoot = new PlacedBlock(
                new BlockPos(2, 1, 1),
                Blocks.RED_BED.defaultBlockState().setValue(BedBlock.PART, BedPart.FOOT)
        );
        PlacedBlock torch = new PlacedBlock(new BlockPos(0, 2, 0), Blocks.TORCH.defaultBlockState());
        PlacedBlock ladder = new PlacedBlock(
                new BlockPos(0, 1, 1),
                Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.SOUTH)
        );

        // Intentionally feed secondary/upper halves before primary solids
        PlacementSorter.SortedPasses sorted = PlacementSorter.partition(List.of(
                doorUpper, bedHead, torch, ladder, oakWall, doorLower, bedFoot, stoneFloor
        ));

        BlockPos clutterPos = ORIGIN.offset(0, 0, 0);
        JobSnapshot snapshot = new JobSnapshot(
                UUID.randomUUID(),
                UUID.randomUUID(),
                Optional.of(UUID.randomUUID()),
                ResourceLocation.fromNamespaceAndPath("charterwright", "two_pass_hut"),
                Level.OVERWORLD,
                ORIGIN,
                new BoundingBox(10, 64, 10, 12, 66, 11),
                JobType.BUILD,
                List.of(clutterPos),
                sorted.primaryPass(),
                sorted.secondaryPass()
        );

        FakeTickWorld world = new FakeTickWorld();
        world.blocks.put(clutterPos, Blocks.DANDELION.defaultBlockState());

        BuildQueueManager.setBlocksPerTick(2);
        BuildQueueManager.ActiveBuildJob job = BuildQueueManager.enqueue(snapshot);
        assertEquals(JobLifecycle.PENDING, job.state());
        assertEquals(1, ActiveReservationTracker.count());
        assertTrue(ActiveReservationTracker.isOverlapping(Level.OVERWORLD, snapshot.bounds()));

        // Tick 1: clearing runs once + 2 primary blocks (Pass 1)
        BuildQueueManager.tick(dim -> dim.equals(Level.OVERWORLD) ? world : null);
        assertEquals(1, world.clearingCalls);
        assertTrue(job.clearingApplied());
        assertEquals(JobLifecycle.RUNNING, job.state());
        assertEquals(2, job.placedCount());
        assertEquals(List.of(
                "CLEAR:" + clutterPos,
                "SET:" + ORIGIN.offset(stoneFloor.relativePos()) + "=minecraft:stone",
                "SET:" + ORIGIN.offset(oakWall.relativePos()) + "=minecraft:oak_planks"
        ), world.events);

        // Tick 2: first 2 secondary blocks (LOWER door + FOOT bed)
        BuildQueueManager.tick(dim -> dim.equals(Level.OVERWORLD) ? world : null);
        assertEquals(1, world.clearingCalls, "Clearing must execute only once");
        assertEquals(4, job.placedCount());

        // Tick 3: next 2 secondary blocks (UPPER door + HEAD bed)
        BuildQueueManager.tick(dim -> dim.equals(Level.OVERWORLD) ? world : null);
        assertEquals(6, job.placedCount());

        // Tick 4: final 2 secondary blocks (ladder + torch) -> COMPLETED and reservation released
        BuildQueueManager.tick(dim -> dim.equals(Level.OVERWORLD) ? world : null);
        assertEquals(JobLifecycle.COMPLETED, job.state());
        assertTrue(job.isComplete());
        assertEquals(0, BuildQueueManager.pendingJobCount());
        assertEquals(0, ActiveReservationTracker.count());

        int idxStone = world.events.indexOf("SET:" + ORIGIN.offset(stoneFloor.relativePos()) + "=minecraft:stone");
        int idxPlanks = world.events.indexOf("SET:" + ORIGIN.offset(oakWall.relativePos()) + "=minecraft:oak_planks");
        int idxLowerDoor = world.events.indexOf("SET:" + ORIGIN.offset(doorLower.relativePos()) + "=minecraft:oak_door");
        int idxUpperDoor = world.events.indexOf("SET:" + ORIGIN.offset(doorUpper.relativePos()) + "=minecraft:oak_door");
        int idxFootBed = world.events.indexOf("SET:" + ORIGIN.offset(bedFoot.relativePos()) + "=minecraft:red_bed");
        int idxHeadBed = world.events.indexOf("SET:" + ORIGIN.offset(bedHead.relativePos()) + "=minecraft:red_bed");
        int idxTorch = world.events.indexOf("SET:" + ORIGIN.offset(torch.relativePos()) + "=minecraft:torch");
        int idxLadder = world.events.indexOf("SET:" + ORIGIN.offset(ladder.relativePos()) + "=minecraft:ladder");

        assertTrue(idxStone < idxLowerDoor && idxPlanks < idxLowerDoor);
        assertTrue(idxLowerDoor < idxUpperDoor);
        assertTrue(idxFootBed < idxHeadBed);
        assertTrue(idxUpperDoor < idxTorch && idxHeadBed < idxLadder);
    }

    @Test
    void reloadMidBuildDoesNotAlterOrBreakActiveSnapshotJob() {
        TemplateRegistry.registerDefaults();
        BlueprintReloadListener listener = new BlueprintReloadListener(BuiltInRegistries.BLOCK.asLookup());

        ResourceLocation bpId = ResourceLocation.fromNamespaceAndPath("charterwright", "reload_isolated");
        listener.loadFromJsonMap(Map.of(bpId, JsonParser.parseString("""
                {
                  "schema_version": 1,
                  "display_name": "Original",
                  "blocks": [
                    { "pos": [0, 0, 0], "state": "minecraft:cobblestone" },
                    { "pos": [0, 1, 0], "state": "minecraft:oak_planks" },
                    { "pos": [0, 2, 0], "state": "minecraft:torch" }
                  ]
                }
                """)));

        BlueprintDefinition loaded = TemplateRegistry.get(bpId).orElseThrow();
        List<PlacedBlock> safeBlocks = loaded.blocks().entrySet().stream()
                .map(e -> new PlacedBlock(e.getKey(), e.getValue()))
                .toList();
        PlacementSorter.SortedPasses passes = PlacementSorter.partition(safeBlocks);

        JobSnapshot snapshot = new JobSnapshot(
                UUID.randomUUID(),
                BuildQueueManager.SYSTEM_OWNER_ID,
                Optional.empty(),
                loaded.id(),
                Level.OVERWORLD,
                ORIGIN,
                StructuralSanitizer.computeBoundingBox(ORIGIN, loaded),
                JobType.BUILD,
                List.of(),
                passes.primaryPass(),
                passes.secondaryPass()
        );

        FakeTickWorld world = new FakeTickWorld();
        BuildQueueManager.setBlocksPerTick(1);
        BuildQueueManager.ActiveBuildJob job = BuildQueueManager.enqueue(snapshot);

        // Tick 1: places cobblestone
        BuildQueueManager.tick(dim -> world);
        assertEquals(1, job.placedCount());

        // Simulate /reload replacing the template with obsidian, then removing it completely
        listener.loadFromJsonMap(Map.of(bpId, JsonParser.parseString("""
                {
                  "schema_version": 1,
                  "display_name": "Mutated After Reload",
                  "blocks": [
                    { "pos": [0, 0, 0], "state": "minecraft:obsidian" },
                    { "pos": [0, 1, 0], "state": "minecraft:obsidian" },
                    { "pos": [0, 2, 0], "state": "minecraft:obsidian" }
                  ]
                }
                """)));
        listener.loadFromJsonMap(Map.of());
        assertFalse(TemplateRegistry.get(bpId).isPresent());

        // Remaining ticks still execute the original snapshot identically
        BuildQueueManager.tick(dim -> world);
        BuildQueueManager.tick(dim -> world);

        assertEquals(JobLifecycle.COMPLETED, job.state());
        assertTrue(world.blocks.get(ORIGIN.offset(0, 0, 0)).is(Blocks.COBBLESTONE));
        assertTrue(world.blocks.get(ORIGIN.offset(0, 1, 0)).is(Blocks.OAK_PLANKS));
        assertTrue(world.blocks.get(ORIGIN.offset(0, 2, 0)).is(Blocks.TORCH));
    }

    @Test
    void pausesWithoutForcingChunksWhenUnloadedAndResumesWhenReloaded() {
        PlacedBlock b0 = new PlacedBlock(new BlockPos(0, 0, 0), Blocks.STONE.defaultBlockState());
        PlacedBlock b1 = new PlacedBlock(new BlockPos(16, 0, 0), Blocks.OAK_PLANKS.defaultBlockState());
        PlacedBlock b2 = new PlacedBlock(new BlockPos(16, 1, 0), Blocks.TORCH.defaultBlockState());

        JobSnapshot snapshot = new JobSnapshot(
                UUID.randomUUID(),
                UUID.randomUUID(),
                Optional.empty(),
                ResourceLocation.fromNamespaceAndPath("charterwright", "chunk_pause"),
                Level.OVERWORLD,
                ORIGIN,
                new BoundingBox(10, 64, 10, 26, 65, 10),
                JobType.BUILD,
                List.of(),
                List.of(b0, b1),
                List.of(b2)
        );

        FakeTickWorld world = new FakeTickWorld();
        BlockPos unloadedPos = ORIGIN.offset(16, 0, 0);
        world.unloadedPositions.add(unloadedPos);

        BuildQueueManager.ActiveBuildJob job = BuildQueueManager.enqueue(snapshot);
        BuildQueueManager.tick(dim -> world);

        // Placed b0, then paused before b1 without advancing cursor or losing reservation
        assertEquals(JobLifecycle.PAUSED, job.state());
        assertEquals(1, job.primaryIndex());
        assertEquals(0, job.secondaryIndex());
        assertEquals(1, BuildQueueManager.pendingJobCount());
        assertEquals(1, ActiveReservationTracker.count());
        assertFalse(world.blocks.containsKey(unloadedPos));

        // Additional tick while still unloaded keeps job paused cleanly
        BuildQueueManager.tick(dim -> world);
        assertEquals(JobLifecycle.PAUSED, job.state());
        assertEquals(1, job.primaryIndex());

        // Reload chunk -> job resumes and completes
        world.unloadedPositions.remove(unloadedPos);
        BuildQueueManager.tick(dim -> world);
        assertEquals(JobLifecycle.COMPLETED, job.state());
        assertTrue(world.blocks.get(unloadedPos).is(Blocks.OAK_PLANKS));
        assertTrue(world.blocks.get(ORIGIN.offset(16, 1, 0)).is(Blocks.TORCH));
        assertEquals(0, ActiveReservationTracker.count());
    }

    @Test
    void cancelJobClearQueueAndMissingDimensionReleaseAllReservations() {
        JobSnapshot s1 = simpleSnapshot(new BoundingBox(0, 64, 0, 1, 64, 1), Level.OVERWORLD);
        JobSnapshot s2 = simpleSnapshot(new BoundingBox(10, 64, 10, 11, 64, 11), Level.OVERWORLD);

        BuildQueueManager.ActiveBuildJob j1 = BuildQueueManager.enqueue(s1);
        BuildQueueManager.ActiveBuildJob j2 = BuildQueueManager.enqueue(s2);
        assertEquals(2, ActiveReservationTracker.count());

        assertTrue(BuildQueueManager.cancelJob(j1.jobId));
        assertEquals(JobLifecycle.CANCELLED, j1.state());
        assertEquals(1, BuildQueueManager.pendingJobCount());
        assertEquals(1, ActiveReservationTracker.count());
        assertFalse(ActiveReservationTracker.isOverlapping(Level.OVERWORLD, s1.bounds()));
        assertTrue(ActiveReservationTracker.isOverlapping(Level.OVERWORLD, s2.bounds()));

        int cleared = BuildQueueManager.clearQueue();
        assertEquals(1, cleared);
        assertEquals(JobLifecycle.CANCELLED, j2.state());
        assertEquals(0, BuildQueueManager.pendingJobCount());
        assertEquals(0, ActiveReservationTracker.count());

        // Missing dimension transitions job to FAILED and releases reservation
        JobSnapshot missingDimJob = simpleSnapshot(new BoundingBox(20, 64, 20, 21, 64, 21), Level.NETHER);
        BuildQueueManager.ActiveBuildJob j3 = BuildQueueManager.enqueue(missingDimJob);
        assertEquals(1, ActiveReservationTracker.count());

        BuildQueueManager.tick(dim -> null);
        assertEquals(JobLifecycle.FAILED, j3.state());
        assertEquals(0, BuildQueueManager.pendingJobCount());
        assertEquals(0, ActiveReservationTracker.count());
    }

    @Test
    void jobSnapshotIsStrictlyImmutable() {
        BlockPos.MutableBlockPos mutableOrigin = new BlockPos.MutableBlockPos(1, 64, 1);
        BoundingBox mutableBounds = new BoundingBox(1, 64, 1, 2, 65, 2);
        List<BlockPos> clearables = new ArrayList<>(List.of(new BlockPos(1, 64, 1)));
        List<PlacedBlock> primary = new ArrayList<>(List.of(new PlacedBlock(BlockPos.ZERO, Blocks.STONE.defaultBlockState())));
        List<PlacedBlock> secondary = new ArrayList<>(List.of(new PlacedBlock(new BlockPos(0, 1, 0), Blocks.TORCH.defaultBlockState())));

        JobSnapshot snapshot = new JobSnapshot(
                UUID.randomUUID(),
                UUID.randomUUID(),
                Optional.empty(),
                ResourceLocation.fromNamespaceAndPath("charterwright", "immutable"),
                Level.OVERWORLD,
                mutableOrigin,
                mutableBounds,
                JobType.BUILD,
                clearables,
                primary,
                secondary
        );

        mutableOrigin.set(99, 99, 99);
        mutableBounds.encapsulate(new BlockPos(500, 100, 500));
        clearables.clear();
        primary.clear();
        secondary.clear();

        assertEquals(new BlockPos(1, 64, 1), snapshot.worldOrigin());
        assertEquals(new BoundingBox(1, 64, 1, 2, 65, 2), snapshot.bounds());
        assertEquals(1, snapshot.clearablePositions().size());
        assertEquals(1, snapshot.primaryPassBlocks().size());
        assertEquals(1, snapshot.secondaryPassBlocks().size());

        // Mutating returned bounds() copy does not affect snapshot
        snapshot.bounds().encapsulate(new BlockPos(200, 100, 200));
        assertEquals(new BoundingBox(1, 64, 1, 2, 65, 2), snapshot.bounds());

        assertThrows(UnsupportedOperationException.class, () -> snapshot.clearablePositions().add(BlockPos.ZERO));
        assertThrows(UnsupportedOperationException.class,
                () -> snapshot.primaryPassBlocks().add(new PlacedBlock(BlockPos.ZERO, Blocks.DIRT.defaultBlockState())));
        assertThrows(UnsupportedOperationException.class,
                () -> snapshot.secondaryPassBlocks().add(new PlacedBlock(BlockPos.ZERO, Blocks.TORCH.defaultBlockState())));
    }

    private static JobSnapshot simpleSnapshot(BoundingBox bounds, net.minecraft.resources.ResourceKey<Level> dim) {
        BlockPos origin = new BlockPos(bounds.minX(), bounds.minY(), bounds.minZ());
        return new JobSnapshot(
                UUID.randomUUID(),
                UUID.randomUUID(),
                Optional.empty(),
                ResourceLocation.fromNamespaceAndPath("charterwright", "simple"),
                dim,
                origin,
                bounds,
                JobType.BUILD,
                List.of(),
                List.of(new PlacedBlock(BlockPos.ZERO, Blocks.STONE.defaultBlockState())),
                List.of()
        );
    }

    private static final class FakeTickWorld implements BuildQueueManager.TickWorld {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();
        final Set<BlockPos> unloadedPositions = new HashSet<>();
        final List<String> events = new ArrayList<>();
        int clearingCalls = 0;

        @Override
        public boolean isLoaded(BlockPos pos) {
            return !unloadedPositions.contains(pos);
        }

        @Override
        public void applyApprovedClearing(List<BlockPos> clearablePositions) {
            clearingCalls++;
            for (BlockPos pos : clearablePositions) {
                blocks.remove(pos);
                events.add("CLEAR:" + pos);
            }
        }

        @Override
        public void setBlock(BlockPos pos, BlockState state) {
            BlockPos immutable = pos.immutable();
            blocks.put(immutable, state);
            events.add("SET:" + immutable + "=" + BuiltInRegistries.BLOCK.getKey(state.getBlock()));
        }
    }
}
