package com.ariesninja.charterwright;

import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.entity.GuardCombatStyle;
import com.ariesninja.charterwright.entity.GuardLoadout;
import com.ariesninja.charterwright.entity.GuardNpcEntity;
import com.ariesninja.charterwright.entity.GuardPosture;
import com.ariesninja.charterwright.entity.SettlementGarrisonManager;
import com.ariesninja.charterwright.registry.CWEntities;
import com.ariesninja.charterwright.registry.CWItems;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.GarrisonRecord;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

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
 * Verifies Feature 2E: Tier-scaled settlement guards, automatic garrison lifecycle,
 * respawn cooldowns, SavedData tracking, manual guard exemption/posture toggle, and 4 tiered spawn eggs.
 */
class Milestone150GuardsTest {

    private static HolderLookup.Provider registryProvider;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registryProvider = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    @Test
    void tierLoadoutsAndGarrisonCompositionsMatchSpecAcrossAllFourTiers() {
        assertEquals(2, GuardLoadout.garrisonTotal(SettlementTier.OUTPOST));
        assertEquals(4, GuardLoadout.garrisonTotal(SettlementTier.HAMLET));
        assertEquals(2, GuardLoadout.garrisonMeleeCount(SettlementTier.HAMLET));
        assertEquals(1, GuardLoadout.garrisonRangedCount(SettlementTier.HAMLET));
        assertEquals(1, GuardLoadout.garrisonBattlemageCount(SettlementTier.HAMLET));
        assertEquals(6, GuardLoadout.garrisonTotal(SettlementTier.VILLAGE));
        assertEquals(2, GuardLoadout.garrisonMeleeCount(SettlementTier.VILLAGE));
        assertEquals(2, GuardLoadout.garrisonRangedCount(SettlementTier.VILLAGE));
        assertEquals(2, GuardLoadout.garrisonBattlemageCount(SettlementTier.VILLAGE));
        assertEquals(8, GuardLoadout.garrisonTotal(SettlementTier.TOWN));
        assertEquals(4, GuardLoadout.garrisonMeleeCount(SettlementTier.TOWN));
        assertEquals(2, GuardLoadout.garrisonRangedCount(SettlementTier.TOWN));
        assertEquals(2, GuardLoadout.garrisonBattlemageCount(SettlementTier.TOWN));

        GuardLoadout outpost = GuardLoadout.forTier(SettlementTier.OUTPOST, GuardCombatStyle.MELEE);
        assertEquals(20.0D, outpost.maxHealth());
        assertEquals(Items.WOODEN_SWORD, outpost.mainHand());
        assertNull(outpost.offHand());
        assertEquals(Items.LEATHER_HELMET, outpost.helmet());
        assertEquals(Items.LEATHER_CHESTPLATE, outpost.chestplate());
        assertEquals(Items.LEATHER_LEGGINGS, outpost.leggings());
        assertEquals(Items.LEATHER_BOOTS, outpost.boots());

        GuardLoadout hamlet = GuardLoadout.forTier(SettlementTier.HAMLET, GuardCombatStyle.MELEE);
        assertEquals(26.0D, hamlet.maxHealth());
        assertEquals(Items.STONE_SWORD, hamlet.mainHand());
        assertEquals(Items.SHIELD, hamlet.offHand());
        assertEquals(Items.CHAINMAIL_HELMET, hamlet.helmet());
        assertEquals(Items.CHAINMAIL_CHESTPLATE, hamlet.chestplate());
        assertEquals(Items.LEATHER_LEGGINGS, hamlet.leggings());
        assertEquals(Items.LEATHER_BOOTS, hamlet.boots());

        GuardLoadout villageMelee = GuardLoadout.forTier(SettlementTier.VILLAGE, GuardCombatStyle.MELEE);
        assertEquals(34.0D, villageMelee.maxHealth());
        assertEquals(Items.IRON_SWORD, villageMelee.mainHand());
        assertEquals(Items.SHIELD, villageMelee.offHand());
        assertEquals(Items.IRON_HELMET, villageMelee.helmet());
        assertEquals(Items.IRON_BOOTS, villageMelee.boots());

        GuardLoadout villageRanged = GuardLoadout.forTier(SettlementTier.VILLAGE, GuardCombatStyle.RANGED);
        assertEquals(34.0D, villageRanged.maxHealth());
        assertEquals(Items.BOW, villageRanged.mainHand());
        assertNull(villageRanged.offHand());

        GuardLoadout townMelee = GuardLoadout.forTier(SettlementTier.TOWN, GuardCombatStyle.MELEE);
        assertEquals(44.0D, townMelee.maxHealth());
        assertEquals(Items.DIAMOND_SWORD, townMelee.mainHand());
        assertEquals(Items.SHIELD, townMelee.offHand());
        assertEquals(Items.DIAMOND_HELMET, townMelee.helmet());
        assertEquals(Items.DIAMOND_CHESTPLATE, townMelee.chestplate());
        assertEquals(Items.IRON_LEGGINGS, townMelee.leggings());
        assertEquals(Items.IRON_BOOTS, townMelee.boots());

        GuardLoadout townRanged = GuardLoadout.forTier(SettlementTier.TOWN, GuardCombatStyle.RANGED);
        assertEquals(44.0D, townRanged.maxHealth());
        assertEquals(Items.CROSSBOW, townRanged.mainHand());
        assertNull(townRanged.offHand());
    }

    @Test
    void guardNpcDataPersistsNbtProtectsManualSpawnsAndTogglesPosture() {
        GuardNpcEntity.GuardNpcData data = new GuardNpcEntity.GuardNpcData();
        data.setManualSpawn(true);
        data.setTier(SettlementTier.TOWN);
        data.setCombatStyle(GuardCombatStyle.MELEE);
        data.setHomePost(new BlockPos(42, 65, -18));
        data.setPatrolRadius(20);
        assertEquals(GuardPosture.PATROL_POST, data.getPosture());

        // Toggle Patrol Post <-> Hold Position
        assertEquals(GuardPosture.HOLD_POSITION, data.togglePosture());
        assertEquals(GuardPosture.PATROL_POST, data.togglePosture());
        assertEquals(GuardPosture.HOLD_POSITION, data.togglePosture());

        // Manual guard must NOT be overwritten/downgraded by automatic garrison sync
        assertFalse(data.tryPromoteAutomatic(SettlementTier.OUTPOST, GuardCombatStyle.MELEE));
        assertEquals(SettlementTier.TOWN, data.getTier());

        // Automatic guard CAN be promoted
        GuardNpcEntity.GuardNpcData autoData = new GuardNpcEntity.GuardNpcData();
        autoData.setManualSpawn(false);
        autoData.setTier(SettlementTier.OUTPOST);
        assertTrue(autoData.tryPromoteAutomatic(SettlementTier.VILLAGE, GuardCombatStyle.RANGED));
        assertEquals(SettlementTier.VILLAGE, autoData.getTier());
        assertEquals(GuardCombatStyle.RANGED, autoData.getCombatStyle());

        // NBT save/load round-trip
        CompoundTag nbt = new CompoundTag();
        data.writeToNbt(nbt);
        GuardNpcEntity.GuardNpcData reloaded = new GuardNpcEntity.GuardNpcData();
        reloaded.readFromNbt(nbt);
        assertTrue(reloaded.isManualSpawn());
        assertEquals(SettlementTier.TOWN, reloaded.getTier());
        assertEquals(GuardPosture.HOLD_POSITION, reloaded.getPosture());
        assertEquals(new BlockPos(42, 65, -18), reloaded.getHomePost());
        assertEquals(20, reloaded.getPatrolRadius());
    }

    @Test
    void garrisonRecordAndAutoLifecycleScaleUpgradeRespawnAndDespawnCleanly() {
        CharterZoneSavedData zoneData = new CharterZoneSavedData();
        FakeGarrisonWorld world = new FakeGarrisonWorld();
        UUID settlementId = UUID.randomUUID();
        BlockPos stonePos = new BlockPos(0, 64, 0);

        // Spawn 1 manual guard nearby to verify total exemption from garrison sync and despawn
        UUID manualUuid = world.addManualGuard(SettlementTier.TOWN);

        long t0 = 1_000_000L;
        GarrisonRecord outpost = SettlementGarrisonManager.syncGarrison(
                world, zoneData, settlementId, Level.OVERWORLD, stonePos, SettlementTier.OUTPOST, t0, 300, true);
        assertEquals(2, outpost.slotGuardUuids().size());
        assertEquals(2, world.countAutomaticGuards());

        // Re-running sync + CharterZoneSavedData save/load round-trip produces ZERO duplicates
        CompoundTag saved = zoneData.save(new CompoundTag(), registryProvider);
        CharterZoneSavedData reloaded = CharterZoneSavedData.load(saved, registryProvider);
        GarrisonRecord resync = SettlementGarrisonManager.syncGarrison(
                world, reloaded, settlementId, Level.OVERWORLD, stonePos, SettlementTier.OUTPOST, t0 + 5_000L, 300, true);
        assertEquals(outpost.slotGuardUuids(), resync.slotGuardUuids());
        assertEquals(2, world.countAutomaticGuards());

        // Upgrade OUTPOST -> VILLAGE: existing 2 promote in-place + 4 new spawn = 6 (2 Melee + 2 Ranged + 2 Battlemage)
        GarrisonRecord village = SettlementGarrisonManager.syncGarrison(
                world, reloaded, settlementId, Level.OVERWORLD, stonePos, SettlementTier.VILLAGE, t0 + 10_000L, 300, true);
        assertEquals(6, village.slotGuardUuids().size());
        assertEquals(2, world.countByStyle(GuardCombatStyle.MELEE, false));
        assertEquals(2, world.countByStyle(GuardCombatStyle.RANGED, false));
        assertEquals(2, world.countByStyle(GuardCombatStyle.BATTLEMAGE, false));
        for (UUID gUuid : village.activeGuardUuids()) {
            assertEquals(SettlementTier.VILLAGE, world.guards.get(gUuid).tier);
        }

        // Upgrade VILLAGE -> TOWN: 8 total (4 Melee + 2 Ranged + 2 Battlemage)
        GarrisonRecord town = SettlementGarrisonManager.syncGarrison(
                world, reloaded, settlementId, Level.OVERWORLD, stonePos, SettlementTier.TOWN, t0 + 20_000L, 300, true);
        assertEquals(8, town.slotGuardUuids().size());
        assertEquals(4, world.countByStyle(GuardCombatStyle.MELEE, false));
        assertEquals(2, world.countByStyle(GuardCombatStyle.RANGED, false));
        assertEquals(2, world.countByStyle(GuardCombatStyle.BATTLEMAGE, false));

        // Kill slot 0 guard -> cooldown starts; before 300s it does NOT respawn; after 300s it DOES respawn
        UUID slainUuid = town.slotGuardUuids().get(0);
        world.killGuard(slainUuid);
        GarrisonRecord waiting = SettlementGarrisonManager.syncGarrison(
                world, reloaded, settlementId, Level.OVERWORLD, stonePos, SettlementTier.TOWN, t0 + 30_000L, 300, true);
        assertTrue(waiting.slotRespawnAtMillis().containsKey(0));
        assertEquals(7, world.countAutomaticGuards());

        SettlementGarrisonManager.syncGarrison(
                world, reloaded, settlementId, Level.OVERWORLD, stonePos, SettlementTier.TOWN, t0 + 200_000L, 300, true);
        assertEquals(7, world.countAutomaticGuards());

        GarrisonRecord respawned = SettlementGarrisonManager.syncGarrison(
                world, reloaded, settlementId, Level.OVERWORLD, stonePos, SettlementTier.TOWN, t0 + 331_000L, 300, true);
        assertEquals(8, world.countAutomaticGuards());
        assertNotEquals(slainUuid, respawned.slotGuardUuids().get(0));
        assertFalse(respawned.slotRespawnAtMillis().containsKey(0));

        // Destroying Charter Stone despawns all automatic guards but leaves manual guard alive
        int despawned = SettlementGarrisonManager.despawnGarrison(world, reloaded, settlementId);
        assertEquals(8, despawned);
        assertEquals(0, world.countAutomaticGuards());
        assertTrue(world.isGuardAlive(manualUuid), "Manual guard must remain alive after garrison despawn");
    }

    @Test
    void guardConfigDefaultsEntitiesEggsModelsAndLangKeysExist() throws Exception {
        assertTrue(Config.isAutoSettlementGuardsEnabled(), "Expected enableAutoSettlementGuards = true");
        assertEquals(300, Config.getGuardRespawnSeconds(), "Expected guardRespawnSeconds = 300");

        assertNotNull(CWEntities.GUARD_NPC);
        assertNotNull(CWItems.OUTPOST_GUARD_SPAWN_EGG);
        assertNotNull(CWItems.HAMLET_GUARD_SPAWN_EGG);
        assertNotNull(CWItems.VILLAGE_GUARD_SPAWN_EGG);
        assertNotNull(CWItems.TOWN_GUARD_SPAWN_EGG);

        for (String egg : List.of(
                "outpost_guard_spawn_egg",
                "hamlet_guard_spawn_egg",
                "village_guard_spawn_egg",
                "town_guard_spawn_egg"
        )) {
            String modelPath = "assets/charterwright/models/item/" + egg + ".json";
            try (InputStream is = getClass().getClassLoader().getResourceAsStream(modelPath)) {
                assertNotNull(is, "Missing item model: " + modelPath);
                JsonObject json = JsonParser.parseReader(new InputStreamReader(is, StandardCharsets.UTF_8)).getAsJsonObject();
                assertEquals("minecraft:item/template_spawn_egg", json.get("parent").getAsString());
            }
        }

        try (InputStream is = getClass().getClassLoader().getResourceAsStream("assets/charterwright/lang/en_us.json")) {
            assertNotNull(is, "Missing en_us.json");
            JsonObject lang = JsonParser.parseReader(new InputStreamReader(is, StandardCharsets.UTF_8)).getAsJsonObject();
            assertTrue(lang.has("entity.charterwright.guard_npc"));
            assertTrue(lang.has("item.charterwright.outpost_guard_spawn_egg"));
            assertTrue(lang.has("item.charterwright.hamlet_guard_spawn_egg"));
            assertTrue(lang.has("item.charterwright.village_guard_spawn_egg"));
            assertTrue(lang.has("item.charterwright.town_guard_spawn_egg"));
        }

        assertEquals(
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "outpost_guard_spawn_egg"),
                CWItems.OUTPOST_GUARD_SPAWN_EGG.getId()
        );
    }

    private static final class FakeGarrisonWorld implements SettlementGarrisonManager.GarrisonWorld {
        private static final class GuardSim {
            SettlementTier tier;
            GuardCombatStyle style;
            final boolean manual;
            boolean alive = true;

            GuardSim(SettlementTier tier, GuardCombatStyle style, boolean manual) {
                this.tier = tier;
                this.style = style;
                this.manual = manual;
            }
        }

        final Map<UUID, GuardSim> guards = new LinkedHashMap<>();

        UUID addManualGuard(SettlementTier tier) {
            UUID id = UUID.randomUUID();
            guards.put(id, new GuardSim(tier, GuardCombatStyle.MELEE, true));
            return id;
        }

        void killGuard(UUID id) {
            GuardSim sim = guards.get(id);
            if (sim != null) {
                sim.alive = false;
            }
        }

        int countAutomaticGuards() {
            return (int) guards.values().stream().filter(g -> g.alive && !g.manual).count();
        }

        int countByStyle(GuardCombatStyle style, boolean manualOnly) {
            return (int) guards.values().stream()
                    .filter(g -> g.alive && g.style == style && g.manual == manualOnly)
                    .count();
        }

        @Override
        public boolean isLoaded(BlockPos pos) {
            return true;
        }

        @Override
        public boolean isGuardAlive(UUID guardUuid) {
            GuardSim sim = guards.get(guardUuid);
            return sim != null && sim.alive;
        }

        @Override
        public boolean isManualGuard(UUID guardUuid) {
            GuardSim sim = guards.get(guardUuid);
            return sim != null && sim.manual;
        }

        @Override
        public void promoteGuard(UUID guardUuid, SettlementTier tier, GuardCombatStyle style, int patrolRadius) {
            GuardSim sim = guards.get(guardUuid);
            if (sim != null && sim.alive && !sim.manual) {
                GuardLoadout l = GuardLoadout.forTier(tier, style);
                sim.tier = l.tier();
                sim.style = l.combatStyle();
            }
        }

        @Override
        public Optional<UUID> spawnGuard(
                UUID settlementId,
                BlockPos anchorPos,
                int slotIndex,
                SettlementTier tier,
                GuardCombatStyle style,
                int patrolRadius
        ) {
            UUID id = UUID.randomUUID();
            GuardLoadout l = GuardLoadout.forTier(tier, style);
            guards.put(id, new GuardSim(l.tier(), l.combatStyle(), false));
            return Optional.of(id);
        }

        @Override
        public void despawnGuard(UUID guardUuid) {
            GuardSim sim = guards.get(guardUuid);
            if (sim != null && !sim.manual) {
                sim.alive = false;
            }
        }
    }
}
