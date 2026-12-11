package com.ariesninja.charterwright.block;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.item.BlueprintBookItem;
import com.ariesninja.charterwright.item.BlueprintBookSelection;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload;
import com.ariesninja.charterwright.registry.CWBlockEntities;
import com.ariesninja.charterwright.registry.CWItems;
import com.ariesninja.charterwright.zone.CivicCorePairingService;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Optional;

/**
 * Physical Construction Controller block driving survival builds from adjacent supply chests.
 */
public class ConstructionControllerBlock extends BaseEntityBlock {

    public static final MapCodec<ConstructionControllerBlock> CODEC =
            simpleCodec(ConstructionControllerBlock::new);

    public ConstructionControllerBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ConstructionControllerBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level,
            BlockState state,
            BlockEntityType<T> blockEntityType
    ) {
        if (level.isClientSide()) {
            return null;
        }
        return createTickerHelper(
                blockEntityType,
                CWBlockEntities.CONSTRUCTION_CONTROLLER.get(),
                ConstructionControllerBlockEntity::serverTick
        );
    }

    @Override
    protected ItemInteractionResult useItemOn(
            ItemStack stack,
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            BlockHitResult hitResult
    ) {
        if (!(stack.getItem() instanceof BlueprintBookItem)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (level.isClientSide() || !(level instanceof ServerLevel serverLevel) || !(player instanceof ServerPlayer serverPlayer)) {
            return ItemInteractionResult.sidedSuccess(level.isClientSide());
        }
        if (!(level.getBlockEntity(pos) instanceof ConstructionControllerBlockEntity controller)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }

        BlueprintBookSelection selection = BlueprintBookItem.getSelection(stack);
        ResourceLocation targetId = selection.selectedBlueprintId();
        Optional<BlueprintDefinition> bpOpt = targetId != null ? TemplateRegistry.get(targetId) : Optional.empty();
        if (bpOpt.isEmpty()) {
            serverPlayer.sendSystemMessage(Component.literal(
                    "[Charterwright] Selected blueprint '" + targetId + "' is not registered on this server."
            ));
            return ItemInteractionResult.sidedSuccess(false);
        }

        ControllerState currentState = controller.getState();
        if (currentState == ControllerState.IDLE
                || currentState == ControllerState.COMPLETED
                || currentState == ControllerState.CANCELLED) {
            BlueprintDefinition blueprint = bpOpt.get();
            Direction effectiveFacing = ConstructionControllerBlockEntity.computeEffectiveFacing(
                    serverPlayer.getDirection().getOpposite(),
                    selection.rotationSteps()
            );
            boolean creativeBypass = serverPlayer.getAbilities().instabuild;

            boolean started = controller.assignAndStart(
                    serverLevel,
                    blueprint,
                    effectiveFacing,
                    selection.mirrorMode(),
                    selection.terrainPolicy(),
                    selection.palette(),
                    serverPlayer.getUUID(),
                    creativeBypass
            );
            if (started) {
                String modeLabel = creativeBypass ? "Creative" : "Survival";
                serverPlayer.sendSystemMessage(Component.literal(String.format(
                        "[Charterwright] Started '%s' (%s) | Facing: %s (%d°) | Mirror: %s | Palette: %s | Mode: %s",
                        blueprint.displayName(),
                        controller.getState().displayName(),
                        effectiveFacing.getName(),
                        selection.rotationDegrees(),
                        selection.mirrorMode().name(),
                        selection.palette().displayName(),
                        modeLabel
                )));
            } else {
                String reason = controller.getLastFailureReason() != null
                        ? controller.getLastFailureReason()
                        : "Site validation failed.";
                serverPlayer.sendSystemMessage(Component.literal(
                        "[Charterwright] Cannot start worksite: " + reason
                ));
            }
        } else {
            List<IItemHandler> adjacent = controller.querySupplyInventories(serverLevel);
            serverPlayer.sendSystemMessage(Component.literal(controller.formatStatusSummary(adjacent)));
        }

        return ItemInteractionResult.sidedSuccess(false);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level.isClientSide() || !(level instanceof ServerLevel serverLevel) || !(placer instanceof ServerPlayer player)) {
            return;
        }
        CivicCorePairingService.PairingResult pairing = CivicCorePairingService.pairOrBindInSettlement(
                serverLevel, pos, player.getUUID(), player.getName().getString());
        player.sendSystemMessage(Component.literal("[Charterwright] " + pairing.message()));
        PacketDistributor.sendToPlayer(player, SyncCivicGuiStatePayload.captureForDimension(serverLevel));
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            BlockHitResult hitResult
    ) {
        if (level.isClientSide() || !(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.SUCCESS;
        }
        if (!(level.getBlockEntity(pos) instanceof ConstructionControllerBlockEntity controller)) {
            return InteractionResult.PASS;
        }
        if (player instanceof ServerPlayer serverPlayer) {
            PacketDistributor.sendToPlayer(serverPlayer, SyncCivicGuiStatePayload.captureForDimension(serverLevel));
            serverPlayer.openMenu(controller, pos);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel) {
            if (level.getBlockEntity(pos) instanceof ConstructionControllerBlockEntity controller) {
                controller.cancelAndRelease();
            }
            CivicCorePairingService.unpairAnchor(serverLevel, pos);
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && !level.isClientSide() && level instanceof ServerLevel serverLevel) {
            if (level.getBlockEntity(pos) instanceof ConstructionControllerBlockEntity controller) {
                controller.cancelAndRelease();
            }
            CivicCorePairingService.unpairAnchor(serverLevel, pos);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            Item.TooltipContext context,
            List<Component> tooltipComponents,
            TooltipFlag tooltipFlag
    ) {
        super.appendHoverText(stack, context, tooltipComponents, tooltipFlag);
        tooltipComponents.add(CWItems.modTagTooltip());
    }
}
