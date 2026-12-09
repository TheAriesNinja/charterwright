package com.ariesninja.charterwright.entity;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * Operational states for {@link BuilderNpcEntity}.
 */
public enum BuilderState {
    IDLE,
    MOVING_TO_SITE,
    WORKING,
    WAITING_FOR_RESOURCES,
    RETURNING_HOME;

    public static BuilderState fromString(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return IDLE;
        }
        try {
            return BuilderState.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return IDLE;
        }
    }
}
