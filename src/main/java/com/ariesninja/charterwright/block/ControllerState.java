package com.ariesninja.charterwright.block;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * Lifecycle state machine for {@link ConstructionControllerBlockEntity}.
 */
public enum ControllerState {
    IDLE("Idle"),
    SITE_PREP("Preparing Site"),
    BUILDING("Building"),
    WAITING_FOR_RESOURCES("Waiting for Resources"),
    DECONSTRUCTING("Deconstructing"),
    COMPLETED("Completed"),
    CANCELLED("Cancelled");

    private final String displayName;

    ControllerState(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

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
