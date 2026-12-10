package com.ariesninja.charterwright;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.FoundationMode;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity;
import com.ariesninja.charterwright.block.ControllerState;
import com.ariesninja.charterwright.blueprint.BlueprintShareCodec;
import com.ariesninja.charterwright.blueprint.BlueprintTransformer;
import com.ariesninja.charterwright.blueprint.MirrorMode;
import com.ariesninja.charterwright.blueprint.PaletteRemapper;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.command.ArchitectCommands;
import com.ariesninja.charterwright.engine.ActiveReservationTracker;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.ariesninja.charterwright.entity.BuilderNpcEntity;
import com.ariesninja.charterwright.entity.BuilderState;
import com.ariesninja.charterwright.entity.BuilderWorkStage;
import com.ariesninja.charterwright.entity.goal.BuilderWorksiteGoal;
import com.ariesninja.charterwright.item.BlueprintBookSelection;
import com.ariesninja.charterwright.network.ImportBlueprintPayload;
import com.mojang.brigadier.CommandDispatcher;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.StairBlock;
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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies Charterwright v1.2.0 (Milestone 2):
 * 1. Rotation & Mirroring on directional stairs, doors, beds, furnaces, chests, lanterns
 * 2. Offline Regional Palettes (Oak & Cobble, Spruce & Deepslate, Birch & Sandstone, Dark Oak & Stone Brick)
 * 3. Live Phase/Progress tracking, Cancel/Deconstruct teardown order, and Supply Chest links
 * 4. Builder NPC work stages (Clearing/Foundation/Building/Furnishing) & nudge/teleport stuck recovery
 * 5. Blueprint JSON / CW1 share code export & import
 */
class Milestone120FeaturesTest {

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
    void directionalStatesTransformCleanlyAcrossRotationsAndMirrors() {
        BlueprintDefinition furnished = sampleFurnishedBlueprint();

        for (Rotation rot : Rotation.values()) {
            for (Mirror mirror : Mirror.values()) {
                BlueprintDefinition transformed = BlueprintTransformer.transform(furnished, rot, mirror);
                assertEquals(furnished.blocks().size(), transformed.blocks().size());

                // Verify every bed still forms a valid FOOT -> HEAD pair aligned with its transformed facing
                List<Map.Entry<BlockPos, BlockState>> bedFeet = transformed.blocks().entrySet().stream()
                        .filter(e -> e.getValue().getBlock() instanceof BedBlock
                                && e.getValue().getValue(BedBlock.PART) == BedPart.FOOT)
                        .toList();
                assertEquals(1, bedFeet.size());
                BlockPos footPos = bedFeet.getFirst().getKey();
                Direction bedFacing = bedFeet.getFirst().getValue().getValue(BedBlock.FACING);
                BlockState headState = transformed.blocks().get(footPos.relative(bedFacing));
                assertNotNull(headState, "Missing bed head after rot=" + rot + " mirror=" + mirror);
                assertTrue(headState.getBlock() instanceof BedBlock);
                assertEquals(BedPart.HEAD, headState.getValue(BedBlock.PART));
                assertEquals(bedFacing, headState.getValue(BedBlock.FACING));

                // Verify doors preserve matching lower/upper facing and blocks
                BlockPos lowerDoorPos = transformed.blocks().entrySet().stream()
                        .filter(e -> e.getValue().getBlock() instanceof DoorBlock
                                && e.getValue().getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER)
                        .map(Map.Entry::getKey)
                        .findFirst()
                        .orElseThrow();
                BlockState lowerDoor = transformed.blocks().get(lowerDoorPos);
                BlockState upperDoor = transformed.blocks().get(lowerDoorPos.above());
                assertNotNull(upperDoor);
                assertEquals(DoubleBlockHalf.UPPER, upperDoor.getValue(DoorBlock.HALF));
                assertEquals(lowerDoor.getValue(DoorBlock.FACING), upperDoor.getValue(DoorBlock.FACING));

                // Verify stairs, furnace, chest, and hanging lantern exist with valid properties
                assertTrue(transformed.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof StairBlock));
                assertTrue(transformed.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof FurnaceBlock));
                assertTrue(transformed.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof ChestBlock));
                assertTrue(transformed.blocks().values().stream().anyMatch(
                        s -> s.getBlock() instanceof LanternBlock && s.getValue(LanternBlock.HANGING)));
            }
        }
    }

    @Test
    void regionalPalettesRemapStructuralBlocksWhilePreservingInteriorsAndRoundTrippingSelection() {
        BlueprintDefinition base = sampleFurnishedBlueprint();

        BlueprintDefinition oakCobble = PaletteRemapper.apply(base, RegionalPalette.OAK_COBBLE);
        assertTrue(oakCobble.blocks().values().stream().anyMatch(s -> s.is(Blocks.OAK_PLANKS)));
        assertTrue(oakCobble.blocks().values().stream().anyMatch(s -> s.is(Blocks.COBBLESTONE)));

        BlueprintDefinition spruceDeepslate = PaletteRemapper.apply(base, RegionalPalette.SPRUCE_DEEPSLATE);
        assertTrue(spruceDeepslate.blocks().values().stream().anyMatch(s -> s.is(Blocks.SPRUCE_PLANKS)));
        assertTrue(spruceDeepslate.blocks().values().stream().anyMatch(s -> s.is(Blocks.DEEPSLATE_BRICKS)));

        BlueprintDefinition birchSandstone = PaletteRemapper.apply(base, RegionalPalette.BIRCH_SANDSTONE);
        assertTrue(birchSandstone.blocks().values().stream().anyMatch(s -> s.is(Blocks.BIRCH_PLANKS)));
        assertTrue(birchSandstone.blocks().values().stream().anyMatch(s -> s.is(Blocks.SANDSTONE)));

        BlueprintDefinition darkOakStone = PaletteRemapper.apply(base, RegionalPalette.DARK_OAK_STONE_BRICK);
        assertTrue(darkOakStone.blocks().values().stream().anyMatch(s -> s.is(Blocks.DARK_OAK_PLANKS)));
        assertTrue(darkOakStone.blocks().values().stream().anyMatch(s -> s.is(Blocks.STONE_BRICKS)));

        // Functional blocks remain untouched across all palettes
        for (BlueprintDefinition themed : List.of(oakCobble, spruceDeepslate, birchSandstone, darkOakStone)) {
            assertTrue(themed.blocks().values().stream().anyMatch(s -> s.is(Blocks.RED_BED)));
            assertTrue(themed.blocks().values().stream().anyMatch(s -> s.is(Blocks.CRAFTING_TABLE)));
            assertTrue(themed.blocks().values().stream().anyMatch(s -> s.is(Blocks.FURNACE)));
            assertTrue(themed.blocks().values().stream().anyMatch(s -> s.is(Blocks.CHEST)));
            assertTrue(themed.blocks().values().stream().anyMatch(s -> s.is(Blocks.LANTERN)));
        }

        // BlueprintBookSelection round-trips palette in NBT and StreamCodec
        BlueprintBookSelection sel = BlueprintBookSelection.DEFAULT
                .rotateClockwise()
                .cycleMirror()
                .withPalette(RegionalPalette.BIRCH_SANDSTONE);
        BlueprintBookSelection fromTag = BlueprintBookSelection.fromTag(sel.toTag());
        assertEquals(sel, fromTag);

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        BlueprintBookSelection.STREAM_CODEC.encode(buf, sel);
        BlueprintBookSelection decoded = BlueprintBookSelection.STREAM_CODEC.decode(buf);
        assertEquals(sel, decoded);
        buf.release();
    }

    @Test
    void controllerTracksLivePhasesDeconstructsCleanlyAndConsumesLinkedSupply() {
        BlueprintDefinition bp = sampleFurnishedBlueprint();
        TemplateRegistry.register(bp);

        FakeWorld world = new FakeWorld();
        BlockPos controllerPos = new BlockPos(0, 64, 0);
        // Above-grade log to trigger Clearing, plus 1-deep pit under corner to trigger Foundation
        world.blocks.put(new BlockPos(-1, 64, 1), Blocks.OAK_LOG.defaultBlockState());
        for (int x = -2; x <= 2; x++) {
            for (int z = 1; z <= 5; z++) {
                world.blocks.put(new BlockPos(x, 62, z), Blocks.STONE.defaultBlockState());
                if (!(x == -2 && z == 1)) {
                    world.blocks.put(new BlockPos(x, 63, z), Blocks.GRASS_BLOCK.defaultBlockState());
                }
            }
        }

        ConstructionControllerBlockEntity controller = new ConstructionControllerBlockEntity(
                BlockEntityType.BARREL, controllerPos, Blocks.BARREL.defaultBlockState());

        // Internal controller inventory holds stone/oak + external chest holds furnace/chest/bed/door/lantern
        controller.getInternalInventory().setStackInSlot(0, new ItemStack(Blocks.DEEPSLATE_BRICKS, 64));
        controller.getInternalInventory().setStackInSlot(1, new ItemStack(Blocks.SPRUCE_PLANKS, 64));
        ItemStackHandler linkedChest = new ItemStackHandler(8);
        linkedChest.setStackInSlot(0, new ItemStack(Blocks.SPRUCE_STAIRS, 16));
        linkedChest.setStackInSlot(1, new ItemStack(Blocks.SPRUCE_DOOR, 2));
        linkedChest.setStackInSlot(2, new ItemStack(Items.RED_BED, 1));
        linkedChest.setStackInSlot(3, new ItemStack(Blocks.CRAFTING_TABLE, 1));
        linkedChest.setStackInSlot(4, new ItemStack(Blocks.FURNACE, 1));
        linkedChest.setStackInSlot(5, new ItemStack(Blocks.CHEST, 1));
        linkedChest.setStackInSlot(6, new ItemStack(Blocks.LANTERN, 1));
        world.inventories = List.of(controller.getInternalInventory(), linkedChest);

        assertTrue(controller.linkSupplyContainer(new BlockPos(4, 64, 0)));
        assertFalse(controller.linkSupplyContainer(new BlockPos(40, 64, 0)));

        assertTrue(controller.assignAndStart(
                bp, Direction.NORTH, MirrorMode.NONE, TerrainPolicy.SURFACE_CLEARING,
                RegionalPalette.SPRUCE_DEEPSLATE,
                UUID.randomUUID(), false, world, null, true, 4, Blocks.DIRT.defaultBlockState()
        ));

        // Phase 1: SITE_PREP (Clearing & Foundation)
        assertEquals(ControllerState.SITE_PREP, controller.getState());
        assertEquals(BuilderWorkStage.CLEARING, controller.getCurrentWorkStage());
        assertTrue(controller.formatStatusSummary(world.inventories).contains("Phase: Clearing"));

        controller.tickWork(world, 1); // Clears log at (-1,64,1); next op is foundation fill at (-2,63,1)
        assertEquals(BuilderWorkStage.FOUNDATION, controller.getCurrentWorkStage());
        controller.tickWork(world, 8);
        assertEquals(ControllerState.BUILDING, controller.getState());
        assertEquals(BuilderWorkStage.BUILDING, controller.getCurrentWorkStage());

        // Advance through Pass 1 structural blocks into Pass 2 furnishing
        controller.tickWork(world, controller.getPrimaryPassCount());
        assertEquals(BuilderWorkStage.FURNISHING, controller.getCurrentWorkStage());
        assertTrue(controller.formatStatusSummary(world.inventories).contains("Phase: Furnishing"));

        // Finish full build
        controller.tickWork(world, 128);
        assertEquals(ControllerState.COMPLETED, controller.getState());
        assertEquals(0, ActiveReservationTracker.count());

        // Trigger Cancel/Deconstruct on completed structure -> removes Pass 2 then Pass 1 top-down
        assertTrue(controller.startCancelOrDeconstruct());
        assertEquals(ControllerState.DECONSTRUCTING, controller.getState());
        assertEquals(1, ActiveReservationTracker.count(), "Teardown must re-hold spatial lock");

        int totalDeconstruct = controller.getDeconstructTotalCount();
        assertEquals(bp.blocks().size(), totalDeconstruct);

        List<BlockPos> removalOrder = new ArrayList<>();
        FakeWorld spyWorld = new FakeWorld() {
            {
                this.blocks.putAll(world.blocks);
            }

            @Override
            public void setBlock(BlockPos pos, BlockState state) {
                if (state.isAir()) {
                    removalOrder.add(pos.immutable());
                }
                super.setBlock(pos, state);
            }
        };

        int guard = 0;
        while (controller.getState() == ControllerState.DECONSTRUCTING && guard++ < 50) {
            controller.tickWork(spyWorld, 5);
        }
        assertEquals(ControllerState.CANCELLED, controller.getState());
        assertEquals(0, ActiveReservationTracker.count());
        assertEquals(totalDeconstruct, removalOrder.size());

        // Verify Pass 2 furnishings (lantern/door/bed) were removed before foundation y=64 structural blocks
        int lanternIdx = -1;
        int firstFloorBlockIdx = Integer.MAX_VALUE;
        for (int i = 0; i < removalOrder.size(); i++) {
            BlockState orig = world.getBlockState(removalOrder.get(i));
            if (orig.getBlock() instanceof LanternBlock || orig.getBlock() instanceof DoorBlock) {
                lanternIdx = Math.max(lanternIdx, i);
            } else if (removalOrder.get(i).getY() == 64 && !orig.isAir()) {
                firstFloorBlockIdx = Math.min(firstFloorBlockIdx, i);
            }
        }
        assertTrue(lanternIdx >= 0 && firstFloorBlockIdx < Integer.MAX_VALUE);
        assertTrue(lanternIdx < firstFloorBlockIdx,
                "Pass 2 attachments/doors/lanterns must deconstruct before Pass 1 floor blocks");
    }

    @Test
    void builderNpcTracksStageAndNudgesBeforeRelocatingWhenStuck() {
        UUID jobId = UUID.randomUUID();
        BlockPos controllerPos = new BlockPos(0, 64, 0);
        BlockPos targetPos = new BlockPos(20, 64, 20);
        BuilderState[] stateHolder = new BuilderState[]{BuilderState.MOVING_TO_SITE};
        BuilderWorkStage[] stageHolder = new BuilderWorkStage[]{BuilderWorkStage.IDLE};
        int[] stuckHolder = new int[]{0};
        int[] nudgeCount = new int[]{0};
        int[] teleportCount = new int[]{0};

        BuilderNpcEntity.BuilderNpcData data = new BuilderNpcEntity.BuilderNpcData();
        data.setWorkStage(BuilderWorkStage.FURNISHING);
        CompoundTag tag = new CompoundTag();
        data.writeToNbt(tag);
        BuilderNpcEntity.BuilderNpcData reloadedData = new BuilderNpcEntity.BuilderNpcData();
        reloadedData.readFromNbt(tag);
        assertEquals(BuilderWorkStage.FURNISHING, reloadedData.getWorkStage());
        assertTrue(reloadedData.formatStatusMessage().contains("Stage: Furnishing"));

        BuilderWorksiteGoal.WorksiteActor actor = new BuilderWorksiteGoal.WorksiteActor() {
            @Override public UUID getAssignedJobId() { return jobId; }
            @Override public BlockPos getAssignedControllerPos() { return controllerPos; }
            @Override public BuilderState getBuilderState() { return stateHolder[0]; }
            @Override public void setBuilderState(BuilderState state) { stateHolder[0] = state; }
            @Override public int getStuckTicks() { return stuckHolder[0]; }
            @Override public void setStuckTicks(int ticks) { stuckHolder[0] = ticks; }
            @Override public void clearWorksiteAssignment() {}
            @Override public Vec3 position() { return new Vec3(0.5D, 64.0D, 0.5D); }
            @Override public boolean isPositionLoaded(BlockPos pos) { return true; }
            @Override public BuilderWorksiteGoal.ControllerSnapshot inspectController(BlockPos pos) {
                return new BuilderWorksiteGoal.ControllerSnapshot(
                        ControllerState.BUILDING, targetPos, BuilderWorkStage.FURNISHING);
            }
            @Override public void moveTo(double x, double y, double z, double speed) {}
            @Override public void stopNavigation() {}
            @Override public void lookAt(BlockPos target) {}
            @Override public void performWorkAnimation(BlockPos target) {}
            @Override public void setWorkStage(BuilderWorkStage stage) { stageHolder[0] = stage; }
            @Override public void nudgeToward(BlockPos target) { nudgeCount[0]++; }
            @Override public Optional<BlockPos> findSafePerimeterStandPos(BlockPos center) {
                return Optional.of(new BlockPos(19, 64, 20));
            }
            @Override public void teleportToSafe(BlockPos standPos) { teleportCount[0]++; }
        };

        BuilderWorksiteGoal goal = new BuilderWorksiteGoal(actor, 1.0D);
        assertTrue(goal.canUse());
        goal.start();

        for (int t = 1; t < BuilderWorksiteGoal.STUCK_NUDGE_THRESHOLD_TICKS; t++) {
            goal.tick();
        }
        assertEquals(BuilderWorkStage.FURNISHING, stageHolder[0]);
        assertEquals(0, nudgeCount[0]);
        assertEquals(0, teleportCount[0]);

        goal.tick(); // Tick 40 -> intermediate nudge recovery
        assertEquals(1, nudgeCount[0]);
        assertEquals(0, teleportCount[0]);

        for (int t = 40; t < BuilderWorksiteGoal.STUCK_TELEPORT_THRESHOLD_TICKS; t++) {
            goal.tick();
        }
        assertEquals(1, teleportCount[0], "Persistent obstruction escalates to safe perimeter relocation at tick 100");
    }

    @Test
    void blueprintShareCodecAndCommandsExportAndImportDesignsCleanly() throws Exception {
        BlueprintDefinition original = sampleFurnishedBlueprint();
        TemplateRegistry.register(original);

        // JSON + file export/import round-trip
        String jsonText = BlueprintShareCodec.exportToJson(original);
        BlueprintDefinition fromJson = BlueprintShareCodec.importFromJson(
                ResourceLocation.fromNamespaceAndPath("charterwright", "json_copy"), jsonText);
        assertEquals(original.size(), fromJson.size());
        assertEquals(original.blocks().size(), fromJson.blocks().size());

        Path tempFile = Files.createTempFile("cw_share_test_", ".json");
        try {
            BlueprintShareCodec.exportToFile(original, tempFile);
            BlueprintDefinition fromFile = BlueprintShareCodec.importFromFile(
                    ResourceLocation.fromNamespaceAndPath("charterwright", "file_copy"), tempFile);
            assertEquals(original.blocks().size(), fromFile.blocks().size());
        } finally {
            Files.deleteIfExists(tempFile);
        }

        // Compact CW1 share code round-trip
        String shareCode = BlueprintShareCodec.encodeShareCode(original);
        assertTrue(shareCode.startsWith(BlueprintShareCodec.SHARE_PREFIX));
        BlueprintDefinition fromShare = BlueprintShareCodec.decodeShareCode(
                ResourceLocation.fromNamespaceAndPath("charterwright", "shared_copy"), shareCode);
        assertEquals(original.displayName(), fromShare.displayName());
        assertEquals(original.blocks().size(), fromShare.blocks().size());

        // Reject malformed share code cleanly
        assertThrows(IllegalArgumentException.class, () ->
                BlueprintShareCodec.decodeShareCode(
                        ResourceLocation.fromNamespaceAndPath("charterwright", "bad"), "INVALID:not_cw1"));

        ImportBlueprintPayload payload = new ImportBlueprintPayload("My Cozy Hut!", shareCode);
        assertEquals("my_cozy_hut", payload.name());

        // Command round-trip (/charterwright import <name> <share_code>)
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        ArchitectCommands.register(dispatcher);
        List<String> feedback = new ArrayList<>();
        CommandSourceStack source = new CommandSourceStack(
                new net.minecraft.commands.CommandSource() {
                    @Override public void sendSystemMessage(Component component) { feedback.add(component.getString()); }
                    @Override public boolean acceptsSuccess() { return true; }
                    @Override public boolean acceptsFailure() { return true; }
                    @Override public boolean shouldInformAdmins() { return false; }
                },
                Vec3.ZERO, Vec2.ZERO, null, 2,
                "Tester", Component.literal("Tester"), null, null
        );
        int res = dispatcher.execute("charterwright import imported_hut " + shareCode, source);
        assertEquals(1, res);
        assertTrue(TemplateRegistry.get(ResourceLocation.fromNamespaceAndPath("charterwright", "imported_hut")).isPresent());
        assertTrue(feedback.stream().anyMatch(m -> m.contains("Imported blueprint")));
    }

    private static BlueprintDefinition sampleFurnishedBlueprint() {
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        // 5x4x5 timber cabin core with oak planks, cobblestone floor/corners, oak stairs, door, bed, furnace, crafting table, chest, hanging lantern
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 5; z++) {
                boolean border = (x == 0 || x == 4 || z == 0 || z == 4);
                blocks.put(new BlockPos(x, 0, z), border
                        ? Blocks.COBBLESTONE.defaultBlockState()
                        : Blocks.OAK_PLANKS.defaultBlockState());
            }
        }
        for (int y = 1; y <= 2; y++) {
            for (int x = 0; x < 5; x++) {
                for (int z = 0; z < 5; z++) {
                    if (x == 0 || x == 4 || z == 0 || z == 4) {
                        blocks.put(new BlockPos(x, y, z), Blocks.OAK_PLANKS.defaultBlockState());
                    }
                }
            }
        }
        // Roof slab/stairs at y=3
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 5; z++) {
                if (x == 0) {
                    blocks.put(new BlockPos(x, 3, z), Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST));
                } else if (x == 4) {
                    blocks.put(new BlockPos(x, 3, z), Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.WEST));
                } else {
                    blocks.put(new BlockPos(x, 3, z), Blocks.OAK_PLANKS.defaultBlockState());
                }
            }
        }
        // Front oak door
        blocks.put(new BlockPos(2, 1, 0), Blocks.OAK_DOOR.defaultBlockState()
                .setValue(DoorBlock.FACING, Direction.NORTH).setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        blocks.put(new BlockPos(2, 2, 0), Blocks.OAK_DOOR.defaultBlockState()
                .setValue(DoorBlock.FACING, Direction.NORTH).setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));

        // Interior furnishings: red bed (facing EAST: foot at 1,1,3 -> head at 2,1,3), crafting table, furnace, chest, hanging lantern
        blocks.put(new BlockPos(1, 1, 3), Blocks.RED_BED.defaultBlockState()
                .setValue(BedBlock.FACING, Direction.EAST).setValue(BedBlock.PART, BedPart.FOOT));
        blocks.put(new BlockPos(2, 1, 3), Blocks.RED_BED.defaultBlockState()
                .setValue(BedBlock.FACING, Direction.EAST).setValue(BedBlock.PART, BedPart.HEAD));
        blocks.put(new BlockPos(3, 1, 3), Blocks.CRAFTING_TABLE.defaultBlockState());
        blocks.put(new BlockPos(3, 1, 2), Blocks.FURNACE.defaultBlockState().setValue(FurnaceBlock.FACING, Direction.WEST));
        blocks.put(new BlockPos(1, 1, 1), Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH));
        blocks.put(new BlockPos(2, 2, 2), Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));

        return new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("charterwright", "m120_sample"),
                "Furnished Test Cabin",
                "outpost",
                new Vec3i(5, 4, 5),
                new BlockPos(2, 0, 2),
                Direction.NORTH,
                TerrainPolicy.SURFACE_CLEARING,
                FoundationMode.FULL_FOOTPRINT,
                blocks,
                Map.of("entrance", List.of(new BlockPos(2, 1, 0)))
        );
    }

    private static class FakeWorld
            implements StructuralSanitizer.WorldView, ConstructionControllerBlockEntity.ControllerWorldOps {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();
        List<IItemHandler> inventories = List.of();

        @Override public ResourceKey<Level> dimension() { return Level.OVERWORLD; }
        @Override public int getMinBuildHeight() { return -64; }
        @Override public int getMaxBuildHeight() { return 320; }
        @Override public boolean isInWorldBounds(BlockPos pos) { return pos.getY() >= -64 && pos.getY() < 320; }
        @Override public boolean isWithinWorldBorder(BoundingBox box) { return true; }
        @Override public boolean hasChunksAt(BoundingBox box) { return true; }
        @Override public boolean isLoaded(BlockPos pos) { return true; }
        @Override public BlockState getBlockState(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState()); }
        @Override public boolean hasBlockEntity(BlockPos pos) { return getBlockState(pos).hasBlockEntity(); }
        @Override public void applyApprovedClearing(List<BlockPos> clearablePositions) {
            clearablePositions.forEach(p -> blocks.remove(p.immutable()));
        }
        @Override public void setBlock(BlockPos pos, BlockState state) {
            BlockPos imm = pos.immutable();
            if (state.isAir()) blocks.remove(imm);
            else blocks.put(imm, state);
        }
        @Override public List<IItemHandler> getAdjacentInventories() { return inventories; }
    }
}
