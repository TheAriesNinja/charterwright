package com.ariesninja.charterwright;

import com.ariesninja.charterwright.ai.AiBlueprintGenerator;
import com.ariesninja.charterwright.ai.AiGenerationResult;
import com.ariesninja.charterwright.ai.AiProviderConfig;
import com.ariesninja.charterwright.ai.AiProviderMode;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TemplateRegistry.PlacedBlock;
import com.ariesninja.charterwright.blueprint.BlueprintReloadListener;
import com.ariesninja.charterwright.blueprint.BlueprintTransformer;
import com.ariesninja.charterwright.command.ArchitectCommands;
import com.ariesninja.charterwright.engine.ActiveReservationTracker;
import com.ariesninja.charterwright.engine.BuildQueueManager;
import com.ariesninja.charterwright.engine.JobLifecycle;
import com.ariesninja.charterwright.engine.JobSnapshot;
import com.ariesninja.charterwright.engine.JobType;
import com.ariesninja.charterwright.engine.PlacementSorter;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.sun.net.httpserver.HttpServer;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Milestone2BVerificationTest {

    private HttpServer activeServer;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    @AfterEach
    void resetEnvironment() {
        if (activeServer != null) {
            activeServer.stop(0);
            activeServer = null;
        }
        BuildQueueManager.clearQueue();
        BuildQueueManager.setBlocksPerTick(BuildQueueManager.DEFAULT_BLOCKS_PER_TICK);
        ActiveReservationTracker.clearAll();
        TemplateRegistry.clearRuntime();
        TemplateRegistry.registerDefaults();
    }

    @Test
    void endToEndPromptThroughMockAiCompilerSanitizerTwoPassQueueAndReloadPersistence() throws Exception {
        String aiPlanJson = """
                {
                  "style": "medieval_timber",
                  "display_name": "Copper Lantern Tavern",
                  "width": 7,
                  "length": 9,
                  "floor_height": 4,
                  "floors": 2,
                  "roof_type": "gable",
                  "roof_pitch": 1,
                  "roof_overhang": 1,
                  "palette": {
                    "foundation": "cobblestone",
                    "wall": "oak_planks",
                    "trim": "oak_log",
                    "floor": "oak_planks",
                    "roof": "oak_stairs"
                  },
                  "openings": [
                    { "type": "door", "side": "front", "floor": 0, "count": 1 }
                  ],
                  "interior_features": ["lanterns"]
                }
                """;

        JsonObject openAiResp = new JsonObject();
        JsonArray choices = new JsonArray();
        JsonObject choice = new JsonObject();
        JsonObject msg = new JsonObject();
        msg.addProperty("role", "assistant");
        msg.addProperty("content", aiPlanJson);
        choice.add("message", msg);
        choices.add(choice);
        openAiResp.add("choices", choices);

        activeServer = startServer("/v1/chat/completions", exchange -> writeJson(exchange, 200, openAiResp.toString()));

        AiProviderConfig config = new AiProviderConfig(
                AiProviderMode.OPENAI_COMPATIBLE,
                "http://127.0.0.1:" + activeServer.getAddress().getPort() + "/v1",
                "gpt-4o-mini",
                "sk-m2b-test-secret",
                15,
                2,
                0,
                24,
                24,
                3,
                false
        );

        AiBlueprintGenerator generator = new AiBlueprintGenerator();
        UUID requester = UUID.randomUUID();
        AiGenerationResult generation = generator.generateAsync(requester, "two story tavern with lanterns", config)
                .get(5, TimeUnit.SECONDS);

        assertTrue(generation.success(), () -> "Generation failed: " + generation.errorMessage());
        BlueprintDefinition compiled = generation.blueprint();
        assertNotNull(compiled);
        assertEquals(ResourceLocation.fromNamespaceAndPath("charterwright", "ai_copper_lantern_tavern"), compiled.id());

        // 1. Register as runtime blueprint and verify persistence across /reload and visibility in /charterwright list
        TemplateRegistry.registerRuntime(compiled);
        BlueprintReloadListener reloadListener = new BlueprintReloadListener(BuiltInRegistries.BLOCK.asLookup());
        reloadListener.loadFromJsonMap(Map.of());
        assertTrue(TemplateRegistry.get(compiled.id()).isPresent(),
                "Runtime-generated AI blueprint must persist across /reload");

        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        ArchitectCommands.register(dispatcher);
        CapturingSource cmdSink = new CapturingSource();
        CommandSourceStack opStack = createStack(cmdSink, 2);
        dispatcher.execute("charterwright list", opStack);
        assertTrue(cmdSink.successMessages.stream().anyMatch(s -> s.contains("ai_copper_lantern_tavern")));

        // 2. Transform to player-facing direction (player looking NORTH -> structure faces SOUTH)
        Direction targetFacing = Direction.NORTH.getOpposite();
        Rotation rotation = BlueprintTransformer.rotationForFacing(compiled.defaultFacing(), targetFacing);
        BlueprintDefinition transformed = BlueprintTransformer.transform(compiled, rotation, Mirror.NONE);
        assertEquals(Direction.SOUTH, transformed.defaultFacing());

        // 3. Sanitize against prepared level (with perimeter ground + clearable dandelion at origin)
        BlockPos origin = new BlockPos(0, 64, 0);
        FakePipelineWorld world = new FakePipelineWorld();
        BoundingBox box = StructuralSanitizer.computeBoundingBox(origin, transformed);
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                world.setBlock(new BlockPos(x, 63, z), Blocks.GRASS_BLOCK.defaultBlockState());
            }
        }
        BlockPos clutterPos = new BlockPos(box.minX() + 1, 64, box.minZ() + 1);
        world.setBlock(clutterPos, Blocks.DANDELION.defaultBlockState());

        StructuralSanitizer.SanitizationResult sanitized = StructuralSanitizer.sanitize(
                world, origin, transformed, transformed.defaultTerrainPolicy());
        assertTrue(sanitized.valid(), () -> "Sanitizer failed: " + sanitized.reason());
        assertTrue(sanitized.clearablePositions().contains(clutterPos));

        // 4. Sort into two passes & enqueue JobSnapshot into BuildQueueManager
        PlacementSorter.SortedPasses passes = PlacementSorter.partition(sanitized.safeBlocks());
        assertFalse(passes.primaryPass().isEmpty());
        assertFalse(passes.secondaryPass().isEmpty());

        JobSnapshot snapshot = new JobSnapshot(
                UUID.randomUUID(),
                requester,
                Optional.empty(),
                transformed.id(),
                Level.OVERWORLD,
                origin,
                sanitized.boundingBox(),
                JobType.BUILD,
                sanitized.clearablePositions(),
                passes.primaryPass(),
                passes.secondaryPass()
        );

        BuildQueueManager.ActiveBuildJob job = BuildQueueManager.enqueue(snapshot);
        assertEquals(1, ActiveReservationTracker.count());

        BuildQueueManager.setBlocksPerTick(16);
        int safetyTicks = 0;
        while (!job.isComplete() && safetyTicks++ < 100) {
            BuildQueueManager.tick(dim -> dim.equals(Level.OVERWORLD) ? world : null);
        }

        assertEquals(JobLifecycle.COMPLETED, job.state());
        assertEquals(0, BuildQueueManager.pendingJobCount());
        assertEquals(0, ActiveReservationTracker.count(), "Reservation must release after completion");

        // Verify lower and upper door halves were both placed in final world state
        long lowerDoorCount = world.blocks.values().stream()
                .filter(s -> s.getBlock() instanceof DoorBlock && s.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER)
                .count();
        long upperDoorCount = world.blocks.values().stream()
                .filter(s -> s.getBlock() instanceof DoorBlock && s.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER)
                .count();
        assertEquals(1, lowerDoorCount);
        assertEquals(1, upperDoorCount);
    }

    @Test
    void obstructedSitePreservesRegisteredRuntimeBlueprintAndLeavesZeroReservations() {
        BlueprintDefinition compiled = com.ariesninja.charterwright.ai.ParametricBlueprintCompiler.compile(
                ResourceLocation.fromNamespaceAndPath("charterwright", "ai_blocked_cabin"),
                new com.ariesninja.charterwright.ai.SemanticBuildingPlan(
                        "cabin",
                        "Blocked Cabin",
                        7,
                        7,
                        4,
                        1,
                        com.ariesninja.charterwright.ai.SemanticBuildingPlan.RoofType.GABLE,
                        1,
                        1,
                        com.ariesninja.charterwright.ai.SemanticBuildingPlan.Palette.DEFAULTS,
                        List.of(),
                        List.of()
                )
        );
        TemplateRegistry.registerRuntime(compiled);

        FakePipelineWorld world = new FakePipelineWorld();
        BlockPos origin = new BlockPos(0, 64, 0);
        BoundingBox box = StructuralSanitizer.computeBoundingBox(origin, compiled);
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                world.setBlock(new BlockPos(x, 63, z), Blocks.STONE.defaultBlockState());
            }
        }
        // Protected chest inside footprint triggers rejection
        world.setBlock(origin.offset(2, 0, 2), Blocks.CHEST.defaultBlockState());

        StructuralSanitizer.SanitizationResult rejected = StructuralSanitizer.sanitize(
                world, origin, compiled, compiled.defaultTerrainPolicy());
        assertFalse(rejected.valid());
        assertEquals(0, ActiveReservationTracker.count());
        assertEquals(0, BuildQueueManager.pendingJobCount());
        assertTrue(TemplateRegistry.get(compiled.id()).isPresent(),
                "Generated template must remain registered when site validation fails");
    }

    @Test
    void generateCommandHandlesDisabledModeGreedyPromptAndOllamaApiBaseUrl() throws Exception {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        ArchitectCommands.register(dispatcher);

        CapturingSource nonOpOut = new CapturingSource();
        CommandSourceStack nonOpStack = createStack(nonOpOut, 0);
        assertFalse(dispatcher.getRoot().getChild("charterwright").canUse(nonOpStack));

        CapturingSource opOut = new CapturingSource();
        CommandSourceStack opStack = createStack(opOut, 2);

        ParseResults<CommandSourceStack> parsed =
                dispatcher.parse("charterwright generate cozy stone blacksmith with chimney", opStack);
        assertTrue(parsed.getExceptions().isEmpty());
        assertNotNull(parsed.getContext().getCommand());

        // Server config defaults to DISABLED -> /charterwright generate rejects immediately
        assertEquals(0, dispatcher.execute("charterwright generate cozy stone blacksmith", opStack));
        assertTrue(opOut.failureMessages.getLast().contains("DISABLED"));

        // Verify Ollama default-style baseUrl ending in "/api" routes to "/api/chat" (not "/api/api/chat")
        AtomicReference<String> capturedPath = new AtomicReference<>();
        String ollamaBody = """
                {
                  "message": {
                    "role": "assistant",
                    "content": "{\\"style\\":\\"cottage\\",\\"display_name\\":\\"River Hut\\",\\"width\\":7,\\"length\\":7,\\"floors\\":1}"
                  },
                  "done": true
                }
                """;
        activeServer = startServer("/api/chat", exchange -> {
            capturedPath.set(exchange.getRequestURI().getPath());
            writeJson(exchange, 200, ollamaBody);
        });

        AiProviderConfig ollamaApiConfig = new AiProviderConfig(
                AiProviderMode.OLLAMA,
                "http://127.0.0.1:" + activeServer.getAddress().getPort() + "/api",
                "llama3.1:8b",
                null,
                15,
                2,
                0,
                24,
                24,
                3,
                false
        );

        AiGenerationResult result = new AiBlueprintGenerator()
                .generateAsync(UUID.randomUUID(), "small river hut", ollamaApiConfig)
                .get(5, TimeUnit.SECONDS);

        assertTrue(result.success(), () -> "Expected Ollama /api baseUrl to succeed: " + result.errorMessage());
        assertEquals("/api/chat", capturedPath.get());
    }

    private static HttpServer startServer(String path, ExchangeHandler handler) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(path, exchange -> {
            try {
                handler.handle(exchange);
            } finally {
                exchange.close();
            }
        });
        server.start();
        return server;
    }

    private static void writeJson(com.sun.net.httpserver.HttpExchange exchange, int status, String json)
            throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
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

    @FunctionalInterface
    private interface ExchangeHandler {
        void handle(com.sun.net.httpserver.HttpExchange exchange) throws IOException;
    }

    private static final class CapturingSource implements CommandSource {
        final List<String> successMessages = new ArrayList<>();
        final List<String> failureMessages = new ArrayList<>();

        @Override
        public void sendSystemMessage(Component component) {
            String msg = component.getString();
            if (msg.contains("DISABLED") || msg.contains("failed") || msg.contains("error") || msg.contains("blank")) {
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

    private static final class FakePipelineWorld
            implements StructuralSanitizer.WorldView, BuildQueueManager.TickWorld {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();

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
        public boolean isLoaded(BlockPos pos) {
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

        @Override
        public void applyApprovedClearing(List<BlockPos> clearablePositions) {
            for (BlockPos pos : clearablePositions) {
                blocks.remove(pos);
            }
        }

        @Override
        public void setBlock(BlockPos pos, BlockState state) {
            BlockPos immutable = pos.immutable();
            if (state.isAir()) {
                blocks.remove(immutable);
            } else {
                blocks.put(immutable, state);
            }
        }
    }
}
