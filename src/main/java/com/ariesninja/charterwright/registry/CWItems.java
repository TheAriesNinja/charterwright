package com.ariesninja.charterwright.registry;

import com.ariesninja.charterwright.Charterwright;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Item registrations for Charterwright.
 */
public final class CWItems {

    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Charterwright.MODID);

    public static final DeferredItem<BlockItem> CHARTER_STONE = ITEMS.registerSimpleBlockItem(
            "charter_stone",
            CWBlocks.CHARTER_STONE,
            new Item.Properties()
    );

    private CWItems() {
    }

    public static void register(IEventBus modEventBus) {
        ITEMS.register(modEventBus);
    }
}
