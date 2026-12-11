package com.ariesninja.charterwright;

import com.ariesninja.charterwright.ai.ParametricBlueprintCompiler;
import com.ariesninja.charterwright.ai.SemanticBuildingPlan;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.FoundationMode;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.blueprint.BlueprintTransformer;
import com.ariesninja.charterwright.blueprint.MirrorMode;
import com.ariesninja.charterwright.blueprint.PaletteRemapper;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.city.RoadNetworkPlanner;
import com.ariesninja.charterwright.client.ClientZoneStateCache;
import com.ariesninja.charterwright.command.ArchitectCommands;
import com.ariesninja.charterwright.engine.ActiveReservationTracker;
import com.ariesninja.charterwright.engine.ExteriorPolishPlanner;
import com.ariesninja.charterwright.engine.ServerHealthMonitor;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.ariesninja.charterwright.engine.ZoneBuildJobEngine;
import com.ariesninja.charterwright.network.CivicGuiActionPayload;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload;
import com.ariesninja.charterwright.registry.CWBlockEntities;
import com.ariesninja.charterwright.registry.CWBlocks;
import com.ariesninja.charterwright.registry.CWItems;
import com.ariesninja.charterwright.registry.CWMenus;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CivicCorePairingService;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import com.ariesninja.charterwright.zone.ZoneStructureRecord;
import com.ariesninja.charterwright.zone.ZoneStructureStatus;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.suggestion.Suggestions;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.annotation.Nullable;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies Charterwright v1.5.0 bug fixes, Civic Core 144x144x144 zone engine,
 * 6 new Survival palettes, CityPlannerBlock/GUI codecs, single-step commands,
 * virtual builder cap, and ServerHealthMonitor throttling & warnings.
 */
class Milestone150FeaturesTest {

    private static HolderLookup.Provider registryProvider;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registryProvider = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    @AfterEach
    void cleanUp() {
        ZoneBuildJobEngine.clearAll();
        ActiveReservationTracker.clearAll();
        ServerHealthMonitor.resetState();
        ClientZoneStateCache.handleSync(null);
    }

    @Test
    void roofRidgesAcrossAllBuiltInBlueprintsAndParametricGablesHaveZeroCenterGaps() throws Exception {
        Path templateDir = findTemplateResourceDir();
        assertNotNull(templateDir, "Expected blueprint template directory");

        List<Path> jsonFiles;
        try (var stream = Files.list(templateDir)) {
            jsonFiles = stream.filter(p -> p.toString().endsWith(".json")).sorted().toList();
        }
        assertTrue(jsonFiles.size() >= 23, "Expected at least 23 built-in blueprint JSONs, found " + jsonFiles.size());

        Set<String> parapetOrSingleSlopeTemplates = Set.of(
                "castle_keep", "gatehouse_fort", "guard_tower", "watchpost_starter", "woodcutter_shack"
        );
        for (Path path : jsonFiles) {
            String name = path.getFileName().toString().replace(".json", "");
            boolean strictRidgeContinuity = !parapetOrSingleSlopeTemplates.contains(name);
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, name);
            try (InputStream is = Files.newInputStream(path)) {
                JsonElement json = JsonParser.parseReader(new InputStreamReader(is, StandardCharsets.UTF_8));
                BlueprintDefinition def = BlueprintDefinition.fromJson(id, json.getAsJsonObject());

                for (Rotation rot : Rotation.values()) {
                    for (Mirror mirror : Mirror.values()) {
                        BlueprintDefinition transformed = BlueprintTransformer.transform(def, rot, mirror);
                        assertNoInternalRidgeGaps(name + " [" + rot + "," + mirror + "]", transformed, strictRidgeContinuity);
                    }
                }
            }
        }

        SemanticBuildingPlan gablePlan = new SemanticBuildingPlan(
                "medieval", "Gable Test", 9, 9, 4, 1,
                SemanticBuildingPlan.RoofType.GABLE, 1, 0,
                SemanticBuildingPlan.Palette.DEFAULTS, List.of(), List.of("lantern")
        );
        BlueprintDefinition compiled = ParametricBlueprintCompiler.compile(
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "gable_test"), gablePlan);
        assertNoInternalRidgeGaps("Parametric Gable", compiled, true);
    }

    @Test
    void multipleSettlementsPerPlayerAreUnlimitedByDefaultAndPromoteCleanly() {
        assertEquals(-1, Config.getMaxSettlementsPerPlayer(), "Expected maxSettlementsPerPlayer default = -1");

        CharterSavedData savedData = new CharterSavedData();
        UUID owner = UUID.randomUUID();
        SettlementManager.OperationResult first = SettlementManager.foundSettlement(
                savedData, "Westwind", owner, Level.OVERWORLD, new BlockPos(0, 64, 0));
        assertTrue(first.success());

        SettlementManager.OperationResult second = SettlementManager.foundSettlement(
                savedData, "Eastwatch", owner, Level.OVERWORLD, new BlockPos(400, 64, 0));
        assertTrue(second.success());

        SettlementManager.OperationResult promote1 = SettlementManager.upgradeToTier(
                savedData, first.settlement().settlementId(), SettlementTier.TOWN);
        SettlementManager.OperationResult promote2 = SettlementManager.upgradeToTier(
                savedData, second.settlement().settlementId(), SettlementTier.TOWN);

        assertTrue(promote1.success());
        assertEquals(SettlementTier.TOWN, promote1.settlement().tier());
        assertTrue(promote2.success());
        assertEquals(SettlementTier.TOWN, promote2.settlement().tier());
    }

    @Test
    void singleStepBrigadierCommandsParseAndSuggestCleanly() throws Exception {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        ArchitectCommands.register(dispatcher);
        CommandSourceStack opStack = new CommandSourceStack(
                CommandSource.NULL, Vec3.ZERO, Vec2.ZERO, null, 2,
                "TestOp", Component.literal("TestOp"), null, null
        );

        ParseResults<CommandSourceStack> upgradeParse = dispatcher.parse("charterwright upgrade town", opStack);
        assertTrue(upgradeParse.getExceptions().isEmpty(), "Expected /charterwright upgrade town to parse");

        ParseResults<CommandSourceStack> deconstructParse = dispatcher.parse("charterwright deconstruct", opStack);
        assertTrue(deconstructParse.getExceptions().isEmpty(), "Expected /charterwright deconstruct to parse");

        ParseResults<CommandSourceStack> directCityParse = dispatcher.parse("charterwright city medieval_market_town", opStack);
        assertTrue(directCityParse.getExceptions().isEmpty(), "Expected /charterwright city <preset> to parse");

        Suggestions citySuggestions = dispatcher.getCompletionSuggestions(
                dispatcher.parse("charterwright city ", opStack)).get();
        List<String> suggestionTexts = citySuggestions.getList().stream().map(s -> s.getText()).toList();
        assertTrue(suggestionTexts.contains("medieval_market_town"));
        assertTrue(suggestionTexts.contains("fortified_border_keep"));
        assertTrue(suggestionTexts.contains("timberland_hamlet"));

        Suggestions tierSuggestions = dispatcher.getCompletionSuggestions(
                dispatcher.parse("charterwright upgrade ", opStack)).get();
        List<String> tiers = tierSuggestions.getList().stream().map(s -> s.getText()).toList();
        assertTrue(tiers.contains("town"));
        assertTrue(tiers.contains("village"));
    }

    @Test
    void pairedCivicCore144CubePersistsAndZoneEngineHandlesBuildAndDeconstructRefunds() {
        BlockPos stonePos = new BlockPos(10, 64, 10);
        BlockPos controllerPos = new BlockPos(11, 64, 10);
        assertTrue(CivicZoneRecord.areOrthogonallyAdjacent(stonePos, controllerPos));
        assertFalse(CivicZoneRecord.areOrthogonallyAdjacent(stonePos, new BlockPos(11, 65, 10)));

        BoundingBox cube = CivicZoneRecord.computePairedCubeBounds(stonePos, controllerPos);
        assertEquals(144, cube.getXSpan());
        assertEquals(144, cube.getYSpan());
        assertEquals(144, cube.getZSpan());

        CharterZoneSavedData zoneData = new CharterZoneSavedData();
        CharterSavedData settlementData = new CharterSavedData();
        UUID owner = UUID.randomUUID();
        CivicCorePairingService.PairingResult pairing = CivicCorePairingService.pairExplicitPositions(
                zoneData, settlementData, Level.OVERWORLD, stonePos, controllerPos, owner, "BuilderTest");
        assertTrue(pairing.paired());
        assertNotNull(pairing.zone());

        // Create a tiny 2x2x1 blueprint: oak planks base + oak door or torch on top (Pass 1 + Pass 2)
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        blocks.put(new BlockPos(0, 0, 0), Blocks.OAK_PLANKS.defaultBlockState());
        blocks.put(new BlockPos(1, 0, 0), Blocks.OAK_PLANKS.defaultBlockState());
        blocks.put(new BlockPos(0, 1, 0), Blocks.TORCH.defaultBlockState());
        BlueprintDefinition miniBp = new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "mini_shed"),
                "Mini Shed",
                "outpost",
                new Vec3i(2, 2, 1),
                BlockPos.ZERO,
                Direction.NORTH,
                TerrainPolicy.SURFACE_CLEARING,
                FoundationMode.NONE,
                blocks,
                Map.of()
        );

        MemoryEngineWorld survivalWorld = new MemoryEngineWorld(Level.OVERWORLD, 16, zoneData);
        survivalWorld.supply.setStackInSlot(0, new ItemStack(Items.OAK_PLANKS, 10));
        survivalWorld.supply.setStackInSlot(1, new ItemStack(Items.TORCH, 5));
        BlockPos buildOrigin = new BlockPos(20, 64, 20);

        ZoneBuildJobEngine.EnqueueResult started = ZoneBuildJobEngine.startZoneBuild(
                pairing.zone(),
                miniBp,
                buildOrigin,
                Direction.NORTH,
                MirrorMode.NONE,
                RegionalPalette.DEFAULT,
                TerrainPolicy.SURFACE_CLEARING,
                false,
                survivalWorld,
                zoneData
        );
        assertTrue(started.started(), started.message());

        for (int i = 0; i < 10; i++) {
            ZoneBuildJobEngine.tick(dim -> survivalWorld, 32);
        }

        ZoneStructureRecord built = zoneData.findStructureById(started.structure().structureId()).orElseThrow();
        assertEquals(ZoneStructureStatus.COMPLETED, built.status());
        assertEquals(Blocks.OAK_PLANKS, survivalWorld.getBlockState(new BlockPos(20, 64, 20)).getBlock());
        assertEquals(Blocks.TORCH, survivalWorld.getBlockState(new BlockPos(20, 65, 20)).getBlock());
        // Consumed 2 planks and 1 torch
        assertEquals(8, survivalWorld.supply.getStackInSlot(0).getCount());
        assertEquals(4, survivalWorld.supply.getStackInSlot(1).getCount());

        // SavedData NBT round-trip check
        CompoundTag serialized = zoneData.save(new CompoundTag(), registryProvider);
        CharterZoneSavedData reloaded = CharterZoneSavedData.load(serialized, registryProvider);
        assertTrue(reloaded.getById(pairing.zone().zoneId()).isPresent());
        assertTrue(reloaded.findStructureById(built.structureId()).isPresent());

        // Deconstruct with Survival material refund
        ZoneBuildJobEngine.EnqueueResult deconstruct = ZoneBuildJobEngine.startDeconstruct(
                pairing.zone(), built, zoneData);
        assertTrue(deconstruct.started());
        for (int i = 0; i < 10; i++) {
            ZoneBuildJobEngine.tick(dim -> survivalWorld, 32);
        }
        assertTrue(survivalWorld.getBlockState(new BlockPos(20, 64, 20)).isAir());
        assertTrue(survivalWorld.getBlockState(new BlockPos(20, 65, 20)).isAir());
        int totalPlanksAfterRefund = survivalWorld.supply.getStackInSlot(0).getCount();
        int totalTorchesAfterRefund = survivalWorld.supply.getStackInSlot(1).getCount();
        assertEquals(10, totalPlanksAfterRefund, "Expected full Survival planks refund after deconstruction");
        assertEquals(5, totalTorchesAfterRefund, "Expected full Survival torch refund after deconstruction");
        assertTrue(survivalWorld.droppedOverflow.isEmpty());

        // Creative deconstruction clears cleanly with ZERO item drops
        ZoneBuildJobEngine.EnqueueResult creativeStart = ZoneBuildJobEngine.startZoneBuild(
                pairing.zone(), miniBp, new BlockPos(30, 64, 20), Direction.NORTH,
                MirrorMode.NONE, RegionalPalette.DEFAULT, TerrainPolicy.SURFACE_CLEARING, true,
                survivalWorld, zoneData);
        assertTrue(creativeStart.started());
        for (int i = 0; i < 10; i++) {
            ZoneBuildJobEngine.tick(dim -> survivalWorld, 32);
        }
        ZoneStructureRecord creativeBuilt = zoneData.findStructureById(creativeStart.structure().structureId()).orElseThrow();
        ZoneBuildJobEngine.startDeconstruct(pairing.zone(), creativeBuilt, zoneData);
        for (int i = 0; i < 10; i++) {
            ZoneBuildJobEngine.tick(dim -> survivalWorld, 32);
        }
        assertTrue(survivalWorld.droppedOverflow.isEmpty(), "Creative deconstruct must not drop items");
        assertEquals(10, survivalWorld.supply.getStackInSlot(0).getCount());

        // Wireframe preview status green inside cube / red outside
        SyncCivicGuiStatePayload.ZoneSummary summary = new SyncCivicGuiStatePayload.ZoneSummary(
                pairing.zone().zoneId(), "Test", SettlementTier.TOWN, true, false,
                stonePos, controllerPos, pairing.zone().centerPos(), cube, List.of()
        );
        ClientZoneStateCache.handleSync(new SyncCivicGuiStatePayload(
                5.0D, 30.0D, 0, 0, 32, ServerHealthMonitor.ServerLoadLevel.LOW, 40.0D, 250000,
                List.of(summary), null));
        assertEquals(ClientZoneStateCache.ZonePreviewStatus.VALID_IN_ZONE,
                ClientZoneStateCache.evaluatePreview(new AABB(20, 64, 20, 22, 66, 22)).status());
        assertEquals(ClientZoneStateCache.ZonePreviewStatus.OUT_OF_BOUNDS,
                ClientZoneStateCache.evaluatePreview(new AABB(cube.maxX() - 2, 64, 20, cube.maxX() + 4, 68, 24)).status());
        assertEquals(ClientZoneStateCache.ZonePreviewStatus.WILDERNESS,
                ClientZoneStateCache.evaluatePreview(new AABB(500, 64, 500, 504, 68, 504)).status());
    }

    @Test
    void virtualBuilderCapAndTenSurvivalPalettesAreConfiguredCorrectly() {
        assertEquals(4, Config.getMaxVisibleBuilders(), "Expected default maxVisibleBuilders = 4");
        assertEquals(11, RegionalPalette.standardPalettes().size(), "Expected DEFAULT + 10 standard regional palettes");
        assertEquals(15, RegionalPalette.values().length, "Expected 11 standard + 4 pack-gated palettes");

        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        blocks.put(new BlockPos(0, 0, 0), Blocks.COBBLESTONE.defaultBlockState());
        blocks.put(new BlockPos(0, 1, 0), Blocks.OAK_PLANKS.defaultBlockState());
        blocks.put(new BlockPos(1, 1, 0), Blocks.OAK_LOG.defaultBlockState());
        blocks.put(new BlockPos(2, 1, 0), Blocks.OAK_STAIRS.defaultBlockState());
        blocks.put(new BlockPos(1, 1, 1), Blocks.CHEST.defaultBlockState());
        blocks.put(new BlockPos(2, 1, 1), Blocks.LANTERN.defaultBlockState());

        BlueprintDefinition sample = new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "palette_sample"),
                "Palette Sample", "outpost", new Vec3i(3, 2, 2),
                BlockPos.ZERO, Direction.NORTH, TerrainPolicy.SURFACE_CLEARING, FoundationMode.NONE,
                blocks, Map.of()
        );

        MemoryEngineWorld polishWorld = new MemoryEngineWorld(Level.OVERWORLD, 1, null) {
            @Override
            public BlockState getBlockState(BlockPos pos) {
                return pos.getY() < 64 ? Blocks.GRASS_BLOCK.defaultBlockState() : super.getBlockState(pos);
            }
        };
        for (RegionalPalette palette : RegionalPalette.values()) {
            BlueprintDefinition remapped = PaletteRemapper.apply(sample, palette);
            assertEquals(Blocks.CHEST, remapped.blocks().get(new BlockPos(1, 1, 1)).getBlock(),
                    "Functional chest must remain untouched for palette " + palette);
            assertEquals(Blocks.LANTERN, remapped.blocks().get(new BlockPos(2, 1, 1)).getBlock(),
                    "Lantern must remain untouched for palette " + palette);
            assertFalse(RoadNetworkPlanner.planNetwork(
                    new BlockPos(0, 64, 0),
                    new BoundingBox(-24, 60, -24, 24, 90, 24),
                    List.of(), 3, palette, true).roadBlocks().isEmpty());
            assertFalse(ExteriorPolishPlanner.planPolish(
                    polishWorld,
                    new BoundingBox(0, 64, 0, 6, 68, 6),
                    new BlockPos(-1, 64, 3),
                    Direction.NORTH,
                    palette,
                    "Sample",
                    "outpost",
                    Config.getExteriorPolishConfig(),
                    null).isEmpty());
        }

        BlueprintDefinition cherry = PaletteRemapper.apply(sample, RegionalPalette.CHERRY_CALCITE);
        assertEquals(Blocks.CALCITE, cherry.blocks().get(new BlockPos(0, 0, 0)).getBlock());
        assertEquals(Blocks.CHERRY_PLANKS, cherry.blocks().get(new BlockPos(0, 1, 0)).getBlock());

        BlueprintDefinition mangrove = PaletteRemapper.apply(sample, RegionalPalette.MANGROVE_COPPER);
        assertEquals(Blocks.CUT_COPPER, mangrove.blocks().get(new BlockPos(0, 0, 0)).getBlock());
        assertEquals(Blocks.MANGROVE_PLANKS, mangrove.blocks().get(new BlockPos(0, 1, 0)).getBlock());
    }

    @Test
    void cityPlannerRegistrationsAndCivicGuiPayloadsRoundTripCleanly() {
        assertNotNull(CWBlocks.CITY_PLANNER);
        assertNotNull(CWItems.CITY_PLANNER);
        assertNotNull(CWBlockEntities.CITY_PLANNER);
        assertNotNull(CWMenus.CONSTRUCTION_CONTROLLER);
        assertNotNull(CWMenus.CHARTER_STONE);
        assertNotNull(CWMenus.CITY_PLANNER);

        UUID zoneId = UUID.randomUUID();
        UUID structId = UUID.randomUUID();
        SyncCivicGuiStatePayload.StructureSummary struct = new SyncCivicGuiStatePayload.StructureSummary(
                structId, zoneId,
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "cottage_oak"),
                "Oak Cottage", RegionalPalette.CHERRY_CALCITE,
                new BoundingBox(10, 64, 10, 16, 70, 16),
                ZoneStructureStatus.BUILDING, 42, 100
        );
        SyncCivicGuiStatePayload.ZoneSummary zone = new SyncCivicGuiStatePayload.ZoneSummary(
                zoneId, "Cherry Hamlet", SettlementTier.HAMLET, true, false,
                new BlockPos(0, 64, 0), new BlockPos(1, 64, 0), new BlockPos(0, 64, 0),
                new BoundingBox(-72, -8, -72, 71, 135, 71),
                List.of(struct)
        );
        SyncCivicGuiStatePayload syncPayload = new SyncCivicGuiStatePayload(
                18.5D, 42.0D, 500, 3, 32, ServerHealthMonitor.ServerLoadLevel.LOW,
                40.0D, 250000, List.of(zone), null
        );

        FriendlyByteBuf syncBuf = new FriendlyByteBuf(Unpooled.buffer());
        SyncCivicGuiStatePayload.STREAM_CODEC.encode(syncBuf, syncPayload);
        SyncCivicGuiStatePayload decodedSync = SyncCivicGuiStatePayload.STREAM_CODEC.decode(syncBuf);
        assertEquals(18.5D, decodedSync.mspt());
        assertEquals(1, decodedSync.zones().size());
        assertEquals(RegionalPalette.CHERRY_CALCITE, decodedSync.zones().getFirst().structures().getFirst().palette());

        CivicGuiActionPayload actionPayload = new CivicGuiActionPayload(
                CivicGuiActionPayload.Action.DECONSTRUCT_STRUCTURE,
                new BlockPos(1, 64, 0),
                structId,
                "TOWN",
                true
        );
        FriendlyByteBuf actionBuf = new FriendlyByteBuf(Unpooled.buffer());
        CivicGuiActionPayload.STREAM_CODEC.encode(actionBuf, actionPayload);
        CivicGuiActionPayload decodedAction = CivicGuiActionPayload.STREAM_CODEC.decode(actionBuf);
        assertEquals(CivicGuiActionPayload.Action.DECONSTRUCT_STRUCTURE, decodedAction.action());
        assertEquals(structId, decodedAction.targetId());
        assertTrue(decodedAction.confirmed());
    }

    @Test
    void serverHealthMonitorClassifiesThrottlesRecoversAndRateLimitsWarnings() {
        assertEquals(ServerHealthMonitor.ServerLoadLevel.LOW,
                ServerHealthMonitor.classifyLoad(12.0D, 35.0D, 1_000, 40.0D, 48.0D, 250_000));
        assertEquals(ServerHealthMonitor.ServerLoadLevel.MODERATE,
                ServerHealthMonitor.classifyLoad(42.0D, 45.0D, 1_000, 40.0D, 48.0D, 250_000));
        assertEquals(ServerHealthMonitor.ServerLoadLevel.HIGH_RISK,
                ServerHealthMonitor.classifyLoad(50.0D, 50.0D, 1_000, 40.0D, 48.0D, 250_000));

        // Adaptive throttling steps: 32 -> 16 -> 8, and recovers cleanly below 32.0 ms
        int step1 = ServerHealthMonitor.computeAdaptiveBlocksPerTick(32, 32, 42.0D, true, 40.0D, 48.0D);
        assertEquals(16, step1);
        int step2 = ServerHealthMonitor.computeAdaptiveBlocksPerTick(32, step1, 50.0D, true, 40.0D, 48.0D);
        assertEquals(8, step2);
        int recover1 = ServerHealthMonitor.computeAdaptiveBlocksPerTick(32, step2, 20.0D, true, 40.0D, 48.0D);
        assertEquals(16, recover1);
        int recover2 = ServerHealthMonitor.computeAdaptiveBlocksPerTick(32, recover1, 20.0D, true, 40.0D, 48.0D);
        assertEquals(32, recover2);

        // Rate-limited warnings (30s cooldown)
        UUID player = UUID.randomUUID();
        assertTrue(ServerHealthMonitor.shouldNotifyPlayer(player, 100_000L));
        assertFalse(ServerHealthMonitor.shouldNotifyPlayer(player, 115_000L));
        assertTrue(ServerHealthMonitor.shouldNotifyPlayer(player, 131_000L));

        // Pre-build high-risk confirmation check
        ServerHealthMonitor.ServerLoadSnapshot moderate = new ServerHealthMonitor.ServerLoadSnapshot(
                41.0D, 50.0D, 1000, 4, 16, ServerHealthMonitor.ServerLoadLevel.MODERATE);
        assertEquals(ServerHealthMonitor.ServerLoadLevel.HIGH_RISK,
                ServerHealthMonitor.assessPreBuildRisk(moderate, 2000, 40.0D, 250_000));
    }

    private static void assertNoInternalRidgeGaps(String label, BlueprintDefinition def, boolean strictRidgeContinuity) {
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (Map.Entry<BlockPos, BlockState> e : def.blocks().entrySet()) {
            if (!e.getValue().isAir()) {
                minY = Math.min(minY, e.getKey().getY());
                maxY = Math.max(maxY, e.getKey().getY());
            }
        }
        if (minY == Integer.MAX_VALUE || maxY - minY < 4) {
            return;
        }
        Map<Long, Boolean> topLayer = new HashMap<>();
        Map<Long, Boolean> upperDeckUnion = new HashMap<>();
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (Map.Entry<BlockPos, BlockState> e : def.blocks().entrySet()) {
            BlockPos p = e.getKey();
            if (e.getValue().isAir()) {
                continue;
            }
            long key = (((long) p.getX()) << 32) | (p.getZ() & 0xFFFFFFFFL);
            if (p.getY() == maxY) {
                minX = Math.min(minX, p.getX());
                maxX = Math.max(maxX, p.getX());
                minZ = Math.min(minZ, p.getZ());
                maxZ = Math.max(maxZ, p.getZ());
                topLayer.put(key, true);
            } else if (p.getY() >= maxY - 3 && p.getY() < maxY) {
                upperDeckUnion.put(key, true);
            }
        }
        if (topLayer.isEmpty()) {
            return;
        }
        for (int z = minZ; z <= maxZ; z++) {
            int rowMinX = Integer.MAX_VALUE;
            int rowMaxX = Integer.MIN_VALUE;
            int count = 0;
            for (int x = minX; x <= maxX; x++) {
                long key = (((long) x) << 32) | (z & 0xFFFFFFFFL);
                if (topLayer.containsKey(key)) {
                    rowMinX = Math.min(rowMinX, x);
                    rowMaxX = Math.max(rowMaxX, x);
                    count++;
                }
            }
            if (count >= 2 && rowMaxX - rowMinX > 1) {
                int unsealedHoles = 0;
                for (int x = rowMinX + 1; x < rowMaxX; x++) {
                    long key = (((long) x) << 32) | (z & 0xFFFFFFFFL);
                    if (!topLayer.containsKey(key)) {
                        if (strictRidgeContinuity || !upperDeckUnion.containsKey(key)) {
                            unsealedHoles++;
                        }
                    }
                }
                assertEquals(0, unsealedHoles,
                        label + " at top layer Y=" + maxY + " Z=" + z + " has missing roof/ridge gap of " + unsealedHoles);
            }
        }
    }

    @Nullable
    private static Path findTemplateResourceDir() {
        Path current = Path.of("").toAbsolutePath().normalize();
        for (int i = 0; i < 6 && current != null; i++) {
            Path candidate = current.resolve("src/main/resources/data/charterwright/charterwright_templates");
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
            current = current.getParent();
        }
        return null;
    }

    private static class MemoryEngineWorld implements ZoneBuildJobEngine.EngineWorld,
            StructuralSanitizer.WorldView, ExteriorPolishPlanner.PolishWorldView {
        private final net.minecraft.resources.ResourceKey<Level> dimension;
        private final Map<BlockPos, BlockState> blocks = new HashMap<>();
        @Nullable
        private final CharterZoneSavedData zoneData;
        final ItemStackHandler supply;
        final List<ItemStack> droppedOverflow = new ArrayList<>();

        MemoryEngineWorld(
                net.minecraft.resources.ResourceKey<Level> dimension,
                int supplySlots,
                @Nullable CharterZoneSavedData zoneData
        ) {
            this.dimension = dimension;
            this.supply = new ItemStackHandler(supplySlots);
            this.zoneData = zoneData;
        }

        @Override
        public void syncSavedData(CivicZoneRecord zone, ZoneStructureRecord structure) {
            if (zoneData != null) {
                zoneData.upsertStructure(structure);
            }
        }

        @Override
        public net.minecraft.resources.ResourceKey<Level> dimension() {
            return dimension;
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
        public boolean isInWorldBounds(BlockPos pos) {
            return pos.getY() >= -64 && pos.getY() < 320;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return blocks.getOrDefault(pos.immutable(), Blocks.AIR.defaultBlockState());
        }

        @Override
        public boolean hasBlockEntity(BlockPos pos) {
            return false;
        }

        @Override
        public void setBlock(BlockPos pos, BlockState state) {
            BlockPos key = pos.immutable();
            if (state.isAir()) {
                blocks.remove(key);
            } else {
                blocks.put(key, state);
            }
        }

        @Override
        public List<IItemHandler> getZoneInventories(@Nullable BlockPos controllerPos) {
            return List.of(supply);
        }

        @Override
        public void dropOverflowStack(BlockPos dropPos, ItemStack stack) {
            droppedOverflow.add(stack);
        }
    }
}
