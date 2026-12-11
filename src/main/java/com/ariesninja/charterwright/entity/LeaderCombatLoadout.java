package com.ariesninja.charterwright.entity;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.armortrim.TrimMaterial;
import net.minecraft.world.item.armortrim.TrimMaterials;
import net.minecraft.world.item.armortrim.TrimPattern;
import net.minecraft.world.item.armortrim.TrimPatterns;

import javax.annotation.Nullable;
import java.util.Objects;

/**
 * Combat gear, armor trim/banner aesthetics, and attribute progression for {@link SettlementLeaderEntity},
 * scaling distinctly across all 10 nobility ranks while keeping {@code 0.0f} drop chances.
 */
public record LeaderCombatLoadout(
        LeaderRank rank,
        double maxHealth,
        double attackDamage,
        double armor,
        Item mainHand,
        @Nullable Item offHand,
        Item helmet,
        Item chestplate,
        Item leggings,
        Item boots,
        ResourceKey<TrimPattern> trimPattern,
        ResourceKey<TrimMaterial> trimMaterial,
        DyeColor bannerColor,
        int armorTintRgb
) {
    public LeaderCombatLoadout(
            LeaderRank rank,
            double maxHealth,
            double attackDamage,
            double armor,
            Item mainHand,
            @Nullable Item offHand,
            Item helmet,
            Item chestplate,
            Item leggings,
            Item boots
    ) {
        this(rank, maxHealth, attackDamage, armor, mainHand, offHand, helmet, chestplate, leggings, boots,
                TrimPatterns.SENTRY, TrimMaterials.EMERALD, DyeColor.GREEN, 0x2D6A4F);
    }

    public LeaderCombatLoadout {
        Objects.requireNonNull(rank, "rank");
        Objects.requireNonNull(mainHand, "mainHand");
        Objects.requireNonNull(helmet, "helmet");
        Objects.requireNonNull(chestplate, "chestplate");
        Objects.requireNonNull(leggings, "leggings");
        Objects.requireNonNull(boots, "boots");
        trimPattern = trimPattern != null ? trimPattern : TrimPatterns.SENTRY;
        trimMaterial = trimMaterial != null ? trimMaterial : TrimMaterials.EMERALD;
        bannerColor = bannerColor != null ? bannerColor : DyeColor.WHITE;
    }

    public static LeaderCombatLoadout forRank(@Nullable LeaderRank rank) {
        LeaderRank safe = rank != null ? rank : LeaderRank.LORD;
        return switch (safe) {
            case LORD -> new LeaderCombatLoadout(
                    safe, 26.0D, 5.0D, 2.0D,
                    Items.IRON_SWORD, null,
                    Items.AIR, Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, Items.LEATHER_BOOTS,
                    TrimPatterns.SENTRY, TrimMaterials.EMERALD, DyeColor.GREEN, 0x2D6A4F
            );
            case KNIGHT -> new LeaderCombatLoadout(
                    safe, 30.0D, 6.0D, 4.0D,
                    Items.IRON_AXE, Items.SHIELD,
                    Items.CHAINMAIL_HELMET, Items.CHAINMAIL_CHESTPLATE, Items.CHAINMAIL_LEGGINGS, Items.IRON_BOOTS,
                    TrimPatterns.COAST, TrimMaterials.IRON, DyeColor.LIGHT_GRAY, 0x9CA3AF
            );
            case BARON -> new LeaderCombatLoadout(
                    safe, 32.0D, 6.5D, 5.0D,
                    Items.IRON_SWORD, Items.SHIELD,
                    Items.AIR, Items.IRON_CHESTPLATE, Items.LEATHER_LEGGINGS, Items.IRON_BOOTS,
                    TrimPatterns.VEX, TrimMaterials.COPPER, DyeColor.BROWN, 0x7C3F23
            );
            case VISCOUNT -> new LeaderCombatLoadout(
                    safe, 36.0D, 7.0D, 6.0D,
                    Items.GOLDEN_SWORD, Items.SHIELD,
                    Items.AIR, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.CHAINMAIL_BOOTS,
                    TrimPatterns.DUNE, TrimMaterials.DIAMOND, DyeColor.CYAN, 0x0E7490
            );
            case COUNT -> new LeaderCombatLoadout(
                    safe, 40.0D, 7.5D, 8.0D,
                    Items.TRIDENT, Items.SHIELD,
                    Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS,
                    TrimPatterns.WARD, TrimMaterials.LAPIS, DyeColor.BLUE, 0x1D4ED8
            );
            case MARQUESS -> new LeaderCombatLoadout(
                    safe, 44.0D, 8.0D, 9.0D,
                    Items.DIAMOND_AXE, Items.SHIELD,
                    Items.IRON_HELMET, Items.DIAMOND_CHESTPLATE, Items.IRON_LEGGINGS, Items.DIAMOND_BOOTS,
                    TrimPatterns.SNOUT, TrimMaterials.REDSTONE, DyeColor.RED, 0x991B1B
            );
            case PRINCE -> new LeaderCombatLoadout(
                    safe, 48.0D, 8.5D, 10.0D,
                    Items.DIAMOND_SWORD, Items.SHIELD,
                    Items.GOLDEN_HELMET, Items.DIAMOND_CHESTPLATE, Items.LEATHER_LEGGINGS, Items.GOLDEN_BOOTS,
                    TrimPatterns.EYE, TrimMaterials.GOLD, DyeColor.WHITE, 0xF3F4F6
            );
            case DUKE -> new LeaderCombatLoadout(
                    safe, 52.0D, 9.0D, 12.0D,
                    Items.NETHERITE_AXE, Items.SHIELD,
                    Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS,
                    TrimPatterns.SPIRE, TrimMaterials.AMETHYST, DyeColor.PURPLE, 0x6B21A8
            );
            case KING -> new LeaderCombatLoadout(
                    safe, 56.0D, 10.0D, 14.0D,
                    Items.NETHERITE_SWORD, Items.SHIELD,
                    Items.GOLDEN_HELMET, Items.NETHERITE_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.GOLDEN_BOOTS,
                    TrimPatterns.SILENCE, TrimMaterials.GOLD, DyeColor.YELLOW, 0xD97706
            );
            case EMPEROR -> new LeaderCombatLoadout(
                    safe, 60.0D, 11.0D, 16.0D,
                    Items.NETHERITE_SWORD, Items.TOTEM_OF_UNDYING,
                    Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS,
                    TrimPatterns.RIB, TrimMaterials.AMETHYST, DyeColor.MAGENTA, 0x581C87
            );
        };
    }
}
