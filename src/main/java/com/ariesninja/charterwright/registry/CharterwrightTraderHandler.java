package com.ariesninja.charterwright.registry;

import net.minecraft.world.entity.npc.VillagerTrades;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.BasicItemListing;
import net.neoforged.neoforge.event.village.WandererTradesEvent;

import java.util.List;
import java.util.function.Supplier;

/**
 * Adds fair Emerald trades for Charterwright's core items to Wandering Traders via {@link WandererTradesEvent}.
 */
public final class CharterwrightTraderHandler {

    public record TraderOfferSpec(String itemPath, int emeraldCost, boolean rare, int maxTrades, int xp) {
    }

    private static final List<TraderOfferSpec> OFFER_SPECS = List.of(
            new TraderOfferSpec("blueprint_book", 4, false, 4, 4),
            new TraderOfferSpec("construction_controller", 6, false, 3, 5),
            new TraderOfferSpec("information_podium", 6, false, 3, 5),
            new TraderOfferSpec("charter_stone", 8, false, 3, 6),
            new TraderOfferSpec("garrison_command_post", 10, true, 2, 8),
            new TraderOfferSpec("city_planner", 18, true, 2, 12)
    );

    public CharterwrightTraderHandler() {
    }

    public static List<TraderOfferSpec> defaultOfferSpecs() {
        return OFFER_SPECS;
    }

    @SubscribeEvent
    public void onWandererTrades(WandererTradesEvent event) {
        List<VillagerTrades.ItemListing> generic = event.getGenericTrades();
        List<VillagerTrades.ItemListing> rare = event.getRareTrades();
        addListing(generic, CWItems.BLUEPRINT_BOOK, 4, 4, 4);
        addListing(generic, CWItems.CONSTRUCTION_CONTROLLER, 6, 3, 5);
        addListing(generic, CWItems.INFORMATION_PODIUM, 6, 3, 5);
        addListing(generic, CWItems.CHARTER_STONE, 8, 3, 6);
        addListing(rare, CWItems.GARRISON_COMMAND_POST, 10, 2, 8);
        addListing(rare, CWItems.CITY_PLANNER, 18, 2, 12);
    }

    private static void addListing(
            List<VillagerTrades.ItemListing> target,
            Supplier<? extends Item> itemSupplier,
            int emeraldCost,
            int maxTrades,
            int xp
    ) {
        target.add(new BasicItemListing(emeraldCost, new ItemStack(itemSupplier.get(), 1), maxTrades, xp, 0.05F));
    }
}
