package com.ariesninja.charterwright.item;

import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.entity.GuardCombatStyle;
import com.ariesninja.charterwright.entity.GuardLoadout;
import com.ariesninja.charterwright.entity.GuardNpcEntity;
import com.ariesninja.charterwright.registry.CWEntities;
import com.ariesninja.charterwright.registry.CWItems;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Objects;

/**
 * Tier-initializing Guard Spawn Egg item configuring {@link GuardNpcEntity} with exact tier gear/HP,
 * {@code manualSpawn = true}, and clicked-post patrol anchoring (~20-block radius).
 */
public class TieredGuardSpawnEggItem extends DeferredSpawnEggItem {

    private final SettlementTier tier;

    public TieredGuardSpawnEggItem(SettlementTier tier, int backgroundColor, int highlightColor, Item.Properties properties) {
        super(CWEntities.GUARD_NPC, backgroundColor, highlightColor, properties);
        this.tier = Objects.requireNonNull(tier, "tier");
    }

    public SettlementTier getTier() {
        return tier;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        if (!(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.SUCCESS;
        }
        ItemStack stack = context.getItemInHand();
        BlockPos clickedPos = context.getClickedPos();
        Direction face = context.getClickedFace();
        BlockState state = level.getBlockState(clickedPos);
        BlockPos spawnPos = state.getCollisionShape(level, clickedPos).isEmpty()
                ? clickedPos
                : clickedPos.relative(face);

        spawnTieredGuard(serverLevel, stack, context.getPlayer(), spawnPos,
                !Objects.equals(clickedPos, spawnPos) && face == Direction.UP);
        return InteractionResult.CONSUME;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        BlockHitResult hit = getPlayerPOVHitResult(level, player, ClipContext.Fluid.SOURCE_ONLY);
        if (hit.getType() != HitResult.Type.BLOCK) {
            return InteractionResultHolder.pass(stack);
        }
        if (!(level instanceof ServerLevel serverLevel)) {
            return InteractionResultHolder.success(stack);
        }
        BlockPos pos = hit.getBlockPos();
        if (!(level.getBlockState(pos).getBlock() instanceof LiquidBlock)) {
            return InteractionResultHolder.pass(stack);
        }
        if (!level.mayInteract(player, pos) || !player.mayUseItemAt(pos, hit.getDirection(), stack)) {
            return InteractionResultHolder.fail(stack);
        }
        GuardNpcEntity spawned = spawnTieredGuard(serverLevel, stack, player, pos, false);
        if (spawned == null) {
            return InteractionResultHolder.pass(stack);
        }
        player.awardStat(Stats.ITEM_USED.get(this));
        return InteractionResultHolder.consume(stack);
    }

    @Nullable
    private GuardNpcEntity spawnTieredGuard(
            ServerLevel level,
            ItemStack stack,
            @Nullable Player player,
            BlockPos spawnPos,
            boolean invertY
    ) {
        BlockPos postPos = spawnPos.immutable();
        GuardNpcEntity guard = CWEntities.GUARD_NPC.get().spawn(
                level,
                spawned -> spawned.initializeFromSpawnEgg(this.tier, postPos),
                postPos,
                MobSpawnType.SPAWN_EGG,
                true,
                invertY
        );
        if (guard != null) {
            stack.consume(1, player);
            level.gameEvent(player, GameEvent.ENTITY_PLACE, guard.position());
        }
        return guard;
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext context,
            List<Component> tooltipComponents,
            TooltipFlag tooltipFlag
    ) {
        super.appendHoverText(stack, context, tooltipComponents, tooltipFlag);
        GuardLoadout loadout = GuardLoadout.forTier(this.tier, GuardCombatStyle.MELEE);
        tooltipComponents.add(Component.literal(loadout.describeSummary()).withStyle(ChatFormatting.GOLD));
        tooltipComponents.add(Component.literal("Empty-hand right-click to toggle Patrol / Hold")
                .withStyle(ChatFormatting.GRAY));
        tooltipComponents.add(CWItems.modTagTooltip());
    }
}
