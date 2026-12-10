package com.ariesninja.charterwright.client.render;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.block.ConstructionControllerBlock;
import com.ariesninja.charterwright.client.ClientBlueprintCatalogCache;
import com.ariesninja.charterwright.item.BlueprintBookItem;
import com.ariesninja.charterwright.item.BlueprintBookSelection;
import com.ariesninja.charterwright.network.BlueprintCatalogEntry;
import com.ariesninja.charterwright.network.CWNetwork;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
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
        if (heldBook.isEmpty()) {
            return;
        }

        if (!(mc.hitResult instanceof BlockHitResult blockHit) || blockHit.getType() != HitResult.Type.BLOCK) {
            return;
        }

        BlueprintBookSelection selection = BlueprintBookItem.getSelection(heldBook);
        Optional<BlueprintCatalogEntry> entryOpt = ClientBlueprintCatalogCache.getEntry(selection.selectedBlueprintId())
                .or(() -> TemplateRegistry.get(selection.selectedBlueprintId()).map(BlueprintCatalogEntry::fromBlueprint));
        if (entryOpt.isEmpty()) {
            return;
        }

        BlueprintCatalogEntry entry = entryOpt.get();
        BlockPos hitPos = blockHit.getBlockPos();
        PreviewBoundsCalculator.PreviewBox preview =
                (mc.level.getBlockState(hitPos).getBlock() instanceof ConstructionControllerBlock)
                        ? PreviewBoundsCalculator.calculateForController(
                                hitPos,
                                entry.width(),
                                entry.height(),
                                entry.length(),
                                player.getDirection().getOpposite(),
                                selection.rotationSteps())
                        : PreviewBoundsCalculator.calculate(
                                hitPos.above(),
                                entry.width(),
                                entry.height(),
                                entry.length(),
                                player.getDirection().getOpposite(),
                                selection.rotationSteps());

        PoseStack poseStack = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();
        VertexConsumer consumer = bufferSource.getBuffer(RenderType.lines());

        poseStack.pushPose();
        poseStack.translate(-cam.x, -cam.y, -cam.z);
        LevelRenderer.renderLineBox(poseStack, consumer, preview.footprintBox(), 0.2F, 0.9F, 1.0F, 0.9F);
        LevelRenderer.renderLineBox(poseStack, consumer, preview.entranceMarkerBox(), 1.0F, 0.65F, 0.1F, 1.0F);
        poseStack.popPose();

        bufferSource.endBatch(RenderType.lines());
    }
}
