package com.ariesninja.charterwright;

import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.command.ArchitectCommands;
import com.ariesninja.charterwright.entity.LeaderGender;
import com.ariesninja.charterwright.entity.LeaderRank;
import com.ariesninja.charterwright.entity.SettlementLeaderEntity;
import com.ariesninja.charterwright.entity.SettlementLeaderManager;
import com.ariesninja.charterwright.network.CivicGuiActionPayload;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload;
import com.ariesninja.charterwright.registry.CWEntities;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.LeaderRecord;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.suggestion.Suggestions;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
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
 * Verifies Settlement Leader rank-specific outfits (all 20 skins + regalia base),
 * 10 nobility ranks, NBT & SavedData persistence, immediate title/promotion updates
 * with gold pulse hooks, and GUI/command integration.
 */
class Milestone150LeaderRegaliaTest {

    private static HolderLookup.Provider registryProvider;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registryProvider = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    @Test
    void allTwentyRankOutfitTexturesAndRegaliaBaseExistAsValidRgbaPngs() throws Exception {
        assertEquals(10, LeaderRank.values().length, "Expected 10 nobility ranks");

        for (LeaderRank rank : LeaderRank.values()) {
            for (LeaderGender gender : LeaderGender.values()) {
                ResourceLocation loc = rank.textureLocation(gender);
                String cp = "assets/" + loc.getNamespace() + "/" + loc.getPath();
                try (InputStream is = getClass().getClassLoader().getResourceAsStream(cp)) {
                    assertNotNull(is, "Missing outfit texture: " + cp);
                    BufferedImage img = ImageIO.read(is);
                    assertNotNull(img, "Unreadable PNG: " + cp);
                    assertEquals(64, img.getWidth(), "Unexpected width for " + cp);
                    assertEquals(64, img.getHeight(), "Unexpected height for " + cp);
                    assertTrue(img.getColorModel().hasAlpha(), "Expected RGBA for " + cp);
                    assertEquals(0, (img.getRGB(0, 0) >>> 24) & 0xFF, "Expected transparent corner for " + cp);
                }
            }
        }

        try (InputStream is = getClass().getClassLoader()
                .getResourceAsStream("assets/charterwright/textures/entity/leader/regalia_base.png")) {
            assertNotNull(is, "Missing regalia_base.png");
            BufferedImage reg = ImageIO.read(is);
            assertNotNull(reg);
            assertEquals(16, reg.getWidth());
            assertEquals(16, reg.getHeight());
            assertTrue(reg.getColorModel().hasAlpha());
        }
    }

    @Test
    void nobilityRanksParseMaleFemaleAndEarlAndMapCrownMantleStyles() {
        assertEquals(LeaderRank.LORD, LeaderRank.fromString("lady"));
        assertEquals(LeaderGender.FEMALE, LeaderRank.inferGenderFromToken("Lady"));
        assertEquals(LeaderRank.KNIGHT, LeaderRank.fromString("dame"));
        assertEquals(LeaderGender.FEMALE, LeaderRank.inferGenderFromToken("dame"));
        assertEquals(LeaderRank.COUNT, LeaderRank.fromString("earl"));
        assertEquals(LeaderRank.COUNT, LeaderRank.fromString("countess"));
        assertEquals(LeaderRank.MARQUESS, LeaderRank.fromString("marchioness"));
        assertEquals(LeaderRank.KING, LeaderRank.fromString("queen"));
        assertEquals(LeaderRank.EMPEROR, LeaderRank.fromString("empress"));
        assertEquals(LeaderGender.FEMALE, LeaderRank.inferGenderFromToken("Empress"));
        assertEquals(LeaderGender.MALE, LeaderRank.inferGenderFromToken("Emperor"));

        assertEquals(LeaderRank.CrownStyle.VELVET_CAP, LeaderRank.LORD.crownStyle());
        assertEquals(LeaderRank.HeldRegalia.CEREMONIAL_SWORD, LeaderRank.KNIGHT.heldRegalia());
        assertEquals(LeaderRank.CrownStyle.SOVEREIGN_CROWN, LeaderRank.KING.crownStyle());
        assertEquals(LeaderRank.HeldRegalia.SCEPTER, LeaderRank.KING.heldRegalia());
        assertEquals(LeaderRank.CrownStyle.IMPERIAL_ARCHED_CROWN, LeaderRank.EMPEROR.crownStyle());
        assertEquals(LeaderRank.HeldRegalia.IMPERIAL_STAFF, LeaderRank.EMPEROR.heldRegalia());

        assertEquals(LeaderRank.LORD, LeaderRank.defaultForTier(SettlementTier.OUTPOST));
        assertEquals(LeaderRank.BARON, LeaderRank.defaultForTier(SettlementTier.HAMLET));
        assertEquals(LeaderRank.COUNT, LeaderRank.defaultForTier(SettlementTier.VILLAGE));
        assertEquals(LeaderRank.DUKE, LeaderRank.defaultForTier(SettlementTier.TOWN));
    }

    @Test
    void leaderManagerPromotesOnTierUpgradeSupportsManualTitleWithPulseAndDespawnsCleanly() {
        CharterZoneSavedData zoneData = new CharterZoneSavedData();
        FakeLeaderWorld world = new FakeLeaderWorld();
        UUID settlementId = UUID.randomUUID();
        BlockPos stonePos = new BlockPos(12, 64, -8);

        // Found Outpost -> spawns 1 Lord
        LeaderRecord initial = SettlementLeaderManager.syncLeader(
                world, zoneData, settlementId, Level.OVERWORLD, stonePos, SettlementTier.OUTPOST, false);
        assertEquals(LeaderRank.LORD, initial.rank());
        assertEquals(1, world.aliveCount());
        assertEquals(0, world.pulseCount);

        // Reload + re-sync produces zero duplicates
        CompoundTag savedTag = zoneData.save(new CompoundTag(), registryProvider);
        CharterZoneSavedData reloaded = CharterZoneSavedData.load(savedTag, registryProvider);
        SettlementLeaderManager.syncLeader(
                world, reloaded, settlementId, Level.OVERWORLD, stonePos, SettlementTier.OUTPOST, true);
        assertEquals(1, world.aliveCount());
        assertEquals(0, world.pulseCount);

        // Promote tier -> immediate Baron outfit/crown update + gold pulse
        LeaderRecord promoted = SettlementLeaderManager.syncLeader(
                world, reloaded, settlementId, Level.OVERWORLD, stonePos, SettlementTier.HAMLET, true);
        assertEquals(LeaderRank.BARON, promoted.rank());
        assertEquals(1, world.pulseCount);
        assertEquals(LeaderRank.BARON, world.leaders.get(promoted.leaderEntityUuid()).rank);

        // Explicit title update (/charterwright title empress or GUI) -> Empress + pulse + custom lock
        LeaderRecord crowned = SettlementLeaderManager.setTitle(
                world, reloaded, settlementId, Level.OVERWORLD, stonePos, LeaderRank.EMPEROR, LeaderGender.FEMALE);
        assertEquals(LeaderRank.EMPEROR, crowned.rank());
        assertEquals(LeaderGender.FEMALE, crowned.gender());
        assertTrue(crowned.formattedTitleName().startsWith("Empress "));
        assertEquals(2, world.pulseCount);
        assertEquals(LeaderRank.EMPEROR, world.leaders.get(crowned.leaderEntityUuid()).rank);
        assertEquals(LeaderGender.FEMALE, world.leaders.get(crowned.leaderEntityUuid()).gender);

        // Town tier sync does NOT downgrade custom Empress title
        LeaderRecord afterTownSync = SettlementLeaderManager.syncLeader(
                world, reloaded, settlementId, Level.OVERWORLD, stonePos, SettlementTier.TOWN, true);
        assertEquals(LeaderRank.EMPEROR, afterTownSync.rank());
        assertEquals(2, world.pulseCount);

        // LeaderNpcData NBT round-trip check
        SettlementLeaderEntity.LeaderNpcData npcData = new SettlementLeaderEntity.LeaderNpcData();
        npcData.setRank(LeaderRank.KING);
        npcData.setGender(LeaderGender.FEMALE);
        npcData.setBaseName("Isolde");
        npcData.setCustomRankLocked(true);
        CompoundTag npcTag = new CompoundTag();
        npcData.writeToNbt(npcTag);
        SettlementLeaderEntity.LeaderNpcData npcReloaded = new SettlementLeaderEntity.LeaderNpcData();
        npcReloaded.readFromNbt(npcTag);
        assertEquals(LeaderRank.KING, npcReloaded.getRank());
        assertEquals(LeaderGender.FEMALE, npcReloaded.getGender());
        assertEquals("Queen Isolde", npcReloaded.formattedDisplayName());

        // Charter Stone destruction despawns leader cleanly
        assertTrue(SettlementLeaderManager.despawnLeader(world, reloaded, settlementId));
        assertEquals(0, world.aliveCount());
    }

    @Test
    void commandTitleRegistryAndPayloadsRoundTripCleanly() throws Exception {
        assertNotNull(CWEntities.SETTLEMENT_LEADER);

        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        ArchitectCommands.register(dispatcher);
        CommandSourceStack opStack = new CommandSourceStack(
                CommandSource.NULL, Vec3.ZERO, Vec2.ZERO, null, 2,
                "TestOp", Component.literal("TestOp"), null, null
        );

        ParseResults<CommandSourceStack> parse1 = dispatcher.parse("charterwright title empress", opStack);
        assertTrue(parse1.getExceptions().isEmpty(), "Expected /charterwright title empress to parse");
        ParseResults<CommandSourceStack> parse2 = dispatcher.parse("charterwright title duke female", opStack);
        assertTrue(parse2.getExceptions().isEmpty(), "Expected /charterwright title duke female to parse");

        Suggestions suggestions = dispatcher.getCompletionSuggestions(
                dispatcher.parse("charterwright title ", opStack)).get();
        List<String> rankHints = suggestions.getList().stream().map(s -> s.getText()).toList();
        assertTrue(rankHints.contains("lord"));
        assertTrue(rankHints.contains("earl"));
        assertTrue(rankHints.contains("queen"));
        assertTrue(rankHints.contains("empress"));

        // Payload round-trip with LeaderRank & LeaderGender + SET_LEADER_TITLE
        UUID zId = UUID.randomUUID();
        SyncCivicGuiStatePayload.ZoneSummary summary = new SyncCivicGuiStatePayload.ZoneSummary(
                zId, "Royal Citadelle", SettlementTier.TOWN, true, false,
                BlockPos.ZERO, new BlockPos(1, 0, 0), BlockPos.ZERO,
                new BoundingBox(-72, -72, -72, 71, 71, 71),
                List.of(), LeaderRank.EMPEROR, LeaderGender.FEMALE
        );
        SyncCivicGuiStatePayload payload = new SyncCivicGuiStatePayload(
                5.0D, 30.0D, 0, 1, 32,
                com.ariesninja.charterwright.engine.ServerHealthMonitor.ServerLoadLevel.LOW,
                40.0D, 250_000, List.of(summary), null
        );
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        SyncCivicGuiStatePayload.STREAM_CODEC.encode(buf, payload);
        SyncCivicGuiStatePayload decoded = SyncCivicGuiStatePayload.STREAM_CODEC.decode(buf);
        assertEquals(LeaderRank.EMPEROR, decoded.zones().getFirst().leaderRank());
        assertEquals(LeaderGender.FEMALE, decoded.zones().getFirst().leaderGender());

        CivicGuiActionPayload titleAction = new CivicGuiActionPayload(
                CivicGuiActionPayload.Action.SET_LEADER_TITLE, BlockPos.ZERO, zId, "QUEEN:FEMALE", true);
        FriendlyByteBuf actionBuf = new FriendlyByteBuf(Unpooled.buffer());
        CivicGuiActionPayload.STREAM_CODEC.encode(actionBuf, titleAction);
        CivicGuiActionPayload decodedAction = CivicGuiActionPayload.STREAM_CODEC.decode(actionBuf);
        assertEquals(CivicGuiActionPayload.Action.SET_LEADER_TITLE, decodedAction.action());
        assertEquals("QUEEN:FEMALE", decodedAction.value());

        try (InputStream is = getClass().getClassLoader().getResourceAsStream("assets/charterwright/lang/en_us.json")) {
            assertNotNull(is);
            JsonObject lang = JsonParser.parseReader(new InputStreamReader(is, StandardCharsets.UTF_8)).getAsJsonObject();
            assertTrue(lang.has("entity.charterwright.settlement_leader"));
        }
    }

    private static final class FakeLeaderWorld implements SettlementLeaderManager.LeaderWorld {
        static final class SimLeader {
            LeaderRank rank;
            LeaderGender gender;
            String baseName;
            boolean alive = true;

            SimLeader(LeaderRank rank, LeaderGender gender, String baseName) {
                this.rank = rank;
                this.gender = gender;
                this.baseName = baseName;
            }
        }

        final Map<UUID, SimLeader> leaders = new LinkedHashMap<>();
        int pulseCount = 0;

        int aliveCount() {
            return (int) leaders.values().stream().filter(l -> l.alive).count();
        }

        @Override
        public boolean isLoaded(BlockPos pos) {
            return true;
        }

        @Override
        public boolean isLeaderAlive(UUID leaderUuid) {
            SimLeader sim = leaders.get(leaderUuid);
            return sim != null && sim.alive;
        }

        @Override
        public Optional<UUID> spawnLeader(
                UUID settlementId, BlockPos anchorPos, LeaderRank rank, LeaderGender gender,
                String baseName, boolean customRankLocked
        ) {
            UUID id = UUID.randomUUID();
            leaders.put(id, new SimLeader(rank, gender, baseName));
            return Optional.of(id);
        }

        @Override
        public void updateLeaderAppearance(
                UUID leaderUuid, LeaderRank rank, LeaderGender gender, String baseName,
                boolean customRankLocked, boolean emitGoldPulse
        ) {
            SimLeader sim = leaders.get(leaderUuid);
            if (sim != null && sim.alive) {
                sim.rank = rank;
                sim.gender = gender;
                sim.baseName = baseName;
                if (emitGoldPulse) {
                    pulseCount++;
                }
            }
        }

        @Override
        public void despawnLeader(UUID leaderUuid) {
            SimLeader sim = leaders.get(leaderUuid);
            if (sim != null) {
                sim.alive = false;
            }
        }
    }
}
