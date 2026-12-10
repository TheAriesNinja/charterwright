package com.ariesninja.charterwright.entity.goal;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.FoundationMode;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity;
import com.ariesninja.charterwright.block.ControllerState;
import com.ariesninja.charterwright.engine.ActiveReservationTracker;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.ariesninja.charterwright.entity.BuilderNpcEntity;
import com.ariesninja.charterwright.entity.BuilderState;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BuilderWorksiteGoalTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    @AfterEach
    void resetReservations() {
        ActiveReservationTracker.clearAll();
    }

    @Test
    void controllerGetCurrentTargetPosTracksCursorAndReturnsNullWhenIdleOrCompleted() {
        BlockPos controllerPos = new BlockPos(10, 64, 10);
        ConstructionControllerBlockEntity controller = new ConstructionControllerBlockEntity(
                BlockEntityType.BARREL, controllerPos, Blocks.BARREL.defaultBlockState());
        assertNull(controller.getCurrentTargetPos(), "IDLE controller must return null target");

        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        blocks.put(new BlockPos(0, 0, 0), Blocks.COBBLESTONE.defaultBlockState());
        blocks.put(new BlockPos(1, 0, 0), Blocks.OAK_PLANKS.defaultBlockState());
        BlueprintDefinition bp = new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("charterwright", "target_pos_test"),
                "Target Pos Test",
                "test",
                new Vec3i(2, 1, 1),
                BlockPos.ZERO,
                Direction.NORTH,
                TerrainPolicy.STRICT_AIR_ONLY,
                FoundationMode.NONE,
                blocks,
                Map.of()
        );

        FakeSanitizerView world = new FakeSanitizerView();
        assertTrue(controller.assignAndStart(bp, Direction.NORTH, UUID.randomUUID(), true, world, null));

        // Controller at (10, 64, 10) facing NORTH builds outward (+Z) at ground level Y=64, footprint X[9..10], Z=11
        assertEquals(new BlockPos(9, 64, 11), controller.getCurrentTargetPos());

        controller.tickWork(new ConstructionControllerBlockEntity.ControllerWorldOps() {
            @Override
            public boolean isLoaded(BlockPos pos) {
                return true;
            }

            @Override
            public void applyApprovedClearing(java.util.List<BlockPos> clearablePositions) {}

            @Override
            public void setBlock(BlockPos pos, BlockState state) {}

            @Override
            public java.util.List<net.neoforged.neoforge.items.IItemHandler> getAdjacentInventories() {
                return java.util.List.of();
            }
        }, 1);

        assertEquals(new BlockPos(10, 64, 11), controller.getCurrentTargetPos());

        controller.tickWork(new ConstructionControllerBlockEntity.ControllerWorldOps() {
            @Override
            public boolean isLoaded(BlockPos pos) {
                return true;
            }

            @Override
            public void applyApprovedClearing(java.util.List<BlockPos> clearablePositions) {}

            @Override
            public void setBlock(BlockPos pos, BlockState state) {}

            @Override
            public java.util.List<net.neoforged.neoforge.items.IItemHandler> getAdjacentInventories() {
                return java.util.List.of();
            }
        }, 1);

        assertEquals(ControllerState.COMPLETED, controller.getState());
        assertNull(controller.getCurrentTargetPos(), "COMPLETED controller must return null target");
    }

    @Test
    void goalTransitionsMovingToWorkingWaitingAndIdleOnCompletionWithThrottledPathingAndSwing() {
        FakeActor actor = new FakeActor();
        BuilderWorksiteGoal goal = new BuilderWorksiteGoal(actor, 1.0D);

        assertFalse(goal.canUse(), "Unassigned IDLE builder should not run worksite goal");

        UUID jobId = UUID.randomUUID();
        BlockPos controllerPos = new BlockPos(20, 65, 20);
        BlockPos buildTarget = new BlockPos(22, 66, 20);
        actor.data.assignToWorksite(jobId, controllerPos, UUID.randomUUID(), null);
        actor.position = new Vec3(0.5D, 65.0D, 0.5D);
        actor.snapshot = new BuilderWorksiteGoal.ControllerSnapshot(ControllerState.BUILDING, buildTarget);

        assertTrue(goal.canUse());
        goal.start();

        // Simulate walking gradually closer over 17 ticks: path recalculation should be throttled (2 calls at tick 0 and tick 16)
        for (int i = 0; i < 17; i++) {
            actor.position = actor.position.add(0.25D, 0.0D, 0.0D);
            goal.tick();
            assertEquals(BuilderState.MOVING_TO_SITE, actor.getBuilderState());
            assertEquals(0, actor.getStuckTicks(), "Moving >= 0.05 blocks/tick must not accumulate stuckTicks");
        }
        assertEquals(2, actor.moveToCalls, "moveTo should throttle to ~15 tick intervals");
        assertEquals(0, actor.swingCalls);

        // Move within 4 blocks of buildTarget -> WORKING + throttled swing animation (every 10 ticks)
        actor.position = new Vec3(21.5D, 65.0D, 20.5D);
        for (int i = 0; i < 12; i++) {
            goal.tick();
            assertEquals(BuilderState.WORKING, actor.getBuilderState());
        }
        assertTrue(actor.stopNavCalls > 0);
        assertEquals(2, actor.swingCalls, "Swing should trigger at start of WORKING and again after 10 ticks");
        assertEquals(buildTarget, actor.lastLookTarget);

        // Switch controller to WAITING_FOR_RESOURCES while > 3 blocks from controller
        actor.position = new Vec3(10.5D, 65.0D, 20.5D);
        int movesBeforeWait = actor.moveToCalls;
        goal.tick();
        actor.snapshot = new BuilderWorksiteGoal.ControllerSnapshot(ControllerState.WAITING_FOR_RESOURCES, buildTarget);
        goal.tick();
        assertEquals(BuilderState.WAITING_FOR_RESOURCES, actor.getBuilderState());
        assertTrue(actor.moveToCalls > movesBeforeWait);

        // Move within 3 blocks of controller -> stops navigation and looks at controller
        actor.position = new Vec3(20.5D, 65.0D, 21.5D);
        goal.tick();
        assertEquals(BuilderState.WAITING_FOR_RESOURCES, actor.getBuilderState());
        assertEquals(controllerPos, actor.lastLookTarget);

        // Controller COMPLETED -> clears assignment and stops goal
        actor.snapshot = new BuilderWorksiteGoal.ControllerSnapshot(ControllerState.COMPLETED, null);
        goal.tick();
        assertEquals(BuilderState.IDLE, actor.getBuilderState());
        assertNull(actor.getAssignedJobId());
        assertNull(actor.getAssignedControllerPos());
        assertFalse(goal.canContinueToUse());

        // Also verifies CANCELLED / missing controller clears assignment cleanly
        actor.data.assignToWorksite(jobId, controllerPos, UUID.randomUUID(), null);
        actor.snapshot = null;
        goal.tick();
        assertEquals(BuilderState.IDLE, actor.getBuilderState());
    }

    @Test
    void stuckRecoveryRelocatesAfterHundredTicksAndSafePerimeterChecksHeadroom() {
        FakeActor actor = new FakeActor();
        BuilderWorksiteGoal goal = new BuilderWorksiteGoal(actor, 1.0D);

        BlockPos controllerPos = new BlockPos(30, 64, 30);
        BlockPos targetPos = new BlockPos(32, 65, 30);
        BlockPos expectedSafePos = new BlockPos(33, 65, 30);

        actor.data.assignToWorksite(UUID.randomUUID(), controllerPos, UUID.randomUUID(), null);
        actor.position = new Vec3(0.5D, 64.0D, 0.5D); // stationary > 4 blocks away
        actor.snapshot = new BuilderWorksiteGoal.ControllerSnapshot(ControllerState.BUILDING, targetPos);
        actor.safePos = Optional.of(expectedSafePos);
        goal.start();

        // Ticks 1..99: stuckTicks increments from 1 to 99 without teleporting
        for (int tick = 1; tick < BuilderWorksiteGoal.STUCK_TELEPORT_THRESHOLD_TICKS; tick++) {
            goal.tick();
            assertEquals(tick, actor.getStuckTicks());
            assertEquals(0, actor.teleportCalls);
        }

        // Tick 100 triggers stuck fallback teleport & resets stuckTicks
        goal.tick();
        assertEquals(1, actor.teleportCalls);
        assertEquals(0, actor.getStuckTicks());
        assertEquals(new Vec3(expectedSafePos.getX() + 0.5D, expectedSafePos.getY(), expectedSafePos.getZ() + 0.5D),
                actor.position);

        // Verify BuilderNpcEntity.findSafePerimeterStandPos strictly checks solid ground + 2 blocks headroom
        Map<BlockPos, BlockState> gridBlocks = new HashMap<>();
        BlockPos center = new BlockPos(5, 65, 5);

        // Ring 1 candidate at (4, 65, 4): has solid floor at y=64, air at y=65, BUT solid ceiling/wall from y=66..68 -> MUST REJECT all dy!
        gridBlocks.put(new BlockPos(4, 64, 4), Blocks.STONE.defaultBlockState());
        gridBlocks.put(new BlockPos(4, 66, 4), Blocks.STONE.defaultBlockState());
        gridBlocks.put(new BlockPos(4, 67, 4), Blocks.STONE.defaultBlockState());
        gridBlocks.put(new BlockPos(4, 68, 4), Blocks.STONE.defaultBlockState());

        // Ring 1 candidate at (4, 65, 5): floor is water -> MUST REJECT!
        gridBlocks.put(new BlockPos(4, 64, 5), Blocks.WATER.defaultBlockState());

        // Valid Ring 2 candidate at (7, 65, 5): solid floor at y=64, air at y=65 and y=66 -> MUST SELECT!
        BlockPos validCandidate = new BlockPos(7, 65, 5);
        gridBlocks.put(validCandidate.below(), Blocks.GRASS_BLOCK.defaultBlockState());

        BuilderNpcEntity.BlockGridView gridView = new BuilderNpcEntity.BlockGridView() {
            @Override
            public boolean isLoaded(BlockPos pos) {
                return true;
            }

            @Override
            public BlockState getBlockState(BlockPos pos) {
                return gridBlocks.getOrDefault(pos, Blocks.AIR.defaultBlockState());
            }
        };

        Optional<BlockPos> found = BuilderNpcEntity.findSafePerimeterStandPos(gridView, center);
        assertEquals(Optional.of(validCandidate), found,
                "Should reject 1-block headroom & water floor and select solid ground with 2-block headroom");
    }

    private static final class FakeActor implements BuilderWorksiteGoal.WorksiteActor {
        final BuilderNpcEntity.BuilderNpcData data = new BuilderNpcEntity.BuilderNpcData();
        Vec3 position = Vec3.ZERO;
        @Nullable
        BuilderWorksiteGoal.ControllerSnapshot snapshot;
        Optional<BlockPos> safePos = Optional.empty();
        int moveToCalls = 0;
        int stopNavCalls = 0;
        int swingCalls = 0;
        int teleportCalls = 0;
        @Nullable
        BlockPos lastLookTarget;

        @Override
        @Nullable
        public UUID getAssignedJobId() {
            return data.getAssignedJobId();
        }

        @Override
        @Nullable
        public BlockPos getAssignedControllerPos() {
            return data.getAssignedControllerPos();
        }

        @Override
        public BuilderState getBuilderState() {
            return data.getBuilderState();
        }

        @Override
        public void setBuilderState(BuilderState state) {
            data.setBuilderState(state);
        }

        @Override
        public int getStuckTicks() {
            return data.getStuckTicks();
        }

        @Override
        public void setStuckTicks(int ticks) {
            data.setStuckTicks(ticks);
        }

        @Override
        public void clearWorksiteAssignment() {
            data.clearWorksiteAssignment();
        }

        @Override
        public Vec3 position() {
            return position;
        }

        @Override
        public boolean isPositionLoaded(BlockPos pos) {
            return true;
        }

        @Override
        @Nullable
        public BuilderWorksiteGoal.ControllerSnapshot inspectController(BlockPos controllerPos) {
            return snapshot;
        }

        @Override
        public void moveTo(double x, double y, double z, double speed) {
            moveToCalls++;
        }

        @Override
        public void stopNavigation() {
            stopNavCalls++;
        }

        @Override
        public void lookAt(BlockPos target) {
            lastLookTarget = target;
        }

        @Override
        public void performWorkAnimation(@Nullable BlockPos target) {
            if (target != null) {
                lastLookTarget = target;
            }
            swingCalls++;
        }

        @Override
        public Optional<BlockPos> findSafePerimeterStandPos(BlockPos center) {
            return safePos;
        }

        @Override
        public void teleportToSafe(BlockPos standPos) {
            teleportCalls++;
            position = new Vec3(standPos.getX() + 0.5D, standPos.getY(), standPos.getZ() + 0.5D);
        }
    }

    private static final class FakeSanitizerView implements StructuralSanitizer.WorldView {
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
            return pos.getY() >= getMinBuildHeight() && pos.getY() < getMaxBuildHeight();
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
    }
}
