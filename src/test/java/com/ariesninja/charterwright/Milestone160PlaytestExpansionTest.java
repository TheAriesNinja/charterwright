package com.ariesninja.charterwright;

import com.ariesninja.charterwright.ai.ParametricBlueprintCompiler;
import com.ariesninja.charterwright.ai.SemanticBuildingPlan;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.blueprint.BlueprintTransformer;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.city.CityBuildQueueManager;
import com.ariesninja.charterwright.city.CityLayoutPlan;
import com.ariesninja.charterwright.city.CityLayoutPlanner;
import com.ariesninja.charterwright.city.CityPreset;
import com.ariesninja.charterwright.city.RoadNetworkPlanner;
import com.ariesninja.charterwright.economy.CitizenEconomyService;
import com.ariesninja.charterwright.engine.ExteriorDoorwayStairPlanner;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.ariesninja.charterwright.entity.CitizenProfession;
import com.ariesninja.charterwright.entity.LeaderCombatLoadout;
import com.ariesninja.charterwright.entity.LeaderRank;
import com.ariesninja.charterwright.entity.SettlementCitizenManager;
import com.ariesninja.charterwright.entity.SettlementLeaderEntity;
import com.ariesninja.charterwright.network.CivicGuiActionPayload;
import com.ariesninja.charterwright.network.PodiumActionPayload;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload;
import com.ariesninja.charterwright.network.SyncPodiumRosterPayload;
import com.ariesninja.charterwright.raid.SettlementRaidManager;
import com.ariesninja.charterwright.registry.CWBlocks;
import com.ariesninja.charterwright.registry.CWItems;
import com.ariesninja.charterwright.registry.CWMenus;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import com.ariesninja.charterwright.zone.InformationPodiumService;
import com.ariesninja.charterwright.zone.InformationPodiumService.CensusCategory;
import com.ariesninja.charterwright.zone.InformationPodiumService.CensusEntry;
import com.ariesninja.charterwright.zone.InformationPodiumService.PodiumFilterTab;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Automated verification suite for the Charterwright v1.6.0 Playtest Fix &amp; Feature Expansion pass
 * covering Requirements 1 through 13.
 */
class Milestone160PlaytestExpansionTest {

    private static HolderLookup.Provider registryProvider;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registryProvider = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    @Test
    void leaderTenRankLoadoutProgressionAndPerimeterClamping() {
        LeaderCombatLoadout lord = LeaderCombatLoadout.forRank(LeaderRank.LORD);
        LeaderCombatLoadout count = LeaderCombatLoadout.forRank(LeaderRank.COUNT);
        LeaderCombatLoadout emperor = LeaderCombatLoadout.forRank(LeaderRank.EMPEROR);

        assertEquals(26.0D, lord.maxHealth());
        assertEquals(Items.IRON_SWORD, lord.mainHand());
        assertNull(lord.offHand());

        assertTrue(count.maxHealth() > lord.maxHealth());
        assertEquals(Items.SHIELD, count.offHand());

        assertEquals(60.0D, emperor.maxHealth());
        assertEquals(11.0D, emperor.attackDamage());
        assertEquals(Items.NETHERITE_SWORD, emperor.mainHand());
        assertEquals(Items.NETHERITE_CHESTPLATE, emperor.chestplate());

        int[] bounds = {-20, 20, -20, 20};
        assertTrue(SettlementLeaderEntity.isWithinSettlementPerimeter(new BlockPos(0, 64, 0), bounds, null, 24));
        assertTrue(SettlementLeaderEntity.isWithinSettlementPerimeter(new BlockPos(19, 64, -19), bounds, null, 24));
        assertFalse(SettlementLeaderEntity.isWithinSettlementPerimeter(new BlockPos(21, 64, 0), bounds, null, 24));
        assertFalse(SettlementLeaderEntity.isWithinSettlementPerimeter(new BlockPos(-25, 64, 0), bounds, null, 24));
    }

    @Test
    void informationPodiumCensusFilteringAndCodecRoundTrips() {
        assertNotNull(CWBlocks.INFORMATION_PODIUM.get());
        assertNotNull(CWItems.INFORMATION_PODIUM.get());
        assertNotNull(CWMenus.INFORMATION_PODIUM.get());

        List<CensusEntry> entries = List.of(
                new CensusEntry(UUID.randomUUID(), "Arthur", "Lord", CensusCategory.LEADER, 100, true,
                        new BlockPos(0, 64, 0), new BlockPos(0, 64, 0), new BlockPos(2, 64, 1),
                        "Inspecting Court", 26.0F, 26.0F),
                new CensusEntry(UUID.randomUUID(), "Bran", "Outpost Guard", CensusCategory.GUARD, 100, true,
                        new BlockPos(10, 64, 0), new BlockPos(10, 64, 0), new BlockPos(11, 64, 2),
                        "Patrolling Post", 20.0F, 20.0F),
                new CensusEntry(UUID.randomUUID(), "Caleb", "Blacksmith", CensusCategory.WORKER, 85, true,
                        new BlockPos(-8, 64, 4), new BlockPos(-6, 64, 4), new BlockPos(-7, 64, 4),
                        "Working Assigned Plot", 20.0F, 20.0F),
                new CensusEntry(UUID.randomUUID(), "Dora", "Baker", CensusCategory.WORKER, 40, false,
                        new BlockPos(5, 64, 5), new BlockPos(5, 64, 5), new BlockPos(4, 64, 6),
                        "Working (Needs Bed)", 20.0F, 20.0F),
                new CensusEntry(UUID.randomUUID(), "Elena", "Resident", CensusCategory.RESIDENT, 75, true,
                        new BlockPos(-12, 64, -10), new BlockPos(-12, 64, -10), new BlockPos(-10, 64, -8),
                        "Socializing in Town", 20.0F, 20.0F)
        );

        assertEquals(5, InformationPodiumService.filterEntries(entries, PodiumFilterTab.ALL).size());
        assertEquals(2, InformationPodiumService.filterEntries(entries, PodiumFilterTab.WORKERS).size());
        assertEquals(2, InformationPodiumService.filterEntries(entries, PodiumFilterTab.GUARDS).size());
        assertEquals(1, InformationPodiumService.filterEntries(entries, PodiumFilterTab.RESIDENTS).size());
        List<CensusEntry> lowMorale = InformationPodiumService.filterEntries(entries, PodiumFilterTab.LOW_MORALE);
        assertEquals(1, lowMorale.size());
        assertEquals("Dora", lowMorale.getFirst().name());

        UUID zoneId = UUID.randomUUID();
        SyncPodiumRosterPayload roster = new SyncPodiumRosterPayload(
                zoneId, "Oakridge", "Town", new BlockPos(0, 64, 0), entries);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        SyncPodiumRosterPayload.STREAM_CODEC.encode(buf, roster);
        SyncPodiumRosterPayload decoded = SyncPodiumRosterPayload.STREAM_CODEC.decode(buf);
        assertEquals(zoneId, decoded.zoneId());
        assertEquals(5, decoded.entries().size());
        assertEquals("Elena", decoded.entries().get(4).name());

        PodiumActionPayload act = new PodiumActionPayload(
                PodiumActionPayload.Action.RECALL_HOME,
                new BlockPos(1, 64, 1),
                zoneId,
                entries.getFirst().entityUuid()
        );
        FriendlyByteBuf actBuf = new FriendlyByteBuf(Unpooled.buffer());
        PodiumActionPayload.STREAM_CODEC.encode(actBuf, act);
        PodiumActionPayload decodedAct = PodiumActionPayload.STREAM_CODEC.decode(actBuf);
        assertEquals(PodiumActionPayload.Action.RECALL_HOME, decodedAct.action());
        assertEquals(entries.getFirst().entityUuid(), decodedAct.entityUuid());
    }

    @Test
    void cattleContainmentDisabledFencesDoorwayStairsAndBlockedGateRaidFallbacks() {
        // 1. Default decorative fencing disabled
        assertFalse(Config.isPerimeterFencingEnabled());

        // 2. Pasture containment interior checks & safe center clamping
        BoundingBox pen = new BoundingBox(10, 64, 10, 22, 70, 22);
        assertTrue(CityBuildQueueManager.isCowInsidePenInterior(new BlockPos(16, 65, 16), pen));
        assertFalse(CityBuildQueueManager.isCowInsidePenInterior(new BlockPos(10, 65, 16), pen)); // On perimeter fence
        assertFalse(CityBuildQueueManager.isCowInsidePenInterior(new BlockPos(11, 65, 16), pen)); // 1 block from fence
        BlockPos safeCenter = CityBuildQueueManager.computeSafePenInteriorPos(pen);
        assertTrue(CityBuildQueueManager.isCowInsidePenInterior(safeCenter, pen));

        // 3. Exterior doorway stairs generated for elevated doorway
        Map<BlockPos, BlockState> bpBlocks = new HashMap<>();
        bpBlocks.put(new BlockPos(0, 0, 0), Blocks.COBBLESTONE.defaultBlockState());
        bpBlocks.put(new BlockPos(2, 0, 0), Blocks.COBBLESTONE.defaultBlockState());
        bpBlocks.put(new BlockPos(1, 0, 0), Blocks.COBBLESTONE.defaultBlockState());
        bpBlocks.put(new BlockPos(1, 1, 0), Blocks.OAK_DOOR.defaultBlockState());
        bpBlocks.put(new BlockPos(1, 2, 0), Blocks.OAK_DOOR.defaultBlockState());
        BlueprintDefinition bp = new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "elevated_hut"),
                "Elevated Hut",
                "outpost",
                new net.minecraft.core.Vec3i(3, 3, 3),
                BlockPos.ZERO,
                Direction.NORTH,
                com.ariesninja.charterwright.api.TerrainPolicy.SURFACE_CLEARING,
                com.ariesninja.charterwright.api.FoundationMode.FULL_FOOTPRINT,
                bpBlocks,
                Map.of("entrance", List.of(new BlockPos(1, 1, 0)))
        );
        Map<BlockPos, BlockState> worldBlocks = new HashMap<>();
        // Elevated house at Y=67, natural street ground at Y=64 (3-block drop in front north Z=-1..-4)
        for (int x = -10; x <= 10; x++) {
            for (int z = -10; z <= 10; z++) {
                worldBlocks.put(new BlockPos(x, 63, z), Blocks.GRASS_BLOCK.defaultBlockState());
                for (int y = 50; y < 63; y++) {
                    worldBlocks.put(new BlockPos(x, y, z), Blocks.STONE.defaultBlockState());
                }
            }
        }
        StructuralSanitizer.WorldView view = createMemoryWorld(worldBlocks);
        List<RoadNetworkPlanner.RoadBlockOp> doorwayStairs = ExteriorDoorwayStairPlanner.planDoorwayStairs(
                view, bp, new BlockPos(0, 66, 0), RegionalPalette.OAK_COBBLE, null);
        assertFalse(doorwayStairs.isEmpty(), "Expected doorway stairs when threshold sits above surrounding terrain");
        assertTrue(doorwayStairs.stream().anyMatch(op -> op.state().getBlock() instanceof StairBlock),
                "Expected outward-facing StairBlock steps in doorway stairs");

        // 4. Blocked cardinal gates filtered & cavern fallback finds clear underground interior spots
        Map<BlockPos, BlockState> cavernBlocks = new HashMap<>();
        for (int x = -45; x <= 45; x++) {
            for (int z = -45; z <= 45; z++) {
                cavernBlocks.put(new BlockPos(x, 63, z), Blocks.DEEPSLATE.defaultBlockState());
                // Solid sealed mountain blocking all 4 outer gates (radius 25..36, Y=64..74)
                if (Math.abs(x) >= 24 || Math.abs(z) >= 24) {
                    for (int y = 64; y <= 74; y++) {
                        cavernBlocks.put(new BlockPos(x, y, z), Blocks.STONE.defaultBlockState());
                    }
                }
            }
        }
        SettlementRaidManager.RaidWorld raidWorld = createRaidWorld(cavernBlocks);
        CivicZoneRecord cavernZone = new CivicZoneRecord(
                UUID.randomUUID(), "Deephold", UUID.randomUUID(), Level.OVERWORLD,
                new BlockPos(0, 64, 0), null, false, true, SettlementTier.OUTPOST,
                new BlockPos(0, 64, 0), -24, 56, -24, 24, 96, 24, List.of(), true
        );
        List<Direction> openDirs = SettlementRaidManager.findOpenCardinalApproaches(raidWorld, cavernZone, null);
        assertTrue(openDirs.isEmpty(), "All 4 cardinal gates sealed by mountain wall should be skipped");
        List<BlockPos> cavernSpawns = SettlementRaidManager.computeCavernInteriorSpawnPositions(
                raidWorld, cavernZone, null, 3);
        assertEquals(3, cavernSpawns.size(), "Expected walkable cavern fallback spawn points inside dome");
        for (BlockPos sp : cavernSpawns) {
            assertTrue(sp.distSqr(cavernZone.charterStonePos()) >= 100.0D,
                    "Cavern spawn should stay >= 10 blocks away from Civic Core");
        }
    }

    @Test
    void configurableFoundationDepthDefault12AndGroundReachingGrandStaircases() {
        assertEquals(12, Config.getMaxFoundationFillDepth());
        assertEquals(1, Config.clampFoundationDepth(-10));
        assertEquals(128, Config.clampFoundationDepth(500));

        // NBT serialization & 1.6.0 backward-compat default
        CivicZoneRecord customDepthZone = new CivicZoneRecord(
                UUID.randomUUID(), "Skyhold", UUID.randomUUID(), Level.OVERWORLD,
                new BlockPos(0, 120, 0), null, false, true, SettlementTier.TOWN,
                new BlockPos(0, 120, 0), -56, 80, -56, 56, 160, 56,
                List.of(), true, false, List.of(), 48
        );
        CharterZoneSavedData data = new CharterZoneSavedData();
        data.upsertZone(customDepthZone);
        CompoundTag savedTag = data.save(new CompoundTag(), registryProvider);
        CharterZoneSavedData reloaded = CharterZoneSavedData.load(savedTag, registryProvider);
        assertEquals(48, reloaded.getById(customDepthZone.zoneId()).orElseThrow().maxFoundationDepth());

        // ZoneSummary & CivicGuiActionPayload SET_FOUNDATION_DEPTH
        SyncCivicGuiStatePayload.ZoneSummary summary = new SyncCivicGuiStatePayload.ZoneSummary(
                customDepthZone.zoneId(), "Skyhold", SettlementTier.TOWN, false, true,
                new BlockPos(0, 120, 0), null, new BlockPos(0, 120, 0), customDepthZone.cubeBounds(),
                List.of(), LeaderRank.KING, com.ariesninja.charterwright.entity.LeaderGender.MALE,
                com.ariesninja.charterwright.raid.RaidStatus.IDLE, 0, 0, 0, true,
                com.ariesninja.charterwright.entity.GuardPosture.PATROL_POST, 48
        );
        assertEquals(48, summary.maxFoundationDepth());
        assertNotNull(CivicGuiActionPayload.Action.valueOf("SET_FOUNDATION_DEPTH"));

        // Verify platform fills respect small depth (e.g. 4) while Grand Gate Staircases still reach ground at Y=64 from Y=110
        Map<BlockPos, BlockState> skyWorldMap = new HashMap<>();
        for (int x = -110; x <= 110; x++) {
            for (int z = -110; z <= 110; z++) {
                skyWorldMap.put(new BlockPos(x, 64, z), Blocks.GRASS_BLOCK.defaultBlockState());
                skyWorldMap.put(new BlockPos(x, 63, z), Blocks.STONE.defaultBlockState());
            }
        }
        StructuralSanitizer.WorldView skyWorld = createMemoryWorld(skyWorldMap);
        CityLayoutPlan skyPlan = CityLayoutPlanner.planCity(
                new BlockPos(0, 110, 0),
                CityPreset.SKY_FORTRESS,
                CityLayoutPlanner.PlanningOptions.fromPreset(CityPreset.SKY_FORTRESS).withMaxFoundationDepth(4),
                null,
                null
        );
        RoadNetworkPlanner.CityTerrainPrepResult prep = RoadNetworkPlanner.planCitySitePrepAndGateApproaches(
                skyWorld, skyPlan, 4, Blocks.DIRT.defaultBlockState());
        boolean hasLongStairStepBelow90 = prep.gateApproachOps().stream()
                .anyMatch(op -> op.pos().getY() <= 80 && op.state().getBlock() instanceof StairBlock);
        assertTrue(hasLongStairStepBelow90,
                "Expected Grand Gate Staircase to descend past Y=80 toward natural ground Y=64 regardless of maxFoundationDepth=4");
        // Verify foundation fill columns inside the city platform stop at depth 4 (no platform dirt/stone at Y=100 unless under staircase)
        boolean anyPlatformSitePrepAt100 = prep.sitePrepOps().stream()
                .anyMatch(op -> !op.targetState().isAir() && op.pos().getY() < 105 && Math.abs(op.pos().getX()) < 20 && Math.abs(op.pos().getZ()) < 20);
        assertFalse(anyPlatformSitePrepAt100,
                "Platform fill must clamp strictly to maxFoundationDepth=4");
    }

    @Test
    void allSixSurvivalRecipesValidateCleanlyAndPodiumTextureExists() throws Exception {
        List<String> recipeNames = List.of(
                "blueprint_book",
                "charter_stone",
                "construction_controller",
                "city_planner",
                "garrison_command_post",
                "information_podium"
        );
        for (String r : recipeNames) {
            String path = "/data/charterwright/recipe/" + r + ".json";
            try (InputStream in = Milestone160PlaytestExpansionTest.class.getResourceAsStream(path)) {
                assertNotNull(in, "Missing recipe JSON: " + path);
                JsonObject obj = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
                assertEquals("minecraft:crafting_shaped", obj.get("type").getAsString());
                assertEquals("charterwright:" + r, obj.getAsJsonObject("result").get("id").getAsString());
            }
        }
        try (InputStream in = Milestone160PlaytestExpansionTest.class.getResourceAsStream(
                "/assets/charterwright/textures/block/information_podium.png")) {
            assertNotNull(in, "Missing information_podium.png block texture");
            BufferedImage img = ImageIO.read(in);
            assertEquals(16, img.getWidth());
            assertEquals(16, img.getHeight());
        }
    }

    @Test
    void multiRoomParametricCompilerPartitionsMediumAndLargeBuildings() {
        SemanticBuildingPlan largeHouse = new SemanticBuildingPlan(
                "medieval",
                "Grand House",
                11,
                11,
                5,
                2,
                SemanticBuildingPlan.RoofType.GABLE,
                1,
                0,
                SemanticBuildingPlan.Palette.DEFAULTS,
                List.of(),
                List.of("lantern", "bookshelf")
        );
        BlueprintDefinition compiled = ParametricBlueprintCompiler.compile(
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "partition_test_house"),
                largeHouse
        );
        // Partition wall blocks exist strictly inside interior bounds (excluding exterior shell)
        int interiorWallBlocks = 0;
        for (Map.Entry<BlockPos, BlockState> e : compiled.blocks().entrySet()) {
            BlockPos p = e.getKey();
            if (p.getY() >= 1 && p.getY() <= 3 && !e.getValue().isAir()
                    && e.getValue().is(Blocks.OAK_PLANKS)
                    && p.getX() > 2 && p.getX() < compiled.size().getX() - 3
                    && p.getZ() > 2 && p.getZ() < compiled.size().getZ() - 3) {
                interiorWallBlocks++;
            }
        }
        assertTrue(interiorWallBlocks >= 4, "Expected internal room partition walls inside 11x11 compiled house, found " + interiorWallBlocks);
    }

    @Test
    void residentProfessionSkyAndUndergroundPresetsAndNineNewTemplatesValidate() throws Exception {
        // 1. RESIDENT profession & capacity
        assertTrue(CitizenProfession.RESIDENT.isResidentialOnly());
        assertTrue(CitizenEconomyService.produceForProfession(CitizenProfession.RESIDENT, 0, true).isEmpty());
        assertFalse(CitizenProfession.RESIDENT.createOffers((RegistryAccess) null, 80).isEmpty());
        assertTrue(SettlementCitizenManager.isResidentialHousingTemplate(
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "boarding_house")));
        assertEquals(4, SettlementCitizenManager.computeResidentialHousingCapacity(
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "boarding_house")));
        try (InputStream in = Milestone160PlaytestExpansionTest.class.getResourceAsStream(
                "/assets/charterwright/textures/entity/citizen/resident.png")) {
            assertNotNull(in, "Missing resident.png citizen skin");
            BufferedImage img = ImageIO.read(in);
            assertEquals(64, img.getWidth());
            assertEquals(64, img.getHeight());
        }

        // 2. SKY_FORTRESS & UNDERGROUND_CITY presets
        assertNotNull(CityPreset.valueOf("SKY_FORTRESS"));
        assertNotNull(CityPreset.valueOf("UNDERGROUND_CITY"));
        CityLayoutPlan ugPlan = CityLayoutPlanner.planCity(
                new BlockPos(0, 40, 0),
                CityPreset.UNDERGROUND_CITY,
                CityLayoutPlanner.PlanningOptions.fromPreset(CityPreset.UNDERGROUND_CITY),
                null,
                null
        );
        assertFalse(ugPlan.lots().isEmpty());
        assertFalse(ugPlan.roadNetwork().lampBlocks().isEmpty(), "Expected cavern arch ribs + lanterns");

        // 3. All 9 new JSON templates load, transform cleanly, and housing templates have >= 2 beds
        List<String> housingTemplates = List.of("city_townhouse", "duplex_cottage", "boarding_house", "courtyard_villa");
        List<String> cityExclusiveTemplates = List.of(
                "city_civic_guildhall", "city_grand_clocktower", "city_public_bathhouse",
                "city_garrison_armory", "city_cartwright_stables"
        );
        for (String name : housingTemplates) {
            BlueprintDefinition def = loadTemplate(name);
            int beds = countBeds(def);
            assertTrue(beds >= 2, "Expected >= 2 beds in housing template " + name + ", found " + beds);
            assertTrue(def.markers().containsKey("entrance"), "Expected entrance marker in " + name);
            assertNotNull(BlueprintTransformer.transform(def, Rotation.CLOCKWISE_90, Mirror.LEFT_RIGHT));
        }
        for (String name : cityExclusiveTemplates) {
            BlueprintDefinition def = loadTemplate(name);
            assertTrue(def.markers().containsKey("entrance"), "Expected entrance marker in " + name);
            assertNotNull(BlueprintTransformer.transform(def, Rotation.CLOCKWISE_180, Mirror.FRONT_BACK));
        }
    }

    private static BlueprintDefinition loadTemplate(String name) throws Exception {
        String path = "/data/charterwright/charterwright_templates/" + name + ".json";
        try (InputStream in = Milestone160PlaytestExpansionTest.class.getResourceAsStream(path)) {
            assertNotNull(in, "Missing blueprint template: " + path);
            JsonElement json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            return BlueprintDefinition.fromJson(
                    ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, name),
                    json.getAsJsonObject()
            );
        }
    }

    private static int countBeds(BlueprintDefinition def) {
        int count = 0;
        for (BlockState s : def.blocks().values()) {
            if (s.getBlock() instanceof BedBlock && s.getValue(BedBlock.PART) == BedPart.FOOT) {
                count++;
            }
        }
        return count;
    }

    private static StructuralSanitizer.WorldView createMemoryWorld(Map<BlockPos, BlockState> map) {
        return new StructuralSanitizer.WorldView() {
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
            public boolean isWithinWorldBorder(BoundingBox box) {
                return true;
            }

            @Override
            public boolean hasChunksAt(BoundingBox box) {
                return true;
            }

            @Override
            public boolean isInWorldBounds(BlockPos pos) {
                return pos.getY() >= -64 && pos.getY() < 320;
            }

            @Override
            public BlockState getBlockState(BlockPos pos) {
                return map.getOrDefault(pos.immutable(), Blocks.AIR.defaultBlockState());
            }

            @Override
            public boolean hasBlockEntity(BlockPos pos) {
                return false;
            }
        };
    }

    private static SettlementRaidManager.RaidWorld createRaidWorld(Map<BlockPos, BlockState> map) {
        return new SettlementRaidManager.RaidWorld() {
            @Override
            public ResourceKey<Level> dimension() {
                return Level.OVERWORLD;
            }

            @Override
            public boolean isLoaded(BlockPos pos) {
                return true;
            }

            @Override
            public boolean isPassable(BlockPos pos) {
                BlockState s = map.getOrDefault(pos.immutable(), Blocks.AIR.defaultBlockState());
                return s.isAir() || s.canBeReplaced();
            }

            @Override
            public boolean isSolidGround(BlockPos pos) {
                return StructuralSanitizer.isSolidGround(map.getOrDefault(pos.immutable(), Blocks.AIR.defaultBlockState()));
            }

            @Override
            public java.util.Optional<BlockPos> findSurfaceStandPos(BlockPos candidate) {
                for (int y = candidate.getY() + 10; y >= candidate.getY() - 10; y--) {
                    BlockPos p = new BlockPos(candidate.getX(), y, candidate.getZ());
                    if (isPassable(p) && isPassable(p.above()) && isSolidGround(p.below())) {
                        return java.util.Optional.of(p);
                    }
                }
                return java.util.Optional.empty();
            }

            @Override
            public boolean isInsidePlayerSafetyBubble(BlockPos candidate, double minDistanceBlocks) {
                return false;
            }

            @Override
            public boolean isEntityAlive(UUID entityUuid) {
                return false;
            }

            @Override
            public java.util.Optional<BlockPos> getEntityPos(UUID entityUuid) {
                return java.util.Optional.empty();
            }

            @Override
            public java.util.Optional<UUID> spawnRaider(
                    UUID zoneId,
                    com.ariesninja.charterwright.raid.RaidWaveConfig.RaiderKind kind,
                    BlockPos spawnPos,
                    BlockPos attackTarget
            ) {
                return java.util.Optional.of(UUID.randomUUID());
            }

            @Override
            public void discardRaider(UUID entityUuid) {
            }

            @Override
            public void discardAllRaidersForZone(UUID zoneId, BoundingBox bounds) {
            }

            @Override
            public void notifyZonePlayers(BlockPos center, String message) {
            }
        };
    }
}
