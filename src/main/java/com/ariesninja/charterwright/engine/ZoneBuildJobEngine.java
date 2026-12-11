package com.ariesninja.charterwright.engine;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TemplateRegistry.PlacedBlock;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.block.CharterStoneBlock;
import com.ariesninja.charterwright.block.CityPlannerBlock;
import com.ariesninja.charterwright.block.CityPlannerBlockEntity;
import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity;
import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity.SitePrepOp;
import com.ariesninja.charterwright.block.InformationPodiumBlock;
import com.ariesninja.charterwright.block.InformationPodiumBlockEntity;
import com.ariesninja.charterwright.blueprint.BlueprintTransformer;
import com.ariesninja.charterwright.blueprint.MirrorMode;
import com.ariesninja.charterwright.blueprint.PaletteRemapper;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.economy.BlueprintMaterialCalculator;
import com.ariesninja.charterwright.economy.MaterialRequirement;
import com.ariesninja.charterwright.economy.SupplyInventoryService;
import com.ariesninja.charterwright.city.CityBuildQueueManager;
import com.ariesninja.charterwright.city.CityFarmPlanner;
import com.ariesninja.charterwright.entity.BuilderNpcManager;
import com.ariesninja.charterwright.entity.BuilderWorkStage;
import com.ariesninja.charterwright.entity.GuardNpcEntity;
import com.ariesninja.charterwright.entity.SettlementCitizenEntity;
import com.ariesninja.charterwright.entity.SettlementCitizenManager;
import com.ariesninja.charterwright.entity.SettlementGarrisonManager;
import com.ariesninja.charterwright.entity.SettlementLeaderEntity;
import com.ariesninja.charterwright.entity.SettlementLeaderManager;
import com.ariesninja.charterwright.entity.SettlementPopulationCoordinator;
import com.ariesninja.charterwright.entity.SettlerNpcEntity;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload;
import com.ariesninja.charterwright.registry.CWEntities;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import com.ariesninja.charterwright.zone.ZoneStructureRecord;
import com.ariesninja.charterwright.zone.ZoneStructureStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Clearable;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BrewingStandBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.CraftingTableBlock;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Multi-structure execution engine for paired 144x144x144 Civic Core zones, supporting concurrent
 * zone builds, two-pass deconstruction (Pass 2 first -> Pass 1 top-down), Survival material refunds,
 * and a virtualized visible Builder NPC entity cap ({@code maxVisibleBuilders}).
 */
@EventBusSubscriber(modid = Charterwright.MODID)
public final class ZoneBuildJobEngine {

    public record EnqueueResult(boolean started, @Nullable ZoneStructureRecord structure, String message) {
        public static EnqueueResult ok(ZoneStructureRecord structure, String message) {
            return new EnqueueResult(true, structure, message);
        }

        public static EnqueueResult fail(String message) {
            return new EnqueueResult(false, null, message);
        }
    }

    public interface EngineWorld {
        ResourceKey<Level> dimension();

        boolean isLoaded(BlockPos pos);

        boolean isInWorldBounds(BlockPos pos);

        BlockState getBlockState(BlockPos pos);

        boolean hasBlockEntity(BlockPos pos);

        void setBlock(BlockPos pos, BlockState state);

        List<IItemHandler> getZoneInventories(@Nullable BlockPos controllerPos);

        void dropOverflowStack(BlockPos dropPos, ItemStack stack);

        default void syncVirtualBuilders(
                UUID zoneId,
                List<BlockPos> activeTargets,
                int maxVisibleBuilders,
                @Nullable UUID ownerUuid
        ) {
        }

        default void releaseVirtualBuilders(UUID zoneId) {
        }

        default void onStructureCompleted(
                CivicZoneRecord zone,
                ZoneStructureRecord structure,
                BlueprintDefinition transformedBlueprint
        ) {
        }

        default void onSingleBuildingDeconstructed(CivicZoneRecord zone) {
        }

        default void onCityDemolitionCompleted(CivicZoneRecord zone) {
        }

        default void syncSavedData(CivicZoneRecord zone, ZoneStructureRecord structure) {
        }

        static EngineWorld fromServerLevel(ServerLevel level) {
            return new EngineWorld() {
                @Override
                public ResourceKey<Level> dimension() {
                    return level.dimension();
                }

                @Override
                public boolean isLoaded(BlockPos pos) {
                    return level.isLoaded(pos);
                }

                @Override
                public boolean isInWorldBounds(BlockPos pos) {
                    return level.isInWorldBounds(pos);
                }

                @Override
                public BlockState getBlockState(BlockPos pos) {
                    return level.getBlockState(pos);
                }

                @Override
                public boolean hasBlockEntity(BlockPos pos) {
                    return level.getBlockEntity(pos) != null;
                }

                @Override
                public void setBlock(BlockPos pos, BlockState state) {
                    if (state.isAir() && level.getBlockEntity(pos) instanceof Clearable clearable) {
                        clearable.clearContent();
                    }
                    level.setBlock(pos, state, Block.UPDATE_ALL);
                }

                @Override
                public List<IItemHandler> getZoneInventories(@Nullable BlockPos controllerPos) {
                    if (controllerPos != null && level.getBlockEntity(controllerPos) instanceof ConstructionControllerBlockEntity ctrl) {
                        return ctrl.querySupplyInventories(level);
                    }
                    return controllerPos != null
                            ? ConstructionControllerBlockEntity.queryAdjacentInventories(level, controllerPos)
                            : List.of();
                }

                @Override
                public void dropOverflowStack(BlockPos dropPos, ItemStack stack) {
                    if (!stack.isEmpty()) {
                        Containers.dropItemStack(level, dropPos.getX() + 0.5D, dropPos.getY() + 1.0D, dropPos.getZ() + 0.5D, stack);
                    }
                }

                @Override
                public void syncVirtualBuilders(UUID zoneId, List<BlockPos> activeTargets, int maxVisibleBuilders, @Nullable UUID ownerUuid) {
                    if (!Config.isBuilderAutoSpawnEnabled() || activeTargets.isEmpty()) {
                        return;
                    }
                    BoundingBox zoneBounds = resolveZoneBounds(level, zoneId);
                    BuilderNpcManager.syncZoneBuilders(
                            BuilderNpcManager.BuilderWorld.fromServerLevel(level),
                            zoneId,
                            zoneId,
                            zoneBounds,
                            activeTargets,
                            maxVisibleBuilders,
                            ownerUuid,
                            BuilderWorkStage.BUILDING
                    );
                }

                @Override
                public void releaseVirtualBuilders(UUID zoneId) {
                    if (CityBuildQueueManager.hasActiveRunningJobInZone(zoneId)) {
                        return;
                    }
                    BoundingBox zoneBounds = resolveZoneBounds(level, zoneId);
                    BuilderNpcManager.discardAllBuildersForZone(
                            BuilderNpcManager.BuilderWorld.fromServerLevel(level),
                            zoneId,
                            zoneBounds
                    );
                }

                @Nullable
                private static BoundingBox resolveZoneBounds(ServerLevel level, UUID zoneId) {
                    if (level.getServer() == null) {
                        return null;
                    }
                    return CharterZoneSavedData.get(level.getServer())
                            .getById(zoneId)
                            .map(CivicZoneRecord::cubeBounds)
                            .orElse(null);
                }

                @Override
                public void onStructureCompleted(CivicZoneRecord zone, ZoneStructureRecord structure, BlueprintDefinition transformedBlueprint) {
                    List<com.ariesninja.charterwright.city.RoadNetworkPlanner.RoadBlockOp> doorStairs =
                            ExteriorDoorwayStairPlanner.planDoorwayStairs(
                                    StructuralSanitizer.WorldView.fromServerLevel(level),
                                    transformedBlueprint,
                                    structure.worldOrigin(),
                                    structure.palette(),
                                    zone.controllerPos() != null ? zone.controllerPos() : zone.charterStonePos()
                            );
                    List<BlockPos> placedStairs = ExteriorDoorwayStairPlanner.applyToServerLevel(level, doorStairs);
                    if (!placedStairs.isEmpty() && level.getServer() != null) {
                        CharterZoneSavedData.get(level.getServer())
                                .appendCityInfrastructureBlocks(zone.zoneId(), placedStairs);
                    }
                    if (Config.isExteriorPolishEnabled()) {
                        ExteriorPolishConfig rawPolish = Config.getExteriorPolishConfig();
                        ExteriorPolishPlanner.PolishPlan plan = ExteriorPolishPlanner.planPolish(
                                ExteriorPolishPlanner.PolishWorldView.fromServerLevel(level),
                                structure.bounds(),
                                zone.controllerPos() != null ? zone.controllerPos() : zone.charterStonePos(),
                                structure.facing(),
                                structure.palette(),
                                transformedBlueprint.displayName(),
                                transformedBlueprint.category(),
                                new ExteriorPolishConfig(rawPolish.enabled(), rawPolish.streetlamps(), rawPolish.nameplate(), false),
                                zone.cubeBounds()
                        );
                        ExteriorPolishPlanner.applyToServerLevel(level, plan);
                        if (!plan.isEmpty() && level.getServer() != null) {
                            List<BlockPos> polishPos = new ArrayList<>();
                            for (ExteriorPolishPlanner.PolishPlacement p : plan.blocks()) {
                                if (!p.state().isAir()) {
                                    polishPos.add(p.pos());
                                }
                            }
                            if (plan.nameplate() != null) {
                                polishPos.add(plan.nameplate().pos());
                            }
                            CharterZoneSavedData.get(level.getServer())
                                    .appendCityInfrastructureBlocks(zone.zoneId(), polishPos);
                        }
                    }
                    if (zone.singleBuildingCommandMode()) {
                        SettlementCitizenManager.spawnSingleBuildingNpc(level, zone, structure, transformedBlueprint);
                        return;
                    }
                    if (Config.isAutoSpawnSettlersEnabled()) {
                        SettlementPopulationCoordinator.populateCompletedLot(
                                level,
                                structure.structureId(),
                                zone.zoneId(),
                                structure.worldOrigin(),
                                structure.bounds(),
                                structure.facing(),
                                transformedBlueprint
                        );
                    }
                    if (level.getServer() != null) {
                        CharterSavedData.get(level.getServer()).getById(zone.zoneId())
                                .ifPresent(s -> {
                                    SettlementLeaderManager.syncForServerLevel(level, s, false);
                                    SettlementCitizenManager.syncForServerLevel(level, s);
                                });
                    }
                }

                @Override
                public void onSingleBuildingDeconstructed(CivicZoneRecord zone) {
                    if (zone != null) {
                        SettlementCitizenManager.despawnForServerLevel(level, zone.zoneId());
                        SettlementGarrisonManager.despawnForServerLevel(level, zone.zoneId());
                    }
                }

                @Override
                public void onCityDemolitionCompleted(CivicZoneRecord zone) {
                    if (zone != null) {
                        finalizeCityDemolition(level, zone.zoneId(), zone.charterStonePos());
                    }
                }

                @Override
                public void syncSavedData(CivicZoneRecord zone, ZoneStructureRecord structure) {
                    if (level.getServer() != null) {
                        CharterZoneSavedData.get(level.getServer()).upsertStructure(structure);
                    }
                }
            };
        }
    }

    public static final class ActiveZoneJob {
        private final CivicZoneRecord zone;
        private ZoneStructureRecord structure;
        private final ResourceKey<Level> dimension;
        private final BlueprintDefinition transformedBlueprint;
        private final List<SitePrepOp> sitePrepOps;
        private final List<PlacedBlock> primaryBlocks;
        private final List<PlacedBlock> secondaryBlocks;
        private final List<BlockPos> deconstructPositions;
        private final Map<Item, Integer> consumedMaterials = new LinkedHashMap<>();

        private int sitePrepIndex = 0;
        private int cursorIndex = 0;
        private int deconstructIndex = 0;
        private int retryCooldownTicks = 0;
        private boolean refunded = false;
        private final boolean cityDemolitionJob;

        ActiveZoneJob(
                CivicZoneRecord zone,
                ZoneStructureRecord structure,
                ResourceKey<Level> dimension,
                BlueprintDefinition transformedBlueprint,
                List<SitePrepOp> sitePrepOps,
                List<PlacedBlock> primaryBlocks,
                List<PlacedBlock> secondaryBlocks
        ) {
            this.zone = zone;
            this.structure = structure;
            this.dimension = dimension;
            this.transformedBlueprint = transformedBlueprint;
            this.sitePrepOps = List.copyOf(sitePrepOps);
            this.primaryBlocks = List.copyOf(primaryBlocks);
            this.secondaryBlocks = List.copyOf(secondaryBlocks);
            this.deconstructPositions = List.of();
            this.cityDemolitionJob = false;
            if (structure.consumedMaterials() != null) {
                this.consumedMaterials.putAll(structure.consumedMaterials());
            }
        }

        ActiveZoneJob(
                CivicZoneRecord zone,
                ZoneStructureRecord structure,
                ResourceKey<Level> dimension,
                BlueprintDefinition transformedBlueprint,
                List<BlockPos> deconstructPositions
        ) {
            this(zone, structure, dimension, transformedBlueprint, deconstructPositions, false);
        }

        ActiveZoneJob(
                CivicZoneRecord zone,
                ZoneStructureRecord structure,
                ResourceKey<Level> dimension,
                BlueprintDefinition transformedBlueprint,
                List<BlockPos> deconstructPositions,
                boolean cityDemolitionJob
        ) {
            this.zone = zone;
            this.structure = structure;
            this.dimension = dimension;
            this.transformedBlueprint = transformedBlueprint;
            this.sitePrepOps = List.of();
            this.primaryBlocks = List.of();
            this.secondaryBlocks = List.of();
            this.deconstructPositions = List.copyOf(deconstructPositions);
            this.cityDemolitionJob = cityDemolitionJob;
            if (structure.consumedMaterials() != null) {
                this.consumedMaterials.putAll(structure.consumedMaterials());
            }
        }

        public ZoneStructureRecord structure() {
            return structure;
        }

        public UUID zoneId() {
            return zone.zoneId();
        }

        public Map<Item, Integer> consumedMaterials() {
            return Map.copyOf(consumedMaterials);
        }

        @Nullable
        BlockPos currentTargetPos() {
            if (structure.status() == ZoneStructureStatus.DECONSTRUCTING) {
                return deconstructIndex < deconstructPositions.size()
                        ? deconstructPositions.get(deconstructIndex)
                        : null;
            }
            if (structure.status() == ZoneStructureStatus.SITE_PREP) {
                return sitePrepIndex < sitePrepOps.size() ? sitePrepOps.get(sitePrepIndex).pos() : null;
            }
            int combined = primaryBlocks.size() + secondaryBlocks.size();
            if (cursorIndex < primaryBlocks.size()) {
                return structure.worldOrigin().offset(primaryBlocks.get(cursorIndex).relativePos()).immutable();
            }
            int secIdx = cursorIndex - primaryBlocks.size();
            if (secIdx >= 0 && cursorIndex < combined) {
                return structure.worldOrigin().offset(secondaryBlocks.get(secIdx).relativePos()).immutable();
            }
            return null;
        }
    }

    private static final Object LOCK = new Object();
    private static final Deque<ActiveZoneJob> JOBS = new ArrayDeque<>();

    private ZoneBuildJobEngine() {
    }

    public static EnqueueResult startZoneBuild(
            CivicZoneRecord zone,
            BlueprintDefinition baseBlueprint,
            BlockPos anchorOrigin,
            Direction facing,
            MirrorMode mirrorMode,
            RegionalPalette palette,
            TerrainPolicy terrainPolicy,
            boolean creativeMode,
            StructuralSanitizer.WorldView worldView,
            @Nullable CharterZoneSavedData zoneSavedData
    ) {
        Objects.requireNonNull(zone, "zone");
        Objects.requireNonNull(baseBlueprint, "baseBlueprint");
        Objects.requireNonNull(anchorOrigin, "anchorOrigin");

        BlueprintDefinition themed = PaletteRemapper.apply(baseBlueprint, palette);
        Rotation rot = BlueprintTransformer.rotationForFacing(themed.defaultFacing(), facing);
        BlueprintDefinition transformed = BlueprintTransformer.transform(themed, rot, mirrorMode.toVanillaMirror());

        // Align transformed blueprint local minimum corner with anchorOrigin
        BoundingBox localBox = StructuralSanitizer.computeBoundingBox(BlockPos.ZERO, transformed);
        BlockPos adjustedOrigin = new BlockPos(
                anchorOrigin.getX() - localBox.minX(),
                anchorOrigin.getY() - localBox.minY(),
                anchorOrigin.getZ() - localBox.minZ()
        );
        BoundingBox worldBox = StructuralSanitizer.computeBoundingBox(adjustedOrigin, transformed);

        if (!zone.containsBox(worldBox)) {
            return EnqueueResult.fail(String.format(
                    "Structure footprint [%d..%d, %d..%d, %d..%d] extends outside active 144x144x144 Civic Core cube!",
                    worldBox.minX(), worldBox.maxX(), worldBox.minY(), worldBox.maxY(), worldBox.minZ(), worldBox.maxZ()));
        }
        if (worldBox.minY() < worldView.getMinBuildHeight() || worldBox.maxY() >= worldView.getMaxBuildHeight()) {
            return EnqueueResult.fail(String.format(
                    "Structure height range Y[%d..%d] exceeds world build bounds [%d..%d).",
                    worldBox.minY(), worldBox.maxY(), worldView.getMinBuildHeight(), worldView.getMaxBuildHeight()));
        }
        if (zone.intersectsAnyActiveStructure(worldBox, null)) {
            return EnqueueResult.fail("Structure footprint overlaps an existing active or completed zone building.");
        }
        if (!worldView.isWithinWorldBorder(worldBox)) {
            return EnqueueResult.fail("Structure extends outside world border.");
        }
        if (!worldView.hasChunksAt(worldBox)) {
            return EnqueueResult.fail("Target area contains unloaded chunks.");
        }
        if (zone.controllerPos() != null && worldBox.isInside(zone.controllerPos())) {
            return EnqueueResult.fail("Structure overlaps Construction Controller block.");
        }
        if (worldBox.isInside(zone.charterStonePos())) {
            return EnqueueResult.fail("Structure overlaps Charter Stone block.");
        }

        UUID structureId = UUID.randomUUID();
        if (!ActiveReservationTracker.reserve(worldView.dimension(), structureId, worldBox)) {
            return EnqueueResult.fail("Target area overlaps an active spatial reservation.");
        }

        List<PlacedBlock> placeable = transformed.blocks().entrySet().stream()
                .filter(e -> !e.getValue().isAir())
                .map(e -> new PlacedBlock(e.getKey(), e.getValue()))
                .toList();
        PlacementSorter.SortedPasses passes = PlacementSorter.partition(placeable);
        int totalBlocks = passes.primaryPass().size() + passes.secondaryPass().size();

        BlockPos protectAnchor = zone.controllerPos() != null ? zone.controllerPos() : zone.charterStonePos();
        List<SitePrepOp> sitePrepOps = Config.isAutoClearTerrainEnabled()
                ? planZoneSitePrepWithWaterFooting(
                        worldView,
                        zone,
                        worldBox,
                        transformed.size().getY(),
                        protectAnchor
                )
                : List.of();

        ZoneStructureStatus initialStatus = sitePrepOps.isEmpty()
                ? ZoneStructureStatus.BUILDING
                : ZoneStructureStatus.SITE_PREP;

        ZoneStructureRecord record = new ZoneStructureRecord(
                structureId,
                zone.zoneId(),
                baseBlueprint.id(),
                baseBlueprint.displayName(),
                palette,
                adjustedOrigin,
                facing,
                mirrorMode,
                worldBox,
                initialStatus,
                0,
                totalBlocks,
                creativeMode,
                Map.of()
        );

        if (zoneSavedData != null) {
            zoneSavedData.upsertStructure(record);
        }

        ActiveZoneJob job = new ActiveZoneJob(
                zone, record, worldView.dimension(), transformed, sitePrepOps,
                passes.primaryPass(), passes.secondaryPass()
        );
        synchronized (LOCK) {
            JOBS.addLast(job);
        }
        return EnqueueResult.ok(record, "Started '" + baseBlueprint.displayName() + "' (" + totalBlocks + " blocks) inside Civic Core zone.");
    }

    private static List<SitePrepOp> planZoneSitePrepWithWaterFooting(
            StructuralSanitizer.WorldView worldView,
            CivicZoneRecord zone,
            BoundingBox worldBox,
            int blueprintHeight,
            BlockPos protectAnchor
    ) {
        int depth = zone.maxFoundationDepth();
        List<SitePrepOp> ops = new ArrayList<>(ConstructionControllerBlockEntity.planSitePrep(
                        worldView,
                        worldBox,
                        blueprintHeight,
                        protectAnchor,
                        depth,
                        Config.getFoundationFillBlockState()
                ).stream()
                .filter(op -> !op.pos().equals(zone.charterStonePos()))
                .toList());

        int anchorY = worldBox.minY();
        boolean hasWaterUnderFootprint = false;
        for (int z = worldBox.minZ(); z <= worldBox.maxZ() && !hasWaterUnderFootprint; z++) {
            for (int x = worldBox.minX(); x <= worldBox.maxX(); x++) {
                if (x != worldBox.minX() && x != worldBox.maxX() && z != worldBox.minZ() && z != worldBox.maxZ()) {
                    continue;
                }
                for (int dy = 1; dy <= 4; dy++) {
                    BlockPos p = new BlockPos(x, anchorY - dy, z);
                    if (worldView.isInWorldBounds(p) && StructuralSanitizer.isFluid(worldView.getBlockState(p))) {
                        hasWaterUnderFootprint = true;
                        break;
                    }
                }
            }
        }
        if (!hasWaterUnderFootprint) {
            return List.copyOf(ops);
        }

        for (int z = worldBox.minZ() - 1; z <= worldBox.maxZ() + 1; z++) {
            for (int x = worldBox.minX() - 1; x <= worldBox.maxX() + 1; x++) {
                if (x >= worldBox.minX() && x <= worldBox.maxX() && z >= worldBox.minZ() && z <= worldBox.maxZ()) {
                    continue;
                }
                BlockPos ringTop = new BlockPos(x, anchorY - 1, z);
                if (!zone.containsPos(ringTop)
                        || ringTop.equals(zone.charterStonePos())
                        || ringTop.equals(zone.controllerPos())) {
                    continue;
                }
                List<BlockPos> ringColumn = new ArrayList<>();
                for (int dy = 1; dy <= depth; dy++) {
                    int checkY = anchorY - dy;
                    if (checkY < worldView.getMinBuildHeight()) {
                        break;
                    }
                    BlockPos target = new BlockPos(x, checkY, z);
                    if (!worldView.isInWorldBounds(target)
                            || target.equals(zone.charterStonePos())
                            || target.equals(zone.controllerPos())) {
                        break;
                    }
                    BlockState existing = worldView.getBlockState(target);
                    if (StructuralSanitizer.isProtectedFromSitePrep(existing, worldView.hasBlockEntity(target))
                            || !StructuralSanitizer.isVoidOrFluidSupportTarget(existing)) {
                        break;
                    }
                    ringColumn.add(target.immutable());
                }
                for (int i = ringColumn.size() - 1; i >= 0; i--) {
                    BlockPos p = ringColumn.get(i);
                    int dy = anchorY - p.getY();
                    BlockState state;
                    if (dy == 1) {
                        state = Blocks.COBBLESTONE.defaultBlockState();
                    } else if (dy == 2) {
                        state = Blocks.STONE_BRICKS.defaultBlockState();
                    } else if (p.getY() < 0) {
                        state = Blocks.DEEPSLATE.defaultBlockState();
                    } else {
                        state = Blocks.STONE.defaultBlockState();
                    }
                    ops.add(new SitePrepOp(p, state));
                }
            }
        }
        return List.copyOf(ops);
    }

    public static EnqueueResult startDeconstruct(
            CivicZoneRecord zone,
            ZoneStructureRecord structure,
            @Nullable CharterZoneSavedData zoneSavedData
    ) {
        return startDeconstructInternal(zone, structure, zoneSavedData, false);
    }

    public static EnqueueResult startCityStructureDeconstruct(
            CivicZoneRecord zone,
            ZoneStructureRecord structure
    ) {
        ZoneStructureRecord creativeCopy = new ZoneStructureRecord(
                structure.structureId(),
                structure.zoneId(),
                structure.blueprintId(),
                structure.displayName(),
                structure.palette(),
                structure.worldOrigin(),
                structure.facing(),
                structure.mirrorMode(),
                structure.bounds(),
                structure.status(),
                structure.placedBlocks(),
                structure.totalBlocks(),
                true,
                Map.of()
        );
        return startDeconstructInternal(zone, creativeCopy, null, true);
    }

    public static EnqueueResult startCityInfrastructureDeconstruct(
            CivicZoneRecord zone,
            @Nullable List<BlockPos> orderedInfraPositions
    ) {
        Objects.requireNonNull(zone, "zone");
        if (orderedInfraPositions == null || orderedInfraPositions.isEmpty()) {
            return EnqueueResult.fail("No city infrastructure blocks recorded for teardown.");
        }
        LinkedHashSet<BlockPos> unique = new LinkedHashSet<>();
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (BlockPos raw : orderedInfraPositions) {
            if (raw == null) {
                continue;
            }
            BlockPos pos = raw.immutable();
            if (pos.equals(zone.charterStonePos()) || pos.equals(zone.controllerPos())) {
                continue;
            }
            if (unique.add(pos)) {
                minX = Math.min(minX, pos.getX());
                minY = Math.min(minY, pos.getY());
                minZ = Math.min(minZ, pos.getZ());
                maxX = Math.max(maxX, pos.getX());
                maxY = Math.max(maxY, pos.getY());
                maxZ = Math.max(maxZ, pos.getZ());
            }
        }
        if (unique.isEmpty()) {
            return EnqueueResult.fail("No city infrastructure blocks remain after anchor exclusions.");
        }
        List<BlockPos> filtered = List.copyOf(unique);
        UUID infraId = UUID.nameUUIDFromBytes(
                ("city_infra:" + zone.zoneId()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        synchronized (LOCK) {
            JOBS.removeIf(existing -> existing.structure.structureId().equals(infraId));
        }
        BoundingBox box = new BoundingBox(minX, minY, minZ, maxX, maxY, maxZ);
        ZoneStructureRecord infraStruct = new ZoneStructureRecord(
                infraId,
                zone.zoneId(),
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "city_infrastructure"),
                "City Infrastructure",
                RegionalPalette.DEFAULT,
                new BlockPos(minX, minY, minZ),
                Direction.NORTH,
                MirrorMode.NONE,
                box,
                ZoneStructureStatus.DECONSTRUCTING,
                0,
                filtered.size(),
                true,
                Map.of()
        );
        ActiveReservationTracker.reserve(zone.dimension(), infraId, box);
        ActiveZoneJob job = new ActiveZoneJob(zone, infraStruct, zone.dimension(), null, filtered, true);
        synchronized (LOCK) {
            JOBS.addLast(job);
        }
        return EnqueueResult.ok(infraStruct, "Deconstructing City Infrastructure (" + filtered.size() + " blocks).");
    }

    private static EnqueueResult startDeconstructInternal(
            CivicZoneRecord zone,
            ZoneStructureRecord structure,
            @Nullable CharterZoneSavedData zoneSavedData,
            boolean cityDemolitionJob
    ) {
        Objects.requireNonNull(zone, "zone");
        Objects.requireNonNull(structure, "structure");

        // Remove any currently building job for this structure first
        synchronized (LOCK) {
            Iterator<ActiveZoneJob> it = JOBS.iterator();
            while (it.hasNext()) {
                ActiveZoneJob existing = it.next();
                if (existing.structure.structureId().equals(structure.structureId())) {
                    if (existing.structure.status() == ZoneStructureStatus.DECONSTRUCTING) {
                        return EnqueueResult.ok(existing.structure, "Already deconstructing '" + structure.displayName() + "'.");
                    }
                    // Preserve any consumed materials accrued so far before switching to teardown
                    structure = structure.withConsumedMaterials(existing.consumedMaterials);
                    it.remove();
                    break;
                }
            }
        }

        ResourceLocation blueprintId = structure.blueprintId();
        BlueprintDefinition base = TemplateRegistry.get(blueprintId)
                .or(() -> CityFarmPlanner.get(blueprintId))
                .orElse(null);
        List<BlockPos> teardownPositions = new ArrayList<>();
        BlueprintDefinition transformed = base;
        if (base != null) {
            BlueprintDefinition themed = PaletteRemapper.apply(base, structure.palette());
            Rotation rot = BlueprintTransformer.rotationForFacing(themed.defaultFacing(), structure.facing());
            transformed = BlueprintTransformer.transform(themed, rot, structure.mirrorMode().toVanillaMirror());

            List<PlacedBlock> placeable = transformed.blocks().entrySet().stream()
                    .filter(e -> !e.getValue().isAir())
                    .map(e -> new PlacedBlock(e.getKey(), e.getValue()))
                    .toList();
            PlacementSorter.SortedPasses passes = PlacementSorter.partition(placeable);

            // 1. Pass 2 attached/interior blocks FIRST (reverse order so upper door/bed halves come down first)
            List<PlacedBlock> secondary = passes.secondaryPass();
            for (int i = secondary.size() - 1; i >= 0; i--) {
                teardownPositions.add(structure.worldOrigin().offset(secondary.get(i).relativePos()).immutable());
            }
            // 2. Pass 1 blocks strictly top-down (Y descending), clearing interior furniture/containers/stairs before solid supports
            List<PlacedBlock> primaryOrdered = new ArrayList<>(passes.primaryPass());
            primaryOrdered.sort(Comparator
                    .comparingInt((PlacedBlock pb) -> pb.relativePos().getY()).reversed()
                    .thenComparingInt(pb -> isPass1InteriorPriority(pb.state()) ? 0 : 1)
                    .thenComparingInt((PlacedBlock pb) -> pb.relativePos().getZ()).reversed()
                    .thenComparingInt((PlacedBlock pb) -> pb.relativePos().getX()).reversed());
            for (PlacedBlock pb : primaryOrdered) {
                teardownPositions.add(structure.worldOrigin().offset(pb.relativePos()).immutable());
            }
            if (!cityDemolitionJob && !zone.cityInfrastructureBlocks().isEmpty()) {
                BoundingBox expanded = structure.bounds().inflatedBy(4, 16, 4);
                List<BlockPos> nearbyExtras = new ArrayList<>();
                for (BlockPos extra : zone.cityInfrastructureBlocks()) {
                    if (expanded.isInside(extra) && !teardownPositions.contains(extra)) {
                        nearbyExtras.add(extra);
                    }
                }
                nearbyExtras.sort((a, b) -> Integer.compare(b.getY(), a.getY()));
                teardownPositions.addAll(nearbyExtras);
            }
        } else {
            // Fallback bounding-box top-down sweep if runtime template is unavailable
            BoundingBox b = structure.bounds();
            for (int y = b.maxY(); y >= b.minY(); y--) {
                for (int z = b.minZ(); z <= b.maxZ(); z++) {
                    for (int x = b.minX(); x <= b.maxX(); x++) {
                        teardownPositions.add(new BlockPos(x, y, z));
                    }
                }
            }
        }

        List<BlockPos> filteredTeardown = teardownPositions.stream()
                .filter(pos -> !pos.equals(zone.charterStonePos()) && !pos.equals(zone.controllerPos()))
                .toList();

        ZoneStructureRecord updated = structure.withStatusAndProgress(
                ZoneStructureStatus.DECONSTRUCTING,
                0,
                filteredTeardown.size()
        );
        if (zoneSavedData != null) {
            zoneSavedData.upsertStructure(updated);
        }

        ActiveReservationTracker.reserve(zone.dimension(), updated.structureId(), updated.bounds());
        ActiveZoneJob job = new ActiveZoneJob(zone, updated, zone.dimension(), transformed, filteredTeardown, cityDemolitionJob);
        synchronized (LOCK) {
            JOBS.addLast(job);
        }
        return EnqueueResult.ok(updated, "Deconstructing '" + updated.displayName() + "' (" + filteredTeardown.size() + " blocks).");
    }

    private static boolean isPass1InteriorPriority(BlockState state) {
        Block block = state.getBlock();
        return block instanceof ChestBlock
                || block instanceof BarrelBlock
                || block instanceof AbstractFurnaceBlock
                || block instanceof CraftingTableBlock
                || block instanceof LecternBlock
                || block instanceof EnchantingTableBlock
                || block instanceof BrewingStandBlock
                || block instanceof AnvilBlock
                || block instanceof StairBlock;
    }

    public static boolean cancelStructure(UUID structureId, @Nullable CharterZoneSavedData zoneSavedData) {
        return cancelStructure(null, structureId, zoneSavedData);
    }

    public static boolean cancelStructure(
            @Nullable ServerLevel level,
            UUID structureId,
            @Nullable CharterZoneSavedData zoneSavedData
    ) {
        UUID cancelledZoneId = null;
        boolean moreJobs = true;
        synchronized (LOCK) {
            Iterator<ActiveZoneJob> it = JOBS.iterator();
            while (it.hasNext()) {
                ActiveZoneJob job = it.next();
                if (job.structure.structureId().equals(structureId)) {
                    ZoneStructureRecord cancelled = job.structure.withStatusAndProgress(
                            ZoneStructureStatus.CANCELLED, job.structure.placedBlocks(), job.structure.totalBlocks());
                    ActiveReservationTracker.release(job.dimension, structureId);
                    it.remove();
                    if (zoneSavedData != null) {
                        zoneSavedData.upsertStructure(cancelled);
                    }
                    cancelledZoneId = job.zoneId();
                    moreJobs = hasMoreJobsInZone(cancelledZoneId);
                    break;
                }
            }
        }
        if (cancelledZoneId != null && !moreJobs && level != null) {
            EngineWorld.fromServerLevel(level).releaseVirtualBuilders(cancelledZoneId);
        }
        return cancelledZoneId != null;
    }

    /**
     * Remotely removes a Charter Stone anchor, removes its settlement/zone registration,
     * and queues immediate teardown for every building belonging to that zone.
     */
    public static int destroyZoneAndCascadeDeconstruct(ServerLevel level, UUID zoneId) {
        if (level == null || zoneId == null || level.getServer() == null) {
            return 0;
        }
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(level.getServer());
        CharterSavedData settlementData = CharterSavedData.get(level.getServer());
        Optional<CivicZoneRecord> zoneOpt = zoneData.getById(zoneId);
        Optional<com.ariesninja.charterwright.api.SettlementRecord> sOpt = settlementData.getById(zoneId);
        if (zoneOpt.isEmpty() && sOpt.isEmpty()) {
            return 0;
        }

        BlockPos anchorPos = zoneOpt.map(CivicZoneRecord::charterStonePos)
                .or(() -> sOpt.map(com.ariesninja.charterwright.api.SettlementRecord::charterStonePos))
                .orElse(null);
        UUID ownerUuid = zoneOpt.map(CivicZoneRecord::ownerUuid)
                .or(() -> sOpt.map(com.ariesninja.charterwright.api.SettlementRecord::ownerUuid))
                .orElse(null);

        int queuedCount = 0;
        CityBuildQueueManager.cancelJobsForZone(level, zoneId);
        if (zoneOpt.isPresent()) {
            CivicZoneRecord zone = zoneOpt.get();
            for (ZoneStructureRecord st : zone.structures()) {
                if (st.status() != ZoneStructureStatus.CANCELLED) {
                    startDeconstruct(zone, st, null);
                    queuedCount++;
                }
            }
            if (!zone.cityInfrastructureBlocks().isEmpty()) {
                EnqueueResult infraRes = startCityInfrastructureDeconstruct(zone, zone.cityInfrastructureBlocks());
                if (infraRes.started()) {
                    queuedCount++;
                }
            }
        }

        // Remove SavedData registrations first so block removal cannot re-enter teardown
        if (sOpt.isPresent()) {
            SettlementManager.abandonSettlement(settlementData, zoneId, ownerUuid, true);
        }
        com.ariesninja.charterwright.raid.SettlementRaidManager.clearZoneRaidAndRepairState(level, zoneId);
        zoneData.removeZone(zoneId);

        // Despawn all settlement NPCs (leader, automatic guards, citizens) & clear SavedData rosters
        SettlementGarrisonManager.despawnForServerLevel(level, zoneId);
        SettlementLeaderManager.despawnForServerLevel(level, zoneId);
        SettlementCitizenManager.despawnForServerLevel(level, zoneId);
        discardStraySettlementNpcs(level, zoneId);

        if (queuedCount == 0 && !hasActiveRunningJobInZone(zoneId) && !CityBuildQueueManager.hasActiveRunningJobInZone(zoneId)) {
            BoundingBox bounds = zoneOpt.map(CivicZoneRecord::cubeBounds).orElse(null);
            BuilderNpcManager.discardAllBuildersForZone(
                    BuilderNpcManager.BuilderWorld.fromServerLevel(level), zoneId, bounds);
        }

        if (anchorPos != null && level.isLoaded(anchorPos)) {
            Block existingBlock = level.getBlockState(anchorPos).getBlock();
            if (existingBlock instanceof CharterStoneBlock || existingBlock instanceof CityPlannerBlock) {
                level.setBlock(anchorPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        BlockPos scan = anchorPos.offset(dx, dy, dz);
                        if (level.isLoaded(scan)
                                && level.getBlockState(scan).getBlock() instanceof InformationPodiumBlock
                                && level.getBlockEntity(scan) instanceof InformationPodiumBlockEntity pbe
                                && zoneId.equals(pbe.getBoundZoneId())) {
                            level.setBlock(scan, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                        }
                    }
                }
            }
        }
        return queuedCount;
    }

    public static void finalizeCityDemolition(
            ServerLevel level,
            @Nullable UUID zoneId,
            @Nullable BlockPos plannerPos
    ) {
        if (level == null || zoneId == null || level.getServer() == null) {
            return;
        }
        MinecraftServer server = level.getServer();
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(server);
        CharterSavedData settlementData = CharterSavedData.get(server);
        Optional<CivicZoneRecord> zoneOpt = zoneData.getById(zoneId);
        BoundingBox zoneBounds = zoneOpt.map(CivicZoneRecord::cubeBounds).orElse(null);

        finalizeCityDemolitionData(
                settlementData,
                zoneData,
                zoneId,
                SettlementLeaderManager.LeaderWorld.fromServerLevel(level),
                SettlementGarrisonManager.GarrisonWorld.fromServerLevel(level),
                SettlementCitizenManager.CitizenWorld.fromServerLevel(level)
        );
        discardStraySettlementNpcs(level, zoneId);
        com.ariesninja.charterwright.raid.SettlementRaidManager.clearZoneRaidAndRepairState(level, zoneId);
        BuilderNpcManager.discardAllBuildersForZone(
                BuilderNpcManager.BuilderWorld.fromServerLevel(level), zoneId, zoneBounds);
        ActiveReservationTracker.release(level.dimension(), zoneId);

        BlockPos resolvedPlanner = plannerPos != null
                ? plannerPos
                : zoneOpt.map(CivicZoneRecord::charterStonePos).orElse(null);
        if (resolvedPlanner != null && level.isLoaded(resolvedPlanner)
                && level.getBlockEntity(resolvedPlanner) instanceof CityPlannerBlockEntity cityBe) {
            cityBe.resetAfterDemolition();
        }

        SyncCivicGuiStatePayload syncPayload = SyncCivicGuiStatePayload.captureForDimension(level);
        for (ServerPlayer player : level.players()) {
            PacketDistributor.sendToPlayer(player, syncPayload);
        }
    }

    /**
     * Pure/unit-testable cleanup of city SavedData entries, NPC rosters, and world NPC handles
     * so zone overlap checks treat the demolished site as completely free open land.
     */
    public static void finalizeCityDemolitionData(
            CharterSavedData settlementData,
            CharterZoneSavedData zoneData,
            @Nullable UUID zoneId,
            @Nullable SettlementLeaderManager.LeaderWorld leaderWorld,
            @Nullable SettlementGarrisonManager.GarrisonWorld garrisonWorld,
            @Nullable SettlementCitizenManager.CitizenWorld citizenWorld
    ) {
        if (zoneId == null) {
            return;
        }
        if (zoneData != null) {
            if (garrisonWorld != null) {
                SettlementGarrisonManager.despawnGarrison(garrisonWorld, zoneData, zoneId);
            } else {
                zoneData.removeGarrison(zoneId);
            }
            if (leaderWorld != null) {
                SettlementLeaderManager.despawnLeader(leaderWorld, zoneData, zoneId);
            } else {
                zoneData.removeLeader(zoneId);
            }
            if (citizenWorld != null) {
                SettlementCitizenManager.despawnCitizens(citizenWorld, zoneData, zoneId);
            } else {
                zoneData.removeCitizenRoster(zoneId);
            }
            zoneData.removeZone(zoneId);
            zoneData.clearDemolishing(zoneId);
        }
        if (settlementData != null) {
            settlementData.remove(zoneId);
        }
    }

    private static void discardStraySettlementNpcs(ServerLevel level, UUID settlementId) {
        for (SettlementLeaderEntity leader : level.getEntities(
                CWEntities.SETTLEMENT_LEADER.get(),
                e -> e.isAlive() && settlementId.equals(e.getSettlementId()))) {
            leader.discard();
        }
        for (GuardNpcEntity guard : level.getEntities(
                CWEntities.GUARD_NPC.get(),
                e -> e.isAlive() && !e.isManualSpawn() && settlementId.equals(e.getSettlementId()))) {
            guard.discard();
        }
        for (SettlementCitizenEntity citizen : level.getEntities(
                CWEntities.SETTLEMENT_CITIZEN.get(),
                e -> e.isAlive() && settlementId.equals(e.getSettlementId()))) {
            citizen.discard();
        }
        for (SettlerNpcEntity settler : level.getEntities(
                CWEntities.SETTLER_NPC.get(),
                e -> e.isAlive() && settlementId.equals(e.getSettlementId()))) {
            settler.discard();
        }
        String zoneTag = "charterwright_zone:" + settlementId;
        for (Cow cow : level.getEntities(EntityType.COW, e -> e.isAlive() && e.getTags().contains(zoneTag))) {
            cow.discard();
        }
    }

    @SubscribeEvent
    public static void onServerTickPost(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        int budget = ServerHealthMonitor.getEffectiveBlocksPerTick();
        tick(dim -> {
            ServerLevel level = server.getLevel(dim);
            return level == null ? null : EngineWorld.fromServerLevel(level);
        }, budget);
    }

    public static void tick(
            @Nullable java.util.function.Function<ResourceKey<Level>, EngineWorld> worldLookup,
            int blocksPerTick
    ) {
        if (worldLookup == null) {
            return;
        }
        int budget = Math.max(1, blocksPerTick);
        synchronized (LOCK) {
            if (JOBS.isEmpty()) {
                return;
            }
            Map<UUID, List<BlockPos>> targetsByZone = new LinkedHashMap<>();
            Map<UUID, EngineWorld> worldsByZone = new LinkedHashMap<>();
            Map<UUID, UUID> ownersByZone = new LinkedHashMap<>();

            Iterator<ActiveZoneJob> it = JOBS.iterator();
            while (it.hasNext() && budget > 0) {
                ActiveZoneJob job = it.next();
                EngineWorld world = worldLookup.apply(job.dimension);
                if (world == null) {
                    continue;
                }
                budget = advanceJob(job, world, budget);
                ZoneStructureStatus afterStatus = job.structure.status();
                if (afterStatus == ZoneStructureStatus.COMPLETED
                        || afterStatus == ZoneStructureStatus.CANCELLED) {
                    ActiveReservationTracker.release(job.dimension, job.structure.structureId());
                    it.remove();
                    if (!hasMoreJobsInZone(job.zone.zoneId())) {
                        targetsByZone.remove(job.zone.zoneId());
                        world.releaseVirtualBuilders(job.zone.zoneId());
                        if (afterStatus == ZoneStructureStatus.CANCELLED && job.cityDemolitionJob) {
                            world.onCityDemolitionCompleted(job.zone);
                        } else if (afterStatus == ZoneStructureStatus.CANCELLED && job.zone.singleBuildingCommandMode()) {
                            world.onSingleBuildingDeconstructed(job.zone);
                        }
                    }
                } else if (afterStatus == ZoneStructureStatus.SITE_PREP
                        || afterStatus == ZoneStructureStatus.BUILDING
                        || afterStatus == ZoneStructureStatus.DECONSTRUCTING) {
                    BlockPos target = job.currentTargetPos();
                    if (target != null) {
                        targetsByZone.computeIfAbsent(job.zone.zoneId(), k -> new ArrayList<>()).add(target);
                        worldsByZone.put(job.zone.zoneId(), world);
                        ownersByZone.put(job.zone.zoneId(), job.zone.ownerUuid());
                    }
                }
            }

            int visibleCap = Config.getMaxVisibleBuilders();
            for (Map.Entry<UUID, List<BlockPos>> entry : targetsByZone.entrySet()) {
                UUID zId = entry.getKey();
                EngineWorld world = worldsByZone.get(zId);
                if (world != null) {
                    world.syncVirtualBuilders(zId, entry.getValue(), visibleCap, ownersByZone.get(zId));
                }
            }
        }
    }

    private static int advanceJob(ActiveZoneJob job, EngineWorld world, int budgetRemaining) {
        ZoneStructureStatus status = job.structure.status();
        if (status == ZoneStructureStatus.DECONSTRUCTING) {
            while (budgetRemaining > 0 && job.deconstructIndex < job.deconstructPositions.size()) {
                BlockPos pos = job.deconstructPositions.get(job.deconstructIndex);
                if (!world.isLoaded(pos)) {
                    break;
                }
                if (world.isInWorldBounds(pos)) {
                    BlockState live = world.getBlockState(pos);
                    if (!live.isAir() && !StructuralSanitizer.isProtectedCoreBlock(live)) {
                        world.setBlock(pos, Blocks.AIR.defaultBlockState());
                    }
                }
                job.deconstructIndex++;
                budgetRemaining--;
            }
            if (job.deconstructIndex >= job.deconstructPositions.size()) {
                if (!job.structure.creativeMode() && !job.refunded) {
                    refundSurvivalMaterials(job, world);
                    job.refunded = true;
                }
                job.structure = job.structure.withStatusAndProgress(
                        ZoneStructureStatus.CANCELLED, job.deconstructIndex, job.deconstructPositions.size());
                if (!job.cityDemolitionJob) {
                    world.syncSavedData(job.zone, job.structure);
                }
            } else {
                job.structure = job.structure.withStatusAndProgress(
                        ZoneStructureStatus.DECONSTRUCTING, job.deconstructIndex, job.deconstructPositions.size());
                if (!job.cityDemolitionJob) {
                    world.syncSavedData(job.zone, job.structure);
                }
            }
            return budgetRemaining;
        }

        if (status == ZoneStructureStatus.SITE_PREP) {
            while (budgetRemaining > 0 && job.sitePrepIndex < job.sitePrepOps.size()) {
                SitePrepOp op = job.sitePrepOps.get(job.sitePrepIndex);
                BlockPos pos = op.pos();
                if (!world.isLoaded(pos)) {
                    break;
                }
                if (world.isInWorldBounds(pos)
                        && !pos.equals(job.zone.charterStonePos())
                        && !pos.equals(job.zone.controllerPos())
                        && !StructuralSanitizer.isProtectedFromSitePrep(world.getBlockState(pos), world.hasBlockEntity(pos))) {
                    world.setBlock(pos, op.targetState());
                }
                job.sitePrepIndex++;
                budgetRemaining--;
            }
            if (job.sitePrepIndex >= job.sitePrepOps.size()) {
                job.structure = job.structure.withStatusAndProgress(
                        ZoneStructureStatus.BUILDING, 0, job.primaryBlocks.size() + job.secondaryBlocks.size());
                world.syncSavedData(job.zone, job.structure);
            }
            return budgetRemaining;
        }

        int total = job.primaryBlocks.size() + job.secondaryBlocks.size();
        if (status == ZoneStructureStatus.WAITING_FOR_RESOURCES) {
            if (--job.retryCooldownTicks > 0) {
                return budgetRemaining;
            }
            job.retryCooldownTicks = ConstructionControllerBlockEntity.RESOURCE_RETRY_INTERVAL_TICKS;
            PlacedBlock next = peekBuildBlock(job);
            if (next == null) {
                finishBuildJob(job, world, total);
                return budgetRemaining;
            }
            Optional<MaterialRequirement> reqOpt = BlueprintMaterialCalculator.resolveBlockRequirement(next.state());
            List<IItemHandler> handlers = world.getZoneInventories(job.zone.controllerPos());
            if (job.structure.creativeMode()
                    || reqOpt.isEmpty()
                    || SupplyInventoryService.countAvailable(handlers, reqOpt.get().item()) >= reqOpt.get().count()) {
                job.structure = job.structure.withStatusAndProgress(ZoneStructureStatus.BUILDING, job.cursorIndex, total);
                world.syncSavedData(job.zone, job.structure);
            }
            return budgetRemaining;
        }

        if (status == ZoneStructureStatus.BUILDING || status == ZoneStructureStatus.QUEUED) {
            List<IItemHandler> handlers = job.structure.creativeMode()
                    ? List.of()
                    : world.getZoneInventories(job.zone.controllerPos());

            while (budgetRemaining > 0 && job.cursorIndex < total) {
                PlacedBlock next = peekBuildBlock(job);
                if (next == null) {
                    break;
                }
                BlockPos targetPos = job.structure.worldOrigin().offset(next.relativePos());
                if (!world.isLoaded(targetPos)) {
                    break;
                }
                Optional<MaterialRequirement> reqOpt = BlueprintMaterialCalculator.resolveBlockRequirement(next.state());
                if (!job.structure.creativeMode() && reqOpt.isPresent()) {
                    MaterialRequirement req = reqOpt.get();
                    if (!SupplyInventoryService.tryConsumeSingleItem(handlers, req.item(), req.count())) {
                        job.structure = job.structure.withStatusAndProgress(
                                ZoneStructureStatus.WAITING_FOR_RESOURCES, job.cursorIndex, total);
                        job.retryCooldownTicks = ConstructionControllerBlockEntity.RESOURCE_RETRY_INTERVAL_TICKS;
                        world.syncSavedData(job.zone, job.structure);
                        return budgetRemaining;
                    }
                    job.consumedMaterials.merge(req.item(), req.count(), Integer::sum);
                }

                world.setBlock(targetPos, next.state());
                job.cursorIndex++;
                budgetRemaining--;
            }

            if (job.cursorIndex >= total) {
                finishBuildJob(job, world, total);
            } else {
                job.structure = job.structure.withStatusAndProgress(ZoneStructureStatus.BUILDING, job.cursorIndex, total)
                        .withConsumedMaterials(job.consumedMaterials);
                world.syncSavedData(job.zone, job.structure);
            }
        }
        return budgetRemaining;
    }

    private static void finishBuildJob(ActiveZoneJob job, EngineWorld world, int total) {
        job.structure = job.structure.withStatusAndProgress(ZoneStructureStatus.COMPLETED, total, total)
                .withConsumedMaterials(job.consumedMaterials);
        world.syncSavedData(job.zone, job.structure);
        world.onStructureCompleted(job.zone, job.structure, job.transformedBlueprint);
    }

    private static void refundSurvivalMaterials(ActiveZoneJob job, EngineWorld world) {
        if (job.consumedMaterials.isEmpty()) {
            return;
        }
        List<IItemHandler> inventories = world.getZoneInventories(job.zone.controllerPos());
        BlockPos dropPos = job.zone.controllerPos() != null ? job.zone.controllerPos() : job.zone.charterStonePos();

        for (Map.Entry<Item, Integer> entry : job.consumedMaterials.entrySet()) {
            Item item = entry.getKey();
            int remaining = entry.getValue() != null ? entry.getValue() : 0;
            if (item == Items.AIR || remaining <= 0) {
                continue;
            }
            int maxStackSize = Math.max(1, new ItemStack(item).getMaxStackSize());
            while (remaining > 0) {
                int batch = Math.min(remaining, maxStackSize);
                ItemStack toReturn = new ItemStack(item, batch);
                for (IItemHandler handler : inventories) {
                    toReturn = ItemHandlerHelper.insertItemStacked(handler, toReturn, false);
                    if (toReturn.isEmpty()) {
                        break;
                    }
                }
                if (!toReturn.isEmpty()) {
                    world.dropOverflowStack(dropPos, toReturn);
                }
                remaining -= batch;
            }
        }
    }

    @Nullable
    private static PlacedBlock peekBuildBlock(ActiveZoneJob job) {
        if (job.cursorIndex < job.primaryBlocks.size()) {
            return job.primaryBlocks.get(job.cursorIndex);
        }
        int secIdx = job.cursorIndex - job.primaryBlocks.size();
        if (secIdx >= 0 && secIdx < job.secondaryBlocks.size()) {
            return job.secondaryBlocks.get(secIdx);
        }
        return null;
    }

    private static boolean hasMoreJobsInZone(UUID zoneId) {
        for (ActiveZoneJob job : JOBS) {
            if (job.zoneId().equals(zoneId)
                    && job.structure.status() != ZoneStructureStatus.COMPLETED
                    && job.structure.status() != ZoneStructureStatus.CANCELLED) {
                return true;
            }
        }
        return false;
    }

    public static boolean isJobActivelyRunning(@Nullable UUID zoneId, @Nullable UUID jobId) {
        if (zoneId == null && jobId == null) {
            return false;
        }
        synchronized (LOCK) {
            for (ActiveZoneJob job : JOBS) {
                ZoneStructureStatus status = job.structure.status();
                if (status != ZoneStructureStatus.SITE_PREP
                        && status != ZoneStructureStatus.BUILDING
                        && status != ZoneStructureStatus.DECONSTRUCTING) {
                    continue;
                }
                boolean zoneMatches = zoneId != null && job.zoneId().equals(zoneId);
                boolean jobMatches = jobId != null
                        && (job.structure.structureId().equals(jobId) || job.zoneId().equals(jobId));
                if (jobId != null ? (jobMatches && (zoneId == null || zoneMatches)) : zoneMatches) {
                    return true;
                }
            }
            return false;
        }
    }

    public static boolean hasActiveRunningJobInZone(@Nullable UUID zoneId) {
        return zoneId != null && isJobActivelyRunning(zoneId, null);
    }

    public static List<ActiveZoneJob> activeJobs() {
        synchronized (LOCK) {
            return List.copyOf(JOBS);
        }
    }

    public static void clearAll() {
        synchronized (LOCK) {
            for (ActiveZoneJob job : JOBS) {
                ActiveReservationTracker.release(job.dimension, job.structure.structureId());
            }
            JOBS.clear();
        }
    }
}
