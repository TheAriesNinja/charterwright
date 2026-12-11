package com.ariesninja.charterwright.registry;

import com.ariesninja.charterwright.Charterwright;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Creative mode tab registrations for Charterwright.
 */
public final class CWCreativeTabs {

    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, Charterwright.MODID);

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> CHARTERWRIGHT_TAB =
            CREATIVE_MODE_TABS.register("charterwright_tab", () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.charterwright"))
                    .withTabsBefore(CreativeModeTabs.COMBAT)
                    .icon(() -> CWItems.CHARTER_STONE.get().getDefaultInstance())
                    .displayItems((parameters, output) -> {
                        output.accept(CWItems.CHARTER_STONE.get());
                        output.accept(CWItems.CONSTRUCTION_CONTROLLER.get());
                        output.accept(CWItems.CITY_PLANNER.get());
                        output.accept(CWItems.GARRISON_COMMAND_POST.get());
                        output.accept(CWItems.INFORMATION_PODIUM.get());
                        output.accept(CWItems.MINERAL_EXTRACTOR.get());
                        output.accept(CWItems.RUBY.get());
                        output.accept(CWItems.BUILDER_NPC_SPAWN_EGG.get());
                        output.accept(CWItems.SETTLER_NPC_SPAWN_EGG.get());
                        output.accept(CWItems.OUTPOST_GUARD_SPAWN_EGG.get());
                        output.accept(CWItems.HAMLET_GUARD_SPAWN_EGG.get());
                        output.accept(CWItems.VILLAGE_GUARD_SPAWN_EGG.get());
                        output.accept(CWItems.TOWN_GUARD_SPAWN_EGG.get());
                        output.accept(CWItems.BLUEPRINT_BOOK.get());
                    })
                    .build());

    private CWCreativeTabs() {
    }

    public static void register(IEventBus modEventBus) {
        CREATIVE_MODE_TABS.register(modEventBus);
    }
}
