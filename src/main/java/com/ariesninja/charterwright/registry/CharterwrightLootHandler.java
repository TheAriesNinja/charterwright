package com.ariesninja.charterwright.registry;

import com.ariesninja.charterwright.Charterwright;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Set;

/**
 * Defines Charterwright Survival loot-table injection metadata backed by NeoForge
 * {@code AddTableLootModifier} global loot modifiers for the Spawn Bonus Chest and vanilla Village chests.
 */
public final class CharterwrightLootHandler {

    public static final ResourceLocation BONUS_CHEST_TARGET =
            ResourceLocation.withDefaultNamespace("chests/spawn_bonus_chest");

    public static final Set<ResourceLocation> VILLAGE_CHEST_TARGETS = Set.of(
            ResourceLocation.withDefaultNamespace("chests/village/village_plains_house"),
            ResourceLocation.withDefaultNamespace("chests/village/village_mason"),
            ResourceLocation.withDefaultNamespace("chests/village/village_cartographer"),
            ResourceLocation.withDefaultNamespace("chests/village/village_armorer"),
            ResourceLocation.withDefaultNamespace("chests/village/village_town_center")
    );

    public static final ResourceLocation BONUS_CHEST_SUBTABLE =
            ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "chests/bonus_chest_starter");

    public static final ResourceLocation VILLAGE_STARTER_SUBTABLE =
            ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "chests/village_starter_loot");

    public static final List<String> GLM_ENTRY_PATHS = List.of(
            "charterwright:spawn_bonus_chest",
            "charterwright:village_chests"
    );

    private CharterwrightLootHandler() {
    }
}
