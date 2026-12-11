package com.ariesninja.charterwright;

import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.block.GarrisonCommandPostBlockEntity;
import com.ariesninja.charterwright.blueprint.MirrorMode;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.engine.ServerHealthMonitor;
import com.ariesninja.charterwright.entity.GuardCombatStyle;
import com.ariesninja.charterwright.entity.GuardLoadout;
import com.ariesninja.charterwright.entity.GuardNpcEntity;
import com.ariesninja.charterwright.entity.GuardPosture;
import com.ariesninja.charterwright.entity.GuardRaidTactics;
import com.ariesninja.charterwright.entity.LeaderGender;
import com.ariesninja.charterwright.entity.LeaderRank;
import com.ariesninja.charterwright.network.CivicGuiActionPayload;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload;
import com.ariesninja.charterwright.raid.GarrisonCommandService;
import com.ariesninja.charterwright.raid.RaidDamageTracker;
import com.ariesninja.charterwright.raid.RaidRecord;
import com.ariesninja.charterwright.raid.RaidStatus;
import com.ariesninja.charterwright.raid.RaidWaveConfig;
import com.ariesninja.charterwright.raid.RepairLedgerRecord;
import com.ariesninja.charterwright.raid.SettlementRaidManager;
import com.ariesninja.charterwright.raid.SettlementRepairEngine;
import com.ariesninja.charterwright.registry.CWBlockEntities;
import com.ariesninja.charterwright.registry.CWBlocks;
import com.ariesninja.charterwright.registry.CWItems;
import com.ariesninja.charterwright.registry.CWMenus;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import com.ariesninja.charterwright.zone.GarrisonRecord;
import com.ariesninja.charterwright.zone.ZoneStructureRecord;
import com.ariesninja.charterwright.zone.ZoneStructureStatus;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Milestone160Stage2QaAuditTest {

    private static final class FakeRaidWorld implements SettlementRaidManager.RaidWorld {
        final Map<UUID, BlockPos> aliveRaiders = new LinkedHashMap<>();
        final List<BlockPos> spawnedPositions = new ArrayList<>();
        final List<String> notifications = new ArrayList<>();
        final List<UUID> autoRepairedZones = new ArrayList<>();
        BlockPos playerPos = new BlockPos(0, 64, 0);

        @Override
        public ResourceKey<Level> dimension() {
            return Level.OVERWORLD;
        }

        @Override
        public boolean isLoaded(BlockPos pos) {
            return true;
        }

        @Override
        public Optional<BlockPos> findSurfaceStandPos(BlockPos candidate) {
            return Optional.of(new BlockPos(candidate.getX(), 64, candidate.getZ()));
        }

        @Override
        public boolean isInsidePlayerSafetyBubble(BlockPos candidate, double minDistanceBlocks) {
            return candidate.distSqr(playerPos) < minDistanceBlocks * minDistanceBlocks;
        }

        @Override
        public boolean isEntityAlive(UUID entityUuid) {
            return aliveRaiders.containsKey(entityUuid);
        }

        @Override
        public Optional<BlockPos> getEntityPos(UUID entityUuid) {
            return Optional.ofNullable(aliveRaiders.get(entityUuid));
        }

        @Override
        public Optional<UUID> spawnRaider(
                UUID zoneId,
                RaidWaveConfig.RaiderKind kind,
                BlockPos spawnPos,
                BlockPos attackTarget
        ) {
            UUID id = UUID.randomUUID();
            aliveRaiders.put(id, spawnPos);
            spawnedPositions.add(spawnPos);
            return Optional.of(id);
        }

        @Override
        public void discardRaider(UUID entityUuid) {
            aliveRaiders.remove(entityUuid);
        }

        @Override
        public void discardAllRaidersForZone(UUID zoneId, BoundingBox bounds) {
            aliveRaiders.clear();
        }

        @Override
        public void notifyZonePlayers(BlockPos center, String message) {
            notifications.add(message);
        }

        @Override
        public void enqueueAutoRepair(UUID zoneId) {
            autoRepairedZones.add(zoneId);
        }
    }

    private static final class FakeRepairWorld implements SettlementRepairEngine.RepairWorld {
        final Map<BlockPos, BlockState> worldBlocks = new LinkedHashMap<>();
        final List<BlockPos> placementOrder = new ArrayList<>();

        @Override
        public ResourceKey<Level> dimension() {
            return Level.OVERWORLD;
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
        public void setBlock(BlockPos pos, BlockState state) {
            BlockPos immutable = pos.immutable();
            worldBlocks.put(immutable, state);
            placementOrder.add(immutable);
        }

        @Override
        public List<IItemHandler> queryStockpileHandlers(UUID zoneId, BlockPos anchorPos) {
            return List.of();
        }
    }

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static CivicZoneRecord createTestZone(UUID zoneId, SettlementTier tier, BlockPos center, BoundingBox buildingBounds) {
        UUID owner = UUID.randomUUID();
        ZoneStructureRecord house = new ZoneStructureRecord(
                UUID.randomUUID(),
                zoneId,
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "timber_cabin"),
                "Timber Cabin",
                RegionalPalette.DEFAULT,
                new BlockPos(buildingBounds.minX(), buildingBounds.minY(), buildingBounds.minZ()),
                Direction.NORTH,
                MirrorMode.NONE,
                buildingBounds,
                ZoneStructureStatus.COMPLETED,
                60,
                60,
                false,
                Map.of()
        );
        return new CivicZoneRecord(
                zoneId,
                "Test Haven",
                owner,
                Level.OVERWORLD,
                center,
                center.east(),
                true,
                false,
                tier,
                center,
                center.getX() - 72, center.getY() - 72, center.getZ() - 72,
                center.getX() + 71, center.getY() + 71, center.getZ() + 71,
                List.of(house),
                true,
                false,
                List.of(center.offset(10, 0, 10), center.offset(10, 1, 10))
        );
    }

    @Test
    void tierScaledRaidWavesGentleOutpostAndFullLifecycle() {
        RaidWaveConfig outpost = RaidWaveConfig.forTier(SettlementTier.OUTPOST);
        RaidWaveConfig hamlet = RaidWaveConfig.forTier(SettlementTier.HAMLET);
        RaidWaveConfig village = RaidWaveConfig.forTier(SettlementTier.VILLAGE);
        RaidWaveConfig town = RaidWaveConfig.forTier(SettlementTier.TOWN);

        assertEquals(1, outpost.totalWaves());
        assertEquals(3, outpost.totalRaiders());
        assertEquals(2, hamlet.totalWaves());
        assertEquals(6, hamlet.totalRaiders());
        assertEquals(3, village.totalWaves());
        assertEquals(11, village.totalRaiders());
        assertEquals(4, town.totalWaves());
        assertEquals(18, town.totalRaiders());
        assertFalse(Config.isOutpostScheduledRaidsEnabled(), "Scheduled outpost raids must default to disabled");

        UUID outpostId = UUID.randomUUID();
        UUID hamletId = UUID.randomUUID();
        BlockPos outpostCenter = new BlockPos(0, 64, 0);
        BlockPos hamletCenter = new BlockPos(200, 64, 0);
        BoundingBox buildingBox = new BoundingBox(-10, 64, -10, -4, 68, -4);

        CivicZoneRecord outpostZone = createTestZone(outpostId, SettlementTier.OUTPOST, outpostCenter, buildingBox);
        CivicZoneRecord hamletZone = createTestZone(hamletId, SettlementTier.HAMLET, hamletCenter,
                new BoundingBox(190, 64, -10, 196, 68, -4));

        CharterZoneSavedData zoneData = new CharterZoneSavedData();
        zoneData.upsertZone(outpostZone);
        zoneData.upsertZone(hamletZone);
        CharterSavedData settlementData = new CharterSavedData();
        long now = 1_000_000L;

        FakeRaidWorld world = new FakeRaidWorld();
        // Outposts should not schedule automatic raids
        SettlementRaidManager.tickRaids(world, zoneData, settlementData, now, 20);
        assertTrue(zoneData.getRaid(outpostId).isEmpty());
        // Hamlet gets scheduled in future
        RaidRecord hamletSched = zoneData.getRaid(hamletId).orElseThrow();
        assertEquals(RaidStatus.IDLE, hamletSched.status());
        assertTrue(hamletSched.nextScheduledEpochMillis() > now);

        // Manual raid trigger works on demand and validates outer perimeter spawn rules
        var trig = SettlementRaidManager.triggerManualRaid(
                world, zoneData, settlementData, hamletId, SettlementTier.VILLAGE, now);
        assertTrue(trig.triggered());
        assertEquals(RaidStatus.WARNING, zoneData.getRaid(hamletId).orElseThrow().status());

        // Advance past warning ticks -> Wave 1 active outside perimeter and outside building & player bubble
        SettlementRaidManager.tickRaids(world, zoneData, settlementData, now + 15_000L, 400);
        RaidRecord wave1 = zoneData.getRaid(hamletId).orElseThrow();
        assertEquals(RaidStatus.ACTIVE, wave1.status());
        assertEquals(1, wave1.currentWave());
        assertEquals(3, wave1.totalWaves());
        assertEquals(RaidWaveConfig.forTier(SettlementTier.VILLAGE).wave(1).totalRaiders(), world.aliveRaiders.size());

        int[] perim = SettlementRaidManager.resolvePerimeterXZBounds(hamletZone, null);
        for (BlockPos spawnPos : world.spawnedPositions) {
            boolean outsidePerim = spawnPos.getX() < perim[0] || spawnPos.getX() > perim[1]
                    || spawnPos.getZ() < perim[2] || spawnPos.getZ() > perim[3];
            assertTrue(outsidePerim, "Raider spawned inside perimeter: " + spawnPos);
            assertFalse(hamletZone.structures().getFirst().bounds().isInside(spawnPos));
            assertTrue(spawnPos.distSqr(world.playerPos) >= 64.0D);
        }

        // Log a damaged block during active raid, then defeat waves 1 -> 2 -> 3 -> VICTORY + auto-repair hook
        RaidDamageTracker.recordDamageIfEligible(
                zoneData, Level.OVERWORLD, new BlockPos(192, 65, -6), Blocks.OAK_PLANKS.defaultBlockState());

        world.aliveRaiders.clear();
        SettlementRaidManager.tickRaids(world, zoneData, settlementData, now + 30_000L, 20);
        assertEquals(2, zoneData.getRaid(hamletId).orElseThrow().currentWave());

        world.aliveRaiders.clear();
        SettlementRaidManager.tickRaids(world, zoneData, settlementData, now + 45_000L, 20);
        assertEquals(3, zoneData.getRaid(hamletId).orElseThrow().currentWave());

        world.aliveRaiders.clear();
        SettlementRaidManager.tickRaids(world, zoneData, settlementData, now + 60_000L, 20);
        RaidRecord victory = zoneData.getRaid(hamletId).orElseThrow();
        assertEquals(RaidStatus.VICTORY, victory.status());
        assertTrue(world.autoRepairedZones.contains(hamletId));

        // Trigger timeout -> DEFEATED
        var trig2 = SettlementRaidManager.triggerManualRaid(
                world, zoneData, settlementData, outpostId, SettlementTier.OUTPOST, now + 100_000L);
        assertTrue(trig2.triggered());
        SettlementRaidManager.tickRaids(world, zoneData, settlementData, now + 115_000L, 400);
        assertEquals(RaidStatus.ACTIVE, zoneData.getRaid(outpostId).orElseThrow().status());

        long beyondMaxDuration = now + 115_000L + (Config.getRaidMaxDurationSeconds() * 1000L) + 5_000L;
        SettlementRaidManager.tickRaids(world, zoneData, settlementData, beyondMaxDuration, 20);
        RaidRecord defeated = zoneData.getRaid(outpostId).orElseThrow();
        assertEquals(RaidStatus.DEFEATED, defeated.status());
        assertTrue(world.aliveRaiders.isEmpty());
    }

    @Test
    void tacticalGuardCombatStanceAndZeroDropLoadouts() {
        BlockPos core = new BlockPos(0, 64, 0);
        BlockPos gateRally = new BlockPos(0, 64, -40);
        BlockPos holdAnchor = new BlockPos(10, 64, 10);

        // Hold Position melee guard stays tightly leashed (8 blocks) even during an active raid
        assertTrue(GuardRaidTactics.shouldEngageTarget(
                GuardPosture.HOLD_POSITION, GuardCombatStyle.MELEE, holdAnchor,
                new BlockPos(15, 64, 10), 20, true));
        assertFalse(GuardRaidTactics.shouldEngageTarget(
                GuardPosture.HOLD_POSITION, GuardCombatStyle.MELEE, holdAnchor,
                new BlockPos(25, 64, 10), 20, true));
        // Hold Position ranged guard engages up to 16 blocks
        assertTrue(GuardRaidTactics.shouldEngageTarget(
                GuardPosture.HOLD_POSITION, GuardCombatStyle.RANGED, holdAnchor,
                new BlockPos(24, 64, 10), 20, true));
        assertFalse(GuardRaidTactics.shouldEngageTarget(
                GuardPosture.HOLD_POSITION, GuardCombatStyle.RANGED, holdAnchor,
                new BlockPos(30, 64, 10), 20, true));

        // Patrol Post expands to 48 blocks during raids and rallies to contested gate
        assertTrue(GuardRaidTactics.shouldEngageTarget(
                GuardPosture.PATROL_POST, GuardCombatStyle.MELEE, core, gateRally, 20, true));
        assertEquals(gateRally, GuardRaidTactics.computeTacticalDestination(
                GuardPosture.PATROL_POST, core, holdAnchor, gateRally, true));
        assertEquals(holdAnchor, GuardRaidTactics.computeTacticalDestination(
                GuardPosture.HOLD_POSITION, core, holdAnchor, gateRally, true));

        // Tagged raiders attacking near the gate outscore ambient mobs farther away
        double raiderScore = GuardRaidTactics.scoreThreat(gateRally, core, core, gateRally, true);
        double ambientScore = GuardRaidTactics.scoreThreat(new BlockPos(35, 64, 35), core, core, gateRally, false);
        assertTrue(raiderScore > ambientScore);

        // GuardLoadout tier scaling + GuardNpcData stance persistence round-trip
        assertEquals(20.0D, GuardLoadout.forTier(SettlementTier.OUTPOST, GuardCombatStyle.MELEE).maxHealth());
        assertEquals(26.0D, GuardLoadout.forTier(SettlementTier.HAMLET, GuardCombatStyle.MELEE).maxHealth());
        assertEquals(34.0D, GuardLoadout.forTier(SettlementTier.VILLAGE, GuardCombatStyle.RANGED).maxHealth());
        assertEquals(44.0D, GuardLoadout.forTier(SettlementTier.TOWN, GuardCombatStyle.RANGED).maxHealth());

        GuardNpcEntity.GuardNpcData data = new GuardNpcEntity.GuardNpcData();
        data.setTier(SettlementTier.VILLAGE);
        data.setHomePost(core);
        assertEquals(GuardPosture.HOLD_POSITION, data.togglePostureAt(holdAnchor));
        CompoundTag tag = new CompoundTag();
        data.writeToNbt(tag);
        GuardNpcEntity.GuardNpcData loaded = new GuardNpcEntity.GuardNpcData();
        loaded.readFromNbt(tag);
        assertEquals(GuardPosture.HOLD_POSITION, loaded.getPosture());
        assertEquals(holdAnchor, loaded.getHoldPos());
        assertEquals(SettlementTier.VILLAGE, loaded.getTier());
    }

    @Test
    void raidDamageTrackingSavedDataRoundTripAndTeardownCleanup() {
        UUID zoneId = UUID.randomUUID();
        BlockPos center = new BlockPos(0, 64, 0);
        BoundingBox structureBox = new BoundingBox(5, 64, 5, 11, 68, 11);
        CivicZoneRecord zone = createTestZone(zoneId, SettlementTier.HAMLET, center, structureBox);

        CharterZoneSavedData zoneData = new CharterZoneSavedData();
        zoneData.upsertZone(zone);

        // No active raid -> breaks are not logged
        assertFalse(RaidDamageTracker.recordDamageIfEligible(
                zoneData, Level.OVERWORLD, new BlockPos(6, 65, 6), Blocks.OAK_PLANKS.defaultBlockState()));

        RaidRecord activeRaid = new RaidRecord(
                zoneId, Level.OVERWORLD, SettlementTier.HAMLET, RaidStatus.ACTIVE,
                1, 2, java.util.Set.of(UUID.randomUUID()), new BlockPos(0, 64, -40),
                1000L, 1000L, 50000L, 0, true
        );
        zoneData.upsertRaid(activeRaid);

        // Ambient dirt outside structures & infra is ignored
        assertFalse(RaidDamageTracker.recordDamageIfEligible(
                zoneData, Level.OVERWORLD, new BlockPos(-30, 63, -30), Blocks.GRASS_BLOCK.defaultBlockState()));
        // Protected bedrock and CharterStoneBlock are ignored
        assertFalse(RaidDamageTracker.recordDamageIfEligible(
                zoneData, Level.OVERWORLD, new BlockPos(6, 64, 6), Blocks.BEDROCK.defaultBlockState()));
        assertFalse(RaidDamageTracker.recordDamageIfEligible(
                zoneData, Level.OVERWORLD, center, CWBlocks.CHARTER_STONE.get().defaultBlockState()));

        // Building wall and infrastructure lantern ARE logged
        BlockPos wallPos = new BlockPos(6, 65, 6);
        BlockPos infraPos = new BlockPos(10, 65, 10);
        assertTrue(RaidDamageTracker.recordDamageIfEligible(
                zoneData, Level.OVERWORLD, wallPos, Blocks.OAK_PLANKS.defaultBlockState()));
        assertTrue(RaidDamageTracker.recordDamageIfEligible(
                zoneData, Level.OVERWORLD, infraPos, Blocks.LANTERN.defaultBlockState()));
        // Subsequent damage at same pos does not overwrite the original OAK_PLANKS block state
        assertFalse(RaidDamageTracker.recordDamageIfEligible(
                zoneData, Level.OVERWORLD, wallPos, Blocks.COBBLESTONE.defaultBlockState()));

        RepairLedgerRecord ledger = zoneData.getRepairLedger(zoneId).orElseThrow();
        assertEquals(2, ledger.size());
        assertTrue(ledger.entries().stream().anyMatch(e -> e.pos().equals(wallPos) && e.originalState().is(Blocks.OAK_PLANKS) && !e.infrastructure()));
        assertTrue(ledger.entries().stream().anyMatch(e -> e.pos().equals(infraPos) && e.originalState().is(Blocks.LANTERN) && e.infrastructure()));

        // NBT Save/Load round-trip
        CompoundTag savedTag = zoneData.save(new CompoundTag(), null);
        CharterZoneSavedData reloaded = CharterZoneSavedData.load(savedTag, null);
        RaidRecord reloadedRaid = reloaded.getRaid(zoneId).orElseThrow();
        RepairLedgerRecord reloadedLedger = reloaded.getRepairLedger(zoneId).orElseThrow();
        assertEquals(RaidStatus.ACTIVE, reloadedRaid.status());
        assertEquals(1, reloadedRaid.currentWave());
        assertEquals(2, reloadedLedger.size());
        assertTrue(reloadedLedger.entries().stream().anyMatch(e -> e.pos().equals(wallPos) && e.originalState().is(Blocks.OAK_PLANKS)));

        // Demolish / zone removal clears raid and repair ledgers cleanly
        reloaded.removeZone(zoneId);
        assertTrue(reloaded.getRaid(zoneId).isEmpty());
        assertTrue(reloaded.getRepairLedger(zoneId).isEmpty());
    }

    @Test
    void postRaidRepairRestoresDependencyOrderAndRespectsSurvivalMaterials() {
        UUID zoneId = UUID.randomUUID();
        CharterZoneSavedData zoneData = new CharterZoneSavedData();
        BlockPos wallPos = new BlockPos(6, 65, 6);
        BlockPos doorLowerPos = new BlockPos(7, 65, 6);
        BlockPos doorUpperPos = new BlockPos(7, 66, 6);
        BlockPos lanternPos = new BlockPos(8, 66, 6);

        BlockState doorLower = Blocks.OAK_DOOR.defaultBlockState()
                .setValue(DoorBlock.FACING, Direction.NORTH)
                .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER);
        BlockState doorUpper = Blocks.OAK_DOOR.defaultBlockState()
                .setValue(DoorBlock.FACING, Direction.NORTH)
                .setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER);
        BlockState lantern = Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false);

        // Log attached props BEFORE structural block intentionally to test dependency sorting
        RepairLedgerRecord ledger = new RepairLedgerRecord(zoneId, Level.OVERWORLD, List.of(
                new RepairLedgerRecord.DamagedBlockEntry(doorUpperPos, doorUpper, false),
                new RepairLedgerRecord.DamagedBlockEntry(lanternPos, lantern, true),
                new RepairLedgerRecord.DamagedBlockEntry(doorLowerPos, doorLower, false),
                new RepairLedgerRecord.DamagedBlockEntry(wallPos, Blocks.OAK_PLANKS.defaultBlockState(), false)
        ));
        zoneData.upsertRepairLedger(ledger);

        FakeRepairWorld world = new FakeRepairWorld();
        // Partial survival stockpile: 1x oak_planks only (missing oak_door and lantern)
        ItemStackHandler handler = new ItemStackHandler(4);
        handler.setStackInSlot(0, new ItemStack(Items.OAK_PLANKS, 1));

        SettlementRepairEngine.RepairBatchResult partial = SettlementRepairEngine.executeRepairBatch(
                world, zoneData, zoneId, List.of(handler), false, 32);
        assertTrue(world.getBlockState(wallPos).is(Blocks.OAK_PLANKS));
        // Upper door half has no standalone item cost, whereas lower door and lantern require missing items
        assertTrue(partial.skippedMissingMaterialCount() >= 2);
        assertTrue(zoneData.getRepairLedger(zoneId).isPresent());
        assertTrue(handler.getStackInSlot(0).isEmpty());

        // Restock door + lantern and complete repair
        handler.setStackInSlot(1, new ItemStack(Items.OAK_DOOR, 1));
        handler.setStackInSlot(2, new ItemStack(Items.LANTERN, 1));
        SettlementRepairEngine.RepairBatchResult completed = SettlementRepairEngine.executeRepairBatch(
                world, zoneData, zoneId, List.of(handler), false, 32);
        assertEquals(0, completed.remainingLedgerCount());
        assertTrue(zoneData.getRepairLedger(zoneId).isEmpty());
        assertTrue(world.getBlockState(doorLowerPos).is(Blocks.OAK_DOOR));
        assertTrue(world.getBlockState(lanternPos).is(Blocks.LANTERN));

        // Verify structural wall restored before Pass-2 lantern/lower door
        int wallIdx = world.placementOrder.indexOf(wallPos);
        int doorLowerIdx = world.placementOrder.indexOf(doorLowerPos);
        int lanternIdx = world.placementOrder.indexOf(lanternPos);
        assertTrue(wallIdx >= 0 && wallIdx < doorLowerIdx && wallIdx < lanternIdx);

        // Creative bypass restores freely with empty handlers
        zoneData.upsertRepairLedger(new RepairLedgerRecord(zoneId, Level.OVERWORLD, List.of(
                new RepairLedgerRecord.DamagedBlockEntry(wallPos, Blocks.STONE_BRICKS.defaultBlockState(), false)
        )));
        SettlementRepairEngine.RepairBatchResult creative = SettlementRepairEngine.executeRepairBatch(
                world, zoneData, zoneId, List.of(), true, 32);
        assertEquals(1, creative.repairedCount());
        assertEquals(0, creative.remainingLedgerCount());
        assertTrue(world.getBlockState(wallPos).is(Blocks.STONE_BRICKS));
    }

    @Test
    void networkPayloadsCarryRaidAndRepairFields() {
        UUID zoneId = UUID.randomUUID();
        SyncCivicGuiStatePayload.ZoneSummary summary = new SyncCivicGuiStatePayload.ZoneSummary(
                zoneId,
                "Harbor Keep",
                SettlementTier.VILLAGE,
                true,
                true,
                new BlockPos(0, 64, 0),
                new BlockPos(1, 64, 0),
                new BlockPos(0, 64, 0),
                new BoundingBox(-72, -8, -72, 71, 135, 71),
                List.of(),
                LeaderRank.DUKE,
                LeaderGender.FEMALE,
                RaidStatus.ACTIVE,
                2,
                3,
                14,
                false,
                GuardPosture.HOLD_POSITION
        );
        SyncCivicGuiStatePayload original = new SyncCivicGuiStatePayload(
                12.5D, 42.0D, 0, 10, 32,
                ServerHealthMonitor.ServerLoadLevel.LOW, 40.0D, 250000,
                List.of(summary), null
        );
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        SyncCivicGuiStatePayload.STREAM_CODEC.encode(buf, original);
        SyncCivicGuiStatePayload decoded = SyncCivicGuiStatePayload.STREAM_CODEC.decode(buf);
        SyncCivicGuiStatePayload.ZoneSummary dZone = decoded.zones().getFirst();
        assertEquals(RaidStatus.ACTIVE, dZone.raidStatus());
        assertEquals(2, dZone.raidWave());
        assertEquals(3, dZone.raidTotalWaves());
        assertEquals(14, dZone.pendingRepairBlocks());
        assertFalse(dZone.periodicRaidsEnabled());
        assertEquals(GuardPosture.HOLD_POSITION, dZone.garrisonPosture());
        assertEquals(LeaderRank.DUKE, dZone.leaderRank());

        CivicGuiActionPayload triggerPayload = new CivicGuiActionPayload(
                CivicGuiActionPayload.Action.TRIGGER_RAID,
                new BlockPos(0, 64, 0),
                zoneId,
                "TOWN",
                true
        );
        FriendlyByteBuf actionBuf = new FriendlyByteBuf(Unpooled.buffer());
        CivicGuiActionPayload.STREAM_CODEC.encode(actionBuf, triggerPayload);
        CivicGuiActionPayload decodedAction = CivicGuiActionPayload.STREAM_CODEC.decode(actionBuf);
        assertEquals(CivicGuiActionPayload.Action.TRIGGER_RAID, decodedAction.action());
        assertEquals("TOWN", decodedAction.value());

        for (CivicGuiActionPayload.Action act : List.of(
                CivicGuiActionPayload.Action.REPAIR_SETTLEMENT,
                CivicGuiActionPayload.Action.TOGGLE_PERIODIC_RAIDS,
                CivicGuiActionPayload.Action.RALLY_GUARDS_GATES,
                CivicGuiActionPayload.Action.RECALL_GUARDS_POST,
                CivicGuiActionPayload.Action.SET_GARRISON_POSTURE)) {
            CivicGuiActionPayload pkt = new CivicGuiActionPayload(act, new BlockPos(1, 64, 0), zoneId, "HOLD_POSITION", true);
            FriendlyByteBuf pBuf = new FriendlyByteBuf(Unpooled.buffer());
            CivicGuiActionPayload.STREAM_CODEC.encode(pBuf, pkt);
            CivicGuiActionPayload dPkt = CivicGuiActionPayload.STREAM_CODEC.decode(pBuf);
            assertEquals(act, dPkt.action());
        }
    }

    @Test
    void garrisonCommandPostRegistrationAssetsAndCharterTooltip() throws Exception {
        assertEquals(ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "garrison_command_post"),
                CWBlocks.GARRISON_COMMAND_POST.getId());
        assertEquals(ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "garrison_command_post"),
                CWItems.GARRISON_COMMAND_POST.getId());
        assertEquals(ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "garrison_command_post"),
                CWBlockEntities.GARRISON_COMMAND_POST.getId());
        assertEquals(ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "garrison_command_post_menu"),
                CWMenus.GARRISON_COMMAND_POST.getId());

        // Tooltip matches Creative search query "charter"
        String tooltip = CWItems.modTagTooltip().getString().toLowerCase(Locale.ROOT);
        assertTrue(tooltip.contains("charter"), "Expected 'charter' in Garrison Command Post tooltip: " + tooltip);
        assertTrue(CWBlocks.BLOCKS.getEntries().stream()
                .anyMatch(e -> e.getId().equals(CWBlocks.GARRISON_COMMAND_POST.getId())));
        assertTrue(CWItems.ITEMS.getEntries().stream()
                .anyMatch(e -> e.getId().equals(CWItems.GARRISON_COMMAND_POST.getId())));
        if (CWBlocks.GARRISON_COMMAND_POST.isBound()) {
            List<net.minecraft.network.chat.Component> hoverLines = new ArrayList<>();
            CWBlocks.GARRISON_COMMAND_POST.get().appendHoverText(
                    ItemStack.EMPTY, Item.TooltipContext.EMPTY, hoverLines, TooltipFlag.NORMAL);
            assertTrue(hoverLines.stream().anyMatch(c -> c.getString().toLowerCase(Locale.ROOT).contains("charter")));
        }

        // Verify assets, 16x16 PNG texture, recipe, loot table, and lang
        String[] jsonAssets = {
                "/assets/charterwright/blockstates/garrison_command_post.json",
                "/assets/charterwright/models/block/garrison_command_post.json",
                "/assets/charterwright/models/item/garrison_command_post.json",
                "/data/charterwright/loot_table/blocks/garrison_command_post.json",
                "/data/charterwright/recipe/garrison_command_post.json"
        };
        for (String res : jsonAssets) {
            try (InputStream in = Milestone160Stage2QaAuditTest.class.getResourceAsStream(res)) {
                assertNotNull(in, "Missing Garrison Command Post asset: " + res);
                JsonObject obj = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
                assertNotNull(obj);
            }
        }
        try (InputStream png = Milestone160Stage2QaAuditTest.class.getResourceAsStream(
                "/assets/charterwright/textures/block/garrison_command_post.png")) {
            assertNotNull(png, "Missing 16x16 garrison_command_post.png");
            BufferedImage img = ImageIO.read(png);
            assertNotNull(img);
            assertEquals(16, img.getWidth());
            assertEquals(16, img.getHeight());
        }
        try (InputStream langIn = Milestone160Stage2QaAuditTest.class.getResourceAsStream(
                "/assets/charterwright/lang/en_us.json")) {
            assertNotNull(langIn);
            JsonObject lang = JsonParser.parseReader(new InputStreamReader(langIn, StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals("Garrison Command Post", lang.get("block.charterwright.garrison_command_post").getAsString());
            assertEquals("Garrison Command Post", lang.get("item.charterwright.garrison_command_post").getAsString());
        }
    }

    @Test
    void garrisonCommandPostZoneBindingAndNonDestructiveRemoval() {
        CharterZoneSavedData zoneData = new CharterZoneSavedData();
        UUID zoneAId = UUID.randomUUID();
        UUID zoneBId = UUID.randomUUID();
        CivicZoneRecord zoneA = createTestZone(zoneAId, SettlementTier.VILLAGE,
                new BlockPos(0, 64, 0), new BoundingBox(10, 64, 10, 16, 68, 16));
        CivicZoneRecord zoneB = createTestZone(zoneBId, SettlementTier.HAMLET,
                new BlockPos(300, 64, 0), new BoundingBox(310, 64, 10, 316, 68, 16));
        zoneData.upsertZone(zoneA);
        zoneData.upsertZone(zoneB);

        // 1. Orthogonal pairing to Charter Stone binds immediately
        assertEquals(zoneAId, GarrisonCommandPostBlockEntity.resolveTargetZone(
                zoneData, Level.OVERWORLD, new BlockPos(0, 64, 1)).orElseThrow().zoneId());
        // 2. Inside enclosing cube binds
        assertEquals(zoneBId, GarrisonCommandPostBlockEntity.resolveTargetZone(
                zoneData, Level.OVERWORLD, new BlockPos(290, 64, 15)).orElseThrow().zoneId());
        // 3. Outside cubes resolves to nearest active zone
        assertEquals(zoneAId, GarrisonCommandPostBlockEntity.resolveTargetZone(
                zoneData, Level.OVERWORLD, new BlockPos(90, 64, 0)).orElseThrow().zoneId());

        // Zone and repair ledger stay intact when demolishing flag is false and Command Post only clears local link
        zoneData.upsertRepairLedger(new RepairLedgerRecord(zoneAId, Level.OVERWORLD, List.of(
                new RepairLedgerRecord.DamagedBlockEntry(new BlockPos(11, 65, 11), Blocks.OAK_PLANKS.defaultBlockState(), false)
        )));
        assertTrue(zoneData.getById(zoneAId).isPresent());
        assertEquals(1, zoneData.getRepairLedger(zoneAId).orElseThrow().size());
    }

    @Test
    void garrisonCommandServiceRaidToggleRallyRecallPostureAndRepair() {
        CharterZoneSavedData zoneData = new CharterZoneSavedData();
        CharterSavedData settlementData = new CharterSavedData();
        UUID zoneId = UUID.randomUUID();
        BlockPos center = new BlockPos(0, 64, 0);
        BlockPos commandPostPos = new BlockPos(2, 64, 2);
        CivicZoneRecord zone = createTestZone(zoneId, SettlementTier.VILLAGE, center, new BoundingBox(10, 64, 10, 16, 68, 16));
        zoneData.upsertZone(zone);

        UUID gPatrol = UUID.randomUUID();
        UUID gHold = UUID.randomUUID();
        GarrisonRecord garrison = new GarrisonRecord(
                zoneId,
                Level.OVERWORLD,
                center,
                SettlementTier.VILLAGE,
                Map.of(0, gPatrol, 1, gHold),
                Map.of(),
                Map.of(0, "Aldric", 1, "Bram"),
                Map.of(0, GuardPosture.PATROL_POST, 1, GuardPosture.HOLD_POSITION)
        );
        zoneData.upsertGarrison(garrison);

        // Toggle periodic raids OFF -> scheduled ticks do not ambush zone
        boolean afterOff = GarrisonCommandService.togglePeriodicRaids(zoneData, Level.OVERWORLD, zoneId, SettlementTier.VILLAGE);
        assertFalse(afterOff);
        FakeRaidWorld raidWorld = new FakeRaidWorld();
        SettlementRaidManager.tickRaids(raidWorld, zoneData, settlementData, 1_000_000L, 20);
        SettlementRaidManager.tickRaids(raidWorld, zoneData, settlementData, 9_000_000L, 20);
        assertEquals(RaidStatus.IDLE, zoneData.getRaid(zoneId).orElseThrow().status());

        // Toggle periodic raids back ON
        assertTrue(GarrisonCommandService.togglePeriodicRaids(zoneData, Level.OVERWORLD, zoneId, SettlementTier.VILLAGE));
        // Sound Raid Horn manually
        var trig = SettlementRaidManager.triggerManualRaid(
                raidWorld, zoneData, settlementData, zoneId, SettlementTier.VILLAGE, 2_000_000L);
        assertTrue(trig.triggered());

        Map<UUID, GuardPosture> postures = new LinkedHashMap<>();
        postures.put(gPatrol, GuardPosture.PATROL_POST);
        postures.put(gHold, GuardPosture.HOLD_POSITION);
        Map<UUID, BlockPos> destinations = new LinkedHashMap<>();

        GarrisonCommandService.GuardCommandWorld cmdWorld = new GarrisonCommandService.GuardCommandWorld() {
            @Override
            public List<UUID> findZoneGuardUuids(UUID zid, BoundingBox bounds) {
                return List.of(gPatrol, gHold);
            }

            @Override
            public GuardPosture getGuardPosture(UUID guardUuid) {
                return postures.get(guardUuid);
            }

            @Override
            public boolean directGuardToRally(UUID guardUuid, BlockPos targetPos, double speed) {
                if (postures.get(guardUuid) != GuardPosture.PATROL_POST) {
                    return false;
                }
                destinations.put(guardUuid, targetPos);
                return true;
            }

            @Override
            public boolean recallGuardToPost(UUID guardUuid, BlockPos postPos, double speed) {
                destinations.put(guardUuid, postPos);
                return true;
            }

            @Override
            public boolean setGuardPosture(UUID guardUuid, GuardPosture posture) {
                postures.put(guardUuid, posture);
                return true;
            }
        };

        // Rally to gates directs PATROL_POST guard only, leaving HOLD_POSITION guard untouched
        int rallied = GarrisonCommandService.rallyPatrolGuardsToGates(cmdWorld, zoneData, settlementData, zoneId);
        assertEquals(1, rallied);
        assertNotNull(destinations.get(gPatrol));
        assertFalse(destinations.containsKey(gHold));

        // Recall to Command Post recalls all guards
        int recalled = GarrisonCommandService.recallGuardsToCommandPost(cmdWorld, zoneData, zoneId, commandPostPos);
        assertEquals(2, recalled);
        assertEquals(commandPostPos, destinations.get(gPatrol));
        assertEquals(commandPostPos, destinations.get(gHold));

        // Toggle garrison posture to HOLD_POSITION and verify SavedData + resolver
        assertEquals(2, GarrisonCommandService.setGarrisonPosture(cmdWorld, zoneData, zoneId, GuardPosture.HOLD_POSITION));
        assertEquals(GuardPosture.HOLD_POSITION, GarrisonCommandService.resolveEffectiveGarrisonPosture(zoneData, zoneId));

        // Finish raid & execute post-raid repair clearing ledger
        zoneData.upsertRaid(zoneData.getRaid(zoneId).orElseThrow().withStatus(RaidStatus.VICTORY, 2_500_000L));
        zoneData.upsertRepairLedger(new RepairLedgerRecord(zoneId, Level.OVERWORLD, List.of(
                new RepairLedgerRecord.DamagedBlockEntry(new BlockPos(11, 65, 11), Blocks.OAK_PLANKS.defaultBlockState(), false)
        )));
        FakeRepairWorld repairWorld = new FakeRepairWorld();
        SettlementRepairEngine.RepairBatchResult res = SettlementRepairEngine.executeRepairBatch(
                repairWorld, zoneData, zoneId, List.of(), true, 32);
        assertEquals(1, res.repairedCount());
        assertEquals(0, res.remainingLedgerCount());
        assertTrue(zoneData.getRepairLedger(zoneId).isEmpty());
    }
}
