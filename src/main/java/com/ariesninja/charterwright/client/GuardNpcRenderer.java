package com.ariesninja.charterwright.client;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.entity.GuardNpcEntity;
import net.minecraft.client.model.HumanoidArmorModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.resources.ResourceLocation;

/**
 * Client-side humanoid renderer for {@link GuardNpcEntity} with full armor & held-item rendering.
 */
public class GuardNpcRenderer extends HumanoidMobRenderer<GuardNpcEntity, HumanoidModel<GuardNpcEntity>> {

    public static final ResourceLocation GUARD_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "textures/entity/guard_npc.png");

    public GuardNpcRenderer(EntityRendererProvider.Context context) {
        super(context, new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER)), 0.5F);
        this.addLayer(new HumanoidArmorLayer<>(
                this,
                new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)),
                context.getModelManager()
        ));
    }

    @Override
    public ResourceLocation getTextureLocation(GuardNpcEntity entity) {
        return GUARD_TEXTURE;
    }
}
