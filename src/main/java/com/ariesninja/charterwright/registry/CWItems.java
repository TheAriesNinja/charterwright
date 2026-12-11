package com.ariesninja.charterwright.registry;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.item.BlueprintBookItem;
import com.ariesninja.charterwright.item.CharterwrightSpawnEggItem;
import com.ariesninja.charterwright.item.TieredGuardSpawnEggItem;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;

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

    public static final DeferredItem<BlockItem> CITY_PLANNER = ITEMS.registerSimpleBlockItem(
            "city_planner",
            CWBlocks.CITY_PLANNER,
            new Item.Properties()
    );

    public static final DeferredItem<BlockItem> GARRISON_COMMAND_POST = ITEMS.registerSimpleBlockItem(
            "garrison_command_post",
            CWBlocks.GARRISON_COMMAND_POST,
            new Item.Properties()
    );

    public static final DeferredItem<BlockItem> INFORMATION_PODIUM = ITEMS.registerSimpleBlockItem(
            "information_podium",
            CWBlocks.INFORMATION_PODIUM,
            new Item.Properties()
    );

    public static final DeferredItem<BlockItem> MINERAL_EXTRACTOR = ITEMS.registerSimpleBlockItem(
            "mineral_extractor",
            CWBlocks.MINERAL_EXTRACTOR,
            new Item.Properties()
    );

    public static final DeferredItem<Item> RUBY = ITEMS.register(
            "ruby",
            () -> new Item(new Item.Properties()) {
                @Override
                public void appendHoverText(
                        ItemStack stack,
                        Item.TooltipContext context,
                        List<Component> tooltipComponents,
                        TooltipFlag tooltipFlag
                ) {
                    super.appendHoverText(stack, context, tooltipComponents, tooltipFlag);
                    tooltipComponents.add(modTagTooltip());
                }
            }
    );

    public static final DeferredItem<CharterwrightSpawnEggItem> BUILDER_NPC_SPAWN_EGG = ITEMS.register(
            "builder_npc_spawn_egg",
            () -> new CharterwrightSpawnEggItem(
                    CWEntities.BUILDER_NPC,
                    0x5B4636,
                    0xD9A441,
                    new Item.Properties()
            )
    );

    public static final DeferredItem<CharterwrightSpawnEggItem> SETTLER_NPC_SPAWN_EGG = ITEMS.register(
            "settler_npc_spawn_egg",
            () -> new CharterwrightSpawnEggItem(
                    CWEntities.SETTLER_NPC,
                    0x3E5C76,
                    0xE0C097,
                    new Item.Properties()
            )
    );

    public static final DeferredItem<TieredGuardSpawnEggItem> OUTPOST_GUARD_SPAWN_EGG = ITEMS.register(
            "outpost_guard_spawn_egg",
            () -> new TieredGuardSpawnEggItem(
                    SettlementTier.OUTPOST,
                    0x6E4E37,
                    0xC7A27C,
                    new Item.Properties()
            )
    );

    public static final DeferredItem<TieredGuardSpawnEggItem> HAMLET_GUARD_SPAWN_EGG = ITEMS.register(
            "hamlet_guard_spawn_egg",
            () -> new TieredGuardSpawnEggItem(
                    SettlementTier.HAMLET,
                    0x595E66,
                    0xB0B7BF,
                    new Item.Properties()
            )
    );

    public static final DeferredItem<TieredGuardSpawnEggItem> VILLAGE_GUARD_SPAWN_EGG = ITEMS.register(
            "village_guard_spawn_egg",
            () -> new TieredGuardSpawnEggItem(
                    SettlementTier.VILLAGE,
                    0x7A8794,
                    0xE1E8EE,
                    new Item.Properties()
            )
    );

    public static final DeferredItem<TieredGuardSpawnEggItem> TOWN_GUARD_SPAWN_EGG = ITEMS.register(
            "town_guard_spawn_egg",
            () -> new TieredGuardSpawnEggItem(
                    SettlementTier.TOWN,
                    0x1D5D73,
                    0x5CE1E6,
                    new Item.Properties()
            )
    );

    public static final DeferredItem<BlueprintBookItem> BLUEPRINT_BOOK = ITEMS.register(
            "blueprint_book",
            () -> new BlueprintBookItem(new Item.Properties().stacksTo(1))
    );

    private CWItems() {
    }

    public static Component modTagTooltip() {
        return Component.translatableWithFallback("tooltip.charterwright.mod_tag", "Charterwright")
                .withStyle(ChatFormatting.BLUE);
    }

    public static void register(IEventBus modEventBus) {
        ITEMS.register(modEventBus);
    }
}
