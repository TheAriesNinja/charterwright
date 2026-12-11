package com.ariesninja.charterwright.raid;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.economy.BlueprintMaterialCalculator;
import com.ariesninja.charterwright.economy.CitizenEconomyService;
import com.ariesninja.charterwright.economy.MaterialRequirement;
import com.ariesninja.charterwright.economy.SupplyInventoryService;
import com.ariesninja.charterwright.engine.PlacementSorter;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Dependency-ordered post-raid restoration engine reading {@link RepairLedgerRecord} entries,
 * rebuilding Pass-1 structural blocks before Pass-2 attached props, consuming Survival stockpile
 * materials when not in Creative bypass mode.
 */
@EventBusSubscriber(modid = Charterwright.MODID)
public final class SettlementRepairEngine {

    public interface RepairWorld {
        ResourceKey<Level> dimension();

        boolean isLoaded(BlockPos pos);

        BlockState getBlockState(BlockPos pos);

        void setBlock(BlockPos pos, BlockState state);

        List<IItemHandler> queryStockpileHandlers(UUID zoneId, @Nullable BlockPos anchorPos);

        default void notifyZonePlayers(BlockPos center, String message) {
        }

        default void syncDimensionGui() {
        }

        static RepairWorld fromServerLevel(ServerLevel level) {
            return new RepairWorld() {
                @Override
                public ResourceKey<Level> dimension() {
                    return level.dimension();
                }

                @Override
                public boolean isLoaded(BlockPos pos) {
                    return level.isLoaded(pos);
                }

                @Override
                public BlockState getBlockState(BlockPos pos) {
                    return level.getBlockState(pos);
                }

                @Override
                public void setBlock(BlockPos pos, BlockState state) {
                    level.setBlock(pos, state, Block.UPDATE_ALL);
                }

                @Override
                public List<IItemHandler> queryStockpileHandlers(UUID zoneId, @Nullable BlockPos anchorPos) {
                    return CitizenEconomyService.querySettlementStockpileHandlers(level, zoneId, anchorPos);
                }

                @Override
                public void notifyZonePlayers(BlockPos center, String message) {
                    for (ServerPlayer player : level.players()) {
                        if (player.blockPosition().distSqr(center) <= 160.0D * 160.0D) {
                            player.sendSystemMessage(Component.literal(message));
                        }
                    }
                }

                @Override
                public void syncDimensionGui() {
                    SyncCivicGuiStatePayload payload = SyncCivicGuiStatePayload.captureForDimension(level);
                    for (ServerPlayer player : level.players()) {
                        PacketDistributor.sendToPlayer(player, payload);
                    }
                }
            };
        }
    }

    public record RepairBatchResult(
            int repairedCount,
            int skippedMissingMaterialCount,
            int remainingLedgerCount,
            String message
    ) {
    }

    private record QueuedRepairJob(UUID zoneId, ResourceKey<Level> dimension, boolean creativeBypass) {
    }

    private static final Object QUEUE_LOCK = new Object();
    private static final List<QueuedRepairJob> ACTIVE_REPAIRS = new ArrayList<>();

    private SettlementRepairEngine() {
    }

    public static RepairBatchResult enqueueRepair(
            @Nullable ServerLevel level,
            @Nullable UUID zoneId,
            boolean creativeBypass
    ) {
        if (level == null || level.getServer() == null || zoneId == null) {
            return new RepairBatchResult(0, 0, 0, "[Charterwright] Settlement not found.");
        }
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(level.getServer());
        Optional<RepairLedgerRecord> ledgerOpt = zoneData.getRepairLedger(zoneId);
        if (ledgerOpt.isEmpty() || ledgerOpt.get().isEmpty()) {
            return new RepairBatchResult(0, 0, 0, "[Charterwright] No raid damage recorded for this settlement.");
        }
        Optional<RaidRecord> raidOpt = zoneData.getRaid(zoneId);
        if (raidOpt.isPresent() && raidOpt.get().status() == RaidStatus.ACTIVE) {
            return new RepairBatchResult(0, 0, ledgerOpt.get().size(),
                    "[Charterwright] Wait for the active raid to conclude before starting repairs.");
        }

        synchronized (QUEUE_LOCK) {
            QueuedRepairJob existing = null;
            for (QueuedRepairJob job : ACTIVE_REPAIRS) {
                if (job.zoneId().equals(zoneId)) {
                    existing = job;
                    break;
                }
            }
            if (existing == null) {
                ACTIVE_REPAIRS.add(new QueuedRepairJob(zoneId, level.dimension(), creativeBypass));
            } else if (creativeBypass && !existing.creativeBypass()) {
                ACTIVE_REPAIRS.remove(existing);
                ACTIVE_REPAIRS.add(new QueuedRepairJob(zoneId, level.dimension(), true));
            }
        }
        return new RepairBatchResult(0, 0, ledgerOpt.get().size(),
                "[Charterwright] Queued post-raid repair for " + ledgerOpt.get().size() + " block(s).");
    }

    public static void cancelRepairForZone(@Nullable UUID zoneId) {
        if (zoneId == null) {
            return;
        }
        synchronized (QUEUE_LOCK) {
            ACTIVE_REPAIRS.removeIf(j -> j.zoneId().equals(zoneId));
        }
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        List<QueuedRepairJob> snapshot;
        synchronized (QUEUE_LOCK) {
            if (ACTIVE_REPAIRS.isEmpty()) {
                return;
            }
            snapshot = List.copyOf(ACTIVE_REPAIRS);
        }

        MinecraftServer server = event.getServer();
        if (server == null) {
            return;
        }
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(server);
        int budget = Math.max(1, Config.getBlocksPerTick());

        for (QueuedRepairJob job : snapshot) {
            ServerLevel level = server.getLevel(job.dimension());
            if (level == null) {
                cancelRepairForZone(job.zoneId());
                continue;
            }
            RepairWorld world = RepairWorld.fromServerLevel(level);
            RepairBatchResult res = executeRepairBatch(world, zoneData, job.zoneId(), job.creativeBypass(), budget);
            boolean loadedNoProgress = false;
            if (res.repairedCount() == 0 && res.remainingLedgerCount() > 0 && res.skippedMissingMaterialCount() == 0) {
                Optional<RepairLedgerRecord> remOpt = zoneData.getRepairLedger(job.zoneId());
                loadedNoProgress = remOpt.isPresent() && remOpt.get().entries().stream()
                        .allMatch(entry -> level.isLoaded(entry.pos()));
            }
            if (res.remainingLedgerCount() == 0
                    || (res.repairedCount() == 0 && res.skippedMissingMaterialCount() > 0)
                    || loadedNoProgress) {
                cancelRepairForZone(job.zoneId());
                Optional<CivicZoneRecord> zOpt = zoneData.getById(job.zoneId());
                if (zOpt.isPresent()) {
                    if (res.remainingLedgerCount() == 0) {
                        world.notifyZonePlayers(zOpt.get().charterStonePos(),
                                "[Charterwright] Settlement repairs completed for '" + zOpt.get().name() + "'.");
                    } else if (res.skippedMissingMaterialCount() > 0) {
                        world.notifyZonePlayers(zOpt.get().charterStonePos(),
                                "[Charterwright] Repair paused for '" + zOpt.get().name()
                                        + "': missing stockpile materials (" + res.remainingLedgerCount() + " block(s) remaining).");
                    }
                }
                world.syncDimensionGui();
            }
        }
    }

    public static RepairBatchResult executeRepairBatch(
            RepairWorld world,
            CharterZoneSavedData zoneData,
            UUID zoneId,
            boolean creativeBypass,
            int maxBlocks
    ) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(zoneData, "zoneData");
        Optional<CivicZoneRecord> zOpt = zoneData.getById(zoneId);
        BlockPos anchorPos = zOpt.map(z -> z.controllerPos() != null ? z.controllerPos() : z.charterStonePos()).orElse(null);
        List<IItemHandler> handlers = creativeBypass ? List.of() : world.queryStockpileHandlers(zoneId, anchorPos);
        return executeRepairBatch(world, zoneData, zoneId, handlers, creativeBypass, maxBlocks);
    }

    public static RepairBatchResult executeRepairBatch(
            RepairWorld world,
            CharterZoneSavedData zoneData,
            UUID zoneId,
            @Nullable List<IItemHandler> stockpileHandlers,
            boolean creativeBypass,
            int maxBlocks
    ) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(zoneData, "zoneData");
        Optional<RepairLedgerRecord> ledgerOpt = zoneData.getRepairLedger(zoneId);
        if (ledgerOpt.isEmpty() || ledgerOpt.get().isEmpty()) {
            return new RepairBatchResult(0, 0, 0, "No damaged blocks remaining.");
        }

        RepairLedgerRecord ledger = ledgerOpt.get();
        List<RepairLedgerRecord.DamagedBlockEntry> ordered = new ArrayList<>(ledger.entries());
        ordered.sort(Comparator
                .comparing((RepairLedgerRecord.DamagedBlockEntry e) -> PlacementSorter.isSecondaryPassBlock(e.originalState()))
                .thenComparingInt(SettlementRepairEngine::multipartOrderPriority)
                .thenComparingInt(e -> e.pos().getY())
                .thenComparingInt(e -> e.pos().getZ())
                .thenComparingInt(e -> e.pos().getX()));

        int limit = Math.max(1, maxBlocks);
        int repaired = 0;
        int missingMat = 0;
        List<BlockPos> completedPositions = new ArrayList<>();

        for (RepairLedgerRecord.DamagedBlockEntry entry : ordered) {
            if (repaired >= limit) {
                break;
            }
            BlockPos pos = entry.pos();
            if (!world.isLoaded(pos)) {
                continue;
            }
            BlockState orig = entry.originalState();
            if (orig.getBlock() instanceof DoorBlock
                    && orig.hasProperty(DoorBlock.HALF)
                    && orig.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER
                    && !(world.getBlockState(pos.below()).getBlock() instanceof DoorBlock)) {
                continue;
            }
            if (orig.getBlock() instanceof BedBlock
                    && orig.hasProperty(BedBlock.PART)
                    && orig.getValue(BedBlock.PART) == BedPart.HEAD
                    && orig.hasProperty(BedBlock.FACING)) {
                BlockPos footPos = pos.relative(orig.getValue(BedBlock.FACING).getOpposite());
                if (!(world.getBlockState(footPos).getBlock() instanceof BedBlock)) {
                    continue;
                }
            }

            if (!creativeBypass) {
                Optional<MaterialRequirement> reqOpt = BlueprintMaterialCalculator.resolveBlockRequirement(entry.originalState());
                if (reqOpt.isPresent()) {
                    MaterialRequirement req = reqOpt.get();
                    if (!SupplyInventoryService.tryConsumeSingleItem(stockpileHandlers, req.item(), req.count())) {
                        missingMat++;
                        continue;
                    }
                }
            }

            world.setBlock(pos, entry.originalState());
            completedPositions.add(pos);
            repaired++;
        }

        RepairLedgerRecord updated = ledger.withoutPositions(completedPositions);
        if (updated.isEmpty()) {
            zoneData.removeRepairLedger(zoneId);
        } else if (!completedPositions.isEmpty()) {
            zoneData.upsertRepairLedger(updated);
        }

        return new RepairBatchResult(
                repaired,
                missingMat,
                updated.size(),
                String.format("Repaired %d block(s); %d remaining.", repaired, updated.size())
        );
    }

    private static int multipartOrderPriority(RepairLedgerRecord.DamagedBlockEntry entry) {
        BlockState state = entry.originalState();
        if (state.getBlock() instanceof BedBlock && state.hasProperty(BedBlock.PART)) {
            return state.getValue(BedBlock.PART) == BedPart.FOOT ? 0 : 1;
        }
        if (state.getBlock() instanceof DoorBlock && state.hasProperty(DoorBlock.HALF)) {
            return state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER ? 0 : 1;
        }
        return 0;
    }
}
