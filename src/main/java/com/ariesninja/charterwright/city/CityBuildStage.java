package com.ariesninja.charterwright.city;

/**
 * Ordered execution stages for {@link CityBuildQueueManager}.
 */
public enum CityBuildStage {
    SITE_PREP("Site Prep"),
    ROADS_AND_LAMPS("Roads & Streetlamps"),
    CORE_LANDMARKS("Core & Civic Landmarks"),
    SECONDARY_BUILDINGS("Secondary & Residential Buildings"),
    COMPLETED("Completed"),
    CANCELLED("Cancelled");

    private final String displayName;

    CityBuildStage(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    public boolean isTerminal() {
        return this == COMPLETED || this == CANCELLED;
    }
}
