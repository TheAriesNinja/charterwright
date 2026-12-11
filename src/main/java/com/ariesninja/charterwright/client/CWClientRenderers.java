package com.ariesninja.charterwright.client;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.client.gui.CharterStoneScreen;
import com.ariesninja.charterwright.client.gui.CityPlannerScreen;
import com.ariesninja.charterwright.client.gui.ConstructionControllerScreen;
import com.ariesninja.charterwright.client.gui.GarrisonCommandScreen;
import com.ariesninja.charterwright.client.gui.InformationPodiumScreen;
import com.ariesninja.charterwright.registry.CWEntities;
import com.ariesninja.charterwright.registry.CWMenus;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

/**
 * Strictly client-only renderer registrations for Charterwright entities.
 */
@EventBusSubscriber(modid = Charterwright.MODID, value = Dist.CLIENT)
public final class CWClientRenderers {

    private CWClientRenderers() {
    }

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(CWEntities.BUILDER_NPC.get(), BuilderNpcRenderer::new);
        event.registerEntityRenderer(CWEntities.SETTLER_NPC.get(), SettlerNpcRenderer::new);
        event.registerEntityRenderer(CWEntities.GUARD_NPC.get(), GuardNpcRenderer::new);
        event.registerEntityRenderer(CWEntities.SETTLEMENT_LEADER.get(), SettlementLeaderRenderer::new);
        event.registerEntityRenderer(CWEntities.SETTLEMENT_CITIZEN.get(), SettlementCitizenRenderer::new);
    }

    @SubscribeEvent
    public static void onRegisterMenuScreens(RegisterMenuScreensEvent event) {
        event.register(CWMenus.CONSTRUCTION_CONTROLLER.get(), ConstructionControllerScreen::new);
        event.register(CWMenus.CHARTER_STONE.get(), CharterStoneScreen::new);
        event.register(CWMenus.CITY_PLANNER.get(), CityPlannerScreen::new);
        event.register(CWMenus.GARRISON_COMMAND_POST.get(), GarrisonCommandScreen::new);
        event.register(CWMenus.INFORMATION_PODIUM.get(), InformationPodiumScreen::new);
    }
}
