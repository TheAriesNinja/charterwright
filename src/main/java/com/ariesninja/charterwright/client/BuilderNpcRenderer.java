package com.ariesninja.charterwright.client;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.entity.BuilderNpcEntity;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.resources.ResourceLocation;

/**
 * Client-side humanoid renderer for {@link BuilderNpcEntity}.
 */
public class BuilderNpcRenderer extends HumanoidMobRenderer<BuilderNpcEntity, HumanoidModel<BuilderNpcEntity>> {

    public static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "textures/entity/builder_npc.png");

    public BuilderNpcRenderer(EntityRendererProvider.Context context) {
        super(context, new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER)), 0.5F);
    }

    @Override
    public ResourceLocation getTextureLocation(BuilderNpcEntity entity) {
        return TEXTURE;
    }
}
