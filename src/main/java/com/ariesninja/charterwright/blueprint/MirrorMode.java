package com.ariesninja.charterwright.blueprint;

import net.minecraft.world.level.block.Mirror;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * Axis-aligned horizontal mirror mode for Charterwright blueprints.
 */
public enum MirrorMode {
    NONE("none", Mirror.NONE),
    X("x", Mirror.FRONT_BACK),
    Z("z", Mirror.LEFT_RIGHT);

    private final String serializedName;
    private final Mirror vanillaMirror;

    MirrorMode(String serializedName, Mirror vanillaMirror) {
        this.serializedName = serializedName;
        this.vanillaMirror = vanillaMirror;
    }

    public String serializedName() {
        return serializedName;
    }

    public Mirror toVanillaMirror() {
        return vanillaMirror;
    }

    public MirrorMode next() {
        MirrorMode[] all = values();
        return all[(ordinal() + 1) % all.length];
    }

    public static MirrorMode fromVanillaMirror(@Nullable Mirror mirror) {
        if (mirror == null) {
            return NONE;
        }
        return switch (mirror) {
            case FRONT_BACK -> X;
            case LEFT_RIGHT -> Z;
            case NONE -> NONE;
        };
    }

    public static MirrorMode fromString(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return NONE;
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "X", "FRONT_BACK" -> X;
            case "Z", "LEFT_RIGHT" -> Z;
            default -> NONE;
        };
    }
}
