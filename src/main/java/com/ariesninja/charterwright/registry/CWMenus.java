package com.ariesninja.charterwright.registry;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.menu.CharterStoneMenu;
import com.ariesninja.charterwright.menu.CityPlannerMenu;
import com.ariesninja.charterwright.menu.ConstructionControllerMenu;
import com.ariesninja.charterwright.menu.GarrisonCommandMenu;
import com.ariesninja.charterwright.menu.InformationPodiumMenu;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * MenuType registrations for Charterwright's three civic block GUIs.
 */
public final class CWMenus {

    public static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, Charterwright.MODID);

    public static final DeferredHolder<MenuType<?>, MenuType<ConstructionControllerMenu>> CONSTRUCTION_CONTROLLER =
            MENUS.register("construction_controller_menu", () -> IMenuTypeExtension.create(ConstructionControllerMenu::new));

    public static final DeferredHolder<MenuType<?>, MenuType<CharterStoneMenu>> CHARTER_STONE =
            MENUS.register("charter_stone_menu", () -> IMenuTypeExtension.create(CharterStoneMenu::new));

    public static final DeferredHolder<MenuType<?>, MenuType<CityPlannerMenu>> CITY_PLANNER =
            MENUS.register("city_planner_menu", () -> IMenuTypeExtension.create(CityPlannerMenu::new));

    public static final DeferredHolder<MenuType<?>, MenuType<GarrisonCommandMenu>> GARRISON_COMMAND_POST =
            MENUS.register("garrison_command_post_menu", () -> IMenuTypeExtension.create(GarrisonCommandMenu::new));

    public static final DeferredHolder<MenuType<?>, MenuType<InformationPodiumMenu>> INFORMATION_PODIUM =
            MENUS.register("information_podium_menu", () -> IMenuTypeExtension.create(InformationPodiumMenu::new));

    private CWMenus() {
    }

    public static void register(IEventBus modEventBus) {
        MENUS.register(modEventBus);
    }
}
