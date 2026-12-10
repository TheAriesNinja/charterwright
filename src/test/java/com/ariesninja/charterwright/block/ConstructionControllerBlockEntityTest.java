package com.ariesninja.charterwright.block;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.FoundationMode;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.blueprint.MirrorMode;
import com.ariesninja.charterwright.engine.ActiveReservationTracker;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.ariesninja.charterwright.registry.CWBlockEntities;
import com.ariesninja.charterwright.registry.CWBlocks;
import com.ariesninja.charterwright.registry.CWItems;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ConstructionControllerBlockEntityTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ConstructionControllerBlockEntity newController(BlockPos pos) {
        return new ConstructionControllerBlockEntity(
                BlockEntityType.BARREL,
                pos,
                Blocks.BARREL.defaultBlockState()
        );
    }

    @BeforeEach
    @AfterEach
    void resetState() {
        ActiveReservationTracker.clearAll();
        TemplateRegistry.registerDefaults();
    }

    @Test
    void survivalLifecycleHaltsOnResourceShortageThrottlesScansAndResumesToCompletion() {
        BlueprintDefinition bp = survivalSampleBlueprint();
        TemplateRegistry.register(bp);

        FakeControllerWorld world = new FakeControllerWorld();
        ItemStackHandler supplyChest = new ItemStackHandler(4);
        // Supply 2 cobblestone (enough for 2 of 3 cobblestone) and 1 oak door
        supplyChest.setStackInSlot(0, new ItemStack(Items.COBBLESTONE, 2));
        supplyChest.setStackInSlot(1, new ItemStack(Items.OAK_DOOR, 1));
        world.adjacentInventories = List.of(supplyChest);

        BlockPos controllerPos = new BlockPos(0, 64, 0);
        ConstructionControllerBlockEntity controller = newController(controllerPos);
        assertEquals(ControllerState.IDLE, controller.getState());

        UUID owner = UUID.randomUUID();
        assertTrue(controller.assignAndStart(bp, Direction.NORTH, owner, false, world, null));
        assertEquals(ControllerState.BUILDING, controller.getState());
        assertEquals(1, ActiveReservationTracker.count());
        assertEquals(5, controller.getTotalBlockCount());
        assertEquals(3, controller.getRemainingMaterials().get(Items.COBBLESTONE));
        assertEquals(1, controller.getRemainingMaterials().get(Items.OAK_DOOR));

        // Tick 1 (budget 32): places 2 cobblestone, runs out on 3rd cobblestone -> WAITING_FOR_RESOURCES
        controller.tickWork(world, 32);
        assertEquals(ControllerState.WAITING_FOR_RESOURCES, controller.getState());
        assertEquals(2, controller.getCursorIndex());
        assertEquals(2, world.placedCount());
        assertEquals(1, controller.getRemainingMaterials().get(Items.COBBLESTONE));
        assertEquals(1, controller.getRemainingMaterials().get(Items.OAK_DOOR));
        assertTrue(supplyChest.getStackInSlot(0).isEmpty());
        assertEquals(1, supplyChest.getStackInSlot(1).getCount());

        // Throttling verification: next 19 ticks perform zero inventory queries
        int queriesAfterHalt = world.inventoryQueries;
        for (int i = 0; i < 19; i++) {
            controller.tickWork(world, 32);
            assertEquals(ControllerState.WAITING_FOR_RESOURCES, controller.getState());
        }
        assertEquals(queriesAfterHalt, world.inventoryQueries,
                "WAITING_FOR_RESOURCES must throttle inventory scans for 20 ticks");

        // Tick 20 scans and sees cobblestone still missing -> stays WAITING_FOR_RESOURCES
        controller.tickWork(world, 32);
        assertEquals(queriesAfterHalt + 1, world.inventoryQueries);
        assertEquals(ControllerState.WAITING_FOR_RESOURCES, controller.getState());

        // Fast-forward 20 ticks with replenished cobblestone -> transitions back to BUILDING on 20th tick
        supplyChest.setStackInSlot(0, new ItemStack(Items.COBBLESTONE, 1));
        for (int i = 0; i < ConstructionControllerBlockEntity.RESOURCE_RETRY_INTERVAL_TICKS; i++) {
            controller.tickWork(world, 32);
        }
        assertEquals(ControllerState.BUILDING, controller.getState());

        // Next tick consumes remaining 1 cobblestone + 1 oak door (shared across LOWER & UPPER halves) and completes
        controller.tickWork(world, 32);
        assertEquals(ControllerState.COMPLETED, controller.getState());
        assertEquals(5, controller.getCursorIndex());
        assertTrue(controller.getRemainingMaterials().isEmpty());
        assertEquals(0, ActiveReservationTracker.count(), "Reservation must release on completion");
        assertTrue(supplyChest.getStackInSlot(0).isEmpty());
        assertTrue(supplyChest.getStackInSlot(1).isEmpty());
    }

    @Test
    void creativeBypassBuildsWithEmptyInventoriesAndReleasesReservation() {
        BlueprintDefinition bp = survivalSampleBlueprint();
        FakeControllerWorld world = new FakeControllerWorld();
        world.adjacentInventories = List.of(); // empty

        ConstructionControllerBlockEntity controller = newController(new BlockPos(10, 64, 10));

        assertTrue(controller.assignAndStart(bp, Direction.EAST, UUID.randomUUID(), true, world, null));
        assertTrue(controller.isCreativeBypass());
        assertEquals(ControllerState.BUILDING, controller.getState());
        assertEquals(1, ActiveReservationTracker.count());

        controller.tickWork(world, 32);
        assertEquals(ControllerState.COMPLETED, controller.getState());
        assertEquals(5, world.placedCount());
        assertEquals(0, ActiveReservationTracker.count());
    }

    @Test
    void territoryProtectionRejectsUnauthorizedPlayerAndBreakCancelsAndReleases() {
        BlueprintDefinition bp = survivalSampleBlueprint();
        CharterSavedData settlements = new CharterSavedData();
        UUID owner = UUID.randomUUID();
        UUID outsider = UUID.randomUUID();
        SettlementManager.foundSettlement(settlements, "Citadel", owner, Level.OVERWORLD, new BlockPos(0, 64, 0));

        FakeControllerWorld world = new FakeControllerWorld();
        ConstructionControllerBlockEntity controller = newController(new BlockPos(2, 64, 2));

        assertFalse(controller.assignAndStart(bp, Direction.NORTH, outsider, false, world, settlements));
        assertEquals(ControllerState.IDLE, controller.getState());
        assertNotNull(controller.getLastFailureReason());
        assertTrue(controller.getLastFailureReason().contains("Citadel"));
        assertEquals(0, ActiveReservationTracker.count());

        // Authorized owner starts successfully, then breaking controller cancels & releases reservation without eating chest items
        ItemStackHandler chest = new ItemStackHandler(1);
        chest.setStackInSlot(0, new ItemStack(Items.COBBLESTONE, 1));
        world.adjacentInventories = List.of(chest);

        assertTrue(controller.assignAndStart(bp, Direction.NORTH, owner, false, world, settlements));
        assertEquals(1, ActiveReservationTracker.count());

        controller.tickWork(world, 1); // places 1 cobblestone, consumes 1 from chest
        assertEquals(1, controller.getCursorIndex());
        assertTrue(chest.getStackInSlot(0).isEmpty());

        controller.cancelAndRelease();
        assertEquals(ControllerState.CANCELLED, controller.getState());
        assertEquals(0, ActiveReservationTracker.count(), "Break/cancel must release active reservation");
    }

    @Test
    void nbtRoundTripPreservesControllerStateCursorAndRemainingMaterials() {
        BlueprintDefinition bp = survivalSampleBlueprint();
        TemplateRegistry.register(bp);

        FakeControllerWorld world = new FakeControllerWorld();
        ItemStackHandler chest = new ItemStackHandler(2);
        chest.setStackInSlot(0, new ItemStack(Items.COBBLESTONE, 1));
        world.adjacentInventories = List.of(chest);

        UUID owner = UUID.randomUUID();
        CharterSavedData settlements = new CharterSavedData();
        var founded = SettlementManager.foundSettlement(
                settlements, "Harbor", owner, Level.OVERWORLD, new BlockPos(0, 64, 0)).settlement();
        assertNotNull(founded);

        ConstructionControllerBlockEntity original = newController(new BlockPos(0, 64, 0));
        assertTrue(original.assignAndStart(bp, Direction.SOUTH, owner, false, world, settlements));
        original.tickWork(world, 32); // places 1 stone, then halts on missing 2nd stone
        assertEquals(ControllerState.WAITING_FOR_RESOURCES, original.getState());

        CompoundTag tag = new CompoundTag();
        original.saveAdditional(tag, RegistryAccess.EMPTY);

        ConstructionControllerBlockEntity loaded = newController(new BlockPos(0, 64, 0));
        loaded.loadAdditional(tag, RegistryAccess.EMPTY);

        assertEquals(ControllerState.WAITING_FOR_RESOURCES, loaded.getState());
        assertEquals(bp.id(), loaded.getBlueprintId());
        assertEquals(owner, loaded.getOwnerUuid());
        assertEquals(founded.settlementId(), loaded.getSettlementId());
        assertEquals(Direction.SOUTH, loaded.getFacing());
        assertFalse(loaded.isCreativeBypass());
        assertEquals(1, loaded.getCursorIndex());
        assertEquals(5, loaded.getTotalBlockCount());
        assertEquals(2, loaded.getRemainingMaterials().get(Items.COBBLESTONE));
        assertEquals(1, loaded.getRemainingMaterials().get(Items.OAK_DOOR));
        assertEquals(original.getBuildOrigin(), loaded.getBuildOrigin());
    }

    @Test
    void buildAnchorOffsetsOutwardAtGroundLevelAndNeverOverlapsControllerAcrossAllFacingsAndMirrors() {
        BlueprintDefinition asymmetric = asymmetricSampleBlueprint();
        BlockPos controllerPos = new BlockPos(20, 70, -15);
        List<BlueprintDefinition> blueprints = List.of(survivalSampleBlueprint(), asymmetric);

        for (BlueprintDefinition bp : blueprints) {
            for (Direction facing : List.of(Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST)) {
                for (MirrorMode mirror : MirrorMode.values()) {
                    FakeControllerWorld world = new FakeControllerWorld();
                    // Controller itself sits on a container/BlockEntity at controllerPos — must NEVER block or be overwritten
                    world.worldBlocks.put(controllerPos, Blocks.BARREL.defaultBlockState());
                    // Ground clutter adjacent in front — SURFACE_CLEARING clears clutter without touching controllerPos
                    BlockPos anchor = ConstructionControllerBlockEntity.computeBuildAnchor(controllerPos, facing);
                    assertEquals(controllerPos.getY(), anchor.getY(), "Anchor must stay at ground level Y");
                    assertEquals(controllerPos.relative(facing.getOpposite(), 1), anchor);
                    world.worldBlocks.put(anchor, Blocks.SHORT_GRASS.defaultBlockState());

                    ConstructionControllerBlockEntity controller = newController(controllerPos);
                    assertTrue(
                            controller.assignAndStart(
                                    bp,
                                    facing,
                                    mirror,
                                    TerrainPolicy.SURFACE_CLEARING,
                                    UUID.randomUUID(),
                                    true,
                                    world,
                                    null
                            ),
                            () -> "Expected assignAndStart to succeed for " + bp.id() + " facing=" + facing + " mirror=" + mirror
                                    + " reason=" + controller.getLastFailureReason()
                    );

                    BoundingBox bounds = controller.getActiveBounds();
                    assertNotNull(bounds);
                    assertEquals(controllerPos.getY(), bounds.minY(),
                            "Footprint base must align with controller ground level Y");
                    assertFalse(bounds.isInside(controllerPos),
                            () -> "Footprint " + bounds + " must never contain controllerPos " + controllerPos
                                    + " (facing=" + facing + ", mirror=" + mirror + ")");

                    switch (facing) {
                        case NORTH -> assertTrue(controllerPos.getZ() < bounds.minZ(),
                                "NORTH facing must place structure entirely in +Z ahead of controller");
                        case SOUTH -> assertTrue(controllerPos.getZ() > bounds.maxZ(),
                                "SOUTH facing must place structure entirely in -Z ahead of controller");
                        case EAST -> assertTrue(controllerPos.getX() > bounds.maxX(),
                                "EAST facing must place structure entirely in -X ahead of controller");
                        case WEST -> assertTrue(controllerPos.getX() < bounds.minX(),
                                "WEST facing must place structure entirely in +X ahead of controller");
                    }

                    controller.tickWork(world, 64);
                    assertEquals(ControllerState.COMPLETED, controller.getState());
                    assertEquals(Blocks.BARREL, world.getBlockState(controllerPos).getBlock(),
                            "Controller position must remain untouched after clearing & placement");
                    assertEquals(0, ActiveReservationTracker.count());
                }
            }
        }
    }

    @Test
    void registryHoldersAndJsonAssetsAreValid() throws Exception {
        ResourceLocation expectedId = ResourceLocation.fromNamespaceAndPath("charterwright", "construction_controller");
        assertEquals(expectedId, CWBlocks.CONSTRUCTION_CONTROLLER.getId());
        assertEquals(expectedId, CWItems.CONSTRUCTION_CONTROLLER.getId());
        assertEquals(expectedId, CWBlockEntities.CONSTRUCTION_CONTROLLER.getId());

        List<String> paths = List.of(
                "assets/charterwright/blockstates/construction_controller.json",
                "assets/charterwright/models/block/construction_controller.json",
                "assets/charterwright/models/item/construction_controller.json",
                "assets/charterwright/lang/en_us.json",
                "data/charterwright/loot_table/blocks/construction_controller.json",
                "data/minecraft/tags/block/mineable/pickaxe.json"
        );
        for (String path : paths) {
            try (InputStream stream = getClass().getClassLoader().getResourceAsStream(path)) {
                assertNotNull(stream, "Missing classpath resource: " + path);
                JsonElement el = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
                assertTrue(el.isJsonObject(), "Expected JSON object in " + path);
            }
        }

        try (InputStream langStream = getClass().getClassLoader().getResourceAsStream("assets/charterwright/lang/en_us.json")) {
            assertNotNull(langStream);
            JsonObject lang = JsonParser.parseReader(new InputStreamReader(langStream, StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals("Construction Controller", lang.get("block.charterwright.construction_controller").getAsString());
            assertEquals("Construction Controller", lang.get("item.charterwright.construction_controller").getAsString());
        }
    }

    private static BlueprintDefinition asymmetricSampleBlueprint() {
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 3; z++) {
                blocks.put(new BlockPos(x, 0, z), Blocks.STONE_BRICKS.defaultBlockState());
            }
        }
        blocks.put(new BlockPos(2, 1, 0), Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        blocks.put(new BlockPos(2, 2, 0), Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));

        return new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("charterwright", "ctrl_asymmetric"),
                "Asymmetric Sample",
                "test",
                new Vec3i(5, 3, 3),
                new BlockPos(2, 0, 1),
                Direction.NORTH,
                TerrainPolicy.SURFACE_CLEARING,
                FoundationMode.NONE,
                blocks,
                Map.of()
        );
    }

    private static BlueprintDefinition survivalSampleBlueprint() {
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        blocks.put(new BlockPos(0, 0, 0), Blocks.COBBLESTONE.defaultBlockState());
        blocks.put(new BlockPos(1, 0, 0), Blocks.COBBLESTONE.defaultBlockState());
        blocks.put(new BlockPos(2, 0, 0), Blocks.COBBLESTONE.defaultBlockState());
        blocks.put(new BlockPos(0, 1, 0), Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        blocks.put(new BlockPos(0, 2, 0), Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));

        return new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("charterwright", "ctrl_sample"),
                "Controller Sample",
                "test",
                new Vec3i(3, 3, 1),
                BlockPos.ZERO,
                Direction.NORTH,
                TerrainPolicy.STRICT_AIR_ONLY,
                FoundationMode.NONE,
                blocks,
                Map.of()
        );
    }

    private static final class FakeControllerWorld
            implements StructuralSanitizer.WorldView, ConstructionControllerBlockEntity.ControllerWorldOps {
        final Map<BlockPos, BlockState> worldBlocks = new HashMap<>();
        List<IItemHandler> adjacentInventories = List.of();
        int inventoryQueries = 0;

        int placedCount() {
            return worldBlocks.size();
        }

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
            inventoryQueries++;
            return adjacentInventories;
        }
    }
}
