package com.ariesninja.charterwright.api;

import java.util.Locale;

/**
 * Policy governing how existing terrain blocks are handled when placing a blueprint.
 */
public enum TerrainPolicy {
    STRICT_AIR_ONLY,
    SURFACE_CLEARING,
    TERRAIN_REPLACEMENT;

    /**
     * Parses a {@link TerrainPolicy} from a case-insensitive string value.
     */
    public static TerrainPolicy fromString(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("TerrainPolicy must not be null or blank");
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        try {
            return TerrainPolicy.valueOf(normalized);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unknown terrain_policy '" + raw + "'", ex);
        }
    }
}
