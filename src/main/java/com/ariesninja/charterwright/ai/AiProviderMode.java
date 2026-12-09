package com.ariesninja.charterwright.ai;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * Supported backend provider modes for AI-assisted semantic blueprint planning.
 */
public enum AiProviderMode {
    DISABLED,
    OPENAI_COMPATIBLE,
    OLLAMA;

    public static AiProviderMode fromString(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return DISABLED;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        try {
            return AiProviderMode.valueOf(normalized);
        } catch (IllegalArgumentException ex) {
            return DISABLED;
        }
    }
}
