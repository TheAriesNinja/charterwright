package com.ariesninja.charterwright.block;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * Lifecycle state machine for {@link ConstructionControllerBlockEntity}.
 */
public enum ControllerState {
    IDLE,
    BUILDING,
    WAITING_FOR_RESOURCES,
    COMPLETED,
    CANCELLED;

    public static ControllerState fromString(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return IDLE;
        }
        try {
            return ControllerState.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return IDLE;
        }
    }
}
