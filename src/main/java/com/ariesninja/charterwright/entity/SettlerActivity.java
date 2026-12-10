package com.ariesninja.charterwright.entity;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * Daily routine and defense activity state for {@link SettlerNpcEntity}.
 */
public enum SettlerActivity {
    IDLE("Idle"),
    WORKING("Working"),
    RESTING("Resting"),
    SOCIALIZING("Socializing"),
    PATROLLING("Patrolling"),
    DEFENDING("Defending");

    private final String displayName;

    SettlerActivity(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    public static SettlerActivity fromString(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return IDLE;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        for (SettlerActivity value : values()) {
            if (value.name().equals(normalized) || value.displayName.toUpperCase(Locale.ROOT).equals(normalized)) {
                return value;
            }
        }
        return IDLE;
    }
}
