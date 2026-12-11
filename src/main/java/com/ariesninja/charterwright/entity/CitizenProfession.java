package com.ariesninja.charterwright.entity;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.economy.CitizenEconomyService;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * 10 functional townsfolk professions for {@link SettlementCitizenEntity}, defining tier-scaled
 * settlement rosters, building-type bindings, distinct skins, and curated Survival trade offers.
 */
public enum CitizenProfession {
    WOODCUTTER("woodcutter", "Woodcutter", List.of("woodcutter_shack", "storage_shed", "timber_cabin")),
    HUNTER("hunter", "Hunter", List.of("hunter_cabin", "watchpost_starter")),
    FARMER("farmer", "Farmer", List.of("farmhouse_barn", "granary_silo", "city_granary_mill")),
    BAKER("baker", "Baker", List.of("bakery_mill")),
    BLACKSMITH("blacksmith", "Blacksmith", List.of("blacksmith_forge", "city_grand_foundry")),
    ALCHEMIST("alchemist", "Alchemist", List.of("apothecary_shop", "city_royal_apothecary", "herbalist_greenhouse")),
    INNKEEPER("innkeeper", "Innkeeper", List.of("tavern_inn", "cozy_tavern")),
    MERCHANT("merchant", "Merchant", List.of("market_hall", "supply_depot", "city_artisan_bazaar", "city_civic_forum")),
    SCRIBE("scribe", "Scribe", List.of("library_archive", "grand_library", "charter_hall", "city_civic_forum")),
    STABLEMASTER("stablemaster", "Stablemaster", List.of("stables_yard")),
    HERDER("herder", "Herder", List.of("city_cattle_farm", "cattle_farm", "stables_yard", "farmhouse_barn")),
    MASON("mason", "Mason", List.of("stonemason_workshop", "city_grand_foundry", "stone_quarry", "supply_depot", "storage_shed")),
    RESIDENT("resident", "Resident", List.of("city_townhouse", "duplex_cottage", "boarding_house", "courtyard_villa", "cottage_oak", "timber_cabin")),
    FIRE_WARDEN("fire_warden", "Fire Warden", List.of("guard_tower", "gatehouse_fort", "city_civic_guildhall", "city_public_bathhouse"));

    private final String id;
    private final String displayName;
    private final List<String> preferredTemplates;

    CitizenProfession(String id, String displayName, List<String> preferredTemplates) {
        this.id = id;
        this.displayName = displayName;
        this.preferredTemplates = preferredTemplates;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public List<String> preferredTemplates() {
        return preferredTemplates;
    }

    public boolean isResidentialOnly() {
        return this == RESIDENT;
    }

    public boolean matchesBlueprintPath(@Nullable String blueprintPath) {
        if (blueprintPath == null || blueprintPath.isBlank()) {
            return false;
        }
        String norm = blueprintPath.trim().toLowerCase(Locale.ROOT);
        for (String pref : preferredTemplates) {
            if (norm.contains(pref)) {
                return true;
            }
        }
        return false;
    }

    public record BuildingNpcSpec(@Nullable CitizenProfession citizenProfession, boolean spawnGuard) {
    }

    public static BuildingNpcSpec resolveForSingleBuilding(
            @Nullable ResourceLocation blueprintId,
            @Nullable String displayName
    ) {
        String key = ((blueprintId != null ? blueprintId.getPath() : "")
                + " "
                + (displayName != null ? displayName : "")).toLowerCase(Locale.ROOT);
        if (key.contains("watchpost") || key.contains("barracks") || key.contains("garrison") || key.contains("guard")
                || key.contains("tower") || key.contains("gatehouse") || key.contains("fort") || key.contains("keep")) {
            return new BuildingNpcSpec(null, true);
        }
        if (key.contains("apothecary") || key.contains("alchemy") || key.contains("alchemist")
                || key.contains("herbalist") || key.contains("greenhouse") || key.contains("conservatory")) {
            return new BuildingNpcSpec(ALCHEMIST, false);
        }
        if (key.contains("blacksmith") || key.contains("forge") || key.contains("smithy") || key.contains("foundry")) {
            return new BuildingNpcSpec(BLACKSMITH, false);
        }
        if (key.contains("bakery") || key.contains("baker")) {
            return new BuildingNpcSpec(BAKER, false);
        }
        if (key.contains("cattle") || key.contains("pasture") || key.contains("ranch") || key.contains("herder")) {
            return new BuildingNpcSpec(HERDER, false);
        }
        if (key.contains("crop_farm") || key.contains("farm") || key.contains("barn") || key.contains("granary") || key.contains("silo")) {
            return new BuildingNpcSpec(FARMER, false);
        }
        if (key.contains("mill")) {
            return new BuildingNpcSpec(BAKER, false);
        }
        if (key.contains("quarry") || key.contains("mine") || key.contains("mason")) {
            return new BuildingNpcSpec(MASON, false);
        }
        if (key.contains("woodcutter") || key.contains("lumber")) {
            return new BuildingNpcSpec(WOODCUTTER, false);
        }
        if (key.contains("hunter") || key.contains("lodge")) {
            return new BuildingNpcSpec(HUNTER, false);
        }
        if (key.contains("library") || key.contains("archive") || key.contains("scribe")) {
            return new BuildingNpcSpec(SCRIBE, false);
        }
        if (key.contains("market") || key.contains("merchant") || key.contains("bazaar") || key.contains("forum")
                || key.contains("shop") || key.contains("supply") || key.contains("depot") || key.contains("warehouse")) {
            return new BuildingNpcSpec(MERCHANT, false);
        }
        if (key.contains("inn") || key.contains("tavern")) {
            return new BuildingNpcSpec(INNKEEPER, false);
        }
        if (key.contains("stable")) {
            return new BuildingNpcSpec(STABLEMASTER, false);
        }
        if (key.contains("townhouse") || key.contains("duplex") || key.contains("boarding")
                || key.contains("villa") || key.contains("cottage") || key.contains("cabin")
                || key.contains("residence") || key.contains("housing")) {
            return new BuildingNpcSpec(RESIDENT, false);
        }
        for (CitizenProfession profession : values()) {
            if (blueprintId != null && profession.matchesBlueprintPath(blueprintId.getPath())) {
                return new BuildingNpcSpec(profession, false);
            }
        }
        return new BuildingNpcSpec(WOODCUTTER, false);
    }

    public ResourceLocation textureLocation() {
        return ResourceLocation.fromNamespaceAndPath(
                Charterwright.MODID,
                "textures/entity/citizen/" + id + ".png"
        );
    }

    /**
     * Exact tier-scaled townsfolk roster:
     * Outpost=2, Hamlet=5, Village=8, Town=12, City Planner=14.
     */
    public static List<CitizenProfession> rosterFor(SettlementTier tier, boolean cityPlannerZone) {
        SettlementTier effective = tier == null ? SettlementTier.OUTPOST : tier;
        List<CitizenProfession> roster = new ArrayList<>();
        // Tier 1: Outpost (2 Citizens)
        roster.add(WOODCUTTER);
        roster.add(HUNTER);
        if (effective == SettlementTier.OUTPOST && !cityPlannerZone) {
            return List.copyOf(roster);
        }
        // Tier 2: Hamlet (+3 = 5 Citizens)
        roster.add(FARMER);
        roster.add(FARMER);
        roster.add(BAKER);
        if (effective == SettlementTier.HAMLET && !cityPlannerZone) {
            return List.copyOf(roster);
        }
        // Tier 3: Village (+3 = 8 Citizens)
        roster.add(BLACKSMITH);
        roster.add(ALCHEMIST);
        roster.add(INNKEEPER);
        if (effective == SettlementTier.VILLAGE && !cityPlannerZone) {
            return List.copyOf(roster);
        }
        // Tier 4: Town (+4 = 12 Citizens)
        roster.add(MERCHANT);
        roster.add(MERCHANT);
        roster.add(SCRIBE);
        roster.add(STABLEMASTER);
        if (cityPlannerZone) {
            // City Planner Full City (14 Citizens): Town + 2 additional Merchants/Artisans
            roster.add(MERCHANT);
            roster.add(BLACKSMITH);
        }
        return List.copyOf(roster);
    }

    public MerchantOffers createOffers(@Nullable RegistryAccess registryAccess) {
        return createOffers(registryAccess, CitizenEconomyService.MORALE_BASE);
    }

    public MerchantOffers createOffers(@Nullable RegistryAccess registryAccess, int morale) {
        MerchantOffers offers = new MerchantOffers();
        boolean highMorale = morale >= CitizenEconomyService.MORALE_HIGH_THRESHOLD;
        switch (this) {
            case WOODCUTTER -> {
                add(offers, Items.EMERALD, 1, Items.OAK_LOG, 8, 16, 2, highMorale);
                add(offers, Items.EMERALD, 1, Items.SPRUCE_LOG, 8, 16, 2, highMorale);
                add(offers, Items.EMERALD, 1, Items.OAK_PLANKS, 16, 16, 2, highMorale);
                add(offers, Items.EMERALD, 1, Items.CHARCOAL, 6, 16, 3, highMorale);
            }
            case HUNTER -> {
                add(offers, Items.EMERALD, 2, Items.LEATHER, 4, 12, 3, highMorale);
                add(offers, Items.EMERALD, 1, Items.ARROW, 12, 16, 2, highMorale);
                add(offers, Items.EMERALD, 1, Items.COOKED_BEEF, 5, 16, 2, highMorale);
                add(offers, Items.EMERALD, 1, Items.COOKED_MUTTON, 6, 16, 2, highMorale);
            }
            case FARMER -> {
                add(offers, Items.EMERALD, 1, Items.WHEAT, 12, 16, 2, highMorale);
                add(offers, Items.EMERALD, 1, Items.CARROT, 10, 16, 2, highMorale);
                add(offers, Items.EMERALD, 1, Items.POTATO, 10, 16, 2, highMorale);
                add(offers, Items.EMERALD, 1, Items.WHEAT_SEEDS, 16, 16, 1, highMorale);
                add(offers, Items.EMERALD, 1, Items.BONE_MEAL, 8, 16, 2, highMorale);
            }
            case BAKER -> {
                add(offers, Items.EMERALD, 1, Items.BREAD, 6, 16, 2, highMorale);
                add(offers, Items.EMERALD, 2, Items.PUMPKIN_PIE, 4, 12, 3, highMorale);
                add(offers, Items.EMERALD, 2, Items.MUSHROOM_STEW, 2, 12, 3, highMorale);
                add(offers, Items.EMERALD, 3, Items.RABBIT_STEW, 2, 10, 4, highMorale);
            }
            case BLACKSMITH -> {
                add(offers, Items.EMERALD, 4, Items.IRON_SWORD, 1, 8, 5, highMorale);
                add(offers, Items.EMERALD, 5, Items.IRON_PICKAXE, 1, 8, 5, highMorale);
                add(offers, Items.EMERALD, 12, Items.DIAMOND_SWORD, 1, 4, 10, highMorale);
                add(offers, Items.EMERALD, 8, Items.SENTRY_ARMOR_TRIM_SMITHING_TEMPLATE, 1, 6, 8, highMorale);
                add(offers, Items.EMERALD, 16, Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE, 1, 3, 12, highMorale);
            }
            case ALCHEMIST -> {
                add(offers, Items.EMERALD, 3, Items.BLAZE_POWDER, 2, 12, 4, highMorale);
                add(offers, Items.EMERALD, 2, Items.NETHER_WART, 4, 12, 3, highMorale);
                add(offers, Items.EMERALD, 2, Items.GLOWSTONE_DUST, 6, 16, 3, highMorale);
                add(offers, Items.EMERALD, 1, Items.REDSTONE, 8, 16, 2, highMorale);
                int potionCost = highMorale ? 4 : 5;
                offers.add(new MerchantOffer(
                        new ItemCost(Items.EMERALD, potionCost),
                        PotionContents.createItemStack(Items.POTION, Potions.HEALING),
                        8, 5, 0.05F
                ));
                offers.add(new MerchantOffer(
                        new ItemCost(Items.EMERALD, potionCost),
                        PotionContents.createItemStack(Items.POTION, Potions.SWIFTNESS),
                        8, 5, 0.05F
                ));
            }
            case INNKEEPER -> {
                add(offers, Items.EMERALD, 2, Items.GOLDEN_CARROT, 4, 16, 3, highMorale);
                add(offers, Items.EMERALD, 2, Items.HONEY_BOTTLE, 3, 12, 3, highMorale);
                add(offers, Items.EMERALD, 3, Items.RED_BED, 1, 8, 4, highMorale);
                add(offers, Items.EMERALD, 1, Items.LANTERN, 4, 16, 2, highMorale);
            }
            case MERCHANT -> {
                add(offers, Items.EMERALD, 1, Items.CALCITE, 12, 16, 2, highMorale);
                add(offers, Items.EMERALD, 2, Items.CUT_COPPER, 8, 16, 3, highMorale);
                add(offers, Items.EMERALD, 1, Items.TERRACOTTA, 12, 16, 2, highMorale);
                add(offers, Items.EMERALD, 3, Items.PURPUR_BLOCK, 8, 12, 4, highMorale);
                add(offers, Items.EMERALD, 3, Items.PRISMARINE_BRICKS, 8, 12, 4, highMorale);
                add(offers, Items.EMERALD, 2, Items.POLISHED_BLACKSTONE_BRICKS, 10, 16, 3, highMorale);
            }
            case SCRIBE -> {
                add(offers, Items.EMERALD, 2, Items.BOOK, 4, 16, 3, highMorale);
                add(offers, Items.EMERALD, 1, Items.PAPER, 16, 16, 2, highMorale);
                add(offers, Items.EMERALD, 4, Items.WRITABLE_BOOK, 1, 10, 4, highMorale);
                add(offers, Items.EMERALD, 5, Items.NAME_TAG, 1, 8, 5, highMorale);
                ItemStack enchantedBook = createSampleEnchantedBook(registryAccess);
                offers.add(new MerchantOffer(
                        new ItemCost(Items.EMERALD, highMorale ? 9 : 12), enchantedBook, 4, 10, 0.05F));
            }
            case STABLEMASTER -> {
                add(offers, Items.EMERALD, 6, Items.SADDLE, 1, 6, 6, highMorale);
                add(offers, Items.EMERALD, 2, Items.LEAD, 2, 12, 3, highMorale);
                add(offers, Items.EMERALD, 8, Items.IRON_HORSE_ARMOR, 1, 4, 8, highMorale);
                add(offers, Items.EMERALD, 14, Items.DIAMOND_HORSE_ARMOR, 1, 3, 12, highMorale);
                add(offers, Items.EMERALD, 1, Items.HAY_BLOCK, 6, 16, 2, highMorale);
            }
            case HERDER -> {
                add(offers, Items.EMERALD, 1, Items.COOKED_BEEF, 6, 16, 2, highMorale);
                add(offers, Items.EMERALD, 2, Items.LEATHER, 5, 16, 3, highMorale);
                add(offers, Items.EMERALD, 1, Items.WHITE_WOOL, 6, 16, 2, highMorale);
                add(offers, Items.EMERALD, 1, Items.HAY_BLOCK, 6, 16, 2, highMorale);
                add(offers, Items.EMERALD, 2, Items.LEAD, 2, 12, 3, highMorale);
            }
            case MASON -> {
                add(offers, Items.EMERALD, 1, Items.COBBLESTONE, 16, 16, 2, highMorale);
                add(offers, Items.EMERALD, 1, Items.STONE_BRICKS, 12, 16, 2, highMorale);
                add(offers, Items.EMERALD, 2, Items.COBBLED_DEEPSLATE, 16, 16, 3, highMorale);
                add(offers, Items.EMERALD, 3, Items.QUARTZ_BLOCK, 6, 12, 4, highMorale);
                add(offers, Items.EMERALD, 4, Items.IRON_INGOT, 3, 12, 4, highMorale);
            }
            case RESIDENT -> {
                add(offers, Items.EMERALD, 1, Items.BREAD, 4, 12, 1, highMorale);
                add(offers, Items.EMERALD, 1, Items.APPLE, 6, 12, 1, highMorale);
                add(offers, Items.EMERALD, 1, Items.LANTERN, 2, 10, 2, highMorale);
            }
            case FIRE_WARDEN -> {
                add(offers, Items.EMERALD, 3, Items.WATER_BUCKET, 1, 12, 3, highMorale);
                add(offers, Items.EMERALD, 4, Items.SPONGE, 2, 10, 4, highMorale);
                add(offers, Items.EMERALD, 1, Items.LADDER, 6, 16, 2, highMorale);
                offers.add(new MerchantOffer(
                        new ItemCost(Items.EMERALD, highMorale ? 3 : 4),
                        PotionContents.createItemStack(Items.POTION, Potions.FIRE_RESISTANCE),
                        8, 4, 0.05F));
                offers.add(new MerchantOffer(
                        new ItemCost(Items.EMERALD, highMorale ? 3 : 4),
                        PotionContents.createItemStack(Items.POTION, Potions.WATER_BREATHING),
                        8, 4, 0.05F));
            }
        }
        return offers;
    }

    private static ItemStack createSampleEnchantedBook(@Nullable RegistryAccess registryAccess) {
        if (registryAccess != null) {
            Optional<? extends HolderLookup.RegistryLookup<Enchantment>> lookupOpt =
                    registryAccess.lookup(Registries.ENCHANTMENT);
            if (lookupOpt.isPresent()) {
                var lookup = lookupOpt.get();
                Optional<Holder.Reference<Enchantment>> unbreaking = lookup.get(Enchantments.UNBREAKING)
                        .or(() -> lookup.listElements().findFirst());
                if (unbreaking.isPresent()) {
                    return EnchantedBookItem.createForEnchantment(new EnchantmentInstance(unbreaking.get(), 2));
                }
            }
        }
        return new ItemStack(Items.ENCHANTED_BOOK);
    }

    private static void add(
            MerchantOffers offers,
            Item costItem,
            int costCount,
            Item sellItem,
            int sellCount,
            int maxUses,
            int xp,
            boolean highMorale
    ) {
        int adjustedCost = costCount;
        int adjustedSell = sellCount;
        if (highMorale) {
            if (costCount > 1) {
                adjustedCost = Math.max(1, costCount - Math.max(1, costCount / 4));
            } else if (sellCount + 1 <= sellItem.getDefaultMaxStackSize()) {
                adjustedSell = sellCount + 1;
            }
        }
        offers.add(new MerchantOffer(
                new ItemCost(costItem, adjustedCost),
                new ItemStack(sellItem, adjustedSell),
                maxUses,
                xp,
                0.05F
        ));
    }

    public static CitizenProfession fromString(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return WOODCUTTER;
        }
        String norm = raw.trim().toUpperCase(Locale.ROOT);
        if ("LIBRARIAN".equals(norm)) {
            return SCRIBE;
        }
        if ("MINER".equals(norm)) {
            return MASON;
        }
        if ("RANCHER".equals(norm) || "SHEPHERD".equals(norm)) {
            return HERDER;
        }
        for (CitizenProfession p : values()) {
            if (p.name().equals(norm) || p.id.equalsIgnoreCase(norm) || p.displayName.equalsIgnoreCase(norm)) {
                return p;
            }
        }
        return WOODCUTTER;
    }
}
