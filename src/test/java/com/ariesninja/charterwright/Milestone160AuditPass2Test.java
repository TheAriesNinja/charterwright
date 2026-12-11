package com.ariesninja.charterwright;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TemplateRegistry.PlacedBlock;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.block.CharterStoneBlock;
import com.ariesninja.charterwright.block.CityPlannerBlock;
import com.ariesninja.charterwright.block.ConstructionControllerBlock;
import com.ariesninja.charterwright.block.GarrisonCommandPostBlockEntity;
import com.ariesninja.charterwright.blueprint.BlueprintReloadListener;
import com.ariesninja.charterwright.blueprint.BlueprintTransformer;
import com.ariesninja.charterwright.blueprint.CustomBlueprintStorage;
import com.ariesninja.charterwright.blueprint.MirrorMode;
import com.ariesninja.charterwright.blueprint.PaletteRemapper;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.blueprint.StructureScannerService;
import com.ariesninja.charterwright.city.CityBuildQueueManager;
import com.ariesninja.charterwright.city.CityBuildStage;
import com.ariesninja.charterwright.city.CityDistrict;
import com.ariesninja.charterwright.city.CityFarmPlanner;
import com.ariesninja.charterwright.city.CityLandscapingPlanner;
import com.ariesninja.charterwright.city.CityLayoutPlan;
import com.ariesninja.charterwright.city.CityLayoutPlanner;
import com.ariesninja.charterwright.city.CityPreset;
import com.ariesninja.charterwright.city.RoadNetworkPlanner;
import com.ariesninja.charterwright.city.ZonedLot;
import com.ariesninja.charterwright.economy.CitizenEconomyService;
import com.ariesninja.charterwright.engine.ActiveReservationTracker;
import com.ariesninja.charterwright.engine.PlacementSorter;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.ariesninja.charterwright.entity.BuilderNpcEntity;
import com.ariesninja.charterwright.entity.CitizenProfession;
import com.ariesninja.charterwright.entity.GuardPosture;
import com.ariesninja.charterwright.entity.LeaderGender;
import com.ariesninja.charterwright.entity.LeaderRank;
import com.ariesninja.charterwright.entity.SettlementCitizenEntity;
import com.ariesninja.charterwright.entity.goal.CitizenWorkGoal;
import com.ariesninja.charterwright.item.BlueprintBookItem;
import com.ariesninja.charterwright.item.BlueprintBookSelection;
import com.ariesninja.charterwright.raid.GarrisonCommandService;
import com.ariesninja.charterwright.raid.RaidDamageTracker;
import com.ariesninja.charterwright.raid.RaidRecord;
import com.ariesninja.charterwright.raid.RaidStatus;
import com.ariesninja.charterwright.raid.RaidWaveConfig;
import com.ariesninja.charterwright.raid.RepairLedgerRecord;
import com.ariesninja.charterwright.raid.SettlementRaidManager;
import com.ariesninja.charterwright.raid.SettlementRepairEngine;
import com.ariesninja.charterwright.registry.CWBlocks;
import com.ariesninja.charterwright.registry.CWItems;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CitizenRosterRecord;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import com.ariesninja.charterwright.zone.GarrisonRecord;
import com.ariesninja.charterwright.zone.LeaderRecord;
import com.ariesninja.charterwright.zone.ZoneStructureRecord;
import com.ariesninja.charterwright.zone.ZoneStructureStatus;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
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
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sun.misc.Unsafe;

import javax.annotation.Nullable;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Milestone160AuditPass2Test {

    private static final List<String> ALL_STAGE3_TEMPLATES = List.of(
            "manor_house",
            "stone_watchtower",
            "library_archive",
            "harbor_lighthouse",
            "herbalist_greenhouse",
            "cozy_tavern",
            "stonemason_workshop",
            "royal_chapel"
    );

    private static final List<RegionalPalette> NON_DEFAULT_PALETTES = List.of(
            RegionalPalette.OAK_COBBLE,
            RegionalPalette.SPRUCE_DEEPSLATE,
            RegionalPalette.BIRCH_SANDSTONE,
            RegionalPalette.DARK_OAK_STONE_BRICK,
            RegionalPalette.CHERRY_CALCITE,
            RegionalPalette.MANGROVE_COPPER,
            RegionalPalette.ACACIA_TERRACOTTA
    );

    @BeforeAll
    static void bootstrapRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    @AfterEach
    void resetRegistryAndLocks() {
        TemplateRegistry.clearRuntime();
        TemplateRegistry.registerDefaults();
        ActiveReservationTracker.clearAll();
    }

    @Test
    void citizenEconomyHandlesPartialFullNullStockpilesAndStage3HousingKeywords() {
        // 1. Null / empty stockpile handlers never throw and report overflow accurately
        List<ItemStack> smithOutput = CitizenEconomyService.produceForProfession(CitizenProfession.BLACKSMITH, 5, true);
        int expectedTotal = smithOutput.stream().mapToInt(ItemStack::getCount).sum();
        CitizenEconomyService.StockpileDepositResult nullResult =
                CitizenEconomyService.depositToSettlementStockpile(null, smithOutput);
        assertEquals(0, nullResult.itemsInserted());
        assertEquals(expectedTotal, nullResult.itemsOverflowed());

        CitizenEconomyService.WorkCycleOutcome unlinkedOutcome = CitizenEconomyService.executeWorkCycle(
                CitizenProfession.BLACKSMITH, 5, false, true, List.of());
        assertFalse(unlinkedOutcome.produced());
        assertEquals(0, unlinkedOutcome.itemsDeposited());
        assertEquals(CitizenEconomyService.BASE_WORK_INTERVAL_TICKS, unlinkedOutcome.nextIntervalTicks());

        // 2. Partial capacity across multiple handlers stacks cleanly without item duplication
        ItemStackHandler firstContainer = new ItemStackHandler(1);
        firstContainer.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 63));
        ItemStackHandler secondContainer = new ItemStackHandler(1);
        secondContainer.setStackInSlot(0, new ItemStack(Items.IRON_NUGGET, 62));

        List<ItemStack> batch = List.of(
                new ItemStack(Items.IRON_INGOT, 4),
                new ItemStack(Items.IRON_NUGGET, 6)
        );
        CitizenEconomyService.StockpileDepositResult partial =
                CitizenEconomyService.depositToSettlementStockpile(List.of(firstContainer, secondContainer), batch);
        // 1 iron ingot fits in firstContainer, 2 iron nuggets fit in secondContainer -> 3 inserted, 7 overflowed
        assertEquals(3, partial.itemsInserted());
        assertEquals(7, partial.itemsOverflowed());
        assertEquals(64, firstContainer.getStackInSlot(0).getCount());
        assertEquals(64, secondContainer.getStackInSlot(0).getCount());

        // 3. Stage 3 housing structure keywords ("harbor_lighthouse", "stone_watchtower") recognize housed morale
        ZoneStructureRecord lighthouse = new ZoneStructureRecord(
                UUID.randomUUID(),
                UUID.randomUUID(),
                id("harbor_lighthouse"),
                "Harbor Lighthouse",
                RegionalPalette.DEFAULT,
                new BlockPos(20, 64, 20),
                Direction.SOUTH,
                MirrorMode.NONE,
                new BoundingBox(20, 64, 20, 28, 79, 28),
                ZoneStructureStatus.COMPLETED,
                200,
                200,
                true,
                Map.of()
        );
        Optional<BlockPos> bedAnchor = CitizenEconomyService.findHousingBedPos(null, new BlockPos(0, 64, 0), List.of(lighthouse));
        assertTrue(bedAnchor.isPresent(), "Lighthouse structure should satisfy housing anchor lookup");

        SettlementCitizenEntity.CitizenNpcData npcData = new SettlementCitizenEntity.CitizenNpcData();
        npcData.applyHousingStatus(bedAnchor.get(), true);
        assertTrue(npcData.isHoused());
        assertTrue(npcData.getMorale() >= CitizenEconomyService.MORALE_HIGH_THRESHOLD);
        assertEquals(CitizenEconomyService.HOUSED_WORK_INTERVAL_TICKS,
                CitizenEconomyService.computeWorkIntervalTicks(npcData.getMorale()));
    }

    @Test
    void dedicatedFarmsPastureSpawnsLandscapingOrderAndFullDemolitionCleanupAcrossAllFourTiers() throws Exception {
        Map<ResourceLocation, BlueprintDefinition> catalog = loadStageTemplatesAndStarter();
        BlockPos centerOrigin = new BlockPos(0, 64, 0);

        for (SettlementTier tier : SettlementTier.values()) {
            CityLayoutPlanner.PlanningOptions opts = CityLayoutPlanner.PlanningOptions.forTier(
                    tier, CityPreset.MEDIEVAL_MARKET_TOWN);
            assertEquals(tier == SettlementTier.OUTPOST ? 1 : Config.getCityLotSpacing(), opts.lotSpacing(),
                    "Outpost tight lotSpacing=1 must not be clamped up to 2");

            CityLayoutPlan plan = CityLayoutPlanner.planCity(
                    centerOrigin, CityPreset.MEDIEVAL_MARKET_TOWN, opts, catalog, null);

            Optional<ZonedLot> cropLot = plan.lots().stream()
                    .filter(l -> CityFarmPlanner.isCropFarm(l.templateId()))
                    .findFirst();
            Optional<ZonedLot> cattleLot = plan.lots().stream()
                    .filter(l -> CityFarmPlanner.isCattleFarm(l.templateId()))
                    .findFirst();
            assertTrue(cropLot.isPresent(), tier + " city must place dedicated Crop Farm");
            assertTrue(cattleLot.isPresent(), tier + " city must place dedicated Cattle Farm");

            // Simulate actual placed blocks of the Cattle Farm under its planned facing rotation and verify
            // every resolved cow spawn cell is air with headroom above solid non-water pasture ground.
            ZonedLot cattle = cattleLot.get();
            BlueprintDefinition rawCattleBp = CityFarmPlanner.get(cattle.templateId()).orElseThrow();
            Rotation rot = BlueprintTransformer.rotationForFacing(rawCattleBp.defaultFacing(), cattle.facing());
            BlueprintDefinition transformedCattle = BlueprintTransformer.transform(rawCattleBp, rot, Mirror.NONE);
            Map<BlockPos, BlockState> cattleWorldBlocks = new LinkedHashMap<>();
            for (Map.Entry<BlockPos, BlockState> e : transformedCattle.blocks().entrySet()) {
                cattleWorldBlocks.put(cattle.worldOrigin().offset(e.getKey()), e.getValue());
            }
            int desiredCows = CityFarmPlanner.cattleSpawnCountForCityWidth(opts.maxCityWidth());
            List<BlockPos> cowSpawns = CityBuildQueueManager.resolvePastureSpawnPositions(
                    cattle,
                    transformedCattle,
                    desiredCows,
                    pos -> !cattleWorldBlocks.containsKey(pos)
                            && !cattleWorldBlocks.containsKey(pos.above())
                            && cattleWorldBlocks.containsKey(pos.below())
                            && cattleWorldBlocks.get(pos.below()).getFluidState().isEmpty()
            );
            assertEquals(desiredCows, cowSpawns.size(), tier + " failed to resolve all cow pasture spawns");
            for (BlockPos cowPos : cowSpawns) {
                assertTrue(cattle.footprint().isInside(cowPos), "Cow spawn escaped fenced lot at " + cowPos);
                assertFalse(cattleWorldBlocks.containsKey(cowPos));
                assertFalse(cattleWorldBlocks.containsKey(cowPos.above()));
                assertTrue(cattleWorldBlocks.get(cowPos.below()).getFluidState().isEmpty());
            }

            // Verify landscaping support-before-lantern ordering & zero overlap against roads, gates, lots, Charter Stone
            List<RoadNetworkPlanner.RoadBlockOp> decor = plan.roadNetwork().decorBlocks();
            Set<BlockPos> placedSoFar = new LinkedHashSet<>();
            for (RoadNetworkPlanner.RoadBlockOp op : decor) {
                if (op.state().getBlock() instanceof LanternBlock
                        && op.state().hasProperty(LanternBlock.HANGING)
                        && op.state().getValue(LanternBlock.HANGING)) {
                    assertTrue(placedSoFar.contains(op.pos().above()),
                            tier + " well hanging lantern queued before ceiling slab above " + op.pos());
                }
                placedSoFar.add(op.pos());
                assertFalse(op.pos().equals(centerOrigin), "Decor overlapped center anchor");
                for (ZonedLot lot : plan.lots()) {
                    assertFalse(lot.footprint().isInside(op.pos()),
                            "Decor at " + op.pos() + " overlapped lot " + lot.lotId());
                }
            }

            // Full infrastructure manifest contains road surfaces, lamps, walls, AND outdoor landscaping props
            List<BlockPos> manifest = CityBuildQueueManager.buildOrderedInfrastructureManifest(
                    List.of(), plan.roadNetwork().allOrderedOps(), centerOrigin);
            Set<BlockPos> manifestSet = new LinkedHashSet<>(manifest);
            for (RoadNetworkPlanner.RoadBlockOp op : decor) {
                assertTrue(manifestSet.contains(op.pos()),
                        tier + " outdoor decor missing from Demolish City manifest at " + op.pos());
            }
        }
    }

    @Test
    void garrisonCommandPostStanceOverrideRaidFallbackAndMultipartRepairWorkCleanly() {
        CharterZoneSavedData zoneData = new CharterZoneSavedData();
        CharterSavedData settlementData = new CharterSavedData();
        UUID zoneId = UUID.randomUUID();
        BlockPos stonePos = new BlockPos(0, 64, 0);
        CivicZoneRecord zone = new CivicZoneRecord(
                zoneId,
                "Audit Keep",
                UUID.randomUUID(),
                Level.OVERWORLD,
                stonePos,
                new BlockPos(2, 64, 0),
                true,
                false,
                SettlementTier.VILLAGE,
                stonePos,
                -72, 0, -72, 71, 143, 71,
                List.of(new ZoneStructureRecord(
                        UUID.randomUUID(), zoneId, id("cozy_tavern"), "Cozy Tavern", RegionalPalette.DEFAULT,
                        new BlockPos(10, 64, 10), Direction.NORTH, MirrorMode.NONE,
                        new BoundingBox(10, 64, 10, 22, 76, 20), ZoneStructureStatus.COMPLETED, 100, 100, true, Map.of()
                )),
                true,
                false,
                List.of(new BlockPos(5, 64, 5))
        );
        zoneData.upsertZone(zone);

        // 1. Garrison posture resolver respects individual guard override: 1 of 4 holding keeps effective garrison PATROL_POST
        UUID g0 = UUID.randomUUID();
        UUID g1 = UUID.randomUUID();
        UUID g2 = UUID.randomUUID();
        UUID g3 = UUID.randomUUID();
        zoneData.upsertGarrison(new GarrisonRecord(
                zoneId,
                Level.OVERWORLD,
                stonePos,
                SettlementTier.VILLAGE,
                Map.of(0, g0, 1, g1, 2, g2, 3, g3),
                Map.of(),
                Map.of(0, "Aldric", 1, "Bram", 2, "Cora", 3, "Dorian"),
                Map.of(0, GuardPosture.HOLD_POSITION)
        ));
        assertEquals(GuardPosture.PATROL_POST, GarrisonCommandService.resolveEffectiveGarrisonPosture(zoneData, zoneId));
        zoneData.updateGuardPosture(zoneId, g1, GuardPosture.HOLD_POSITION);
        zoneData.updateGuardPosture(zoneId, g2, GuardPosture.HOLD_POSITION);
        zoneData.updateGuardPosture(zoneId, g3, GuardPosture.HOLD_POSITION);
        assertEquals(GuardPosture.HOLD_POSITION, GarrisonCommandService.resolveEffectiveGarrisonPosture(zoneData, zoneId));

        // 2. Manual raid spawns fallback cardinal perimeter when NORTH gate is blocked by player safety bubble
        BlockPos northGate = SettlementRaidManager.computeApproachGatePoint(zone, null, Direction.NORTH);
        List<BlockPos> spawned = new ArrayList<>();
        SettlementRaidManager.RaidWorld fallbackWorld = new SettlementRaidManager.RaidWorld() {
            @Override public ResourceKey<Level> dimension() { return Level.OVERWORLD; }
            @Override public boolean isLoaded(BlockPos pos) { return true; }
            @Override public Optional<BlockPos> findSurfaceStandPos(BlockPos candidate) {
                return Optional.of(new BlockPos(candidate.getX(), 64, candidate.getZ()));
            }
            @Override public boolean isInsidePlayerSafetyBubble(BlockPos candidate, double minDist) {
                return candidate.getZ() <= northGate.getZ();
            }
            @Override public boolean isEntityAlive(UUID uuid) { return false; }
            @Override public Optional<BlockPos> getEntityPos(UUID uuid) { return Optional.empty(); }
            @Override public Optional<UUID> spawnRaider(UUID z, RaidWaveConfig.RaiderKind k, BlockPos spawnPos, BlockPos atk) {
                spawned.add(spawnPos);
                return Optional.of(UUID.randomUUID());
            }
            @Override public void discardRaider(UUID uuid) {}
            @Override public void discardAllRaidersForZone(UUID z, BoundingBox b) {}
            @Override public void notifyZonePlayers(BlockPos c, String m) {}
        };
        var trig = SettlementRaidManager.triggerManualRaid(fallbackWorld, zoneData, settlementData, zoneId, SettlementTier.OUTPOST, 1_000_000L);
        assertTrue(trig.triggered());
        SettlementRaidManager.tickRaids(fallbackWorld, zoneData, settlementData, 1_001_000L, 600);
        assertFalse(spawned.isEmpty(), "Wave must fall back to unblocked cardinal perimeter rather than stalling");
        assertTrue(spawned.stream().noneMatch(p -> p.getZ() <= northGate.getZ()),
                "Fallback wave should choose safe cardinal outside north player bubble: " + spawned);

        // 3. Damage tracker logs building blocks + rejects core command blocks; repair restores North-facing bed FOOT before HEAD
        assertFalse(RaidDamageTracker.recordDamageIfEligible(
                zoneData, Level.OVERWORLD, new BlockPos(12, 64, 12), Blocks.BEDROCK.defaultBlockState()));
        assertFalse(RaidDamageTracker.recordDamageIfEligible(
                zoneData, Level.OVERWORLD, stonePos, CWBlocks.GARRISON_COMMAND_POST.get().defaultBlockState()));

        BlockPos footNorth = new BlockPos(15, 65, 16);
        BlockPos headNorth = new BlockPos(15, 65, 15);
        BlockPos doorLower = new BlockPos(16, 65, 12);
        BlockPos doorUpper = new BlockPos(16, 66, 12);

        // Log HEAD before FOOT and UPPER before LOWER deliberately to test SettlementRepairEngine ordering
        assertTrue(RaidDamageTracker.recordDamageIfEligible(zoneData, Level.OVERWORLD, headNorth,
                Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH).setValue(BedBlock.PART, BedPart.HEAD)));
        assertTrue(RaidDamageTracker.recordDamageIfEligible(zoneData, Level.OVERWORLD, footNorth,
                Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH).setValue(BedBlock.PART, BedPart.FOOT)));
        assertTrue(RaidDamageTracker.recordDamageIfEligible(zoneData, Level.OVERWORLD, doorUpper,
                Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.NORTH).setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER)));
        assertTrue(RaidDamageTracker.recordDamageIfEligible(zoneData, Level.OVERWORLD, doorLower,
                Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.NORTH).setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER)));
        assertTrue(RaidDamageTracker.recordDamageIfEligible(zoneData, Level.OVERWORLD, new BlockPos(5, 64, 5),
                Blocks.STONE_BRICKS.defaultBlockState()));

        Map<BlockPos, BlockState> repairWorldBlocks = new LinkedHashMap<>();
        List<BlockPos> order = new ArrayList<>();
        SettlementRepairEngine.RepairWorld repairWorld = new SettlementRepairEngine.RepairWorld() {
            @Override public ResourceKey<Level> dimension() { return Level.OVERWORLD; }
            @Override public boolean isLoaded(BlockPos pos) { return true; }
            @Override public BlockState getBlockState(BlockPos pos) {
                return repairWorldBlocks.getOrDefault(pos, Blocks.AIR.defaultBlockState());
            }
            @Override public void setBlock(BlockPos pos, BlockState state) {
                repairWorldBlocks.put(pos.immutable(), state);
                order.add(pos.immutable());
            }
            @Override public List<IItemHandler> queryStockpileHandlers(UUID z, BlockPos a) { return List.of(); }
        };

        SettlementRepairEngine.RepairBatchResult res = SettlementRepairEngine.executeRepairBatch(
                repairWorld, zoneData, zoneId, List.of(), true, 32);
        assertEquals(5, res.repairedCount());
        assertEquals(0, res.remainingLedgerCount());
        assertTrue(order.indexOf(footNorth) < order.indexOf(headNorth),
                "North-facing bed FOOT must repair before HEAD; order=" + order);
        assertTrue(order.indexOf(doorLower) < order.indexOf(doorUpper),
                "Door LOWER must repair before UPPER; order=" + order);

        // Demolished zone disappears from GarrisonCommandPostBlockEntity resolution
        zoneData.markDemolishing(zoneId);
        assertTrue(GarrisonCommandPostBlockEntity.resolveTargetZone(zoneData, Level.OVERWORLD, stonePos).isEmpty());
    }

    @Test
    void scannerCornerOrderWaterloggedBlockstatesCustomReloadAndStage3Palettes(@TempDir Path customDir) throws Exception {
        // 1. Setting Corner 2 then Corner 1 preserves both corners cleanly
        BlueprintBookSelection corner2First = BlueprintBookSelection.DEFAULT
                .withScanMode(true)
                .withScanCorner2(new BlockPos(4, 66, 4));
        assertTrue(BlueprintBookItem.formatScanSelectionFeedback(corner2First).contains("Corner 2"));
        BlueprintBookSelection both = corner2First.withScanCorner1(new BlockPos(0, 64, 0));
        assertTrue(both.isScanVolumeValid());

        // 2. Scan waterlogged stair/slab, open fence gate, open trapdoor, and hinged door
        Map<BlockPos, BlockState> scanBlocks = new LinkedHashMap<>();
        scanBlocks.put(new BlockPos(0, 64, 0), Blocks.STONE_BRICKS.defaultBlockState());
        scanBlocks.put(new BlockPos(1, 64, 0), Blocks.OAK_SLAB.defaultBlockState()
                .setValue(SlabBlock.TYPE, SlabType.BOTTOM)
                .setValue(SlabBlock.WATERLOGGED, true));
        scanBlocks.put(new BlockPos(2, 64, 0), Blocks.OAK_STAIRS.defaultBlockState()
                .setValue(StairBlock.FACING, Direction.EAST)
                .setValue(StairBlock.HALF, Half.TOP)
                .setValue(StairBlock.WATERLOGGED, true));
        scanBlocks.put(new BlockPos(1, 65, 0), Blocks.OAK_FENCE_GATE.defaultBlockState()
                .setValue(FenceGateBlock.FACING, Direction.WEST)
                .setValue(FenceGateBlock.OPEN, true));
        scanBlocks.put(new BlockPos(2, 65, 0), Blocks.OAK_TRAPDOOR.defaultBlockState()
                .setValue(TrapDoorBlock.FACING, Direction.SOUTH)
                .setValue(TrapDoorBlock.HALF, Half.TOP)
                .setValue(TrapDoorBlock.OPEN, true));
        scanBlocks.put(new BlockPos(0, 65, 0), Blocks.OAK_DOOR.defaultBlockState()
                .setValue(DoorBlock.FACING, Direction.NORTH)
                .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER)
                .setValue(DoorBlock.HINGE, DoorHingeSide.RIGHT)
                .setValue(DoorBlock.OPEN, true));
        scanBlocks.put(new BlockPos(0, 66, 0), Blocks.OAK_DOOR.defaultBlockState()
                .setValue(DoorBlock.FACING, Direction.NORTH)
                .setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER)
                .setValue(DoorBlock.HINGE, DoorHingeSide.RIGHT)
                .setValue(DoorBlock.OPEN, true));

        StructureScannerService.BlockGridSource src = new StructureScannerService.BlockGridSource() {
            @Override public BlockState getBlockState(BlockPos pos) {
                return scanBlocks.getOrDefault(pos.immutable(), Blocks.AIR.defaultBlockState());
            }
            @Override public boolean isLoaded(BlockPos pos) { return true; }
        };
        StructureScannerService.ScanResult res = StructureScannerService.scanRegion(
                src, new BlockPos(0, 64, 0), new BlockPos(2, 66, 0), "Dock Lock", "custom");
        assertTrue(res.success(), res.message());
        BlueprintDefinition bp = res.blueprint();
        assertNotNull(bp);

        // Save to disk, wipe runtime, reload from JSON directory
        CustomBlueprintStorage.saveAndRegister(bp, customDir);
        TemplateRegistry.clearRuntime();
        assertEquals(1, CustomBlueprintStorage.loadAllFromDirectory(customDir));
        BlueprintDefinition reloaded = TemplateRegistry.get(bp.id()).orElseThrow();

        BlockState slabState = reloaded.blocks().get(new BlockPos(1, 0, 0));
        BlockState stairState = reloaded.blocks().get(new BlockPos(2, 0, 0));
        BlockState gateState = reloaded.blocks().get(new BlockPos(1, 1, 0));
        BlockState trapState = reloaded.blocks().get(new BlockPos(2, 1, 0));
        BlockState doorState = reloaded.blocks().get(new BlockPos(0, 1, 0));
        assertTrue(slabState.getValue(SlabBlock.WATERLOGGED));
        assertTrue(stairState.getValue(StairBlock.WATERLOGGED));
        assertEquals(Half.TOP, stairState.getValue(StairBlock.HALF));
        assertTrue(gateState.getValue(FenceGateBlock.OPEN));
        assertTrue(trapState.getValue(TrapDoorBlock.OPEN));
        assertEquals(DoorHingeSide.RIGHT, doorState.getValue(DoorBlock.HINGE));
        assertTrue(doorState.getValue(DoorBlock.OPEN));

        // 3. All 8 Stage 3 templates across 7 non-default palettes + rotations + mirrors preserve block counts & 2-pass split
        Map<ResourceLocation, BlueprintDefinition> stage3 = loadStageTemplatesAndStarter();
        for (String name : ALL_STAGE3_TEMPLATES) {
            BlueprintDefinition base = stage3.get(id(name));
            assertNotNull(base, "Missing " + name);
            for (RegionalPalette pal : NON_DEFAULT_PALETTES) {
                BlueprintDefinition themed = PaletteRemapper.apply(base, pal);
                assertEquals(base.blocks().size(), themed.blocks().size(), name + " palette " + pal);
                BlueprintDefinition rotated = BlueprintTransformer.transform(themed, Rotation.CLOCKWISE_90, Mirror.FRONT_BACK);
                assertEquals(base.blocks().size(), rotated.blocks().size(), name + " rotated+mirrored");
                List<PlacedBlock> placed = rotated.blocks().entrySet().stream()
                        .map(e -> new PlacedBlock(e.getKey(), e.getValue()))
                        .toList();
                PlacementSorter.SortedPasses passes = PlacementSorter.partition(placed);
                assertEquals(placed.size(), passes.primaryPass().size() + passes.secondaryPass().size());
                assertFalse(passes.primaryPass().isEmpty());
                assertFalse(passes.secondaryPass().isEmpty());
            }
        }
    }

    @Test
    void creativeSearchTooltipCoverageAndSavedDataNbtRoundTrip() {
        // 1. Every registered item/block/spawn egg exposes "charter" in its tooltip hover text
        String modTag = CWItems.modTagTooltip().getString().toLowerCase(Locale.ROOT);
        assertTrue(modTag.contains("charter"));
        assertTrue(CWBlocks.BLOCKS.getEntries().size() >= 4);
        assertTrue(CWItems.ITEMS.getEntries().size() >= 11);

        for (var holder : CWItems.ITEMS.getEntries()) {
            Item item = holder.get();
            List<Component> tooltip = new ArrayList<>();
            item.appendHoverText(new ItemStack(item), Item.TooltipContext.EMPTY, tooltip, TooltipFlag.NORMAL);
            assertTrue(tooltip.stream().anyMatch(c -> c.getString().toLowerCase(Locale.ROOT).contains("charter")),
                    "Creative search 'charter' tooltip missing on item " + holder.getId());
        }

        // 2. Full CharterZoneSavedData save/load NBT persistence across zones, garrisons, leaders, citizens, raids, and repair ledgers
        HolderLookup.Provider lookup = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        CharterZoneSavedData original = new CharterZoneSavedData();
        UUID zId = UUID.randomUUID();
        BlockPos stonePos = new BlockPos(100, 65, -200);
        original.upsertZone(new CivicZoneRecord(
                zId,
                "Harbor Citadel",
                UUID.randomUUID(),
                Level.OVERWORLD,
                stonePos,
                stonePos.east(),
                true,
                true,
                SettlementTier.TOWN,
                stonePos,
                28, 1, -272, 171, 144, -129,
                List.of(new ZoneStructureRecord(
                        UUID.randomUUID(), zId, id("harbor_lighthouse"), "Harbor Lighthouse",
                        RegionalPalette.BIRCH_SANDSTONE, stonePos.offset(12, 0, 12), Direction.SOUTH,
                        MirrorMode.NONE, new BoundingBox(112, 65, -188, 120, 80, -180),
                        ZoneStructureStatus.COMPLETED, 300, 300, false, Map.of()
                )),
                true,
                false,
                List.of(new BlockPos(105, 65, -195), new BlockPos(105, 66, -195))
        ));
        original.upsertGarrison(new GarrisonRecord(
                zId, Level.OVERWORLD, stonePos, SettlementTier.TOWN,
                Map.of(0, UUID.randomUUID()), Map.of(), Map.of(0, "Vance"), Map.of(0, GuardPosture.HOLD_POSITION)
        ));
        original.upsertLeader(new LeaderRecord(
                zId, Level.OVERWORLD, stonePos, UUID.randomUUID(),
                LeaderRank.DUKE, LeaderGender.FEMALE, "Rowena", true, 0L
        ));
        original.upsertCitizenRoster(new CitizenRosterRecord(
                zId, Level.OVERWORLD, stonePos, SettlementTier.TOWN, true,
                Map.of(0, new CitizenRosterRecord.CitizenSlotEntry(
                        0, UUID.randomUUID(), CitizenProfession.ALCHEMIST, "Isolde", stonePos.offset(12, 0, 12))),
                Map.of()
        ));
        original.upsertRaid(new RaidRecord(
                zId, Level.OVERWORLD, SettlementTier.TOWN, RaidStatus.VICTORY,
                4, 4, Set.of(), null, 10_000L, 20_000L, 50_000L, 0, true, false
        ));
        original.upsertRepairLedger(new RepairLedgerRecord(
                zId, Level.OVERWORLD,
                List.of(new RepairLedgerRecord.DamagedBlockEntry(
                        stonePos.offset(12, 1, 12), Blocks.SEA_LANTERN.defaultBlockState(), false))
        ));

        CompoundTag savedTag = original.save(new CompoundTag(), lookup);
        CharterZoneSavedData restored = CharterZoneSavedData.load(savedTag, lookup);

        CivicZoneRecord rZone = restored.getById(zId).orElseThrow();
        assertTrue(rZone.cityStarted());
        assertEquals(2, rZone.cityInfrastructureBlocks().size());
        assertEquals(1, rZone.structures().size());
        assertEquals(GuardPosture.HOLD_POSITION, restored.getGarrison(zId).orElseThrow().postureForSlot(0));
        assertEquals(LeaderRank.DUKE, restored.getLeader(zId).orElseThrow().rank());
        assertEquals(CitizenProfession.ALCHEMIST, restored.getCitizenRoster(zId).orElseThrow().slots().get(0).profession());
        assertFalse(restored.getRaid(zId).orElseThrow().periodicRaidsEnabled());
        assertEquals(1, restored.getRepairLedger(zId).orElseThrow().size());
    }

    @Test
    void settlementCitizenAndWorkGoalConstructSafelyBeforeCitizenDataInitializes() throws Exception {
        // Reproduce the exact JVM pre-subclass-initializer state when Mob.<init> runs registerGoals()
        Field unsafeField = Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        Unsafe unsafe = (Unsafe) unsafeField.get(null);

        SettlementCitizenEntity citizen = (SettlementCitizenEntity) unsafe.allocateInstance(SettlementCitizenEntity.class);
        assertEquals(CitizenEconomyService.MORALE_BASE, citizen.getMorale());
        assertFalse(citizen.isHoused());
        assertEquals(0, citizen.getWorkCycleCount());
        assertEquals(null, citizen.getSettlementId());
        assertEquals(null, citizen.getHomePost());
        assertEquals(null, citizen.getWorkstationPos());
        assertEquals(null, citizen.getCharterStonePos());

        CitizenWorkGoal goal = new CitizenWorkGoal(citizen, 0.75D);
        assertFalse(goal.canUse());
        assertTrue(goal.getWorkCycleTicks() < 0);

        // Populate citizenData afterward (equivalent to subclass field initializer completing)
        Field dataField = SettlementCitizenEntity.class.getDeclaredField("citizenData");
        dataField.setAccessible(true);
        SettlementCitizenEntity.CitizenNpcData data = new SettlementCitizenEntity.CitizenNpcData();
        data.setHomePost(new BlockPos(10, 64, 10));
        data.setWorkstationPos(new BlockPos(12, 64, 10));
        data.applyHousingStatus(new BlockPos(14, 64, 10), true);
        dataField.set(citizen, data);

        assertTrue(citizen.isHoused());
        assertTrue(citizen.getMorale() >= CitizenEconomyService.MORALE_HIGH_THRESHOLD);
        assertTrue(goal.canUse());

        goal.start();
        assertTrue(goal.getWorkCycleTicks() >= 40
                && goal.getWorkCycleTicks() < CitizenEconomyService.HOUSED_WORK_INTERVAL_TICKS);
    }

    private static Map<ResourceLocation, BlueprintDefinition> loadStageTemplatesAndStarter() throws Exception {
        Map<ResourceLocation, JsonElement> jsonMap = new LinkedHashMap<>();
        List<String> names = new ArrayList<>(ALL_STAGE3_TEMPLATES);
        names.addAll(List.of("timber_cabin", "woodcutter_shack", "cottage_oak", "blacksmith_forge", "tavern_inn", "castle_keep"));
        for (String name : names) {
            String path = "data/charterwright/charterwright_templates/" + name + ".json";
            try (InputStream stream = Milestone160AuditPass2Test.class.getClassLoader().getResourceAsStream(path)) {
                if (stream != null) {
                    try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                        jsonMap.put(id(name), JsonParser.parseReader(reader));
                    }
                }
            }
        }
        BlueprintReloadListener listener = new BlueprintReloadListener(BuiltInRegistries.BLOCK.asLookup());
        listener.loadFromJsonMap(jsonMap);
        return TemplateRegistry.all();
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, path);
    }
}
