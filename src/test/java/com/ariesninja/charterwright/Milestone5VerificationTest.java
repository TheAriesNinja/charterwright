package com.ariesninja.charterwright;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.FoundationMode;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity;
import com.ariesninja.charterwright.block.ControllerState;
import com.ariesninja.charterwright.command.ArchitectCommands;
import com.ariesninja.charterwright.entity.BuilderNpcEntity;
import com.ariesninja.charterwright.entity.BuilderState;
import com.ariesninja.charterwright.entity.WorksiteBuilderCoordinator;
import com.ariesninja.charterwright.entity.goal.BuilderWorksiteGoal;
import com.ariesninja.charterwright.engine.ActiveReservationTracker;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class Milestone5VerificationTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    @AfterEach
    void resetState() {
        ActiveReservationTracker.clearAll();
        TemplateRegistry.registerDefaults();
    }

    @Test
    void worksiteBuilderCoordinatorPreventsDuplicatesAndReusesNearbyIdleBuilders() {
        FakeCoordinatorWorld world = new FakeCoordinatorWorld();
        UUID jobA = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        BlockPos controllerA = new BlockPos(0, 64, 0);

        // Distant IDLE builder (> 48 blocks) must NOT be pulled
        FakeManagedBuilder distantIdle = new FakeManagedBuilder(new Vec3(100.0D, 64.0D, 0.0D));
        world.builders.add(distantIdle);

        // autoSpawn=false with no nearby idle builder spawns nothing
        assertTrue(WorksiteBuilderCoordinator.ensureBuilderAssigned(world, jobA, controllerA, owner, null, false).isEmpty());
        assertEquals(1, world.builders.size());

        // autoSpawn=true spawns exactly 1 builder at safe perimeter pos and assigns it
        FakeManagedBuilder spawned = WorksiteBuilderCoordinator
                .ensureBuilderAssigned(world, jobA, controllerA, owner, null, true)
                .orElseThrow();
        assertEquals(2, world.builders.size());
        assertEquals(1, world.spawnCount);
        assertEquals(BuilderState.MOVING_TO_SITE, spawned.data.getBuilderState());
        assertTrue(spawned.isAssignedTo(jobA));
        assertEquals(BuilderState.IDLE, distantIdle.data.getBuilderState(), "Distant IDLE builder must remain untouched");

        // Repeated calls (e.g., resume from WAITING_FOR_RESOURCES) return existing builder with 0 duplicates
        for (int i = 0; i < 5; i++) {
            FakeManagedBuilder same = WorksiteBuilderCoordinator
                    .ensureBuilderAssigned(world, jobA, controllerA, owner, null, true)
                    .orElseThrow();
            assertSame(spawned, same);
        }
        assertEquals(2, world.builders.size());
        assertEquals(1, world.spawnCount);

        // Completing/releasing with dismiss=false sets builder IDLE and keeps it in world
        int released = WorksiteBuilderCoordinator.releaseBuildersForJob(world.builders, jobA, false);
        assertEquals(1, released);
        assertEquals(BuilderState.IDLE, spawned.data.getBuilderState());
        assertFalse(spawned.dismissed);

        // New job within 48 blocks reuses that IDLE builder without spawning another entity
        UUID jobB = UUID.randomUUID();
        BlockPos controllerB = new BlockPos(20, 64, 20);
        FakeManagedBuilder reused = WorksiteBuilderCoordinator
                .ensureBuilderAssigned(world, jobB, controllerB, owner, null, true)
                .orElseThrow();
        assertSame(spawned, reused);
        assertEquals(1, world.spawnCount, "Nearby IDLE builder must be reused instead of spawning a duplicate");
        assertTrue(reused.isAssignedTo(jobB));

        // Release with dismiss=true clears assignment and discards entity
        assertEquals(1, WorksiteBuilderCoordinator.releaseBuildersForJob(world.builders, jobB, true));
        assertTrue(reused.dismissed);
        assertEquals(BuilderState.IDLE, reused.data.getBuilderState());
    }

    @Test
    void fullWorksiteLifecycleTransitionsBuilderFromMovingToWorkingWaitingAndIdleWithoutDuplicating() {
        BlueprintDefinition bp = survivalMiniBlueprint();
        TemplateRegistry.register(bp);

        FakeLifecycleWorld world = new FakeLifecycleWorld();
        ItemStackHandler chest = new ItemStackHandler(2);
        // Supply 1 cobblestone initially so 2nd cobblestone triggers WAITING_FOR_RESOURCES
        chest.setStackInSlot(0, new ItemStack(Items.COBBLESTONE, 1));
        world.adjacentInventories = List.of(chest);

        BlockPos controllerPos = new BlockPos(20, 64, 20);
        ConstructionControllerBlockEntity controller = new ConstructionControllerBlockEntity(
                BlockEntityType.BARREL, controllerPos, Blocks.BARREL.defaultBlockState());

        UUID owner = UUID.randomUUID();
        assertTrue(controller.assignAndStart(bp, Direction.NORTH, owner, false, world, null));

        // Coordinator assigns/spawns 1 builder for the job
        FakeCoordinatorWorld coordWorld = new FakeCoordinatorWorld();
        coordWorld.safePos = Optional.of(new BlockPos(21, 65, 20));
        FakeManagedBuilder builder = WorksiteBuilderCoordinator
                .ensureBuilderAssigned(coordWorld, controller.getJobId(), controllerPos, owner, null, true)
                .orElseThrow();
        builder.position = new Vec3(0.5D, 65.0D, 0.5D);

        BuilderWorksiteGoal goal = new BuilderWorksiteGoal(new ControllerBackedActor(builder, controller), 1.0D);
        assertTrue(goal.canUse());
        goal.start();

        // Far away while BUILDING -> MOVING_TO_SITE
        goal.tick();
        assertEquals(BuilderState.MOVING_TO_SITE, builder.data.getBuilderState());

        // Move near worksite -> WORKING + swing animation
        builder.position = new Vec3(20.5D, 65.0D, 21.5D);
        goal.tick();
        assertEquals(BuilderState.WORKING, builder.data.getBuilderState());
        assertTrue(builder.swingCount >= 1);

        // Controller tick places 1st block and pauses on 2nd -> WAITING_FOR_RESOURCES
        controller.tickWork(world, 32);
        assertEquals(ControllerState.WAITING_FOR_RESOURCES, controller.getState());
        goal.tick();
        assertEquals(BuilderState.WAITING_FOR_RESOURCES, builder.data.getBuilderState());

        // Restock chest -> controller resumes BUILDING; coordinator returns same builder (zero duplicates)
        chest.setStackInSlot(0, new ItemStack(Items.COBBLESTONE, 2));
        for (int i = 0; i < ConstructionControllerBlockEntity.RESOURCE_RETRY_INTERVAL_TICKS; i++) {
            controller.tickWork(world, 32);
        }
        assertEquals(ControllerState.BUILDING, controller.getState());
        FakeManagedBuilder resumed = WorksiteBuilderCoordinator
                .ensureBuilderAssigned(coordWorld, controller.getJobId(), controllerPos, owner, null, true)
                .orElseThrow();
        assertSame(builder, resumed);
        assertEquals(1, coordWorld.builders.size());

        // Finish remaining 2 blocks -> COMPLETED, reservation released, goal transitions builder back to IDLE
        controller.tickWork(world, 32);
        assertEquals(ControllerState.COMPLETED, controller.getState());
        assertEquals(0, ActiveReservationTracker.count());

        goal.tick();
        assertEquals(BuilderState.IDLE, builder.data.getBuilderState());
        assertFalse(goal.canContinueToUse());
        assertFalse(builder.dismissed);
        assertFalse(BuilderNpcEntity.shouldRemoveWhenFarAway(500.0D));
    }

    @Test
    void builderSubcommandsRegisterCleanlyAndServerConfigDefaultsAreSafe() throws Exception {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        ArchitectCommands.register(dispatcher);

        CapturingSource sink = new CapturingSource();
        CommandSourceStack opStack = createStack(sink, 2);
        CommandSourceStack nonOpStack = createStack(new CapturingSource(), 0);

        assertTrue(dispatcher.getRoot().getChild("charterwright").canUse(opStack));
        assertFalse(dispatcher.getRoot().getChild("charterwright").canUse(nonOpStack));
        assertNotNull(dispatcher.getRoot().getChild("charterwright").getChild("builder"));

        for (String cmd : List.of(
                "charterwright builder list",
                "charterwright builder spawn",
                "charterwright builder recall"
        )) {
            ParseResults<CommandSourceStack> parsed = dispatcher.parse(cmd, opStack);
            assertTrue(parsed.getExceptions().isEmpty(), "Failed parsing command: " + cmd);
            assertNotNull(parsed.getContext().getCommand(), "Missing executor for command: " + cmd);
        }

        // With null level in offline unit test stack, builder commands fail gracefully with clear message
        assertEquals(0, dispatcher.execute("charterwright builder list", opStack));
        assertTrue(sink.messages.getLast().contains("No target server level"));

        assertTrue(Config.isBuilderAutoSpawnEnabled(), "autoSpawnForWorksites should default to true");
        assertFalse(Config.isBuilderDismissOnCompletion(), "dismissOnCompletion should default to false");
    }

    private static BlueprintDefinition survivalMiniBlueprint() {
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        blocks.put(new BlockPos(0, 0, 0), Blocks.COBBLESTONE.defaultBlockState());
        blocks.put(new BlockPos(1, 0, 0), Blocks.COBBLESTONE.defaultBlockState());
        blocks.put(new BlockPos(2, 0, 0), Blocks.COBBLESTONE.defaultBlockState());
        return new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("charterwright", "m5_mini"),
                "M5 Mini",
                "test",
                new Vec3i(3, 1, 1),
                BlockPos.ZERO,
                Direction.NORTH,
                TerrainPolicy.STRICT_AIR_ONLY,
                FoundationMode.NONE,
                blocks,
                Map.of()
        );
    }

    private static CommandSourceStack createStack(CapturingSource sink, int permissionLevel) {
        return new CommandSourceStack(
                sink,
                Vec3.ZERO,
                Vec2.ZERO,
                null,
                permissionLevel,
                "TestRunner",
                Component.literal("TestRunner"),
                null,
                null
        );
    }

    private static final class CapturingSource implements CommandSource {
        final List<String> messages = new ArrayList<>();

        @Override
        public void sendSystemMessage(Component component) {
            messages.add(component.getString());
        }

        @Override
        public boolean acceptsSuccess() {
            return true;
        }

        @Override
        public boolean acceptsFailure() {
            return true;
        }

        @Override
        public boolean shouldInformAdmins() {
            return false;
        }
    }

    private static final class FakeManagedBuilder implements WorksiteBuilderCoordinator.BuilderHandle {
        final BuilderNpcEntity.BuilderNpcData data = new BuilderNpcEntity.BuilderNpcData();
        Vec3 position;
        boolean dismissed = false;
        int swingCount = 0;

        FakeManagedBuilder(Vec3 position) {
            this.position = position;
        }

        @Override
        public boolean isAssignedTo(UUID jobId) {
            return !dismissed && data.isAssignedTo(jobId);
        }

        @Override
        public boolean isIdleAndUnassigned() {
            return !dismissed && data.getBuilderState() == BuilderState.IDLE && data.getAssignedJobId() == null;
        }

        @Override
        public Vec3 position() {
            return position;
        }

        @Override
        public void assignToWorksite(
                UUID jobId,
                BlockPos controllerPos,
                @Nullable UUID ownerUuid,
                @Nullable UUID settlementId
        ) {
            data.assignToWorksite(jobId, controllerPos, ownerUuid, settlementId);
        }

        @Override
        public void clearWorksiteAssignment() {
            data.clearWorksiteAssignment();
        }

        @Override
        public void dismiss() {
            dismissed = true;
        }
    }

    private static final class FakeCoordinatorWorld
            implements WorksiteBuilderCoordinator.CoordinatorWorld<FakeManagedBuilder> {
        final List<FakeManagedBuilder> builders = new ArrayList<>();
        Optional<BlockPos> safePos = Optional.of(new BlockPos(1, 65, 0));
        int spawnCount = 0;

        @Override
        public List<FakeManagedBuilder> findRelevantBuilders(UUID jobId, BlockPos controllerPos, double idleRadius) {
            return List.copyOf(builders);
        }

        @Override
        public Optional<BlockPos> findSafeSpawnPos(BlockPos controllerPos) {
            return safePos;
        }

        @Override
        public FakeManagedBuilder spawnBuilderAt(BlockPos spawnPos) {
            spawnCount++;
            FakeManagedBuilder created = new FakeManagedBuilder(
                    new Vec3(spawnPos.getX() + 0.5D, spawnPos.getY(), spawnPos.getZ() + 0.5D));
            builders.add(created);
            return created;
        }
    }

    private static final class ControllerBackedActor implements BuilderWorksiteGoal.WorksiteActor {
        private final FakeManagedBuilder builder;
        private final ConstructionControllerBlockEntity controller;

        ControllerBackedActor(FakeManagedBuilder builder, ConstructionControllerBlockEntity controller) {
            this.builder = builder;
            this.controller = controller;
        }

        @Override
        @Nullable
        public UUID getAssignedJobId() {
            return builder.data.getAssignedJobId();
        }

        @Override
        @Nullable
        public BlockPos getAssignedControllerPos() {
            return builder.data.getAssignedControllerPos();
        }

        @Override
        public BuilderState getBuilderState() {
            return builder.data.getBuilderState();
        }

        @Override
        public void setBuilderState(BuilderState state) {
            builder.data.setBuilderState(state);
        }

        @Override
        public int getStuckTicks() {
            return builder.data.getStuckTicks();
        }

        @Override
        public void setStuckTicks(int ticks) {
            builder.data.setStuckTicks(ticks);
        }

        @Override
        public void clearWorksiteAssignment() {
            builder.data.clearWorksiteAssignment();
        }

        @Override
        public Vec3 position() {
            return builder.position;
        }

        @Override
        public boolean isPositionLoaded(BlockPos pos) {
            return true;
        }

        @Override
        @Nullable
        public BuilderWorksiteGoal.ControllerSnapshot inspectController(BlockPos controllerPos) {
            if (!controller.getBlockPos().equals(controllerPos)) {
                return null;
            }
            return new BuilderWorksiteGoal.ControllerSnapshot(controller.getState(), controller.getCurrentTargetPos());
        }

        @Override
        public void moveTo(double x, double y, double z, double speed) {}

        @Override
        public void stopNavigation() {}

        @Override
        public void lookAt(BlockPos target) {}

        @Override
        public void performWorkAnimation(@Nullable BlockPos target) {
            builder.swingCount++;
        }

        @Override
        public Optional<BlockPos> findSafePerimeterStandPos(BlockPos center) {
            return Optional.of(center.above());
        }

        @Override
        public void teleportToSafe(BlockPos standPos) {
            builder.position = new Vec3(standPos.getX() + 0.5D, standPos.getY(), standPos.getZ() + 0.5D);
        }
    }

    private static final class FakeLifecycleWorld
            implements StructuralSanitizer.WorldView, ConstructionControllerBlockEntity.ControllerWorldOps {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();
        List<IItemHandler> adjacentInventories = List.of();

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
        public boolean isLoaded(BlockPos pos) {
            return true;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState());
        }

        @Override
        public boolean hasBlockEntity(BlockPos pos) {
            return getBlockState(pos).hasBlockEntity();
        }

        @Override
        public void applyApprovedClearing(List<BlockPos> clearablePositions) {}

        @Override
        public void setBlock(BlockPos pos, BlockState state) {
            if (state.isAir()) {
                blocks.remove(pos.immutable());
            } else {
                blocks.put(pos.immutable(), state);
            }
        }

        @Override
        public List<IItemHandler> getAdjacentInventories() {
            return adjacentInventories;
        }
    }
}
