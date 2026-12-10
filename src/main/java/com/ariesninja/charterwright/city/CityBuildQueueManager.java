package com.ariesninja.charterwright.city;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TemplateRegistry.PlacedBlock;
import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity.SitePrepOp;
import com.ariesninja.charterwright.blueprint.BlueprintTransformer;
import com.ariesninja.charterwright.blueprint.PaletteRemapper;
import com.ariesninja.charterwright.engine.ActiveReservationTracker;
import com.ariesninja.charterwright.engine.ExteriorPolishPlanner;
import com.ariesninja.charterwright.engine.PlacementSorter;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.ariesninja.charterwright.entity.BuilderNpcEntity;
import com.ariesninja.charterwright.entity.BuilderState;
import com.ariesninja.charterwright.entity.BuilderWorkStage;
import com.ariesninja.charterwright.entity.SettlementPopulationCoordinator;
import com.ariesninja.charterwright.registry.CWEntities;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Executes multi-lot city construction in ordered stages:
 * {@code SITE_PREP -> ROADS_AND_LAMPS -> CORE_LANDMARKS -> SECONDARY_BUILDINGS -> COMPLETED},
 * enforcing a per-tick block budget and a configurable concurrent Builder NPC cap.
 */
@EventBusSubscriber(modid = Charterwright.MODID)
public final class CityBuildQueueManager {

    public interface CityTickWorld {
        ResourceKey<Level> dimension();

        boolean isLoaded(BlockPos pos);

        boolean isInWorldBounds(BlockPos pos);

        BlockState getBlockState(BlockPos pos);

        boolean hasBlockEntity(BlockPos pos);

        void setBlock(BlockPos pos, BlockState state);

        default void onLotCompleted(
                ZonedLot lot,
                BlueprintDefinition transformedBlueprint,
                UUID cityJobId,
                @Nullable UUID settlementId
        ) {
        }

        default void syncBuilders(
                UUID cityJobId,
                CityBuildStage stage,
                List<BlockPos> activeTargets,
                int maxConcurrentBuilders,
                @Nullable UUID ownerId,
                @Nullable UUID settlementId
        ) {
        }

        default void releaseBuilders(UUID cityJobId) {
        }

        static CityTickWorld fromServerLevel(ServerLevel level) {
            return new CityTickWorld() {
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
                    level.setBlock(pos, state, Block.UPDATE_ALL);
                }

                @Override
                public void onLotCompleted(
                        ZonedLot lot,
                        BlueprintDefinition transformedBlueprint,
                        UUID cityJobId,
                        @Nullable UUID settlementId
                ) {
                    if (!Config.isExteriorPolishEnabled()) {
                        return;
                    }
                    BoundingBox settlementBounds = null;
                    if (settlementId != null && level.getServer() != null) {
                        Optional<SettlementRecord> settlementOpt =
                                CharterSavedData.get(level.getServer()).getById(settlementId);
                        if (settlementOpt.isPresent()) {
                            SettlementRecord rec = settlementOpt.get();
                            settlementBounds = new BoundingBox(
                                    rec.minX(), level.getMinBuildHeight(), rec.minZ(),
                                    rec.maxX(), level.getMaxBuildHeight() - 1, rec.maxZ()
                            );
                        }
                    }
                    ExteriorPolishPlanner.PolishPlan polishPlan = ExteriorPolishPlanner.planPolish(
                            ExteriorPolishPlanner.PolishWorldView.fromServerLevel(level),
                            lot.footprint(),
                            new BlockPos(Integer.MIN_VALUE, level.getMinBuildHeight(), Integer.MIN_VALUE),
                            lot.facing(),
                            lot.palette(),
                            transformedBlueprint.displayName(),
                            transformedBlueprint.category(),
                            Config.getExteriorPolishConfig(),
                            settlementBounds
                    );
                    ExteriorPolishPlanner.applyToServerLevel(level, polishPlan);

                    if (Config.isAutoSpawnSettlersEnabled()) {
                        UUID lotJobId = UUID.nameUUIDFromBytes(
                                (cityJobId + ":" + lot.lotId()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        SettlementPopulationCoordinator.populateCompletedLot(
                                level,
                                lotJobId,
                                settlementId,
                                lot.worldOrigin(),
                                lot.footprint(),
                                lot.facing(),
                                transformedBlueprint
                        );
                    }
                }

                @Override
                public void syncBuilders(
                        UUID cityJobId,
                        CityBuildStage stage,
                        List<BlockPos> activeTargets,
                        int maxConcurrentBuilders,
                        @Nullable UUID ownerId,
                        @Nullable UUID settlementId
                ) {
                    if (!Config.isBuilderAutoSpawnEnabled() || activeTargets.isEmpty()) {
                        return;
                    }
                    int cap = Math.max(1, maxConcurrentBuilders);
                    List<? extends BuilderNpcEntity> existing = level.getEntities(
                            CWEntities.BUILDER_NPC.get(),
                            entity -> entity.isAlive() && entity.isAssignedTo(cityJobId)
                    );
                    int desiredCount = Math.min(cap, Math.max(1, activeTargets.size()));
                    List<BuilderNpcEntity> roster = new ArrayList<>(existing);

                    while (roster.size() < desiredCount) {
                        BlockPos anchor = activeTargets.get(roster.size() % activeTargets.size());
                        BlockPos spawnPos = BuilderNpcEntity.findSafePerimeterStandPos(
                                BuilderNpcEntity.BlockGridView.fromLevel(level), anchor).orElse(anchor.above());
                        BuilderNpcEntity spawned = CWEntities.BUILDER_NPC.get().create(level);
                        if (spawned == null) {
                            break;
                        }
                        spawned.moveTo(spawnPos.getX() + 0.5D, spawnPos.getY(), spawnPos.getZ() + 0.5D, 0.0F, 0.0F);
                        spawned.assignToWorksite(cityJobId, anchor, ownerId, settlementId);
                        spawned.setBuilderState(BuilderState.WORKING);
                        spawned.setWorkStage(mapWorkStage(stage));
                        level.addFreshEntity(spawned);
                        roster.add(spawned);
                    }

                    for (int i = 0; i < roster.size(); i++) {
                        BuilderNpcEntity builder = roster.get(i);
                        BlockPos target = activeTargets.get(i % activeTargets.size());
                        builder.setWorkStage(mapWorkStage(stage));
                        if (builder.blockPosition().distSqr(target) > 16.0D) {
                            builder.getNavigation().moveTo(target.getX() + 0.5D, target.getY(), target.getZ() + 0.5D, 1.0D);
                        } else {
                            builder.performWorkAnimation(target);
                        }
                    }
                }

                @Override
                public void releaseBuilders(UUID cityJobId) {
                    List<? extends BuilderNpcEntity> assigned = level.getEntities(
                            CWEntities.BUILDER_NPC.get(),
                            entity -> entity.isAlive() && entity.isAssignedTo(cityJobId)
                    );
                    boolean dismiss = Config.isBuilderDismissOnCompletion();
                    for (BuilderNpcEntity builder : assigned) {
                        builder.clearWorksiteAssignment();
                        if (dismiss) {
                            builder.discard();
                        }
                    }
                }
            };
        }

        private static BuilderWorkStage mapWorkStage(CityBuildStage stage) {
            return switch (stage) {
                case SITE_PREP -> BuilderWorkStage.CLEARING;
                case ROADS_AND_LAMPS -> BuilderWorkStage.FOUNDATION;
                case CORE_LANDMARKS, SECONDARY_BUILDINGS -> BuilderWorkStage.BUILDING;
                case COMPLETED, CANCELLED -> BuilderWorkStage.IDLE;
            };
        }
    }

    @FunctionalInterface
    public interface CityTickWorldProvider {
        @Nullable
        CityTickWorld getWorld(ResourceKey<Level> dimension);
    }

    public static final class ActiveLotExecution {
        private final ZonedLot lot;
        private final BlueprintDefinition transformedBlueprint;
        private final List<PlacedBlock> primaryBlocks;
        private final List<PlacedBlock> secondaryBlocks;
        private int primaryIndex = 0;
        private int secondaryIndex = 0;
        private boolean completionNotified = false;

        ActiveLotExecution(ZonedLot lot, BlueprintDefinition transformedBlueprint, PlacementSorter.SortedPasses passes) {
            this.lot = lot;
            this.transformedBlueprint = transformedBlueprint;
            this.primaryBlocks = passes.primaryPass();
            this.secondaryBlocks = passes.secondaryPass();
        }

        public ZonedLot lot() {
            return lot;
        }

        public BlueprintDefinition transformedBlueprint() {
            return transformedBlueprint;
        }

        public int totalBlocks() {
            return primaryBlocks.size() + secondaryBlocks.size();
        }

        public int placedBlocks() {
            return primaryIndex + secondaryIndex;
        }

        public boolean isComplete() {
            return primaryIndex >= primaryBlocks.size() && secondaryIndex >= secondaryBlocks.size();
        }

        @Nullable
        BlockPos currentTargetPos() {
            if (primaryIndex < primaryBlocks.size()) {
                return lot.worldOrigin().offset(primaryBlocks.get(primaryIndex).relativePos()).immutable();
            }
            if (secondaryIndex < secondaryBlocks.size()) {
                return lot.worldOrigin().offset(secondaryBlocks.get(secondaryIndex).relativePos()).immutable();
            }
            return null;
        }
    }

    public static final class ActiveCityJob {
        private final CityLayoutPlan plan;
        private final ResourceKey<Level> dimension;
        private final UUID ownerId;
        private final Optional<UUID> settlementId;
        private final int maxConcurrentBuilders;
        private final List<SitePrepOp> sitePrepOps;
        private final List<RoadNetworkPlanner.RoadBlockOp> roadAndLampOps;
        private final List<ActiveLotExecution> coreLots;
        private final List<ActiveLotExecution> secondaryLots;

        private CityBuildStage stage;
        private int sitePrepIndex = 0;
        private int roadOpIndex = 0;
        private boolean pausedOnUnloadedChunk = false;

        ActiveCityJob(
                CityLayoutPlan plan,
                ResourceKey<Level> dimension,
                UUID ownerId,
                Optional<UUID> settlementId,
                int maxConcurrentBuilders,
                List<SitePrepOp> sitePrepOps,
                List<RoadNetworkPlanner.RoadBlockOp> roadAndLampOps,
                List<ActiveLotExecution> coreLots,
                List<ActiveLotExecution> secondaryLots
        ) {
            this.plan = plan;
            this.dimension = dimension;
            this.ownerId = ownerId;
            this.settlementId = settlementId;
            this.maxConcurrentBuilders = Math.max(1, maxConcurrentBuilders);
            this.sitePrepOps = List.copyOf(sitePrepOps);
            this.roadAndLampOps = List.copyOf(roadAndLampOps);
            this.coreLots = List.copyOf(coreLots);
            this.secondaryLots = List.copyOf(secondaryLots);
            this.stage = !this.sitePrepOps.isEmpty()
                    ? CityBuildStage.SITE_PREP
                    : (!this.roadAndLampOps.isEmpty()
                    ? CityBuildStage.ROADS_AND_LAMPS
                    : (!this.coreLots.isEmpty()
                    ? CityBuildStage.CORE_LANDMARKS
                    : (!this.secondaryLots.isEmpty()
                    ? CityBuildStage.SECONDARY_BUILDINGS
                    : CityBuildStage.COMPLETED)));
        }

        public UUID cityJobId() {
            return plan.cityJobId();
        }

        public CityLayoutPlan plan() {
            return plan;
        }

        public ResourceKey<Level> dimension() {
            return dimension;
        }

        public CityBuildStage stage() {
            return stage;
        }

        public int maxConcurrentBuilders() {
            return maxConcurrentBuilders;
        }

        public boolean isPausedOnUnloadedChunk() {
            return pausedOnUnloadedChunk;
        }

        public int totalOps() {
            int total = sitePrepOps.size() + roadAndLampOps.size();
            for (ActiveLotExecution lot : coreLots) {
                total += lot.totalBlocks();
            }
            for (ActiveLotExecution lot : secondaryLots) {
                total += lot.totalBlocks();
            }
            return total;
        }

        public int completedOps() {
            int done = sitePrepIndex + roadOpIndex;
            for (ActiveLotExecution lot : coreLots) {
                done += lot.placedBlocks();
            }
            for (ActiveLotExecution lot : secondaryLots) {
                done += lot.placedBlocks();
            }
            return done;
        }

        public double progressPercent() {
            int total = totalOps();
            return total == 0 ? 100.0D : (100.0D * completedOps()) / total;
        }

        public List<ActiveLotExecution> coreLots() {
            return coreLots;
        }

        public List<ActiveLotExecution> secondaryLots() {
            return secondaryLots;
        }
    }

    private static final Object CITY_LOCK = new Object();
    private static final Deque<ActiveCityJob> CITY_QUEUE = new ArrayDeque<>();

    private CityBuildQueueManager() {
    }

    public record CityLaunchResult(
            boolean success,
            @Nullable ActiveCityJob job,
            @Nullable CityLayoutPlan plan,
            String message
    ) {
        public static CityLaunchResult ok(ActiveCityJob job, String message) {
            return new CityLaunchResult(true, job, job.plan(), message);
        }

        public static CityLaunchResult fail(String message) {
            return new CityLaunchResult(false, null, null, message);
        }
    }

    public static CityLaunchResult planAndLaunchCity(
            ServerLevel level,
            BlockPos centerOrigin,
            @Nullable UUID actorUuid,
            CityPreset preset,
            CityLayoutPlanner.PlanningOptions options,
            @Nullable String customPlanName
    ) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(centerOrigin, "centerOrigin");
        Objects.requireNonNull(preset, "preset");
        Objects.requireNonNull(options, "options");

        CharterSavedData settlementData = level.getServer() != null ? CharterSavedData.get(level.getServer()) : null;
        Optional<UUID> settlementId = Optional.empty();
        BoundingBox settlementClamp = null;
        int builderCap = Config.getCityMaxConcurrentBuilders();

        if (settlementData != null) {
            int half = options.maxCityWidth() / 2;
            BoundingBox provisionalBox = new BoundingBox(
                    centerOrigin.getX() - half, centerOrigin.getY() - 8, centerOrigin.getZ() - half,
                    centerOrigin.getX() + half, centerOrigin.getY() + 32, centerOrigin.getZ() + half
            );
            List<SettlementRecord> overlapping = SettlementManager.findAllOverlappingBox(
                    settlementData, level.dimension(), provisionalBox);
            if (overlapping.size() > 1) {
                return CityLaunchResult.fail("City bounds overlap multiple settlements.");
            }
            if (overlapping.size() == 1) {
                SettlementRecord rec = overlapping.getFirst();
                if (actorUuid == null || !rec.isAuthorized(actorUuid)) {
                    return CityLaunchResult.fail(
                            "Territory protected by settlement '" + rec.name()
                                    + "': you are not authorized to build a city here.");
                }
                settlementId = Optional.of(rec.settlementId());
                settlementClamp = new BoundingBox(
                        rec.minX(), level.getMinBuildHeight(), rec.minZ(),
                        rec.maxX(), level.getMaxBuildHeight() - 1, rec.maxZ()
                );
                builderCap = Math.max(1, Math.min(builderCap, rec.tier().configuredMaxConcurrentBuilders()));
            }
        }

        String planTitle = (customPlanName == null || customPlanName.isBlank())
                ? preset.displayName()
                : customPlanName.trim();
        CityLayoutPlan plan = CityLayoutPlanner.planCity(
                centerOrigin,
                planTitle,
                preset,
                options,
                TemplateRegistry.all(),
                settlementClamp
        );

        try {
            ActiveCityJob job = enqueue(
                    plan,
                    level.dimension(),
                    actorUuid != null ? actorUuid : new UUID(0L, 0L),
                    settlementId,
                    StructuralSanitizer.WorldView.fromServerLevel(level),
                    TemplateRegistry.all(),
                    builderCap
            );
            return CityLaunchResult.ok(job, String.format(
                    "[Charterwright] Started city '%s' (%s): %d zoned lots, %d road blocks, %d lamp blocks (max %d concurrent builders).",
                    plan.presetName(),
                    plan.palette().displayName(),
                    plan.lots().size(),
                    plan.roadNetwork().roadBlocks().size(),
                    plan.roadNetwork().lampBlocks().size(),
                    job.maxConcurrentBuilders()
            ));
        } catch (RuntimeException ex) {
            return CityLaunchResult.fail("[Charterwright] Cannot launch city: " + ex.getMessage());
        }
    }

    public static ActiveCityJob enqueue(
            CityLayoutPlan plan,
            ResourceKey<Level> dimension,
            UUID ownerId,
            Optional<UUID> settlementId,
            StructuralSanitizer.WorldView worldView,
            @Nullable Map<ResourceLocation, BlueprintDefinition> templateCatalog,
            int maxConcurrentBuilders
    ) {
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(settlementId, "settlementId");
        Objects.requireNonNull(worldView, "worldView");

        if (!worldView.isWithinWorldBorder(plan.cityBounds())) {
            throw new IllegalStateException("Planned city bounds extend outside the world border.");
        }
        if (!worldView.hasChunksAt(plan.cityBounds())) {
            throw new IllegalStateException("Target city area contains unloaded chunks.");
        }

        Map<ResourceLocation, BlueprintDefinition> catalog =
                (templateCatalog != null && !templateCatalog.isEmpty())
                        ? templateCatalog
                        : TemplateRegistry.all();

        synchronized (CITY_LOCK) {
            if (!ActiveReservationTracker.reserve(dimension, plan.cityJobId(), plan.cityBounds())) {
                throw new IllegalStateException(
                        "Cannot start city build: target area overlaps an active build reservation.");
            }

            List<SitePrepOp> sitePrepOps = Config.isAutoClearTerrainEnabled()
                    ? RoadNetworkPlanner.planCorridorAndLotSitePrep(
                            worldView,
                            plan.centerOrigin(),
                            plan.roadNetwork().corridorCells(),
                            plan.lots(),
                            Config.getMaxFoundationFillDepth(),
                            Config.getFoundationFillBlockState()
                    )
                    : List.of();

            List<RoadNetworkPlanner.RoadBlockOp> roadOps = plan.roadNetwork().allOrderedOps();

            List<ActiveLotExecution> coreLots = new ArrayList<>();
            List<ActiveLotExecution> secondaryLots = new ArrayList<>();
            for (ZonedLot lot : plan.lots()) {
                BlueprintDefinition base = catalog.get(lot.templateId());
                if (base == null) {
                    base = TemplateRegistry.get(lot.templateId()).orElse(null);
                }
                if (base == null) {
                    continue;
                }
                BlueprintDefinition themed = PaletteRemapper.apply(base, lot.palette());
                Rotation rot = BlueprintTransformer.rotationForFacing(themed.defaultFacing(), lot.facing());
                BlueprintDefinition transformed = BlueprintTransformer.transform(themed, rot, Mirror.NONE);
                List<PlacedBlock> placeable = transformed.blocks().entrySet().stream()
                        .filter(e -> !e.getValue().isAir())
                        .map(e -> new PlacedBlock(e.getKey(), e.getValue()))
                        .toList();
                PlacementSorter.SortedPasses passes = PlacementSorter.partition(placeable);
                ActiveLotExecution exec = new ActiveLotExecution(lot, transformed, passes);
                if (lot.buildStage() == CityBuildStage.CORE_LANDMARKS) {
                    coreLots.add(exec);
                } else {
                    secondaryLots.add(exec);
                }
            }

            ActiveCityJob job = new ActiveCityJob(
                    plan,
                    dimension,
                    ownerId,
                    settlementId,
                    Math.max(1, maxConcurrentBuilders),
                    sitePrepOps,
                    roadOps,
                    coreLots,
                    secondaryLots
            );
            CITY_QUEUE.addLast(job);
            return job;
        }
    }

    @SubscribeEvent
    public static void onServerTickPost(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        tick(dimension -> {
            ServerLevel level = server.getLevel(dimension);
            return level == null ? null : CityTickWorld.fromServerLevel(level);
        }, Config.getCityBlocksPerTick());
    }

    public static void tick(@Nullable CityTickWorldProvider worldProvider, int blocksPerTick) {
        if (worldProvider == null) {
            return;
        }
        int budget = Math.max(1, blocksPerTick);
        synchronized (CITY_LOCK) {
            if (CITY_QUEUE.isEmpty()) {
                return;
            }
            Iterator<ActiveCityJob> it = CITY_QUEUE.iterator();
            while (it.hasNext() && budget > 0) {
                ActiveCityJob job = it.next();
                CityTickWorld world = worldProvider.getWorld(job.dimension);
                if (world == null) {
                    continue;
                }
                budget = advanceCityJob(job, world, budget);
                if (job.stage.isTerminal()) {
                    ActiveReservationTracker.release(job.dimension, job.cityJobId());
                    world.releaseBuilders(job.cityJobId());
                    it.remove();
                }
            }
        }
    }

    private static int advanceCityJob(ActiveCityJob job, CityTickWorld world, int budgetRemaining) {
        job.pausedOnUnloadedChunk = false;

        if (job.stage == CityBuildStage.SITE_PREP) {
            while (budgetRemaining > 0 && job.sitePrepIndex < job.sitePrepOps.size()) {
                SitePrepOp op = job.sitePrepOps.get(job.sitePrepIndex);
                BlockPos targetPos = op.pos();
                if (!world.isLoaded(targetPos)) {
                    job.pausedOnUnloadedChunk = true;
                    return budgetRemaining;
                }
                if (world.isInWorldBounds(targetPos)
                        && !targetPos.equals(job.plan.centerOrigin())
                        && !StructuralSanitizer.isProtectedFromSitePrep(
                                world.getBlockState(targetPos), world.hasBlockEntity(targetPos))) {
                    world.setBlock(targetPos, op.targetState());
                }
                job.sitePrepIndex++;
                budgetRemaining--;
            }
            if (job.sitePrepIndex >= job.sitePrepOps.size()) {
                advancePastSitePrep(job);
            } else if (job.sitePrepIndex < job.sitePrepOps.size()) {
                world.syncBuilders(
                        job.cityJobId(),
                        CityBuildStage.SITE_PREP,
                        List.of(job.sitePrepOps.get(job.sitePrepIndex).pos()),
                        job.maxConcurrentBuilders,
                        job.ownerId,
                        job.settlementId.orElse(null)
                );
            }
            return budgetRemaining;
        }

        if (job.stage == CityBuildStage.ROADS_AND_LAMPS) {
            while (budgetRemaining > 0 && job.roadOpIndex < job.roadAndLampOps.size()) {
                RoadNetworkPlanner.RoadBlockOp op = job.roadAndLampOps.get(job.roadOpIndex);
                BlockPos targetPos = op.pos();
                if (!world.isLoaded(targetPos)) {
                    job.pausedOnUnloadedChunk = true;
                    return budgetRemaining;
                }
                if (world.isInWorldBounds(targetPos)
                        && !targetPos.equals(job.plan.centerOrigin())
                        && !StructuralSanitizer.isProtectedFromSitePrep(
                                world.getBlockState(targetPos), world.hasBlockEntity(targetPos))) {
                    world.setBlock(targetPos, op.state());
                }
                job.roadOpIndex++;
                budgetRemaining--;
            }
            if (job.roadOpIndex >= job.roadAndLampOps.size()) {
                advancePastRoads(job);
            } else {
                world.syncBuilders(
                        job.cityJobId(),
                        CityBuildStage.ROADS_AND_LAMPS,
                        List.of(job.roadAndLampOps.get(job.roadOpIndex).pos()),
                        job.maxConcurrentBuilders,
                        job.ownerId,
                        job.settlementId.orElse(null)
                );
            }
            return budgetRemaining;
        }

        if (job.stage == CityBuildStage.CORE_LANDMARKS) {
            budgetRemaining = executeLotPool(job, job.coreLots, world, budgetRemaining);
            if (allLotsComplete(job.coreLots)) {
                job.stage = job.secondaryLots.isEmpty() ? CityBuildStage.COMPLETED : CityBuildStage.SECONDARY_BUILDINGS;
            }
            return budgetRemaining;
        }

        if (job.stage == CityBuildStage.SECONDARY_BUILDINGS) {
            budgetRemaining = executeLotPool(job, job.secondaryLots, world, budgetRemaining);
            if (allLotsComplete(job.secondaryLots)) {
                job.stage = CityBuildStage.COMPLETED;
            }
            return budgetRemaining;
        }

        return budgetRemaining;
    }

    private static int executeLotPool(
            ActiveCityJob job,
            List<ActiveLotExecution> pool,
            CityTickWorld world,
            int budgetRemaining
    ) {
        List<ActiveLotExecution> activeWave = new ArrayList<>(job.maxConcurrentBuilders);
        for (ActiveLotExecution lot : pool) {
            if (!lot.isComplete()) {
                activeWave.add(lot);
                if (activeWave.size() >= job.maxConcurrentBuilders) {
                    break;
                }
            }
        }
        if (activeWave.isEmpty()) {
            return budgetRemaining;
        }

        List<BlockPos> builderTargets = new ArrayList<>(activeWave.size());
        for (ActiveLotExecution lot : activeWave) {
            BlockPos target = lot.currentTargetPos();
            if (target != null) {
                builderTargets.add(target);
            }
        }
        if (!builderTargets.isEmpty()) {
            world.syncBuilders(
                    job.cityJobId(),
                    job.stage,
                    builderTargets,
                    job.maxConcurrentBuilders,
                    job.ownerId,
                    job.settlementId.orElse(null)
            );
        }

        boolean madeProgress = true;
        while (budgetRemaining > 0 && madeProgress) {
            madeProgress = false;
            for (ActiveLotExecution lot : activeWave) {
                if (budgetRemaining <= 0 || lot.isComplete()) {
                    continue;
                }
                if (!placeSingleLotBlock(job, lot, world)) {
                    if (job.pausedOnUnloadedChunk) {
                        return budgetRemaining;
                    }
                    continue;
                }
                budgetRemaining--;
                madeProgress = true;

                if (lot.isComplete() && !lot.completionNotified) {
                    lot.completionNotified = true;
                    world.onLotCompleted(
                            lot.lot(),
                            lot.transformedBlueprint(),
                            job.cityJobId(),
                            job.settlementId.orElse(null)
                    );
                }
            }
        }
        return budgetRemaining;
    }

    private static boolean placeSingleLotBlock(ActiveCityJob job, ActiveLotExecution lot, CityTickWorld world) {
        PlacedBlock next = null;
        boolean isPrimary = false;
        if (lot.primaryIndex < lot.primaryBlocks.size()) {
            next = lot.primaryBlocks.get(lot.primaryIndex);
            isPrimary = true;
        } else if (lot.secondaryIndex < lot.secondaryBlocks.size()) {
            next = lot.secondaryBlocks.get(lot.secondaryIndex);
        }
        if (next == null) {
            return false;
        }

        BlockPos targetPos = lot.lot.worldOrigin().offset(next.relativePos());
        if (!world.isLoaded(targetPos)) {
            job.pausedOnUnloadedChunk = true;
            return false;
        }
        if (world.isInWorldBounds(targetPos)
                && !targetPos.equals(job.plan.centerOrigin())
                && !StructuralSanitizer.isProtectedFromSitePrep(
                        world.getBlockState(targetPos), world.hasBlockEntity(targetPos))) {
            world.setBlock(targetPos, next.state());
        }
        if (isPrimary) {
            lot.primaryIndex++;
        } else {
            lot.secondaryIndex++;
        }
        return true;
    }

    private static void advancePastSitePrep(ActiveCityJob job) {
        if (!job.roadAndLampOps.isEmpty()) {
            job.stage = CityBuildStage.ROADS_AND_LAMPS;
        } else {
            advancePastRoads(job);
        }
    }

    private static void advancePastRoads(ActiveCityJob job) {
        if (!job.coreLots.isEmpty()) {
            job.stage = CityBuildStage.CORE_LANDMARKS;
        } else if (!job.secondaryLots.isEmpty()) {
            job.stage = CityBuildStage.SECONDARY_BUILDINGS;
        } else {
            job.stage = CityBuildStage.COMPLETED;
        }
    }

    private static boolean allLotsComplete(List<ActiveLotExecution> lots) {
        for (ActiveLotExecution lot : lots) {
            if (!lot.isComplete()) {
                return false;
            }
        }
        return true;
    }

    public static List<ActiveCityJob> activeJobs() {
        synchronized (CITY_LOCK) {
            return List.copyOf(CITY_QUEUE);
        }
    }

    public static int pendingCityCount() {
        synchronized (CITY_LOCK) {
            return CITY_QUEUE.size();
        }
    }

    public static boolean cancelJob(@Nullable UUID cityJobId) {
        if (cityJobId == null) {
            return false;
        }
        synchronized (CITY_LOCK) {
            Iterator<ActiveCityJob> it = CITY_QUEUE.iterator();
            while (it.hasNext()) {
                ActiveCityJob job = it.next();
                if (job.cityJobId().equals(cityJobId)) {
                    job.stage = CityBuildStage.CANCELLED;
                    ActiveReservationTracker.release(job.dimension, job.cityJobId());
                    it.remove();
                    return true;
                }
            }
            return false;
        }
    }

    public static int cancelAll() {
        synchronized (CITY_LOCK) {
            int count = CITY_QUEUE.size();
            for (ActiveCityJob job : CITY_QUEUE) {
                job.stage = CityBuildStage.CANCELLED;
                ActiveReservationTracker.release(job.dimension, job.cityJobId());
            }
            CITY_QUEUE.clear();
            return count;
        }
    }

    public static int cancelAll(MinecraftServer server) {
        List<ActiveCityJob> cancelled = new ArrayList<>();
        synchronized (CITY_LOCK) {
            int count = CITY_QUEUE.size();
            for (ActiveCityJob job : CITY_QUEUE) {
                job.stage = CityBuildStage.CANCELLED;
                ActiveReservationTracker.release(job.dimension, job.cityJobId());
                cancelled.add(job);
            }
            CITY_QUEUE.clear();
            for (ActiveCityJob job : cancelled) {
                if (server != null) {
                    ServerLevel level = server.getLevel(job.dimension);
                    if (level != null) {
                        CityTickWorld.fromServerLevel(level).releaseBuilders(job.cityJobId());
                    }
                }
            }
            return count;
        }
    }

    public static String formatStatusSummary() {
        List<ActiveCityJob> jobs = activeJobs();
        if (jobs.isEmpty()) {
            return "[Charterwright] No active city builds queued.";
        }
        StringBuilder sb = new StringBuilder("[Charterwright] Active City Builds (" + jobs.size() + "):");
        for (ActiveCityJob job : jobs) {
            sb.append(String.format(
                    java.util.Locale.ROOT,
                    "\n - %s | Stage: %s | Progress: %.1f%% (%d/%d ops) | Lots: %d | Max Builders: %d",
                    job.plan().presetName(),
                    job.stage().displayName(),
                    job.progressPercent(),
                    job.completedOps(),
                    job.totalOps(),
                    job.plan().lots().size(),
                    job.maxConcurrentBuilders()
            ));
        }
        return sb.toString();
    }
}
