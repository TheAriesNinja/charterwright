package com.ariesninja.charterwright.block;

import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.city.CityBuildQueueManager;
import com.ariesninja.charterwright.city.CityLayoutPlanner;
import com.ariesninja.charterwright.city.CityPreset;
import com.ariesninja.charterwright.engine.ZoneBuildJobEngine;
import com.ariesninja.charterwright.entity.SettlementCitizenManager;
import com.ariesninja.charterwright.entity.SettlementGarrisonManager;
import com.ariesninja.charterwright.entity.SettlementLeaderManager;
import com.ariesninja.charterwright.item.BlueprintBookItem;
import com.ariesninja.charterwright.item.BlueprintBookSelection;
import com.ariesninja.charterwright.menu.CharterStoneMenu;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload;
import com.ariesninja.charterwright.registry.CWItems;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CivicCorePairingService;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import com.ariesninja.charterwright.zone.InformationPodiumService;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.List;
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
        if (outcome.founded() && outcome.settlement() != null) {
            SettlementLeaderManager.syncForServerLevel(serverLevel, outcome.settlement(), false);
            SettlementGarrisonManager.syncForServerLevel(serverLevel, outcome.settlement());
            SettlementCitizenManager.syncForServerLevel(serverLevel, outcome.settlement());
            InformationPodiumService.placePodiumBesideCivicCore(serverLevel, pos, outcome.settlement().settlementId());
        }

        CivicCorePairingService.PairingResult pairing = CivicCorePairingService.pairOrBindInSettlement(
                serverLevel, pos, player.getUUID(), player.getName().getString());
        if (pairing.paired()) {
            player.sendSystemMessage(Component.literal("[Charterwright] " + pairing.message()));
        }
        PacketDistributor.sendToPlayer(player, SyncCivicGuiStatePayload.captureForDimension(serverLevel));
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
        if (stack.getItem() instanceof BlueprintBookItem) {
            if (level.isClientSide() || !(level instanceof ServerLevel serverLevel)) {
                return ItemInteractionResult.sidedSuccess(level.isClientSide());
            }
            if (player instanceof ServerPlayer serverPlayer) {
                CharterSavedData data = CharterSavedData.get(serverLevel.getServer());
                Optional<SettlementRecord> settlementOpt = SettlementManager.findByCharterStone(data, serverLevel.dimension(), pos)
                        .or(() -> SettlementManager.findAt(data, serverLevel.dimension(), pos));
                if (settlementOpt.isEmpty()) {
                    serverPlayer.sendSystemMessage(Component.literal(
                            "[Charterwright] Place or bind a settlement at this Charter Stone before generating a city."));
                    return ItemInteractionResult.CONSUME;
                }
                SettlementRecord settlement = settlementOpt.get();
                CityPreset preset = CityPreset.forSettlementTier(settlement.tier());
                BlueprintBookSelection selection = BlueprintBookItem.getSelection(stack);
                CityLayoutPlanner.PlanningOptions baseOpts = CityLayoutPlanner.PlanningOptions.fromPreset(preset);
                CityLayoutPlanner.PlanningOptions opts = new CityLayoutPlanner.PlanningOptions(
                        settlement.tier().configuredBlockWidth(),
                        Math.min(24, settlement.tier().configuredMaxBlueprintFootprint()),
                        baseOpts.maxBuildingHeight(),
                        Config.getCityDefaultRoadWidth(),
                        Config.getCityLotSpacing(),
                        selection.palette() != RegionalPalette.DEFAULT ? selection.palette() : preset.defaultPalette(),
                        preset.includePerimeterWall(),
                        List.of()
                );
                CityBuildQueueManager.CityLaunchResult result = CityBuildQueueManager.planAndLaunchCity(
                        serverLevel,
                        pos,
                        serverPlayer.getUUID(),
                        preset,
                        opts,
                        settlement.name() + " (" + preset.displayName() + ")"
                );
                serverPlayer.sendSystemMessage(Component.literal(result.message()));
            }
            return ItemInteractionResult.CONSUME;
        }
        return super.useItemOn(stack, state, level, pos, player, hand, hitResult);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        if (level.isClientSide() || !(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.SUCCESS;
        }
        if (player instanceof ServerPlayer serverPlayer) {
            PacketDistributor.sendToPlayer(serverPlayer, SyncCivicGuiStatePayload.captureForDimension(serverLevel));
            serverPlayer.openMenu(
                    new SimpleMenuProvider(
                            (containerId, playerInventory, p) -> new CharterStoneMenu(containerId, playerInventory, pos),
                            Component.literal("Charter Stone")
                    ),
                    pos
            );
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel) {
            destroyAnchoredSettlement(serverLevel, pos, player);
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && !level.isClientSide() && level instanceof ServerLevel serverLevel) {
            destroyAnchoredSettlement(serverLevel, pos, null);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    /**
     * Unified teardown path invoked when a Charter Stone is physically broken or replaced:
     * cancels/deconstructs zone builds, discards the settlement leader, automatic guards, and citizens,
     * deletes SavedData settlement &amp; NPC roster records, and syncs connected player GUIs.
     */
    public static boolean destroyAnchoredSettlement(ServerLevel serverLevel, BlockPos pos, @Nullable Player actor) {
        if (serverLevel == null || pos == null || serverLevel.getServer() == null) {
            return false;
        }
        CharterSavedData settlementData = CharterSavedData.get(serverLevel.getServer());
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(serverLevel.getServer());
        ResourceKey<Level> dimension = serverLevel.dimension();

        Optional<CivicZoneRecord> zoneOpt = zoneData.findByAnchorPos(dimension, pos)
                .filter(z -> pos.equals(z.charterStonePos()));
        Optional<SettlementRecord> settlementOpt = SettlementManager.findByCharterStone(settlementData, dimension, pos);

        UUID targetId = zoneOpt.map(CivicZoneRecord::zoneId)
                .or(() -> settlementOpt.map(SettlementRecord::settlementId))
                .orElse(null);
        if (targetId == null) {
            return false;
        }

        String settlementName = settlementOpt.map(SettlementRecord::name)
                .or(() -> zoneOpt.map(CivicZoneRecord::name))
                .orElse("Settlement");

        ZoneBuildJobEngine.destroyZoneAndCascadeDeconstruct(serverLevel, targetId);
        CivicCorePairingService.unpairAnchor(serverLevel, pos);

        if (actor instanceof ServerPlayer serverPlayer) {
            serverPlayer.sendSystemMessage(Component.literal(
                    "[Charterwright] Removed Charter Stone '" + settlementName
                            + "' and despawned its settlement NPCs."));
            PacketDistributor.sendToPlayer(serverPlayer, SyncCivicGuiStatePayload.captureForDimension(serverLevel));
        }
        return true;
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

    public static SettlementManager.OperationResult handleShiftUpgrade(
            CharterSavedData data,
            ResourceKey<Level> dimension,
            BlockPos pos,
            UUID actorUuid
    ) {
        Optional<SettlementRecord> settlement = SettlementManager.findByCharterStone(data, dimension, pos)
                .or(() -> SettlementManager.findAt(data, dimension, pos));
        if (settlement.isEmpty()) {
            return SettlementManager.OperationResult.fail("No settlement anchored at this Charter Stone.");
        }
        SettlementRecord current = settlement.get();
        if (!current.ownerUuid().equals(actorUuid)) {
            return SettlementManager.OperationResult.fail(
                    "Only the settlement owner can upgrade '" + current.name() + "'.");
        }
        return SettlementManager.upgradeTier(data, current.settlementId());
    }

    /**
     * Formats the human-readable status message shown when inspecting a Charter Stone.
     */
    public static String formatStatusMessage(SettlementRecord record) {
        return String.format(
                "[Charterwright] Settlement '%s' | Tier: %s | Owner: %s | Bounds: X[%d..%d], Z[%d..%d] | Perks: %s | Status: Active",
                record.name(),
                record.tier().name(),
                record.ownerUuid(),
                record.minX(),
                record.maxX(),
                record.minZ(),
                record.maxZ(),
                record.tier().formatPerksSummary()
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
