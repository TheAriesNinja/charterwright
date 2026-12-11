package com.ariesninja.charterwright.network;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.ai.AiBlueprintGenerator;
import com.ariesninja.charterwright.ai.AiProviderConfig;
import com.ariesninja.charterwright.ai.AiProviderMode;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.block.CityPlannerBlockEntity;
import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity;
import com.ariesninja.charterwright.block.GarrisonCommandPostBlockEntity;
import com.ariesninja.charterwright.block.InformationPodiumBlockEntity;
import com.ariesninja.charterwright.blueprint.BlueprintShareCodec;
import com.ariesninja.charterwright.blueprint.CustomBlueprintStorage;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.blueprint.StructureScannerService;
import com.ariesninja.charterwright.city.CityPreset;
import com.ariesninja.charterwright.engine.ZoneBuildJobEngine;
import com.ariesninja.charterwright.entity.GuardPosture;
import com.ariesninja.charterwright.entity.LeaderGender;
import com.ariesninja.charterwright.entity.LeaderRank;
import com.ariesninja.charterwright.entity.SettlementCitizenManager;
import com.ariesninja.charterwright.entity.SettlementGarrisonManager;
import com.ariesninja.charterwright.entity.SettlementLeaderManager;
import com.ariesninja.charterwright.item.BlueprintBookItem;
import com.ariesninja.charterwright.item.BlueprintBookSelection;
import com.ariesninja.charterwright.menu.CharterStoneMenu;
import com.ariesninja.charterwright.menu.CityPlannerMenu;
import com.ariesninja.charterwright.menu.ConstructionControllerMenu;
import com.ariesninja.charterwright.menu.GarrisonCommandMenu;
import com.ariesninja.charterwright.menu.InformationPodiumMenu;
import com.ariesninja.charterwright.raid.GarrisonCommandService;
import com.ariesninja.charterwright.raid.SettlementRaidManager;
import com.ariesninja.charterwright.raid.SettlementRepairEngine;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import com.ariesninja.charterwright.settlement.SettlementTeleportService;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import com.ariesninja.charterwright.zone.InformationPodiumService;
import com.ariesninja.charterwright.zone.ZoneStructureRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * NeoForge 1.21.1 CustomPacketPayload registration and server-authoritative handlers.
 */
public final class CWNetwork {

    public static final String PROTOCOL_VERSION = "1";

    private static final AiBlueprintGenerator AI_GENERATOR = new AiBlueprintGenerator();

    @Nullable
    private static volatile SyncBlueprintCatalogPayload lastSyncedCatalog;
    @Nullable
    private static volatile Consumer<SyncBlueprintCatalogPayload> clientCatalogListener;
    @Nullable
    private static volatile Consumer<SyncCivicGuiStatePayload> clientZoneStateListener;
    @Nullable
    private static volatile Consumer<SyncPodiumRosterPayload> clientPodiumRosterListener;

    public record BookUpdateOutcome(boolean applied, String message, @Nullable BlueprintBookSelection selection) {
        public static BookUpdateOutcome ok(BlueprintBookSelection selection, String message) {
            return new BookUpdateOutcome(true, message, selection);
        }

        public static BookUpdateOutcome fail(String message) {
            return new BookUpdateOutcome(false, message, null);
        }
    }

    private CWNetwork() {
    }

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(CWNetwork::onRegisterPayloadHandlers);
    }

    public static void onRegisterPayloadHandlers(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(Charterwright.MODID).versioned(PROTOCOL_VERSION);

        registrar.playToClient(
                SyncBlueprintCatalogPayload.TYPE,
                SyncBlueprintCatalogPayload.STREAM_CODEC,
                CWNetwork::handleSyncCatalogClient
        );
        registrar.playToServer(
                UpdateBlueprintBookPayload.TYPE,
                UpdateBlueprintBookPayload.STREAM_CODEC,
                CWNetwork::handleUpdateBookServer
        );
        registrar.playToServer(
                RequestAiBlueprintPayload.TYPE,
                RequestAiBlueprintPayload.STREAM_CODEC,
                CWNetwork::handleRequestAiBlueprintServer
        );
        registrar.playToServer(
                ImportBlueprintPayload.TYPE,
                ImportBlueprintPayload.STREAM_CODEC,
                CWNetwork::handleImportBlueprintServer
        );
        registrar.playToServer(
                SaveScannedBlueprintPayload.TYPE,
                SaveScannedBlueprintPayload.STREAM_CODEC,
                CWNetwork::handleSaveScannedBlueprintServer
        );
        registrar.playToClient(
                SyncCivicGuiStatePayload.TYPE,
                SyncCivicGuiStatePayload.STREAM_CODEC,
                CWNetwork::handleSyncCivicStateClient
        );
        registrar.playToServer(
                CivicGuiActionPayload.TYPE,
                CivicGuiActionPayload.STREAM_CODEC,
                CWNetwork::handleCivicGuiActionServer
        );
        registrar.playToClient(
                SyncPodiumRosterPayload.TYPE,
                SyncPodiumRosterPayload.STREAM_CODEC,
                CWNetwork::handleSyncPodiumRosterClient
        );
        registrar.playToServer(
                PodiumActionPayload.TYPE,
                PodiumActionPayload.STREAM_CODEC,
                CWNetwork::handlePodiumActionServer
        );
    }

    public static void setClientCatalogListener(@Nullable Consumer<SyncBlueprintCatalogPayload> listener) {
        clientCatalogListener = listener;
    }

    public static void setClientZoneStateListener(@Nullable Consumer<SyncCivicGuiStatePayload> listener) {
        clientZoneStateListener = listener;
    }

    public static void setClientPodiumRosterListener(@Nullable Consumer<SyncPodiumRosterPayload> listener) {
        clientPodiumRosterListener = listener;
    }

    @Nullable
    public static SyncBlueprintCatalogPayload getLastSyncedCatalog() {
        return lastSyncedCatalog;
    }

    private static void handleSyncCatalogClient(SyncBlueprintCatalogPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            lastSyncedCatalog = payload;
            Consumer<SyncBlueprintCatalogPayload> listener = clientCatalogListener;
            if (listener != null) {
                listener.accept(payload);
            }
        });
    }

    private static void handleSyncCivicStateClient(SyncCivicGuiStatePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            Consumer<SyncCivicGuiStatePayload> listener = clientZoneStateListener;
            if (listener != null) {
                listener.accept(payload);
            }
        });
    }

    private static void handleSyncPodiumRosterClient(SyncPodiumRosterPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            Consumer<SyncPodiumRosterPayload> listener = clientPodiumRosterListener;
            if (listener != null) {
                listener.accept(payload);
            }
        });
    }

    private static void handlePodiumActionServer(PodiumActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer serverPlayer)
                    || !(serverPlayer.level() instanceof ServerLevel level)
                    || level.getServer() == null) {
                return;
            }
            if (!(serverPlayer.containerMenu instanceof InformationPodiumMenu ipm
                    && ipm.stillValid(serverPlayer)
                    && ipm.getBlockPos().equals(payload.anchorPos()))
                    && serverPlayer.blockPosition().distSqr(payload.anchorPos()) > 100.0D) {
                serverPlayer.sendSystemMessage(Component.literal("[Charterwright] Rejected Podium action: out of range."));
                return;
            }
            CharterZoneSavedData zoneData = CharterZoneSavedData.get(level.getServer());
            CharterSavedData settlementData = CharterSavedData.get(level.getServer());
            Optional<CivicZoneRecord> zOpt = Optional.empty();
            if (level.getBlockEntity(payload.anchorPos()) instanceof InformationPodiumBlockEntity podiumBe) {
                zOpt = podiumBe.bindToBestZone(level);
            }
            if (zOpt.isEmpty() && !PodiumActionPayload.EMPTY_UUID.equals(payload.zoneId())) {
                zOpt = zoneData.getById(payload.zoneId());
            }
            CivicZoneRecord zone = zOpt.orElse(null);
            if (zone == null) {
                PacketDistributor.sendToPlayer(serverPlayer, SyncPodiumRosterPayload.capture(level, payload.anchorPos(), null));
                return;
            }
            Optional<SettlementRecord> sOpt = settlementData.getById(zone.zoneId());
            if (payload.action() != PodiumActionPayload.Action.REFRESH
                    && !isAuthorizedForZone(serverPlayer, zone, sOpt.orElse(null))) {
                serverPlayer.sendSystemMessage(Component.literal("[Charterwright] Not authorized to dispatch NPCs in this settlement."));
                PacketDistributor.sendToPlayer(serverPlayer, SyncPodiumRosterPayload.capture(level, payload.anchorPos(), zone));
                return;
            }
            switch (payload.action()) {
                case REFRESH -> {
                }
                case REFOCUS_TASK -> {
                    String msg = InformationPodiumService.refocusResidentOnTask(level, zone.zoneId(), payload.entityUuid());
                    serverPlayer.sendSystemMessage(Component.literal("[Charterwright] " + msg));
                }
                case RECALL_HOME -> {
                    String msg = InformationPodiumService.recallResidentToHome(level, zone.zoneId(), payload.entityUuid());
                    serverPlayer.sendSystemMessage(Component.literal("[Charterwright] " + msg));
                }
            }
            PacketDistributor.sendToPlayer(serverPlayer, SyncPodiumRosterPayload.capture(level, payload.anchorPos(), zone));
        });
    }

    private static void handleCivicGuiActionServer(CivicGuiActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer serverPlayer)
                    || !(serverPlayer.level() instanceof ServerLevel level)
                    || level.getServer() == null) {
                return;
            }
            MinecraftServer server = level.getServer();
            CharterZoneSavedData zoneData = CharterZoneSavedData.get(server);
            CharterSavedData settlementData = CharterSavedData.get(server);

            if (!hasValidMenuOrProximity(serverPlayer, payload.anchorPos())) {
                serverPlayer.sendSystemMessage(Component.literal("[Charterwright] Rejected GUI action: invalid menu session or out of range."));
                return;
            }

            switch (payload.action()) {
                case CANCEL_STRUCTURE -> {
                    Optional<ZoneStructureRecord> stOpt = zoneData.findStructureById(payload.targetId());
                    Optional<CivicZoneRecord> zOpt = stOpt.flatMap(st -> zoneData.getById(st.zoneId()))
                            .or(() -> zoneData.findByAnchorPos(level.dimension(), payload.anchorPos()));
                    Optional<SettlementRecord> sOpt = zOpt.flatMap(z -> settlementData.getById(z.zoneId()));
                    if (!isAuthorizedForZone(serverPlayer, zOpt.orElse(null), sOpt.orElse(null))) {
                        serverPlayer.sendSystemMessage(Component.literal("[Charterwright] Not authorized to cancel builds in this zone."));
                        break;
                    }
                    boolean cancelled = ZoneBuildJobEngine.cancelStructure(payload.targetId(), zoneData);
                    if (!cancelled
                            && level.getBlockEntity(payload.anchorPos()) instanceof ConstructionControllerBlockEntity ctrl
                            && ctrl.getJobId().equals(payload.targetId())) {
                        ctrl.startCancelOrDeconstruct();
                        cancelled = true;
                    }
                    serverPlayer.sendSystemMessage(Component.literal(cancelled
                            ? "[Charterwright] Cancelled active build job."
                            : "[Charterwright] Could not cancel structure (not active)."));
                }
                case DECONSTRUCT_STRUCTURE -> {
                    Optional<ZoneStructureRecord> stOpt = zoneData.findStructureById(payload.targetId());
                    if (stOpt.isPresent()) {
                        ZoneStructureRecord st = stOpt.get();
                        Optional<CivicZoneRecord> zOpt = zoneData.getById(st.zoneId());
                        Optional<SettlementRecord> sOpt = settlementData.getById(st.zoneId());
                        if (!isAuthorizedForZone(serverPlayer, zOpt.orElse(null), sOpt.orElse(null))) {
                            serverPlayer.sendSystemMessage(Component.literal("[Charterwright] Not authorized to deconstruct structures in this zone."));
                            break;
                        }
                        if (zOpt.isPresent()) {
                            var res = ZoneBuildJobEngine.startDeconstruct(zOpt.get(), st, zoneData);
                            serverPlayer.sendSystemMessage(Component.literal("[Charterwright] " + res.message()));
                        }
                    } else if (level.getBlockEntity(payload.anchorPos()) instanceof ConstructionControllerBlockEntity ctrl
                            && ctrl.getJobId().equals(payload.targetId())) {
                        Optional<CivicZoneRecord> zOpt = zoneData.findByAnchorPos(level.dimension(), payload.anchorPos());
                        Optional<SettlementRecord> sOpt = zOpt.flatMap(z -> settlementData.getById(z.zoneId()));
                        if (!isAuthorizedForZone(serverPlayer, zOpt.orElse(null), sOpt.orElse(null))) {
                            serverPlayer.sendSystemMessage(Component.literal("[Charterwright] Not authorized to deconstruct structures at this controller."));
                            break;
                        }
                        ctrl.startCancelOrDeconstruct();
                        serverPlayer.sendSystemMessage(Component.literal("[Charterwright] Started controller deconstruction."));
                    }
                }
                case UPGRADE_SETTLEMENT_TIER -> {
                    Optional<CivicZoneRecord> zOpt = zoneData.getById(payload.targetId())
                            .or(() -> zoneData.findByAnchorPos(level.dimension(), payload.anchorPos()));
                    UUID settlementId = zOpt.map(CivicZoneRecord::zoneId).orElse(payload.targetId());
                    Optional<SettlementRecord> sOpt = settlementData.getById(settlementId);
                    if (!isAuthorizedForZone(serverPlayer, zOpt.orElse(null), sOpt.orElse(null))) {
                        serverPlayer.sendSystemMessage(Component.literal("[Charterwright] Only the settlement owner or operator may upgrade its tier."));
                        break;
                    }
                    SettlementTier targetTier;
                    try {
                        targetTier = SettlementTier.fromString(payload.value());
                    } catch (IllegalArgumentException ex) {
                        serverPlayer.sendSystemMessage(Component.literal("[Charterwright] Invalid target tier '" + payload.value() + "'."));
                        break;
                    }
                    SettlementManager.OperationResult upg = applySettlementTierChange(
                            settlementData,
                            zoneData,
                            settlementId,
                            targetTier,
                            SettlementLeaderManager.LeaderWorld.fromServerLevel(level),
                            SettlementGarrisonManager.GarrisonWorld.fromServerLevel(level),
                            SettlementCitizenManager.CitizenWorld.fromServerLevel(level),
                            System.currentTimeMillis()
                    );
                    serverPlayer.sendSystemMessage(Component.literal("[Charterwright] " + upg.message()));
                }
                case SET_LEADER_TITLE -> {
                    Optional<CivicZoneRecord> zOpt = zoneData.getById(payload.targetId())
                            .or(() -> zoneData.findByAnchorPos(level.dimension(), payload.anchorPos()));
                    UUID settlementId = zOpt.map(CivicZoneRecord::zoneId).orElse(payload.targetId());
                    Optional<SettlementRecord> sOpt = settlementData.getById(settlementId);
                    if (!isAuthorizedForZone(serverPlayer, zOpt.orElse(null), sOpt.orElse(null))) {
                        serverPlayer.sendSystemMessage(Component.literal("[Charterwright] Only the settlement owner or operator may change leader titles."));
                        break;
                    }
                    BlockPos anchor = zOpt.map(CivicZoneRecord::charterStonePos)
                            .or(() -> sOpt.map(SettlementRecord::charterStonePos))
                            .orElse(payload.anchorPos());
                    String[] parts = payload.value().split(":", 2);
                    LeaderRank rank = LeaderRank.fromString(parts.length > 0 ? parts[0] : "LORD");
                    LeaderGender gender = LeaderGender.fromString(parts.length > 1 ? parts[1] : "MALE");
                    var updated = SettlementLeaderManager.setTitleForServerLevel(level, settlementId, anchor, rank, gender);
                    serverPlayer.sendSystemMessage(Component.literal(
                            "[Charterwright] Settlement leader title updated to '" + updated.formattedTitleName() + "'."));
                }
                case DESTROY_CHARTER_STONE -> {
                    if (!payload.confirmed()) {
                        serverPlayer.sendSystemMessage(Component.literal(
                                "[Charterwright] Click Destroy again to confirm zone removal & teardown."));
                        break;
                    }
                    Optional<CivicZoneRecord> zOpt = zoneData.getById(payload.targetId());
                    Optional<SettlementRecord> sOpt = settlementData.getById(payload.targetId());
                    if (!isAuthorizedForZone(serverPlayer, zOpt.orElse(null), sOpt.orElse(null))) {
                        serverPlayer.sendSystemMessage(Component.literal("[Charterwright] Only the settlement owner or operator may destroy a Charter Stone."));
                        break;
                    }
                    int tornDown = ZoneBuildJobEngine.destroyZoneAndCascadeDeconstruct(level, payload.targetId());
                    serverPlayer.sendSystemMessage(Component.literal(
                            "[Charterwright] Removed Charter Stone and queued teardown for " + tornDown + " structure(s)."));
                }
                case CITY_SELECT_PRESET -> {
                    Optional<CivicZoneRecord> zOpt = zoneData.findByAnchorPos(level.dimension(), payload.anchorPos());
                    Optional<SettlementRecord> sOpt = zOpt.flatMap(z -> settlementData.getById(z.zoneId()));
                    if (!isAuthorizedForZone(serverPlayer, zOpt.orElse(null), sOpt.orElse(null))) {
                        break;
                    }
                    if (level.getBlockEntity(payload.anchorPos()) instanceof CityPlannerBlockEntity cityBe) {
                        CityPreset.fromString(payload.value()).ifPresent(cityBe::setSelectedPreset);
                    }
                }
                case CITY_SELECT_PALETTE -> {
                    Optional<CivicZoneRecord> zOpt = zoneData.findByAnchorPos(level.dimension(), payload.anchorPos());
                    Optional<SettlementRecord> sOpt = zOpt.flatMap(z -> settlementData.getById(z.zoneId()));
                    if (!isAuthorizedForZone(serverPlayer, zOpt.orElse(null), sOpt.orElse(null))) {
                        break;
                    }
                    if (level.getBlockEntity(payload.anchorPos()) instanceof CityPlannerBlockEntity cityBe) {
                        cityBe.setSelectedPalette(RegionalPalette.fromString(payload.value()));
                    }
                }
                case CITY_GENERATE -> {
                    Optional<CivicZoneRecord> zOpt = zoneData.findByAnchorPos(level.dimension(), payload.anchorPos());
                    Optional<SettlementRecord> sOpt = zOpt.flatMap(z -> settlementData.getById(z.zoneId()));
                    if (!isAuthorizedForZone(serverPlayer, zOpt.orElse(null), sOpt.orElse(null))) {
                        serverPlayer.sendSystemMessage(Component.literal("[Charterwright] Not authorized to generate a city from this City Planner."));
                        break;
                    }
                    if (level.getBlockEntity(payload.anchorPos()) instanceof CityPlannerBlockEntity cityBe) {
                        String msg = cityBe.launchCity(level, serverPlayer, payload.confirmed());
                        serverPlayer.sendSystemMessage(Component.literal(msg));
                    }
                }
                case CITY_DEMOLISH -> {
                    if (!payload.confirmed()) {
                        serverPlayer.sendSystemMessage(Component.literal(
                                "[Charterwright] Click Demolish City again to confirm full teardown."));
                        break;
                    }
                    Optional<CivicZoneRecord> zOpt = zoneData.findByAnchorPos(level.dimension(), payload.anchorPos());
                    Optional<SettlementRecord> sOpt = zOpt.flatMap(z -> settlementData.getById(z.zoneId()));
                    if (!isAuthorizedForZone(serverPlayer, zOpt.orElse(null), sOpt.orElse(null))) {
                        serverPlayer.sendSystemMessage(Component.literal("[Charterwright] Not authorized to demolish this city."));
                        break;
                    }
                    if (level.getBlockEntity(payload.anchorPos()) instanceof CityPlannerBlockEntity cityBe) {
                        String msg = cityBe.demolishCity(level);
                        serverPlayer.sendSystemMessage(Component.literal(msg));
                    }
                }
                case TRIGGER_RAID -> {
                    Optional<CivicZoneRecord> zOpt = resolveTargetZone(level, zoneData, payload);
                    UUID zoneId = zOpt.map(CivicZoneRecord::zoneId).orElse(payload.targetId());
                    Optional<SettlementRecord> sOpt = settlementData.getById(zoneId);
                    if (!isAuthorizedForZone(serverPlayer, zOpt.orElse(null), sOpt.orElse(null))) {
                        serverPlayer.sendSystemMessage(Component.literal("[Charterwright] Not authorized to trigger a raid here."));
                        break;
                    }
                    SettlementTier overrideTier = null;
                    if (!payload.value().isBlank()) {
                        try {
                            overrideTier = SettlementTier.fromString(payload.value());
                        } catch (IllegalArgumentException ex) {
                            serverPlayer.sendSystemMessage(Component.literal(
                                    "[Charterwright] Invalid raid tier '" + payload.value() + "'."));
                            break;
                        }
                    }
                    if (overrideTier != null && level.getBlockEntity(payload.anchorPos()) instanceof GarrisonCommandPostBlockEntity postBe) {
                        postBe.setSelectedRaidTier(overrideTier);
                    }
                    var res = SettlementRaidManager.triggerManualRaid(
                            SettlementRaidManager.RaidWorld.fromServerLevel(level),
                            zoneData,
                            settlementData,
                            zoneId,
                            overrideTier,
                            System.currentTimeMillis()
                    );
                    if (!res.triggered()) {
                        serverPlayer.sendSystemMessage(Component.literal(res.message()));
                    }
                }
                case REPAIR_SETTLEMENT -> {
                    Optional<CivicZoneRecord> zOpt = resolveTargetZone(level, zoneData, payload);
                    UUID zoneId = zOpt.map(CivicZoneRecord::zoneId).orElse(payload.targetId());
                    Optional<SettlementRecord> sOpt = settlementData.getById(zoneId);
                    if (!isAuthorizedForZone(serverPlayer, zOpt.orElse(null), sOpt.orElse(null))) {
                        serverPlayer.sendSystemMessage(Component.literal("[Charterwright] Not authorized to repair structures here."));
                        break;
                    }
                    var res = SettlementRepairEngine.enqueueRepair(level, zoneId, serverPlayer.isCreative());
                    serverPlayer.sendSystemMessage(Component.literal(res.message()));
                }
                case TOGGLE_PERIODIC_RAIDS -> {
                    Optional<CivicZoneRecord> zOpt = resolveTargetZone(level, zoneData, payload);
                    UUID zoneId = zOpt.map(CivicZoneRecord::zoneId).orElse(payload.targetId());
                    Optional<SettlementRecord> sOpt = settlementData.getById(zoneId);
                    if (!isAuthorizedForZone(serverPlayer, zOpt.orElse(null), sOpt.orElse(null))) {
                        serverPlayer.sendSystemMessage(Component.literal("[Charterwright] Not authorized to configure raids here."));
                        break;
                    }
                    boolean next = GarrisonCommandService.togglePeriodicRaids(
                            zoneData, level.dimension(), zoneId, zOpt.map(CivicZoneRecord::tier).orElse(null));
                    serverPlayer.sendSystemMessage(Component.literal(
                            "[Charterwright] Periodic ambient raids are now " + (next ? "ENABLED" : "DISABLED") + "."));
                }
                case RALLY_GUARDS_GATES -> {
                    Optional<CivicZoneRecord> zOpt = resolveTargetZone(level, zoneData, payload);
                    UUID zoneId = zOpt.map(CivicZoneRecord::zoneId).orElse(payload.targetId());
                    Optional<SettlementRecord> sOpt = settlementData.getById(zoneId);
                    if (!isAuthorizedForZone(serverPlayer, zOpt.orElse(null), sOpt.orElse(null))) {
                        serverPlayer.sendSystemMessage(Component.literal("[Charterwright] Not authorized to command this garrison."));
                        break;
                    }
                    int count = GarrisonCommandService.rallyPatrolGuardsToGates(
                            GarrisonCommandService.GuardCommandWorld.fromServerLevel(level, zoneData),
                            zoneData, settlementData, zoneId);
                    serverPlayer.sendSystemMessage(Component.literal(
                            "[Charterwright] Rallied " + count + " Patrol Post guard(s) toward the gates."));
                }
                case RECALL_GUARDS_POST -> {
                    Optional<CivicZoneRecord> zOpt = resolveTargetZone(level, zoneData, payload);
                    UUID zoneId = zOpt.map(CivicZoneRecord::zoneId).orElse(payload.targetId());
                    Optional<SettlementRecord> sOpt = settlementData.getById(zoneId);
                    if (!isAuthorizedForZone(serverPlayer, zOpt.orElse(null), sOpt.orElse(null))) {
                        serverPlayer.sendSystemMessage(Component.literal("[Charterwright] Not authorized to command this garrison."));
                        break;
                    }
                    int count = GarrisonCommandService.recallGuardsToCommandPost(
                            GarrisonCommandService.GuardCommandWorld.fromServerLevel(level, zoneData),
                            zoneData, zoneId, payload.anchorPos());
                    serverPlayer.sendSystemMessage(Component.literal(
                            "[Charterwright] Recalled " + count + " guard(s) to the Command Post."));
                }
                case SET_GARRISON_POSTURE -> {
                    Optional<CivicZoneRecord> zOpt = resolveTargetZone(level, zoneData, payload);
                    UUID zoneId = zOpt.map(CivicZoneRecord::zoneId).orElse(payload.targetId());
                    Optional<SettlementRecord> sOpt = settlementData.getById(zoneId);
                    if (!isAuthorizedForZone(serverPlayer, zOpt.orElse(null), sOpt.orElse(null))) {
                        serverPlayer.sendSystemMessage(Component.literal("[Charterwright] Not authorized to command this garrison."));
                        break;
                    }
                    GuardPosture posture = GuardPosture.fromString(payload.value());
                    int count = GarrisonCommandService.setGarrisonPosture(
                            GarrisonCommandService.GuardCommandWorld.fromServerLevel(level, zoneData),
                            zoneData, zoneId, posture);
                    serverPlayer.sendSystemMessage(Component.literal(
                            "[Charterwright] Updated " + count + " guard(s) to '" + posture.displayName() + "'."));
                }
                case SET_FOUNDATION_DEPTH -> {
                    Optional<CivicZoneRecord> zOpt = resolveTargetZone(level, zoneData, payload);
                    Optional<SettlementRecord> sOpt = zOpt.flatMap(z -> settlementData.getById(z.zoneId()));
                    if (!isAuthorizedForZone(serverPlayer, zOpt.orElse(null), sOpt.orElse(null))) {
                        serverPlayer.sendSystemMessage(Component.literal("[Charterwright] Not authorized to configure foundation depth here."));
                        break;
                    }
                    int parsedDepth;
                    try {
                        parsedDepth = Config.clampFoundationDepth(Integer.parseInt(payload.value().trim()));
                    } catch (NumberFormatException ex) {
                        serverPlayer.sendSystemMessage(Component.literal("[Charterwright] Invalid foundation depth value."));
                        break;
                    }
                    if (zOpt.isPresent()) {
                        zoneData.upsertZone(zOpt.get().withMaxFoundationDepth(parsedDepth));
                    }
                    if (level.getBlockEntity(payload.anchorPos()) instanceof CityPlannerBlockEntity cityBe) {
                        cityBe.setMaxFoundationDepth(parsedDepth);
                    }
                    if (level.getBlockEntity(payload.anchorPos()) instanceof ConstructionControllerBlockEntity ctrlBe) {
                        ctrlBe.setMaxFoundationDepth(parsedDepth);
                    }
                    if (zOpt.isPresent() && zOpt.get().controllerPos() != null
                            && level.getBlockEntity(zOpt.get().controllerPos()) instanceof ConstructionControllerBlockEntity linkedCtrl) {
                        linkedCtrl.setMaxFoundationDepth(parsedDepth);
                    }
                }
                case TELEPORT_TO_SETTLEMENT -> {
                    var tpRes = SettlementTeleportService.teleportPlayer(
                            serverPlayer, payload.targetId(), payload.anchorPos());
                    serverPlayer.sendSystemMessage(Component.literal(tpRes.message()));
                }
                case REFRESH -> {
                }
            }

            PacketDistributor.sendToPlayer(serverPlayer, SyncCivicGuiStatePayload.captureForDimension(level));
        });
    }

    public static SettlementManager.OperationResult applySettlementTierChange(
            CharterSavedData settlementData,
            CharterZoneSavedData zoneData,
            UUID settlementId,
            SettlementTier targetTier,
            @Nullable SettlementLeaderManager.LeaderWorld leaderWorld,
            @Nullable SettlementGarrisonManager.GarrisonWorld garrisonWorld,
            @Nullable SettlementCitizenManager.CitizenWorld citizenWorld,
            long nowMillis
    ) {
        if (settlementData == null || zoneData == null || settlementId == null || targetTier == null) {
            return SettlementManager.OperationResult.fail("Missing settlement tier change parameters.");
        }
        SettlementManager.OperationResult result = SettlementManager.setTier(settlementData, settlementId, targetTier);
        Optional<CivicZoneRecord> zOpt = zoneData.getById(settlementId);
        if (result.success() && result.settlement() != null) {
            SettlementRecord updated = result.settlement();
            CivicZoneRecord updatedZone = zOpt.map(z -> {
                CivicZoneRecord tiered = z.withTier(updated.tier());
                if (!tiered.cityPlannerZone()
                        && !CivicZoneRecord.areOrthogonallyAdjacent(tiered.charterStonePos(), tiered.controllerPos())) {
                    return tiered.withBounds(CivicZoneRecord.computeTerritoryBounds(updated));
                }
                return tiered;
            }).orElse(null);
            if (updatedZone != null) {
                zoneData.upsertZone(updatedZone);
            }
            boolean isCityPlanner = updatedZone != null && updatedZone.cityPlannerZone();
            List<ZoneStructureRecord> structures = updatedZone != null ? updatedZone.structures() : List.of();
            if (leaderWorld != null) {
                SettlementLeaderManager.syncLeader(
                        leaderWorld, zoneData, updated.settlementId(), updated.dimension(),
                        updated.charterStonePos(), updated.tier(), true, nowMillis,
                        Config.getLeaderRespawnSeconds(), Config.isSettlementLeadersEnabled());
            }
            if (garrisonWorld != null) {
                SettlementGarrisonManager.syncGarrison(
                        garrisonWorld, zoneData, updated.settlementId(), updated.dimension(),
                        updated.charterStonePos(), updated.tier(), nowMillis,
                        Config.getGuardRespawnSeconds(), Config.isAutoSettlementGuardsEnabled());
            }
            if (citizenWorld != null) {
                SettlementCitizenManager.syncCitizens(
                        citizenWorld, zoneData, updated.settlementId(), updated.dimension(),
                        updated.charterStonePos(), updated.tier(), isCityPlanner, structures, nowMillis,
                        Config.getCitizenRespawnSeconds(), Config.isSettlementCitizensEnabled());
            }
        }
        return result;
    }

    private static boolean hasValidMenuOrProximity(ServerPlayer player, BlockPos anchorPos) {
        if (player.containerMenu instanceof CharterStoneMenu csm && csm.stillValid(player)) {
            return true;
        }
        if (player.containerMenu instanceof ConstructionControllerMenu ccm
                && ccm.stillValid(player)
                && ccm.getBlockPos().equals(anchorPos)) {
            return true;
        }
        if (player.containerMenu instanceof CityPlannerMenu cpm
                && cpm.stillValid(player)
                && cpm.getBlockPos().equals(anchorPos)) {
            return true;
        }
        if (player.containerMenu instanceof GarrisonCommandMenu gcm
                && gcm.stillValid(player)
                && gcm.getBlockPos().equals(anchorPos)) {
            return true;
        }
        if (player.containerMenu instanceof InformationPodiumMenu ipm
                && ipm.stillValid(player)
                && ipm.getBlockPos().equals(anchorPos)) {
            return true;
        }
        return player.blockPosition().distSqr(anchorPos) <= 100.0D;
    }

    private static Optional<CivicZoneRecord> resolveTargetZone(
            ServerLevel level,
            CharterZoneSavedData zoneData,
            CivicGuiActionPayload payload
    ) {
        if (level.getBlockEntity(payload.anchorPos()) instanceof GarrisonCommandPostBlockEntity postBe) {
            Optional<CivicZoneRecord> bound = postBe.bindToBestZone(level);
            if (bound.isPresent()) {
                return bound;
            }
        }
        return zoneData.getById(payload.targetId())
                .or(() -> zoneData.findByAnchorPos(level.dimension(), payload.anchorPos()))
                .or(() -> zoneData.findContainingPos(level.dimension(), payload.anchorPos()));
    }

    private static boolean isAuthorizedForZone(
            ServerPlayer player,
            @Nullable CivicZoneRecord zone,
            @Nullable SettlementRecord settlement
    ) {
        if (player.hasPermissions(2)) {
            return true;
        }
        UUID playerId = player.getUUID();
        if (settlement != null) {
            return settlement.isAuthorized(playerId);
        }
        if (zone != null) {
            return zone.ownerUuid().equals(playerId);
        }
        return true;
    }

    private static void handleUpdateBookServer(UpdateBlueprintBookPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer serverPlayer)) {
                return;
            }
            BookUpdateOutcome outcome = applyBookUpdate(
                    serverPlayer.getItemInHand(InteractionHand.MAIN_HAND),
                    serverPlayer.getItemInHand(InteractionHand.OFF_HAND),
                    payload.selection()
            );
            if (!outcome.applied()) {
                serverPlayer.sendSystemMessage(Component.literal("[Charterwright] " + outcome.message()));
            }
        });
    }

    /**
     * Validates that the caller holds a {@link BlueprintBookItem} in main or off hand
     * and that the selected blueprint exists in {@link TemplateRegistry} before writing {@code CUSTOM_DATA}.
     */
    public static BookUpdateOutcome applyBookUpdate(
            ItemStack mainHand,
            ItemStack offHand,
            BlueprintBookSelection requested
    ) {
        return applyBookUpdate(
                mainHand,
                offHand,
                requested,
                stack -> stack != null && !stack.isEmpty() && stack.getItem() instanceof BlueprintBookItem
        );
    }

    public static BookUpdateOutcome applyBookUpdate(
            ItemStack mainHand,
            ItemStack offHand,
            BlueprintBookSelection requested,
            Predicate<ItemStack> isValidBookStack
    ) {
        ItemStack heldBook = findHeldBook(mainHand, offHand, isValidBookStack);
        if (heldBook.isEmpty()) {
            return BookUpdateOutcome.fail("Hold an Architect's Blueprint Book in your main or off hand.");
        }
        if (requested == null) {
            return BookUpdateOutcome.fail("Invalid blueprint book selection.");
        }
        ResourceLocation requestedId = requested.selectedBlueprintId();
        Optional<BlueprintDefinition> found = requestedId != null ? TemplateRegistry.get(requestedId) : Optional.empty();
        if (found.isEmpty()) {
            return BookUpdateOutcome.fail("Unknown template ID: " + requestedId);
        }

        BlueprintBookSelection normalized = new BlueprintBookSelection(
                found.get().id(),
                requested.rotationSteps(),
                requested.mirrorMode(),
                requested.terrainPolicy(),
                requested.palette(),
                requested.scanMode(),
                requested.scanCorner1(),
                requested.scanCorner2()
        );
        BlueprintBookItem.setSelection(heldBook, normalized);
        return BookUpdateOutcome.ok(normalized, "Updated Architect's Blueprint Book.");
    }

    private static void handleRequestAiBlueprintServer(RequestAiBlueprintPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer serverPlayer)) {
                return;
            }
            ItemStack heldBook = findHeldBook(
                    serverPlayer.getItemInHand(InteractionHand.MAIN_HAND),
                    serverPlayer.getItemInHand(InteractionHand.OFF_HAND)
            );
            if (heldBook.isEmpty()) {
                serverPlayer.sendSystemMessage(Component.literal(
                        "[Charterwright] Hold an Architect's Blueprint Book to generate an AI blueprint."));
                return;
            }

            AiProviderConfig config = AiProviderConfig.fromServerConfig();
            if (config.mode() == AiProviderMode.DISABLED) {
                serverPlayer.sendSystemMessage(Component.literal(
                        "[Charterwright] AI blueprint generation is DISABLED on this server."));
                return;
            }

            String prompt = payload.prompt();
            if (prompt.isBlank()) {
                serverPlayer.sendSystemMessage(Component.literal(
                        "[Charterwright] Enter a non-empty prompt to generate a blueprint."));
                return;
            }

            serverPlayer.sendSystemMessage(Component.literal(
                    "[Charterwright] Generating AI blueprint (" + config.model() + ")..."));

            MinecraftServer server = serverPlayer.getServer();
            AI_GENERATOR.generateAsync(serverPlayer.getUUID(), prompt, config).whenComplete((result, throwable) -> {
                if (server == null) {
                    return;
                }
                server.execute(() -> {
                    if (serverPlayer.hasDisconnected()) {
                        return;
                    }
                    if (throwable != null) {
                        String msg = throwable.getMessage() != null
                                ? throwable.getMessage()
                                : throwable.getClass().getSimpleName();
                        serverPlayer.sendSystemMessage(Component.literal(
                                "[Charterwright] AI generation failed: " + config.redactSecret(msg)));
                        return;
                    }
                    if (result == null || !result.success() || result.blueprint() == null) {
                        String err = (result != null && result.errorMessage() != null)
                                ? config.redactSecret(result.errorMessage())
                                : "Unknown generation error.";
                        serverPlayer.sendSystemMessage(Component.literal(
                                "[Charterwright] AI generation failed: " + err));
                        return;
                    }

                    BlueprintDefinition compiled = result.blueprint();
                    TemplateRegistry.registerRuntime(compiled);

                    ItemStack currentBook = findHeldBook(
                            serverPlayer.getItemInHand(InteractionHand.MAIN_HAND),
                            serverPlayer.getItemInHand(InteractionHand.OFF_HAND)
                    );
                    BlueprintBookSelection updatedSelection;
                    if (!currentBook.isEmpty()) {
                        updatedSelection = BlueprintBookItem.getSelection(currentBook)
                                .withSelectedBlueprint(compiled.id());
                        BlueprintBookItem.setSelection(currentBook, updatedSelection);
                    } else {
                        updatedSelection = BlueprintBookSelection.DEFAULT.withSelectedBlueprint(compiled.id());
                    }

                    PacketDistributor.sendToPlayer(
                            serverPlayer,
                            SyncBlueprintCatalogPayload.fromCurrentRegistry(updatedSelection)
                    );
                    serverPlayer.sendSystemMessage(Component.literal(
                            "[Charterwright] Generated & selected '" + compiled.displayName()
                                    + "' (" + compiled.id() + ")."));
                });
            });
        });
    }

    private static void handleImportBlueprintServer(ImportBlueprintPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer serverPlayer)) {
                return;
            }
            ItemStack heldBook = findHeldBook(
                    serverPlayer.getItemInHand(InteractionHand.MAIN_HAND),
                    serverPlayer.getItemInHand(InteractionHand.OFF_HAND)
            );
            if (heldBook.isEmpty()) {
                serverPlayer.sendSystemMessage(Component.literal(
                        "[Charterwright] Hold an Architect's Blueprint Book to import a blueprint."));
                return;
            }
            String shareCode = payload.shareCode();
            if (shareCode.isBlank()) {
                serverPlayer.sendSystemMessage(Component.literal(
                        "[Charterwright] Paste a valid CW1: share code or Schema v1 JSON first."));
                return;
            }

            ResourceLocation targetId = ResourceLocation.fromNamespaceAndPath(
                    Charterwright.MODID,
                    "shared_" + BlueprintShareCodec.sanitizeBlueprintPathName(payload.name())
            );
            try {
                BlueprintDefinition imported = BlueprintShareCodec.decodeShareCode(targetId, shareCode);
                TemplateRegistry.registerRuntime(imported);

                BlueprintBookSelection updatedSelection = BlueprintBookItem.getSelection(heldBook)
                        .withSelectedBlueprint(imported.id());
                BlueprintBookItem.setSelection(heldBook, updatedSelection);

                PacketDistributor.sendToPlayer(
                        serverPlayer,
                        SyncBlueprintCatalogPayload.fromCurrentRegistry(updatedSelection)
                );
                serverPlayer.sendSystemMessage(Component.literal(
                        "[Charterwright] Imported blueprint '" + imported.displayName()
                                + "' as " + imported.id() + "."));
            } catch (Exception ex) {
                serverPlayer.sendSystemMessage(Component.literal(
                        "[Charterwright] Blueprint import failed: " + ex.getMessage()));
            }
        });
    }

    private static void handleSaveScannedBlueprintServer(SaveScannedBlueprintPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer serverPlayer)
                    || !(serverPlayer.level() instanceof ServerLevel level)) {
                return;
            }
            ItemStack heldBook = findHeldBook(
                    serverPlayer.getItemInHand(InteractionHand.MAIN_HAND),
                    serverPlayer.getItemInHand(InteractionHand.OFF_HAND)
            );
            if (heldBook.isEmpty()) {
                serverPlayer.sendSystemMessage(Component.literal(
                        "[Charterwright] Hold an Architect's Blueprint Book to save a scanned structure."));
                return;
            }
            if (payload.corner1() == null || payload.corner2() == null) {
                serverPlayer.sendSystemMessage(Component.literal(
                        "[Charterwright] Set both Corner 1 and Corner 2 before saving a scanned blueprint."));
                return;
            }
            BlockPos scanCenter = net.minecraft.world.level.levelgen.structure.BoundingBox
                    .fromCorners(payload.corner1(), payload.corner2()).getCenter();
            if (!serverPlayer.hasPermissions(2) && serverPlayer.blockPosition().distSqr(scanCenter) > 128.0D * 128.0D) {
                serverPlayer.sendSystemMessage(Component.literal(
                        "[Charterwright] Scan region is too far from your position (max 128 blocks)."));
                return;
            }
            StructureScannerService.ScanResult scanResult = StructureScannerService.scanRegion(
                    StructureScannerService.BlockGridSource.fromLevel(level),
                    payload.corner1(),
                    payload.corner2(),
                    payload.name(),
                    payload.category()
            );
            if (!scanResult.success() || scanResult.blueprint() == null) {
                serverPlayer.sendSystemMessage(Component.literal("[Charterwright] " + scanResult.message()));
                return;
            }
            BlueprintDefinition scanned = scanResult.blueprint();
            try {
                CustomBlueprintStorage.saveAndRegister(scanned);
            } catch (Exception ex) {
                serverPlayer.sendSystemMessage(Component.literal(
                        "[Charterwright] Failed saving scanned blueprint: " + ex.getMessage()));
                return;
            }

            BlueprintBookSelection updatedSelection = BlueprintBookItem.getSelection(heldBook)
                    .withSelectedBlueprint(scanned.id())
                    .withScanMode(false)
                    .clearScanCorners();
            BlueprintBookItem.setSelection(heldBook, updatedSelection);

            PacketDistributor.sendToPlayer(
                    serverPlayer,
                    SyncBlueprintCatalogPayload.fromCurrentRegistry(updatedSelection)
            );
            serverPlayer.sendSystemMessage(Component.literal("[Charterwright] " + scanResult.message()));
        });
    }

    public static ItemStack findHeldBook(ItemStack mainHand, ItemStack offHand) {
        return findHeldBook(
                mainHand,
                offHand,
                stack -> stack != null && !stack.isEmpty() && stack.getItem() instanceof BlueprintBookItem
        );
    }

    public static ItemStack findHeldBook(
            ItemStack mainHand,
            ItemStack offHand,
            Predicate<ItemStack> isValidBookStack
    ) {
        if (mainHand != null && !mainHand.isEmpty() && isValidBookStack.test(mainHand)) {
            return mainHand;
        }
        if (offHand != null && !offHand.isEmpty() && isValidBookStack.test(offHand)) {
            return offHand;
        }
        return ItemStack.EMPTY;
    }
}
