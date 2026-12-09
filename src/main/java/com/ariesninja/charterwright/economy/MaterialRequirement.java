package com.ariesninja.charterwright.economy;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.Objects;

/**
 * Immutable pair representing a required survival {@link Item} and positive quantity.
 */
public record MaterialRequirement(Item item, int count) {

    public MaterialRequirement {
        Objects.requireNonNull(item, "item");
        if (item == Items.AIR) {
            throw new IllegalArgumentException("MaterialRequirement item must not be Items.AIR");
        }
        if (count <= 0) {
            throw new IllegalArgumentException("MaterialRequirement count must be positive, got " + count);
        }
    }
}
