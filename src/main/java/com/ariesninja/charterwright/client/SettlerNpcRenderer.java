package com.ariesninja.charterwright.client;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.entity.SettlerNpcEntity;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.resources.ResourceLocation;

/**
 * Client-side humanoid renderer for {@link SettlerNpcEntity}, selecting guard vs. civilian skin textures.
 */
public class SettlerNpcRenderer extends HumanoidMobRenderer<SettlerNpcEntity, HumanoidModel<SettlerNpcEntity>> {

    public static final ResourceLocation SETTLER_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "textures/entity/settler_npc.png");
    public static final ResourceLocation GUARD_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "textures/entity/guard_npc.png");

    public SettlerNpcRenderer(EntityRendererProvider.Context context) {
        super(context, new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER)), 0.5F);
    }

    @Override
    public ResourceLocation getTextureLocation(SettlerNpcEntity entity) {
        return entity.isGuard() ? GUARD_TEXTURE : SETTLER_TEXTURE;
    }
}
