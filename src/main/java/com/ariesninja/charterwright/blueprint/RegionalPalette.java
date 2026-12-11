package com.ariesninja.charterwright.blueprint;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * Offline structural material themes selectable in the Architect's Blueprint Book and City Planner.
 * Standard palettes are always available; resource-pack-gated palettes appear dynamically when
 * their corresponding built-in pack is enabled on the client.
 */
public enum RegionalPalette {
    DEFAULT("Default", null),
    OAK_COBBLE("Oak & Cobble", null),
    SPRUCE_DEEPSLATE("Spruce & Deepslate", null),
    BIRCH_SANDSTONE("Birch & Sandstone", null),
    DARK_OAK_STONE_BRICK("Dark Oak & Stone Brick", null),
    CHERRY_CALCITE("Cherry & Calcite", null),
    MANGROVE_COPPER("Mangrove & Copper", null),
    ACACIA_TERRACOTTA("Acacia & Terracotta", null),
    BAMBOO_PURPUR("Bamboo & Purpur", null),
    WARPED_PRISMARINE("Warped & Prismarine", null),
    CRIMSON_BLACKSTONE("Crimson & Blackstone", null),
    PROGRAMMER_ART_HERITAGE("Classic Heritage", "programmer_art"),
    HIGH_CONTRAST_CITADEL("High-Contrast Citadel", "high_contrast"),
    WINTER_DROP_FROST("Winter Frostwood", "winter_drop"),
    TRADE_REBALANCE_GUILD("Merchant Guildhall", "trade_rebalance");

    private final String displayName;
    @Nullable
    private final String requiredPackId;

    RegionalPalette(String displayName, @Nullable String requiredPackId) {
        this.displayName = displayName;
        this.requiredPackId = requiredPackId;
    }

    public String displayName() {
        return displayName;
    }

    @Nullable
    public String requiredResourcePackId() {
        return requiredPackId;
    }

    public boolean isPackGated() {
        return requiredPackId != null;
    }

    public boolean isAvailableForPacks(@Nullable Collection<String> enabledPackIds) {
        if (requiredPackId == null) {
            return true;
        }
        if (enabledPackIds == null || enabledPackIds.isEmpty()) {
            return false;
        }
        String target = requiredPackId.toLowerCase(Locale.ROOT);
        for (String packId : enabledPackIds) {
            if (packId == null || packId.isBlank()) {
                continue;
            }
            String normalized = packId.trim().toLowerCase(Locale.ROOT);
            if (normalized.equals(target)
                    || normalized.endsWith(":" + target)
                    || normalized.endsWith("/" + target)) {
                return true;
            }
        }
        return false;
    }

    public static List<RegionalPalette> standardPalettes() {
        return Arrays.stream(values())
                .filter(p -> !p.isPackGated())
                .toList();
    }

    public static List<RegionalPalette> availableForPacks(@Nullable Collection<String> enabledPackIds) {
        return Arrays.stream(values())
                .filter(p -> p.isAvailableForPacks(enabledPackIds))
                .toList();
    }

    public static RegionalPalette nextAvailable(
            @Nullable RegionalPalette current,
            @Nullable Collection<String> enabledPackIds
    ) {
        List<RegionalPalette> available = availableForPacks(enabledPackIds);
        if (available.isEmpty()) {
            return DEFAULT;
        }
        int idx = current != null ? available.indexOf(current) : -1;
        return available.get((idx + 1) % available.size());
    }

    public RegionalPalette next() {
        List<RegionalPalette> standard = standardPalettes();
        int idx = standard.indexOf(this);
        if (idx < 0) {
            return DEFAULT;
        }
        return standard.get((idx + 1) % standard.size());
    }

    public static RegionalPalette fromString(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        for (RegionalPalette palette : values()) {
            if (palette.name().equals(normalized) || palette.displayName.equalsIgnoreCase(raw.trim())) {
                return palette;
            }
        }
        return DEFAULT;
    }
}
