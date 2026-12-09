package com.ariesninja.charterwright.api;

import java.util.Locale;

/**
 * Strategy for generating supporting foundation beneath a placed blueprint.
 */
public enum FoundationMode {
    FULL_FOOTPRINT,
    PERIMETER_ONLY,
    ANCHOR_POINTS,
    NONE;

    /**
     * Parses a {@link FoundationMode} from a case-insensitive string value.
     */
    public static FoundationMode fromString(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("FoundationMode must not be null or blank");
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        try {
            return FoundationMode.valueOf(normalized);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unknown foundation_mode '" + raw + "'", ex);
        }
    }
}
