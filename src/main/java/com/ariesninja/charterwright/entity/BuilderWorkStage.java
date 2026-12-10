package com.ariesninja.charterwright.entity;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * Granular active work stage reported by {@link BuilderNpcEntity} and the Construction Controller.
 */
public enum BuilderWorkStage {
    IDLE("Idle"),
    CLEARING("Clearing"),
    FOUNDATION("Foundation"),
    BUILDING("Building"),
    FURNISHING("Furnishing"),
    DECONSTRUCTING("Deconstructing");

    private final String displayName;

    BuilderWorkStage(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    public static BuilderWorkStage fromString(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return IDLE;
        }
        try {
            return BuilderWorkStage.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return IDLE;
        }
    }
}
