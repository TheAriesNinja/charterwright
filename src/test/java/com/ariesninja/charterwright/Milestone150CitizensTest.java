package com.ariesninja.charterwright;

import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.blueprint.MirrorMode;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.entity.CitizenProfession;
import com.ariesninja.charterwright.entity.SettlementCitizenEntity;
import com.ariesninja.charterwright.entity.SettlementCitizenManager;
import com.ariesninja.charterwright.entity.goal.CitizenWorkGoal;
import com.ariesninja.charterwright.registry.CWEntities;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CitizenRosterRecord;
import com.ariesninja.charterwright.zone.ZoneStructureRecord;
import com.ariesninja.charterwright.zone.ZoneStructureStatus;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies Feature 2G: Tier-scaled functional townsfolk rosters (2/5/8/12/14),
 * profession trade offers, 10 bespoke 64x64 skins, smart building workstation binding,
 * 200-tick AI cadence, SavedData persistence, respawn cooldowns, and clean despawn.
 */
class Milestone150CitizensTest {

    private static HolderLookup.Provider registryProvider;
    private static RegistryAccess registryAccess;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registryAccess = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        registryProvider = registryAccess;
    }

    @Test
    void tierScaledRostersTradeOffersAndTenSkinsMatchSpec() throws Exception {
        assertEquals(2, CitizenProfession.rosterFor(SettlementTier.OUTPOST, false).size());
        assertEquals(5, CitizenProfession.rosterFor(SettlementTier.HAMLET, false).size());
        assertEquals(8, CitizenProfession.rosterFor(SettlementTier.VILLAGE, false).size());
        assertEquals(12, CitizenProfession.rosterFor(SettlementTier.TOWN, false).size());
        assertEquals(14, CitizenProfession.rosterFor(SettlementTier.TOWN, true).size());

        List<CitizenProfession> outpost = CitizenProfession.rosterFor(SettlementTier.OUTPOST, false);
        assertEquals(List.of(CitizenProfession.WOODCUTTER, CitizenProfession.HUNTER), outpost);

        List<CitizenProfession> hamlet = CitizenProfession.rosterFor(SettlementTier.HAMLET, false);
        assertEquals(2, hamlet.stream().filter(p -> p == CitizenProfession.FARMER).count());
        assertEquals(1, hamlet.stream().filter(p -> p == CitizenProfession.BAKER).count());

        List<CitizenProfession> village = CitizenProfession.rosterFor(SettlementTier.VILLAGE, false);
        assertTrue(village.contains(CitizenProfession.BLACKSMITH));
        assertTrue(village.contains(CitizenProfession.ALCHEMIST));
        assertTrue(village.contains(CitizenProfession.INNKEEPER));

        List<CitizenProfession> town = CitizenProfession.rosterFor(SettlementTier.TOWN, false);
        assertEquals(2, town.stream().filter(p -> p == CitizenProfession.MERCHANT).count());
        assertTrue(town.contains(CitizenProfession.SCRIBE));
        assertTrue(town.contains(CitizenProfession.STABLEMASTER));

        for (CitizenProfession prof : CitizenProfession.values()) {
            MerchantOffers offers = prof.createOffers(registryAccess);
            assertFalse(offers.isEmpty(), "Expected curated trades for profession " + prof);

            ResourceLocation tex = prof.textureLocation();
            String cp = "assets/" + tex.getNamespace() + "/" + tex.getPath();
            try (InputStream is = getClass().getClassLoader().getResourceAsStream(cp)) {
                assertNotNull(is, "Missing citizen texture: " + cp);
                BufferedImage img = ImageIO.read(is);
                assertNotNull(img);
                assertEquals(64, img.getWidth());
                assertEquals(64, img.getHeight());
                assertTrue(img.getColorModel().hasAlpha());
                assertEquals(0, (img.getRGB(0, 0) >>> 24) & 0xFF, "Expected transparent corner at " + cp);
            }
        }
    }

    @Test
    void smartBuildingBindingSavedDataPersistenceRespawnAndDespawnWorkCleanly() {
        CharterZoneSavedData zoneData = new CharterZoneSavedData();
        FakeCitizenWorld world = new FakeCitizenWorld();
        UUID settlementId = UUID.randomUUID();
        BlockPos civicAnchor = new BlockPos(0, 64, 0);

        ZoneStructureRecord forge = new ZoneStructureRecord(
                UUID.randomUUID(), settlementId,
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "blacksmith_forge"),
                "Blacksmith Forge", RegionalPalette.DEFAULT,
                new BlockPos(24, 64, 12), Direction.NORTH, MirrorMode.NONE,
                new BoundingBox(24, 64, 12, 34, 70, 22),
                ZoneStructureStatus.COMPLETED, 100, 100, false, Map.of()
        );
        ZoneStructureRecord bakery = new ZoneStructureRecord(
                UUID.randomUUID(), settlementId,
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "bakery_mill"),
                "Bakery Mill", RegionalPalette.DEFAULT,
                new BlockPos(-20, 64, 10), Direction.NORTH, MirrorMode.NONE,
                new BoundingBox(-20, 64, 10, -10, 72, 20),
                ZoneStructureStatus.COMPLETED, 100, 100, false, Map.of()
        );

        long t0 = 5_000_000L;
        // Outpost spawns 2 citizens at distinct dispersed sector anchors (not clumped on Civic Core) when no buildings exist
        CitizenRosterRecord outpost = SettlementCitizenManager.syncCitizens(
                world, zoneData, settlementId, Level.OVERWORLD, civicAnchor,
                SettlementTier.OUTPOST, false, List.of(), t0, 300, true);
        assertEquals(2, outpost.slots().size());
        assertEquals(2, world.aliveCount());
        BlockPos slot0Anchor = outpost.slots().get(0).workstationPos();
        BlockPos slot1Anchor = outpost.slots().get(1).workstationPos();
        assertNotEquals(civicAnchor, slot0Anchor);
        assertNotEquals(civicAnchor, slot1Anchor);
        assertNotEquals(slot0Anchor, slot1Anchor);
        assertTrue(Math.sqrt(slot0Anchor.distSqr(civicAnchor)) >= 8.0D);
        assertTrue(Math.sqrt(slot1Anchor.distSqr(civicAnchor)) >= 8.0D);

        // Reload NBT round-trip -> zero duplicate spawns
        CompoundTag tag = zoneData.save(new CompoundTag(), registryProvider);
        CharterZoneSavedData reloaded = CharterZoneSavedData.load(tag, registryProvider);
        SettlementCitizenManager.syncCitizens(
                world, reloaded, settlementId, Level.OVERWORLD, civicAnchor,
                SettlementTier.OUTPOST, false, List.of(), t0 + 10_000L, 300, true);
        assertEquals(2, world.aliveCount());

        // Upgrade to Village with forge + bakery present -> 9 citizens (8 core + 1 Fire Warden) & Baker/Blacksmith bind directly to buildings
        CitizenRosterRecord village = SettlementCitizenManager.syncCitizens(
                world, reloaded, settlementId, Level.OVERWORLD, civicAnchor,
                SettlementTier.VILLAGE, false, List.of(forge, bakery), t0 + 20_000L, 300, true);
        assertEquals(9, village.slots().size());
        assertEquals(9, world.aliveCount());

        var bakerSlot = village.entries().stream()
                .filter(e -> e.profession() == CitizenProfession.BAKER).findFirst().orElseThrow();
        assertEquals(new BlockPos(-15, 64, 15), bakerSlot.workstationPos(),
                "Baker must bind workstation to bakery_mill");
        var smithSlot = village.entries().stream()
                .filter(e -> e.profession() == CitizenProfession.BLACKSMITH).findFirst().orElseThrow();
        assertEquals(new BlockPos(29, 64, 17), smithSlot.workstationPos(),
                "Blacksmith must bind workstation to blacksmith_forge");

        // City Planner promotion -> 16 citizens (14 core + 2 Fire Wardens)
        CitizenRosterRecord city = SettlementCitizenManager.syncCitizens(
                world, reloaded, settlementId, Level.OVERWORLD, civicAnchor,
                SettlementTier.TOWN, true, List.of(forge, bakery), t0 + 30_000L, 300, true);
        assertEquals(16, city.slots().size());
        assertEquals(16, world.aliveCount());

        // Death + 300s respawn cooldown
        UUID lostId = city.slots().get(0).citizenUuid();
        world.kill(lostId);
        CitizenRosterRecord waiting = SettlementCitizenManager.syncCitizens(
                world, reloaded, settlementId, Level.OVERWORLD, civicAnchor,
                SettlementTier.TOWN, true, List.of(forge, bakery), t0 + 40_000L, 300, true);
        assertEquals(15, world.aliveCount());
        assertTrue(waiting.slotRespawnAtMillis().containsKey(0));

        SettlementCitizenManager.syncCitizens(
                world, reloaded, settlementId, Level.OVERWORLD, civicAnchor,
                SettlementTier.TOWN, true, List.of(forge, bakery), t0 + 200_000L, 300, true);
        assertEquals(15, world.aliveCount());

        CitizenRosterRecord respawned = SettlementCitizenManager.syncCitizens(
                world, reloaded, settlementId, Level.OVERWORLD, civicAnchor,
                SettlementTier.TOWN, true, List.of(forge, bakery), t0 + 345_000L, 300, true);
        assertEquals(16, world.aliveCount());
        assertNotEquals(lostId, respawned.slots().get(0).citizenUuid());

        // CitizenNpcData NBT round-trip check
        SettlementCitizenEntity.CitizenNpcData npcData = new SettlementCitizenEntity.CitizenNpcData();
        npcData.setProfession(CitizenProfession.ALCHEMIST);
        npcData.setCitizenName("Elowen");
        npcData.setHomePost(civicAnchor);
        npcData.setWorkstationPos(new BlockPos(12, 64, 18));
        CompoundTag npcNbt = new CompoundTag();
        npcData.writeToNbt(npcNbt);
        SettlementCitizenEntity.CitizenNpcData npcReloaded = new SettlementCitizenEntity.CitizenNpcData();
        npcReloaded.readFromNbt(npcNbt);
        assertEquals(CitizenProfession.ALCHEMIST, npcReloaded.getProfession());
        assertEquals("Elowen", npcReloaded.getCitizenName());
        assertEquals(new BlockPos(12, 64, 18), npcReloaded.getWorkstationPos());

        // Destroy Charter Stone -> clean despawn of all 16 citizens
        int despawned = SettlementCitizenManager.despawnCitizens(world, reloaded, settlementId);
        assertEquals(16, despawned);
        assertEquals(0, world.aliveCount());
    }

    @Test
    void lightweightCadenceConfigEntityRegistryAndLangKeysExist() throws Exception {
        assertEquals(200, CitizenWorkGoal.SCAN_INTERVAL_TICKS, "Expected 200-tick AI scan interval");
        assertEquals(200, SettlementCitizenManager.SYNC_INTERVAL_TICKS, "Expected 200-tick manager sync cadence");
        assertTrue(Config.isSettlementCitizensEnabled(), "Expected enableSettlementCitizens = true");
        assertEquals(300, Config.getCitizenRespawnSeconds(), "Expected citizenRespawnSeconds = 300");
        assertNotNull(CWEntities.SETTLEMENT_CITIZEN);

        try (InputStream is = getClass().getClassLoader().getResourceAsStream("assets/charterwright/lang/en_us.json")) {
            assertNotNull(is);
            JsonObject lang = JsonParser.parseReader(new InputStreamReader(is, StandardCharsets.UTF_8)).getAsJsonObject();
            assertTrue(lang.has("entity.charterwright.settlement_citizen"));
        }
    }

    private static final class FakeCitizenWorld implements SettlementCitizenManager.CitizenWorld {
        static final class SimCitizen {
            CitizenProfession profession;
            BlockPos workstation;
            boolean alive = true;

            SimCitizen(CitizenProfession profession, BlockPos workstation) {
                this.profession = profession;
                this.workstation = workstation;
            }
        }

        final Map<UUID, SimCitizen> citizens = new LinkedHashMap<>();

        void kill(UUID id) {
            SimCitizen c = citizens.get(id);
            if (c != null) {
                c.alive = false;
            }
        }

        int aliveCount() {
            return (int) citizens.values().stream().filter(c -> c.alive).count();
        }

        @Override
        public boolean isLoaded(BlockPos pos) {
            return true;
        }

        @Override
        public boolean isCitizenAlive(UUID citizenUuid) {
            SimCitizen c = citizens.get(citizenUuid);
            return c != null && c.alive;
        }

        @Override
        public void updateCitizenBinding(UUID citizenUuid, BlockPos homePost, BlockPos workstationPos, CitizenProfession profession, String citizenName) {
            SimCitizen c = citizens.get(citizenUuid);
            if (c != null && c.alive) {
                c.profession = profession;
                c.workstation = workstationPos;
            }
        }

        @Override
        public Optional<UUID> spawnCitizen(UUID settlementId, BlockPos homePost, BlockPos workstationPos, int slotIndex, CitizenProfession profession, String citizenName) {
            UUID id = UUID.randomUUID();
            citizens.put(id, new SimCitizen(profession, workstationPos));
            return Optional.of(id);
        }

        @Override
        public void despawnCitizen(UUID citizenUuid) {
            SimCitizen c = citizens.get(citizenUuid);
            if (c != null) {
                c.alive = false;
            }
        }
    }
}
