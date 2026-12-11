package com.ariesninja.charterwright.block;

import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload;
import com.ariesninja.charterwright.network.SyncPodiumRosterPayload;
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
 * Civic Information Podium ({@code charterwright:information_podium}): displays a live
 * settlement census, NPC morale/housing/task status, and remote Refocus / Recall controls.
 */
public class InformationPodiumBlock extends BaseEntityBlock {

    public static final MapCodec<InformationPodiumBlock> CODEC = simpleCodec(InformationPodiumBlock::new);

    public InformationPodiumBlock(Properties properties) {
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
        return new InformationPodiumBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level.isClientSide() || !(level instanceof ServerLevel serverLevel)) {
            return;
        }
        if (level.getBlockEntity(pos) instanceof InformationPodiumBlockEntity be) {
            Optional<CivicZoneRecord> bound = be.bindToBestZone(serverLevel);
            if (placer instanceof ServerPlayer player) {
                if (bound.isPresent()) {
                    CivicZoneRecord z = bound.get();
                    player.sendSystemMessage(Component.literal(
                            "[Charterwright] Information Podium linked to '" + z.name() + "' (" + z.tier().displayName() + ")."));
                } else {
                    player.sendSystemMessage(Component.literal(
                            "[Charterwright] Information Podium placed. Place a Charter Stone or City Planner nearby to bind."));
                }
            }
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        if (level.isClientSide() || !(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.SUCCESS;
        }
        if (player instanceof ServerPlayer serverPlayer && level.getBlockEntity(pos) instanceof InformationPodiumBlockEntity be) {
            Optional<CivicZoneRecord> zone = be.bindToBestZone(serverLevel);
            PacketDistributor.sendToPlayer(serverPlayer, SyncCivicGuiStatePayload.captureForDimension(serverLevel));
            PacketDistributor.sendToPlayer(serverPlayer, SyncPodiumRosterPayload.capture(serverLevel, pos, zone.orElse(null)));
            serverPlayer.openMenu(be, pos);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof InformationPodiumBlockEntity be) {
            be.clearBinding();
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
