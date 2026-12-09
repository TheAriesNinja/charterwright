package com.ariesninja.charterwright.api;

import com.ariesninja.charterwright.Config;

import javax.annotation.Nullable;
import java.util.Locale;
import java.util.Optional;

/**
 * Settlement progression tiers with configurable square XZ territory footprints.
 */
public enum SettlementTier {
    OUTPOST("Outpost", 3, 48, 24),
    HAMLET("Hamlet", 5, 80, 40),
    VILLAGE("Village", 7, 112, 56),
    TOWN("Town", 9, 144, 72);

    private final String displayName;
    private final int defaultChunkWidth;
    private final int defaultBlockWidth;
    private final int defaultHalfExtent;

    SettlementTier(String displayName, int defaultChunkWidth, int defaultBlockWidth, int defaultHalfExtent) {
        this.displayName = displayName;
        this.defaultChunkWidth = defaultChunkWidth;
        this.defaultBlockWidth = defaultBlockWidth;
        this.defaultHalfExtent = defaultHalfExtent;
    }

    public String displayName() {
        return displayName;
    }

    public int defaultChunkWidth() {
        return defaultChunkWidth;
    }

    public int defaultBlockWidth() {
        return defaultBlockWidth;
    }

    public int defaultHalfExtent() {
        return defaultHalfExtent;
    }

    /**
     * Returns the configured total territory width in blocks (falling back to default when server config is unloaded).
     */
    public int configuredBlockWidth() {
        return Config.getTierBlockWidth(this);
    }

    /**
     * Returns half of the configured territory block width for centered {@code [center - r .. center + r]} bounds.
     */
    public int configuredHalfExtent() {
        return Math.max(8, configuredBlockWidth() / 2);
    }

    public int configuredChunkWidth() {
        return Math.max(1, (int) Math.ceil(configuredBlockWidth() / 16.0));
    }

    public Optional<SettlementTier> nextTier() {
        int nextIdx = ordinal() + 1;
        SettlementTier[] all = values();
        return nextIdx < all.length ? Optional.of(all[nextIdx]) : Optional.empty();
    }

    public boolean isMaxTier() {
        return ordinal() == values().length - 1;
    }

    public static SettlementTier fromString(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("SettlementTier must not be null or blank");
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        try {
            return SettlementTier.valueOf(normalized);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unknown SettlementTier '" + raw + "'", ex);
        }
    }
}
