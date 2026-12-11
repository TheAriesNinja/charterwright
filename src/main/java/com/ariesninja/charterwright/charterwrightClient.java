package com.ariesninja.charterwright;

import com.ariesninja.charterwright.client.ClientBlueprintCatalogCache;
import com.ariesninja.charterwright.client.ClientPodiumRosterCache;
import com.ariesninja.charterwright.client.ClientZoneStateCache;
import com.ariesninja.charterwright.client.gui.CharterStoneScreen;
import com.ariesninja.charterwright.client.gui.GarrisonCommandScreen;
import com.ariesninja.charterwright.client.gui.InformationPodiumScreen;
import com.ariesninja.charterwright.network.CWNetwork;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

// This class will not load on dedicated servers. Accessing client side code from here is safe.
@Mod(value = Charterwright.MODID, dist = Dist.CLIENT)
// You can use EventBusSubscriber to automatically register all static methods in the class annotated with @SubscribeEvent
@EventBusSubscriber(modid = Charterwright.MODID, value = Dist.CLIENT)
public class charterwrightClient {
    public charterwrightClient(ModContainer container) {
        // Allows NeoForge to create a config screen for this mod's configs.
        // The config screen is accessed by going to the Mods screen > clicking on your mod > clicking on config.
        // Do not forget to add translations for your config options to the en_us.json file.
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
    }

    @SubscribeEvent
    static void onClientSetup(FMLClientSetupEvent event) {
        CWNetwork.setClientCatalogListener(ClientBlueprintCatalogCache::handleClientSync);
        CWNetwork.setClientZoneStateListener(payload -> {
            ClientZoneStateCache.handleSync(payload);
            if (Minecraft.getInstance().screen instanceof CharterStoneScreen screen) {
                screen.onServerStateSynced();
            } else if (Minecraft.getInstance().screen instanceof GarrisonCommandScreen screen) {
                screen.onServerStateSynced();
            }
        });
        CWNetwork.setClientPodiumRosterListener(payload -> {
            ClientPodiumRosterCache.handleSync(payload);
            if (Minecraft.getInstance().screen instanceof InformationPodiumScreen screen) {
                screen.onRosterSynced();
            }
        });
        Charterwright.LOGGER.info("HELLO FROM CLIENT SETUP");
        Charterwright.LOGGER.info("MINECRAFT NAME >> {}", Minecraft.getInstance().getUser().getName());
    }
}
