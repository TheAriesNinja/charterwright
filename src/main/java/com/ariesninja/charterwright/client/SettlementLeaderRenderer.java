package com.ariesninja.charterwright.client;

import com.ariesninja.charterwright.entity.SettlementLeaderEntity;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.resources.ResourceLocation;

/**
 * Client-side renderer for {@link SettlementLeaderEntity} dynamically selecting one of 20 rank/gender
 * outfit skins and overlaying 3D crowns, mantles, and ceremonial regalia via {@link LeaderRegaliaLayer}.
 */
public class SettlementLeaderRenderer extends HumanoidMobRenderer<SettlementLeaderEntity, HumanoidModel<SettlementLeaderEntity>> {

    public SettlementLeaderRenderer(EntityRendererProvider.Context context) {
        super(context, new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER)), 0.5F);
        this.addLayer(new LeaderRegaliaLayer(this));
    }

    @Override
    public ResourceLocation getTextureLocation(SettlementLeaderEntity entity) {
        return entity.getLeaderRank().textureLocation(entity.getLeaderGender());
    }
}
