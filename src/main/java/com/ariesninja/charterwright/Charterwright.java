package com.ariesninja.charterwright;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import com.ariesninja.charterwright.blueprint.CustomBlueprintStorage;
import com.ariesninja.charterwright.economy.ConstructionSavedData;
import com.ariesninja.charterwright.network.CWNetwork;
import com.ariesninja.charterwright.registry.CWBlockEntities;
import com.ariesninja.charterwright.registry.CWBlocks;
import com.ariesninja.charterwright.registry.CWCreativeTabs;
import com.ariesninja.charterwright.registry.CWEntities;
import com.ariesninja.charterwright.registry.CWItems;
import com.ariesninja.charterwright.registry.CWMenus;
import com.ariesninja.charterwright.registry.CharterwrightTraderHandler;
import com.ariesninja.charterwright.registry.RecipeUnlockHandler;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;

// The value here should match an entry in the META-INF/neoforge.mods.toml file
@Mod(Charterwright.MODID)
public class Charterwright {
    // Define mod id in a common place for everything to reference
    public static final String MODID = "charterwright";
    // Directly reference a slf4j logger
    public static final Logger LOGGER = LogUtils.getLogger();

    // The constructor for the mod class is the first code that is run when your mod is loaded.
    // FML will recognize some parameter types like IEventBus or ModContainer and pass them in automatically.
    public Charterwright(IEventBus modEventBus, ModContainer modContainer) {
        // Register the commonSetup method for modloading
        modEventBus.addListener(this::commonSetup);

        // Register blocks, block entities, entities, items, and creative tabs to the mod event bus
        CWBlocks.register(modEventBus);
        CWBlockEntities.register(modEventBus);
        CWEntities.register(modEventBus);
        CWItems.register(modEventBus);
        CWMenus.register(modEventBus);
        CWCreativeTabs.register(modEventBus);
        CWNetwork.register(modEventBus);

        // Register ourselves for server and other game events we are interested in.
        // Note that this is necessary if and only if we want *this* class (charterwright) to respond directly to events.
        // Do not add this line if there are no @SubscribeEvent-annotated functions in this class, like onServerStarting() below.
        NeoForge.EVENT_BUS.register(this);
        NeoForge.EVENT_BUS.register(new RecipeUnlockHandler());
        NeoForge.EVENT_BUS.register(new CharterwrightTraderHandler());

        com.ariesninja.charterwright.api.TemplateRegistry.registerDefaults();

        // Register our mod's ModConfigSpec so that FML can create and load the config file for us
        modContainer.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
        modContainer.registerConfig(ModConfig.Type.SERVER, Config.SERVER_SPEC);
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        // Some common setup code
        LOGGER.info("HELLO FROM COMMON SETUP");

        if (Config.LOG_DIRT_BLOCK.getAsBoolean()) {
            LOGGER.info("DIRT BLOCK >> {}", BuiltInRegistries.BLOCK.getKey(Blocks.DIRT));
        }

        LOGGER.info("{}{}", Config.MAGIC_NUMBER_INTRODUCTION.get(), Config.MAGIC_NUMBER.getAsInt());

        Config.ITEM_STRINGS.get().forEach((item) -> LOGGER.info("ITEM >> {}", item));
    }

    // You can use SubscribeEvent and let the Event Bus discover methods to call
    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        // Do something when the server starts
        LOGGER.info("HELLO from server starting");
    }

    @SubscribeEvent
    public void onServerStarted(ServerStartedEvent event) {
        int restored = ConstructionSavedData.get(event.getServer()).restoreReservations(null);
        if (restored > 0) {
            LOGGER.info("Restored {} active Charterwright construction worksite reservation(s).", restored);
        }
        int customLoaded = CustomBlueprintStorage.loadAllFromDefaultDirectory();
        if (customLoaded > 0) {
            LOGGER.info("Loaded {} custom player-scanned blueprint(s) from {}.", customLoaded, CustomBlueprintStorage.DEFAULT_DIRECTORY);
        }
    }

    @SubscribeEvent
    public void onAddReloadListeners(AddReloadListenerEvent event) {
        event.addListener(new com.ariesninja.charterwright.blueprint.BlueprintReloadListener(
                event.getRegistryAccess().lookupOrThrow(Registries.BLOCK)
        ));
    }
}
