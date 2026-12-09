package com.ariesninja.charterwright.settlement;

import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.SettlementTier;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CharterSavedDataTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void roundTripsSettlementRecordsThroughNbtIncludingMembersDimensionAndParentNation() {
        CharterSavedData data = new CharterSavedData();
        assertFalse(data.isDirty());

        UUID id1 = UUID.randomUUID();
        UUID owner1 = UUID.randomUUID();
        UUID memberA = UUID.randomUUID();
        UUID memberB = UUID.randomUUID();
        UUID nationId = UUID.randomUUID();

        SettlementRecord townWithNation = new SettlementRecord(
                id1,
                "Highwatch",
                owner1,
                Set.of(memberA, memberB),
                Level.OVERWORLD,
                new BlockPos(100, 64, -200),
                SettlementTier.VILLAGE,
                44,
                -256,
                156,
                -144,
                Optional.of(nationId),
                1733770000000L
        );

        UUID id2 = UUID.randomUUID();
        UUID owner2 = UUID.randomUUID();
        SettlementRecord standaloneNether = new SettlementRecord(
                id2,
                "Basalt Bastion",
                owner2,
                Set.of(),
                Level.NETHER,
                new BlockPos(-16, 70, 32),
                SettlementTier.OUTPOST,
                -40,
                8,
                8,
                56,
                Optional.empty(),
                1733770005000L
        );

        data.put(townWithNation);
        data.put(standaloneNether);
        assertTrue(data.isDirty());
        assertEquals(2, data.size());

        HolderLookup.Provider lookup = RegistryAccess.EMPTY;
        CompoundTag savedTag = data.save(new CompoundTag(), lookup);
        CharterSavedData reloaded = CharterSavedData.load(savedTag, lookup);

        assertEquals(2, reloaded.size());
        SettlementRecord loaded1 = reloaded.getById(id1).orElseThrow();
        SettlementRecord loaded2 = reloaded.getById(id2).orElseThrow();

        assertEquals(townWithNation, loaded1);
        assertEquals(standaloneNether, loaded2);
        assertTrue(loaded1.isAuthorized(owner1));
        assertTrue(loaded1.isAuthorized(memberA));
        assertTrue(loaded1.isAuthorized(memberB));
        assertEquals(Optional.of(nationId), loaded1.parentNationId());
        assertEquals(Optional.empty(), loaded2.parentNationId());

        // Removing marks dirty and deletes cleanly
        CharterSavedData postRemove = new CharterSavedData();
        postRemove.put(townWithNation);
        postRemove.setDirty(false);
        assertTrue(postRemove.remove(id1).isPresent());
        assertTrue(postRemove.isDirty());
        assertEquals(0, postRemove.size());
    }

    @Test
    void handlesMissingOptionalNbtFieldsAndCorruptEntriesWithoutCrashing() {
        CompoundTag root = new CompoundTag();
        ListTag list = new ListTag();

        // Valid minimal record missing parent_nation_id, authorized_players, and created_epoch_millis
        UUID minimalId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        CompoundTag minimal = new CompoundTag();
        minimal.putUUID("settlement_id", minimalId);
        minimal.putString("name", "Oakridge");
        minimal.putUUID("owner_uuid", ownerId);
        minimal.putString("dimension", "minecraft:overworld");
        minimal.putInt("charter_stone_x", 0);
        minimal.putInt("charter_stone_y", 64);
        minimal.putInt("charter_stone_z", 0);
        minimal.putString("tier", "HAMLET");
        minimal.putInt("min_x", -40);
        minimal.putInt("min_z", -40);
        minimal.putInt("max_x", 40);
        minimal.putInt("max_z", 40);
        list.add(minimal);

        // Corrupt entry missing owner_uuid should be skipped with a warning
        CompoundTag corrupt = new CompoundTag();
        corrupt.putUUID("settlement_id", UUID.randomUUID());
        corrupt.putString("name", "Broken");
        list.add(corrupt);

        root.put("settlements", list);

        CharterSavedData loaded = CharterSavedData.load(root, RegistryAccess.EMPTY);
        assertEquals(1, loaded.size());

        SettlementRecord rec = loaded.getById(minimalId).orElseThrow();
        assertEquals("Oakridge", rec.name());
        assertEquals(SettlementTier.HAMLET, rec.tier());
        assertTrue(rec.authorizedPlayers().isEmpty());
        assertEquals(Optional.empty(), rec.parentNationId());
        assertEquals(0L, rec.createdEpochMillis());
    }
}
