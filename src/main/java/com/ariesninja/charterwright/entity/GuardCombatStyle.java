package com.ariesninja.charterwright.entity;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * Combat role of a Charterwright settlement or spawned guard.
 */
public enum GuardCombatStyle {
    MELEE("Swordsman"),
    RANGED("Archer"),
    BATTLEMAGE("Battlemage");

    private final String displayName;

    GuardCombatStyle(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    public static GuardCombatStyle fromString(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return MELEE;
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "RANGED", "ARCHER", "BOW", "CROSSBOW" -> RANGED;
            case "BATTLEMAGE", "ARCANIST", "MAGE", "WIZARD" -> BATTLEMAGE;
            default -> MELEE;
        };
    }
}
