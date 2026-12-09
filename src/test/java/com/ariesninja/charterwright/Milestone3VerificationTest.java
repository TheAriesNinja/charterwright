package com.ariesninja.charterwright;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.FoundationMode;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.command.ArchitectCommands;
import com.ariesninja.charterwright.engine.ActiveReservationTracker;
import com.ariesninja.charterwright.engine.BuildQueueManager;
import com.ariesninja.charterwright.engine.JobSnapshot;
import com.ariesninja.charterwright.engine.JobType;
import com.ariesninja.charterwright.engine.PlacementSorter;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class Milestone3VerificationTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    @AfterEach
    void resetState() {
        BuildQueueManager.clearQueue();
        ActiveReservationTracker.clearAll();
        TemplateRegistry.registerDefaults();
    }

    @Test
    void independentConstructionSucceedsInUnclaimedWildernessWithEmptySettlementId() {
        CharterSavedData data = new CharterSavedData();
        UUID founder = UUID.randomUUID();
        UUID randomBuilder = UUID.randomUUID();

        // Settlement far away at (1000, 64, 1000)
        SettlementManager.OperationResult founded = SettlementManager.foundSettlement(
                data, "Distant Outpost", founder, Level.OVERWORLD, new BlockPos(1000, 64, 1000));
        assertTrue(founded.success());

        FakeWorld world = new FakeWorld();
        BlueprintDefinition bp = boxBlueprint("wild_hut", 3, 1, 3);
        BlockPos wildernessOrigin = new BlockPos(0, 64, 0);

        StructuralSanitizer.SanitizationResult playerResult = StructuralSanitizer.sanitize(
                world, wildernessOrigin, bp, TerrainPolicy.STRICT_AIR_ONLY, randomBuilder, data);
        assertTrue(playerResult.valid(), () -> "Expected valid wilderness build: " + playerResult.reason());
        assertEquals(Optional.empty(), playerResult.settlementId());

        // Null requester in unclaimed wilderness is also unrestricted
        StructuralSanitizer.SanitizationResult systemResult = StructuralSanitizer.sanitize(
                world, wildernessOrigin, bp, TerrainPolicy.STRICT_AIR_ONLY, null, data);
        assertTrue(systemResult.valid());
        assertEquals(Optional.empty(), systemResult.settlementId());

        PlacementSorter.SortedPasses passes = PlacementSorter.partition(playerResult.safeBlocks());
        JobSnapshot snapshot = new JobSnapshot(
                UUID.randomUUID(),
                randomBuilder,
                playerResult.settlementId(),
                bp.id(),
                Level.OVERWORLD,
                wildernessOrigin,
                playerResult.boundingBox(),
                JobType.BUILD,
                playerResult.clearablePositions(),
                passes.primaryPass(),
                passes.secondaryPass()
        );
        BuildQueueManager.ActiveBuildJob job = BuildQueueManager.enqueue(snapshot);
        assertEquals(Optional.empty(), job.snapshot().settlementId());
        assertEquals(1, ActiveReservationTracker.count());
    }

    @Test
    void unauthorizedPlayerBlockedWhileOwnerAndMembersSucceedAndStraddlingRejected() {
        CharterSavedData data = new CharterSavedData();
        UUID ownerUuid = UUID.randomUUID();
        UUID memberUuid = UUID.randomUUID();
        UUID outsiderUuid = UUID.randomUUID();

        // Settlement A at (0, 64, 0) -> OUTPOST bounds X[-24..24], Z[-24..24]
        SettlementManager.OperationResult foundedA = SettlementManager.foundSettlement(
                data, "Havenstead", ownerUuid, Level.OVERWORLD, new BlockPos(0, 64, 0));
        assertTrue(foundedA.success());
        SettlementRecord settlementA = foundedA.settlement();
        assertNotNull(settlementA);

        FakeWorld world = new FakeWorld();
        BlueprintDefinition bp = boxBlueprint("protected_cottage", 3, 1, 3);
        BlockPos insideOrigin = new BlockPos(4, 64, 4);

        // 1. Unauthorized outsider rejected with clear settlement name; 0 reservations & 0 world writes
        StructuralSanitizer.SanitizationResult outsiderRes = StructuralSanitizer.sanitize(
                world, insideOrigin, bp, TerrainPolicy.STRICT_AIR_ONLY, outsiderUuid, data);
        assertFalse(outsiderRes.valid());
        assertTrue(outsiderRes.reason().contains("Havenstead"),
                () -> "Expected rejection naming 'Havenstead', got: " + outsiderRes.reason());
        assertEquals(0, ActiveReservationTracker.count());
        assertEquals(0, world.writeCount);

        // 2. Null requester rejected by territory-enforcing overload, whereas 4-arg legacy overload acts as admin bypass
        StructuralSanitizer.SanitizationResult nullRequesterRes = StructuralSanitizer.sanitize(
                world, insideOrigin, bp, TerrainPolicy.STRICT_AIR_ONLY, null, data);
        assertFalse(nullRequesterRes.valid());
        assertTrue(nullRequesterRes.reason().contains("Havenstead"));

        StructuralSanitizer.SanitizationResult adminBypass = StructuralSanitizer.sanitize(
                world, insideOrigin, bp, TerrainPolicy.STRICT_AIR_ONLY);
        assertTrue(adminBypass.valid());
        assertEquals(Optional.empty(), adminBypass.settlementId());

        // Still enforces protected blocks on admin bypass
        world.setBlock(insideOrigin, Blocks.CHEST.defaultBlockState());
        assertFalse(StructuralSanitizer.sanitize(world, insideOrigin, bp, TerrainPolicy.TERRAIN_REPLACEMENT).valid());
        world.blocks.remove(insideOrigin);

        // 3. Owner succeeds with settlementId populated and attaches cleanly to JobSnapshot
        StructuralSanitizer.SanitizationResult ownerRes = StructuralSanitizer.sanitize(
                world, insideOrigin, bp, TerrainPolicy.STRICT_AIR_ONLY, ownerUuid, data);
        assertTrue(ownerRes.valid(), () -> "Owner build should pass: " + ownerRes.reason());
        assertEquals(Optional.of(settlementA.settlementId()), ownerRes.settlementId());

        PlacementSorter.SortedPasses passes = PlacementSorter.partition(ownerRes.safeBlocks());
        JobSnapshot ownerJob = new JobSnapshot(
                UUID.randomUUID(),
                ownerUuid,
                ownerRes.settlementId(),
                bp.id(),
                Level.OVERWORLD,
                insideOrigin,
                ownerRes.boundingBox(),
                JobType.BUILD,
                ownerRes.clearablePositions(),
                passes.primaryPass(),
                passes.secondaryPass()
        );
        BuildQueueManager.enqueue(ownerJob);
        assertEquals(Optional.of(settlementA.settlementId()), ownerJob.settlementId());
        BuildQueueManager.clearQueue();

        // 4. Authorized member also succeeds
        assertTrue(SettlementManager.addAuthorizedPlayer(data, settlementA.settlementId(), memberUuid).success());
        StructuralSanitizer.SanitizationResult memberRes = StructuralSanitizer.sanitize(
                world, insideOrigin, bp, TerrainPolicy.STRICT_AIR_ONLY, memberUuid, data);
        assertTrue(memberRes.valid(), () -> "Authorized member build should pass: " + memberRes.reason());
        assertEquals(Optional.of(settlementA.settlementId()), memberRes.settlementId());

        // 5. Settlement B adjacent at (50, 64, 0) -> OUTPOST bounds X[26..74]; straddling blueprint [24..26] rejected even for shared owner
        SettlementManager.OperationResult foundedB = SettlementManager.foundSettlement(
                data, "Eastmarch", ownerUuid, Level.OVERWORLD, new BlockPos(50, 64, 0));
        assertTrue(foundedB.success());
        BlockPos straddleOrigin = new BlockPos(24, 64, 0); // Footprint X[24..26] overlaps both A([-24..24]) and B([26..74])
        StructuralSanitizer.SanitizationResult straddleRes = StructuralSanitizer.sanitize(
                world, straddleOrigin, bp, TerrainPolicy.STRICT_AIR_ONLY, ownerUuid, data);
        assertFalse(straddleRes.valid());
        assertTrue(straddleRes.reason().contains("straddles multiple settlements"),
                () -> "Expected straddle rejection, got: " + straddleRes.reason());
        assertTrue(straddleRes.reason().contains("Havenstead"));
        assertTrue(straddleRes.reason().contains("Eastmarch"));
    }

    @Test
    void settlementSubcommandsRegisterAndUpgradeAndAbandonWorkEndToEnd() throws Exception {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        ArchitectCommands.register(dispatcher);

        CapturingSource sink = new CapturingSource();
        CommandSourceStack opStack = createStack(sink, 2);
        CommandSourceStack nonOpStack = createStack(new CapturingSource(), 0);

        assertTrue(dispatcher.getRoot().getChild("charterwright").canUse(opStack));
        assertFalse(dispatcher.getRoot().getChild("charterwright").canUse(nonOpStack));
        assertNotNull(dispatcher.getRoot().getChild("charterwright").getChild("settlement"));

        List<String> expectedCmds = List.of(
                "charterwright settlement info",
                "charterwright settlement list",
                "charterwright settlement upgrade",
                "charterwright settlement abandon",
                "charterwright settlement abandon confirm"
        );
        for (String cmd : expectedCmds) {
            ParseResults<CommandSourceStack> parsed = dispatcher.parse(cmd, opStack);
            assertTrue(parsed.getExceptions().isEmpty(), "Failed parsing command: " + cmd);
            assertNotNull(parsed.getContext().getCommand(), "Missing executor for command: " + cmd);
        }

        // Calling abandon without confirm instructs user to type /charterwright settlement abandon confirm
        assertEquals(0, dispatcher.execute("charterwright settlement abandon", opStack));
        assertTrue(sink.failureMessages.getLast().contains("/charterwright settlement abandon confirm"));

        // Exercise stateful settlement command handlers end-to-end
        CharterSavedData data = new CharterSavedData();
        UUID ownerUuid = UUID.randomUUID();
        UUID memberUuid = UUID.randomUUID();
        UUID strangerUuid = UUID.randomUUID();
        BlockPos stonePos = new BlockPos(0, 64, 0);

        SettlementRecord founded = SettlementManager.foundSettlement(
                data, "Oakridge", ownerUuid, Level.OVERWORLD, stonePos).settlement();
        assertNotNull(founded);
        SettlementManager.addAuthorizedPlayer(data, founded.settlementId(), memberUuid);

        // info
        sink.clear();
        assertEquals(1, ArchitectCommands.executeSettlementInfo(opStack, data, Level.OVERWORLD, stonePos));
        String infoMsg = sink.successMessages.getLast();
        assertTrue(infoMsg.contains("Oakridge"));
        assertTrue(infoMsg.contains(founded.settlementId().toString()));
        assertTrue(infoMsg.contains("Outpost"));
        assertTrue(infoMsg.contains(ownerUuid.toString()));
        assertTrue(infoMsg.contains("Members: 1"));
        assertTrue(infoMsg.contains("0, 64, 0"));
        assertTrue(infoMsg.contains("X[-24..24], Z[-24..24]"));

        // list
        sink.clear();
        assertEquals(1, ArchitectCommands.executeSettlementList(opStack, data));
        assertTrue(sink.successMessages.stream().anyMatch(msg ->
                msg.contains("Oakridge")
                        && msg.contains("Outpost")
                        && msg.contains("minecraft:overworld")
                        && msg.contains("X[-24..24], Z[-24..24]")));

        // upgrade rejects non-owner, then owner promotes OUTPOST -> HAMLET
        sink.clear();
        assertEquals(0, ArchitectCommands.executeSettlementUpgrade(opStack, data, Level.OVERWORLD, stonePos, strangerUuid));
        assertEquals(SettlementTier.OUTPOST, data.getById(founded.settlementId()).orElseThrow().tier());

        assertEquals(1, ArchitectCommands.executeSettlementUpgrade(opStack, data, Level.OVERWORLD, stonePos, ownerUuid));
        SettlementRecord upgraded = data.getById(founded.settlementId()).orElseThrow();
        assertEquals(SettlementTier.HAMLET, upgraded.tier());
        assertEquals(-40, upgraded.minX());
        assertEquals(40, upgraded.maxX());
        assertTrue(sink.successMessages.getLast().contains("Hamlet"));
        assertTrue(sink.successMessages.getLast().contains("X[-40..40], Z[-40..40]"));

        // Found another settlement close enough to block promotion to VILLAGE (neighbor at x=70 has minX=46: outside HAMLET [-40..40], inside VILLAGE [-56..56])
        assertTrue(SettlementManager.foundSettlement(
                data, "Riverton", strangerUuid, Level.OVERWORLD, new BlockPos(70, 64, 0)).success());
        sink.clear();
        assertEquals(0, ArchitectCommands.executeSettlementUpgrade(opStack, data, Level.OVERWORLD, stonePos, ownerUuid));
        assertTrue(sink.failureMessages.getLast().contains("Riverton"));
        assertEquals(SettlementTier.HAMLET, data.getById(founded.settlementId()).orElseThrow().tier());

        // abandon requires confirm=true and owner match
        sink.clear();
        assertEquals(0, ArchitectCommands.executeSettlementAbandon(opStack, data, Level.OVERWORLD, stonePos, ownerUuid, false));
        assertTrue(data.getById(founded.settlementId()).isPresent());
        assertTrue(sink.failureMessages.getLast().contains("/charterwright settlement abandon confirm"));

        assertEquals(0, ArchitectCommands.executeSettlementAbandon(opStack, data, Level.OVERWORLD, stonePos, strangerUuid, true));
        assertTrue(data.getById(founded.settlementId()).isPresent());

        assertEquals(1, ArchitectCommands.executeSettlementAbandon(opStack, data, Level.OVERWORLD, stonePos, ownerUuid, true));
        assertTrue(data.getById(founded.settlementId()).isEmpty());

        // Now site is unclaimed again and outsider can build freely with empty settlementId
        FakeWorld world = new FakeWorld();
        StructuralSanitizer.SanitizationResult postAbandon = StructuralSanitizer.sanitize(
                world, stonePos, boxBlueprint("post_abandon", 3, 1, 3), TerrainPolicy.STRICT_AIR_ONLY, strangerUuid, data);
        assertTrue(postAbandon.valid());
        assertEquals(Optional.empty(), postAbandon.settlementId());
    }

    private static BlueprintDefinition boxBlueprint(String path, int sizeX, int sizeY, int sizeZ) {
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        for (int x = 0; x < sizeX; x++) {
            for (int y = 0; y < sizeY; y++) {
                for (int z = 0; z < sizeZ; z++) {
                    blocks.put(new BlockPos(x, y, z), Blocks.COBBLESTONE.defaultBlockState());
                }
            }
        }
        return new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("charterwright", path),
                path,
                "test",
                new Vec3i(sizeX, sizeY, sizeZ),
                BlockPos.ZERO,
                Direction.NORTH,
                TerrainPolicy.STRICT_AIR_ONLY,
                FoundationMode.NONE,
                blocks,
                Map.of()
        );
    }

    private static CommandSourceStack createStack(CapturingSource sink, int permissionLevel) {
        return new CommandSourceStack(
                sink,
                Vec3.ZERO,
                Vec2.ZERO,
                null,
                permissionLevel,
                "TestRunner",
                Component.literal("TestRunner"),
                null,
                null
        );
    }

    private static final class CapturingSource implements CommandSource {
        final List<String> successMessages = new ArrayList<>();
        final List<String> failureMessages = new ArrayList<>();

        void clear() {
            successMessages.clear();
            failureMessages.clear();
        }

        @Override
        public void sendSystemMessage(Component component) {
            String msg = component.getString();
            if (msg.startsWith("No settlement")
                    || msg.startsWith("Only the ")
                    || msg.startsWith("To permanently ")
                    || msg.startsWith("Cannot ")
                    || msg.startsWith("Unknown ")) {
                failureMessages.add(msg);
            } else {
                successMessages.add(msg);
            }
        }

        @Override
        public boolean acceptsSuccess() {
            return true;
        }

        @Override
        public boolean acceptsFailure() {
            return true;
        }

        @Override
        public boolean shouldInformAdmins() {
            return false;
        }
    }

    private static final class FakeWorld implements StructuralSanitizer.WorldView {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();
        int writeCount = 0;

        void setBlock(BlockPos pos, BlockState state) {
            blocks.put(pos.immutable(), state);
        }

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
        public boolean isInWorldBounds(BlockPos pos) {
            return pos.getY() >= getMinBuildHeight() && pos.getY() < getMaxBuildHeight();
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
        public BlockState getBlockState(BlockPos pos) {
            return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState());
        }

        @Override
        public boolean hasBlockEntity(BlockPos pos) {
            return getBlockState(pos).hasBlockEntity();
        }
    }
}
