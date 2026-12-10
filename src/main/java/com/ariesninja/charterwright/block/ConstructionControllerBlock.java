package com.ariesninja.charterwright.block;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.item.BlueprintBookItem;
import com.ariesninja.charterwright.item.BlueprintBookSelection;
import com.ariesninja.charterwright.registry.CWBlockEntities;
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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.items.IItemHandler;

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

        if (controller.getState() != ControllerState.IDLE
                && controller.getState() != ControllerState.CANCELLED
                && player.isShiftKeyDown()) {
            boolean cancelled = controller.startCancelOrDeconstruct();
            if (cancelled) {
                String msg = controller.getState() == ControllerState.DECONSTRUCTING
                        ? "[Charterwright] Deconstructing placed structure cleanly (" + controller.getDeconstructTotalCount() + " blocks)..."
                        : "[Charterwright] Cancelled worksite and released spatial reservation.";
                player.sendSystemMessage(Component.literal(msg));
            }
            return InteractionResult.CONSUME;
        }

        if (controller.getState() == ControllerState.IDLE || controller.getState() == ControllerState.CANCELLED) {
            if (player.isShiftKeyDown()) {
                ResourceLocation selected = controller.cycleBlueprint();
                String display = TemplateRegistry.get(selected)
                        .map(BlueprintDefinition::displayName)
                        .orElse(selected.toString());
                player.sendSystemMessage(Component.literal(
                        "[Charterwright] Selected blueprint: " + selected + " (" + display + "). Right-click without sneaking to start."
                ));
                return InteractionResult.CONSUME;
            }

            ResourceLocation targetId = controller.getEffectiveBlueprintId();
            Optional<BlueprintDefinition> bpOpt = TemplateRegistry.get(targetId);
            if (bpOpt.isEmpty()) {
                player.sendSystemMessage(Component.literal(
                        "[Charterwright] Blueprint '" + targetId + "' is not registered."
                ));
                return InteractionResult.CONSUME;
            }

            Direction facing = player.getDirection().getOpposite();
            boolean started = controller.assignAndStart(
                    serverLevel,
                    bpOpt.get(),
                    facing,
                    player.getUUID(),
                    player.isCreative()
            );
            if (!started) {
                player.sendSystemMessage(Component.literal(
                        "[Charterwright] Cannot start controller: "
                                + (controller.getLastFailureReason() != null
                                ? controller.getLastFailureReason()
                                : "Site validation failed.")
                ));
                return InteractionResult.CONSUME;
            }
        }

        List<IItemHandler> adjacent = controller.querySupplyInventories(serverLevel);
        player.sendSystemMessage(Component.literal(controller.formatStatusSummary(adjacent)));
        return InteractionResult.CONSUME;
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof ConstructionControllerBlockEntity controller) {
            controller.cancelAndRelease();
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && !level.isClientSide()) {
            if (level.getBlockEntity(pos) instanceof ConstructionControllerBlockEntity controller) {
                controller.cancelAndRelease();
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
