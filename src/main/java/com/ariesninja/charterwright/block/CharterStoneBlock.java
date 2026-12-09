package com.ariesninja.charterwright.block;

import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import javax.annotation.Nullable;
import java.util.Optional;
import java.util.UUID;

/**
 * Physical Charter Stone block representing the anchor point of a settlement.
 * Placing it on the server attempts to found an OUTPOST settlement; right-clicking
 * displays settlement status; breaking it preserves settlement persistence.
 */
public class CharterStoneBlock extends Block {

    public record PlacementOutcome(boolean founded, @Nullable SettlementRecord settlement, String message) {
    }

    public CharterStoneBlock(Properties properties) {
        super(properties);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level.isClientSide() || !(level instanceof ServerLevel serverLevel)) {
            return;
        }
        if (!(placer instanceof ServerPlayer player)) {
            return;
        }

        CharterSavedData data = CharterSavedData.get(serverLevel.getServer());
        PlacementOutcome outcome = handlePlacement(
                data,
                player.getUUID(),
                player.getName().getString(),
                serverLevel.dimension(),
                pos
        );
        player.sendSystemMessage(Component.literal(outcome.message()));
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        if (level.isClientSide() || !(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.SUCCESS;
        }

        CharterSavedData data = CharterSavedData.get(serverLevel.getServer());
        Optional<SettlementRecord> settlement = SettlementManager.findByCharterStone(data, serverLevel.dimension(), pos)
                .or(() -> SettlementManager.findAt(data, serverLevel.dimension(), pos));

        if (settlement.isPresent()) {
            player.sendSystemMessage(Component.literal(formatStatusMessage(settlement.get())));
        } else {
            player.sendSystemMessage(Component.literal(
                    "[Charterwright] Unclaimed Charter Stone at (" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + ")."
            ));
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel) {
            CharterSavedData data = CharterSavedData.get(serverLevel.getServer());
            Optional<String> warning = handleBreak(data, serverLevel.dimension(), pos);
            warning.ifPresent(msg -> player.sendSystemMessage(Component.literal(msg)));
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    /**
     * Attempts to found an OUTPOST settlement centered at {@code pos}.
     */
    public static PlacementOutcome handlePlacement(
            CharterSavedData data,
            UUID ownerUuid,
            String playerName,
            ResourceKey<Level> dimension,
            BlockPos pos
    ) {
        String defaultName = playerName + "'s Outpost";
        SettlementManager.OperationResult result = SettlementManager.foundSettlement(
                data,
                defaultName,
                ownerUuid,
                dimension,
                pos
        );
        if (result.success() && result.settlement() != null) {
            SettlementRecord record = result.settlement();
            return new PlacementOutcome(
                    true,
                    record,
                    String.format(
                            "[Charterwright] Founded %s '%s' [%s] covering X:%d..%d, Z:%d..%d.",
                            record.tier().name(),
                            record.name(),
                            record.settlementId(),
                            record.minX(),
                            record.maxX(),
                            record.minZ(),
                            record.maxZ()
                    )
            );
        }
        return new PlacementOutcome(
                false,
                result.settlement(),
                "[Charterwright] Warning: Cannot establish settlement here — " + result.message()
        );
    }

    /**
     * Formats the human-readable status message shown when inspecting a Charter Stone.
     */
    public static String formatStatusMessage(SettlementRecord record) {
        return String.format(
                "[Charterwright] Settlement '%s' | Tier: %s | Owner: %s | Bounds: X[%d..%d], Z[%d..%d] | Status: Active",
                record.name(),
                record.tier().name(),
                record.ownerUuid(),
                record.minX(),
                record.maxX(),
                record.minZ(),
                record.maxZ()
        );
    }

    /**
     * Handles breaking a Charter Stone without deleting its SettlementRecord from SavedData.
     *
     * @return a warning message if a settlement is anchored at {@code pos}
     */
    public static Optional<String> handleBreak(CharterSavedData data, ResourceKey<Level> dimension, BlockPos pos) {
        return SettlementManager.findByCharterStone(data, dimension, pos)
                .map(record -> String.format(
                        "[Charterwright] Warning: Charter Stone removed for '%s', but the settlement remains registered until explicitly abandoned.",
                        record.name()
                ));
    }
}
