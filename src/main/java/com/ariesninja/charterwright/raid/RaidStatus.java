package com.ariesninja.charterwright.raid;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * Lifecycle state for a settlement raid in {@link RaidRecord}.
 */
public enum RaidStatus {
    IDLE("Idle"),
    WARNING("Warning"),
    ACTIVE("Active"),
    VICTORY("Victory"),
    DEFEATED("Defeated");

    private final String displayName;

    RaidStatus(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    public boolean isOngoing() {
        return this == WARNING || this == ACTIVE;
    }

    public boolean isTerminal() {
        return this == VICTORY || this == DEFEATED;
    }

    public static RaidStatus fromString(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return IDLE;
        }
        String norm = raw.trim().toUpperCase(Locale.ROOT);
        for (RaidStatus s : values()) {
            if (s.name().equals(norm)) {
                return s;
            }
        }
        return IDLE;
    }
}
