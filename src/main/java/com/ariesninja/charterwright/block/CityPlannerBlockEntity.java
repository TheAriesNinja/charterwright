package com.ariesninja.charterwright.block;

import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.city.CityBuildQueueManager;
import com.ariesninja.charterwright.city.CityLayoutPlan;
import com.ariesninja.charterwright.city.CityLayoutPlanner;
import com.ariesninja.charterwright.city.CityPreset;
import com.ariesninja.charterwright.city.ZonedLot;
import com.ariesninja.charterwright.engine.ServerHealthMonitor;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.ariesninja.charterwright.engine.ZoneBuildJobEngine;
import com.ariesninja.charterwright.entity.BuilderNpcManager;
import com.ariesninja.charterwright.entity.SettlementCitizenManager;
import com.ariesninja.charterwright.entity.SettlementGarrisonManager;
import com.ariesninja.charterwright.entity.SettlementLeaderManager;
import com.ariesninja.charterwright.menu.CityPlannerMenu;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload;
import com.ariesninja.charterwright.registry.CWBlockEntities;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import com.ariesninja.charterwright.zone.InformationPodiumService;
import com.ariesninja.charterwright.zone.ZoneStructureRecord;
import com.ariesninja.charterwright.zone.ZoneStructureStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.items.ItemStackHandler;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Unified BlockEntity combining Charter Stone territory claim, Construction Controller supply storage,
 * and Staged City Build Queue management inside a single {@code charterwright:city_planner} block.
 */
public class CityPlannerBlockEntity extends BlockEntity implements MenuProvider {

    @Nullable
    private UUID zoneId;
    @Nullable
    private UUID activeCityJobId;
    private boolean cityStarted = false;
    private CityPreset selectedPreset = CityPreset.MEDIEVAL_MARKET_TOWN;
    private RegionalPalette selectedPalette = RegionalPalette.DARK_OAK_STONE_BRICK;
    private final ItemStackHandler internalInventory = new ItemStackHandler(9);

    public CityPlannerBlockEntity(BlockPos pos, BlockState state) {
        super(CWBlockEntities.CITY_PLANNER.get(), pos, state);
    }

    @Override
    public Component getDisplayName() {
        return Component.literal("City Planner");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory playerInventory, Player player) {
        return new CityPlannerMenu(containerId, playerInventory, this.worldPosition);
    }

    public UUID ensureZoneRegistered(ServerLevel level, UUID ownerUuid, String ownerName) {
        if (level.getServer() == null) {
            return UUID.randomUUID();
        }
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(level.getServer());
        CharterSavedData settlementData = CharterSavedData.get(level.getServer());

        Optional<CivicZoneRecord> existing = zoneData.findByAnchorPos(level.dimension(), this.worldPosition);
        if (existing.isPresent()) {
            this.zoneId = existing.get().zoneId();
            this.cityStarted = existing.get().cityStarted();
            setChanged();
            return this.zoneId;
        }

        UUID assignedId = UUID.randomUUID();
        String baseName = (ownerName == null || ownerName.isBlank()) ? "Charter City" : ownerName + "'s City";
        SettlementTier tier = SettlementTier.TOWN;

        Optional<SettlementRecord> existingSettlement =
                SettlementManager.findByCharterStone(settlementData, level.dimension(), this.worldPosition);
        if (existingSettlement.isPresent()) {
            assignedId = existingSettlement.get().settlementId();
            tier = existingSettlement.get().tier();
        } else {
            SettlementManager.OperationResult founded = SettlementManager.foundSettlement(
                    settlementData, baseName, ownerUuid, level.dimension(), this.worldPosition);
            if (founded.success() && founded.settlement() != null) {
                assignedId = founded.settlement().settlementId();
                SettlementManager.OperationResult promoted =
                        SettlementManager.upgradeToTier(settlementData, assignedId, SettlementTier.TOWN);
                if (promoted.success() && promoted.settlement() != null) {
                    tier = promoted.settlement().tier();
                } else {
                    tier = founded.settlement().tier();
                }
            }
        }

        BoundingBox cube = CivicZoneRecord.computeSingleAnchorCubeBounds(this.worldPosition);
        CivicZoneRecord record = new CivicZoneRecord(
                assignedId,
                baseName,
                ownerUuid,
                level.dimension(),
                this.worldPosition,
                this.worldPosition,
                true,
                true,
                tier,
                this.worldPosition,
                cube.minX(), cube.minY(), cube.minZ(), cube.maxX(), cube.maxY(), cube.maxZ(),
                List.of(),
                false,
                false,
                List.of(),
                this.maxFoundationDepth
        );
        zoneData.upsertZone(record);
        this.zoneId = assignedId;
        this.cityStarted = false;
        setChanged();
        return assignedId;
    }

    public void activateCityAndSpawnNpcs(ServerLevel level, UUID resolvedZoneId) {
        this.cityStarted = true;
        setChanged();
        if (level.getServer() == null) {
            return;
        }
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(level.getServer());
        zoneData.getById(resolvedZoneId).ifPresent(rec -> {
            if (!rec.cityStarted()) {
                zoneData.upsertZone(rec.withCityStarted(true));
            }
        });
        CharterSavedData settlementData = CharterSavedData.get(level.getServer());
        settlementData.getById(resolvedZoneId).ifPresent(s -> {
            SettlementLeaderManager.syncForServerLevel(level, s, false);
            SettlementGarrisonManager.syncForServerLevel(level, s);
            SettlementCitizenManager.syncForServerLevel(level, s);
        });
    }

    public String launchCity(ServerLevel level, @Nullable ServerPlayer actor, boolean highRiskConfirmed) {
        UUID actorId = actor != null ? actor.getUUID() : new UUID(0L, 0L);
        String actorName = actor != null ? actor.getName().getString() : "Architect";
        UUID resolvedZoneId = ensureZoneRegistered(level, actorId, actorName);

        CityLayoutPlanner.PlanningOptions baseOpts = CityLayoutPlanner.PlanningOptions.fromPreset(this.selectedPreset);
        CityLayoutPlanner.PlanningOptions opts = new CityLayoutPlanner.PlanningOptions(
                this.selectedPreset.defaultCityWidth(),
                baseOpts.maxBuildingFootprint(),
                baseOpts.maxBuildingHeight(),
                Config.getCityDefaultRoadWidth(),
                Config.getCityLotSpacing(),
                this.selectedPalette,
                this.selectedPreset.includePerimeterWall(),
                List.of(),
                this.maxFoundationDepth
        );

        CityLayoutPlan previewPlan = CityLayoutPlanner.planCity(
                this.worldPosition, this.selectedPreset, opts, TemplateRegistry.all(), null);
        int estimatedBlocks = previewPlan.roadNetwork().allOrderedOps().size() + previewPlan.lots().size() * 450;

        ServerHealthMonitor.ServerLoadSnapshot snapshot = ServerHealthMonitor.sampleServer(level.getServer());
        ServerHealthMonitor.ServerLoadLevel risk = ServerHealthMonitor.assessPreBuildRisk(
                snapshot, estimatedBlocks, Config.getWarningMsptThreshold(), Config.getMaxTotalActiveQueuedBlocks());
        if (risk == ServerHealthMonitor.ServerLoadLevel.HIGH_RISK && !highRiskConfirmed) {
            return "[Charterwright] High Risk server load (" + snapshot.formatBadgeText()
                    + "). Click Generate again to confirm.";
        }

        CityBuildQueueManager.CityLaunchResult result = CityBuildQueueManager.planAndLaunchCity(
                level,
                this.worldPosition,
                actorId,
                this.selectedPreset,
                opts,
                this.selectedPreset.displayName()
        );
        if (!result.success() || result.job() == null || result.plan() == null) {
            return result.message();
        }

        this.activeCityJobId = result.job().cityJobId();
        setChanged();

        // Register all zoned city lots in CharterZoneSavedData as QUEUED so GUIs track progress and citizens gate on completion
        if (level.getServer() != null) {
            CharterZoneSavedData zoneData = CharterZoneSavedData.get(level.getServer());
            boolean creative = actor != null && actor.getAbilities().instabuild;
            for (ZonedLot lot : result.plan().lots()) {
                UUID lotStructId = UUID.nameUUIDFromBytes(
                        (this.activeCityJobId + ":" + lot.lotId()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                ZoneStructureRecord st = new ZoneStructureRecord(
                        lotStructId,
                        resolvedZoneId,
                        lot.templateId(),
                        lot.lotId(),
                        lot.palette(),
                        lot.worldOrigin(),
                        lot.facing(),
                        com.ariesninja.charterwright.blueprint.MirrorMode.NONE,
                        lot.footprint(),
                        ZoneStructureStatus.QUEUED,
                        0,
                        1,
                        creative,
                        java.util.Map.of()
                );
                zoneData.upsertStructure(st);
            }
            zoneData.setCityInfrastructureBlocks(resolvedZoneId, result.job().infrastructureManifest());
        }
        activateCityAndSpawnNpcs(level, resolvedZoneId);
        InformationPodiumService.placePodiumBesideCivicCore(level, this.worldPosition, resolvedZoneId);

        if (risk != ServerHealthMonitor.ServerLoadLevel.LOW) {
            ServerHealthMonitor.notifyOverloadIfAllowed(actor, snapshot);
        }
        return result.message();
    }

    public void resetAfterDemolition() {
        this.cityStarted = false;
        this.activeCityJobId = null;
        this.zoneId = null;
        setChanged();
    }

    public void setActiveCityJobId(@Nullable UUID activeCityJobId) {
        this.activeCityJobId = activeCityJobId;
        setChanged();
    }

    public String demolishCity(ServerLevel level) {
        int cancelledCities = 0;
        if (this.activeCityJobId != null && CityBuildQueueManager.cancelJob(level, this.activeCityJobId)) {
            cancelledCities++;
        }
        if (level.getServer() != null) {
            CharterZoneSavedData zoneData = CharterZoneSavedData.get(level.getServer());
            UUID resolvedZoneId = this.zoneId != null
                    ? this.zoneId
                    : zoneData.findByAnchorPos(level.dimension(), this.worldPosition)
                            .map(CivicZoneRecord::zoneId)
                            .orElse(null);
            if (resolvedZoneId != null) {
                cancelledCities += CityBuildQueueManager.cancelJobsForZone(level, resolvedZoneId);
                zoneData.markDemolishing(resolvedZoneId);
                SettlementGarrisonManager.despawnForServerLevel(level, resolvedZoneId);
                SettlementLeaderManager.despawnForServerLevel(level, resolvedZoneId);
                SettlementCitizenManager.despawnForServerLevel(level, resolvedZoneId);

                Optional<CivicZoneRecord> zoneOpt = zoneData.getById(resolvedZoneId);
                if (zoneOpt.isPresent()) {
                    CivicZoneRecord zone = zoneOpt.get();
                    int queued = 0;
                    int infraBlocks = 0;
                    for (ZoneStructureRecord st : zone.structures()) {
                        if (st.status() != ZoneStructureStatus.CANCELLED) {
                            ZoneBuildJobEngine.EnqueueResult res =
                                    ZoneBuildJobEngine.startCityStructureDeconstruct(zone, st);
                            if (res.started()) {
                                queued++;
                            }
                        }
                    }
                    if (!zone.cityInfrastructureBlocks().isEmpty()) {
                        ZoneBuildJobEngine.EnqueueResult infraRes =
                                ZoneBuildJobEngine.startCityInfrastructureDeconstruct(zone, zone.cityInfrastructureBlocks());
                        if (infraRes.started()) {
                            queued++;
                            infraBlocks = zone.cityInfrastructureBlocks().size();
                        }
                    }

                    this.cityStarted = false;
                    this.activeCityJobId = null;
                    setChanged();

                    if (queued == 0) {
                        ZoneBuildJobEngine.finalizeCityDemolition(level, resolvedZoneId, this.worldPosition);
                    } else {
                        SyncCivicGuiStatePayload syncPayload = SyncCivicGuiStatePayload.captureForDimension(level);
                        for (ServerPlayer player : level.players()) {
                            PacketDistributor.sendToPlayer(player, syncPayload);
                        }
                    }
                    return "[Charterwright] Demolishing city (" + zone.structures().size()
                            + " building(s) + " + infraBlocks + " infrastructure block(s); "
                            + cancelledCities + " active city job(s) cancelled).";
                }

                this.cityStarted = false;
                this.activeCityJobId = null;
                setChanged();
                ZoneBuildJobEngine.finalizeCityDemolition(level, resolvedZoneId, this.worldPosition);
                return "[Charterwright] Cleared remaining city zone registration and NPCs.";
            }
        }
        return "[Charterwright] No active city structures found for demolition.";
    }

    public CityPreset getSelectedPreset() {
        return selectedPreset;
    }

    public void setSelectedPreset(CityPreset selectedPreset) {
        this.selectedPreset = selectedPreset != null ? selectedPreset : CityPreset.MEDIEVAL_MARKET_TOWN;
        if (this.selectedPalette == RegionalPalette.DEFAULT) {
            this.selectedPalette = this.selectedPreset.defaultPalette();
        }
        setChanged();
    }

    public RegionalPalette getSelectedPalette() {
        return selectedPalette;
    }

    public void setSelectedPalette(RegionalPalette selectedPalette) {
        this.selectedPalette = selectedPalette != null ? selectedPalette : RegionalPalette.DEFAULT;
        setChanged();
    }

    private int maxFoundationDepth = Config.getMaxFoundationFillDepth();

    public int getMaxFoundationDepth() {
        return Config.clampFoundationDepth(maxFoundationDepth);
    }

    public void setMaxFoundationDepth(int depth) {
        this.maxFoundationDepth = Config.clampFoundationDepth(depth);
        setChanged();
        if (this.level instanceof ServerLevel sl && sl.getServer() != null && this.zoneId != null) {
            CharterZoneSavedData zoneData = CharterZoneSavedData.get(sl.getServer());
            zoneData.getById(this.zoneId).ifPresent(z -> zoneData.upsertZone(z.withMaxFoundationDepth(this.maxFoundationDepth)));
        }
    }

    @Nullable
    public UUID getZoneId() {
        return zoneId;
    }

    @Nullable
    public UUID getActiveCityJobId() {
        return activeCityJobId;
    }

    public boolean isCityStarted() {
        return cityStarted;
    }

    public ItemStackHandler getInternalInventory() {
        return internalInventory;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (this.zoneId != null) {
            tag.putUUID("ZoneId", this.zoneId);
        }
        if (this.activeCityJobId != null) {
            tag.putUUID("ActiveCityJobId", this.activeCityJobId);
        }
        tag.putBoolean("CityStarted", this.cityStarted);
        tag.putString("SelectedPreset", this.selectedPreset.name());
        tag.putString("SelectedPalette", this.selectedPalette.name());
        tag.putInt("MaxFoundationDepth", this.maxFoundationDepth);
        tag.put("InternalInventory", this.internalInventory.serializeNBT(registries));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.zoneId = tag.hasUUID("ZoneId") ? tag.getUUID("ZoneId") : null;
        this.activeCityJobId = tag.hasUUID("ActiveCityJobId") ? tag.getUUID("ActiveCityJobId") : null;
        this.cityStarted = tag.getBoolean("CityStarted");
        if (tag.contains("SelectedPreset", Tag.TAG_STRING)) {
            this.selectedPreset = CityPreset.fromString(tag.getString("SelectedPreset"))
                    .orElse(CityPreset.MEDIEVAL_MARKET_TOWN);
        }
        if (tag.contains("SelectedPalette", Tag.TAG_STRING)) {
            this.selectedPalette = RegionalPalette.fromString(tag.getString("SelectedPalette"));
        }
        this.maxFoundationDepth = tag.contains("MaxFoundationDepth", Tag.TAG_ANY_NUMERIC)
                ? Config.clampFoundationDepth(tag.getInt("MaxFoundationDepth"))
                : Config.getMaxFoundationFillDepth();
        if (tag.contains("InternalInventory", Tag.TAG_COMPOUND)) {
            this.internalInventory.deserializeNBT(registries, tag.getCompound("InternalInventory"));
        }
    }
}
