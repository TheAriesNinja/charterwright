package com.ariesninja.charterwright;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.FoundationMode;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity;
import com.ariesninja.charterwright.block.ControllerState;
import com.ariesninja.charterwright.blueprint.MirrorMode;
import com.ariesninja.charterwright.engine.ActiveReservationTracker;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.ariesninja.charterwright.item.BlueprintBookItem;
import com.ariesninja.charterwright.item.BlueprintBookSelection;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import com.google.gson.JsonArray;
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
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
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

class Milestone6VerificationTest {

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
    void blueprintBookSelectionAppliesTransformAndPolicyToControllerAndRoundTripsNbt() {
        // Directional 2x1x2 blueprint with cobblestone + north-facing stairs
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        blocks.put(new BlockPos(0, 0, 0), Blocks.COBBLESTONE.defaultBlockState());
        blocks.put(new BlockPos(1, 0, 1), Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH));

        BlueprintDefinition customTp = new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("charterwright", "m6_book_test"),
                "M6 Book Test",
                "test",
                new Vec3i(2, 1, 2),
                BlockPos.ZERO,
                Direction.NORTH,
                TerrainPolicy.STRICT_AIR_ONLY,
                FoundationMode.NONE,
                blocks,
                Map.of()
        );
        TemplateRegistry.register(customTp);

        // Configure selection in book stack: rotationSteps=1 (90° CW), MirrorMode.X, TerrainPolicy.TERRAIN_REPLACEMENT
        ItemStack bookStack = new ItemStack(Items.BOOK);
        BlueprintBookSelection configured = new BlueprintBookSelection(
                customTp.id(),
                1,
                MirrorMode.X,
                TerrainPolicy.TERRAIN_REPLACEMENT
        );
        BlueprintBookItem.setSelection(bookStack, configured);
        BlueprintBookSelection readBack = BlueprintBookItem.getSelection(bookStack);
        assertEquals(configured, readBack);

        // World has natural DIRT at the ground-level outward build anchor -> rejects STRICT_AIR_ONLY/SURFACE_CLEARING, passes TERRAIN_REPLACEMENT
        FakeSanitizerWorld world = new FakeSanitizerWorld();
        BlockPos controllerPos = new BlockPos(0, 64, 0);
        Direction expectedEffectiveFacing = Direction.EAST;
        world.worldBlocks.put(
                ConstructionControllerBlockEntity.computeBuildAnchor(controllerPos, expectedEffectiveFacing),
                Blocks.DIRT.defaultBlockState()
        );

        ConstructionControllerBlockEntity controller = new ConstructionControllerBlockEntity(
                BlockEntityType.BARREL, controllerPos, Blocks.BARREL.defaultBlockState());

        // Compute effective facing: player looking SOUTH -> base opposite NORTH + 1 CW step -> EAST
        Direction effectiveFacing = ConstructionControllerBlockEntity.computeEffectiveFacing(
                Direction.SOUTH.getOpposite(), readBack.rotationSteps());
        assertEquals(Direction.EAST, effectiveFacing);

        UUID owner = UUID.randomUUID();
        assertTrue(controller.assignAndStart(
                customTp,
                effectiveFacing,
                readBack.mirrorMode(),
                readBack.terrainPolicy(),
                owner,
                true,
                world,
                null
        ));
        assertEquals(ControllerState.BUILDING, controller.getState());
        assertEquals(Direction.EAST, controller.getFacing());
        assertEquals(MirrorMode.X, controller.getMirrorMode());
        assertEquals(TerrainPolicy.TERRAIN_REPLACEMENT, controller.getTerrainPolicy());
        assertEquals(1, ActiveReservationTracker.count());

        // Verify stairs transformed via EAST rotation + FRONT_BACK mirror (reversed along X -> WEST)
        BlockState transformedStair = controller.getSortedBlocks().stream()
                .map(TemplateRegistry.PlacedBlock::state)
                .filter(s -> s.getBlock() instanceof StairBlock)
                .findFirst()
                .orElseThrow();
        assertEquals(Direction.WEST, transformedStair.getValue(StairBlock.FACING));

        // Verify NBT round-trip preserves mirrorMode and terrainPolicy
        CompoundTag savedTag = controller.saveCustomOnly(RegistryAccess.EMPTY);
        ConstructionControllerBlockEntity reloaded = new ConstructionControllerBlockEntity(
                BlockEntityType.BARREL, controllerPos, Blocks.BARREL.defaultBlockState());
        reloaded.loadCustomOnly(savedTag, RegistryAccess.EMPTY);

        assertEquals(ControllerState.BUILDING, reloaded.getState());
        assertEquals(Direction.EAST, reloaded.getFacing());
        assertEquals(MirrorMode.X, reloaded.getMirrorMode());
        assertEquals(TerrainPolicy.TERRAIN_REPLACEMENT, reloaded.getTerrainPolicy());
        assertEquals(2, reloaded.getTotalBlockCount());
    }

    @Test
    void territoryProtectionBlocksUnauthorizedBlueprintBookActivationInsideSettlement() {
        CharterSavedData settlements = new CharterSavedData();
        UUID owner = UUID.randomUUID();
        UUID outsider = UUID.randomUUID();
        var settlement = SettlementManager.foundSettlement(
                settlements, "Kingsport", owner, Level.OVERWORLD, new BlockPos(0, 64, 0)).settlement();
        assertNotNull(settlement);

        BlueprintDefinition watchpost = TemplateRegistry.get(
                ResourceLocation.fromNamespaceAndPath("charterwright", "watchpost_starter")).orElseThrow();
        FakeSanitizerWorld world = new FakeSanitizerWorld();
        // Provide solid ground directly below watchpost Y=64 footprint
        for (int x = -2; x <= 6; x++) {
            for (int z = -2; z <= 8; z++) {
                world.worldBlocks.put(new BlockPos(x, 63, z), Blocks.GRASS_BLOCK.defaultBlockState());
            }
        }

        ConstructionControllerBlockEntity controller = new ConstructionControllerBlockEntity(
                BlockEntityType.BARREL, new BlockPos(2, 64, 2), Blocks.BARREL.defaultBlockState());

        // Outsider blocked with territory reason and zero reservations
        assertFalse(controller.assignAndStart(
                watchpost, Direction.NORTH, MirrorMode.NONE, TerrainPolicy.SURFACE_CLEARING,
                outsider, false, world, settlements));
        assertEquals(ControllerState.IDLE, controller.getState());
        assertNotNull(controller.getLastFailureReason());
        assertTrue(controller.getLastFailureReason().contains("Kingsport"));
        assertEquals(0, ActiveReservationTracker.count());

        // Owner succeeds with settlementId recorded
        assertTrue(controller.assignAndStart(
                watchpost, Direction.NORTH, MirrorMode.NONE, TerrainPolicy.SURFACE_CLEARING,
                owner, false, world, settlements));
        assertEquals(ControllerState.BUILDING, controller.getState());
        assertEquals(settlement.settlementId(), controller.getSettlementId());
        assertEquals(1, ActiveReservationTracker.count());
    }

    @Test
    void survivalCraftingRecipesExistAndConformToMinecraft1211Schema() throws Exception {
        List<String> recipeNames = List.of("blueprint_book", "construction_controller", "charter_stone");

        for (String name : recipeNames) {
            String path = "data/charterwright/recipe/" + name + ".json";
            try (InputStream stream = getClass().getClassLoader().getResourceAsStream(path)) {
                assertNotNull(stream, "Missing recipe JSON: " + path);
                JsonObject root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                        .getAsJsonObject();

                assertEquals("minecraft:crafting_shaped", root.get("type").getAsString(),
                        "Expected shaped recipe in " + path);

                JsonArray pattern = root.getAsJsonArray("pattern");
                assertNotNull(pattern);
                assertEquals(3, pattern.size());

                JsonObject key = root.getAsJsonObject("key");
                assertNotNull(key);
                assertFalse(key.isEmpty());

                JsonObject result = root.getAsJsonObject("result");
                assertNotNull(result, "Missing result object in " + path);
                assertFalse(result.has("item"), "Legacy 1.20 'result.item' key must not be used in 1.21.1: " + path);
                assertEquals("charterwright:" + name, result.get("id").getAsString());
                assertEquals(1, result.get("count").getAsInt());
            }
        }
    }

    private static final class FakeSanitizerWorld implements StructuralSanitizer.WorldView {
        final Map<BlockPos, BlockState> worldBlocks = new HashMap<>();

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
            return worldBlocks.getOrDefault(pos, Blocks.AIR.defaultBlockState());
        }

        @Override
        public boolean hasBlockEntity(BlockPos pos) {
            return getBlockState(pos).hasBlockEntity();
        }
    }
}
