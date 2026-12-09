package com.ariesninja.charterwright.block;

import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.registry.CWBlocks;
import com.ariesninja.charterwright.registry.CWCreativeTabs;
import com.ariesninja.charterwright.registry.CWItems;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CharterStoneBlockTest {

    @Test
    void placementFoundsOutpostAndRejectsOverlappingClaim() {
        CharterSavedData data = new CharterSavedData();
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        BlockPos origin = new BlockPos(100, 64, 100);

        CharterStoneBlock.PlacementOutcome first = CharterStoneBlock.handlePlacement(
                data, alice, "Alice", Level.OVERWORLD, origin
        );

        assertTrue(first.founded(), "First Charter Stone placement should found a settlement");
        assertNotNull(first.settlement());
        SettlementRecord record = first.settlement();
        assertEquals("Alice's Outpost", record.name());
        assertEquals(SettlementTier.OUTPOST, record.tier());
        assertEquals(alice, record.ownerUuid());
        assertEquals(origin, record.charterStonePos());
        assertTrue(first.message().contains("Alice's Outpost"));

        // Place a second Charter Stone within overlapping distance (10 blocks away)
        BlockPos nearby = new BlockPos(110, 64, 110);
        CharterStoneBlock.PlacementOutcome overlap = CharterStoneBlock.handlePlacement(
                data, bob, "Bob", Level.OVERWORLD, nearby
        );

        assertFalse(overlap.founded(), "Overlapping Charter Stone placement must be rejected");
        assertTrue(overlap.message().toLowerCase().contains("warning"));
        assertEquals(1, data.size(), "Overlap must not add a conflicting record");
        assertTrue(SettlementManager.findByCharterStone(data, Level.OVERWORLD, nearby).isEmpty());
    }

    @Test
    void statusFormattingIncludesExpectedSettlementMetadata() {
        CharterSavedData data = new CharterSavedData();
        UUID owner = UUID.randomUUID();
        BlockPos origin = new BlockPos(0, 70, 0);

        CharterStoneBlock.PlacementOutcome outcome = CharterStoneBlock.handlePlacement(
                data, owner, "Builder", Level.OVERWORLD, origin
        );
        assertTrue(outcome.founded());
        assertNotNull(outcome.settlement());

        String status = CharterStoneBlock.formatStatusMessage(outcome.settlement());
        assertTrue(status.contains("Builder's Outpost"));
        assertTrue(status.contains("OUTPOST"));
        assertTrue(status.contains(owner.toString()));
        assertTrue(status.contains("Active"));
    }

    @Test
    void breakingCharterStonePreservesSettlementAcrossNbtRoundTrip() {
        CharterSavedData data = new CharterSavedData();
        UUID owner = UUID.randomUUID();
        BlockPos pos = new BlockPos(-64, 65, 32);

        CharterStoneBlock.PlacementOutcome outcome = CharterStoneBlock.handlePlacement(
                data, owner, "Steward", Level.OVERWORLD, pos
        );
        assertTrue(outcome.founded());
        assertNotNull(outcome.settlement());
        UUID settlementId = outcome.settlement().settlementId();

        Optional<String> breakWarning = CharterStoneBlock.handleBreak(data, Level.OVERWORLD, pos);
        assertTrue(breakWarning.isPresent(), "Breaking anchored Charter Stone should emit a persistence warning");
        assertTrue(breakWarning.get().contains("remains registered"));
        assertTrue(data.getById(settlementId).isPresent(), "Settlement record must remain in SavedData after break");

        // Simulate server save + reload round-trip
        CompoundTag savedTag = data.save(new CompoundTag(), RegistryAccess.EMPTY);
        CharterSavedData reloaded = CharterSavedData.load(savedTag, RegistryAccess.EMPTY);

        Optional<SettlementRecord> persisted = reloaded.getById(settlementId);
        assertTrue(persisted.isPresent(), "Settlement record must survive SavedData NBT reload after block break");
        assertEquals("Steward's Outpost", persisted.get().name());
        assertEquals(pos, persisted.get().charterStonePos());
    }

    @Test
    void registryHoldersHaveExpectedResourceLocations() {
        ResourceLocation expectedStoneId = ResourceLocation.fromNamespaceAndPath("charterwright", "charter_stone");
        ResourceLocation expectedTabId = ResourceLocation.fromNamespaceAndPath("charterwright", "charterwright_tab");

        assertEquals(expectedStoneId, CWBlocks.CHARTER_STONE.getId());
        assertEquals(expectedStoneId, CWItems.CHARTER_STONE.getId());
        assertEquals(expectedTabId, CWCreativeTabs.CHARTERWRIGHT_TAB.getId());
    }

    @Test
    void allCharterStoneAssetsExistOnClasspathAndParseAsValidJson() throws Exception {
        List<String> assetPaths = List.of(
                "assets/charterwright/blockstates/charter_stone.json",
                "assets/charterwright/models/block/charter_stone.json",
                "assets/charterwright/models/item/charter_stone.json",
                "assets/charterwright/lang/en_us.json",
                "data/charterwright/loot_table/blocks/charter_stone.json",
                "data/minecraft/tags/block/mineable/pickaxe.json"
        );

        for (String path : assetPaths) {
            try (InputStream stream = getClass().getClassLoader().getResourceAsStream(path)) {
                assertNotNull(stream, "Missing classpath resource: " + path);
                JsonElement parsed = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
                assertTrue(parsed.isJsonObject(), "Expected JSON object in " + path);
            }
        }

        try (InputStream langStream = getClass().getClassLoader().getResourceAsStream("assets/charterwright/lang/en_us.json")) {
            assertNotNull(langStream);
            JsonObject lang = JsonParser.parseReader(new InputStreamReader(langStream, StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals("Charterwright", lang.get("itemGroup.charterwright").getAsString());
            assertEquals("Charter Stone", lang.get("block.charterwright.charter_stone").getAsString());
            assertEquals("Charter Stone", lang.get("item.charterwright.charter_stone").getAsString());
            assertFalse(lang.has("block.charterwright.example_block"));
            assertFalse(lang.has("item.charterwright.example_item"));
        }
    }
}
