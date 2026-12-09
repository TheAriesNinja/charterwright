package com.ariesninja.charterwright.block;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.registry.CWBlockEntities;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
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

        if (controller.getState() == ControllerState.IDLE) {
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

        List<IItemHandler> adjacent = ConstructionControllerBlockEntity.queryAdjacentInventories(serverLevel, pos);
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
