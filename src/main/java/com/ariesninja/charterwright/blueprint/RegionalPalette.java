package com.ariesninja.charterwright.blueprint;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * Offline structural material themes selectable in the Architect's Blueprint Book.
 * Remaps structural walls, roofs, floors, and trim while leaving functional interior blocks intact.
 */
public enum RegionalPalette {
    DEFAULT("Default"),
    OAK_COBBLE("Oak & Cobble"),
    SPRUCE_DEEPSLATE("Spruce & Deepslate"),
    BIRCH_SANDSTONE("Birch & Sandstone"),
    DARK_OAK_STONE_BRICK("Dark Oak & Stone Brick"),
    CHERRY_CALCITE("Cherry & Calcite"),
    MANGROVE_COPPER("Mangrove & Copper"),
    ACACIA_TERRACOTTA("Acacia & Terracotta"),
    BAMBOO_PURPUR("Bamboo & Purpur"),
    WARPED_PRISMARINE("Warped & Prismarine"),
    CRIMSON_BLACKSTONE("Crimson & Blackstone");

    private final String displayName;

    RegionalPalette(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    public RegionalPalette next() {
        RegionalPalette[] all = values();
        return all[(ordinal() + 1) % all.length];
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
