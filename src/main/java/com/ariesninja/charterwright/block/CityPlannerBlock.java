package com.ariesninja.charterwright.block;

import com.ariesninja.charterwright.city.CityBuildQueueManager;
import com.ariesninja.charterwright.engine.ZoneBuildJobEngine;
import com.ariesninja.charterwright.entity.BuilderNpcManager;
import com.ariesninja.charterwright.entity.SettlementCitizenManager;
import com.ariesninja.charterwright.entity.SettlementGarrisonManager;
import com.ariesninja.charterwright.entity.SettlementLeaderManager;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload;
import com.ariesninja.charterwright.registry.CWItems;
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

/**
 * Physical City Planner block combining Charter Stone claim and automated Staged City generation
 * behind a single {@code MenuProvider} GUI.
 */
public class CityPlannerBlock extends BaseEntityBlock {

    public static final MapCodec<CityPlannerBlock> CODEC = simpleCodec(CityPlannerBlock::new);

    public CityPlannerBlock(Properties properties) {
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
        return new CityPlannerBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level.isClientSide() || !(level instanceof ServerLevel serverLevel)) {
            return;
        }
        if (placer instanceof ServerPlayer player && level.getBlockEntity(pos) instanceof CityPlannerBlockEntity be) {
            be.ensureZoneRegistered(serverLevel, player.getUUID(), player.getName().getString());
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        if (level.isClientSide() || !(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.SUCCESS;
        }
        if (player instanceof ServerPlayer serverPlayer && level.getBlockEntity(pos) instanceof CityPlannerBlockEntity be) {
            be.ensureZoneRegistered(serverLevel, serverPlayer.getUUID(), serverPlayer.getName().getString());
            PacketDistributor.sendToPlayer(serverPlayer, SyncCivicGuiStatePayload.captureForDimension(serverLevel));
            serverPlayer.openMenu(be, pos);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel
                && level.getBlockEntity(pos) instanceof CityPlannerBlockEntity be) {
            if (be.getActiveCityJobId() != null) {
                CityBuildQueueManager.cancelJob(serverLevel, be.getActiveCityJobId());
            }
            if (be.getZoneId() != null) {
                ZoneBuildJobEngine.destroyZoneAndCascadeDeconstruct(serverLevel, be.getZoneId());
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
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
