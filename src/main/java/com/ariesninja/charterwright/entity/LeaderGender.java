package com.ariesninja.charterwright.entity;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * Presentation gender for settlement leaders, controlling title inflection
 * and rank-specific outfit texture selection.
 */
public enum LeaderGender {
    MALE("male"),
    FEMALE("female");

    private final String textureSuffix;

    LeaderGender(String textureSuffix) {
        this.textureSuffix = textureSuffix;
    }

    public String textureSuffix() {
        return textureSuffix;
    }

    public LeaderGender toggle() {
        return this == MALE ? FEMALE : MALE;
    }

    public static LeaderGender fromString(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return MALE;
        }
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        if (norm.equals("f") || norm.equals("female") || norm.equals("woman") || norm.equals("lady")) {
            return FEMALE;
        }
        return MALE;
    }
}
