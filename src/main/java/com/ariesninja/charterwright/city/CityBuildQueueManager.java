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
import com.ariesninja.charterwright.engine.ExteriorDoorwayStairPlanner;
import com.ariesninja.charterwright.engine.ExteriorPolishConfig;
import com.ariesninja.charterwright.engine.ExteriorPolishPlanner;
import com.ariesninja.charterwright.engine.PlacementSorter;
import com.ariesninja.charterwright.engine.ServerHealthMonitor;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.ariesninja.charterwright.engine.ZoneBuildJobEngine;
import com.ariesninja.charterwright.entity.BuilderNpcManager;
import com.ariesninja.charterwright.entity.BuilderWorkStage;
import com.ariesninja.charterwright.entity.SettlementCitizenManager;
import com.ariesninja.charterwright.entity.SettlementLeaderManager;
import com.ariesninja.charterwright.entity.SettlementPopulationCoordinator;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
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

        default void releaseBuilders(UUID zoneId, UUID cityJobId) {
            releaseBuilders(cityJobId);
        }

        default void onCityCompleted(UUID zoneId, UUID cityJobId) {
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
                    boolean isFarm = CityFarmPlanner.isCropFarm(lot.templateId())
                            || CityFarmPlanner.isCattleFarm(lot.templateId());
                    if (!isFarm) {
                        List<RoadNetworkPlanner.RoadBlockOp> doorStairs = ExteriorDoorwayStairPlanner.planDoorwayStairs(
                                StructuralSanitizer.WorldView.fromServerLevel(level),
                                transformedBlueprint,
                                lot.worldOrigin(),
                                lot.palette(),
                                null
                        );
                        List<BlockPos> placedStairs = ExteriorDoorwayStairPlanner.applyToServerLevel(level, doorStairs);
                        if (!placedStairs.isEmpty() && settlementId != null && level.getServer() != null) {
                            CharterZoneSavedData.get(level.getServer())
                                    .appendCityInfrastructureBlocks(settlementId, placedStairs);
                        }
                    }
                    if (Config.isExteriorPolishEnabled() && !isFarm) {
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
                        ExteriorPolishConfig rawPolish = Config.getExteriorPolishConfig();
                        ExteriorPolishPlanner.PolishPlan polishPlan = ExteriorPolishPlanner.planPolish(
                                ExteriorPolishPlanner.PolishWorldView.fromServerLevel(level),
                                lot.footprint(),
                                new BlockPos(Integer.MIN_VALUE, level.getMinBuildHeight(), Integer.MIN_VALUE),
                                lot.facing(),
                                lot.palette(),
                                transformedBlueprint.displayName(),
                                transformedBlueprint.category(),
                                new ExteriorPolishConfig(rawPolish.enabled(), rawPolish.streetlamps(), rawPolish.nameplate(), false),
                                settlementBounds
                        );
                        ExteriorPolishPlanner.applyToServerLevel(level, polishPlan);
                        if (settlementId != null && level.getServer() != null && !polishPlan.isEmpty()) {
                            List<BlockPos> polishPositions = new ArrayList<>();
                            for (ExteriorPolishPlanner.PolishPlacement placement : polishPlan.blocks()) {
                                if (!placement.state().isAir()) {
                                    polishPositions.add(placement.pos());
                                }
                            }
                            if (polishPlan.nameplate() != null) {
                                polishPositions.add(polishPlan.nameplate().pos());
                            }
                            CharterZoneSavedData.get(level.getServer())
                                    .appendCityInfrastructureBlocks(settlementId, polishPositions);
                        }
                    }

                    if (CityFarmPlanner.isCattleFarm(lot.templateId())) {
                        spawnPastureCattle(level, lot, transformedBlueprint, settlementId);
                    }

                    SettlementCitizenManager.onCityLotCompletedForServerLevel(
                            level, settlementId, cityJobId, lot, transformedBlueprint);
                    if (settlementId != null && level.getServer() != null) {
                        CharterSavedData.get(level.getServer()).getById(settlementId)
                                .ifPresent(s -> SettlementLeaderManager.syncForServerLevel(level, s, false));
                    }

                    if (Config.isAutoSpawnSettlersEnabled() && !isFarm) {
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

                private static void spawnPastureCattle(
                        ServerLevel level,
                        ZonedLot lot,
                        BlueprintDefinition transformedBlueprint,
                        @Nullable UUID settlementId
                ) {
                    BoundingBox box = lot.footprint();
                    int citySpan = Math.max(box.getXSpan(), box.getZSpan()) >= 12 ? 112 : (box.getXSpan() >= 11 ? 80 : 48);
                    int desiredCount = CityFarmPlanner.cattleSpawnCountForCityWidth(citySpan);
                    String zoneTag = settlementId != null ? "charterwright_zone:" + settlementId : null;
                    String penTag = encodePenBoundsTag(box);
                    int existing = level.getEntities(EntityType.COW, AABB.of(box).inflate(2.0D), e ->
                            e.isAlive() && (zoneTag == null || e.getTags().contains(zoneTag))).size();
                    int toSpawn = Math.max(0, desiredCount - existing);
                    if (toSpawn <= 0) {
                        return;
                    }
                    List<BlockPos> candidates = resolvePastureSpawnPositions(lot, transformedBlueprint, toSpawn, pos ->
                            level.isLoaded(pos)
                                    && level.getBlockState(pos).isAir()
                                    && level.getBlockState(pos.above()).isAir()
                                    && !level.getBlockState(pos.below()).isAir()
                                    && level.getBlockState(pos.below()).getFluidState().isEmpty());
                    for (int i = 0; i < Math.min(toSpawn, candidates.size()); i++) {
                        Cow cow = EntityType.COW.create(level);
                        if (cow == null) {
                            continue;
                        }
                        BlockPos spawnPos = candidates.get(i);
                        cow.moveTo(spawnPos.getX() + 0.5D, spawnPos.getY(), spawnPos.getZ() + 0.5D, (i * 90.0F) % 360.0F, 0.0F);
                        cow.setPersistenceRequired();
                        cow.addTag("charterwright_pasture_cow");
                        cow.addTag(penTag);
                        if (zoneTag != null) {
                            cow.addTag(zoneTag);
                        }
                        level.addFreshEntity(cow);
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
                    UUID effectiveZoneId = settlementId != null ? settlementId : cityJobId;
                    BoundingBox zoneBounds = resolveZoneBounds(level, effectiveZoneId);
                    BuilderNpcManager.syncZoneBuilders(
                            BuilderNpcManager.BuilderWorld.fromServerLevel(level),
                            effectiveZoneId,
                            cityJobId,
                            zoneBounds,
                            activeTargets,
                            maxConcurrentBuilders,
                            ownerId,
                            mapWorkStage(stage)
                    );
                }

                @Override
                public void releaseBuilders(UUID cityJobId) {
                    releaseBuilders(cityJobId, cityJobId);
                }

                @Override
                public void releaseBuilders(UUID zoneId, UUID cityJobId) {
                    UUID effectiveZoneId = zoneId != null ? zoneId : cityJobId;
                    BuilderNpcManager.BuilderWorld builderWorld = BuilderNpcManager.BuilderWorld.fromServerLevel(level);
                    BuilderNpcManager.releaseOrReassignJobBuilders(
                            builderWorld, effectiveZoneId, cityJobId, null, null, BuilderWorkStage.IDLE);
                    if (!ZoneBuildJobEngine.hasActiveRunningJobInZone(effectiveZoneId)) {
                        BoundingBox zoneBounds = resolveZoneBounds(level, effectiveZoneId);
                        BuilderNpcManager.discardAllBuildersForZone(builderWorld, effectiveZoneId, zoneBounds);
                    }
                }

                @Override
                public void onCityCompleted(UUID zoneId, UUID cityJobId) {
                    if (level.getServer() == null || zoneId == null) {
                        return;
                    }
                    CharterSavedData.get(level.getServer()).getById(zoneId)
                            .ifPresent(s -> SettlementCitizenManager.syncForServerLevel(level, s));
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
        private final List<BlockPos> infrastructureManifest;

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
                List<ActiveLotExecution> secondaryLots,
                List<BlockPos> infrastructureManifest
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
            this.infrastructureManifest = List.copyOf(infrastructureManifest);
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

        public UUID zoneId() {
            return settlementId.orElse(plan.cityJobId());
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

        public List<BlockPos> infrastructureManifest() {
            return infrastructureManifest;
        }
    }

    private static final Object CITY_LOCK = new Object();
    private static final Deque<ActiveCityJob> CITY_QUEUE = new ArrayDeque<>();

    private CityBuildQueueManager() {
    }

    public static List<BlockPos> resolvePastureSpawnPositions(
            ZonedLot lot,
            @Nullable BlueprintDefinition transformedBlueprint,
            int desiredCount,
            java.util.function.Predicate<BlockPos> isOpenStandPos
    ) {
        Objects.requireNonNull(lot, "lot");
        Objects.requireNonNull(isOpenStandPos, "isOpenStandPos");
        int targetCount = Math.max(0, desiredCount);
        if (targetCount == 0) {
            return List.of();
        }
        BoundingBox box = lot.footprint();
        java.util.LinkedHashSet<BlockPos> selected = new java.util.LinkedHashSet<>();

        if (transformedBlueprint != null) {
            List<BlockPos> markers = transformedBlueprint.markers().get("pasture_spawn");
            if (markers != null) {
                for (BlockPos rel : markers) {
                    if (selected.size() >= targetCount) {
                        break;
                    }
                    BlockPos worldPos = lot.worldOrigin().offset(rel).immutable();
                    if (isCowInsidePenInterior(worldPos, box) && isOpenStandPos.test(worldPos)) {
                        selected.add(worldPos);
                    }
                }
            }
        }

        // Prefer positions >= 2 blocks inward from all perimeter fences
        int safeMinX = Math.min(box.maxX() - 1, box.minX() + 2);
        int safeMaxX = Math.max(safeMinX, box.maxX() - 2);
        int safeMinZ = Math.min(box.maxZ() - 1, box.minZ() + 2);
        int safeMaxZ = Math.max(safeMinZ, box.maxZ() - 2);

        if (selected.size() < targetCount) {
            int y = box.minY() + 1;
            for (int z = safeMinZ; z <= safeMaxZ && selected.size() < targetCount; z++) {
                for (int x = safeMinX; x <= safeMaxX && selected.size() < targetCount; x++) {
                    BlockPos candidate = new BlockPos(x, y, z);
                    if (!selected.contains(candidate) && isOpenStandPos.test(candidate)) {
                        boolean spaced = true;
                        for (BlockPos chosen : selected) {
                            if (chosen.distSqr(candidate) < 2.5D) {
                                spaced = false;
                                break;
                            }
                        }
                        if (spaced) {
                            selected.add(candidate);
                        }
                    }
                }
            }
        }

        if (selected.size() < targetCount) {
            int y = box.minY() + 1;
            for (int z = safeMinZ; z <= safeMaxZ && selected.size() < targetCount; z++) {
                for (int x = safeMinX; x <= safeMaxX && selected.size() < targetCount; x++) {
                    BlockPos candidate = new BlockPos(x, y, z);
                    if (!selected.contains(candidate) && isOpenStandPos.test(candidate)) {
                        selected.add(candidate);
                    }
                }
            }
        }

        if (selected.size() < targetCount) {
            int y = box.minY() + 1;
            for (int z = box.minZ() + 1; z <= box.maxZ() - 1 && selected.size() < targetCount; z++) {
                for (int x = box.minX() + 1; x <= box.maxX() - 1 && selected.size() < targetCount; x++) {
                    BlockPos candidate = new BlockPos(x, y, z);
                    if (!selected.contains(candidate) && isOpenStandPos.test(candidate)) {
                        selected.add(candidate);
                    }
                }
            }
        }
        return List.copyOf(selected);
    }

    public static String encodePenBoundsTag(BoundingBox penBounds) {
        return "charterwright_pen:" + penBounds.minX() + "," + penBounds.minY() + "," + penBounds.minZ()
                + "," + penBounds.maxX() + "," + penBounds.maxY() + "," + penBounds.maxZ();
    }

    @Nullable
    public static BoundingBox decodePenBoundsTag(String tag) {
        if (tag == null || !tag.startsWith("charterwright_pen:")) {
            return null;
        }
        String[] parts = tag.substring("charterwright_pen:".length()).split(",");
        if (parts.length != 6) {
            return null;
        }
        try {
            return new BoundingBox(
                    Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]),
                    Integer.parseInt(parts[3]), Integer.parseInt(parts[4]), Integer.parseInt(parts[5])
            );
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    public static boolean isCowInsidePenInterior(@Nullable BlockPos cowPos, @Nullable BoundingBox penBounds) {
        if (cowPos == null || penBounds == null) {
            return false;
        }
        int minX = Math.min(penBounds.maxX() - 1, penBounds.minX() + 2);
        int maxX = Math.max(minX, penBounds.maxX() - 2);
        int minZ = Math.min(penBounds.maxZ() - 1, penBounds.minZ() + 2);
        int maxZ = Math.max(minZ, penBounds.maxZ() - 2);
        return cowPos.getX() >= minX && cowPos.getX() <= maxX
                && cowPos.getZ() >= minZ && cowPos.getZ() <= maxZ
                && cowPos.getY() >= penBounds.minY() && cowPos.getY() <= penBounds.maxY() + 2;
    }

    public static BlockPos computeSafePenInteriorPos(BoundingBox penBounds) {
        int minX = Math.min(penBounds.maxX() - 1, penBounds.minX() + 2);
        int maxX = Math.max(minX, penBounds.maxX() - 2);
        int minZ = Math.min(penBounds.maxZ() - 1, penBounds.minZ() + 2);
        int maxZ = Math.max(minZ, penBounds.maxZ() - 2);
        return new BlockPos((minX + maxX) / 2, penBounds.minY() + 1, (minZ + maxZ) / 2);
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
        builderCap = Math.max(1, Math.min(builderCap, Config.getMaxVisibleBuilders()));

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
                    builderCap,
                    options.maxFoundationDepth()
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
        return enqueue(
                plan,
                dimension,
                ownerId,
                settlementId,
                worldView,
                templateCatalog,
                maxConcurrentBuilders,
                Config.getMaxFoundationFillDepth()
        );
    }

    public static ActiveCityJob enqueue(
            CityLayoutPlan plan,
            ResourceKey<Level> dimension,
            UUID ownerId,
            Optional<UUID> settlementId,
            StructuralSanitizer.WorldView worldView,
            @Nullable Map<ResourceLocation, BlueprintDefinition> templateCatalog,
            int maxConcurrentBuilders,
            int maxFoundationFillDepth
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

            RoadNetworkPlanner.CityTerrainPrepResult prepResult =
                    RoadNetworkPlanner.planCitySitePrepAndGateApproaches(
                            worldView,
                            plan,
                            Config.clampFoundationDepth(maxFoundationFillDepth),
                            Config.getFoundationFillBlockState()
                    );
            List<SitePrepOp> sitePrepOps = Config.isAutoClearTerrainEnabled()
                    ? prepResult.sitePrepOps()
                    : List.of();

            List<RoadNetworkPlanner.RoadBlockOp> combinedRoadOps = new ArrayList<>(
                    plan.roadNetwork().allOrderedOps().size() + prepResult.gateApproachOps().size());
            combinedRoadOps.addAll(plan.roadNetwork().allOrderedOps());
            combinedRoadOps.addAll(prepResult.gateApproachOps());
            List<RoadNetworkPlanner.RoadBlockOp> roadOps = List.copyOf(combinedRoadOps);

            List<ActiveLotExecution> coreLots = new ArrayList<>();
            List<ActiveLotExecution> secondaryLots = new ArrayList<>();
            for (ZonedLot lot : plan.lots()) {
                BlueprintDefinition base = catalog.get(lot.templateId());
                if (base == null) {
                    base = TemplateRegistry.get(lot.templateId())
                            .or(() -> CityFarmPlanner.get(lot.templateId()))
                            .orElse(null);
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

            List<BlockPos> infraManifest = buildOrderedInfrastructureManifest(
                    sitePrepOps, roadOps, plan.centerOrigin());
            int cappedBuilders = Math.max(1, Math.min(maxConcurrentBuilders, Config.getMaxVisibleBuilders()));
            ActiveCityJob job = new ActiveCityJob(
                    plan,
                    dimension,
                    ownerId,
                    settlementId,
                    cappedBuilders,
                    sitePrepOps,
                    roadOps,
                    coreLots,
                    secondaryLots,
                    infraManifest
            );
            CITY_QUEUE.addLast(job);
            return job;
        }
    }

    /**
     * Collects every non-air placed infrastructure position (downward foundations, interior grading,
     * courtyard paving, perimeter walls, corner towers, battlements, 4-way gate stairs/piers, avenues,
     * and streetlamps) ordered top-down with Pass-2 attached props first so demolition clears cleanly
     * with zero floating blocks or item drops.
     */
    public static List<BlockPos> buildOrderedInfrastructureManifest(
            List<SitePrepOp> sitePrepOps,
            List<RoadNetworkPlanner.RoadBlockOp> roadAndLampOps,
            @Nullable BlockPos protectedCenterPos
    ) {
        Map<BlockPos, BlockState> placedByPos = new LinkedHashMap<>();
        if (sitePrepOps != null) {
            for (SitePrepOp op : sitePrepOps) {
                if (op == null || op.pos().equals(protectedCenterPos)) {
                    continue;
                }
                if (op.targetState().isAir()) {
                    placedByPos.remove(op.pos());
                } else {
                    placedByPos.put(op.pos().immutable(), op.targetState());
                }
            }
        }
        if (roadAndLampOps != null) {
            for (RoadNetworkPlanner.RoadBlockOp op : roadAndLampOps) {
                if (op == null || op.pos().equals(protectedCenterPos)) {
                    continue;
                }
                if (op.state().isAir()) {
                    placedByPos.remove(op.pos());
                } else {
                    placedByPos.put(op.pos().immutable(), op.state());
                }
            }
        }
        if (placedByPos.isEmpty()) {
            return List.of();
        }
        List<BlockPos> secondaryTopDown = new ArrayList<>();
        List<BlockPos> primaryTopDown = new ArrayList<>();
        for (Map.Entry<BlockPos, BlockState> entry : placedByPos.entrySet()) {
            if (PlacementSorter.isSecondaryPassBlock(entry.getValue())) {
                secondaryTopDown.add(entry.getKey());
            } else {
                primaryTopDown.add(entry.getKey());
            }
        }
        Comparator<BlockPos> topDown = Comparator
                .<BlockPos>comparingInt(BlockPos::getY).reversed()
                .thenComparingInt(BlockPos::getZ)
                .thenComparingInt(BlockPos::getX);
        secondaryTopDown.sort(topDown);
        primaryTopDown.sort(topDown);

        List<BlockPos> ordered = new ArrayList<>(secondaryTopDown.size() + primaryTopDown.size());
        ordered.addAll(secondaryTopDown);
        ordered.addAll(primaryTopDown);
        return List.copyOf(ordered);
    }

    private static int penContainmentTicks = 0;

    @SubscribeEvent
    public static void onServerTickPost(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        tick(dimension -> {
            ServerLevel level = server.getLevel(dimension);
            return level == null ? null : CityTickWorld.fromServerLevel(level);
        }, ServerHealthMonitor.getEffectiveBlocksPerTick());

        if (++penContainmentTicks >= 40) {
            penContainmentTicks = 0;
            enforceCattlePenContainment(server);
        }
    }

    private static void enforceCattlePenContainment(@Nullable MinecraftServer server) {
        if (server == null) {
            return;
        }
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(server);
        for (ServerLevel level : server.getAllLevels()) {
            ResourceKey<Level> dim = level.dimension();
            for (CivicZoneRecord zone : zoneData.findInDimension(dim)) {
                if (zoneData.isDemolishing(zone.zoneId())) {
                    continue;
                }
                for (com.ariesninja.charterwright.zone.ZoneStructureRecord st : zone.structures()) {
                    if (!st.status().isOccupant() || !CityFarmPlanner.isCattleFarm(st.blueprintId())) {
                        continue;
                    }
                    BoundingBox box = st.bounds();
                    BlockPos anchor = box.getCenter();
                    if (!level.isLoaded(anchor)) {
                        continue;
                    }
                    // Auto-close any left-open pasture fence gates when no player or herder stands in them
                    for (int x = box.minX(); x <= box.maxX(); x++) {
                        for (int z = box.minZ(); z <= box.maxZ(); z++) {
                            if (x != box.minX() && x != box.maxX() && z != box.minZ() && z != box.maxZ()) {
                                continue;
                            }
                            BlockPos gatePos = new BlockPos(x, box.minY() + 1, z);
                            if (level.isLoaded(gatePos)) {
                                BlockState gs = level.getBlockState(gatePos);
                                if (gs.getBlock() instanceof net.minecraft.world.level.block.FenceGateBlock
                                        && gs.hasProperty(net.minecraft.world.level.block.FenceGateBlock.OPEN)
                                        && gs.getValue(net.minecraft.world.level.block.FenceGateBlock.OPEN)) {
                                    AABB gateAabb = new AABB(gatePos).inflate(0.6D);
                                    boolean occupied = !level.getEntitiesOfClass(
                                            net.minecraft.world.entity.LivingEntity.class, gateAabb,
                                            e -> e.isAlive() && !(e instanceof Cow)).isEmpty();
                                    if (!occupied) {
                                        level.setBlock(gatePos,
                                                gs.setValue(net.minecraft.world.level.block.FenceGateBlock.OPEN, false),
                                                Block.UPDATE_ALL);
                                    }
                                }
                            }
                        }
                    }
                    // Keep pen cows safely inside interior pasture bounds
                    String penTag = encodePenBoundsTag(box);
                    AABB search = AABB.of(box).inflate(14.0D);
                    BlockPos safeCenter = computeSafePenInteriorPos(box);
                    for (Cow cow : level.getEntities(EntityType.COW, search,
                            c -> c.isAlive() && (c.getTags().contains(penTag) || c.getTags().contains("charterwright_pasture_cow")))) {
                        BoundingBox cowPen = box;
                        if (!cow.getTags().contains(penTag)) {
                            BoundingBox tagged = null;
                            for (String t : cow.getTags()) {
                                tagged = decodePenBoundsTag(t);
                                if (tagged != null) {
                                    break;
                                }
                            }
                            if (tagged == null || !tagged.equals(box)) {
                                continue;
                            }
                            cowPen = tagged;
                        }
                        if (!isCowInsidePenInterior(cow.blockPosition(), cowPen)) {
                            cow.getNavigation().stop();
                            cow.moveTo(safeCenter.getX() + 0.5D, safeCenter.getY(), safeCenter.getZ() + 0.5D,
                                    cow.getYRot(), cow.getXRot());
                        }
                    }
                }
            }
        }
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
                    world.releaseBuilders(job.zoneId(), job.cityJobId());
                    if (job.stage == CityBuildStage.COMPLETED) {
                        world.onCityCompleted(job.zoneId(), job.cityJobId());
                    }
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
        return cancelJob(null, cityJobId);
    }

    public static boolean cancelJob(@Nullable ServerLevel level, @Nullable UUID cityJobId) {
        if (cityJobId == null) {
            return false;
        }
        ActiveCityJob cancelled = null;
        synchronized (CITY_LOCK) {
            Iterator<ActiveCityJob> it = CITY_QUEUE.iterator();
            while (it.hasNext()) {
                ActiveCityJob job = it.next();
                if (job.cityJobId().equals(cityJobId)) {
                    job.stage = CityBuildStage.CANCELLED;
                    ActiveReservationTracker.release(job.dimension, job.cityJobId());
                    it.remove();
                    cancelled = job;
                    break;
                }
            }
        }
        if (cancelled != null && level != null) {
            CityTickWorld.fromServerLevel(level).releaseBuilders(cancelled.zoneId(), cancelled.cityJobId());
        }
        return cancelled != null;
    }

    public static int cancelJobsForZone(@Nullable ServerLevel level, @Nullable UUID zoneId) {
        if (zoneId == null) {
            return 0;
        }
        List<ActiveCityJob> cancelledList = new ArrayList<>();
        synchronized (CITY_LOCK) {
            Iterator<ActiveCityJob> it = CITY_QUEUE.iterator();
            while (it.hasNext()) {
                ActiveCityJob job = it.next();
                if (zoneId.equals(job.zoneId()) || zoneId.equals(job.cityJobId())) {
                    job.stage = CityBuildStage.CANCELLED;
                    ActiveReservationTracker.release(job.dimension, job.cityJobId());
                    it.remove();
                    cancelledList.add(job);
                }
            }
        }
        if (level != null) {
            CityTickWorld tickWorld = CityTickWorld.fromServerLevel(level);
            for (ActiveCityJob cancelled : cancelledList) {
                tickWorld.releaseBuilders(cancelled.zoneId(), cancelled.cityJobId());
            }
        }
        return cancelledList.size();
    }

    public static boolean isJobActivelyRunning(@Nullable UUID zoneId, @Nullable UUID jobId) {
        if (zoneId == null && jobId == null) {
            return false;
        }
        synchronized (CITY_LOCK) {
            for (ActiveCityJob job : CITY_QUEUE) {
                if (job.stage.isTerminal() || job.pausedOnUnloadedChunk) {
                    continue;
                }
                boolean jobMatches = jobId != null && job.cityJobId().equals(jobId);
                boolean zoneMatches = zoneId != null && job.zoneId().equals(zoneId);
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
                        CityTickWorld.fromServerLevel(level).releaseBuilders(job.zoneId(), job.cityJobId());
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
