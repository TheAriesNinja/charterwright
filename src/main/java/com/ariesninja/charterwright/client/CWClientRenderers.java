package com.ariesninja.charterwright.client;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.registry.CWEntities;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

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
    }
}
