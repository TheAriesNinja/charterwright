package com.ariesninja.charterwright.entity;

import com.ariesninja.charterwright.api.SettlementTier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import javax.annotation.Nullable;
import java.util.Objects;

/**
 * Deterministic tier-scaled equipment and attribute loadouts for {@link GuardNpcEntity}
 * plus Charter Stone garrison composition counts.
 */
public record GuardLoadout(
        SettlementTier tier,
        GuardCombatStyle combatStyle,
        double maxHealth,
        double attackDamage,
        Item mainHand,
        @Nullable Item offHand,
        Item helmet,
        Item chestplate,
        Item leggings,
        Item boots
) {
    public GuardLoadout {
        tier = tier == null ? SettlementTier.OUTPOST : tier;
        combatStyle = combatStyle == null ? GuardCombatStyle.MELEE : combatStyle;
        Objects.requireNonNull(mainHand, "mainHand");
        Objects.requireNonNull(helmet, "helmet");
        Objects.requireNonNull(chestplate, "chestplate");
        Objects.requireNonNull(leggings, "leggings");
        Objects.requireNonNull(boots, "boots");
    }

    public static int garrisonTotal(SettlementTier tier) {
        if (tier == null) {
            return 2;
        }
        return switch (tier) {
            case OUTPOST -> 2;
            case HAMLET -> 4;
            case VILLAGE -> 6;
            case TOWN -> 8;
        };
    }

    public static int garrisonMeleeCount(SettlementTier tier) {
        if (tier == null) {
            return 2;
        }
        return switch (tier) {
            case OUTPOST -> 2;
            case HAMLET -> 4;
            case VILLAGE -> 4;
            case TOWN -> 6;
        };
    }

    public static int garrisonRangedCount(SettlementTier tier) {
        return Math.max(0, garrisonTotal(tier) - garrisonMeleeCount(tier));
    }

    public static GuardCombatStyle combatStyleForSlot(SettlementTier tier, int slotIndex) {
        return slotIndex < garrisonMeleeCount(tier) ? GuardCombatStyle.MELEE : GuardCombatStyle.RANGED;
    }

    public static double maxHealthForTier(SettlementTier tier) {
        if (tier == null) {
            return 20.0D;
        }
        return switch (tier) {
            case OUTPOST -> 20.0D;
            case HAMLET -> 26.0D;
            case VILLAGE -> 34.0D;
            case TOWN -> 44.0D;
        };
    }

    public static GuardLoadout forTier(SettlementTier tier, @Nullable GuardCombatStyle requestedStyle) {
        SettlementTier effectiveTier = tier == null ? SettlementTier.OUTPOST : tier;
        boolean wantRanged = requestedStyle == GuardCombatStyle.RANGED
                && (effectiveTier == SettlementTier.VILLAGE || effectiveTier == SettlementTier.TOWN);
        GuardCombatStyle actualStyle = wantRanged ? GuardCombatStyle.RANGED : GuardCombatStyle.MELEE;

        return switch (effectiveTier) {
            case OUTPOST -> new GuardLoadout(
                    SettlementTier.OUTPOST,
                    GuardCombatStyle.MELEE,
                    20.0D,
                    4.0D,
                    Items.WOODEN_SWORD,
                    null,
                    Items.LEATHER_HELMET,
                    Items.LEATHER_CHESTPLATE,
                    Items.LEATHER_LEGGINGS,
                    Items.LEATHER_BOOTS
            );
            case HAMLET -> new GuardLoadout(
                    SettlementTier.HAMLET,
                    GuardCombatStyle.MELEE,
                    26.0D,
                    5.0D,
                    Items.STONE_SWORD,
                    Items.SHIELD,
                    Items.CHAINMAIL_HELMET,
                    Items.CHAINMAIL_CHESTPLATE,
                    Items.LEATHER_LEGGINGS,
                    Items.LEATHER_BOOTS
            );
            case VILLAGE -> new GuardLoadout(
                    SettlementTier.VILLAGE,
                    actualStyle,
                    34.0D,
                    6.5D,
                    actualStyle == GuardCombatStyle.RANGED ? Items.BOW : Items.IRON_SWORD,
                    actualStyle == GuardCombatStyle.RANGED ? null : Items.SHIELD,
                    Items.IRON_HELMET,
                    Items.IRON_CHESTPLATE,
                    Items.IRON_LEGGINGS,
                    Items.IRON_BOOTS
            );
            case TOWN -> new GuardLoadout(
                    SettlementTier.TOWN,
                    actualStyle,
                    44.0D,
                    8.0D,
                    actualStyle == GuardCombatStyle.RANGED ? Items.CROSSBOW : Items.DIAMOND_SWORD,
                    actualStyle == GuardCombatStyle.RANGED ? null : Items.SHIELD,
                    Items.DIAMOND_HELMET,
                    Items.DIAMOND_CHESTPLATE,
                    Items.IRON_LEGGINGS,
                    Items.IRON_BOOTS
            );
        };
    }

    public String describeSummary() {
        String weapon = mainHand.getDescription().getString() + (offHand != null ? " + Shield" : "");
        return tier.displayName() + " Guard (" + ((int) maxHealth) + " HP | " + weapon + ")";
    }
}
