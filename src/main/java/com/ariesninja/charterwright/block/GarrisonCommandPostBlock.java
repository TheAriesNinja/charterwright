package com.ariesninja.charterwright.block;

import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload;
import com.ariesninja.charterwright.registry.CWItems;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Optional;

/**
 * Placeable {@code charterwright:garrison_command_post} block binding non-destructively to
 * a nearby/enclosing settlement {@link CivicZoneRecord} and opening the Garrison &amp; Raid Defense UI.
 */
public class GarrisonCommandPostBlock extends BaseEntityBlock {

    public static final MapCodec<GarrisonCommandPostBlock> CODEC = simpleCodec(GarrisonCommandPostBlock::new);

    public GarrisonCommandPostBlock(Properties properties) {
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
        return new GarrisonCommandPostBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level.isClientSide() || !(level instanceof ServerLevel serverLevel)) {
            return;
        }
        if (level.getBlockEntity(pos) instanceof GarrisonCommandPostBlockEntity be) {
            Optional<CivicZoneRecord> bound = be.bindToBestZone(serverLevel);
            if (placer instanceof ServerPlayer player) {
                if (bound.isPresent()) {
                    CivicZoneRecord z = bound.get();
                    player.sendSystemMessage(Component.literal(
                            "[Charterwright] Garrison Command Post linked to '" + z.name() + "' (" + z.tier().displayName() + ")."));
                } else {
                    player.sendSystemMessage(Component.literal(
                            "[Charterwright] Garrison Command Post placed. Place a Charter Stone or City Planner nearby to bind."));
                }
            }
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        if (level.isClientSide() || !(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.SUCCESS;
        }
        if (player instanceof ServerPlayer serverPlayer && level.getBlockEntity(pos) instanceof GarrisonCommandPostBlockEntity be) {
            be.bindToBestZone(serverLevel);
            PacketDistributor.sendToPlayer(serverPlayer, SyncCivicGuiStatePayload.captureForDimension(serverLevel));
            serverPlayer.openMenu(be, pos);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof GarrisonCommandPostBlockEntity be) {
            be.clearBinding();
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock())
                && !level.isClientSide()
                && level.getBlockEntity(pos) instanceof GarrisonCommandPostBlockEntity be) {
            be.clearBinding();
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
