package com.ariesninja.charterwright.ai;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;

/**
 * Non-blocking off-tick AI generation client calling OpenAI-compatible or Ollama endpoints
 * and compiling validated semantic JSON plans into {@link BlueprintDefinition}s.
 */
public final class AiBlueprintGenerator {

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private static final String SYSTEM_PROMPT = """
            You are a Minecraft architectural planner for Charterwright.
            Return ONLY a single valid JSON object with fields:
            style (string), display_name (string), width (int >= 5), length (int >= 5),
            floor_height (int 3..6), floors (int >= 1),
            roof_type ("gable"|"hip"|"flat"|"pyramid"|"shed"), roof_pitch (int 0..3), roof_overhang (int 0..2),
            palette ({foundation, wall, trim, floor, roof} vanilla block names),
            openings ([{type, side, floor, count}]),
            interior_features ([string] Pass-2 interior furnishings and lighting matching the building type, at least 4 items chosen from:
              lantern, wall_torch, bed, crafting_table, furnace, blast_furnace, anvil, smithing_table, grindstone,
              brewing_stand, cauldron, bookshelf, lectern, chest, barrel, table, chair, carpet, flower_pot, banner).
            Always include Pass-2 interior furnishings tailored to the prompt's building function (e.g., apothecary -> brewing_stand, cauldron, bookshelf, lantern; forge -> blast_furnace, anvil, smithing_table, barrel).
            Do not output raw block coordinates or markdown explanations.""";

    public static String systemPrompt() {
        return SYSTEM_PROMPT;
    }

    private final HttpClient httpClient;
    private final Clock clock;
    @Nullable
    private final EndpointValidator.HostResolver hostResolver;
    private final ConcurrentHashMap<UUID, Instant> lastRequestTimes = new ConcurrentHashMap<>();
    private final Object semaphoreLock = new Object();

    private volatile Semaphore concurrencySemaphore;
    private volatile int semaphoreCapacity;

    public AiBlueprintGenerator() {
        this(
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(10))
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build(),
                Clock.systemUTC(),
                InetAddress::getAllByName
        );
    }

    public AiBlueprintGenerator(
            HttpClient httpClient,
            Clock clock,
            @Nullable EndpointValidator.HostResolver hostResolver
    ) {
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.hostResolver = hostResolver;
        this.semaphoreCapacity = AiProviderConfig.DEFAULT_MAX_CONCURRENT_REQUESTS;
        this.concurrencySemaphore = new Semaphore(this.semaphoreCapacity);
    }

    /**
     * Asynchronously requests a semantic plan from the configured AI provider and compiles it
     * into a {@link BlueprintDefinition}. Never blocks the calling thread and never leaks {@code apiKey}.
     */
    public CompletableFuture<AiGenerationResult> generateAsync(
            @Nullable UUID requesterId,
            @Nullable String userPrompt,
            @Nullable AiProviderConfig config
    ) {
        if (config == null || config.mode() == AiProviderMode.DISABLED) {
            return CompletableFuture.completedFuture(
                    AiGenerationResult.failure("AI generation is disabled in configuration.", config));
        }
        if (requesterId == null) {
            return CompletableFuture.completedFuture(
                    AiGenerationResult.failure("Requester UUID is required.", config));
        }
        if (userPrompt == null || userPrompt.isBlank()) {
            return CompletableFuture.completedFuture(
                    AiGenerationResult.failure("Prompt must not be blank.", config));
        }

        EndpointValidator.ValidationResult endpointCheck =
                EndpointValidator.validate(config.baseUrl(), config.allowLocalLan(), hostResolver);
        if (!endpointCheck.valid() || endpointCheck.normalizedUri() == null) {
            return CompletableFuture.completedFuture(
                    AiGenerationResult.failure("Endpoint rejected: " + endpointCheck.reason(), config));
        }

        Instant now = clock.instant();
        if (config.perPlayerCooldownSeconds() > 0) {
            Instant previous = lastRequestTimes.get(requesterId);
            if (previous != null) {
                long elapsed = Duration.between(previous, now).getSeconds();
                long remaining = config.perPlayerCooldownSeconds() - elapsed;
                if (remaining > 0) {
                    return CompletableFuture.completedFuture(
                            AiGenerationResult.failure(
                                    "AI cooldown active: wait " + remaining + "s before requesting again.",
                                    config));
                }
            }
        }

        Semaphore permitPool = semaphoreFor(config.maxConcurrentRequests());
        if (!permitPool.tryAcquire()) {
            return CompletableFuture.completedFuture(
                    AiGenerationResult.failure("Too many concurrent AI requests in flight; please wait.", config));
        }

        HttpRequest request;
        String trimmedPrompt = userPrompt.trim();
        try {
            request = buildHttpRequest(endpointCheck.normalizedUri(), trimmedPrompt, config);
            lastRequestTimes.put(requesterId, now);
        } catch (RuntimeException ex) {
            permitPool.release();
            String safeMsg = config.redactSecret(ex.getMessage());
            Charterwright.LOGGER.warn("Failed to build AI request for {}: {}", config.toRedactedString(), safeMsg);
            return CompletableFuture.completedFuture(
                    AiGenerationResult.failure("Failed to prepare AI request: " + safeMsg, config));
        }

        return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .handle((response, throwable) -> {
                    try {
                        if (throwable != null) {
                            Throwable root = throwable instanceof CompletionException && throwable.getCause() != null
                                    ? throwable.getCause()
                                    : throwable;
                            String rawError = root.getMessage() != null
                                    ? root.getMessage()
                                    : root.getClass().getSimpleName();
                            String safeError = config.redactSecret(rawError);
                            Charterwright.LOGGER.warn("AI request failed ({}): {}", config.toRedactedString(), safeError);
                            return AiGenerationResult.failure("AI request failed: " + safeError, config);
                        }
                        return parseAndCompileResponse(response, trimmedPrompt, config);
                    } catch (RuntimeException ex) {
                        String safeError = config.redactSecret(ex.getMessage());
                        Charterwright.LOGGER.warn("AI response processing failed: {}", safeError);
                        return AiGenerationResult.failure("AI response invalid: " + safeError, config);
                    } finally {
                        permitPool.release();
                    }
                });
    }

    public void clearCooldowns() {
        lastRequestTimes.clear();
    }

    private Semaphore semaphoreFor(int desiredCapacity) {
        if (semaphoreCapacity == desiredCapacity) {
            return concurrencySemaphore;
        }
        synchronized (semaphoreLock) {
            if (semaphoreCapacity != desiredCapacity) {
                semaphoreCapacity = desiredCapacity;
                concurrencySemaphore = new Semaphore(desiredCapacity);
            }
            return concurrencySemaphore;
        }
    }

    private HttpRequest buildHttpRequest(URI baseUri, String userPrompt, AiProviderConfig config) {
        URI targetUri = resolveEndpointUri(baseUri, config.mode());

        JsonObject payload = new JsonObject();
        payload.addProperty("model", config.model());

        JsonArray messages = new JsonArray();
        messages.add(chatMessage("system", SYSTEM_PROMPT));
        messages.add(chatMessage("user", buildUserInstruction(userPrompt, config)));
        payload.add("messages", messages);

        if (config.mode() == AiProviderMode.OPENAI_COMPATIBLE) {
            payload.addProperty("temperature", 0.3);
            JsonObject responseFormat = new JsonObject();
            responseFormat.addProperty("type", "json_object");
            payload.add("response_format", responseFormat);
        } else if (config.mode() == AiProviderMode.OLLAMA) {
            payload.addProperty("stream", false);
            payload.addProperty("format", "json");
        }

        HttpRequest.Builder builder = HttpRequest.newBuilder(targetUri)
                .timeout(Duration.ofSeconds(config.requestTimeoutSeconds()))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(payload), StandardCharsets.UTF_8));

        if (config.hasApiKey()) {
            builder.header("Authorization", "Bearer " + config.apiKey());
        }
        return builder.build();
    }

    static URI resolveEndpointUri(URI baseUri, AiProviderMode mode) {
        String raw = baseUri.toString();
        while (raw.endsWith("/")) {
            raw = raw.substring(0, raw.length() - 1);
        }
        String suffix = switch (mode) {
            case OPENAI_COMPATIBLE -> raw.endsWith("/chat/completions") ? "" : "/chat/completions";
            case OLLAMA -> {
                if (raw.endsWith("/api/chat")) {
                    yield "";
                }
                yield raw.endsWith("/api") ? "/chat" : "/api/chat";
            }
            case DISABLED -> throw new IllegalStateException("AI provider mode is DISABLED");
        };
        return URI.create(raw + suffix);
    }

    private static JsonObject chatMessage(String role, String content) {
        JsonObject msg = new JsonObject();
        msg.addProperty("role", role);
        msg.addProperty("content", content);
        return msg;
    }

    private static String buildUserInstruction(String userPrompt, AiProviderConfig config) {
        return "Design a Minecraft building matching: \"" + userPrompt + "\". "
                + "Constraints: width 5.." + config.maxFootprintWidth()
                + ", length 5.." + config.maxFootprintLength()
                + ", floors 1.." + config.maxFloors() + ".";
    }

    private static AiGenerationResult parseAndCompileResponse(
            HttpResponse<String> response,
            String userPrompt,
            AiProviderConfig config
    ) {
        int status = response.statusCode();
        String body = response.body();
        if (status < 200 || status >= 300) {
            String snippet = body == null ? "" : body.strip();
            if (snippet.length() > 200) {
                snippet = snippet.substring(0, 200) + "...";
            }
            String msg = snippet.isEmpty()
                    ? "AI provider returned HTTP " + status
                    : "AI provider returned HTTP " + status + ": " + snippet;
            return AiGenerationResult.failure(msg, config);
        }
        if (body == null || body.isBlank()) {
            return AiGenerationResult.failure("AI provider returned an empty response body.", config);
        }

        String assistantContent = extractAssistantContent(body, config.mode());
        SemanticBuildingPlan plan = SemanticBuildingPlan.fromJson(assistantContent, config);
        ResourceLocation blueprintId = buildBlueprintId(plan);
        BlueprintDefinition blueprint = ParametricBlueprintCompiler.compile(blueprintId, plan, userPrompt);
        return AiGenerationResult.ok(blueprint, plan);
    }

    static String extractAssistantContent(String body, AiProviderMode mode) {
        JsonElement rootEl = JsonParser.parseString(body);
        if (!rootEl.isJsonObject()) {
            throw new IllegalArgumentException("Provider response root is not a JSON object");
        }
        JsonObject root = rootEl.getAsJsonObject();
        if (mode == AiProviderMode.OPENAI_COMPATIBLE) {
            JsonArray choices = root.getAsJsonArray("choices");
            if (choices == null || choices.isEmpty()) {
                throw new IllegalArgumentException("OpenAI-compatible response missing 'choices'");
            }
            JsonObject first = choices.get(0).getAsJsonObject();
            JsonObject message = first.getAsJsonObject("message");
            if (message == null || !message.has("content")) {
                throw new IllegalArgumentException("OpenAI-compatible response missing 'choices[0].message.content'");
            }
            return message.get("content").getAsString();
        }
        if (mode == AiProviderMode.OLLAMA) {
            JsonObject message = root.getAsJsonObject("message");
            if (message != null && message.has("content")) {
                return message.get("content").getAsString();
            }
            if (root.has("response")) {
                return root.get("response").getAsString();
            }
            throw new IllegalArgumentException("Ollama response missing 'message.content'");
        }
        throw new IllegalStateException("Unsupported provider mode: " + mode);
    }

    private static ResourceLocation buildBlueprintId(SemanticBuildingPlan plan) {
        String raw = plan.displayName().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_");
        raw = raw.replaceAll("^_+|_+$", "");
        if (raw.isBlank()) {
            raw = "generated";
        }
        if (raw.length() > 40) {
            raw = raw.substring(0, 40).replaceAll("_+$", "");
        }
        return ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "ai_" + raw);
    }
}
