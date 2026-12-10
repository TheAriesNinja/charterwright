package com.ariesninja.charterwright.entity;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.BlastFurnaceBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BrewingStandBlock;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.SmithingTableBlock;
import net.minecraft.world.level.block.SmokerBlock;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Themed resident and guard NPC roles spawned for completed Charterwright buildings.
 */
public enum SettlerRole {
    GUARD("Guard", true),
    BLACKSMITH("Blacksmith", false),
    INNKEEPER("Innkeeper", false),
    BAKER("Baker", false),
    FARMER("Farmer", false),
    MERCHANT("Merchant", false),
    SCHOLAR("Scholar", false),
    APOTHECARY("Apothecary", false),
    WOODCUTTER("Woodcutter", false),
    HUNTER("Hunter", false),
    VILLAGER("Settler", false);

    private final String displayName;
    private final boolean guard;

    SettlerRole(String displayName, boolean guard) {
        this.displayName = displayName;
        this.guard = guard;
    }

    public String displayName() {
        return displayName;
    }

    public boolean isGuard() {
        return guard;
    }

    public static SettlerRole fromString(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return VILLAGER;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        for (SettlerRole value : values()) {
            if (value.name().equals(normalized) || value.displayName.toUpperCase(Locale.ROOT).equals(normalized)) {
                return value;
            }
        }
        return VILLAGER;
    }

    public static SettlerRole resolveForBlueprint(BlueprintDefinition blueprint) {
        Objects.requireNonNull(blueprint, "blueprint");
        return resolveForBlueprint(blueprint.id(), blueprint.displayName(), blueprint.blocks());
    }

    public static SettlerRole resolveForBlueprint(
            @Nullable ResourceLocation id,
            @Nullable String displayName,
            @Nullable Map<BlockPos, BlockState> blocks
    ) {
        String keyText = ((id != null ? id.getPath() : "") + " " + (displayName != null ? displayName : ""))
                .toLowerCase(Locale.ROOT);

        if (containsAny(keyText, "watchpost", "guard", "tower", "gatehouse", "barracks", "castle", "keep", "fort")) {
            return GUARD;
        }
        if (containsAny(keyText, "blacksmith", "forge", "smithy")) {
            return BLACKSMITH;
        }
        if (containsAny(keyText, "tavern", "inn")) {
            return INNKEEPER;
        }
        if (containsAny(keyText, "bakery", "mill")) {
            return BAKER;
        }
        if (containsAny(keyText, "farm", "barn", "granary", "silo", "stable")) {
            return FARMER;
        }
        if (containsAny(keyText, "market", "depot", "storage", "warehouse")) {
            return MERCHANT;
        }
        if (containsAny(keyText, "apothecary", "alchemy", "brew")) {
            return APOTHECARY;
        }
        if (containsAny(keyText, "library", "archive", "chapel", "guildhall", "manor", "charter_hall")) {
            return SCHOLAR;
        }
        if (containsAny(keyText, "woodcutter", "lumber")) {
            return WOODCUTTER;
        }
        if (containsAny(keyText, "hunter", "lodge")) {
            return HUNTER;
        }

        if (blocks != null) {
            for (BlockState state : blocks.values()) {
                Block block = state.getBlock();
                if (block instanceof BlastFurnaceBlock || block instanceof SmithingTableBlock || block instanceof AnvilBlock) {
                    return BLACKSMITH;
                }
                if (block instanceof BrewingStandBlock) {
                    return APOTHECARY;
                }
                if (block instanceof LecternBlock || block instanceof EnchantingTableBlock) {
                    return SCHOLAR;
                }
                if (block instanceof SmokerBlock) {
                    return BAKER;
                }
                if (block instanceof ComposterBlock) {
                    return FARMER;
                }
            }
        }
        return VILLAGER;
    }

    /**
     * Resolves the ordered list of resident/guard roles to assign when a building completes.
     */
    public static List<SettlerRole> recommendedSpawnRoles(BlueprintDefinition blueprint) {
        Objects.requireNonNull(blueprint, "blueprint");
        SettlerRole primary = resolveForBlueprint(blueprint);
        String keyText = (blueprint.id().getPath() + " " + blueprint.displayName()).toLowerCase(Locale.ROOT);
        int maxHorizontal = Math.max(blueprint.size().getX(), blueprint.size().getZ());

        if (containsAny(keyText, "barracks", "gatehouse", "castle", "keep", "fort")
                || (primary == GUARD && maxHorizontal >= 16)) {
            return List.of(GUARD, GUARD);
        }
        if (containsAny(keyText, "guildhall", "manor", "market_hall") && primary != GUARD) {
            return List.of(primary, GUARD);
        }
        return List.of(primary);
    }

    private static boolean containsAny(String haystack, String... needles) {
        for (String needle : needles) {
            if (haystack.contains(needle)) {
                return true;
            }
        }
        return false;
    }
}
