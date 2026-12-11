package com.ariesninja.charterwright.raid;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.block.CharterStoneBlock;
import com.ariesninja.charterwright.block.CityPlannerBlock;
import com.ariesninja.charterwright.block.ConstructionControllerBlock;
import com.ariesninja.charterwright.block.GarrisonCommandPostBlock;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import com.ariesninja.charterwright.zone.ZoneStructureRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDestroyBlockEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.Objects;

/**
 * Listens for block destruction during {@link RaidStatus#ACTIVE} raids and records
 * damaged building or infrastructure blocks in {@link RepairLedgerRecord}.
 */
@EventBusSubscriber(modid = Charterwright.MODID)
public final class RaidDamageTracker {

    private RaidDamageTracker() {
    }

    @SubscribeEvent
    public static void onExplosionDetonate(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel serverLevel) || serverLevel.getServer() == null) {
            return;
        }
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(serverLevel.getServer());
        ResourceKey<Level> dimension = serverLevel.dimension();
        boolean anyLogged = false;
        for (BlockPos pos : event.getAffectedBlocks()) {
            BlockState state = serverLevel.getBlockState(pos);
            if (recordDamageIfEligible(zoneData, dimension, pos, state)) {
                anyLogged = true;
            }
        }
        if (anyLogged) {
            syncIfNeeded(serverLevel);
        }
    }

    @SubscribeEvent
    public static void onLivingDestroyBlock(LivingDestroyBlockEvent event) {
        if (event.isCanceled() || event.getEntity() == null
                || !(event.getEntity().level() instanceof ServerLevel serverLevel)
                || serverLevel.getServer() == null) {
            return;
        }
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(serverLevel.getServer());
        if (recordDamageIfEligible(zoneData, serverLevel.dimension(), event.getPos(), event.getState())) {
            syncIfNeeded(serverLevel);
        }
    }

    @SubscribeEvent
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.isCanceled()
                || !(event.getLevel() instanceof ServerLevel serverLevel)
                || serverLevel.getServer() == null) {
            return;
        }
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(serverLevel.getServer());
        if (recordDamageIfEligible(zoneData, serverLevel.dimension(), event.getPos(), event.getState())) {
            syncIfNeeded(serverLevel);
        }
    }

    public static boolean recordDamageIfEligible(
            CharterZoneSavedData zoneData,
            ResourceKey<Level> dimension,
            @Nullable BlockPos pos,
            @Nullable BlockState state
    ) {
        Objects.requireNonNull(zoneData, "zoneData");
        Objects.requireNonNull(dimension, "dimension");
        if (pos == null || state == null || state.isAir()) {
            return false;
        }
        Block block = state.getBlock();
        if (block.defaultDestroyTime() < 0.0F
                || block instanceof CharterStoneBlock
                || block instanceof ConstructionControllerBlock
                || block instanceof CityPlannerBlock
                || block instanceof GarrisonCommandPostBlock) {
            return false;
        }

        BlockPos immutable = pos.immutable();
        for (RaidRecord raid : zoneData.allRaids()) {
            if (raid.status() != RaidStatus.ACTIVE || !raid.dimension().equals(dimension)) {
                continue;
            }
            CivicZoneRecord zone = zoneData.getById(raid.zoneId()).orElse(null);
            if (zone == null || !zone.containsPos(immutable)) {
                continue;
            }
            boolean inInfra = zone.cityInfrastructureBlocks().contains(immutable);
            boolean inStructure = isInsideBuiltStructure(zone, immutable);
            if (!inInfra && !inStructure) {
                continue;
            }

            RepairLedgerRecord existing = zoneData.getRepairLedger(zone.zoneId())
                    .orElseGet(() -> new RepairLedgerRecord(zone.zoneId(), dimension, java.util.List.of()));
            RepairLedgerRecord updated = existing.withLoggedDamage(immutable, state, inInfra);
            if (updated.size() > existing.size()) {
                zoneData.upsertRepairLedger(updated);
                return true;
            }
            return false;
        }
        return false;
    }

    private static boolean isInsideBuiltStructure(CivicZoneRecord zone, BlockPos pos) {
        for (ZoneStructureRecord st : zone.structures()) {
            if (st.status().isOccupant() && st.bounds().isInside(pos)) {
                return true;
            }
        }
        return false;
    }

    private static void syncIfNeeded(ServerLevel serverLevel) {
        SyncCivicGuiStatePayload payload = SyncCivicGuiStatePayload.captureForDimension(serverLevel);
        for (ServerPlayer player : serverLevel.players()) {
            PacketDistributor.sendToPlayer(player, payload);
        }
    }
}
