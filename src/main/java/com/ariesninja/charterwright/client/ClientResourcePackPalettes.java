package com.ariesninja.charterwright.client;

import com.ariesninja.charterwright.blueprint.RegionalPalette;
import net.minecraft.client.Minecraft;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.List;

/**
 * Client-side resolver for {@link RegionalPalette} availability based on the player's
 * currently enabled resource packs (vanilla, mod resources, and optional built-in packs).
 */
public final class ClientResourcePackPalettes {

    private ClientResourcePackPalettes() {
    }

    public static Collection<String> getEnabledPackIds() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getResourcePackRepository() == null) {
            return List.of();
        }
        return mc.getResourcePackRepository().getSelectedIds();
    }

    public static List<RegionalPalette> getAvailablePalettes() {
        return RegionalPalette.availableForPacks(getEnabledPackIds());
    }

    public static boolean isAvailable(@Nullable RegionalPalette palette) {
        return palette != null && palette.isAvailableForPacks(getEnabledPackIds());
    }

    public static RegionalPalette nextPalette(@Nullable RegionalPalette current) {
        return RegionalPalette.nextAvailable(current, getEnabledPackIds());
    }
}
