package com.ariesninja.charterwright.command;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.FoundationMode;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.engine.ActiveReservationTracker;
import com.ariesninja.charterwright.engine.BuildQueueManager;
import com.ariesninja.charterwright.engine.JobSnapshot;
import com.ariesninja.charterwright.engine.JobType;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchitectCommandsTest {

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
    void registersAllFiveSubcommandsWithPermissionLevel2AndArgumentParsing() {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        ArchitectCommands.register(dispatcher);

        CapturingSource opSource = new CapturingSource();
        CommandSourceStack opStack = createStack(opSource, 2);
        CommandSourceStack nonOpStack = createStack(new CapturingSource(), 0);

        assertTrue(dispatcher.getRoot().getChild("charterwright").canUse(opStack));
        assertFalse(dispatcher.getRoot().getChild("charterwright").canUse(nonOpStack));

        for (String sub : List.of("status", "list", "clear", "validate", "build")) {
            assertNotNull(dispatcher.getRoot().getChild("charterwright").getChild(sub),
                    "Missing subcommand: " + sub);
        }

        // Verify 1-arg, 2-arg, and 3-arg forms parse cleanly for both bare and namespaced IDs
        List<String> validForms = List.of(
                "charterwright validate watchpost_starter",
                "charterwright validate charterwright:watchpost_starter",
                "charterwright validate watchpost_starter east",
                "charterwright validate charterwright:watchpost_starter south left_right",
                "charterwright build watchpost_starter",
                "charterwright build charterwright:watchpost_starter west",
                "charterwright build watchpost_starter north front_back"
        );
        for (String cmd : validForms) {
            ParseResults<CommandSourceStack> parsed = dispatcher.parse(cmd, opStack);
            assertTrue(parsed.getExceptions().isEmpty(), "Failed parsing command: " + cmd);
            assertNotNull(parsed.getContext().getCommand(), "No executable command node for: " + cmd);
        }
    }

    @Test
    void providesTabCompletionForTemplatesFacingAndMirror() throws Exception {
        TemplateRegistry.register(new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("custom", "windmill"),
                "Windmill",
                "agriculture",
                new Vec3i(5, 8, 5),
                BlockPos.ZERO,
                Direction.NORTH,
                TerrainPolicy.SURFACE_CLEARING,
                FoundationMode.FULL_FOOTPRINT,
                Map.of(BlockPos.ZERO, Blocks.OAK_PLANKS.defaultBlockState()),
                Map.of()
        ));

        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        ArchitectCommands.register(dispatcher);
        CommandSourceStack opStack = createStack(new CapturingSource(), 2);

        // Template suggestions include bare path and full ResourceLocation
        Suggestions tplSuggestions = dispatcher.getCompletionSuggestions(
                dispatcher.parse("charterwright build ", opStack)).get();
        List<String> tplTexts = tplSuggestions.getList().stream().map(Suggestion::getText).toList();
        assertTrue(tplTexts.contains("watchpost_starter"));
        assertTrue(tplTexts.contains("charterwright:watchpost_starter"));
        assertTrue(tplTexts.contains("custom:windmill"));

        // Facing suggestions
        Suggestions facingSuggestions = dispatcher.getCompletionSuggestions(
                dispatcher.parse("charterwright validate watchpost_starter ", opStack)).get();
        List<String> facingTexts = facingSuggestions.getList().stream().map(Suggestion::getText).toList();
        assertEquals(List.of("east", "north", "south", "west"), facingTexts);

        // Mirror suggestions
        Suggestions mirrorSuggestions = dispatcher.getCompletionSuggestions(
                dispatcher.parse("charterwright build watchpost_starter east ", opStack)).get();
        List<String> mirrorTexts = mirrorSuggestions.getList().stream().map(Suggestion::getText).toList();
        assertEquals(List.of("front_back", "left_right", "none"), mirrorTexts);
    }

    @Test
    void executesStatusListAndClearSubcommandsCleanly() throws Exception {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        ArchitectCommands.register(dispatcher);
        CapturingSource out = new CapturingSource();
        CommandSourceStack opStack = createStack(out, 2);

        // Enqueue a job so active job + reservation counts are non-zero
        JobSnapshot job = new JobSnapshot(
                UUID.randomUUID(),
                UUID.randomUUID(),
                Optional.empty(),
                ResourceLocation.fromNamespaceAndPath("charterwright", "watchpost_starter"),
                Level.OVERWORLD,
                new BlockPos(0, 64, 0),
                new BoundingBox(0, 64, 0, 2, 66, 2),
                JobType.BUILD,
                List.of(),
                List.of(new TemplateRegistry.PlacedBlock(BlockPos.ZERO, Blocks.COBBLESTONE.defaultBlockState())),
                List.of()
        );
        BuildQueueManager.enqueue(job);

        assertEquals(1, dispatcher.execute("charterwright status", opStack));
        String statusMsg = out.successMessages.getLast();
        assertTrue(statusMsg.contains("Templates: " + TemplateRegistry.all().size()));
        assertTrue(statusMsg.contains("Queued Jobs: 1"));
        assertTrue(statusMsg.contains("Active Reservations: 1"));
        assertTrue(statusMsg.contains("Blocks/Tick: " + BuildQueueManager.getBlocksPerTick()));

        int listResult = dispatcher.execute("charterwright list", opStack);
        assertEquals(TemplateRegistry.all().size(), listResult);
        assertTrue(out.successMessages.stream().anyMatch(m ->
                m.contains("charterwright:watchpost_starter")
                        && m.contains("Starter Watchpost")
                        && m.contains("category=outpost")
                        && m.contains("size=3x5x3")));

        assertEquals(1, dispatcher.execute("charterwright clear", opStack));
        assertEquals(0, BuildQueueManager.pendingJobCount());
        assertEquals(0, ActiveReservationTracker.count());
        assertTrue(out.successMessages.getLast().contains("Cleared 1 queued/active job(s) and 1 active reservation(s)"));
    }

    @Test
    void resolvesDefaultFacingMirrorAndHandlesInvalidArgumentsWithoutMutatingReservations() throws Exception {
        // Opposite horizontal look directions; NORTH fallback for console/vertical
        assertEquals(Direction.SOUTH, ArchitectCommands.resolveDefaultFacingFromLook(Direction.NORTH));
        assertEquals(Direction.NORTH, ArchitectCommands.resolveDefaultFacingFromLook(Direction.SOUTH));
        assertEquals(Direction.WEST, ArchitectCommands.resolveDefaultFacingFromLook(Direction.EAST));
        assertEquals(Direction.EAST, ArchitectCommands.resolveDefaultFacingFromLook(Direction.WEST));
        assertEquals(Direction.NORTH, ArchitectCommands.resolveDefaultFacingFromLook(null));
        assertEquals(Direction.NORTH, ArchitectCommands.resolveDefaultFacingFromLook(Direction.UP));

        // Omitting facing/mirror uses defaultFacing + Mirror.NONE
        Map<BlockPos, net.minecraft.world.level.block.state.BlockState> blocks = new LinkedHashMap<>();
        blocks.put(BlockPos.ZERO, Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH));
        TemplateRegistry.register(new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("charterwright", "stair_sample"),
                "Stair Sample",
                "test",
                new Vec3i(1, 1, 1),
                BlockPos.ZERO,
                Direction.NORTH,
                TerrainPolicy.STRICT_AIR_ONLY,
                FoundationMode.NONE,
                blocks,
                Map.of()
        ));

        // Player looking NORTH -> default facing SOUTH, mirror NONE
        Direction playerFacingDefault = ArchitectCommands.resolveDefaultFacingFromLook(Direction.NORTH);
        ArchitectCommands.ResolvedBlueprint defaultResolved = ArchitectCommands.prepareTransformedBlueprint(
                ResourceLocation.parse("minecraft:stair_sample"), null, null, playerFacingDefault);
        assertTrue(defaultResolved.valid());
        assertEquals(Direction.SOUTH, defaultResolved.targetFacing());
        assertEquals(Mirror.NONE, defaultResolved.mirror());
        assertEquals(Direction.SOUTH, defaultResolved.transformed().blocks().get(BlockPos.ZERO).getValue(StairBlock.FACING));

        // Explicit facing EAST + mirror LEFT_RIGHT
        ArchitectCommands.ResolvedBlueprint explicitResolved = ArchitectCommands.prepareTransformedBlueprint(
                ResourceLocation.parse("charterwright:stair_sample"), "east", "left_right", Direction.NORTH);
        assertTrue(explicitResolved.valid());
        assertEquals(Direction.EAST, explicitResolved.targetFacing());
        assertEquals(Mirror.LEFT_RIGHT, explicitResolved.mirror());
        assertEquals(Direction.EAST, explicitResolved.transformed().blocks().get(BlockPos.ZERO).getValue(StairBlock.FACING));

        // Command-level failure handling for unknown template, bad facing, bad mirror
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        ArchitectCommands.register(dispatcher);
        CapturingSource out = new CapturingSource();
        CommandSourceStack opStack = createStack(out, 2);

        assertEquals(0, dispatcher.execute("charterwright validate unknown_tpl", opStack));
        assertTrue(out.failureMessages.getLast().contains("Unknown template"));

        assertEquals(0, dispatcher.execute("charterwright build watchpost_starter up", opStack));
        assertTrue(out.failureMessages.getLast().contains("Invalid facing"));

        assertEquals(0, dispatcher.execute("charterwright build watchpost_starter north bogus_mirror", opStack));
        assertTrue(out.failureMessages.getLast().contains("Invalid mirror"));

        assertTrue(ArchitectCommands.parseTemplateId("not valid!").isEmpty());
        assertEquals(0, ActiveReservationTracker.count());
        assertEquals(0, BuildQueueManager.pendingJobCount());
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

        @Override
        public void sendSystemMessage(Component component) {
            String msg = component.getString();
            if (msg.startsWith("Unknown ") || msg.startsWith("Invalid ") || msg.startsWith("Validation FAILED") || msg.startsWith("Sanitizer rejected")) {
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
}
