package com.ariesninja.charterwright.registry;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.item.BlueprintBookItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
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

    public static final DeferredItem<BlockItem> CONSTRUCTION_CONTROLLER = ITEMS.registerSimpleBlockItem(
            "construction_controller",
            CWBlocks.CONSTRUCTION_CONTROLLER,
            new Item.Properties()
    );

    public static final DeferredItem<DeferredSpawnEggItem> BUILDER_NPC_SPAWN_EGG = ITEMS.register(
            "builder_npc_spawn_egg",
            () -> new DeferredSpawnEggItem(
                    CWEntities.BUILDER_NPC,
                    0x5B4636,
                    0xD9A441,
                    new Item.Properties()
            )
    );

    public static final DeferredItem<DeferredSpawnEggItem> SETTLER_NPC_SPAWN_EGG = ITEMS.register(
            "settler_npc_spawn_egg",
            () -> new DeferredSpawnEggItem(
                    CWEntities.SETTLER_NPC,
                    0x3E5C76,
                    0xE0C097,
                    new Item.Properties()
            )
    );

    public static final DeferredItem<BlueprintBookItem> BLUEPRINT_BOOK = ITEMS.register(
            "blueprint_book",
            () -> new BlueprintBookItem(new Item.Properties().stacksTo(1))
    );

    private CWItems() {
    }

    public static void register(IEventBus modEventBus) {
        ITEMS.register(modEventBus);
    }
}
