package com.ariesninja.charterwright.client.render;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.block.ConstructionControllerBlock;
import com.ariesninja.charterwright.client.ClientBlueprintCatalogCache;
import com.ariesninja.charterwright.client.ClientZoneStateCache;
import com.ariesninja.charterwright.item.BlueprintBookItem;
import com.ariesninja.charterwright.item.BlueprintBookSelection;
import com.ariesninja.charterwright.network.BlueprintCatalogEntry;
import com.ariesninja.charterwright.network.CWNetwork;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload.CityProgressSummary;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload.ZoneSummary;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.Optional;

/**
 * Lightweight client wireframe preview rendering O(1) bounding-box lines and an entrance-face indicator
 * when holding the Architect's Blueprint Book.
 */
@EventBusSubscriber(modid = Charterwright.MODID, value = Dist.CLIENT)
public final class BlueprintPreviewRenderer {

    private BlueprintPreviewRenderer() {
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null) {
            return;
        }

        ItemStack heldBook = CWNetwork.findHeldBook(player.getMainHandItem(), player.getOffhandItem());
        boolean showZones = ClientZoneStateCache.isShowZoneBounds();
        boolean showCities = ClientZoneStateCache.isShowCityBounds();
        if (heldBook.isEmpty() && !showZones && !showCities) {
            return;
        }

        PoseStack poseStack = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();
        VertexConsumer consumer = bufferSource.getBuffer(RenderType.lines());

        poseStack.pushPose();
        poseStack.translate(-cam.x, -cam.y, -cam.z);

        if (showZones) {
            for (ZoneSummary zone : ClientZoneStateCache.getZones()) {
                BoundingBox cb = zone.cubeBounds();
                AABB cubeAabb = new AABB(cb.minX(), cb.minY(), cb.minZ(), cb.maxX() + 1, cb.maxY() + 1, cb.maxZ() + 1);
                LevelRenderer.renderLineBox(poseStack, consumer, cubeAabb, 0.9F, 0.85F, 0.2F, 0.75F);
            }
        }
        if (showCities) {
            CityProgressSummary city = ClientZoneStateCache.getActiveCity();
            if (city != null) {
                BoundingBox cb = city.cityBounds();
                AABB cityAabb = new AABB(cb.minX(), cb.minY(), cb.minZ(), cb.maxX() + 1, cb.maxY() + 1, cb.maxZ() + 1);
                LevelRenderer.renderLineBox(poseStack, consumer, cityAabb, 0.35F, 0.75F, 1.0F, 0.8F);
            }
        }

        if (!heldBook.isEmpty()) {
            BlueprintBookSelection selection = BlueprintBookItem.getSelection(heldBook);
            if (selection.scanMode()) {
                if (selection.scanCorner1() != null) {
                    BlockPos c1 = selection.scanCorner1();
                    LevelRenderer.renderLineBox(poseStack, consumer,
                            new AABB(c1.getX(), c1.getY(), c1.getZ(), c1.getX() + 1, c1.getY() + 1, c1.getZ() + 1),
                            0.15F, 1.0F, 0.35F, 1.0F);
                }
                if (selection.scanCorner2() != null) {
                    BlockPos c2 = selection.scanCorner2();
                    LevelRenderer.renderLineBox(poseStack, consumer,
                            new AABB(c2.getX(), c2.getY(), c2.getZ(), c2.getX() + 1, c2.getY() + 1, c2.getZ() + 1),
                            0.20F, 0.85F, 1.0F, 1.0F);
                }
                selection.scanBoundingBox().ifPresent(sb -> {
                    AABB box = new AABB(sb.minX(), sb.minY(), sb.minZ(), sb.maxX() + 1, sb.maxY() + 1, sb.maxZ() + 1);
                    if (selection.isScanVolumeValid()) {
                        LevelRenderer.renderLineBox(poseStack, consumer, box, 1.0F, 0.85F, 0.15F, 0.95F);
                    } else {
                        LevelRenderer.renderLineBox(poseStack, consumer, box, 1.0F, 0.20F, 0.20F, 0.95F);
                    }
                });
                if (mc.hitResult instanceof BlockHitResult blockHit && blockHit.getType() == HitResult.Type.BLOCK) {
                    BlockPos hp = blockHit.getBlockPos();
                    LevelRenderer.renderLineBox(poseStack, consumer,
                            new AABB(hp.getX(), hp.getY(), hp.getZ(), hp.getX() + 1, hp.getY() + 1, hp.getZ() + 1),
                            1.0F, 1.0F, 1.0F, 0.45F);
                }
            } else if (mc.hitResult instanceof BlockHitResult blockHit && blockHit.getType() == HitResult.Type.BLOCK) {
                Optional<BlueprintCatalogEntry> entryOpt = ClientBlueprintCatalogCache.getEntry(selection.selectedBlueprintId())
                        .or(() -> TemplateRegistry.get(selection.selectedBlueprintId()).map(BlueprintCatalogEntry::fromBlueprint));
                if (entryOpt.isPresent()) {
                    BlueprintCatalogEntry entry = entryOpt.get();
                    BlockPos hitPos = blockHit.getBlockPos();
                    PreviewBoundsCalculator.PreviewBox preview =
                            (mc.level.getBlockState(hitPos).getBlock() instanceof ConstructionControllerBlock)
                                    ? PreviewBoundsCalculator.calculateForController(
                                            hitPos, entry.width(), entry.height(), entry.length(),
                                            player.getDirection().getOpposite(), selection.rotationSteps())
                                    : PreviewBoundsCalculator.calculate(
                                            hitPos.above(), entry.width(), entry.height(), entry.length(),
                                            player.getDirection().getOpposite(), selection.rotationSteps());

                    ClientZoneStateCache.PreviewEvaluation eval = ClientZoneStateCache.evaluatePreview(preview.footprintBox());
                    float r = 0.2F, g = 0.9F, b = 1.0F;
                    if (eval.status() == ClientZoneStateCache.ZonePreviewStatus.VALID_IN_ZONE) {
                        r = 0.15F; g = 1.0F; b = 0.30F;
                        if (eval.warningMessage() != null && (mc.level.getGameTime() % 20L) == 0L) {
                            mc.gui.setOverlayMessage(Component.literal("§a[Charterwright] " + eval.warningMessage()), false);
                        }
                    } else if (eval.status() == ClientZoneStateCache.ZonePreviewStatus.OUT_OF_BOUNDS
                            || eval.status() == ClientZoneStateCache.ZonePreviewStatus.OVERLAPS_STRUCTURE) {
                        r = 1.0F; g = 0.20F; b = 0.20F;
                        if (eval.warningMessage() != null && (mc.level.getGameTime() % 10L) == 0L) {
                            mc.gui.setOverlayMessage(Component.literal("§c[Charterwright] " + eval.warningMessage()), false);
                        }
                    }
                    LevelRenderer.renderLineBox(poseStack, consumer, preview.footprintBox(), r, g, b, 0.95F);
                    LevelRenderer.renderLineBox(poseStack, consumer, preview.entranceMarkerBox(), 1.0F, 0.65F, 0.1F, 1.0F);
                }
            }
        }

        poseStack.popPose();
        bufferSource.endBatch(RenderType.lines());
    }
}
