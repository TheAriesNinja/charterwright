package com.ariesninja.charterwright.client;

import com.ariesninja.charterwright.entity.SettlementCitizenEntity;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.resources.ResourceLocation;

/**
 * Client-side humanoid renderer for {@link SettlementCitizenEntity} selecting
 * profession-specific villager skins.
 */
public class SettlementCitizenRenderer extends HumanoidMobRenderer<SettlementCitizenEntity, HumanoidModel<SettlementCitizenEntity>> {

    public SettlementCitizenRenderer(EntityRendererProvider.Context context) {
        super(context, new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER)), 0.5F);
    }

    @Override
    public ResourceLocation getTextureLocation(SettlementCitizenEntity entity) {
        return entity.getProfession().textureLocation();
    }
}
