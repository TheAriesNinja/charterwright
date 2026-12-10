package com.ariesninja.charterwright.ai;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.city.CityPreset;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Optional off-tick AI theme customizer allowing {@code gemini-3.5-flash-lite} (or configured provider model)
 * to tailor city district palettes, road width, lot spacing, wall mode, and preferred built-in templates.
 */
public final class AiCityThemePlanner {

    public static final String DEFAULT_CITY_AI_MODEL = "gemini-3.5-flash-lite";
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private static final String SYSTEM_PROMPT = """
            You are an urban district planner for Minecraft Charterwright.
            Return ONLY a single valid JSON object with fields:
            theme_name (string),
            palette ("DEFAULT"|"OAK_COBBLE"|"SPRUCE_DEEPSLATE"|"BIRCH_SANDSTONE"|"DARK_OAK_STONE_BRICK"),
            road_width (int 2..5),
            lot_spacing (int 2..10),
            include_perimeter_wall (boolean),
            preferred_templates (array of Charterwright template IDs such as guildhall_manor, castle_keep, market_hall, blacksmith_forge, tavern_inn, cottage_oak, chapel_stone, library_archive).
            Do not output markdown or block coordinates.""";

    public record AiCityThemeResult(
            boolean success,
            @Nullable AiCityThemePlan themePlan,
            @Nullable String errorMessage
    ) {
        public static AiCityThemeResult ok(AiCityThemePlan themePlan) {
            return new AiCityThemeResult(true, Objects.requireNonNull(themePlan), null);
        }

        public static AiCityThemeResult failure(String rawError, @Nullable AiProviderConfig config) {
            String safe = config != null ? config.redactSecret(rawError) : Objects.toString(rawError, "Unknown error");
            return new AiCityThemeResult(false, null, safe);
        }
    }

    private final HttpClient httpClient;
    private final Clock clock;
    @Nullable
    private final EndpointValidator.HostResolver hostResolver;

    public AiCityThemePlanner() {
        this(
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(10))
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build(),
                Clock.systemUTC(),
                InetAddress::getAllByName
        );
    }

    public AiCityThemePlanner(
            HttpClient httpClient,
            Clock clock,
            @Nullable EndpointValidator.HostResolver hostResolver
    ) {
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.hostResolver = hostResolver;
    }

    public CompletableFuture<AiCityThemeResult> customizeAsync(
            @Nullable UUID requesterId,
            @Nullable CityPreset basePreset,
            @Nullable String themePrompt,
            @Nullable AiProviderConfig config,
            @Nullable String overrideModel
    ) {
        CityPreset preset = basePreset != null ? basePreset : CityPreset.MEDIEVAL_MARKET_TOWN;
        if (config == null || config.mode() == AiProviderMode.DISABLED) {
            return CompletableFuture.completedFuture(
                    AiCityThemeResult.failure("AI city theme customization is disabled in server config.", config));
        }
        if (requesterId == null) {
            return CompletableFuture.completedFuture(
                    AiCityThemeResult.failure("Requester UUID is required.", config));
        }
        if (themePrompt == null || themePrompt.isBlank()) {
            return CompletableFuture.completedFuture(
                    AiCityThemeResult.failure("City theme prompt must not be blank.", config));
        }

        EndpointValidator.ValidationResult endpointCheck =
                EndpointValidator.validate(config.baseUrl(), config.allowLocalLan(), hostResolver);
        if (!endpointCheck.valid() || endpointCheck.normalizedUri() == null) {
            return CompletableFuture.completedFuture(
                    AiCityThemeResult.failure("Endpoint rejected: " + endpointCheck.reason(), config));
        }

        String modelName = resolveCityModel(overrideModel);
        HttpRequest request;
        try {
            request = buildHttpRequest(endpointCheck.normalizedUri(), preset, themePrompt.trim(), config, modelName);
        } catch (RuntimeException ex) {
            String safeMsg = config.redactSecret(ex.getMessage());
            Charterwright.LOGGER.warn("Failed to build AI city theme request: {}", safeMsg);
            return CompletableFuture.completedFuture(
                    AiCityThemeResult.failure("Failed to prepare AI city theme request: " + safeMsg, config));
        }

        return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .handle((response, throwable) -> {
                    if (throwable != null) {
                        Throwable root = throwable instanceof CompletionException && throwable.getCause() != null
                                ? throwable.getCause()
                                : throwable;
                        String raw = root.getMessage() != null ? root.getMessage() : root.getClass().getSimpleName();
                        return AiCityThemeResult.failure("AI city theme request failed: " + raw, config);
                    }
                    try {
                        int status = response.statusCode();
                        if (status < 200 || status >= 300) {
                            return AiCityThemeResult.failure("AI provider returned HTTP " + status, config);
                        }
                        String content = AiBlueprintGenerator.extractAssistantContent(response.body(), config.mode());
                        AiCityThemePlan plan = AiCityThemePlan.fromJson(content, preset);
                        return AiCityThemeResult.ok(plan);
                    } catch (RuntimeException ex) {
                        return AiCityThemeResult.failure("Invalid AI city theme response: " + ex.getMessage(), config);
                    }
                });
    }

    public static String resolveCityModel(@Nullable String overrideModel) {
        if (overrideModel != null && !overrideModel.isBlank()) {
            return overrideModel.trim();
        }
        return Config.getCityAiThemeModel();
    }

    private static HttpRequest buildHttpRequest(
            URI baseUri,
            CityPreset preset,
            String themePrompt,
            AiProviderConfig config,
            String modelName
    ) {
        URI targetUri = AiBlueprintGenerator.resolveEndpointUri(baseUri, config.mode());
        JsonObject payload = new JsonObject();
        payload.addProperty("model", modelName);

        JsonArray messages = new JsonArray();
        JsonObject sysMsg = new JsonObject();
        sysMsg.addProperty("role", "system");
        sysMsg.addProperty("content", SYSTEM_PROMPT);
        messages.add(sysMsg);

        JsonObject usrMsg = new JsonObject();
        usrMsg.addProperty("role", "user");
        usrMsg.addProperty("content", "Base city preset: " + preset.displayName()
                + ". Requested theme: \"" + themePrompt + "\".");
        messages.add(usrMsg);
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
}
