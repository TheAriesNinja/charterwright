package com.ariesninja.charterwright.entity;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * Patrol behavior posture for manually spawned or assigned guards.
 */
public enum GuardPosture {
    PATROL_POST("Patrol Post"),
    HOLD_POSITION("Hold Position");

    private final String displayName;

    GuardPosture(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    public GuardPosture toggle() {
        return this == PATROL_POST ? HOLD_POSITION : PATROL_POST;
    }

    public static GuardPosture fromString(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return PATROL_POST;
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "HOLD_POSITION", "HOLD", "STAND" -> HOLD_POSITION;
            default -> PATROL_POST;
        };
    }
}
