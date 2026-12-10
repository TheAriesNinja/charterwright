package com.ariesninja.charterwright.zone;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * Lifecycle status for structures tracked inside a paired Civic Core zone or City Planner zone.
 */
public enum ZoneStructureStatus {
    QUEUED("Queued"),
    SITE_PREP("Site Prep"),
    BUILDING("Building"),
    WAITING_FOR_RESOURCES("Waiting for Resources"),
    COMPLETED("Completed"),
    DECONSTRUCTING("Deconstructing"),
    CANCELLED("Cancelled");

    private final String displayName;

    ZoneStructureStatus(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    public boolean isInProgress() {
        return this == QUEUED || this == SITE_PREP || this == BUILDING
                || this == WAITING_FOR_RESOURCES || this == DECONSTRUCTING;
    }

    public boolean isOccupant() {
        return this != CANCELLED && this != DECONSTRUCTING;
    }

    public static ZoneStructureStatus fromString(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return QUEUED;
        }
        String norm = raw.trim().toUpperCase(Locale.ROOT);
        for (ZoneStructureStatus status : values()) {
            if (status.name().equals(norm) || status.displayName.toUpperCase(Locale.ROOT).equals(norm)) {
                return status;
            }
        }
        return QUEUED;
    }
}
