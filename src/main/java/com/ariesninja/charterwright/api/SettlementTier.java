package com.ariesninja.charterwright.api;

import com.ariesninja.charterwright.Config;

import javax.annotation.Nullable;
import java.util.Locale;
import java.util.Optional;

/**
 * Settlement progression tiers with configurable square XZ territory footprints.
 */
public enum SettlementTier {
    OUTPOST("Outpost", 3, 48, 24, 1, 12, 0.35D, 4),
    HAMLET("Hamlet", 5, 80, 40, 2, 16, 0.60D, 8),
    VILLAGE("Village", 7, 112, 56, 4, 20, 0.85D, 14),
    TOWN("Town", 9, 144, 72, 6, 24, 1.00D, 24);

    private final String displayName;
    private final int defaultChunkWidth;
    private final int defaultBlockWidth;
    private final int defaultHalfExtent;
    private final int defaultMaxConcurrentBuilders;
    private final int defaultMaxBlueprintFootprint;
    private final double defaultHostileSpawnReduction;
    private final int defaultMaxResidents;

    SettlementTier(
            String displayName,
            int defaultChunkWidth,
            int defaultBlockWidth,
            int defaultHalfExtent,
            int defaultMaxConcurrentBuilders,
            int defaultMaxBlueprintFootprint,
            double defaultHostileSpawnReduction,
            int defaultMaxResidents
    ) {
        this.displayName = displayName;
        this.defaultChunkWidth = defaultChunkWidth;
        this.defaultBlockWidth = defaultBlockWidth;
        this.defaultHalfExtent = defaultHalfExtent;
        this.defaultMaxConcurrentBuilders = defaultMaxConcurrentBuilders;
        this.defaultMaxBlueprintFootprint = defaultMaxBlueprintFootprint;
        this.defaultHostileSpawnReduction = defaultHostileSpawnReduction;
        this.defaultMaxResidents = defaultMaxResidents;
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

    public int defaultMaxConcurrentBuilders() {
        return defaultMaxConcurrentBuilders;
    }

    public int defaultMaxBlueprintFootprint() {
        return defaultMaxBlueprintFootprint;
    }

    public double defaultHostileSpawnReduction() {
        return defaultHostileSpawnReduction;
    }

    public int defaultMaxResidents() {
        return defaultMaxResidents;
    }

    public int configuredMaxConcurrentBuilders() {
        return Config.getTierMaxConcurrentBuilders(this);
    }

    public int configuredMaxBlueprintFootprint() {
        return Config.getTierMaxBlueprintFootprint(this);
    }

    public double configuredHostileSpawnReduction() {
        return Config.getTierHostileSpawnReduction(this);
    }

    public int configuredMaxResidents() {
        return Config.getTierMaxResidents(this);
    }

    public String formatPerksSummary() {
        int reductionPct = (int) Math.round(configuredHostileSpawnReduction() * 100.0D);
        int maxScale = configuredMaxBlueprintFootprint();
        return "Max Builders: " + configuredMaxConcurrentBuilders()
                + ", Max Blueprint: " + maxScale + "x" + maxScale
                + ", Hostile Spawn Reduction: " + reductionPct + "%"
                + ", Max Residents: " + configuredMaxResidents();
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
