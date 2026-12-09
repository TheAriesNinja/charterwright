package com.ariesninja.charterwright.ai;

import javax.annotation.Nullable;
import java.util.Objects;

/**
 * Immutable runtime configuration for AI provider access and semantic plan footprint limits.
 * Secret API keys are masked in {@link #toRedactedString()} and {@link #toString()}.
 */
public record AiProviderConfig(
        AiProviderMode mode,
        String baseUrl,
        String model,
        @Nullable String apiKey,
        int requestTimeoutSeconds,
        int maxConcurrentRequests,
        int perPlayerCooldownSeconds,
        int maxFootprintWidth,
        int maxFootprintLength,
        int maxFloors,
        boolean allowLocalLan
) {
    public static final AiProviderMode DEFAULT_MODE = AiProviderMode.DISABLED;
    public static final String DEFAULT_BASE_URL = "http://localhost:11434/api";
    public static final String DEFAULT_MODEL = "llama3.1:8b";
    public static final int DEFAULT_REQUEST_TIMEOUT_SECONDS = 20;
    public static final int DEFAULT_MAX_CONCURRENT_REQUESTS = 2;
    public static final int DEFAULT_PER_PLAYER_COOLDOWN_SECONDS = 10;
    public static final int DEFAULT_MAX_FOOTPRINT_WIDTH = 24;
    public static final int DEFAULT_MAX_FOOTPRINT_LENGTH = 24;
    public static final int DEFAULT_MAX_FLOORS = 3;
    public static final boolean DEFAULT_ALLOW_LOCAL_LAN = false;

    public AiProviderConfig {
        mode = mode == null ? DEFAULT_MODE : mode;
        baseUrl = baseUrl == null ? "" : baseUrl.trim();
        model = (model == null || model.isBlank()) ? DEFAULT_MODEL : model.trim();
        apiKey = (apiKey == null || apiKey.isBlank()) ? null : apiKey.trim();
        requestTimeoutSeconds = Math.max(1, requestTimeoutSeconds);
        maxConcurrentRequests = Math.max(1, maxConcurrentRequests);
        perPlayerCooldownSeconds = Math.max(0, perPlayerCooldownSeconds);
        maxFootprintWidth = Math.max(SemanticBuildingPlan.MIN_FOOTPRINT, maxFootprintWidth);
        maxFootprintLength = Math.max(SemanticBuildingPlan.MIN_FOOTPRINT, maxFootprintLength);
        maxFloors = Math.max(SemanticBuildingPlan.MIN_FLOORS, maxFloors);
    }

    public static AiProviderConfig defaults() {
        return new AiProviderConfig(
                DEFAULT_MODE,
                DEFAULT_BASE_URL,
                DEFAULT_MODEL,
                null,
                DEFAULT_REQUEST_TIMEOUT_SECONDS,
                DEFAULT_MAX_CONCURRENT_REQUESTS,
                DEFAULT_PER_PLAYER_COOLDOWN_SECONDS,
                DEFAULT_MAX_FOOTPRINT_WIDTH,
                DEFAULT_MAX_FOOTPRINT_LENGTH,
                DEFAULT_MAX_FLOORS,
                DEFAULT_ALLOW_LOCAL_LAN
        );
    }

    /**
     * Reads the current {@link com.ariesninja.charterwright.Config#SERVER_SPEC} AI settings safely,
     * falling back to {@link #defaults()} when the server config is not currently loaded.
     */
    public static AiProviderConfig fromServerConfig() {
        return com.ariesninja.charterwright.Config.fromServerConfig();
    }

    public boolean hasApiKey() {
        return apiKey != null && !apiKey.isBlank();
    }

    /**
     * Returns a log-safe string representation that masks or omits {@code apiKey}.
     */
    public String toRedactedString() {
        String keyStatus = hasApiKey() ? "<redacted>" : "<none>";
        return "AiProviderConfig[mode=" + mode
                + ", baseUrl=" + baseUrl
                + ", model=" + model
                + ", apiKey=" + keyStatus
                + ", requestTimeoutSeconds=" + requestTimeoutSeconds
                + ", maxConcurrentRequests=" + maxConcurrentRequests
                + ", perPlayerCooldownSeconds=" + perPlayerCooldownSeconds
                + ", maxFootprintWidth=" + maxFootprintWidth
                + ", maxFootprintLength=" + maxFootprintLength
                + ", maxFloors=" + maxFloors
                + ", allowLocalLan=" + allowLocalLan
                + "]";
    }

    /**
     * Scrubs any occurrence of {@code apiKey} from an error or log message.
     */
    public String redactSecret(@Nullable String text) {
        if (text == null || text.isEmpty() || !hasApiKey()) {
            return Objects.toString(text, "");
        }
        return text.replace(apiKey, "<redacted>");
    }

    @Override
    public String toString() {
        return toRedactedString();
    }
}
