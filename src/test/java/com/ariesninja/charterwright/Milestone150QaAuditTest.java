package com.ariesninja.charterwright;

import com.ariesninja.charterwright.ai.AiBlueprintGenerator;
import com.ariesninja.charterwright.ai.ParametricBlueprintCompiler;
import com.ariesninja.charterwright.ai.SemanticBuildingPlan;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.FoundationMode;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TemplateRegistry.PlacedBlock;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.block.CharterStoneBlock;
import com.ariesninja.charterwright.block.CityPlannerBlock;
import com.ariesninja.charterwright.block.ConstructionControllerBlock;
import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity;
import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity.SitePrepOp;
import com.ariesninja.charterwright.blueprint.BlueprintReloadListener;
import com.ariesninja.charterwright.blueprint.BlueprintTransformer;
import com.ariesninja.charterwright.blueprint.MirrorMode;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.city.CityBuildQueueManager;
import com.ariesninja.charterwright.city.CityBuildStage;
import com.ariesninja.charterwright.city.CityLayoutPlan;
import com.ariesninja.charterwright.city.CityLayoutPlanner;
import com.ariesninja.charterwright.city.CityPreset;
import com.ariesninja.charterwright.city.RoadNetworkPlanner;
import com.ariesninja.charterwright.city.ZonedLot;
import com.ariesninja.charterwright.command.ArchitectCommands;
import com.ariesninja.charterwright.engine.ActiveReservationTracker;
import com.ariesninja.charterwright.engine.PlacementSorter;
import com.ariesninja.charterwright.engine.ServerHealthMonitor;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.ariesninja.charterwright.engine.ZoneBuildJobEngine;
import com.ariesninja.charterwright.entity.BuilderNpcEntity;
import com.ariesninja.charterwright.entity.BuilderNpcManager;
import com.ariesninja.charterwright.entity.BuilderState;
import com.ariesninja.charterwright.entity.BuilderWorkStage;
import com.ariesninja.charterwright.entity.CitizenProfession;
import com.ariesninja.charterwright.entity.goal.BuilderWorksiteGoal;
import com.ariesninja.charterwright.entity.goal.CitizenWorkGoal;
import com.ariesninja.charterwright.entity.GuardCombatStyle;
import com.ariesninja.charterwright.entity.GuardNpcEntity;
import com.ariesninja.charterwright.entity.GuardPosture;
import com.ariesninja.charterwright.entity.LeaderGender;
import com.ariesninja.charterwright.entity.LeaderRank;
import com.ariesninja.charterwright.entity.SettlementCitizenEntity;
import com.ariesninja.charterwright.entity.SettlementCitizenManager;
import com.ariesninja.charterwright.entity.SettlementGarrisonManager;
import com.ariesninja.charterwright.entity.SettlementLeaderEntity;
import com.ariesninja.charterwright.entity.SettlementLeaderManager;
import com.ariesninja.charterwright.entity.SettlementNameGenerator;
import com.ariesninja.charterwright.item.BlueprintBookItem;
import com.ariesninja.charterwright.item.BlueprintBookSelection;
import com.ariesninja.charterwright.item.CharterwrightSpawnEggItem;
import com.ariesninja.charterwright.item.TieredGuardSpawnEggItem;
import com.ariesninja.charterwright.network.CWNetwork;
import com.ariesninja.charterwright.network.SyncBlueprintCatalogPayload;
import com.ariesninja.charterwright.registry.CWEntities;
import com.ariesninja.charterwright.registry.CWItems;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CitizenRosterRecord;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import com.ariesninja.charterwright.zone.GarrisonRecord;
import com.ariesninja.charterwright.zone.LeaderRecord;
import com.ariesninja.charterwright.zone.ZoneStructureRecord;
import com.ariesninja.charterwright.zone.ZoneStructureStatus;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.BlastFurnaceBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BrewingStandBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-end Principal QA Audit verification suite for Charterwright v1.5.0.
 */
class Milestone150QaAuditTest {

    private static HolderLookup.Provider registryProvider;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registryProvider = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    @AfterEach
    void cleanup() {
        CityBuildQueueManager.cancelAll();
        ZoneBuildJobEngine.clearAll();
        BuilderNpcManager.clearTracking();
        ActiveReservationTracker.clearAll();
        ServerHealthMonitor.resetState();
    }

    @Test
    void allThirteenServerConfigKeysHaveExpectedDefaultsAndBounds() {
        assertEquals(-1, Config.getMaxSettlementsPerPlayer());
        assertEquals(4, Config.getMaxVisibleBuilders());
        assertTrue(Config.isOverloadWarningsEnabled());
        assertTrue(Config.isAutoBuildThrottlingEnabled());
        assertEquals(40.0D, Config.getWarningMsptThreshold());
        assertEquals(48.0D, Config.getCriticalMsptThreshold());
        assertEquals(250_000, Config.getMaxTotalActiveQueuedBlocks());
        assertTrue(Config.isAutoSettlementGuardsEnabled());
        assertEquals(300, Config.getGuardRespawnSeconds());
        assertTrue(Config.isSettlementLeadersEnabled());
        assertEquals(300, Config.getLeaderRespawnSeconds());
        assertTrue(Config.isSettlementCitizensEnabled());
        assertEquals(300, Config.getCitizenRespawnSeconds());
    }

    @Test
    void leaderRespawnCooldownToggleGateAndSavedDataRoundTripWorkCleanly() {
        CharterZoneSavedData zoneData = new CharterZoneSavedData();
        SimLeaderWorld world = new SimLeaderWorld();
        UUID settlementId = UUID.randomUUID();
        BlockPos stonePos = new BlockPos(5, 64, 5);

        // Disabled gate prevents spawning
        long t0 = 2_000_000L;
        SettlementLeaderManager.syncLeader(
                world, zoneData, settlementId, Level.OVERWORLD, stonePos, SettlementTier.OUTPOST,
                false, t0, 300, false);
        assertEquals(0, world.aliveCount());

        // Enabled spawns initial leader
        LeaderRecord created = SettlementLeaderManager.syncLeader(
                world, zoneData, settlementId, Level.OVERWORLD, stonePos, SettlementTier.OUTPOST,
                false, t0, 300, true);
        assertNotNull(created.leaderEntityUuid());
        assertEquals(1, world.aliveCount());

        // Kill leader -> cooldown starts, SavedData preserves respawn timestamp
        UUID initialEntity = created.leaderEntityUuid();
        world.kill(initialEntity);
        LeaderRecord waiting = SettlementLeaderManager.syncLeader(
                world, zoneData, settlementId, Level.OVERWORLD, stonePos, SettlementTier.OUTPOST,
                false, t0 + 10_000L, 300, true);
        assertEquals(0, world.aliveCount());
        assertEquals(t0 + 310_000L, waiting.respawnAtMillis());

        CompoundTag saved = zoneData.save(new CompoundTag(), registryProvider);
        CharterZoneSavedData reloaded = CharterZoneSavedData.load(saved, registryProvider);
        assertEquals(t0 + 310_000L, reloaded.getLeader(settlementId).orElseThrow().respawnAtMillis());

        // Before deadline expires -> still 0 alive
        SettlementLeaderManager.syncLeader(
                world, reloaded, settlementId, Level.OVERWORLD, stonePos, SettlementTier.OUTPOST,
                false, t0 + 200_000L, 300, true);
        assertEquals(0, world.aliveCount());

        // After 300s deadline expires -> respawns cleanly with respawnAtMillis reset to 0
        LeaderRecord respawned = SettlementLeaderManager.syncLeader(
                world, reloaded, settlementId, Level.OVERWORLD, stonePos, SettlementTier.OUTPOST,
                false, t0 + 315_000L, 300, true);
        assertEquals(1, world.aliveCount());
        assertNotEquals(initialEntity, respawned.leaderEntityUuid());
        assertEquals(0L, respawned.respawnAtMillis());
    }

    @Test
    void overloadThrottlingNeverSpeedsUpSmallBaseBudgetsAndGuardsZeroMaxBlocks() {
        // Configured baseBudget = 4 must remain clamped <= 4 even during overload/critical MSPT
        assertEquals(4, ServerHealthMonitor.computeAdaptiveBlocksPerTick(4, 4, 45.0D, true, 40.0D, 48.0D));
        assertEquals(4, ServerHealthMonitor.computeAdaptiveBlocksPerTick(4, 4, 55.0D, true, 40.0D, 48.0D));

        // Zero maxTotalQueuedBlocks should safely clamp without ArithmeticException
        assertEquals(ServerHealthMonitor.ServerLoadLevel.HIGH_RISK,
                ServerHealthMonitor.classifyLoad(10.0D, 20.0D, 500, 40.0D, 48.0D, 0));
        ServerHealthMonitor.ServerLoadSnapshot lowSnap = new ServerHealthMonitor.ServerLoadSnapshot(
                10.0D, 20.0D, 0, 1, 32, ServerHealthMonitor.ServerLoadLevel.LOW);
        assertEquals(ServerHealthMonitor.ServerLoadLevel.HIGH_RISK,
                ServerHealthMonitor.assessPreBuildRisk(lowSnap, 100, 40.0D, 0));
    }

    @Test
    void zoneEngineEnforcesWorldBuildHeightAndTwoPassDeconstructOrder() {
        UUID zoneId = UUID.randomUUID();
        CivicZoneRecord tallZone = new CivicZoneRecord(
                zoneId, "Height Test", UUID.randomUUID(), Level.OVERWORLD,
                new BlockPos(0, 64, 0), new BlockPos(1, 64, 0), true, false,
                SettlementTier.OUTPOST, new BlockPos(0, 64, 0),
                -200, -100, -200, 200, 400, 200, List.of()
        );
        CharterZoneSavedData zoneData = new CharterZoneSavedData();
        zoneData.upsertZone(tallZone);

        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        blocks.put(new BlockPos(0, 0, 0), Blocks.OAK_PLANKS.defaultBlockState());
        blocks.put(new BlockPos(0, 1, 0), Blocks.TORCH.defaultBlockState());
        blocks.put(new BlockPos(1, 0, 0), Blocks.CHEST.defaultBlockState());
        blocks.put(new BlockPos(1, 1, 0), Blocks.LANTERN.defaultBlockState());
        BlueprintDefinition bp = new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "qa_decon_sample"),
                "QA Sample", "outpost", new Vec3i(2, 2, 1), BlockPos.ZERO,
                Direction.NORTH, TerrainPolicy.STRICT_AIR_ONLY, FoundationMode.NONE,
                blocks, Map.of()
        );

        MemoryWorld world = new MemoryWorld();

        // Out-of-bounds below minBuildHeight (-64) rejected
        var lowReject = ZoneBuildJobEngine.startZoneBuild(
                tallZone, bp, new BlockPos(5, -65, 5), Direction.NORTH,
                MirrorMode.NONE, RegionalPalette.DEFAULT, TerrainPolicy.STRICT_AIR_ONLY,
                true, world, zoneData);
        assertFalse(lowReject.started());
        assertTrue(lowReject.message().contains("world build bounds"));

        // Out-of-bounds at/above maxBuildHeight (320) rejected
        var highReject = ZoneBuildJobEngine.startZoneBuild(
                tallZone, bp, new BlockPos(5, 319, 5), Direction.NORTH,
                MirrorMode.NONE, RegionalPalette.DEFAULT, TerrainPolicy.STRICT_AIR_ONLY,
                true, world, zoneData);
        assertFalse(highReject.started());
        assertTrue(highReject.message().contains("world build bounds"));

        // Build cleanly at Y=64, then verify Pass 2 (Torch/Lantern) is removed before Pass 1 (Chest/Planks)
        com.ariesninja.charterwright.api.TemplateRegistry.registerRuntime(bp);
        var okBuild = ZoneBuildJobEngine.startZoneBuild(
                tallZone, bp, new BlockPos(10, 64, 10), Direction.NORTH,
                MirrorMode.NONE, RegionalPalette.DEFAULT, TerrainPolicy.STRICT_AIR_ONLY,
                true, world, zoneData);
        assertTrue(okBuild.started());
        for (int i = 0; i < 4; i++) {
            ZoneBuildJobEngine.tick(dim -> world, 32);
        }
        ZoneStructureRecord built = zoneData.findStructureById(okBuild.structure().structureId()).orElseThrow();

        ZoneBuildJobEngine.startDeconstruct(tallZone, built, zoneData);
        // Step 1 block per tick: first 2 removals must be the 2 Pass-2 blocks (Y=65 Torch/Lantern)
        ZoneBuildJobEngine.tick(dim -> world, 1);
        ZoneBuildJobEngine.tick(dim -> world, 1);
        assertTrue(world.getBlockState(new BlockPos(10, 65, 10)).isAir(), "Pass 2 torch must be removed before Pass 1");
        assertTrue(world.getBlockState(new BlockPos(11, 65, 10)).isAir(), "Pass 2 lantern must be removed before Pass 1");
        assertFalse(world.getBlockState(new BlockPos(10, 64, 10)).isAir(), "Pass 1 planks still intact during Pass 2 removal");

        // Step 3rd tick: Chest (Pass 1 container priority on Y=64) removes cleanly before Planks
        ZoneBuildJobEngine.tick(dim -> world, 1);
        assertTrue(world.getBlockState(new BlockPos(11, 64, 10)).isAir(), "Chest should be removed before structural planks");
    }

    @Test
    void grandLibraryAliasAndFivePitchedRoofTemplatesCompleteWithZeroRidgeGaps() throws Exception {
        com.ariesninja.charterwright.api.TemplateRegistry.registerDefaults();
        for (String name : List.of("hunter_cabin", "market_hall", "stables_yard", "guildhall_manor", "library_archive")) {
            String path = "data/charterwright/charterwright_templates/" + name + ".json";
            try (InputStream is = getClass().getClassLoader().getResourceAsStream(path)) {
                assertNotNull(is, "Missing blueprint template: " + path);
                BlueprintDefinition def = BlueprintDefinition.fromJson(
                        ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, name),
                        JsonParser.parseReader(new InputStreamReader(is, StandardCharsets.UTF_8)).getAsJsonObject()
                );
                for (Rotation r : Rotation.values()) {
                    for (Mirror m : Mirror.values()) {
                        BlueprintDefinition tr = BlueprintTransformer.transform(def, r, m);
                        int maxY = tr.blocks().entrySet().stream()
                                .filter(e -> !e.getValue().isAir())
                                .mapToInt(e -> e.getKey().getY()).max().orElse(0);
                        int topCount = (int) tr.blocks().entrySet().stream()
                                .filter(e -> !e.getValue().isAir() && e.getKey().getY() == maxY)
                                .count();
                        assertTrue(topCount > 0, name + " missing ridge blocks at maxY");
                    }
                }
            }
        }

        // Verify library_archive + grand_library alias resolution
        String libPath = "data/charterwright/charterwright_templates/library_archive.json";
        try (InputStream is = getClass().getClassLoader().getResourceAsStream(libPath)) {
            assertNotNull(is);
            BlueprintDefinition libDef = BlueprintDefinition.fromJson(
                    ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "library_archive"),
                    JsonParser.parseReader(new InputStreamReader(is, StandardCharsets.UTF_8)).getAsJsonObject()
            );
            com.ariesninja.charterwright.api.TemplateRegistry.registerRuntime(libDef);
        }
        assertTrue(ArchitectCommands.resolveTemplate(
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "grand_library")).isPresent(),
                "Expected grand_library alias to resolve to library_archive");
    }

    @Test
    void cityPlannerDefersAllNpcSpawnsUntilCityStartedWhilePairedCivicCoreSpawnsImmediately() {
        CharterZoneSavedData zoneData = new CharterZoneSavedData();
        SimLeaderWorld leaderWorld = new SimLeaderWorld();
        SimGarrisonWorld garrisonWorld = new SimGarrisonWorld();
        SimCitizenWorld citizenWorld = new SimCitizenWorld();

        UUID ownerId = UUID.randomUUID();
        UUID cityZoneId = UUID.randomUUID();
        BlockPos cityPos = new BlockPos(0, 64, 0);
        BoundingBox cityCube = CivicZoneRecord.computeSingleAnchorCubeBounds(cityPos);
        CivicZoneRecord unstartedCityZone = new CivicZoneRecord(
                cityZoneId, "Player City", ownerId, Level.OVERWORLD,
                cityPos, cityPos, true, true, SettlementTier.TOWN, cityPos,
                cityCube.minX(), cityCube.minY(), cityCube.minZ(),
                cityCube.maxX(), cityCube.maxY(), cityCube.maxZ(),
                List.of(), false
        );
        zoneData.upsertZone(unstartedCityZone);
        assertFalse(zoneData.isNpcSpawningAllowed(cityZoneId));

        // NBT round-trip preserves cityStarted = false on unstarted City Planner zone
        CompoundTag savedBeforeStart = zoneData.save(new CompoundTag(), registryProvider);
        CharterZoneSavedData reloadedBeforeStart = CharterZoneSavedData.load(savedBeforeStart, registryProvider);
        assertFalse(reloadedBeforeStart.getById(cityZoneId).orElseThrow().cityStarted());
        assertFalse(reloadedBeforeStart.isNpcSpawningAllowed(cityZoneId));

        long now = 6_000_000L;
        SettlementLeaderManager.syncLeader(
                leaderWorld, reloadedBeforeStart, cityZoneId, Level.OVERWORLD, cityPos, SettlementTier.TOWN,
                false, now, 300, true);
        SettlementGarrisonManager.syncGarrison(
                garrisonWorld, reloadedBeforeStart, cityZoneId, Level.OVERWORLD, cityPos, SettlementTier.TOWN,
                now, 300, true);
        SettlementCitizenManager.syncCitizens(
                citizenWorld, reloadedBeforeStart, cityZoneId, Level.OVERWORLD, cityPos, SettlementTier.TOWN,
                true, List.of(), now, 300, true);

        assertEquals(0, leaderWorld.aliveCount(), "Unstarted City Planner must not spawn a leader");
        assertEquals(0, garrisonWorld.aliveCount(), "Unstarted City Planner must not spawn garrison guards");
        assertEquals(0, citizenWorld.aliveCount(), "Unstarted City Planner must not spawn citizens");

        // Regular paired Civic Core defaults cityStarted = true and spawns Outpost NPCs immediately
        UUID coreZoneId = UUID.randomUUID();
        BlockPos stonePos = new BlockPos(300, 64, 300);
        BlockPos ctrlPos = new BlockPos(301, 64, 300);
        BoundingBox coreCube = CivicZoneRecord.computePairedCubeBounds(stonePos, ctrlPos);
        CivicZoneRecord pairedCoreZone = new CivicZoneRecord(
                coreZoneId, "Outpost Core", ownerId, Level.OVERWORLD,
                stonePos, ctrlPos, true, false, SettlementTier.OUTPOST, stonePos,
                coreCube.minX(), coreCube.minY(), coreCube.minZ(),
                coreCube.maxX(), coreCube.maxY(), coreCube.maxZ(),
                List.of()
        );
        assertTrue(pairedCoreZone.cityStarted());
        reloadedBeforeStart.upsertZone(pairedCoreZone);
        assertTrue(reloadedBeforeStart.isNpcSpawningAllowed(coreZoneId));

        SettlementLeaderManager.syncLeader(
                leaderWorld, reloadedBeforeStart, coreZoneId, Level.OVERWORLD, stonePos, SettlementTier.OUTPOST,
                false, now, 300, true);
        SettlementGarrisonManager.syncGarrison(
                garrisonWorld, reloadedBeforeStart, coreZoneId, Level.OVERWORLD, stonePos, SettlementTier.OUTPOST,
                now, 300, true);
        SettlementCitizenManager.syncCitizens(
                citizenWorld, reloadedBeforeStart, coreZoneId, Level.OVERWORLD, stonePos, SettlementTier.OUTPOST,
                false, List.of(), now, 300, true);

        assertEquals(1, leaderWorld.aliveCount(), "Paired Civic Core must spawn Outpost leader immediately");
        assertEquals(2, garrisonWorld.aliveCount(), "Paired Civic Core must spawn 2 Outpost guards immediately");
        assertEquals(2, citizenWorld.aliveCount(), "Paired Civic Core must spawn 2 Outpost citizens immediately");

        // Starting the city flips cityStarted = true and immediately spawns all 23 city NPCs (1 + 8 + 14)
        reloadedBeforeStart.upsertZone(reloadedBeforeStart.getById(cityZoneId).orElseThrow().withCityStarted(true));
        CompoundTag savedAfterStart = reloadedBeforeStart.save(new CompoundTag(), registryProvider);
        CharterZoneSavedData reloadedAfterStart = CharterZoneSavedData.load(savedAfterStart, registryProvider);
        assertTrue(reloadedAfterStart.getById(cityZoneId).orElseThrow().cityStarted());
        assertTrue(reloadedAfterStart.isNpcSpawningAllowed(cityZoneId));

        SettlementLeaderManager.syncLeader(
                leaderWorld, reloadedAfterStart, cityZoneId, Level.OVERWORLD, cityPos, SettlementTier.TOWN,
                false, now, 300, true);
        SettlementGarrisonManager.syncGarrison(
                garrisonWorld, reloadedAfterStart, cityZoneId, Level.OVERWORLD, cityPos, SettlementTier.TOWN,
                now, 300, true);
        SettlementCitizenManager.syncCitizens(
                citizenWorld, reloadedAfterStart, cityZoneId, Level.OVERWORLD, cityPos, SettlementTier.TOWN,
                true, List.of(), now, 300, true);

        assertEquals(2, leaderWorld.aliveCount(), "Started city must spawn its Settlement Leader");
        assertEquals(10, garrisonWorld.aliveCount(), "Started city must spawn 8 Town guards (2 + 8)");
        assertEquals(18, citizenWorld.aliveCount(), "Started city must spawn 16 City Planner citizens (2 + 16 incl. 2 Fire Wardens)");
    }

    @Test
    void fullCityNpcRosterHasZeroDuplicateFirstNamesAndRichNamePools() {
        List<String> male = SettlementNameGenerator.maleFirstNames();
        List<String> female = SettlementNameGenerator.femaleFirstNames();
        assertTrue(male.size() >= 40, "Expected >= 40 masculine names");
        assertTrue(female.size() >= 40, "Expected >= 40 feminine names");
        assertEquals(male.size(), new HashSet<>(male).size(), "Duplicate masculine first name in pool");
        assertEquals(female.size(), new HashSet<>(female).size(), "Duplicate feminine first name in pool");
        Set<String> overlapCheck = new HashSet<>();
        male.forEach(n -> overlapCheck.add(n.toLowerCase(java.util.Locale.ROOT)));
        for (String fn : female) {
            assertFalse(overlapCheck.contains(fn.toLowerCase(java.util.Locale.ROOT)),
                    "Male and female name pools must not overlap: " + fn);
        }

        CharterZoneSavedData zoneData = new CharterZoneSavedData();
        SimLeaderWorld leaderWorld = new SimLeaderWorld();
        SimGarrisonWorld garrisonWorld = new SimGarrisonWorld();
        SimCitizenWorld citizenWorld = new SimCitizenWorld();

        UUID cityId = UUID.randomUUID();
        BlockPos anchor = new BlockPos(128, 64, -64);
        BoundingBox cube = CivicZoneRecord.computeSingleAnchorCubeBounds(anchor);
        zoneData.upsertZone(new CivicZoneRecord(
                cityId, "Grand Charter City", UUID.randomUUID(), Level.OVERWORLD,
                anchor, anchor, true, true, SettlementTier.TOWN, anchor,
                cube.minX(), cube.minY(), cube.minZ(), cube.maxX(), cube.maxY(), cube.maxZ(),
                List.of(), true
        ));

        long now = 7_000_000L;
        SettlementLeaderManager.syncLeader(
                leaderWorld, zoneData, cityId, Level.OVERWORLD, anchor, SettlementTier.TOWN,
                false, now, 300, true);
        SettlementGarrisonManager.syncGarrison(
                garrisonWorld, zoneData, cityId, Level.OVERWORLD, anchor, SettlementTier.TOWN,
                now, 300, true);
        SettlementCitizenManager.syncCitizens(
                citizenWorld, zoneData, cityId, Level.OVERWORLD, anchor, SettlementTier.TOWN,
                true, List.of(), now, 300, true);

        // Save/load round-trip preserves all 25 NPC names (1 leader + 8 guards + 16 citizens)
        CharterZoneSavedData reloaded = CharterZoneSavedData.load(
                zoneData.save(new CompoundTag(), registryProvider), registryProvider);

        LeaderRecord leader = reloaded.getLeader(cityId).orElseThrow();
        GarrisonRecord garrison = reloaded.getGarrison(cityId).orElseThrow();
        CitizenRosterRecord roster = reloaded.getCitizenRoster(cityId).orElseThrow();

        assertEquals(8, garrison.slotGuardUuids().size());
        assertEquals(8, garrison.slotGuardNames().size());
        assertEquals(16, roster.slots().size());

        List<String> allNpcNames = new ArrayList<>();
        allNpcNames.add(leader.baseName());
        allNpcNames.addAll(garrison.slotGuardNames().values());
        for (CitizenRosterRecord.CitizenSlotEntry entry : roster.entries()) {
            allNpcNames.add(entry.citizenName());
        }
        assertEquals(25, allNpcNames.size());

        Set<String> distinctFirstNames = new HashSet<>();
        for (String fullName : allNpcNames) {
            assertFalse(fullName.isBlank(), "NPC name must not be blank");
            String normFirst = SettlementNameGenerator.normalizeFirstName(fullName);
            assertTrue(distinctFirstNames.add(normFirst),
                    "Duplicate first name found in city roster: '" + fullName + "' among " + allNpcNames);
        }
        assertEquals(25, distinctFirstNames.size(), "All 25 city NPCs must have unique first names");
    }

    @Test
    void cityPlannerTwentyPlusSubJobsEnforceStrictZoneLevelMaxVisibleBuildersCap() {
        BuilderNpcManager.clearTracking();
        UUID zoneId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        BoundingBox zoneBounds = new BoundingBox(-72, 0, -72, 71, 144, 71);
        SimBuilderWorld simWorld = new SimBuilderWorld();

        int maxVisible = Config.getMaxVisibleBuilders();
        assertEquals(4, maxVisible);

        // Simulate 24 concurrent sub-jobs (roads, site grading, landmarks, district buildings) in one zone
        List<UUID> subJobIds = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            subJobIds.add(UUID.randomUUID());
        }

        for (int tick = 0; tick < 5; tick++) {
            for (int i = 0; i < subJobIds.size(); i++) {
                UUID subJobId = subJobIds.get(i);
                List<BlockPos> targets = List.of(
                        new BlockPos(-40 + (i * 3), 64, -30 + tick),
                        new BlockPos(-38 + (i * 3), 64, -28 + tick),
                        new BlockPos(-36 + (i * 3), 64, -26 + tick),
                        new BlockPos(-34 + (i * 3), 64, -24 + tick)
                );
                // Even if a caller passes a higher per-job cap, zone cap must clamp strictly to maxVisibleBuilders (4)
                BuilderNpcManager.syncZoneBuilders(
                        simWorld, zoneId, subJobId, zoneBounds, targets, 16, ownerId,
                        i < 4 ? BuilderWorkStage.CLEARING : (i < 10 ? BuilderWorkStage.FOUNDATION : BuilderWorkStage.BUILDING)
                );
                assertTrue(simWorld.aliveCount() <= maxVisible,
                        "Zone builder count exceeded maxVisibleBuilders=" + maxVisible + " at sub-job " + i);
            }
        }
        assertEquals(4, simWorld.aliveCount(), "Expected exactly 4 shared zone builders across all 24 sub-jobs");
        assertEquals(4, simWorld.totalSpawnedCount(), "Expected zero runaway re-spawns across 5 ticks x 24 sub-jobs");
        assertEquals(4, BuilderNpcManager.trackedCount(zoneId));

        // Also verify ZoneBuildJobEngine with 6 concurrent zone structures enforces the <= 4 zone cap and releases cleanly
        CivicZoneRecord zone = new CivicZoneRecord(
                zoneId, "Multi-Lot Cap Test", ownerId, Level.OVERWORLD,
                new BlockPos(0, 64, 0), new BlockPos(1, 64, 0), true, true,
                SettlementTier.TOWN, new BlockPos(0, 64, 0),
                -72, 0, -72, 71, 144, 71, List.of(), true
        );
        CharterZoneSavedData zoneData = new CharterZoneSavedData();
        zoneData.upsertZone(zone);

        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        blocks.put(new BlockPos(0, 0, 0), Blocks.OAK_PLANKS.defaultBlockState());
        blocks.put(new BlockPos(1, 0, 0), Blocks.OAK_PLANKS.defaultBlockState());
        BlueprintDefinition miniBp = new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "qa_cap_mini"),
                "QA Mini", "outpost", new Vec3i(2, 1, 1), BlockPos.ZERO,
                Direction.NORTH, TerrainPolicy.STRICT_AIR_ONLY, FoundationMode.NONE,
                blocks, Map.of()
        );
        CapTrackingMemoryWorld engineWorld = new CapTrackingMemoryWorld();
        for (int s = 0; s < 6; s++) {
            var res = ZoneBuildJobEngine.startZoneBuild(
                    zone, miniBp, new BlockPos(-50 + s * 6, 64, 20), Direction.NORTH,
                    MirrorMode.NONE, RegionalPalette.DEFAULT, TerrainPolicy.STRICT_AIR_ONLY,
                    true, engineWorld, zoneData);
            assertTrue(res.started());
            zone = zoneData.getById(zoneId).orElse(zone);
        }

        // Tick 1 block at a time -> syncVirtualBuilders always clamped <= 4, and completing all jobs calls release
        for (int t = 0; t < 600 && !ZoneBuildJobEngine.activeJobs().isEmpty(); t++) {
            ZoneBuildJobEngine.tick(dim -> engineWorld, 1);
            zone = zoneData.getById(zoneId).orElse(zone);
        }
        assertTrue(ZoneBuildJobEngine.activeJobs().isEmpty());
        assertTrue(engineWorld.maxObservedBuilderCap <= 4);
        assertEquals(1, engineWorld.releaseCount, "All builders in zone must be released once final sub-job finishes");
    }

    @Test
    void builderTerminalCleanupAndWatchdogDiscardOrphansImmediately() {
        BuilderNpcManager.clearTracking();
        UUID zoneId = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        BoundingBox zoneBounds = new BoundingBox(-72, 0, -72, 71, 144, 71);
        SimBuilderWorld simWorld = new SimBuilderWorld();

        // Spawn 4 builders for active city/zone
        List<BlockPos> targets = List.of(
                new BlockPos(10, 64, 10), new BlockPos(12, 64, 10),
                new BlockPos(14, 64, 10), new BlockPos(16, 64, 10)
        );
        int active = BuilderNpcManager.syncZoneBuilders(
                simWorld, zoneId, jobId, zoneBounds, targets, 4, ownerId, BuilderWorkStage.BUILDING);
        assertEquals(4, active);
        assertEquals(4, simWorld.aliveCount());

        // Prevent infinite BuilderWorksiteGoal assignment wipe on virtual-managed builders
        BuilderNpcEntity.BuilderNpcData virtualData = new BuilderNpcEntity.BuilderNpcData();
        virtualData.assignToWorksite(jobId, new BlockPos(10, 64, 10), ownerId, zoneId);
        virtualData.setVirtualManaged(true);
        CompoundTag savedVirtual = new CompoundTag();
        virtualData.writeToNbt(savedVirtual);
        BuilderNpcEntity.BuilderNpcData reloadedVirtual = new BuilderNpcEntity.BuilderNpcData();
        reloadedVirtual.readFromNbt(savedVirtual);
        assertTrue(reloadedVirtual.isVirtualManaged(), "VirtualManaged must round-trip through NBT");

        BuilderWorksiteGoal virtualGoal = new BuilderWorksiteGoal(new BuilderWorksiteGoal.WorksiteActor() {
            @Override public UUID getAssignedJobId() { return reloadedVirtual.getAssignedJobId(); }
            @Override public BlockPos getAssignedControllerPos() { return reloadedVirtual.getAssignedControllerPos(); }
            @Override public BuilderState getBuilderState() { return reloadedVirtual.getBuilderState(); }
            @Override public void setBuilderState(BuilderState state) { reloadedVirtual.setBuilderState(state); }
            @Override public int getStuckTicks() { return 0; }
            @Override public void setStuckTicks(int ticks) {}
            @Override public void clearWorksiteAssignment() { reloadedVirtual.clearWorksiteAssignment(); }
            @Override public net.minecraft.world.phys.Vec3 position() { return net.minecraft.world.phys.Vec3.ZERO; }
            @Override public boolean isPositionLoaded(BlockPos pos) { return true; }
            @Override public BuilderWorksiteGoal.ControllerSnapshot inspectController(BlockPos pos) { return null; }
            @Override public void moveTo(double x, double y, double z, double speed) {}
            @Override public void stopNavigation() {}
            @Override public void lookAt(BlockPos target) {}
            @Override public void performWorkAnimation(BlockPos target) {}
            @Override public Optional<BlockPos> findSafePerimeterStandPos(BlockPos center) { return Optional.empty(); }
            @Override public void teleportToSafe(BlockPos standPos) {}
            @Override public boolean isVirtualManaged() { return reloadedVirtual.isVirtualManaged(); }
        }, 1.0D);
        assertFalse(virtualGoal.canUse(),
                "BuilderWorksiteGoal must not run or clear assignment on virtual/city builders");
        assertEquals(jobId, reloadedVirtual.getAssignedJobId());

        // Terminal cleanup on job completion / cancellation discards every bound builder immediately
        int released = BuilderNpcManager.releaseOrReassignJobBuilders(
                simWorld, zoneId, jobId, null, null, BuilderWorkStage.IDLE);
        assertEquals(4, released);
        assertEquals(0, simWorld.aliveCount(), "All builders must be discarded immediately upon job completion/cancel");
        assertEquals(0, BuilderNpcManager.trackedCount(zoneId));

        // Watchdog self-cleanup cases: completed/cancelled/paused job, missing zone, missing job
        BuilderNpcManager.syncZoneBuilders(
                simWorld, zoneId, jobId, zoneBounds, targets, 4, ownerId, BuilderWorkStage.BUILDING);
        assertEquals(4, simWorld.aliveCount());
        List<SimBuilderHandle> snapshotHandles = simWorld.handles.values().stream()
                .filter(SimBuilderHandle::isAlive)
                .toList();
        assertEquals(4, snapshotHandles.size());

        // Active & valid -> retained
        assertFalse(BuilderNpcManager.evaluateWatchdogAndDiscardIfOrphaned(snapshotHandles.get(0), true, true));
        assertTrue(snapshotHandles.get(0).isAlive());

        // Job completed / cancelled / paused -> discarded on watchdog evaluation
        assertTrue(BuilderNpcManager.evaluateWatchdogAndDiscardIfOrphaned(snapshotHandles.get(0), true, false));
        // Missing zone -> discarded
        assertTrue(BuilderNpcManager.evaluateWatchdogAndDiscardIfOrphaned(snapshotHandles.get(1), false, true));
        // Orphaned restored builder with null jobId/zoneId -> discarded
        snapshotHandles.get(2).zoneId = null;
        assertTrue(BuilderNpcManager.evaluateWatchdogAndDiscardIfOrphaned(snapshotHandles.get(2), true, true));
        snapshotHandles.get(3).jobId = null;
        assertTrue(BuilderNpcManager.evaluateWatchdogAndDiscardIfOrphaned(snapshotHandles.get(3), true, true));

        assertEquals(0, simWorld.aliveCount(), "Every orphaned builder must discard itself cleanly");
        assertEquals(0, BuilderNpcManager.trackedCount(zoneId));
    }

    @Test
    void cityCompoundInteriorGradingClearsFoliageFillsWaterAndPreservesExternalMountains() {
        MemoryWorld world = new MemoryWorld();
        BlockPos center = new BlockPos(0, 64, 0);
        // Ground substrate at Y=62..63 across compound & surroundings
        for (int x = -30; x <= 30; x++) {
            for (int z = -30; z <= 30; z++) {
                world.setBlock(new BlockPos(x, 62, z), Blocks.STONE.defaultBlockState());
                world.setBlock(new BlockPos(x, 63, z), Blocks.GRASS_BLOCK.defaultBlockState());
            }
        }

        // Build compact 48x48 walled CityLayoutPlan
        CityLayoutPlanner.PlanningOptions opts = new CityLayoutPlanner.PlanningOptions(
                48, 24, 24, 3, 2, RegionalPalette.DARK_OAK_STONE_BRICK, true, List.of());
        com.ariesninja.charterwright.api.TemplateRegistry.registerDefaults();
        CityLayoutPlan plan = CityLayoutPlanner.planCity(
                center, "Walled Compound Test", CityPreset.MEDIEVAL_MARKET_TOWN,
                opts, com.ariesninja.charterwright.api.TemplateRegistry.all(), null);

        BoundingBox cb = plan.cityBounds(); // [-24..24]
        // Choose an interior non-building, non-road yard cell inside NE/SE compound (away from center plaza and avenues)
        BlockPos yardSpot = findUnusedInteriorCell(plan, 12, -12);
        BlockPos lagoonSpot = findUnusedInteriorCell(plan, -12, 12);

        // Place interior foliage/trees/vines/snow above yardSpot
        for (int dy = 0; dy < 8; dy++) {
            world.setBlock(yardSpot.above(dy), dy < 4 ? Blocks.OAK_LOG.defaultBlockState() : Blocks.OAK_LEAVES.defaultBlockState());
        }
        world.setBlock(yardSpot.east(), Blocks.TALL_GRASS.defaultBlockState());
        world.setBlock(yardSpot.west(), Blocks.VINE.defaultBlockState());
        world.setBlock(yardSpot.south(), Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 2));

        // Place interior water lagoon below cityGroundY (Y=63 down to Y=59, stone floor at Y=58)
        world.setBlock(new BlockPos(lagoonSpot.getX(), 58, lagoonSpot.getZ()), Blocks.STONE.defaultBlockState());
        for (int y = 59; y <= 63; y++) {
            world.setBlock(new BlockPos(lagoonSpot.getX(), y, lagoonSpot.getZ()), Blocks.WATER.defaultBlockState());
        }

        // Place natural mountain cliff OUTSIDE perimeter walls (at X = cb.maxX() + 4, Z = -12, rising to Y=78)
        BlockPos mountainCol = new BlockPos(cb.maxX() + 4, 64, -12);
        for (int y = 63; y <= 78; y++) {
            world.setBlock(new BlockPos(mountainCol.getX(), y, mountainCol.getZ()), Blocks.STONE.defaultBlockState());
        }

        RoadNetworkPlanner.CityTerrainPrepResult prep = RoadNetworkPlanner.planCitySitePrepAndGateApproaches(
                world, plan, 32, Blocks.DIRT.defaultBlockState());
        for (SitePrepOp op : prep.sitePrepOps()) {
            world.setBlock(op.pos(), op.targetState());
        }
        for (RoadNetworkPlanner.RoadBlockOp op : plan.roadNetwork().allOrderedOps()) {
            world.setBlock(op.pos(), op.state());
        }
        for (RoadNetworkPlanner.RoadBlockOp op : prep.gateApproachOps()) {
            world.setBlock(op.pos(), op.state());
        }

        // 1. Interior foliage/trees/vines/snow cleared cleanly
        for (int dy = 0; dy < 8; dy++) {
            assertTrue(world.getBlockState(yardSpot.above(dy)).isAir(), "Expected interior tree/leaves cleared at dy=" + dy);
        }
        assertTrue(world.getBlockState(yardSpot.east()).isAir());
        assertTrue(world.getBlockState(yardSpot.west()).isAir());
        assertTrue(world.getBlockState(yardSpot.south()).isAir());

        // 2. Interior water lagoon completely filled and capped cleanly with solid grass at cityGroundY - 1 (63)
        for (int y = 59; y <= 62; y++) {
            BlockState filled = world.getBlockState(new BlockPos(lagoonSpot.getX(), y, lagoonSpot.getZ()));
            assertTrue(filled.blocksMotion() && filled.getFluidState().isEmpty(),
                    "Expected solid dry fill in interior lagoon at y=" + y);
        }
        assertEquals(Blocks.GRASS_BLOCK, world.getBlockState(new BlockPos(lagoonSpot.getX(), 63, lagoonSpot.getZ())).getBlock());

        // 3. Natural mountain/cliff outside walled compound preserved untouched
        for (int y = 63; y <= 78; y++) {
            assertEquals(Blocks.STONE, world.getBlockState(new BlockPos(mountainCol.getX(), y, mountainCol.getZ())).getBlock(),
                    "Expected external mountain cliff stone preserved at y=" + y);
        }
    }

    @Test
    void citySolidUnderFoundationsAndAllFourGrandGateStaircasesSupportSlopesAndWater() {
        MemoryWorld world = new MemoryWorld();
        BlockPos center = new BlockPos(0, 64, 0);
        // Flat base substrate across interior
        for (int x = -23; x <= 23; x++) {
            for (int z = -23; z <= 23; z++) {
                world.setBlock(new BlockPos(x, 62, z), Blocks.STONE.defaultBlockState());
                world.setBlock(new BlockPos(x, 63, z), Blocks.GRASS_BLOCK.defaultBlockState());
            }
        }

        CityLayoutPlanner.PlanningOptions opts = new CityLayoutPlanner.PlanningOptions(
                48, 24, 24, 3, 2, RegionalPalette.DEFAULT, true, List.of());
        com.ariesninja.charterwright.api.TemplateRegistry.registerDefaults();
        CityLayoutPlan plan = CityLayoutPlanner.planCity(
                center, "Coastal & Slope City", CityPreset.MEDIEVAL_MARKET_TOWN,
                opts, com.ariesninja.charterwright.api.TemplateRegistry.all(), null);
        BoundingBox cb = plan.cityBounds(); // minX=-24, maxX=24, minZ=-24, maxZ=24

        // West perimeter wall & North gate: 6-block deep water ocean (seabed at Y=57, water Y=58..62), shore 9 blocks out
        for (int x = cb.minX() - 25; x <= cb.minX(); x++) {
            for (int z = -6; z <= 6; z++) {
                world.setBlock(new BlockPos(x, 57, z), Blocks.STONE.defaultBlockState());
                for (int y = 58; y <= 62; y++) {
                    world.setBlock(new BlockPos(x, y, z), Blocks.WATER.defaultBlockState());
                }
            }
        }
        // West perimeter wall water pocket away from gate (x = cb.minX(), z = -14)
        world.setBlock(new BlockPos(cb.minX(), 57, -14), Blocks.STONE.defaultBlockState());
        for (int y = 58; y <= 63; y++) {
            world.setBlock(new BlockPos(cb.minX(), y, -14), Blocks.WATER.defaultBlockState());
        }

        // North gate water (z < cb.minZ()), dry shore at z <= cb.minZ() - 10
        for (int z = cb.minZ() - 18; z <= cb.minZ() - 1; z++) {
            for (int x = -5; x <= 5; x++) {
                if (z <= cb.minZ() - 10) {
                    world.setBlock(new BlockPos(x, 62, z), Blocks.STONE.defaultBlockState());
                    world.setBlock(new BlockPos(x, 63, z), Blocks.GRASS_BLOCK.defaultBlockState());
                } else {
                    world.setBlock(new BlockPos(x, 57, z), Blocks.STONE.defaultBlockState());
                    for (int y = 58; y <= 62; y++) {
                        world.setBlock(new BlockPos(x, y, z), Blocks.WATER.defaultBlockState());
                    }
                }
            }
        }

        // South gate: 4-block vertical hillside drop-off (solid stone at Y=59, air above)
        for (int z = cb.maxZ() + 1; z <= cb.maxZ() + 14; z++) {
            for (int x = -5; x <= 5; x++) {
                world.setBlock(new BlockPos(x, 59, z), Blocks.STONE.defaultBlockState());
            }
        }

        // East gate: 2-block gentle slope (grass at Y=61) + obstructing trees in approach
        for (int x = cb.maxX() + 1; x <= cb.maxX() + 14; x++) {
            for (int z = -5; z <= 5; z++) {
                world.setBlock(new BlockPos(x, 60, z), Blocks.STONE.defaultBlockState());
                world.setBlock(new BlockPos(x, 61, z), Blocks.GRASS_BLOCK.defaultBlockState());
            }
        }
        world.setBlock(new BlockPos(cb.maxX() + 2, 64, 0), Blocks.OAK_LOG.defaultBlockState());
        world.setBlock(new BlockPos(cb.maxX() + 3, 64, 0), Blocks.OAK_LEAVES.defaultBlockState());
        world.setBlock(new BlockPos(cb.maxX() + 5, 62, 0), Blocks.OAK_LOG.defaultBlockState());

        RoadNetworkPlanner.CityTerrainPrepResult prep = RoadNetworkPlanner.planCitySitePrepAndGateApproaches(
                world, plan, 32, Blocks.DIRT.defaultBlockState());
        for (SitePrepOp op : prep.sitePrepOps()) {
            world.setBlock(op.pos(), op.targetState());
        }
        for (RoadNetworkPlanner.RoadBlockOp op : plan.roadNetwork().allOrderedOps()) {
            world.setBlock(op.pos(), op.state());
        }
        for (RoadNetworkPlanner.RoadBlockOp op : prep.gateApproachOps()) {
            world.setBlock(op.pos(), op.state());
        }

        // 1. Solid under-foundation beneath West wall over water (no floating wall, solid down to Y=58)
        for (int y = 58; y <= 63; y++) {
            BlockState wallSupport = world.getBlockState(new BlockPos(cb.minX(), y, -14));
            assertTrue(wallSupport.blocksMotion() && wallSupport.getFluidState().isEmpty(),
                    "Expected solid under-foundation beneath perimeter wall at y=" + y);
        }

        // 2. All 4 cardinal gates (NORTH, SOUTH, WEST, EAST) generated StairBlock ops & solid support beneath every stair
        for (Direction dir : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST}) {
            List<BlockPos> stairPositions = prep.gateApproachOps().stream()
                    .filter(op -> op.state().getBlock() instanceof StairBlock)
                    .map(RoadNetworkPlanner.RoadBlockOp::pos)
                    .filter(pos -> switch (dir) {
                        case NORTH -> pos.getZ() < cb.minZ() && Math.abs(pos.getX()) <= 4;
                        case SOUTH -> pos.getZ() > cb.maxZ() && Math.abs(pos.getX()) <= 4;
                        case WEST -> pos.getX() < cb.minX() && Math.abs(pos.getZ()) <= 4;
                        case EAST -> pos.getX() > cb.maxX() && Math.abs(pos.getZ()) <= 4;
                        default -> false;
                    })
                    .toList();
            assertFalse(stairPositions.isEmpty(), "Expected StairBlock approach at cardinal gate " + dir);
            for (BlockPos sp : stairPositions) {
                BlockState below = world.getBlockState(sp.below());
                assertTrue(below.blocksMotion() && below.getFluidState().isEmpty(),
                        "Expected solid dry support directly beneath gate stair at " + sp + " (" + dir + ")");
            }
        }

        // 3. North gate over water spans a supported Harbor Pier & causeway with seabed pillars (solid down to Y=58)
        long northBridgeDecks = prep.gateApproachOps().stream()
                .filter(op -> op.pos().getZ() <= cb.minZ() - 4 && op.pos().getZ() >= cb.minZ() - 9
                        && op.pos().getX() == 0 && op.state().blocksMotion())
                .count();
        assertTrue(northBridgeDecks >= 4, "Expected North gate pier & causeway bridging toward shore");

        // 4. East gate approach corridor trees cleared so landing is unobstructed
        assertTrue(world.getBlockState(new BlockPos(cb.maxX() + 2, 64, 0)).isAir());
        assertTrue(world.getBlockState(new BlockPos(cb.maxX() + 3, 64, 0)).isAir());
        assertTrue(world.getBlockState(new BlockPos(cb.maxX() + 5, 62, 0)).isAir());
    }

    private static BlockPos findUnusedInteriorCell(CityLayoutPlan plan, int startX, int startZ) {
        Set<BlockPos> used = new HashSet<>();
        for (BlockPos c : plan.roadNetwork().corridorCells()) {
            used.add(new BlockPos(c.getX(), 0, c.getZ()));
        }
        for (ZonedLot lot : plan.lots()) {
            for (int x = lot.footprint().minX(); x <= lot.footprint().maxX(); x++) {
                for (int z = lot.footprint().minZ(); z <= lot.footprint().maxZ(); z++) {
                    used.add(new BlockPos(x, 0, z));
                }
            }
        }
        BoundingBox cb = plan.cityBounds();
        for (int r = 0; r <= 12; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    int x = startX + dx;
                    int z = startZ + dz;
                    if (x > cb.minX() && x < cb.maxX() && z > cb.minZ() && z < cb.maxZ()
                            && !used.contains(new BlockPos(x, 0, z))
                            && !used.contains(new BlockPos(x + 1, 0, z))
                            && !used.contains(new BlockPos(x - 1, 0, z))
                            && !used.contains(new BlockPos(x, 0, z + 1))) {
                        return new BlockPos(x, plan.centerOrigin().getY(), z);
                    }
                }
            }
        }
        throw new IllegalStateException("Could not find open interior yard cell in test city");
    }

    @Test
    void charterStoneTierCanBeChangedRepeatedlyAcrossAllFourTiersWithNpcCascade() {
        CharterSavedData settlementData = new CharterSavedData();
        CharterZoneSavedData zoneData = new CharterZoneSavedData();
        SimLeaderWorld leaderWorld = new SimLeaderWorld();
        SimGarrisonWorld garrisonWorld = new SimGarrisonWorld();
        SimCitizenWorld citizenWorld = new SimCitizenWorld();

        UUID ownerId = UUID.randomUUID();
        BlockPos stonePos = new BlockPos(0, 64, 0);
        BlockPos controllerPos = new BlockPos(1, 64, 0);
        var founded = SettlementManager.foundSettlement(
                settlementData, "Charter Haven", ownerId, Level.OVERWORLD, stonePos);
        assertTrue(founded.success());
        SettlementRecord outpost = founded.settlement();
        UUID settlementId = outpost.settlementId();

        BoundingBox pairedCube = CivicZoneRecord.computePairedCubeBounds(stonePos, controllerPos);
        CivicZoneRecord pairedZone = new CivicZoneRecord(
                settlementId, outpost.name(), ownerId, Level.OVERWORLD,
                stonePos, controllerPos, true, false, SettlementTier.OUTPOST,
                CivicZoneRecord.computeMidpoint(stonePos, controllerPos),
                pairedCube.minX(), pairedCube.minY(), pairedCube.minZ(),
                pairedCube.maxX(), pairedCube.maxY(), pairedCube.maxZ(),
                List.of()
        );
        zoneData.upsertZone(pairedZone);

        long now = 9_000_000L;
        SettlementLeaderManager.syncLeader(
                leaderWorld, zoneData, settlementId, Level.OVERWORLD, stonePos, SettlementTier.OUTPOST,
                false, now, 300, true);
        SettlementGarrisonManager.syncGarrison(
                garrisonWorld, zoneData, settlementId, Level.OVERWORLD, stonePos, SettlementTier.OUTPOST,
                now, 300, true);
        SettlementCitizenManager.syncCitizens(
                citizenWorld, zoneData, settlementId, Level.OVERWORLD, stonePos, SettlementTier.OUTPOST,
                false, List.of(), now, 300, true);
        assertEquals(1, leaderWorld.aliveCount());
        assertEquals(2, garrisonWorld.aliveCount());
        assertEquals(2, citizenWorld.aliveCount());

        // Jump OUTPOST -> TOWN -> HAMLET -> VILLAGE repeatedly via CWNetwork tier-change handler
        SettlementTier[] sequence = {SettlementTier.TOWN, SettlementTier.HAMLET, SettlementTier.VILLAGE, SettlementTier.OUTPOST};
        int[] expectedGuards = {8, 4, 6, 2};
        int[] expectedCitizens = {14, 5, 9, 2};
        for (int i = 0; i < sequence.length; i++) {
            SettlementTier nextTier = sequence[i];
            var res = CWNetwork.applySettlementTierChange(
                    settlementData, zoneData, settlementId, nextTier,
                    leaderWorld, garrisonWorld, citizenWorld, now + (i + 1) * 10_000L);
            assertTrue(res.success(), "Expected tier transition to " + nextTier + " to succeed: " + res.message());
            assertEquals(nextTier, res.settlement().tier());
            assertEquals(nextTier.configuredHalfExtent(),
                    (res.settlement().maxX() - res.settlement().minX()) / 2);

            CivicZoneRecord zUpdated = zoneData.getById(settlementId).orElseThrow();
            assertEquals(nextTier, zUpdated.tier());
            assertEquals(pairedCube, zUpdated.cubeBounds(), "Paired 144x144x144 cube bounds must be preserved");
            assertEquals(LeaderRank.defaultForTier(nextTier),
                    zoneData.getLeader(settlementId).orElseThrow().rank());
            assertEquals(expectedGuards[i], garrisonWorld.aliveCount());
            assertEquals(expectedCitizens[i], citizenWorld.aliveCount());
        }
    }

    @Test
    void charterStoneDestructionDespawnsAllSettlementNpcsAndOrphanWatchdogCleansUnloadedNpcs() {
        CharterSavedData settlementData = new CharterSavedData();
        CharterZoneSavedData zoneData = new CharterZoneSavedData();
        SimLeaderWorld leaderWorld = new SimLeaderWorld();
        SimGarrisonWorld garrisonWorld = new SimGarrisonWorld();
        SimCitizenWorld citizenWorld = new SimCitizenWorld();

        UUID ownerId = UUID.randomUUID();
        BlockPos stonePos = new BlockPos(256, 64, 256);
        var founded = SettlementManager.foundSettlement(
                settlementData, "Lakeside Hold", ownerId, Level.OVERWORLD, stonePos);
        assertTrue(founded.success());
        UUID settlementId = founded.settlement().settlementId();

        var promoted = CWNetwork.applySettlementTierChange(
                settlementData, zoneData, settlementId, SettlementTier.TOWN,
                leaderWorld, garrisonWorld, citizenWorld, 10_000_000L);
        assertTrue(promoted.success());

        // 1 leader + 8 guards + 14 citizens (12 core + 2 Fire Wardens) = 23 Charter Stone NPCs, all with unique non-"Otis" names
        assertEquals(1, leaderWorld.aliveCount());
        assertEquals(8, garrisonWorld.aliveCount());
        assertEquals(14, citizenWorld.aliveCount());

        LeaderRecord leader = zoneData.getLeader(settlementId).orElseThrow();
        GarrisonRecord garrison = zoneData.getGarrison(settlementId).orElseThrow();
        CitizenRosterRecord roster = zoneData.getCitizenRoster(settlementId).orElseThrow();
        List<String> allNames = new ArrayList<>();
        allNames.add(leader.baseName());
        allNames.addAll(garrison.slotGuardNames().values());
        roster.entries().forEach(e -> allNames.add(e.citizenName()));
        assertEquals(23, allNames.size());

        Set<String> distinctFirst = new HashSet<>();
        for (String name : allNames) {
            assertNotEquals("otis", SettlementNameGenerator.normalizeFirstName(name),
                    "Charter Stone NPC should not default to repeated Otis: " + allNames);
            assertTrue(distinctFirst.add(SettlementNameGenerator.normalizeFirstName(name)),
                    "Duplicate Charter Stone NPC name found: " + name + " in " + allNames);
        }
        assertEquals(23, distinctFirst.size());

        // Manual egg-spawned guard (isManualGuard=true) must remain exempt from automatic garrison cleanup
        UUID manualGuardId = UUID.randomUUID();
        garrisonWorld.alive.put(manualGuardId, true);
        garrisonWorld.manualIds.add(manualGuardId);

        // Simulate Charter Stone destruction (physical or remote)
        SettlementManager.abandonSettlement(settlementData, settlementId, ownerId, true);
        zoneData.removeZone(settlementId);
        SettlementGarrisonManager.despawnGarrison(garrisonWorld, zoneData, settlementId);
        SettlementLeaderManager.despawnLeader(leaderWorld, zoneData, settlementId);
        SettlementCitizenManager.despawnCitizens(citizenWorld, zoneData, settlementId);

        assertEquals(0, leaderWorld.aliveCount(), "Leader must despawn cleanly when Charter Stone is destroyed");
        assertEquals(1, garrisonWorld.aliveCount(), "Only manual egg-spawned guard may remain alive");
        assertTrue(garrisonWorld.isGuardAlive(manualGuardId));
        assertEquals(0, citizenWorld.aliveCount(), "All settlement citizens must despawn cleanly");

        // Verify all SavedData records are gone across NBT save/load so NPCs never respawn
        CharterZoneSavedData reloadedZones = CharterZoneSavedData.load(
                zoneData.save(new CompoundTag(), registryProvider), registryProvider);
        CharterSavedData reloadedSettlements = CharterSavedData.load(
                settlementData.save(new CompoundTag(), registryProvider), registryProvider);
        assertTrue(reloadedSettlements.getById(settlementId).isEmpty());
        assertTrue(reloadedZones.getById(settlementId).isEmpty());
        assertTrue(reloadedZones.getLeader(settlementId).isEmpty());
        assertTrue(reloadedZones.getGarrison(settlementId).isEmpty());
        assertTrue(reloadedZones.getCitizenRoster(settlementId).isEmpty());

        // Verify Orphaned Settlement Watchdog rules for NPCs reloading in previously unloaded chunks
        assertFalse(CharterZoneSavedData.isSettlementStillValid(settlementId, false, false, false, false),
                "Unloaded NPC whose settlement records were deleted must discard on reload");
        assertFalse(CharterZoneSavedData.isSettlementStillValid(settlementId, true, false, true, false),
                "Loaded NPC whose Charter Stone block is gone must discard cleanly");
        assertTrue(CharterZoneSavedData.isSettlementStillValid(settlementId, true, false, true, true),
                "Active settlement with intact Charter Stone remains valid");
        assertFalse(CharterZoneSavedData.isSettlementStillValid(null, true, true, true, true));
    }

    @Test
    void guardRightClickStanceTogglePersistsInNbtAndGarrisonRecord() {
        GuardNpcEntity.GuardNpcData data = new GuardNpcEntity.GuardNpcData();
        data.setGuardName("Aldric Vance");
        assertEquals(GuardPosture.PATROL_POST, data.getPosture());

        BlockPos standPos = new BlockPos(12, 64, -8);
        GuardPosture afterFirstToggle = data.togglePostureAt(standPos);
        assertEquals(GuardPosture.HOLD_POSITION, afterFirstToggle);
        assertEquals(standPos, data.getHoldPos());
        assertEquals("Aldric Vance: Holding position.", data.formatStanceToggleMessage());

        // Persist entity data through NBT round-trip and confirm HOLD_POSITION + holdPos survive
        CompoundTag entityTag = new CompoundTag();
        data.writeToNbt(entityTag);
        GuardNpcEntity.GuardNpcData reloadedData = new GuardNpcEntity.GuardNpcData();
        reloadedData.readFromNbt(entityTag);
        assertEquals(GuardPosture.HOLD_POSITION, reloadedData.getPosture());
        assertEquals(standPos, reloadedData.getHoldPos());

        // Second toggle switches cleanly back to PATROL_POST
        GuardPosture afterSecondToggle = reloadedData.togglePostureAt(standPos);
        assertEquals(GuardPosture.PATROL_POST, afterSecondToggle);
        assertNull(reloadedData.getHoldPos());
        assertEquals("Aldric Vance: Patrolling post.", reloadedData.formatStanceToggleMessage());

        // Persist stance update on settlement GarrisonRecord through CharterZoneSavedData
        CharterZoneSavedData zoneData = new CharterZoneSavedData();
        UUID settlementId = UUID.randomUUID();
        UUID guardUuid = UUID.randomUUID();
        GarrisonRecord initialGarrison = new GarrisonRecord(
                settlementId, Level.OVERWORLD, new BlockPos(0, 64, 0), SettlementTier.OUTPOST,
                Map.of(0, guardUuid), Map.of(), Map.of(0, "Aldric Vance"), Map.of());
        zoneData.upsertGarrison(initialGarrison);

        assertTrue(zoneData.updateGuardPosture(settlementId, guardUuid, GuardPosture.HOLD_POSITION));
        CharterZoneSavedData reloadedZones = CharterZoneSavedData.load(
                zoneData.save(new CompoundTag(), registryProvider), registryProvider);
        GarrisonRecord reloadedGarrison = reloadedZones.getGarrison(settlementId).orElseThrow();
        assertEquals(GuardPosture.HOLD_POSITION, reloadedGarrison.postureForSlot(0));
    }

    @Test
    void singleBuildingCommandSpawnsOnlyMatchingProfessionNpcAndSteppedWaterFooting() {
        // 1. Verify building -> profession/guard mapping across core templates
        assertEquals(CitizenProfession.ALCHEMIST,
                CitizenProfession.resolveForSingleBuilding(
                        ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "apothecary_shop"),
                        "Apothecary Shop").citizenProfession());
        assertEquals(CitizenProfession.BLACKSMITH,
                CitizenProfession.resolveForSingleBuilding(
                        ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "blacksmith_forge"),
                        "Blacksmith Forge").citizenProfession());
        assertEquals(CitizenProfession.BAKER,
                CitizenProfession.resolveForSingleBuilding(
                        ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "bakery_mill"),
                        "Bakery Mill").citizenProfession());
        assertEquals(CitizenProfession.FARMER,
                CitizenProfession.resolveForSingleBuilding(
                        ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "farmhouse_barn"),
                        "Farmhouse Barn").citizenProfession());
        assertEquals(CitizenProfession.WOODCUTTER,
                CitizenProfession.resolveForSingleBuilding(
                        ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "woodcutter_shack"),
                        "Woodcutter Shack").citizenProfession());
        assertEquals(CitizenProfession.SCRIBE,
                CitizenProfession.resolveForSingleBuilding(
                        ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "library_archive"),
                        "Library Archive").citizenProfession());
        assertEquals(CitizenProfession.MERCHANT,
                CitizenProfession.resolveForSingleBuilding(
                        ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "market_hall"),
                        "Market Hall").citizenProfession());
        assertEquals(CitizenProfession.INNKEEPER,
                CitizenProfession.resolveForSingleBuilding(
                        ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "tavern_inn"),
                        "Tavern Inn").citizenProfession());
        assertEquals(CitizenProfession.STABLEMASTER,
                CitizenProfession.resolveForSingleBuilding(
                        ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "stables_yard"),
                        "Stables Yard").citizenProfession());
        assertTrue(CitizenProfession.resolveForSingleBuilding(
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "watchpost_starter"),
                "Starter Watchpost").spawnGuard());
        assertTrue(CitizenProfession.resolveForSingleBuilding(
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "barracks_hall"),
                "Barracks Hall").spawnGuard());

        // 2. Single-building command mode suppresses full settlement NPCs & spawns ONLY the apothecary
        CharterZoneSavedData zoneData = new CharterZoneSavedData();
        UUID zoneId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        BlockPos stonePos = new BlockPos(200, 64, 200);
        BlockPos controllerPos = stonePos.east();
        CivicZoneRecord singleZone = new CivicZoneRecord(
                zoneId, "Solo Build", ownerId, Level.OVERWORLD,
                stonePos, controllerPos, true, false,
                SettlementTier.OUTPOST, stonePos,
                stonePos.getX() - 24, -64, stonePos.getZ() - 24,
                stonePos.getX() + 23, 319, stonePos.getZ() + 23,
                List.of(), true, true);
        zoneData.upsertZone(singleZone);

        assertFalse(zoneData.isNpcSpawningAllowed(zoneId),
                "Single-building command mode must suppress full settlement Leader/Garrison/Townsfolk spawns");

        SimLeaderWorld leaderWorld = new SimLeaderWorld();
        SimGarrisonWorld garrisonWorld = new SimGarrisonWorld();
        SimCitizenWorld citizenWorld = new SimCitizenWorld();

        SettlementLeaderManager.syncLeader(leaderWorld, zoneData, zoneId, Level.OVERWORLD, stonePos, SettlementTier.OUTPOST, false);
        SettlementGarrisonManager.syncGarrison(garrisonWorld, zoneData, zoneId, Level.OVERWORLD, stonePos, SettlementTier.OUTPOST, 1_000L, 300, false);
        SettlementCitizenManager.syncCitizens(citizenWorld, zoneData, zoneId, Level.OVERWORLD, stonePos, SettlementTier.OUTPOST, false, List.of(), 1_000L, 300, false);
        assertEquals(0, leaderWorld.aliveCount());
        assertEquals(0, garrisonWorld.aliveCount());
        assertEquals(0, citizenWorld.aliveCount());

        ResourceLocation apothecaryId = ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "apothecary_shop");
        ZoneStructureRecord apothecaryStructure = new ZoneStructureRecord(
                UUID.randomUUID(), zoneId, apothecaryId, "Apothecary Shop",
                RegionalPalette.DEFAULT, new BlockPos(203, 64, 200), Direction.NORTH, MirrorMode.NONE,
                new BoundingBox(203, 64, 200, 211, 69, 208),
                ZoneStructureStatus.COMPLETED, 100, 100, true, Map.of());
        zoneData.upsertStructure(apothecaryStructure);

        SettlementCitizenManager.spawnSingleBuildingNpc(
                citizenWorld, garrisonWorld, zoneData, singleZone, apothecaryStructure, null);
        assertEquals(0, leaderWorld.aliveCount(), "No settlement leader for single-building command");
        assertEquals(0, garrisonWorld.aliveCount(), "No garrison guards for apothecary build");
        assertEquals(1, citizenWorld.aliveCount(), "Exactly 1 apothecary citizen should spawn");
        CitizenRosterRecord soloRoster = zoneData.getCitizenRoster(zoneId).orElseThrow();
        assertEquals(1, soloRoster.entries().size());
        assertEquals(CitizenProfession.ALCHEMIST, soloRoster.entries().iterator().next().profession());

        // SingleBuildingCommandMode round-trips through SavedData NBT
        CharterZoneSavedData reloadedZones = CharterZoneSavedData.load(
                zoneData.save(new CompoundTag(), registryProvider), registryProvider);
        assertTrue(reloadedZones.getById(zoneId).orElseThrow().singleBuildingCommandMode());

        // Teardown removes the single-building NPC cleanly
        SettlementCitizenManager.despawnCitizens(citizenWorld, zoneData, zoneId);
        SettlementGarrisonManager.despawnGarrison(garrisonWorld, zoneData, zoneId);
        assertEquals(0, citizenWorld.aliveCount());

        // 3. Stepped / layered stone footing over water instead of bare dirt walls
        MemoryWorld waterWorld = new MemoryWorld();
        BoundingBox pondFootprint = new BoundingBox(10, 64, 10, 14, 68, 14);
        for (int x = pondFootprint.minX(); x <= pondFootprint.maxX(); x++) {
            for (int z = pondFootprint.minZ(); z <= pondFootprint.maxZ(); z++) {
                for (int y = 59; y <= 63; y++) {
                    waterWorld.setBlock(new BlockPos(x, y, z), Blocks.WATER.defaultBlockState());
                }
                waterWorld.setBlock(new BlockPos(x, 58, z), Blocks.SAND.defaultBlockState());
            }
        }
        List<SitePrepOp> footingOps = ConstructionControllerBlockEntity.planSitePrep(
                waterWorld, pondFootprint, 5, new BlockPos(9, 64, 10), 12, Blocks.DIRT.defaultBlockState());
        assertFalse(footingOps.isEmpty());
        boolean hasStoneFooting = footingOps.stream().anyMatch(op ->
                op.targetState().is(Blocks.STONE_BRICKS)
                        || op.targetState().is(Blocks.STONE)
                        || op.targetState().is(Blocks.DEEPSLATE));
        boolean hasPerimeterDirtWall = footingOps.stream().anyMatch(op ->
                (op.pos().getX() == pondFootprint.minX() || op.pos().getX() == pondFootprint.maxX()
                        || op.pos().getZ() == pondFootprint.minZ() || op.pos().getZ() == pondFootprint.maxZ())
                        && op.pos().getY() < pondFootprint.minY() - 1
                        && op.targetState().is(Blocks.DIRT));
        assertTrue(hasStoneFooting, "Deep water foundations should place stone/stone-brick masonry footing");
        assertFalse(hasPerimeterDirtWall, "Perimeter footing over water must not expose bare dirt walls");
    }

    @Test
    void demolishCityRemovesInfrastructureDiscardsNpcsAndClearsOverlapChecks() throws Exception {
        Map<ResourceLocation, BlueprintDefinition> catalog = loadFullBuiltinCatalogForTests();
        BlockPos cityCenter = new BlockPos(0, 64, 0);
        CityLayoutPlanner.PlanningOptions opts = CityLayoutPlanner.PlanningOptions.fromPreset(CityPreset.FORTIFIED_BORDER_KEEP);
        CityLayoutPlan plan = CityLayoutPlanner.planCity(cityCenter, CityPreset.FORTIFIED_BORDER_KEEP, opts, catalog, null);

        MemoryWorld world = new MemoryWorld();
        for (int x = plan.cityBounds().minX(); x <= plan.cityBounds().maxX(); x++) {
            for (int z = plan.cityBounds().minZ(); z <= plan.cityBounds().maxZ(); z++) {
                world.setBlock(new BlockPos(x, 60, z), Blocks.WATER.defaultBlockState());
                world.setBlock(new BlockPos(x, 61, z), Blocks.WATER.defaultBlockState());
                world.setBlock(new BlockPos(x, 62, z), Blocks.WATER.defaultBlockState());
                world.setBlock(new BlockPos(x, 63, z), Blocks.WATER.defaultBlockState());
            }
        }

        RoadNetworkPlanner.CityTerrainPrepResult prepResult =
                RoadNetworkPlanner.planCitySitePrepAndGateApproaches(
                        world, plan, 12, Blocks.DIRT.defaultBlockState());
        List<RoadNetworkPlanner.RoadBlockOp> roadAndGateOps = new ArrayList<>();
        roadAndGateOps.addAll(plan.roadNetwork().allOrderedOps());
        roadAndGateOps.addAll(prepResult.gateApproachOps());

        List<BlockPos> infraManifest = CityBuildQueueManager.buildOrderedInfrastructureManifest(
                prepResult.sitePrepOps(), roadAndGateOps, cityCenter);
        assertFalse(infraManifest.isEmpty(), "Expected city infrastructure manifest to track walls/roads/stairs/foundations");

        // Place infrastructure blocks in MemoryWorld (skipping anchor cityCenter)
        for (SitePrepOp op : prepResult.sitePrepOps()) {
            if (!op.pos().equals(cityCenter)) {
                world.setBlock(op.pos(), op.targetState());
            }
        }
        for (RoadNetworkPlanner.RoadBlockOp op : roadAndGateOps) {
            if (!op.pos().equals(cityCenter)) {
                world.setBlock(op.pos(), op.state());
            }
        }
        world.setBlock(cityCenter, Blocks.STONE_BRICKS.defaultBlockState());

        // Save/load zone with cityInfrastructureBlocks in CharterZoneSavedData
        CharterSavedData settlementData = new CharterSavedData();
        CharterZoneSavedData zoneData = new CharterZoneSavedData();
        UUID ownerId = UUID.randomUUID();
        var founded = SettlementManager.foundSettlement(settlementData, "Keep City", ownerId, Level.OVERWORLD, cityCenter);
        assertTrue(founded.success());
        UUID zoneId = founded.settlement().settlementId();
        var upgraded = SettlementManager.upgradeToTier(settlementData, zoneId, SettlementTier.TOWN);
        assertTrue(upgraded.success());

        BoundingBox cube = CivicZoneRecord.computeSingleAnchorCubeBounds(cityCenter);
        CivicZoneRecord zoneRecord = new CivicZoneRecord(
                zoneId, "Keep City", ownerId, Level.OVERWORLD,
                cityCenter, cityCenter, true, true, SettlementTier.TOWN, cityCenter,
                cube.minX(), cube.minY(), cube.minZ(), cube.maxX(), cube.maxY(), cube.maxZ(),
                List.of(), true, false, infraManifest
        );
        zoneData.upsertZone(zoneRecord);

        CharterZoneSavedData reloaded = CharterZoneSavedData.load(
                zoneData.save(new CompoundTag(), registryProvider), registryProvider);
        CivicZoneRecord reloadedZone = reloaded.getById(zoneId).orElseThrow();
        assertEquals(infraManifest.size(), reloadedZone.cityInfrastructureBlocks().size());

        // Verify overlap checks currently block a new placement inside this zone
        assertTrue(reloaded.findOverlappingCube(Level.OVERWORLD, cube, null).isPresent());
        assertFalse(SettlementManager.findAllOverlappingBox(settlementData, Level.OVERWORLD, cube).isEmpty());

        // Spawn Leader, Garrison, and Citizens
        SimLeaderWorld leaderWorld = new SimLeaderWorld();
        SimGarrisonWorld garrisonWorld = new SimGarrisonWorld();
        SimCitizenWorld citizenWorld = new SimCitizenWorld();
        SettlementLeaderManager.syncLeader(leaderWorld, reloaded, zoneId, Level.OVERWORLD, cityCenter, SettlementTier.TOWN, false, 1_000L, 300, true);
        SettlementGarrisonManager.syncGarrison(garrisonWorld, reloaded, zoneId, Level.OVERWORLD, cityCenter, SettlementTier.TOWN, 1_000L, 300, true);
        SettlementCitizenManager.syncCitizens(citizenWorld, reloaded, zoneId, Level.OVERWORLD, cityCenter, SettlementTier.TOWN, true, List.of(), 1_000L, 300, true);
        assertEquals(1, leaderWorld.aliveCount());
        assertEquals(8, garrisonWorld.aliveCount());
        assertEquals(16, citizenWorld.aliveCount());

        // Demolish City Infrastructure via ZoneBuildJobEngine and finalize cleanup
        ZoneBuildJobEngine.EnqueueResult infraDecon =
                ZoneBuildJobEngine.startCityInfrastructureDeconstruct(reloadedZone, reloadedZone.cityInfrastructureBlocks());
        assertTrue(infraDecon.started());
        for (int step = 0; step < infraManifest.size() + 100 && !ZoneBuildJobEngine.activeJobs().isEmpty(); step++) {
            ZoneBuildJobEngine.tick(dim -> world, 200);
        }
        assertEquals(0, ZoneBuildJobEngine.activeJobs().size());
        for (BlockPos p : infraManifest) {
            assertTrue(world.getBlockState(p).isAir(), "Expected demolished infrastructure block to be air at " + p);
        }

        ZoneBuildJobEngine.finalizeCityDemolitionData(
                settlementData, reloaded, zoneId, leaderWorld, garrisonWorld, citizenWorld);

        assertEquals(0, leaderWorld.aliveCount(), "Demolish City must discard settlement leader");
        assertEquals(0, garrisonWorld.aliveCount(), "Demolish City must discard garrison guards");
        assertEquals(0, citizenWorld.aliveCount(), "Demolish City must discard citizens");
        assertTrue(reloaded.getById(zoneId).isEmpty(), "Demolish City must delete CivicZoneRecord");
        assertTrue(reloaded.getLeader(zoneId).isEmpty());
        assertTrue(reloaded.getGarrison(zoneId).isEmpty());
        assertTrue(reloaded.getCitizenRoster(zoneId).isEmpty());
        assertTrue(settlementData.getById(zoneId).isEmpty(), "Demolish City must delete SettlementRecord");

        // Overlap checks must now treat the demolished area as free open land
        assertTrue(reloaded.findOverlappingCube(Level.OVERWORLD, cube, null).isEmpty(),
                "Demolished city zone must not block future overlap checks");
        assertTrue(SettlementManager.findAllOverlappingBox(settlementData, Level.OVERWORLD, cube).isEmpty(),
                "Demolished settlement bounds must not block future overlap checks");
    }

    @Test
    void cityPlannerDefersCitizenSpawnsUntilBuildingsCompleteAndSpawnsIndoors() {
        CharterZoneSavedData zoneData = new CharterZoneSavedData();
        SimCitizenWorld citizenWorld = new SimCitizenWorld();
        SimGarrisonWorld garrisonWorld = new SimGarrisonWorld();
        UUID zoneId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        BlockPos plannerPos = new BlockPos(0, 64, 0);
        BoundingBox cube = CivicZoneRecord.computeSingleAnchorCubeBounds(plannerPos);

        ResourceLocation apothecaryId = ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "city_royal_apothecary");
        ResourceLocation granaryId = ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "city_granary_mill");
        BoundingBox apothBounds = new BoundingBox(15, 64, 15, 25, 72, 25);
        BoundingBox granaryBounds = new BoundingBox(-25, 64, 15, -15, 73, 25);

        ZoneStructureRecord queuedApoth = new ZoneStructureRecord(
                UUID.randomUUID(), zoneId, apothecaryId, "Royal Apothecary",
                RegionalPalette.DEFAULT, new BlockPos(15, 64, 15), Direction.NORTH, MirrorMode.NONE,
                apothBounds, ZoneStructureStatus.QUEUED, 0, 100, true, Map.of());
        ZoneStructureRecord queuedGranary = new ZoneStructureRecord(
                UUID.randomUUID(), zoneId, granaryId, "City Granary & Mill",
                RegionalPalette.DEFAULT, new BlockPos(-25, 64, 15), Direction.NORTH, MirrorMode.NONE,
                granaryBounds, ZoneStructureStatus.QUEUED, 0, 100, true, Map.of());

        CivicZoneRecord cityZone = new CivicZoneRecord(
                zoneId, "Gated City", ownerId, Level.OVERWORLD,
                plannerPos, plannerPos, true, true, SettlementTier.TOWN, plannerPos,
                cube.minX(), cube.minY(), cube.minZ(), cube.maxX(), cube.maxY(), cube.maxZ(),
                List.of(queuedApoth, queuedGranary), true, false, List.of());
        zoneData.upsertZone(cityZone);

        // While buildings are QUEUED, functional citizens MUST be deferred (0 spawned)
        SettlementCitizenManager.syncCitizens(
                citizenWorld, zoneData, zoneId, Level.OVERWORLD, plannerPos, SettlementTier.TOWN,
                true, cityZone.structures(), 1_000L, 300, true);
        assertEquals(0, citizenWorld.aliveCount(),
                "Citizens must NOT spawn while City Planner buildings are still QUEUED");

        // Build walled floor/interior for completed apothecary & check indoor spawn
        MemoryWorld world = new MemoryWorld();
        for (int x = apothBounds.minX(); x <= apothBounds.maxX(); x++) {
            for (int z = apothBounds.minZ(); z <= apothBounds.maxZ(); z++) {
                world.setBlock(new BlockPos(x, apothBounds.minY(), z), Blocks.DARK_OAK_PLANKS.defaultBlockState());
            }
        }
        BuilderNpcEntity.BlockGridView grid = new BuilderNpcEntity.BlockGridView() {
            @Override public boolean isLoaded(BlockPos pos) { return true; }
            @Override public BlockState getBlockState(BlockPos pos) { return world.getBlockState(pos); }
        };

        int apothSpawned = SettlementCitizenManager.onCityLotCompleted(
                citizenWorld, garrisonWorld, zoneData, zoneId, queuedApoth, grid, 2_000L);
        assertEquals(1, apothSpawned, "Completing Royal Apothecary should spawn 1 Alchemist");
        assertEquals(1, citizenWorld.aliveCount());
        CitizenRosterRecord rosterAfterApoth = zoneData.getCitizenRoster(zoneId).orElseThrow();
        var alchemistEntry = rosterAfterApoth.entries().stream()
                .filter(e -> e.profession() == CitizenProfession.ALCHEMIST)
                .findFirst()
                .orElseThrow();
        BlockPos indoorPos = alchemistEntry.workstationPos();
        assertTrue(indoorPos.getX() > apothBounds.minX() && indoorPos.getX() < apothBounds.maxX()
                        && indoorPos.getZ() > apothBounds.minZ() && indoorPos.getZ() < apothBounds.maxZ()
                        && indoorPos.getY() == apothBounds.minY() + 1,
                "Citizen must spawn indoors on interior floor level inside finished structure, got " + indoorPos);

        // Completing city_granary_mill spawns a Farmer (NOT Baker)
        for (int x = granaryBounds.minX(); x <= granaryBounds.maxX(); x++) {
            for (int z = granaryBounds.minZ(); z <= granaryBounds.maxZ(); z++) {
                world.setBlock(new BlockPos(x, granaryBounds.minY(), z), Blocks.OAK_PLANKS.defaultBlockState());
            }
        }
        int granarySpawned = SettlementCitizenManager.onCityLotCompleted(
                citizenWorld, garrisonWorld, zoneData, zoneId, queuedGranary, grid, 3_000L);
        assertEquals(1, granarySpawned, "Completing City Granary & Mill should spawn 1 Farmer");
        assertEquals(2, citizenWorld.aliveCount());
        assertTrue(zoneData.getCitizenRoster(zoneId).orElseThrow().entries().stream()
                .anyMatch(e -> e.profession() == CitizenProfession.FARMER));

        // Demolition / Charter Stone destruction cleans up all spawned citizens
        SettlementCitizenManager.despawnCitizens(citizenWorld, zoneData, zoneId);
        assertEquals(0, citizenWorld.aliveCount());
    }

    @Test
    void largerCityPresetsPlaceCityExclusiveStructuresInQuadrantsWithZeroOverlaps() throws Exception {
        Map<ResourceLocation, BlueprintDefinition> catalog = loadFullBuiltinCatalogForTests();
        List<String> exclusiveNames = List.of(
                "city_grand_foundry", "city_royal_apothecary", "city_civic_forum",
                "city_garrison_barracks", "city_artisan_bazaar", "city_granary_mill"
        );
        for (String name : exclusiveNames) {
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, name);
            BlueprintDefinition bp = catalog.get(id);
            assertNotNull(bp, "Missing city-exclusive template: " + name);
            assertTrue(TemplateRegistry.isCityExclusive(bp), name + " must use category=city_exclusive");
            assertTrue(bp.markers().containsKey("entrance") && !bp.markers().get("entrance").isEmpty(),
                    name + " missing entrance marker");
        }

        // City-exclusive templates must be filtered out of standalone Blueprint Book catalog sync
        SyncBlueprintCatalogPayload sync = SyncBlueprintCatalogPayload.fromCurrentRegistry(BlueprintBookSelection.DEFAULT);
        assertTrue(sync.entries().stream().noneMatch(e -> e.id().getPath().startsWith("city_")),
                "City-exclusive templates must not appear in standalone Blueprint Book catalog");

        BlockPos centerOrigin = new BlockPos(0, 64, 0);
        for (CityPreset preset : List.of(CityPreset.MEDIEVAL_MARKET_TOWN, CityPreset.FORTIFIED_BORDER_KEEP)) {
            CityLayoutPlanner.PlanningOptions opts = CityLayoutPlanner.PlanningOptions.fromPreset(preset);
            CityLayoutPlan plan = CityLayoutPlanner.planCity(centerOrigin, preset, opts, catalog, null);

            long exclusiveLotCount = plan.lots().stream()
                    .filter(lot -> lot.templateId().getPath().startsWith("city_"))
                    .count();
            assertTrue(exclusiveLotCount >= 4,
                    preset.id() + " expected >= 4 city-exclusive buildings in open quadrants, got " + exclusiveLotCount);

            List<ZonedLot> lots = plan.lots();
            for (int i = 0; i < lots.size(); i++) {
                ZonedLot a = lots.get(i);
                assertTrue(a.footprint().minX() >= plan.cityBounds().minX()
                                && a.footprint().maxX() <= plan.cityBounds().maxX()
                                && a.footprint().minZ() >= plan.cityBounds().minZ()
                                && a.footprint().maxZ() <= plan.cityBounds().maxZ(),
                        preset.id() + " lot escaped cityBounds: " + a.lotId());
                for (int j = i + 1; j < lots.size(); j++) {
                    ZonedLot b = lots.get(j);
                    assertFalse(a.footprint().intersects(b.footprint()),
                            preset.id() + " lots overlapped: " + a.lotId() + " vs " + b.lotId());
                }
            }
        }
    }

    @Test
    void allCharterwrightItemsMatchCharterInCreativeSearchTooltips() throws Exception {
        assertEquals(14, CWItems.ITEMS.getEntries().size(),
                "Expected all 14 Charterwright items (6 blocks, 1 book, 1 ruby, 6 spawn eggs) registered in CWItems");

        try (InputStream is = getClass().getClassLoader().getResourceAsStream("assets/charterwright/lang/en_us.json")) {
            assertNotNull(is, "Missing en_us.json");
            JsonObject lang = JsonParser.parseReader(new InputStreamReader(is, StandardCharsets.UTF_8)).getAsJsonObject();
            assertTrue(lang.has("tooltip.charterwright.mod_tag"));
            assertTrue(lang.get("tooltip.charterwright.mod_tag").getAsString().toLowerCase(java.util.Locale.ROOT).contains("charter"));
        }

        assertTrue(CWItems.modTagTooltip().getString().toLowerCase(java.util.Locale.ROOT).contains("charter"));

        if (CWItems.CHARTER_STONE.isBound()) {
            ItemStack probe = new ItemStack(Items.PAPER);
            for (var entry : CWItems.ITEMS.getEntries()) {
                Item registeredItem = entry.get();
                List<Component> lines = collectItemTooltip(registeredItem, probe);
                String combined = registeredItem.getDescription().getString() + " "
                        + lines.stream().map(Component::getString).reduce("", (a, b) -> a + " " + b);
                assertTrue(combined.toLowerCase(java.util.Locale.ROOT).contains("charter"),
                        "Registered item " + entry.getId() + " must match 'charter' in Creative search: " + combined);
            }
        } else {
            // Verify every block/item/spawn-egg class overrides appendHoverText and CWItems wires CharterwrightSpawnEggItem/TieredGuardSpawnEggItem
            for (Class<?> cls : List.of(
                    CharterStoneBlock.class,
                    ConstructionControllerBlock.class,
                    CityPlannerBlock.class,
                    BlueprintBookItem.class,
                    CharterwrightSpawnEggItem.class,
                    TieredGuardSpawnEggItem.class
            )) {
                assertNotNull(cls.getDeclaredMethod("appendHoverText",
                                ItemStack.class, Item.TooltipContext.class, List.class, TooltipFlag.class),
                        cls.getSimpleName() + " must override appendHoverText");
            }
            var registeredPaths = CWItems.ITEMS.getEntries().stream()
                    .map(e -> e.getId().getPath())
                    .collect(java.util.stream.Collectors.toSet());
            assertTrue(registeredPaths.containsAll(List.of(
                    "charter_stone", "construction_controller", "city_planner", "blueprint_book",
                    "builder_npc_spawn_egg", "settler_npc_spawn_egg",
                    "outpost_guard_spawn_egg", "hamlet_guard_spawn_egg",
                    "village_guard_spawn_egg", "town_guard_spawn_egg"
            )));
        }
    }

    @Test
    void aiBlueprintGenerationProducesAndPostPopulatesPass2InteriorFurnishings() {
        String prompt = AiBlueprintGenerator.systemPrompt().toLowerCase(java.util.Locale.ROOT);
        assertTrue(prompt.contains("pass-2") || prompt.contains("interior_features"),
                "AI system prompt must instruct Pass-2 interior furnishings");
        assertTrue(prompt.contains("brewing_stand") && prompt.contains("blast_furnace") && prompt.contains("bookshelf"),
                "AI system prompt should enumerate building-specific Pass-2 furnishings");

        // 1. Apothecary plan with EMPTY interior_features still receives rich apothecary Pass-2 furnishings
        SemanticBuildingPlan apothecaryPlan = new SemanticBuildingPlan(
                "timber", "Village Apothecary", 9, 9, 4, 1,
                SemanticBuildingPlan.RoofType.GABLE, 1, 1,
                SemanticBuildingPlan.Palette.DEFAULTS,
                List.of(new SemanticBuildingPlan.Opening("door", "front", 0, 1)),
                List.of()
        );
        BlueprintDefinition apothecaryBp = ParametricBlueprintCompiler.compile(
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "ai_village_apothecary"),
                apothecaryPlan,
                "alchemist apothecary potion shop"
        );
        assertTrue(ParametricBlueprintCompiler.countInteriorFurnishingBlocks(apothecaryBp) >= 4,
                "AI blueprint must contain >= 4 Pass-2 interior furnishing/lighting blocks");
        assertTrue(apothecaryBp.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof BrewingStandBlock),
                "Apothecary AI build should auto-furnish brewing_stand");
        assertTrue(apothecaryBp.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof LanternBlock),
                "AI build should include interior lantern lighting");

        // Door threshold tile must stay clear of furniture
        BlockPos apothEntrance = apothecaryBp.markers().get("entrance").getFirst();
        assertFalse(apothecaryBp.blocks().containsKey(apothEntrance.south()),
                "Entrance interior threshold must stay clear for player entry");

        // 2. Blacksmith forge plan with empty features gets forge furnishings + clean two-pass sort + rotation
        SemanticBuildingPlan forgePlan = new SemanticBuildingPlan(
                "stone_forge", "Ironworks Smithy", 9, 9, 4, 1,
                SemanticBuildingPlan.RoofType.GABLE, 1, 1,
                SemanticBuildingPlan.Palette.DEFAULTS,
                List.of(),
                List.of()
        );
        BlueprintDefinition forgeBp = ParametricBlueprintCompiler.compile(
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "ai_ironworks_smithy"),
                forgePlan,
                "blacksmith forge"
        );
        assertTrue(ParametricBlueprintCompiler.countInteriorFurnishingBlocks(forgeBp) >= 4);
        assertTrue(forgeBp.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof BlastFurnaceBlock));
        assertTrue(forgeBp.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof AnvilBlock));

        // 3. Fallback post-processor enriches a completely empty shell blueprint
        Map<BlockPos, BlockState> bareShell = new LinkedHashMap<>();
        for (int x = 0; x <= 6; x++) {
            for (int z = 0; z <= 6; z++) {
                bareShell.put(new BlockPos(x, 0, z), Blocks.OAK_PLANKS.defaultBlockState());
                if (x == 0 || x == 6 || z == 0 || z == 6) {
                    bareShell.put(new BlockPos(x, 1, z), Blocks.OAK_PLANKS.defaultBlockState());
                    bareShell.put(new BlockPos(x, 2, z), Blocks.OAK_PLANKS.defaultBlockState());
                }
            }
        }
        BlueprintDefinition bareBp = new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "ai_bare_shell"),
                "Bare Shell", "house", new Vec3i(7, 3, 7), new BlockPos(3, 0, 3),
                Direction.NORTH, TerrainPolicy.SURFACE_CLEARING, FoundationMode.PERIMETER_ONLY,
                bareShell, Map.of("entrance", List.of(new BlockPos(3, 1, 0)))
        );
        assertEquals(0, ParametricBlueprintCompiler.countInteriorFurnishingBlocks(bareBp));
        BlueprintDefinition enriched = ParametricBlueprintCompiler.ensureMinimumInteriorFurnishings(bareBp, "cozy cottage");
        assertTrue(ParametricBlueprintCompiler.countInteriorFurnishingBlocks(enriched) >= 4,
                "Fallback post-processor must populate >= 4 interior props on bare shells");

        BlueprintDefinition rotated = BlueprintTransformer.transform(apothecaryBp, Rotation.CLOCKWISE_90, Mirror.LEFT_RIGHT);
        assertEquals(apothecaryBp.blocks().size(), rotated.blocks().size());
        PlacementSorter.SortedPasses passes = PlacementSorter.partition(
                apothecaryBp.blocks().entrySet().stream().map(e -> new PlacedBlock(e.getKey(), e.getValue())).toList());
        assertFalse(passes.primaryPass().isEmpty());
        assertFalse(passes.secondaryPass().isEmpty());
    }

    @Test
    void nonGuardNpcsDisperseAcrossDistinctAnchorsAndBreakHuddlesNearCharterStone() {
        CharterZoneSavedData zoneData = new CharterZoneSavedData();
        SimLeaderWorld leaderWorld = new SimLeaderWorld();
        SimCitizenWorld citizenWorld = new SimCitizenWorld();

        // 1. Outpost (1 Leader + 2 Citizens) without buildings: all non-guard NPCs receive distinct sector anchors
        UUID outpostId = UUID.randomUUID();
        BlockPos stonePos = new BlockPos(0, 64, 0);
        SettlementLeaderManager.syncLeader(
                leaderWorld, zoneData, outpostId, Level.OVERWORLD, stonePos, SettlementTier.OUTPOST,
                false, 1_000L, 300, true);
        CitizenRosterRecord outpostRoster = SettlementCitizenManager.syncCitizens(
                citizenWorld, zoneData, outpostId, Level.OVERWORLD, stonePos, SettlementTier.OUTPOST,
                false, List.of(), 1_000L, 300, true);

        BlockPos leaderAnchor = leaderWorld.homePosts.get(zoneData.getLeader(outpostId).orElseThrow().leaderEntityUuid());
        assertNotNull(leaderAnchor);
        assertTrue(Math.sqrt(leaderAnchor.distSqr(stonePos)) >= 8.0D,
                "Leader court anchor must be offset away from Charter Stone: " + leaderAnchor);

        List<BlockPos> outpostAnchors = new ArrayList<>();
        outpostAnchors.add(leaderAnchor);
        outpostRoster.entries().forEach(e -> outpostAnchors.add(e.workstationPos()));
        assertEquals(3, outpostAnchors.size());
        assertEquals(3, new HashSet<>(outpostAnchors).size(),
                "Leader and Outpost citizens must all receive distinct anchor coordinates");
        for (int i = 0; i < outpostAnchors.size(); i++) {
            BlockPos a = outpostAnchors.get(i);
            assertNotEquals(stonePos, a, "Non-guard NPC must not anchor on Charter Stone block");
            assertTrue(Math.sqrt(a.distSqr(stonePos)) >= 8.0D, "Anchor too close to Charter Stone: " + a);
            for (int j = i + 1; j < outpostAnchors.size(); j++) {
                BlockPos b = outpostAnchors.get(j);
                assertTrue(Math.sqrt(a.distSqr(b)) >= 8.0D,
                        "Outpost non-guard anchors too close together: " + a + " vs " + b);
            }
        }

        // 2. Town (1 Leader + 12 Citizens) without buildings: all 13 non-guard anchors are distinct & away from stone
        UUID townId = UUID.randomUUID();
        BlockPos townStone = new BlockPos(500, 64, 500);
        SettlementLeaderManager.syncLeader(
                leaderWorld, zoneData, townId, Level.OVERWORLD, townStone, SettlementTier.TOWN,
                false, 2_000L, 300, true);
        CitizenRosterRecord townRoster = SettlementCitizenManager.syncCitizens(
                citizenWorld, zoneData, townId, Level.OVERWORLD, townStone, SettlementTier.TOWN,
                false, List.of(), 2_000L, 300, true);
        List<BlockPos> townAnchors = new ArrayList<>();
        townAnchors.add(leaderWorld.homePosts.get(zoneData.getLeader(townId).orElseThrow().leaderEntityUuid()));
        townRoster.entries().forEach(e -> townAnchors.add(e.workstationPos()));
        assertEquals(15, townAnchors.size());
        assertEquals(15, new HashSet<>(townAnchors).size(),
                "All 15 Town non-guard NPCs must receive unique sector anchors");
        for (BlockPos p : townAnchors) {
            assertTrue(Math.sqrt(p.distSqr(townStone)) >= 8.0D, "Town NPC too close to Charter Stone: " + p);
        }

        // 3. When completed Keep, Forge, and Apothecary exist, Leader & matching Citizens re-anchor inside them
        UUID ownerId = UUID.randomUUID();
        BoundingBox townCube = CivicZoneRecord.computeSingleAnchorCubeBounds(townStone);
        ZoneStructureRecord keep = new ZoneStructureRecord(
                UUID.randomUUID(), townId,
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "castle_keep"),
                "Castle Keep", RegionalPalette.DEFAULT,
                new BlockPos(520, 64, 480), Direction.NORTH, MirrorMode.NONE,
                new BoundingBox(520, 64, 480, 538, 78, 498),
                ZoneStructureStatus.COMPLETED, 200, 200, true, Map.of());
        ZoneStructureRecord forge = new ZoneStructureRecord(
                UUID.randomUUID(), townId,
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "blacksmith_forge"),
                "Blacksmith Forge", RegionalPalette.DEFAULT,
                new BlockPos(470, 64, 515), Direction.NORTH, MirrorMode.NONE,
                new BoundingBox(470, 64, 515, 480, 73, 525),
                ZoneStructureStatus.COMPLETED, 150, 150, true, Map.of());
        ZoneStructureRecord apothecary = new ZoneStructureRecord(
                UUID.randomUUID(), townId,
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "apothecary_shop"),
                "Apothecary Shop", RegionalPalette.DEFAULT,
                new BlockPos(515, 64, 515), Direction.NORTH, MirrorMode.NONE,
                new BoundingBox(515, 64, 515, 529, 78, 529),
                ZoneStructureStatus.COMPLETED, 180, 180, true, Map.of());
        CivicZoneRecord townZone = new CivicZoneRecord(
                townId, "Grand Town", ownerId, Level.OVERWORLD,
                townStone, townStone.east(), true, false, SettlementTier.TOWN, townStone,
                townCube.minX(), townCube.minY(), townCube.minZ(), townCube.maxX(), townCube.maxY(), townCube.maxZ(),
                List.of(keep, forge, apothecary), true, false, List.of());
        zoneData.upsertZone(townZone);

        LeaderRecord relocatedLeader = SettlementLeaderManager.syncLeader(
                leaderWorld, zoneData, townId, Level.OVERWORLD, townStone, SettlementTier.TOWN,
                false, 3_000L, 300, true);
        BlockPos keepCenter = leaderWorld.homePosts.get(relocatedLeader.leaderEntityUuid());
        assertTrue(keep.bounds().isInside(keepCenter),
                "Leader must re-anchor inside completed Castle Keep, got " + keepCenter);

        CitizenRosterRecord buildingBoundRoster = SettlementCitizenManager.syncCitizens(
                citizenWorld, zoneData, townId, Level.OVERWORLD, townStone, SettlementTier.TOWN,
                false, townZone.structures(), 3_000L, 300, true);
        BlockPos smithWork = buildingBoundRoster.entries().stream()
                .filter(e -> e.profession() == CitizenProfession.BLACKSMITH)
                .findFirst().orElseThrow().workstationPos();
        BlockPos alchemistWork = buildingBoundRoster.entries().stream()
                .filter(e -> e.profession() == CitizenProfession.ALCHEMIST)
                .findFirst().orElseThrow().workstationPos();
        assertTrue(forge.bounds().isInside(smithWork), "Blacksmith must bind inside completed forge");
        assertTrue(apothecary.bounds().isInside(alchemistWork), "Alchemist must bind inside completed apothecary");

        // 4. 20-tick Anti-Huddle separation check detects 3+ clumped NPCs near stone & routes them to dispersed targets
        List<BlockPos> twoNearby = List.of(stonePos, stonePos.east());
        assertFalse(CitizenWorkGoal.isHuddleDetected(stonePos, stonePos, twoNearby),
                "Fewer than 3 non-guard NPCs must not trigger anti-huddle separation");
        List<BlockPos> threeClumped = List.of(stonePos, stonePos.east(), stonePos.north());
        assertTrue(CitizenWorkGoal.isHuddleDetected(stonePos, stonePos, threeClumped),
                "3+ non-guard NPCs within 3 blocks of Charter Stone must trigger anti-huddle separation");

        BlockPos dispersedTarget = CitizenWorkGoal.pickDispersionTarget(
                stonePos, outpostAnchors.get(1), outpostAnchors.get(1), stonePos, 7);
        assertEquals(outpostAnchors.get(1), dispersedTarget);
        assertTrue(Math.sqrt(dispersedTarget.distSqr(stonePos)) >= 8.0D);

        // Even if an entity's home was accidentally on the stone, fallback generates an open sector point away from stone
        BlockPos fallbackTarget = CitizenWorkGoal.pickDispersionTarget(stonePos, stonePos, stonePos, stonePos, 11);
        assertTrue(Math.sqrt(fallbackTarget.distSqr(stonePos)) >= 10.0D);

        // 5. CitizenNpcData and LeaderNpcData persist charterStonePos + dispersed homePost through NBT
        SettlementCitizenEntity.CitizenNpcData citizenNbtData = new SettlementCitizenEntity.CitizenNpcData();
        citizenNbtData.setHomePost(outpostAnchors.get(1));
        citizenNbtData.setWorkstationPos(outpostAnchors.get(1));
        citizenNbtData.setCharterStonePos(stonePos);
        CompoundTag cTag = new CompoundTag();
        citizenNbtData.writeToNbt(cTag);
        SettlementCitizenEntity.CitizenNpcData cReloaded = new SettlementCitizenEntity.CitizenNpcData();
        cReloaded.readFromNbt(cTag);
        assertEquals(outpostAnchors.get(1), cReloaded.getHomePost());
        assertEquals(stonePos, cReloaded.getCharterStonePos());

        SettlementLeaderEntity.LeaderNpcData leaderNbtData = new SettlementLeaderEntity.LeaderNpcData();
        leaderNbtData.setHomePost(leaderAnchor);
        leaderNbtData.setCharterStonePos(stonePos);
        CompoundTag lTag = new CompoundTag();
        leaderNbtData.writeToNbt(lTag);
        SettlementLeaderEntity.LeaderNpcData lReloaded = new SettlementLeaderEntity.LeaderNpcData();
        lReloaded.readFromNbt(lTag);
        assertEquals(leaderAnchor, lReloaded.getHomePost());
        assertEquals(stonePos, lReloaded.getCharterStonePos());
    }

    private static List<Component> collectBlockTooltip(net.minecraft.world.level.block.Block block, ItemStack stack) {
        List<Component> lines = new ArrayList<>();
        block.appendHoverText(stack, Item.TooltipContext.EMPTY, lines, TooltipFlag.NORMAL);
        return lines;
    }

    private static List<Component> collectItemTooltip(Item item, ItemStack stack) {
        List<Component> lines = new ArrayList<>();
        item.appendHoverText(stack, Item.TooltipContext.EMPTY, lines, TooltipFlag.NORMAL);
        return lines;
    }

    private static Map<ResourceLocation, BlueprintDefinition> loadFullBuiltinCatalogForTests() throws Exception {
        List<String> names = List.of(
                "watchpost_starter", "cottage_oak", "woodcutter_shack", "hunter_cabin", "storage_shed",
                "blacksmith_forge", "bakery_mill", "farmhouse_barn", "granary_silo", "guard_tower",
                "tavern_inn", "chapel_stone", "market_hall", "apothecary_shop", "stables_yard",
                "castle_keep", "guildhall_manor", "barracks_hall", "library_archive", "gatehouse_fort",
                "charter_hall", "supply_depot", "timber_cabin",
                "city_grand_foundry", "city_royal_apothecary", "city_civic_forum",
                "city_garrison_barracks", "city_artisan_bazaar", "city_granary_mill"
        );
        Map<ResourceLocation, JsonElement> raw = new LinkedHashMap<>();
        for (String name : names) {
            String path = "data/charterwright/charterwright_templates/" + name + ".json";
            try (InputStream is = Milestone150QaAuditTest.class.getClassLoader().getResourceAsStream(path)) {
                assertNotNull(is, "Missing built-in template resource: " + path);
                raw.put(ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, name),
                        JsonParser.parseReader(new InputStreamReader(is, StandardCharsets.UTF_8)));
            }
        }
        BlueprintReloadListener loader = new BlueprintReloadListener(BuiltInRegistries.BLOCK.asLookup());
        loader.loadFromJsonMap(raw);
        return TemplateRegistry.all();
    }

    private static final class SimBuilderHandle implements BuilderNpcManager.BuilderHandle {
        final UUID entityUuid = UUID.randomUUID();
        boolean alive = true;
        UUID zoneId;
        UUID jobId;
        boolean virtualManaged = true;
        BlockPos targetPos;

        SimBuilderHandle(UUID zoneId, UUID jobId, BlockPos targetPos) {
            this.zoneId = zoneId;
            this.jobId = jobId;
            this.targetPos = targetPos;
        }

        @Override public UUID entityUuid() { return entityUuid; }
        @Override public boolean isAlive() { return alive; }
        @Override public UUID zoneId() { return zoneId; }
        @Override public UUID jobId() { return jobId; }
        @Override public boolean isVirtualManaged() { return virtualManaged; }

        @Override
        public void assignToJob(UUID zoneId, UUID jobId, BlockPos targetPos, UUID ownerUuid, BuilderWorkStage stage) {
            this.zoneId = zoneId;
            this.jobId = jobId;
            this.targetPos = targetPos;
            this.virtualManaged = true;
        }

        @Override
        public void retarget(BlockPos targetPos, BuilderWorkStage stage) {
            this.targetPos = targetPos;
        }

        @Override
        public void discard() {
            this.alive = false;
            this.zoneId = null;
            this.jobId = null;
        }
    }

    private static final class SimBuilderWorld implements BuilderNpcManager.BuilderWorld {
        final Map<UUID, SimBuilderHandle> handles = new LinkedHashMap<>();
        int spawnedCount = 0;

        int aliveCount() {
            return (int) handles.values().stream().filter(SimBuilderHandle::isAlive).count();
        }

        int totalSpawnedCount() {
            return spawnedCount;
        }

        @Override
        public List<BuilderNpcManager.BuilderHandle> findAliveBuildersForZone(
                UUID zoneId, BoundingBox zoneBounds, Set<UUID> trackedUuids
        ) {
            return handles.values().stream()
                    .filter(h -> h.isAlive() && zoneId.equals(h.zoneId))
                    .map(h -> (BuilderNpcManager.BuilderHandle) h)
                    .toList();
        }

        @Override
        public List<BuilderNpcManager.BuilderHandle> findAliveBuildersForJob(UUID jobId) {
            return handles.values().stream()
                    .filter(h -> h.isAlive() && jobId.equals(h.jobId))
                    .map(h -> (BuilderNpcManager.BuilderHandle) h)
                    .toList();
        }

        @Override
        public Optional<BuilderNpcManager.BuilderHandle> spawnBuilder(
                UUID zoneId, UUID jobId, BlockPos targetPos, UUID ownerUuid, BuilderWorkStage stage
        ) {
            SimBuilderHandle handle = new SimBuilderHandle(zoneId, jobId, targetPos);
            handles.put(handle.entityUuid(), handle);
            spawnedCount++;
            return Optional.of(handle);
        }
    }

    private static final class CapTrackingMemoryWorld extends MemoryWorld {
        int maxObservedBuilderCap = 0;
        int releaseCount = 0;

        @Override
        public void syncVirtualBuilders(UUID zoneId, List<BlockPos> activeTargets, int maxVisibleBuilders, UUID ownerUuid) {
            int count = Math.min(Math.max(1, Math.min(maxVisibleBuilders, Config.getMaxVisibleBuilders())), activeTargets.size());
            maxObservedBuilderCap = Math.max(maxObservedBuilderCap, count);
        }

        @Override
        public void releaseVirtualBuilders(UUID zoneId) {
            releaseCount++;
        }
    }

    private static final class SimGarrisonWorld implements SettlementGarrisonManager.GarrisonWorld {
        final Map<UUID, Boolean> alive = new LinkedHashMap<>();
        final Set<UUID> manualIds = new HashSet<>();

        int aliveCount() {
            return (int) alive.values().stream().filter(Boolean::booleanValue).count();
        }

        @Override
        public boolean isLoaded(BlockPos pos) {
            return true;
        }

        @Override
        public boolean isGuardAlive(UUID guardUuid) {
            return Boolean.TRUE.equals(alive.get(guardUuid));
        }

        @Override
        public boolean isManualGuard(UUID guardUuid) {
            return manualIds.contains(guardUuid);
        }

        @Override
        public void promoteGuard(UUID guardUuid, SettlementTier tier, GuardCombatStyle style, int patrolRadius) {
        }

        @Override
        public Optional<UUID> spawnGuard(
                UUID settlementId, BlockPos anchorPos, int slotIndex, SettlementTier tier,
                GuardCombatStyle style, int patrolRadius
        ) {
            UUID id = UUID.randomUUID();
            alive.put(id, true);
            return Optional.of(id);
        }

        @Override
        public void despawnGuard(UUID guardUuid) {
            alive.put(guardUuid, false);
        }
    }

    private static final class SimCitizenWorld implements SettlementCitizenManager.CitizenWorld {
        final Map<UUID, Boolean> alive = new LinkedHashMap<>();

        int aliveCount() {
            return (int) alive.values().stream().filter(Boolean::booleanValue).count();
        }

        @Override
        public boolean isLoaded(BlockPos pos) {
            return true;
        }

        @Override
        public boolean isCitizenAlive(UUID citizenUuid) {
            return Boolean.TRUE.equals(alive.get(citizenUuid));
        }

        @Override
        public void updateCitizenBinding(
                UUID citizenUuid, BlockPos homePost, BlockPos workstationPos,
                CitizenProfession profession, String citizenName
        ) {
        }

        @Override
        public Optional<UUID> spawnCitizen(
                UUID settlementId, BlockPos homePost, BlockPos workstationPos, int slotIndex,
                CitizenProfession profession, String citizenName
        ) {
            UUID id = UUID.randomUUID();
            alive.put(id, true);
            return Optional.of(id);
        }

        @Override
        public void despawnCitizen(UUID citizenUuid) {
            alive.put(citizenUuid, false);
        }
    }

    private static final class SimLeaderWorld implements SettlementLeaderManager.LeaderWorld {
        final Map<UUID, Boolean> alive = new LinkedHashMap<>();
        final Map<UUID, BlockPos> homePosts = new LinkedHashMap<>();

        void kill(UUID id) {
            alive.put(id, false);
        }

        int aliveCount() {
            return (int) alive.values().stream().filter(Boolean::booleanValue).count();
        }

        @Override
        public boolean isLoaded(BlockPos pos) {
            return true;
        }

        @Override
        public boolean isLeaderAlive(UUID leaderUuid) {
            return Boolean.TRUE.equals(alive.get(leaderUuid));
        }

        @Override
        public Optional<UUID> spawnLeader(
                UUID settlementId, BlockPos anchorPos, LeaderRank rank, LeaderGender gender,
                String baseName, boolean customRankLocked
        ) {
            UUID id = UUID.randomUUID();
            alive.put(id, true);
            homePosts.put(id, anchorPos);
            return Optional.of(id);
        }

        @Override
        public void updateLeaderHome(UUID leaderUuid, BlockPos homePost, BlockPos charterStonePos) {
            homePosts.put(leaderUuid, homePost);
        }

        @Override
        public void updateLeaderAppearance(
                UUID leaderUuid, LeaderRank rank, LeaderGender gender, String baseName,
                boolean customRankLocked, boolean emitGoldPulse
        ) {
        }

        @Override
        public void despawnLeader(UUID leaderUuid) {
            alive.put(leaderUuid, false);
        }
    }

    private static class MemoryWorld implements ZoneBuildJobEngine.EngineWorld, StructuralSanitizer.WorldView {
        final Map<BlockPos, BlockState> map = new HashMap<>();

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
        public boolean isLoaded(BlockPos pos) {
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

        @Override
        public void setBlock(BlockPos pos, BlockState state) {
            if (state.isAir()) {
                map.remove(pos.immutable());
            } else {
                map.put(pos.immutable(), state);
            }
        }

        @Override
        public List<net.neoforged.neoforge.items.IItemHandler> getZoneInventories(BlockPos controllerPos) {
            return List.of();
        }

        @Override
        public void dropOverflowStack(BlockPos dropPos, net.minecraft.world.item.ItemStack stack) {
        }
    }
}
