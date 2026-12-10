package com.ariesninja.charterwright.client;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.entity.LeaderRank;
import com.ariesninja.charterwright.entity.LeaderRank.CrownStyle;
import com.ariesninja.charterwright.entity.LeaderRank.HeldRegalia;
import com.ariesninja.charterwright.entity.LeaderRank.MantleStyle;
import com.ariesninja.charterwright.entity.SettlementLeaderEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/**
 * Custom 3D regalia render layer for {@link SettlementLeaderEntity} drawing rank-specific crowns,
 * coronets, velvet caps, open knight helms, ermine/fur shoulder mantles & capes, and sovereign scepters/staffs.
 */
public class LeaderRegaliaLayer extends RenderLayer<SettlementLeaderEntity, HumanoidModel<SettlementLeaderEntity>> {

    public static final ResourceLocation REGALIA_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "textures/entity/leader/regalia_base.png");

    private final ModelPart root;
    private final ModelPart circletBand;
    private final ModelPart velvetCapDome;
    private final ModelPart knightVisorRim;
    private final ModelPart lowCoronetSpikes;
    private final ModelPart highCrownTines;
    private final ModelPart archedImperialBridge;
    private final ModelPart imperialOrb;
    private final ModelPart shoulderMantle;
    private final ModelPart cloakBack;
    private final ModelPart ermineTrim;
    private final ModelPart scepterRod;
    private final ModelPart scepterHead;
    private final ModelPart staffShaft;
    private final ModelPart staffFinial;

    public LeaderRegaliaLayer(RenderLayerParent<SettlementLeaderEntity, HumanoidModel<SettlementLeaderEntity>> parent) {
        super(parent);
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition partDef = mesh.getRoot();

        // Head-mounted crowns, coronets, caps & helm rims (centered around head top y = -8)
        partDef.addOrReplaceChild("circlet_band",
                CubeListBuilder.create().texOffs(0, 0).addBox(-4.5F, -8.3F, -4.5F, 9.0F, 1.5F, 9.0F),
                PartPose.ZERO);
        partDef.addOrReplaceChild("velvet_cap_dome",
                CubeListBuilder.create().texOffs(0, 0).addBox(-4.3F, -9.8F, -4.3F, 8.6F, 2.1F, 8.6F),
                PartPose.ZERO);
        partDef.addOrReplaceChild("knight_visor_rim",
                CubeListBuilder.create().texOffs(0, 0)
                        .addBox(-4.4F, -9.4F, -4.4F, 8.8F, 2.4F, 8.8F)
                        .addBox(-4.4F, -7.0F, 1.0F, 8.8F, 5.2F, 3.4F),
                PartPose.ZERO);
        partDef.addOrReplaceChild("low_coronet_spikes",
                CubeListBuilder.create().texOffs(0, 0)
                        .addBox(-4.4F, -9.6F, -4.4F, 1.4F, 1.6F, 1.4F)
                        .addBox(3.0F, -9.6F, -4.4F, 1.4F, 1.6F, 1.4F)
                        .addBox(-4.4F, -9.6F, 3.0F, 1.4F, 1.6F, 1.4F)
                        .addBox(3.0F, -9.6F, 3.0F, 1.4F, 1.6F, 1.4F)
                        .addBox(-0.8F, -10.1F, -4.5F, 1.6F, 2.0F, 1.4F),
                PartPose.ZERO);
        partDef.addOrReplaceChild("high_crown_tines",
                CubeListBuilder.create().texOffs(0, 0)
                        .addBox(-4.5F, -10.6F, -4.5F, 1.5F, 2.6F, 1.5F)
                        .addBox(3.0F, -10.6F, -4.5F, 1.5F, 2.6F, 1.5F)
                        .addBox(-4.5F, -10.6F, 3.0F, 1.5F, 2.6F, 1.5F)
                        .addBox(3.0F, -10.6F, 3.0F, 1.5F, 2.6F, 1.5F)
                        .addBox(-0.9F, -11.2F, -4.5F, 1.8F, 3.2F, 1.5F)
                        .addBox(-0.9F, -11.2F, 3.0F, 1.8F, 3.2F, 1.5F)
                        .addBox(-4.5F, -10.8F, -0.8F, 1.5F, 2.8F, 1.6F)
                        .addBox(3.0F, -10.8F, -0.8F, 1.5F, 2.8F, 1.6F),
                PartPose.ZERO);
        partDef.addOrReplaceChild("arched_imperial_bridge",
                CubeListBuilder.create().texOffs(0, 0)
                        .addBox(-4.3F, -12.2F, -0.8F, 8.6F, 1.3F, 1.6F)
                        .addBox(-0.8F, -12.2F, -4.3F, 1.6F, 1.3F, 8.6F),
                PartPose.ZERO);
        partDef.addOrReplaceChild("imperial_orb",
                CubeListBuilder.create().texOffs(0, 0).addBox(-1.2F, -14.0F, -1.2F, 2.4F, 2.0F, 2.4F),
                PartPose.ZERO);

        // Shoulder mantles & back capes (relative to body pivot)
        partDef.addOrReplaceChild("shoulder_mantle",
                CubeListBuilder.create().texOffs(0, 0).addBox(-8.2F, -0.5F, -2.5F, 16.4F, 3.2F, 5.2F),
                PartPose.ZERO);
        partDef.addOrReplaceChild("cloak_back",
                CubeListBuilder.create().texOffs(0, 0).addBox(-5.4F, 0.2F, 2.1F, 10.8F, 16.5F, 1.1F),
                PartPose.ZERO);
        partDef.addOrReplaceChild("ermine_trim",
                CubeListBuilder.create().texOffs(0, 0)
                        .addBox(-8.4F, -0.7F, -2.7F, 16.8F, 1.6F, 5.6F)
                        .addBox(-5.6F, 15.8F, 2.0F, 11.2F, 1.6F, 1.3F),
                PartPose.ZERO);

        // Held Sovereign Scepter & Imperial Staff (relative to right arm pivot)
        partDef.addOrReplaceChild("scepter_rod",
                CubeListBuilder.create().texOffs(0, 0).addBox(-1.6F, 8.2F, -6.5F, 1.2F, 1.2F, 9.0F),
                PartPose.ZERO);
        partDef.addOrReplaceChild("scepter_head",
                CubeListBuilder.create().texOffs(0, 0).addBox(-2.2F, 7.6F, -8.5F, 2.4F, 2.4F, 2.4F),
                PartPose.ZERO);
        partDef.addOrReplaceChild("staff_shaft",
                CubeListBuilder.create().texOffs(0, 0).addBox(-1.6F, -4.0F, -2.6F, 1.2F, 22.0F, 1.2F),
                PartPose.ZERO);
        partDef.addOrReplaceChild("staff_finial",
                CubeListBuilder.create().texOffs(0, 0).addBox(-2.3F, -6.4F, -3.3F, 2.6F, 2.6F, 2.6F),
                PartPose.ZERO);

        this.root = LayerDefinition.create(mesh, 16, 16).bakeRoot();
        this.circletBand = root.getChild("circlet_band");
        this.velvetCapDome = root.getChild("velvet_cap_dome");
        this.knightVisorRim = root.getChild("knight_visor_rim");
        this.lowCoronetSpikes = root.getChild("low_coronet_spikes");
        this.highCrownTines = root.getChild("high_crown_tines");
        this.archedImperialBridge = root.getChild("arched_imperial_bridge");
        this.imperialOrb = root.getChild("imperial_orb");
        this.shoulderMantle = root.getChild("shoulder_mantle");
        this.cloakBack = root.getChild("cloak_back");
        this.ermineTrim = root.getChild("ermine_trim");
        this.scepterRod = root.getChild("scepter_rod");
        this.scepterHead = root.getChild("scepter_head");
        this.staffShaft = root.getChild("staff_shaft");
        this.staffFinial = root.getChild("staff_finial");
    }

    @Override
    public void render(
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            SettlementLeaderEntity entity,
            float limbSwing,
            float limbSwingAmount,
            float partialTick,
            float ageInTicks,
            float netHeadYaw,
            float headPitch
    ) {
        if (entity.isInvisible()) {
            return;
        }
        LeaderRank rank = entity.getLeaderRank();
        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(REGALIA_TEXTURE));

        renderHeadRegalia(poseStack, vc, packedLight, rank);
        renderBodyMantle(poseStack, vc, packedLight, rank);
        renderHeldRegalia(poseStack, vc, packedLight, rank);
    }

    private void renderHeadRegalia(PoseStack poseStack, VertexConsumer vc, int packedLight, LeaderRank rank) {
        poseStack.pushPose();
        getParentModel().head.translateAndRotate(poseStack);

        CrownStyle crown = rank.crownStyle();
        int bandColor = rank.crownColor();
        int gemColor = rank.accentColor();

        switch (crown) {
            case VELVET_CAP -> {
                velvetCapDome.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, rank.primaryColor());
                circletBand.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, rank.trimColor());
            }
            case KNIGHT_HELM_CIRCLET -> {
                knightVisorRim.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, rank.crownColor());
                circletBand.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, rank.accentColor());
            }
            case BARONIAL_CORONET, GILDED_CORONET -> {
                circletBand.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, bandColor);
                lowCoronetSpikes.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, rank.trimColor());
            }
            case COMITAL_CORONET -> {
                velvetCapDome.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, rank.primaryColor());
                circletBand.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, bandColor);
                lowCoronetSpikes.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, bandColor);
            }
            case STEEL_GOLD_DIADEM -> {
                circletBand.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, rank.trimColor());
                lowCoronetSpikes.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, bandColor);
            }
            case ROYAL_FILIGREE_CROWN, DUCAL_CROWN -> {
                velvetCapDome.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, rank.primaryColor());
                circletBand.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, bandColor);
                highCrownTines.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, bandColor);
            }
            case SOVEREIGN_CROWN -> {
                velvetCapDome.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, rank.primaryColor());
                circletBand.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, bandColor);
                highCrownTines.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, bandColor);
                imperialOrb.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, gemColor);
            }
            case IMPERIAL_ARCHED_CROWN -> {
                velvetCapDome.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, rank.primaryColor());
                circletBand.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, bandColor);
                highCrownTines.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, bandColor);
                archedImperialBridge.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, bandColor);
                imperialOrb.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, 0xFFFFD84A);
            }
        }
        poseStack.popPose();
    }

    private void renderBodyMantle(PoseStack poseStack, VertexConsumer vc, int packedLight, LeaderRank rank) {
        MantleStyle mantle = rank.mantleStyle();
        if (mantle == MantleStyle.NONE) {
            return;
        }
        poseStack.pushPose();
        getParentModel().body.translateAndRotate(poseStack);

        shoulderMantle.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, rank.primaryColor());
        poseStack.pushPose();
        poseStack.mulPose(Axis.XP.rotationDegrees(4.5F));
        cloakBack.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, rank.primaryColor());
        poseStack.popPose();

        if (mantle == MantleStyle.FUR_MANTLE
                || mantle == MantleStyle.ERMINE_MANTLE
                || mantle == MantleStyle.ERMINE_CAPE
                || mantle == MantleStyle.IMPERIAL_ERMINE_CAPE) {
            ermineTrim.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, rank.trimColor());
        } else {
            ermineTrim.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, rank.accentColor());
        }
        poseStack.popPose();
    }

    private void renderHeldRegalia(PoseStack poseStack, VertexConsumer vc, int packedLight, LeaderRank rank) {
        HeldRegalia held = rank.heldRegalia();
        if (held == HeldRegalia.SCEPTER) {
            poseStack.pushPose();
            getParentModel().rightArm.translateAndRotate(poseStack);
            scepterRod.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, rank.crownColor());
            scepterHead.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, rank.primaryColor());
            poseStack.popPose();
        } else if (held == HeldRegalia.IMPERIAL_STAFF) {
            poseStack.pushPose();
            getParentModel().rightArm.translateAndRotate(poseStack);
            staffShaft.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, rank.crownColor());
            staffFinial.render(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, 0xFFFFDC55);
            poseStack.popPose();
        }
    }
}
