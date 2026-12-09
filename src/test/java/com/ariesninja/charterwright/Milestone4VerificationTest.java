package com.ariesninja.charterwright;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.FoundationMode;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity;
import com.ariesninja.charterwright.block.ControllerState;
import com.ariesninja.charterwright.command.ArchitectCommands;
import com.ariesninja.charterwright.economy.ConstructionSavedData;
import com.ariesninja.charterwright.economy.WorksiteRecord;
import com.ariesninja.charterwright.engine.ActiveReservationTracker;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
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

class Milestone4VerificationTest {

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
    void constructionSavedDataNbtRoundTripPreservesWorksitesAndHandlesMissingOptionals() {
        ConstructionSavedData data = new ConstructionSavedData();
        UUID jobBuilding = UUID.randomUUID();
        UUID jobWaiting = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID settlementId = UUID.randomUUID();

        WorksiteRecord building = new WorksiteRecord(
                jobBuilding,
                Level.OVERWORLD,
                new BlockPos(10, 64, 20),
                ResourceLocation.fromNamespaceAndPath("charterwright", "watchpost_starter"),
                owner,
                Optional.of(settlementId),
                Direction.EAST,
                false,
                ControllerState.BUILDING,
                14,
                40,
                new BlockPos(10, 65, 20),
                new BlockPos(14, 70, 24)
        );
        WorksiteRecord waiting = new WorksiteRecord(
                jobWaiting,
                Level.NETHER,
                new BlockPos(-50, 70, -10),
                ResourceLocation.fromNamespaceAndPath("charterwright", "timber_cabin"),
                owner,
                Optional.empty(),
                Direction.SOUTH,
                true,
                ControllerState.WAITING_FOR_RESOURCES,
                25,
                100,
                new BlockPos(-50, 71, -10),
                new BlockPos(-40, 76, 0)
        );

        data.upsertWorksite(building);
        data.upsertWorksite(waiting);

        CompoundTag saved = data.save(new CompoundTag(), RegistryAccess.EMPTY);
        ConstructionSavedData reloaded = ConstructionSavedData.load(saved, RegistryAccess.EMPTY);

        assertEquals(2, reloaded.size());

        WorksiteRecord loadedB = reloaded.getByJobId(jobBuilding).orElseThrow();
        assertEquals(ControllerState.BUILDING, loadedB.state());
        assertEquals(14, loadedB.cursorIndex());
        assertEquals(40, loadedB.totalBlocks());
        assertFalse(loadedB.creativeBypass());
        assertEquals(Optional.of(settlementId), loadedB.settlementId());
        assertEquals(Direction.EAST, loadedB.facing());
        assertEquals(new BoundingBox(10, 65, 20, 14, 70, 24), loadedB.toBoundingBox());

        WorksiteRecord loadedW = reloaded.findByControllerPos(Level.NETHER, new BlockPos(-50, 70, -10)).orElseThrow();
        assertEquals(jobWaiting, loadedW.jobId());
        assertEquals(ControllerState.WAITING_FOR_RESOURCES, loadedW.state());
        assertEquals(25, loadedW.cursorIndex());
        assertTrue(loadedW.creativeBypass());
        assertEquals(Optional.empty(), loadedW.settlementId());

        // Missing optional fields (settlement_id, dimension, facing) load gracefully without NPE
        CompoundTag sparseRoot = new CompoundTag();
        ListTag list = new ListTag();
        CompoundTag minimalEntry = new CompoundTag();
        minimalEntry.putUUID("job_id", UUID.randomUUID());
        minimalEntry.putUUID("owner_uuid", owner);
        minimalEntry.putString("blueprint_id", "charterwright:watchpost_starter");
        minimalEntry.putString("state", "WAITING_FOR_RESOURCES");
        minimalEntry.putInt("min_x", 0);
        minimalEntry.putInt("min_y", 64);
        minimalEntry.putInt("min_z", 0);
        minimalEntry.putInt("max_x", 2);
        minimalEntry.putInt("max_y", 66);
        minimalEntry.putInt("max_z", 2);
        list.add(minimalEntry);
        sparseRoot.put("worksites", list);

        ConstructionSavedData sparseLoaded = ConstructionSavedData.load(sparseRoot, RegistryAccess.EMPTY);
        assertEquals(1, sparseLoaded.size());
        WorksiteRecord sparse = sparseLoaded.listActiveWorksites().getFirst();
        assertEquals(Level.OVERWORLD, sparse.dimension());
        assertEquals(Direction.NORTH, sparse.facing());
        assertEquals(Optional.empty(), sparse.settlementId());
    }

    @Test
    void restoreReservationsRestoresActiveWorksitesAndIgnoresCompletedOrCancelled() {
        ConstructionSavedData data = new ConstructionSavedData();
        UUID owner = UUID.randomUUID();
        ResourceLocation tpl = ResourceLocation.fromNamespaceAndPath("charterwright", "watchpost_starter");

        WorksiteRecord building = new WorksiteRecord(
                UUID.randomUUID(), Level.OVERWORLD, new BlockPos(0, 64, 0), tpl, owner,
                Optional.empty(), Direction.NORTH, false, ControllerState.BUILDING, 5, 20,
                new BlockPos(0, 65, 0), new BlockPos(4, 70, 4)
        );
        WorksiteRecord waiting = new WorksiteRecord(
                UUID.randomUUID(), Level.OVERWORLD, new BlockPos(30, 64, 30), tpl, owner,
                Optional.empty(), Direction.NORTH, false, ControllerState.WAITING_FOR_RESOURCES, 8, 20,
                new BlockPos(30, 65, 30), new BlockPos(34, 70, 34)
        );
        WorksiteRecord completed = new WorksiteRecord(
                UUID.randomUUID(), Level.OVERWORLD, new BlockPos(60, 64, 60), tpl, owner,
                Optional.empty(), Direction.NORTH, false, ControllerState.COMPLETED, 20, 20,
                new BlockPos(60, 65, 60), new BlockPos(64, 70, 64)
        );
        WorksiteRecord cancelled = new WorksiteRecord(
                UUID.randomUUID(), Level.OVERWORLD, new BlockPos(90, 64, 90), tpl, owner,
                Optional.empty(), Direction.NORTH, false, ControllerState.CANCELLED, 3, 20,
                new BlockPos(90, 65, 90), new BlockPos(94, 70, 94)
        );

        data.upsertWorksite(building);
        data.upsertWorksite(waiting);
        data.upsertWorksite(completed);
        data.upsertWorksite(cancelled);

        // Save, reload, clear tracker, and restore
        ConstructionSavedData reloaded = ConstructionSavedData.load(
                data.save(new CompoundTag(), RegistryAccess.EMPTY), RegistryAccess.EMPTY);
        ActiveReservationTracker.clearAll();
        assertEquals(0, ActiveReservationTracker.count());

        int restored = reloaded.restoreReservations(null);
        assertEquals(2, restored);
        assertEquals(2, ActiveReservationTracker.count());

        assertTrue(ActiveReservationTracker.isOverlapping(Level.OVERWORLD, building.toBoundingBox()));
        assertTrue(ActiveReservationTracker.isOverlapping(Level.OVERWORLD, waiting.toBoundingBox()));
        assertFalse(ActiveReservationTracker.isOverlapping(Level.OVERWORLD, completed.toBoundingBox()));
        assertFalse(ActiveReservationTracker.isOverlapping(Level.OVERWORLD, cancelled.toBoundingBox()));
    }

    @Test
    void fullSurvivalBuildWithRestartRecoveryConsumesExactFoldedMaterialsAndReleasesLocks() {
        BlueprintDefinition bp = foldedSurvivalBlueprint();
        TemplateRegistry.register(bp);

        FakeControllerWorld world = new FakeControllerWorld();
        ItemStackHandler supplyChest = new ItemStackHandler(6);
        // Supply enough for only the 2 cobblestone initially; door (1), bed (1), torch (2) added after restart
        supplyChest.setStackInSlot(0, new ItemStack(Items.COBBLESTONE, 2));
        world.adjacentInventories = List.of(supplyChest);

        ConstructionSavedData savedData = new ConstructionSavedData();
        BlockPos controllerPos = new BlockPos(0, 64, 0);
        ConstructionControllerBlockEntity controller = new ConstructionControllerBlockEntity(
                BlockEntityType.BARREL, controllerPos, Blocks.BARREL.defaultBlockState());
        controller.setAttachedSavedData(savedData);

        UUID owner = UUID.randomUUID();
        assertTrue(controller.assignAndStart(bp, Direction.NORTH, owner, false, world, null));
        assertEquals(1, savedData.listActiveWorksites().size());
        assertEquals(1, ActiveReservationTracker.count());

        // Tick 1: places 2 cobblestone, then hits door_lower with empty door supply -> WAITING_FOR_RESOURCES
        controller.tickWork(world, 32);
        assertEquals(ControllerState.WAITING_FOR_RESOURCES, controller.getState());
        assertEquals(2, controller.getCursorIndex());
        assertEquals(2, world.worldBlocks.size());
        assertTrue(supplyChest.getStackInSlot(0).isEmpty());

        WorksiteRecord syncedWaiting = savedData.findByControllerPos(Level.OVERWORLD, controllerPos).orElseThrow();
        assertEquals(ControllerState.WAITING_FOR_RESOURCES, syncedWaiting.state());
        assertEquals(2, syncedWaiting.cursorIndex());

        // Simulate full server shutdown & restart: serialize controller + SavedData and wipe memory tracker
        CompoundTag controllerNbt = controller.saveCustomOnly(RegistryAccess.EMPTY);
        CompoundTag savedDataNbt = savedData.save(new CompoundTag(), RegistryAccess.EMPTY);

        ActiveReservationTracker.clearAll();
        assertEquals(0, ActiveReservationTracker.count());

        ConstructionSavedData reloadedSavedData = ConstructionSavedData.load(savedDataNbt, RegistryAccess.EMPTY);
        assertEquals(1, reloadedSavedData.restoreReservations(null));
        assertEquals(1, ActiveReservationTracker.count(), "Spatial lock must be restored after server restart");

        ConstructionControllerBlockEntity restartedController = new ConstructionControllerBlockEntity(
                BlockEntityType.BARREL, controllerPos, Blocks.BARREL.defaultBlockState());
        restartedController.loadCustomOnly(controllerNbt, RegistryAccess.EMPTY);
        restartedController.setAttachedSavedData(reloadedSavedData);

        assertEquals(ControllerState.WAITING_FOR_RESOURCES, restartedController.getState());
        assertEquals(2, restartedController.getCursorIndex(), "Cursor must resume cleanly from 2");

        // Restock exact remaining folded items (1 oak door, 1 red bed, 2 torches) - NO extra cobblestone!
        supplyChest.setStackInSlot(1, new ItemStack(Items.OAK_DOOR, 1));
        supplyChest.setStackInSlot(2, new ItemStack(Items.RED_BED, 1));
        supplyChest.setStackInSlot(3, new ItemStack(Items.TORCH, 2));

        // Fast-forward cooldown -> transitions back to BUILDING
        for (int i = 0; i < ConstructionControllerBlockEntity.RESOURCE_RETRY_INTERVAL_TICKS; i++) {
            restartedController.tickWork(world, 32);
        }
        assertEquals(ControllerState.BUILDING, restartedController.getState());

        // Next tick places door (2 halves, 1 item), bed (2 parts, 1 item), 2 wall torches (2 items) -> COMPLETED
        restartedController.tickWork(world, 32);
        assertEquals(ControllerState.COMPLETED, restartedController.getState());
        assertEquals(restartedController.getTotalBlockCount(), restartedController.getCursorIndex());
        assertEquals(8, world.worldBlocks.size());

        // Verify exact survival consumption with zero remaining/duplicate items and full lock release
        for (int s = 0; s < supplyChest.getSlots(); s++) {
            assertTrue(supplyChest.getStackInSlot(s).isEmpty(), "Slot " + s + " should be completely consumed");
        }
        assertEquals(0, ActiveReservationTracker.count(), "Reservation lock must release after completion");
        assertTrue(reloadedSavedData.listActiveWorksites().isEmpty(), "Completed worksite must not remain active");
        assertEquals(ControllerState.COMPLETED,
                reloadedSavedData.getByJobId(restartedController.getReservationId()).orElseThrow().state());
    }

    @Test
    void economyCommandsRegisterAndExecuteMaterialsAndWorksites() throws Exception {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        ArchitectCommands.register(dispatcher);

        CapturingSource sink = new CapturingSource();
        CommandSourceStack opStack = createStack(sink, 2);
        CommandSourceStack nonOpStack = createStack(new CapturingSource(), 0);

        assertTrue(dispatcher.getRoot().getChild("charterwright").canUse(opStack));
        assertFalse(dispatcher.getRoot().getChild("charterwright").canUse(nonOpStack));
        assertNotNull(dispatcher.getRoot().getChild("charterwright").getChild("materials"));
        assertNotNull(dispatcher.getRoot().getChild("charterwright").getChild("worksites"));

        ParseResults<CommandSourceStack> matParse = dispatcher.parse("charterwright materials watchpost_starter", opStack);
        assertTrue(matParse.getExceptions().isEmpty());
        ParseResults<CommandSourceStack> wsParse = dispatcher.parse("charterwright worksites", opStack);
        assertTrue(wsParse.getExceptions().isEmpty());

        // Execute /charterwright materials watchpost_starter
        int itemTypes = dispatcher.execute("charterwright materials watchpost_starter", opStack);
        assertTrue(itemTypes > 0);
        assertTrue(sink.successMessages.stream().anyMatch(m -> m.contains("charterwright:watchpost_starter")));
        assertTrue(sink.successMessages.stream().anyMatch(m -> m.contains("minecraft:stone_bricks")));

        // Unknown template returns 0
        assertEquals(0, dispatcher.execute("charterwright materials missing_blueprint", opStack));
        assertTrue(sink.failureMessages.getLast().contains("Unknown template"));

        // Exercise ArchitectCommands.executeWorksites(src, data)
        ConstructionSavedData data = new ConstructionSavedData();
        sink.clear();
        assertEquals(1, ArchitectCommands.executeWorksites(opStack, data));
        assertTrue(sink.successMessages.getLast().contains("No active or waiting"));

        UUID owner = UUID.randomUUID();
        data.upsertWorksite(new WorksiteRecord(
                UUID.randomUUID(), Level.OVERWORLD, new BlockPos(12, 64, -8),
                ResourceLocation.fromNamespaceAndPath("charterwright", "watchpost_starter"),
                owner, Optional.empty(), Direction.NORTH, false, ControllerState.BUILDING,
                15, 30, new BlockPos(12, 65, -8), new BlockPos(14, 69, -6)
        ));
        data.upsertWorksite(new WorksiteRecord(
                UUID.randomUUID(), Level.OVERWORLD, new BlockPos(40, 64, 40),
                ResourceLocation.fromNamespaceAndPath("charterwright", "watchpost_starter"),
                owner, Optional.empty(), Direction.NORTH, false, ControllerState.COMPLETED,
                30, 30, new BlockPos(40, 65, 40), new BlockPos(42, 69, 42)
        ));

        sink.clear();
        assertEquals(1, ArchitectCommands.executeWorksites(opStack, data));
        assertTrue(sink.successMessages.stream().anyMatch(m ->
                m.contains("charterwright:watchpost_starter")
                        && m.contains("12, 64, -8")
                        && m.contains("BUILDING")
                        && m.contains("15/30")
                        && m.contains("50.0%")));
        assertFalse(sink.successMessages.stream().anyMatch(m -> m.contains("40, 64, 40")),
                "Completed worksites must not appear in /charterwright worksites");
    }

    private static BlueprintDefinition foldedSurvivalBlueprint() {
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        // 2 cobblestone (primary pass)
        blocks.put(new BlockPos(0, 0, 0), Blocks.COBBLESTONE.defaultBlockState());
        blocks.put(new BlockPos(1, 0, 0), Blocks.COBBLESTONE.defaultBlockState());
        // 1 door (2 halves -> 1 oak_door item, secondary pass)
        blocks.put(new BlockPos(0, 1, 0), Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        blocks.put(new BlockPos(0, 2, 0), Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        // 1 bed (2 parts -> 1 red_bed item, secondary pass)
        blocks.put(new BlockPos(1, 1, 0), Blocks.RED_BED.defaultBlockState().setValue(BedBlock.PART, BedPart.FOOT));
        blocks.put(new BlockPos(1, 1, 1), Blocks.RED_BED.defaultBlockState().setValue(BedBlock.PART, BedPart.HEAD));
        // 2 wall torches (2 torch items, secondary pass)
        blocks.put(new BlockPos(2, 1, 0), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.NORTH));
        blocks.put(new BlockPos(2, 2, 0), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.EAST));

        return new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("charterwright", "m4_folded_cabin"),
                "Folded Cabin",
                "test",
                new Vec3i(3, 3, 2),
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
        final List<String> successMessages = new ArrayList<>();
        final List<String> failureMessages = new ArrayList<>();

        void clear() {
            successMessages.clear();
            failureMessages.clear();
        }

        @Override
        public void sendSystemMessage(Component component) {
            String msg = component.getString();
            if (msg.startsWith("Unknown ") || msg.startsWith("Invalid ") || msg.startsWith("No server")) {
                failureMessages.add(msg);
            } else {
                successMessages.add(msg);
            }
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

    private static final class FakeControllerWorld
            implements StructuralSanitizer.WorldView, ConstructionControllerBlockEntity.ControllerWorldOps {
        final Map<BlockPos, BlockState> worldBlocks = new HashMap<>();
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
            return worldBlocks.getOrDefault(pos, Blocks.AIR.defaultBlockState());
        }

        @Override
        public boolean hasBlockEntity(BlockPos pos) {
            return getBlockState(pos).hasBlockEntity();
        }

        @Override
        public void applyApprovedClearing(List<BlockPos> clearablePositions) {
            for (BlockPos pos : clearablePositions) {
                worldBlocks.remove(pos.immutable());
            }
        }

        @Override
        public void setBlock(BlockPos pos, BlockState state) {
            BlockPos imm = pos.immutable();
            if (state.isAir()) {
                worldBlocks.remove(imm);
            } else {
                worldBlocks.put(imm, state);
            }
        }

        @Override
        public List<IItemHandler> getAdjacentInventories() {
            return adjacentInventories;
        }
    }
}
