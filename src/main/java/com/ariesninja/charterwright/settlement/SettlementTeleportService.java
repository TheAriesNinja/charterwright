package com.ariesninja.charterwright.settlement;

import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.entity.BuilderNpcEntity;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;

import javax.annotation.Nullable;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Handles Charter Stone inter-settlement teleportation across same and cross dimensions,
 * enforcing 0 cost in Creative/Spectator mode and 1 Emerald cost in Survival/Adventure mode.
 */
public final class SettlementTeleportService {

    public static final int TELEPORT_EMERALD_COST = 1;

    public record TeleportResult(boolean success, String message, @Nullable BlockPos arrivalPos) {
        public static TeleportResult ok(String message, BlockPos arrivalPos) {
            return new TeleportResult(true, message, arrivalPos);
        }

        public static TeleportResult fail(String message) {
            return new TeleportResult(false, message, null);
        }
    }

    private SettlementTeleportService() {
    }

    public static boolean isFreeTeleport(boolean creativeOrSpectator) {
        return creativeOrSpectator;
    }

    public static boolean canAffordTeleport(
            boolean creativeOrSpectator,
            int playerEmeralds,
            int treasuryEmeralds
    ) {
        if (isFreeTeleport(creativeOrSpectator)) {
            return true;
        }
        return (Math.max(0, playerEmeralds) + Math.max(0, treasuryEmeralds)) >= TELEPORT_EMERALD_COST;
    }

    public static String costTooltip(boolean creativeOrSpectator) {
        return creativeOrSpectator ? "Free in Creative" : "Cost: 1 Emerald";
    }

    public static int countEmeraldsInAdjacentTreasury(@Nullable ServerLevel level, @Nullable BlockPos stonePos) {
        if (level == null || stonePos == null) {
            return 0;
        }
        int total = 0;
        for (Direction dir : Direction.values()) {
            BlockPos adj = stonePos.relative(dir);
            if (!level.isLoaded(adj)) {
                continue;
            }
            IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, adj, dir.getOpposite());
            if (handler == null) {
                handler = level.getCapability(Capabilities.ItemHandler.BLOCK, adj, null);
            }
            if (handler == null) {
                continue;
            }
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                ItemStack stack = handler.getStackInSlot(slot);
                if (stack.is(Items.EMERALD)) {
                    total += stack.getCount();
                }
            }
        }
        return total;
    }

    public static boolean consumeTeleportCost(
            ServerPlayer player,
            ServerLevel originLevel,
            @Nullable BlockPos originStonePos
    ) {
        Objects.requireNonNull(player, "player");
        if (isFreeTeleport(player.isCreative() || player.isSpectator())) {
            return true;
        }
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.is(Items.EMERALD) && stack.getCount() >= TELEPORT_EMERALD_COST) {
                stack.shrink(TELEPORT_EMERALD_COST);
                inv.setChanged();
                return true;
            }
        }
        if (originLevel != null && originStonePos != null) {
            for (Direction dir : Direction.values()) {
                BlockPos adj = originStonePos.relative(dir);
                if (!originLevel.isLoaded(adj)) {
                    continue;
                }
                IItemHandler handler = originLevel.getCapability(Capabilities.ItemHandler.BLOCK, adj, dir.getOpposite());
                if (handler == null) {
                    handler = originLevel.getCapability(Capabilities.ItemHandler.BLOCK, adj, null);
                }
                if (handler == null) {
                    continue;
                }
                for (int slot = 0; slot < handler.getSlots(); slot++) {
                    ItemStack stack = handler.getStackInSlot(slot);
                    if (stack.is(Items.EMERALD)) {
                        ItemStack extracted = handler.extractItem(slot, TELEPORT_EMERALD_COST, false);
                        if (extracted.getCount() >= TELEPORT_EMERALD_COST) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    public static BlockPos findSafeArrivalPos(BuilderNpcEntity.BlockGridView grid, BlockPos destStonePos) {
        Objects.requireNonNull(grid, "grid");
        Objects.requireNonNull(destStonePos, "destStonePos");
        int[][] offsets = {
                {1, 0}, {-1, 0}, {0, 1}, {0, -1},
                {2, 0}, {-2, 0}, {0, 2}, {0, -2},
                {1, 1}, {-1, 1}, {1, -1}, {-1, -1}
        };
        for (int dy : new int[]{0, 1, -1}) {
            for (int[] off : offsets) {
                BlockPos cand = destStonePos.offset(off[0], dy, off[1]);
                if (BuilderNpcEntity.isSafeStandPosition(grid, cand)) {
                    return cand.immutable();
                }
            }
        }
        return destStonePos.above().immutable();
    }

    public static TeleportResult teleportPlayer(
            ServerPlayer player,
            @Nullable UUID destSettlementId,
            @Nullable BlockPos originStonePos
    ) {
        Objects.requireNonNull(player, "player");
        MinecraftServer server = player.getServer();
        if (server == null || destSettlementId == null) {
            return TeleportResult.fail("[Charterwright] Invalid destination settlement.");
        }

        CharterSavedData settlementData = CharterSavedData.get(server);
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(server);
        Optional<SettlementRecord> sOpt = settlementData.getById(destSettlementId);
        Optional<CivicZoneRecord> zOpt = zoneData.getById(destSettlementId);
        if (sOpt.isEmpty() && zOpt.isEmpty()) {
            return TeleportResult.fail("[Charterwright] Destination settlement no longer exists.");
        }

        String destName = sOpt.map(SettlementRecord::name).orElseGet(() -> zOpt.get().name());
        ResourceKey<Level> destDim = sOpt.map(SettlementRecord::dimension).orElseGet(() -> zOpt.get().dimension());
        BlockPos destStonePos = sOpt.map(SettlementRecord::charterStonePos).orElseGet(() -> zOpt.get().charterStonePos());

        ServerLevel targetLevel = server.getLevel(destDim);
        if (targetLevel == null) {
            return TeleportResult.fail("[Charterwright] Destination dimension is unavailable.");
        }

        boolean free = isFreeTeleport(player.isCreative() || player.isSpectator());
        ServerLevel originLevel = player.serverLevel();
        if (!free && !consumeTeleportCost(player, originLevel, originStonePos)) {
            return TeleportResult.fail(
                    "[Charterwright] Teleporting to '" + destName + "' requires 1 Emerald in Survival/Adventure mode.");
        }

        // Preload destination chunk before probing safe arrival pad
        targetLevel.getChunk(destStonePos);
        BlockPos arrival = findSafeArrivalPos(BuilderNpcEntity.BlockGridView.fromLevel(targetLevel), destStonePos);

        originLevel.playSound(null, player.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.7F, 1.0F);
        player.teleportTo(
                targetLevel,
                arrival.getX() + 0.5D,
                arrival.getY(),
                arrival.getZ() + 0.5D,
                Set.of(),
                player.getYRot(),
                player.getXRot()
        );
        targetLevel.playSound(null, arrival, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.8F, 1.1F);

        String costNote = free ? "Free" : "1 Emerald";
        player.displayClientMessage(Component.literal(
                "[Charterwright] Teleported to '" + destName + "' (" + costNote + ")."), true);
        return TeleportResult.ok(
                "[Charterwright] Teleported to '" + destName + "' at (" + arrival.toShortString() + ") [" + costNote + "].",
                arrival
        );
    }
}
