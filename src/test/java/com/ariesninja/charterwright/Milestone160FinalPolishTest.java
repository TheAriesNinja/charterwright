package com.ariesninja.charterwright;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.block.MineralExtractorBlockEntity;
import com.ariesninja.charterwright.blueprint.BlueprintReloadListener;
import com.ariesninja.charterwright.blueprint.BlueprintTransformer;
import com.ariesninja.charterwright.city.CityFarmPlanner;
import com.ariesninja.charterwright.city.CityLayoutPlan;
import com.ariesninja.charterwright.city.CityLayoutPlanner;
import com.ariesninja.charterwright.city.CityPreset;
import com.ariesninja.charterwright.city.RoadNetworkPlanner;
import com.ariesninja.charterwright.city.RoadNetworkPlanner.CityTerrainPrepResult;
import com.ariesninja.charterwright.city.RoadNetworkPlanner.RoadBlockOp;
import com.ariesninja.charterwright.city.ZonedLot;
import com.ariesninja.charterwright.client.ClientZoneStateCache;
import com.ariesninja.charterwright.engine.PlacementSorter;
import com.ariesninja.charterwright.engine.ServerHealthMonitor;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.ariesninja.charterwright.entity.BuilderNpcEntity;
import com.ariesninja.charterwright.entity.CitizenProfession;
import com.ariesninja.charterwright.entity.HazardResponseService;
import com.ariesninja.charterwright.entity.SettlementCitizenManager;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload.SettlementWaypoint;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload.ZoneSummary;
import com.ariesninja.charterwright.registry.CharterwrightLootHandler;
import com.ariesninja.charterwright.registry.CharterwrightTraderHandler;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import com.ariesninja.charterwright.settlement.SettlementTeleportService;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CitizenRosterRecord;
import com.ariesninja.charterwright.zone.CivicCorePairingService;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Milestone160FinalPolishTest {

    private static final class TestWorld implements
            StructuralSanitizer.WorldView,
            HazardResponseService.HazardWorldView,
            BuilderNpcEntity.BlockGridView {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();
        int floorY = 63;

        @Override
        public ResourceKey<Level> dimension() {
            return Level.OVERWORLD;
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
        public int getMinBuildHeight() {
            return -64;
        }

        @Override
        public int getMaxBuildHeight() {
            return 320;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            BlockState explicit = blocks.get(pos.immutable());
            if (explicit != null) {
                return explicit;
            }
            return pos.getY() <= floorY ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState();
        }

        @Override
        public boolean hasBlockEntity(BlockPos pos) {
            return false;
        }
    }

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("charterwright", path);
    }

    private Map<ResourceLocation, BlueprintDefinition> loadTemplates(List<String> names) throws Exception {
        Map<ResourceLocation, JsonElement> jsonMap = new LinkedHashMap<>();
        for (String name : names) {
            String path = "data/charterwright/charterwright_templates/" + name + ".json";
            try (InputStream stream = getClass().getClassLoader().getResourceAsStream(path)) {
                assertNotNull(stream, "Missing blueprint template JSON: " + path);
                try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                    jsonMap.put(id(name), JsonParser.parseReader(reader));
                }
            }
        }
        BlueprintReloadListener listener = new BlueprintReloadListener(BuiltInRegistries.BLOCK.asLookup());
        assertEquals(names.size(), listener.loadFromJsonMap(jsonMap));
        Map<ResourceLocation, BlueprintDefinition> out = new LinkedHashMap<>();
        for (String name : names) {
            out.put(id(name), TemplateRegistry.get(id(name)).orElseThrow());
        }
        return out;
    }

    @Test
    void boundControllerAllowsZoneWideBlueprintPlacementAndPreviewAcrossSettlementTerritory() {
        CharterSavedData settlementData = new CharterSavedData();
        CharterZoneSavedData zoneData = new CharterZoneSavedData();
        UUID owner = UUID.randomUUID();
        BlockPos stonePos = new BlockPos(100, 64, 100);

        SettlementManager.OperationResult founded = SettlementManager.foundSettlement(
                settlementData, "Oakhold", owner, Level.OVERWORLD, stonePos);
        assertTrue(founded.success());
        SettlementRecord outpost = founded.settlement();
        assertNotNull(outpost);

        // Place Construction Controller 14 blocks away (not orthogonally adjacent) inside Outpost 48x48 bounds
        BlockPos farControllerPos = stonePos.offset(14, 0, -10);
        CivicCorePairingService.PairingResult bound = CivicCorePairingService.bindControllerToSettlement(
                zoneData, settlementData, Level.OVERWORLD, farControllerPos, owner, "Builder");
        assertTrue(bound.paired(), bound.message());
        CivicZoneRecord zone = bound.zone();
        assertNotNull(zone);
        assertEquals(farControllerPos, zone.controllerPos());
        assertTrue(zone.containsPos(stonePos.offset(-20, 0, 18)),
                "Bound settlement zone should allow placement anywhere across full settlement territory");

        // Verify ClientZoneStateCache preview highlights remote site inside bound settlement as VALID_IN_ZONE
        ZoneSummary summary = new ZoneSummary(
                zone.zoneId(), zone.name(), zone.tier(), zone.paired(), zone.cityPlannerZone(),
                zone.charterStonePos(), zone.controllerPos(), zone.centerPos(), zone.cubeBounds(), List.of());
        ClientZoneStateCache.handleSync(new SyncCivicGuiStatePayload(
                5.0D, 25.0D, 0, 0, 20, ServerHealthMonitor.ServerLoadLevel.LOW, 40.0D, 10000,
                List.of(summary), null));
        ClientZoneStateCache.PreviewEvaluation eval = ClientZoneStateCache.evaluatePreview(
                new AABB(stonePos.getX() - 18, 64, stonePos.getZ() + 12,
                        stonePos.getX() - 11, 70, stonePos.getZ() + 19));
        assertEquals(ClientZoneStateCache.ZonePreviewStatus.VALID_IN_ZONE, eval.status());
        assertNotNull(eval.warningMessage());
        assertTrue(eval.warningMessage().contains("Oakhold"));
    }

    @Test
    void structuralGeometryTallWindowsWalkableWallInnerFaceAndRotatedArmoryGoldsmithPass() throws Exception {
        List<String> templates = List.of(
                "city_grand_cathedral", "royal_chapel", "library_archive", "city_civic_guildhall",
                "gatehouse_fort", "apothecary_shop", "market_hall", "duplex_cottage",
                "stonemason_workshop", "city_goldsmith_atelier", "city_garrison_armory",
                "cottage_oak", "watchpost_starter", "castle_keep", "blacksmith_forge", "tavern_inn"
        );
        Map<ResourceLocation, BlueprintDefinition> loaded = loadTemplates(templates);

        // Both Goldsmith Atelier and Garrison Armory are rotated 90 degrees with default_facing = EAST
        BlueprintDefinition goldsmith = loaded.get(id("city_goldsmith_atelier"));
        BlueprintDefinition armory = loaded.get(id("city_garrison_armory"));
        assertEquals(Direction.EAST, goldsmith.defaultFacing());
        assertEquals(Direction.EAST, armory.defaultFacing());
        assertEquals(11, goldsmith.size().getX());
        assertEquals(13, goldsmith.size().getZ());
        assertEquals(9, armory.size().getX());
        assertEquals(11, armory.size().getZ());

        // Glass panes sit cleanly in Pass 2 after solid wall frames in Pass 1
        assertTrue(PlacementSorter.isSecondaryPassBlock(Blocks.GLASS_PANE.defaultBlockState()));
        assertTrue(PlacementSorter.isSecondaryPassBlock(Blocks.BLUE_STAINED_GLASS_PANE.defaultBlockState()));

        // Tall cathedral windows (0,2..5,4) and (14,2..5,4) sealed above by stone bricks at y=6
        BlueprintDefinition cathedral = loaded.get(id("city_grand_cathedral"));
        for (int z : new int[]{4, 8, 12}) {
            assertTrue(cathedral.blocks().containsKey(new BlockPos(0, 6, z)),
                    "Cathedral West tall window arch missing cap at y=6 z=" + z);
            assertTrue(cathedral.blocks().containsKey(new BlockPos(14, 6, z)),
                    "Cathedral East tall window arch missing cap at y=6 z=" + z);
        }

        // Verify solid walkable wall inner faces on walled city presets
        CityLayoutPlan skyPlan = CityLayoutPlanner.planCity(
                new BlockPos(0, 64, 0),
                CityPreset.SKY_FORTRESS,
                CityLayoutPlanner.PlanningOptions.forTier(SettlementTier.TOWN, CityPreset.SKY_FORTRESS),
                loaded,
                null
        );
        Map<BlockPos, BlockState> wallMap = new HashMap<>();
        for (RoadBlockOp op : skyPlan.roadNetwork().perimeterWallBlocks()) {
            wallMap.put(op.pos(), op.state());
        }
        BoundingBox cb = skyPlan.cityBounds();
        // Check a sample inner-face wall segment at ring==2 (cb.minZ() + 2, away from gate and corner watchtower)
        int sampleWallX = cb.minX() + 10;
        int sampleInnerZ = cb.minZ() + 2;
        assertNotNull(wallMap.get(new BlockPos(sampleWallX, 64, sampleInnerZ)), "Missing ring==2 inner face at groundY");
        assertNotNull(wallMap.get(new BlockPos(sampleWallX, 65, sampleInnerZ)), "Missing ring==2 inner face at groundY+1");
        assertNotNull(wallMap.get(new BlockPos(sampleWallX, 66, sampleInnerZ)), "Missing ring==2 inner face at groundY+2");

        // Verify street-facing doorway orientation: city_exclusive lot thresholds stay strictly inside inner city (never on wall ring)
        for (ZonedLot lot : skyPlan.lots()) {
            BlockPos conn = lot.roadConnectionPoint();
            int ringX = Math.min(conn.getX() - cb.minX(), cb.maxX() - conn.getX());
            int ringZ = Math.min(conn.getZ() - cb.minZ(), cb.maxZ() - conn.getZ());
            assertTrue(Math.min(ringX, ringZ) >= 3,
                    "Lot " + lot.lotId() + " doorway threshold " + conn + " faces into perimeter wall ring");
        }
    }

    @Test
    void undergroundCityHasUpwardSurfaceStaircasesAndRedstoneOreGemExtractorFarm() throws Exception {
        Map<ResourceLocation, BlueprintDefinition> catalog = loadTemplates(List.of(
                "watchpost_starter", "cottage_oak", "blacksmith_forge", "tavern_inn", "gatehouse_fort"
        ));
        BlockPos center = new BlockPos(0, 20, 0);
        CityLayoutPlan plan = CityLayoutPlanner.planCity(
                center,
                CityPreset.UNDERGROUND_CITY,
                CityLayoutPlanner.PlanningOptions.forTier(SettlementTier.VILLAGE, CityPreset.UNDERGROUND_CITY),
                catalog,
                null
        );

        // 1. Verify exclusive Automated Redstone Geode & Mineral Extractor lot is scheduled
        Optional<ZonedLot> extractorLot = plan.lots().stream()
                .filter(l -> CityFarmPlanner.isUndergroundMineralFarm(l.templateId()))
                .findFirst();
        assertTrue(extractorLot.isPresent(), "UNDERGROUND_CITY must include city_underground_mineral_extractor lot");
        BlueprintDefinition extractorBp = CityFarmPlanner.undergroundMineralExtractor();
        assertTrue(extractorBp.blocks().values().stream().anyMatch(s -> s.is(Blocks.REDSTONE_WIRE)));
        assertTrue(extractorBp.blocks().values().stream().anyMatch(s -> s.is(Blocks.OBSERVER)));
        assertTrue(extractorBp.blocks().values().stream().anyMatch(s -> s.is(Blocks.HOPPER)));

        // Verify mineral extractor cycles through ores & Ruby cleanly
        assertEquals(Blocks.DIAMOND_ORE, MineralExtractorBlockEntity.veinBlockForCycle(8).getBlock());
        assertTrue(MineralExtractorBlockEntity.isRubyCycle(11));
        assertFalse(MineralExtractorBlockEntity.rollCycleDrop(11).isEmpty());

        // 2. Verify upward grand staircases carve through stone up to surface elevation (y=40)
        TestWorld subterraneanWorld = new TestWorld();
        subterraneanWorld.floorY = 40; // surface grass/stone sits 20 blocks above city Y=20
        for (int x = -70; x <= 70; x++) {
            for (int z = -70; z <= 70; z++) {
                subterraneanWorld.blocks.put(new BlockPos(x, 40, z), Blocks.GRASS_BLOCK.defaultBlockState());
            }
        }
        CityTerrainPrepResult prep = RoadNetworkPlanner.planCitySitePrepAndGateApproaches(
                subterraneanWorld, plan, 8, Blocks.DEEPSLATE.defaultBlockState());
        boolean climbedToSurface = prep.gateApproachOps().stream()
                .anyMatch(op -> op.state().getBlock() instanceof StairBlock && op.pos().getY() >= 38);
        boolean carvedTunnelAir = prep.sitePrepOps().stream()
                .anyMatch(op -> op.targetState().isAir() && op.pos().getY() >= 30 && op.pos().getY() <= 40);
        assertTrue(climbedToSurface, "Underground City gate stairs must ascend all the way toward surface elevation");
        assertTrue(carvedTunnelAir, "Underground City upward staircase must carve tunnel headroom through overburden");
    }

    @Test
    void fireWardenExtinguishesFireExposedLavaAndFloodwaterWhilePreservingHearthsAndFountains() {
        TestWorld world = new TestWorld();
        world.floorY = 63;

        // 1. Suppressible fire
        BlockPos firePos = new BlockPos(4, 64, 4);
        world.blocks.put(firePos, Blocks.FIRE.defaultBlockState());
        assertTrue(HazardResponseService.isSuppressibleFire(world.getBlockState(firePos)));
        assertFalse(HazardResponseService.isSuppressibleFire(Blocks.CAMPFIRE.defaultBlockState()));

        // 2. Exposed hazard lava vs enclosed stone smithy hearth
        BlockPos exposedLavaPos = new BlockPos(8, 64, 4);
        world.blocks.put(exposedLavaPos, Blocks.LAVA.defaultBlockState());
        assertTrue(HazardResponseService.isExposedHazardLava(world, exposedLavaPos));
        assertEquals(Blocks.OBSIDIAN, HazardResponseService.suppressionReplacement(world.getBlockState(exposedLavaPos)).getBlock());

        BlockPos safeForgePos = new BlockPos(-6, 64, -6);
        world.blocks.put(safeForgePos, Blocks.LAVA.defaultBlockState());
        for (Direction d : Direction.Plane.HORIZONTAL) {
            world.blocks.put(safeForgePos.relative(d), Blocks.STONE_BRICKS.defaultBlockState());
        }
        assertFalse(HazardResponseService.isExposedHazardLava(world, safeForgePos),
                "Enclosed 4-walled forge hearth must NOT be extinguished by Fire Warden");

        // 3. Floodwater vs glass-covered courtyard well & farmland irrigation
        BlockPos floodPos = new BlockPos(6, 64, 6);
        world.blocks.put(floodPos, Blocks.WATER.defaultBlockState());
        assertTrue(HazardResponseService.isFloodwaterHazard(world, floodPos));
        assertEquals(Blocks.AIR, HazardResponseService.suppressionReplacement(world.getBlockState(floodPos)).getBlock());

        BlockPos safeWellWater = new BlockPos(-10, 64, 10);
        world.blocks.put(safeWellWater, Blocks.WATER.defaultBlockState());
        world.blocks.put(safeWellWater.above(), Blocks.LIGHT_BLUE_STAINED_GLASS.defaultBlockState());
        assertFalse(HazardResponseService.isFloodwaterHazard(world, safeWellWater),
                "Glass-covered courtyard well must NOT be drained");

        BlockPos safeCropWater = new BlockPos(12, 63, 12);
        world.blocks.put(safeCropWater, Blocks.WATER.defaultBlockState());
        world.blocks.put(safeCropWater.east(), Blocks.FARMLAND.defaultBlockState());
        assertFalse(HazardResponseService.isFloodwaterHazard(world, safeCropWater),
                "Farmland irrigation water must NOT be drained");

        // 4. Fire Warden auto-spawns in Village/Town rosters via SettlementCitizenManager
        CharterZoneSavedData zoneData = new CharterZoneSavedData();
        UUID settlementId = UUID.randomUUID();
        Map<UUID, CitizenProfession> spawnedMap = new LinkedHashMap<>();
        SettlementCitizenManager.CitizenWorld mockWorld = new SettlementCitizenManager.CitizenWorld() {
            @Override public boolean isLoaded(BlockPos pos) { return true; }
            @Override public boolean isCitizenAlive(UUID citizenUuid) { return spawnedMap.containsKey(citizenUuid); }
            @Override public void updateCitizenBinding(UUID u, BlockPos h, BlockPos w, CitizenProfession p, String n) {}
            @Override public Optional<UUID> spawnCitizen(UUID sId, BlockPos h, BlockPos w, int slot, CitizenProfession p, String n) {
                UUID u = UUID.randomUUID();
                spawnedMap.put(u, p);
                return Optional.of(u);
            }
            @Override public void despawnCitizen(UUID citizenUuid) { spawnedMap.remove(citizenUuid); }
        };
        CitizenRosterRecord roster = SettlementCitizenManager.syncCitizens(
                mockWorld, zoneData, settlementId, Level.OVERWORLD, BlockPos.ZERO,
                SettlementTier.TOWN, false, List.of(), System.currentTimeMillis(), 60, true);
        assertTrue(roster.slots().values().stream().anyMatch(e -> e.profession() == CitizenProfession.FIRE_WARDEN),
                "Town settlement must auto-spawn Fire Warden responders");
    }

    @Test
    void charterStoneTeleportationCostsZeroInCreativeOneEmeraldInSurvivalAndSyncsWaypoints() {
        assertTrue(SettlementTeleportService.isFreeTeleport(true));
        assertFalse(SettlementTeleportService.isFreeTeleport(false));
        assertTrue(SettlementTeleportService.canAffordTeleport(true, 0, 0));
        assertFalse(SettlementTeleportService.canAffordTeleport(false, 0, 0));
        assertTrue(SettlementTeleportService.canAffordTeleport(false, 1, 0));
        assertTrue(SettlementTeleportService.canAffordTeleport(false, 0, 1));
        assertEquals("Free in Creative", SettlementTeleportService.costTooltip(true));
        assertEquals("Cost: 1 Emerald", SettlementTeleportService.costTooltip(false));

        TestWorld world = new TestWorld();
        BlockPos destStone = new BlockPos(300, 64, -200);
        world.blocks.put(destStone, Blocks.STONE_BRICKS.defaultBlockState());
        BlockPos arrival = SettlementTeleportService.findSafeArrivalPos(world, destStone);
        assertFalse(arrival.equals(destStone));
        assertTrue(world.getBlockState(arrival).isAir());

        // Verify SyncCivicGuiStatePayload encodes & decodes worldSettlements cleanly
        SettlementWaypoint wp = new SettlementWaypoint(
                UUID.randomUUID(), "Silverport", SettlementTier.VILLAGE,
                Level.OVERWORLD.location(), destStone, true);
        SyncCivicGuiStatePayload payload = new SyncCivicGuiStatePayload(
                10.0D, 30.0D, 100, 4, 20, ServerHealthMonitor.ServerLoadLevel.LOW, 40.0D, 10000,
                List.of(), null, List.of(wp));
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        SyncCivicGuiStatePayload.STREAM_CODEC.encode(buf, payload);
        SyncCivicGuiStatePayload decoded = SyncCivicGuiStatePayload.STREAM_CODEC.decode(buf);
        assertEquals(1, decoded.worldSettlements().size());
        assertEquals("Silverport", decoded.worldSettlements().getFirst().name());
        assertEquals(destStone, decoded.worldSettlements().getFirst().charterStonePos());
    }

    @Test
    void survivalRecipesBonusChestVillageLootAndWanderingTraderAreConfigured() throws Exception {
        for (String recipeId : List.of(
                "blueprint_book", "charter_stone", "city_planner",
                "construction_controller", "garrison_command_post", "information_podium")) {
            String advPath = "data/charterwright/advancement/recipes/misc/" + recipeId + ".json";
            try (InputStream stream = getClass().getClassLoader().getResourceAsStream(advPath)) {
                assertNotNull(stream, "Missing recipe advancement: " + advPath);
                JsonObject obj = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
                assertTrue(obj.getAsJsonObject("criteria").has("has_starter_material"),
                        recipeId + " advancement missing starter material unlock trigger");
            }
        }

        // Verify NeoForge GlobalLootModifiers and subtables exist cleanly
        for (String resourcePath : List.of(
                "data/neoforge/loot_modifiers/global_loot_modifiers.json",
                "data/charterwright/loot_modifiers/spawn_bonus_chest.json",
                "data/charterwright/loot_modifiers/village_chests.json",
                "data/charterwright/loot_table/chests/bonus_chest_starter.json",
                "data/charterwright/loot_table/chests/village_starter_loot.json")) {
            try (InputStream stream = getClass().getClassLoader().getResourceAsStream(resourcePath)) {
                assertNotNull(stream, "Missing loot table or GLM JSON: " + resourcePath);
                JsonObject obj = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
                assertNotNull(obj);
            }
        }
        assertEquals(5, CharterwrightLootHandler.VILLAGE_CHEST_TARGETS.size());

        // Verify Wandering Trader offers cover all 6 starter/civic items at fair emerald prices
        Set<String> traderItems = CharterwrightTraderHandler.defaultOfferSpecs().stream()
                .map(CharterwrightTraderHandler.TraderOfferSpec::itemPath)
                .collect(java.util.stream.Collectors.toSet());
        assertTrue(traderItems.contains("blueprint_book"));
        assertTrue(traderItems.contains("charter_stone"));
        assertTrue(traderItems.contains("construction_controller"));
        assertTrue(traderItems.contains("garrison_command_post"));
        assertTrue(traderItems.contains("information_podium"));
        assertTrue(traderItems.contains("city_planner"));
    }
}
