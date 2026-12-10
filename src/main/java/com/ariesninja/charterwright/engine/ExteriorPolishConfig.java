package com.ariesninja.charterwright.engine;

/**
 * Configuration toggles controlling optional exterior completion polish for finished buildings.
 */
public record ExteriorPolishConfig(
        boolean enabled,
        boolean streetlamps,
        boolean nameplate,
        boolean perimeterFencing
) {
    public static ExteriorPolishConfig defaults() {
        return new ExteriorPolishConfig(true, true, true, true);
    }

    public static ExteriorPolishConfig disabled() {
        return new ExteriorPolishConfig(false, false, false, false);
    }
}
