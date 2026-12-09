package com.ariesninja.charterwright.ai;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.DoorBlock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiBlueprintGeneratorTest {

    private HttpServer activeServer;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @AfterEach
    void stopServer() {
        if (activeServer != null) {
            activeServer.stop(0);
            activeServer = null;
        }
    }

    @Test
    void rejectsDisabledModeBlankPromptAndBlockedEndpointsImmediately() throws Exception {
        AiBlueprintGenerator generator = new AiBlueprintGenerator();
        UUID playerId = UUID.randomUUID();

        AiGenerationResult disabled = generator.generateAsync(playerId, "cozy cottage", AiProviderConfig.defaults())
                .get(2, TimeUnit.SECONDS);
        assertFalse(disabled.success());
        assertNull(disabled.blueprint());
        assertTrue(disabled.errorMessage().toLowerCase().contains("disabled"));

        AiProviderConfig metadataSsrf = new AiProviderConfig(
                AiProviderMode.OPENAI_COMPATIBLE,
                "https://169.254.169.254/v1",
                "gpt-4o-mini",
                "sk-secret-value-123",
                10,
                2,
                0,
                24,
                24,
                3,
                true
        );
        AiGenerationResult ssrfResult = generator.generateAsync(playerId, "watchtower", metadataSsrf)
                .get(2, TimeUnit.SECONDS);
        assertFalse(ssrfResult.success());
        assertFalse(ssrfResult.errorMessage().contains("sk-secret-value-123"));

        AiProviderConfig nonLoopbackHttp = new AiProviderConfig(
                AiProviderMode.OPENAI_COMPATIBLE,
                "http://api.openai.com/v1",
                "gpt-4o-mini",
                "sk-secret-value-123",
                10,
                2,
                0,
                24,
                24,
                3,
                false
        );
        AiGenerationResult httpReject = generator.generateAsync(playerId, "watchtower", nonLoopbackHttp)
                .get(2, TimeUnit.SECONDS);
        assertFalse(httpReject.success());
        assertFalse(httpReject.errorMessage().contains("sk-secret-value-123"));
    }

    @Test
    void generatesFromMockOpenAiCompatibleEndpointWithBearerAuthAndResponseFormat() throws Exception {
        AtomicReference<String> capturedAuth = new AtomicReference<>();
        AtomicReference<String> capturedBody = new AtomicReference<>();
        AtomicReference<String> capturedPath = new AtomicReference<>();

        String semanticPlanJson = """
                {
                  "style": "nordic_timber",
                  "display_name": "Pine Outpost",
                  "width": 7,
                  "length": 7,
                  "floor_height": 4,
                  "floors": 1,
                  "roof_type": "gable",
                  "roof_pitch": 1,
                  "roof_overhang": 1,
                  "palette": {
                    "foundation": "cobblestone",
                    "wall": "spruce_planks",
                    "trim": "spruce_log",
                    "floor": "oak_planks",
                    "roof": "spruce_stairs"
                  }
                }
                """;
        JsonObject openAiResponse = new JsonObject();
        com.google.gson.JsonArray choices = new com.google.gson.JsonArray();
        JsonObject choice = new JsonObject();
        JsonObject message = new JsonObject();
        message.addProperty("role", "assistant");
        message.addProperty("content", semanticPlanJson);
        choice.add("message", message);
        choices.add(choice);
        openAiResponse.add("choices", choices);

        activeServer = startServer("/v1/chat/completions", exchange -> {
            capturedPath.set(exchange.getRequestURI().getPath());
            capturedAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            capturedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            writeJson(exchange, 200, openAiResponse.toString());
        });

        String secretKey = "sk-openai-mock-secret";
        AiProviderConfig config = new AiProviderConfig(
                AiProviderMode.OPENAI_COMPATIBLE,
                "http://127.0.0.1:" + activeServer.getAddress().getPort() + "/v1",
                "gpt-4o-mini",
                secretKey,
                10,
                2,
                0,
                24,
                24,
                3,
                false
        );

        AiBlueprintGenerator generator = new AiBlueprintGenerator();
        AiGenerationResult result = generator.generateAsync(UUID.randomUUID(), "spruce pine outpost", config)
                .get(5, TimeUnit.SECONDS);

        assertTrue(result.success(), () -> "Expected success, got: " + result.errorMessage());
        assertNotNull(result.plan());
        assertNotNull(result.blueprint());
        assertEquals("Pine Outpost", result.plan().displayName());
        assertEquals("charterwright:ai_pine_outpost", result.blueprint().id().toString());
        assertTrue(result.blueprint().blocks().values().stream().anyMatch(s -> s.getBlock() instanceof DoorBlock));

        assertEquals("/v1/chat/completions", capturedPath.get());
        assertEquals("Bearer " + secretKey, capturedAuth.get());
        JsonObject reqJson = JsonParser.parseString(capturedBody.get()).getAsJsonObject();
        assertEquals("gpt-4o-mini", reqJson.get("model").getAsString());
        assertEquals("json_object", reqJson.getAsJsonObject("response_format").get("type").getAsString());
    }

    @Test
    void generatesFromMockOllamaEndpointWithStreamFalseAndFormatJson() throws Exception {
        AtomicReference<String> capturedBody = new AtomicReference<>();
        AtomicReference<String> capturedPath = new AtomicReference<>();

        String fencedAssistantReply = """
                ```json
                {
                  "style": "stone_keep",
                  "display_name": "Stone Watchhouse",
                  "width": 9,
                  "length": 9,
                  "floor_height": 4,
                  "floors": 2,
                  "roof_type": "hip",
                  "roof_pitch": 1,
                  "roof_overhang": 1,
                  "palette": {
                    "foundation": "stone_bricks",
                    "wall": "stone_bricks",
                    "trim": "oak_log",
                    "floor": "oak_planks",
                    "roof": "stone_brick_stairs"
                  },
                  "interior_features": ["lanterns"]
                }
                ```
                """;
        JsonObject ollamaResponse = new JsonObject();
        JsonObject msg = new JsonObject();
        msg.addProperty("role", "assistant");
        msg.addProperty("content", fencedAssistantReply);
        ollamaResponse.add("message", msg);
        ollamaResponse.addProperty("done", true);

        activeServer = startServer("/api/chat", exchange -> {
            capturedPath.set(exchange.getRequestURI().getPath());
            capturedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            writeJson(exchange, 200, ollamaResponse.toString());
        });

        AiProviderConfig config = new AiProviderConfig(
                AiProviderMode.OLLAMA,
                "http://127.0.0.1:" + activeServer.getAddress().getPort(),
                "llama3.1",
                null,
                10,
                2,
                0,
                24,
                24,
                3,
                false
        );

        AiBlueprintGenerator generator = new AiBlueprintGenerator();
        AiGenerationResult result = generator.generateAsync(UUID.randomUUID(), "two story stone watchhouse", config)
                .get(5, TimeUnit.SECONDS);

        assertTrue(result.success(), () -> "Expected success, got: " + result.errorMessage());
        assertNotNull(result.blueprint());
        assertEquals(2, result.plan().floors());
        assertEquals("/api/chat", capturedPath.get());

        JsonObject reqJson = JsonParser.parseString(capturedBody.get()).getAsJsonObject();
        assertFalse(reqJson.get("stream").getAsBoolean());
        assertEquals("json", reqJson.get("format").getAsString());
    }

    @Test
    void enforcesPerPlayerCooldownAndConcurrencySemaphoreAndRedactsSecretsOnErrors() throws Exception {
        CountDownLatch inHandlerLatch = new CountDownLatch(1);
        CountDownLatch releaseHandlerLatch = new CountDownLatch(1);
        String secretKey = "sk-very-secret-token-xyz";

        activeServer = startServer("/api/chat", exchange -> {
            inHandlerLatch.countDown();
            try {
                releaseHandlerLatch.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            writeJson(exchange, 500, "{\"error\":\"rejected key " + secretKey + "\"}");
        });

        MutableClock clock = new MutableClock(Instant.parse("2026-12-09T12:00:00Z"));
        AiBlueprintGenerator generator = new AiBlueprintGenerator(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build(),
                clock,
                null
        );

        AiProviderConfig config = new AiProviderConfig(
                AiProviderMode.OLLAMA,
                "http://127.0.0.1:" + activeServer.getAddress().getPort(),
                "llama3.1",
                secretKey,
                10,
                1,
                10,
                24,
                24,
                3,
                false
        );

        UUID playerOne = UUID.randomUUID();
        UUID playerTwo = UUID.randomUUID();

        // Start 1st request (holds the single semaphore permit)
        CompletableFuture<AiGenerationResult> firstFuture =
                generator.generateAsync(playerOne, "hut", config);
        assertTrue(inHandlerLatch.await(3, TimeUnit.SECONDS));

        // Same player within cooldown window is rejected immediately
        AiGenerationResult cooldownHit = generator.generateAsync(playerOne, "second hut", config)
                .get(1, TimeUnit.SECONDS);
        assertFalse(cooldownHit.success());
        assertTrue(cooldownHit.errorMessage().toLowerCase().contains("cooldown"));

        // Different player while semaphore is full is rejected immediately without blocking
        AiGenerationResult concurrencyFull = generator.generateAsync(playerTwo, "tower", config)
                .get(1, TimeUnit.SECONDS);
        assertFalse(concurrencyFull.success());
        assertTrue(concurrencyFull.errorMessage().toLowerCase().contains("concurrent"));

        // Release server handler -> HTTP 500 returns redacted error and releases semaphore permit
        releaseHandlerLatch.countDown();
        AiGenerationResult firstResult = firstFuture.get(5, TimeUnit.SECONDS);
        assertFalse(firstResult.success());
        assertFalse(firstResult.errorMessage().contains(secretKey),
                "Secret API key must never appear in AiGenerationResult.errorMessage");
        assertTrue(firstResult.errorMessage().contains("<redacted>"));

        // Advance clock past cooldown & verify semaphore permit was cleanly released
        clock.advanceSeconds(11);
        AiGenerationResult afterRelease = generator.generateAsync(playerTwo, "tower", config)
                .get(5, TimeUnit.SECONDS);
        assertFalse(afterRelease.success());
        assertTrue(afterRelease.errorMessage().contains("HTTP 500"),
                "Permit should be released so request reached server");
    }

    @FunctionalInterface
    private interface ExchangeHandler {
        void handle(com.sun.net.httpserver.HttpExchange exchange) throws IOException;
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

    private static final class MutableClock extends Clock {
        private Instant current;

        MutableClock(Instant initial) {
            this.current = initial;
        }

        void advanceSeconds(long seconds) {
            this.current = this.current.plusSeconds(seconds);
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
