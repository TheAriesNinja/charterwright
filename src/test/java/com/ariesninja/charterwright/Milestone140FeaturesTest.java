package com.ariesninja.charterwright;

import com.ariesninja.charterwright.ai.AiCityThemePlan;
import com.ariesninja.charterwright.ai.AiCityThemePlanner;
import com.ariesninja.charterwright.ai.AiProviderConfig;
import com.ariesninja.charterwright.ai.AiProviderMode;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.blueprint.BlueprintReloadListener;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.city.CityBuildQueueManager;
import com.ariesninja.charterwright.city.CityBuildStage;
import com.ariesninja.charterwright.city.CityDistrict;
import com.ariesninja.charterwright.city.CityLayoutPlan;
import com.ariesninja.charterwright.city.CityLayoutPlanner;
import com.ariesninja.charterwright.city.CityPreset;
import com.ariesninja.charterwright.city.ZonedLot;
import com.ariesninja.charterwright.command.ArchitectCommands;
import com.ariesninja.charterwright.engine.ActiveReservationTracker;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.net.ssl.SSLSession;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies Charterwright Milestone 4 (v1.4.0) features:
 * 1. City Layout & District Planner + 3 Built-In City Presets
 * 2. Road & Lantern Network + Corridor/Lot Site-Prep Grading
 * 3. Staged City Build Queue + Concurrent Builder Cap
 * 4. Optional AI City Theme Customization (gemini-3.5-flash-lite) + /charterwright city Commands
 */
class Milestone140FeaturesTest {

    private static final List<String> ALL_TWENTY_TEMPLATES = List.of(
            "watchpost_starter", "cottage_oak", "woodcutter_shack", "hunter_cabin", "storage_shed",
            "blacksmith_forge", "bakery_mill", "farmhouse_barn", "granary_silo", "guard_tower",
            "tavern_inn", "chapel_stone", "market_hall", "apothecary_shop", "stables_yard",
            "castle_keep", "guildhall_manor", "barracks_hall", "library_archive", "gatehouse_fort"
    );

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    @AfterEach
    void reset() {
        CityBuildQueueManager.cancelAll();
        ActiveReservationTracker.clearAll();
        TemplateRegistry.registerDefaults();
    }

    private static Map<ResourceLocation, BlueprintDefinition> loadBuiltInPack() throws Exception {
        Map<ResourceLocation, JsonElement> raw = new LinkedHashMap<>();
        for (String name : ALL_TWENTY_TEMPLATES) {
            String path = "data/charterwright/charterwright_templates/" + name + ".json";
            try (InputStream stream = Milestone140FeaturesTest.class.getClassLoader().getResourceAsStream(path)) {
                assertNotNull(stream, "Missing resource: " + path);
                raw.put(ResourceLocation.fromNamespaceAndPath("charterwright", name),
                        JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)));
            }
        }
        BlueprintReloadListener loader = new BlueprintReloadListener(BuiltInRegistries.BLOCK.asLookup());
        loader.loadFromJsonMap(raw);
        return TemplateRegistry.all();
    }

    @Test
    void builtInCityPresetsPlanZonedLotsWithZeroOverlapsAndClampInsideSettlements() throws Exception {
        Map<ResourceLocation, BlueprintDefinition> catalog = loadBuiltInPack();
        BlockPos centerOrigin = new BlockPos(100, 64, -100);

        for (CityPreset preset : CityPreset.values()) {
            CityLayoutPlanner.PlanningOptions opts = CityLayoutPlanner.PlanningOptions.fromPreset(preset);
            CityLayoutPlan plan = CityLayoutPlanner.planCity(centerOrigin, preset, opts, catalog, null);

            assertFalse(plan.lots().isEmpty(), preset.id() + " must plan at least 4 lots");
            assertTrue(plan.lots().size() >= 4,
                    preset.id() + " produced too few lots: " + plan.lots().size());
            assertTrue(plan.lotsInStage(CityBuildStage.CORE_LANDMARKS).size() >= 1,
                    preset.id() + " missing core landmarks");
            assertTrue(plan.lotsInStage(CityBuildStage.SECONDARY_BUILDINGS).size() >= 2,
                    preset.id() + " missing secondary buildings");

            // Check district coverage, no lot-to-lot overlaps, center preservation, and bounds containment
            Set<CityDistrict> coveredDistricts = new HashSet<>();
            List<ZonedLot> lots = plan.lots();
            for (int i = 0; i < lots.size(); i++) {
                ZonedLot a = lots.get(i);
                coveredDistricts.add(a.district());
                assertFalse(a.footprint().isInside(centerOrigin),
                        preset.id() + " lot " + a.lotId() + " overlapped centerOrigin");
                assertTrue(a.footprint().minX() >= plan.cityBounds().minX()
                                && a.footprint().maxX() <= plan.cityBounds().maxX()
                                && a.footprint().minZ() >= plan.cityBounds().minZ()
                                && a.footprint().maxZ() <= plan.cityBounds().maxZ(),
                        preset.id() + " lot " + a.lotId() + " escaped cityBounds");
                assertTrue(a.footprint().getXSpan() <= opts.maxBuildingFootprint()
                                && a.footprint().getZSpan() <= opts.maxBuildingFootprint(),
                        preset.id() + " lot exceeded maxBuildingFootprint");

                for (int j = i + 1; j < lots.size(); j++) {
                    ZonedLot b = lots.get(j);
                    assertFalse(a.footprint().intersects(b.footprint()),
                            preset.id() + " lots " + a.lotId() + " and " + b.lotId() + " overlapped");
                }
            }
            assertEquals(4, coveredDistricts.size(),
                    preset.id() + " should span all 4 districts, saw " + coveredDistricts);

            // Road network has road deck, intersection, and lantern streetlamps
            assertFalse(plan.roadNetwork().roadBlocks().isEmpty());
            assertFalse(plan.roadNetwork().lampBlocks().isEmpty());
            assertTrue(plan.roadNetwork().lampBlocks().stream()
                    .anyMatch(op -> op.state().getBlock() instanceof LanternBlock));
            assertEquals(preset.includePerimeterWall(), !plan.roadNetwork().perimeterWallBlocks().isEmpty());
        }

        // Settlement clamping keeps planned city strictly inside tight settlement border
        BoundingBox tightSettlement = new BoundingBox(70, -64, -130, 130, 319, -70);
        CityLayoutPlan clamped = CityLayoutPlanner.planCity(
                centerOrigin,
                CityPreset.MEDIEVAL_MARKET_TOWN,
                CityLayoutPlanner.PlanningOptions.fromPreset(CityPreset.MEDIEVAL_MARKET_TOWN),
                catalog,
                tightSettlement
        );
        assertTrue(clamped.cityBounds().minX() >= tightSettlement.minX());
        assertTrue(clamped.cityBounds().maxX() <= tightSettlement.maxX());
        assertEquals(CityPreset.TIMBERLAND_HAMLET, CityPreset.forSettlementTier(SettlementTier.HAMLET));
        assertEquals(CityPreset.MEDIEVAL_MARKET_TOWN, CityPreset.forSettlementTier(SettlementTier.VILLAGE));
        assertEquals(CityPreset.FORTIFIED_BORDER_KEEP, CityPreset.forSettlementTier(SettlementTier.TOWN));
    }

    @Test
    void stagedCityBuildQueueExecutesStagesInOrderEnforcesCapsAndSupportsChunkPauseAndCancel() throws Exception {
        Map<ResourceLocation, BlueprintDefinition> catalog = loadBuiltInPack();
        FakeCityWorld world = new FakeCityWorld();
        BlockPos center = new BlockPos(0, 64, 0);

        // Create ground substrate with an obstructing tree + 1 water pit on main road + protected Charter Stone at center
        for (int x = -50; x <= 50; x++) {
            for (int z = -50; z <= 50; z++) {
                world.blocks.put(new BlockPos(x, 62, z), Blocks.STONE.defaultBlockState());
                world.blocks.put(new BlockPos(x, 63, z), Blocks.GRASS_BLOCK.defaultBlockState());
            }
        }
        world.blocks.put(center, Blocks.CHISELED_STONE_BRICKS.defaultBlockState());
        world.blocks.put(new BlockPos(0, 64, 6), Blocks.OAK_LOG.defaultBlockState());
        world.blocks.put(new BlockPos(0, 65, 6), Blocks.OAK_LEAVES.defaultBlockState());
        world.blocks.put(new BlockPos(1, 63, 7), Blocks.WATER.defaultBlockState());

        CityLayoutPlan plan = CityLayoutPlanner.planCity(
                center,
                CityPreset.TIMBERLAND_HAMLET,
                CityLayoutPlanner.PlanningOptions.fromPreset(CityPreset.TIMBERLAND_HAMLET),
                catalog,
                null
        );

        CityBuildQueueManager.ActiveCityJob job = CityBuildQueueManager.enqueue(
                plan,
                Level.OVERWORLD,
                UUID.randomUUID(),
                Optional.empty(),
                world,
                catalog,
                2 // max concurrent builders cap
        );
        assertEquals(1, ActiveReservationTracker.count());
        assertEquals(CityBuildStage.SITE_PREP, job.stage());

        List<CityBuildStage> observedStages = new ArrayList<>();
        observedStages.add(job.stage());

        // Advance stage-by-stage tracking strict ordering and max concurrent builder cap
        int safety = 0;
        while (!job.stage().isTerminal() && safety++ < 2000) {
            CityBuildQueueManager.tick(dim -> world, 64);
            if (!observedStages.getLast().equals(job.stage())) {
                observedStages.add(job.stage());
            }
            if (job.stage() == CityBuildStage.CORE_LANDMARKS) {
                for (CityBuildQueueManager.ActiveLotExecution sec : job.secondaryLots()) {
                    assertEquals(0, sec.placedBlocks(), "Secondary lots must not start before CORE_LANDMARKS finish");
                }
            }
        }

        assertEquals(CityBuildStage.COMPLETED, job.stage(), "City build should reach COMPLETED");
        assertEquals(List.of(
                CityBuildStage.SITE_PREP,
                CityBuildStage.ROADS_AND_LAMPS,
                CityBuildStage.CORE_LANDMARKS,
                CityBuildStage.SECONDARY_BUILDINGS,
                CityBuildStage.COMPLETED
        ), observedStages);
        assertEquals(0, ActiveReservationTracker.count(), "Spatial lock must release on city completion");
        assertTrue(world.maxSyncedBuilderCount <= 2, "Must never exceed maxConcurrentBuilders=2");
        assertTrue(world.maxObservedTargetsPerTick <= 2, "Parallel lot wave must stay <= maxConcurrentBuilders=2");
        assertTrue(world.releasedBuilders, "Builders must be released on completion");

        // Verify road pit was filled and road block laid at y=63, logs cleared, and center preserved
        assertFalse(world.getBlockState(new BlockPos(0, 65, 6)).is(Blocks.OAK_LEAVES));
        assertTrue(world.getBlockState(new BlockPos(1, 63, 7)).blocksMotion(),
                "Water pit on road corridor must be filled with solid road deck");
        assertEquals(Blocks.CHISELED_STONE_BRICKS.defaultBlockState(), world.getBlockState(center));

        // Verify two-pass doors in placed city lots have properly paired LOWER and UPPER halves
        int doorsVerified = 0;
        for (Map.Entry<BlockPos, BlockState> entry : world.blocks.entrySet()) {
            BlockState st = entry.getValue();
            if (st.getBlock() instanceof DoorBlock && st.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER) {
                BlockState upper = world.blocks.get(entry.getKey().above());
                assertNotNull(upper);
                assertTrue(upper.getBlock() instanceof DoorBlock);
                assertEquals(DoubleBlockHalf.UPPER, upper.getValue(DoorBlock.HALF));
                doorsVerified++;
            }
        }
        assertTrue(doorsVerified >= 2, "Expected completed city buildings to contain complete doors");

        // Verify chunk-unloaded pause and cancellation release
        FakeCityWorld chunkWorld = new FakeCityWorld();
        CityLayoutPlan secondPlan = CityLayoutPlanner.planCity(
                new BlockPos(300, 64, 300),
                CityPreset.TIMBERLAND_HAMLET,
                CityLayoutPlanner.PlanningOptions.fromPreset(CityPreset.TIMBERLAND_HAMLET),
                catalog,
                null
        );
        chunkWorld.allChunksLoaded = true;
        CityBuildQueueManager.ActiveCityJob job2 = CityBuildQueueManager.enqueue(
                secondPlan, Level.OVERWORLD, UUID.randomUUID(), Optional.empty(), chunkWorld, catalog, 2);
        chunkWorld.allChunksLoaded = false;
        CityBuildQueueManager.tick(dim -> chunkWorld, 32);
        assertTrue(job2.isPausedOnUnloadedChunk());
        assertEquals(1, ActiveReservationTracker.count());
        assertEquals(1, CityBuildQueueManager.cancelAll());
        assertEquals(0, ActiveReservationTracker.count());
    }

    @Test
    void aiCityThemeAndCityCommandsWorkCleanlyAndRedactSecrets() throws Exception {
        // 1. Default city AI theme model is gemini-3.5-flash-lite (preserving AiProviderConfig default llama3.1:8b)
        assertEquals("gemini-3.5-flash-lite", Config.getCityAiThemeModel());
        assertEquals("gemini-3.5-flash-lite", AiCityThemePlanner.DEFAULT_CITY_AI_MODEL);

        // 2. Parsing strict & fenced JSON + bounds clamping
        String fencedJson = """
                Here is your district plan:
                ```json
                {
                  "theme_name": "Frostgate Citadel",
                  "palette": "SPRUCE_DEEPSLATE",
                  "road_width": 9,
                  "lot_spacing": 1,
                  "include_perimeter_wall": true,
                  "preferred_templates": ["castle_keep", "blacksmith_forge", "tavern_inn"]
                }
                ```""";
        AiCityThemePlan parsed = AiCityThemePlan.fromJson(fencedJson, CityPreset.FORTIFIED_BORDER_KEEP);
        assertEquals("Frostgate Citadel", parsed.themeName());
        assertEquals(RegionalPalette.SPRUCE_DEEPSLATE, parsed.palette());
        assertEquals(5, parsed.roadWidth(), "Road width must clamp <= 5");
        assertEquals(2, parsed.lotSpacing(), "Lot spacing must clamp >= 2");
        assertTrue(parsed.includePerimeterWall());
        assertEquals(List.of("castle_keep", "blacksmith_forge", "tavern_inn"), parsed.preferredTemplates());

        // 3. Disabled mode & secret redaction check
        AiCityThemePlanner planner = new AiCityThemePlanner();
        AiProviderConfig disabledCfg = AiProviderConfig.defaults();
        var disabledRes = planner.customizeAsync(
                UUID.randomUUID(), CityPreset.MEDIEVAL_MARKET_TOWN, "alpine trade hub", disabledCfg, null).join();
        assertFalse(disabledRes.success());

        // Mock HTTP client verifying gemini-3.5-flash-lite model payload + secret redaction on error
        final String[] capturedBody = new String[1];
        HttpClient mockClient = new MockHttpClient(req -> {
            capturedBody[0] = reqBodyText(req);
            return """
                    {
                      "choices": [
                        {
                          "message": {
                            "content": "{\\"theme_name\\":\\"Sunlit Bazaar\\",\\"palette\\":\\"BIRCH_SANDSTONE\\",\\"road_width\\":4,\\"lot_spacing\\":5,\\"include_perimeter_wall\\":true,\\"preferred_templates\\":[\\"market_hall\\",\\"bakery_mill\\"]}"
                          }
                        }
                      ]
                    }""";
        }, 200);
        AiCityThemePlanner mockedPlanner = new AiCityThemePlanner(
                mockClient,
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC),
                host -> new InetAddress[]{InetAddress.getByAddress(new byte[]{93, (byte) 184, (byte) 216, 34})}
        );
        AiProviderConfig liveCfg = new AiProviderConfig(
                AiProviderMode.OPENAI_COMPATIBLE,
                "https://api.example.com/v1",
                "gemini-3.5-flash-lite",
                "super-secret-city-key",
                15, 2, 10, 24, 24, 3, false
        );
        var okRes = mockedPlanner.customizeAsync(
                UUID.randomUUID(), CityPreset.MEDIEVAL_MARKET_TOWN, "desert bazaar", liveCfg, null).join();
        assertTrue(okRes.success(), () -> "Expected AI theme success: " + okRes.errorMessage());
        assertEquals("Sunlit Bazaar", okRes.themePlan().themeName());
        assertEquals(RegionalPalette.BIRCH_SANDSTONE, okRes.themePlan().palette());
        assertTrue(capturedBody[0].contains("\"model\":\"gemini-3.5-flash-lite\""));

        // Failure with secret in error redacts API key cleanly
        HttpClient failingClient = new MockHttpClient(req -> {
            throw new RuntimeException("Network failure with super-secret-city-key");
        }, 500);
        AiCityThemePlanner failingPlanner = new AiCityThemePlanner(
                failingClient,
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC),
                host -> new InetAddress[]{InetAddress.getByAddress(new byte[]{93, (byte) 184, (byte) 216, 34})}
        );
        var failRes = failingPlanner.customizeAsync(
                UUID.randomUUID(), CityPreset.MEDIEVAL_MARKET_TOWN, "desert bazaar", liveCfg, null).join();
        assertFalse(failRes.success());
        assertFalse(failRes.errorMessage().contains("super-secret-city-key"));

        // 4. /charterwright city Brigadier commands parse & dry-run cleanly
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        ArchitectCommands.register(dispatcher);
        var cityNode = dispatcher.getRoot().getChild("charterwright").getChild("city");
        assertNotNull(cityNode);
        assertNotNull(cityNode.getChild("presets"));
        assertNotNull(cityNode.getChild("plan"));
        assertNotNull(cityNode.getChild("build"));
        assertNotNull(cityNode.getChild("status"));
        assertNotNull(cityNode.getChild("cancel"));

        List<String> out = new ArrayList<>();
        CommandSourceStack opStack = new CommandSourceStack(
                new CapturingSink(out), Vec3.ZERO, Vec2.ZERO, null, 2,
                "Admin", Component.literal("Admin"), null, null
        );
        assertEquals(CityPreset.values().length, dispatcher.execute("charterwright city presets", opStack));
        assertTrue(dispatcher.execute("charterwright city plan medieval_market_town", opStack) == 1);
        assertTrue(out.stream().anyMatch(line -> line.contains("Dry-Run City Plan")));
        assertEquals(1, dispatcher.execute("charterwright city status", opStack));
    }

    private static String reqBodyText(HttpRequest request) {
        return request.bodyPublisher().map(pub -> {
            java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
            pub.subscribe(new java.util.concurrent.Flow.Subscriber<java.nio.ByteBuffer>() {
                @Override
                public void onSubscribe(java.util.concurrent.Flow.Subscription subscription) {
                    subscription.request(Long.MAX_VALUE);
                }

                @Override
                public void onNext(java.nio.ByteBuffer item) {
                    byte[] bytes = new byte[item.remaining()];
                    item.get(bytes);
                    baos.writeBytes(bytes);
                }

                @Override
                public void onError(Throwable throwable) {
                }

                @Override
                public void onComplete() {
                }
            });
            return baos.toString(StandardCharsets.UTF_8);
        }).orElse("");
    }

    private static final class CapturingSink implements CommandSource {
        private final List<String> lines;
        CapturingSink(List<String> lines) { this.lines = lines; }
        @Override public void sendSystemMessage(Component component) { lines.add(component.getString()); }
        @Override public boolean acceptsSuccess() { return true; }
        @Override public boolean acceptsFailure() { return true; }
        @Override public boolean shouldInformAdmins() { return false; }
    }

    private static final class FakeCityWorld implements StructuralSanitizer.WorldView, CityBuildQueueManager.CityTickWorld {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();
        boolean allChunksLoaded = true;
        int maxSyncedBuilderCount = 0;
        int maxObservedTargetsPerTick = 0;
        boolean releasedBuilders = false;

        @Override public ResourceKey<Level> dimension() { return Level.OVERWORLD; }
        @Override public int getMinBuildHeight() { return -64; }
        @Override public int getMaxBuildHeight() { return 320; }
        @Override public boolean isInWorldBounds(BlockPos pos) { return pos.getY() >= -64 && pos.getY() < 320; }
        @Override public boolean isWithinWorldBorder(BoundingBox box) { return true; }
        @Override public boolean hasChunksAt(BoundingBox box) { return allChunksLoaded; }
        @Override public boolean isLoaded(BlockPos pos) { return allChunksLoaded; }
        @Override public BlockState getBlockState(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState()); }
        @Override public boolean hasBlockEntity(BlockPos pos) { return getBlockState(pos).hasBlockEntity(); }
        @Override public void setBlock(BlockPos pos, BlockState state) { blocks.put(pos.immutable(), state); }

        @Override
        public void syncBuilders(UUID cityJobId, CityBuildStage stage, List<BlockPos> activeTargets,
                                 int maxConcurrentBuilders, UUID ownerId, UUID settlementId) {
            maxObservedTargetsPerTick = Math.max(maxObservedTargetsPerTick, activeTargets.size());
            maxSyncedBuilderCount = Math.max(maxSyncedBuilderCount, Math.min(maxConcurrentBuilders, activeTargets.size()));
        }

        @Override
        public void releaseBuilders(UUID cityJobId) {
            releasedBuilders = true;
        }
    }

    private static final class MockHttpClient extends HttpClient {
        @FunctionalInterface
        interface Handler {
            String handle(HttpRequest req);
        }

        private final Handler handler;
        private final int status;

        MockHttpClient(Handler handler, int status) {
            this.handler = handler;
            this.status = status;
        }

        @Override public Optional<java.net.CookieHandler> cookieHandler() { return Optional.empty(); }
        @Override public Optional<Duration> connectTimeout() { return Optional.empty(); }
        @Override public Redirect followRedirects() { return Redirect.NEVER; }
        @Override public Optional<java.net.ProxySelector> proxy() { return Optional.empty(); }
        @Override public javax.net.ssl.SSLContext sslContext() { return null; }
        @Override public javax.net.ssl.SSLParameters sslParameters() { return null; }
        @Override public Optional<java.net.Authenticator> authenticator() { return Optional.empty(); }
        @Override public Version version() { return Version.HTTP_1_1; }
        @Override public Optional<java.util.concurrent.Executor> executor() { return Optional.empty(); }

        @Override
        public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler) {
            try {
                String body = handler.handle(request);
                @SuppressWarnings("unchecked")
                HttpResponse<T> resp = (HttpResponse<T>) new SimpleResponse(request, status, body);
                return CompletableFuture.completedFuture(resp);
            } catch (Exception ex) {
                return CompletableFuture.failedFuture(ex);
            }
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler,
                                                                 HttpResponse.PushPromiseHandler<T> pushPromiseHandler) {
            return sendAsync(request, responseBodyHandler);
        }
    }

    private record SimpleResponse(HttpRequest request, int statusCode, String body) implements HttpResponse<String> {
        @Override public Optional<HttpResponse<String>> previousResponse() { return Optional.empty(); }
        @Override public HttpHeaders headers() { return HttpHeaders.of(Map.of(), (a, b) -> true); }
        @Override public Optional<SSLSession> sslSession() { return Optional.empty(); }
        @Override public URI uri() { return request.uri(); }
        @Override public HttpClient.Version version() { return HttpClient.Version.HTTP_1_1; }
    }
}
