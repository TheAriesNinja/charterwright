package com.ariesninja.charterwright.city;

import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.blueprint.BlueprintTransformer;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Deterministic zoned urban district planner dividing a city plot into Central Square,
 * Perimeter Defense, Artisan & Market, and Residential quarters with non-overlapping lots.
 */
public final class CityLayoutPlanner {

    public static final int MIN_CITY_WIDTH = 48;
    public static final int MAX_CITY_WIDTH = 160;
    public static final int DEFAULT_MAX_BUILDING_FOOTPRINT = 24;
    public static final int DEFAULT_MAX_BUILDING_HEIGHT = 24;

    public record PlanningOptions(
            int maxCityWidth,
            int maxBuildingFootprint,
            int maxBuildingHeight,
            int roadWidth,
            int lotSpacing,
            RegionalPalette palette,
            boolean includePerimeterWall,
            List<String> preferredTemplates,
            int maxFoundationDepth
    ) {
        public PlanningOptions(
                int maxCityWidth,
                int maxBuildingFootprint,
                int maxBuildingHeight,
                int roadWidth,
                int lotSpacing,
                RegionalPalette palette,
                boolean includePerimeterWall,
                List<String> preferredTemplates
        ) {
            this(maxCityWidth, maxBuildingFootprint, maxBuildingHeight, roadWidth, lotSpacing,
                    palette, includePerimeterWall, preferredTemplates, Config.getMaxFoundationFillDepth());
        }

        public PlanningOptions {
            maxCityWidth = Math.max(MIN_CITY_WIDTH, Math.min(MAX_CITY_WIDTH, maxCityWidth));
            maxBuildingFootprint = Math.max(5, Math.min(32, maxBuildingFootprint));
            maxBuildingHeight = Math.max(5, Math.min(48, maxBuildingHeight));
            roadWidth = Math.max(2, Math.min(5, roadWidth));
            lotSpacing = Math.max(1, Math.min(12, lotSpacing));
            palette = palette == null ? RegionalPalette.DEFAULT : palette;
            preferredTemplates = preferredTemplates == null ? List.of() : List.copyOf(preferredTemplates);
            maxFoundationDepth = maxFoundationDepth <= 0
                    ? Config.getMaxFoundationFillDepth()
                    : Config.clampFoundationDepth(maxFoundationDepth);
        }

        public static PlanningOptions fromPreset(CityPreset preset) {
            Objects.requireNonNull(preset, "preset");
            return new PlanningOptions(
                    preset.defaultCityWidth(),
                    DEFAULT_MAX_BUILDING_FOOTPRINT,
                    DEFAULT_MAX_BUILDING_HEIGHT,
                    Config.getCityDefaultRoadWidth(),
                    Config.getCityLotSpacing(),
                    preset.defaultPalette(),
                    preset.includePerimeterWall(),
                    List.of()
            );
        }

        public static PlanningOptions forTier(@Nullable SettlementTier tier, CityPreset preset) {
            Objects.requireNonNull(preset, "preset");
            SettlementTier effective = tier == null ? SettlementTier.VILLAGE : tier;
            return new PlanningOptions(
                    effective.configuredBlockWidth(),
                    Math.min(DEFAULT_MAX_BUILDING_FOOTPRINT, effective.configuredMaxBlueprintFootprint()),
                    DEFAULT_MAX_BUILDING_HEIGHT,
                    Config.getCityDefaultRoadWidth(),
                    effective == SettlementTier.OUTPOST ? 1 : Config.getCityLotSpacing(),
                    preset.defaultPalette(),
                    effective != SettlementTier.OUTPOST && preset.includePerimeterWall(),
                    List.of()
            );
        }

        public PlanningOptions withPalette(RegionalPalette nextPalette) {
            return new PlanningOptions(
                    maxCityWidth, maxBuildingFootprint, maxBuildingHeight,
                    roadWidth, lotSpacing, nextPalette, includePerimeterWall, preferredTemplates,
                    maxFoundationDepth
            );
        }

        public PlanningOptions withMaxFoundationDepth(int nextDepth) {
            return new PlanningOptions(
                    maxCityWidth, maxBuildingFootprint, maxBuildingHeight,
                    roadWidth, lotSpacing, palette, includePerimeterWall, preferredTemplates,
                    nextDepth
            );
        }

        public PlanningOptions withTheme(
                RegionalPalette nextPalette,
                int nextRoadWidth,
                int nextLotSpacing,
                boolean nextWall,
                List<String> nextPreferred
        ) {
            return new PlanningOptions(
                    maxCityWidth,
                    maxBuildingFootprint,
                    maxBuildingHeight,
                    nextRoadWidth,
                    nextLotSpacing,
                    nextPalette,
                    nextWall,
                    nextPreferred,
                    maxFoundationDepth
            );
        }
    }

    private record TransformedMetrics(
            BlueprintDefinition transformed,
            int localMinX,
            int localMinY,
            int localMinZ,
            int spanX,
            int spanY,
            int spanZ
    ) {
        static TransformedMetrics measure(BlueprintDefinition base, Direction targetFacing) {
            Rotation rot = BlueprintTransformer.rotationForFacing(base.defaultFacing(), targetFacing);
            BlueprintDefinition transformed = BlueprintTransformer.transform(base, rot, Mirror.NONE);
            int minX = Integer.MAX_VALUE;
            int minY = Integer.MAX_VALUE;
            int minZ = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE;
            int maxY = Integer.MIN_VALUE;
            int maxZ = Integer.MIN_VALUE;
            for (BlockPos p : transformed.blocks().keySet()) {
                if (p.getX() < minX) minX = p.getX();
                if (p.getY() < minY) minY = p.getY();
                if (p.getZ() < minZ) minZ = p.getZ();
                if (p.getX() > maxX) maxX = p.getX();
                if (p.getY() > maxY) maxY = p.getY();
                if (p.getZ() > maxZ) maxZ = p.getZ();
            }
            if (transformed.blocks().isEmpty()) {
                return new TransformedMetrics(transformed, 0, 0, 0,
                        transformed.size().getX(), transformed.size().getY(), transformed.size().getZ());
            }
            return new TransformedMetrics(
                    transformed,
                    minX,
                    minY,
                    minZ,
                    Math.max(1, maxX - minX + 1),
                    Math.max(1, maxY - minY + 1),
                    Math.max(1, maxZ - minZ + 1)
            );
        }
    }

    private CityLayoutPlanner() {
    }

    public static CityLayoutPlan planCity(
            BlockPos centerOrigin,
            CityPreset preset,
            PlanningOptions options,
            @Nullable Map<ResourceLocation, BlueprintDefinition> availableTemplates,
            @Nullable BoundingBox settlementClampBounds
    ) {
        return planCity(centerOrigin, preset.displayName(), preset, options, availableTemplates, settlementClampBounds);
    }

    public static CityLayoutPlan planCity(
            BlockPos centerOrigin,
            String customPlanName,
            CityPreset preset,
            PlanningOptions options,
            @Nullable Map<ResourceLocation, BlueprintDefinition> availableTemplates,
            @Nullable BoundingBox settlementClampBounds
    ) {
        Objects.requireNonNull(centerOrigin, "centerOrigin");
        Objects.requireNonNull(preset, "preset");
        Objects.requireNonNull(options, "options");

        Map<ResourceLocation, BlueprintDefinition> catalog =
                (availableTemplates != null && !availableTemplates.isEmpty())
                        ? new LinkedHashMap<>(availableTemplates)
                        : new LinkedHashMap<>(TemplateRegistry.all());

        int half = options.maxCityWidth() / 2;
        int cMinX = centerOrigin.getX() - half;
        int cMaxX = centerOrigin.getX() + half;
        int cMinZ = centerOrigin.getZ() - half;
        int cMaxZ = centerOrigin.getZ() + half;
        if (settlementClampBounds != null) {
            cMinX = Math.max(cMinX, settlementClampBounds.minX());
            cMaxX = Math.min(cMaxX, settlementClampBounds.maxX());
            cMinZ = Math.max(cMinZ, settlementClampBounds.minZ());
            cMaxZ = Math.min(cMaxZ, settlementClampBounds.maxZ());
        }

        BoundingBox cityBounds = new BoundingBox(
                cMinX, centerOrigin.getY() - 8, cMinZ,
                cMaxX, centerOrigin.getY() + 32, cMaxZ
        );

        int margin = options.includePerimeterWall() ? 4 : 2;
        int innerMinX = cMinX + margin;
        int innerMaxX = cMaxX - margin;
        int innerMinZ = cMinZ + margin;
        int innerMaxZ = cMaxZ - margin;
        int cx = centerOrigin.getX();
        int cz = centerOrigin.getZ();
        int groundY = centerOrigin.getY();
        int effectiveWidth = cMaxX - cMinX + 1;

        int aveClearHalf = effectiveWidth <= 56
                ? Math.max(1, (options.roadWidth() / 2) + 1)
                : (options.roadWidth() / 2) + 2; // Road surface + curb + 1-block setback
        int plazaHalf = effectiveWidth <= 56 ? 3 : 5;
        BoundingBox plazaExclusion = new BoundingBox(
                cx - plazaHalf, groundY - 64, cz - plazaHalf,
                cx + plazaHalf, groundY + 64, cz + plazaHalf
        );
        BoundingBox nsAveExclusion = new BoundingBox(
                cx - aveClearHalf, groundY - 64, cMinZ,
                cx + aveClearHalf, groundY + 64, cMaxZ
        );
        BoundingBox ewAveExclusion = new BoundingBox(
                cMinX, groundY - 64, cz - aveClearHalf,
                cMaxX, groundY + 64, cz + aveClearHalf
        );

        List<ZonedLot> lots = new ArrayList<>();
        List<BoundingBox> placedBoxes = new ArrayList<>();

        // 1. CENTRAL SQUARE & CIVIC LANDMARK (Core Stage — NW inner corner just outside plaza facing SOUTH)
        BlueprintDefinition landmarkBp = pickFirstFitting(
                mergePreferred(options.preferredTemplates(), preset.landmarkTemplates()),
                catalog, options
        );
        if (landmarkBp != null) {
            TransformedMetrics m = TransformedMetrics.measure(landmarkBp, Direction.SOUTH);
            int lotMaxX = cx - aveClearHalf - 1;
            int lotMaxZ = cz - 6;
            tryAddLot(
                    "landmark_1",
                    CityDistrict.CENTRAL_SQUARE,
                    CityBuildStage.CORE_LANDMARKS,
                    landmarkBp,
                    Direction.SOUTH,
                    lotMaxX - m.spanX() + 1,
                    lotMaxZ - m.spanZ() + 1,
                    groundY,
                    m,
                    options,
                    innerMinX, innerMaxX, innerMinZ, innerMaxZ,
                    plazaExclusion, nsAveExclusion, ewAveExclusion,
                    placedBoxes, lots
            );
        }

        // 2. PERIMETER DEFENSE / GATES (Core Stage — flanking south gate + NW/NE watchposts)
        List<String> defenseQueue = preset.defenseTemplates();
        BlueprintDefinition gateBp = pickFirstFitting(defenseQueue, catalog, options);
        if (gateBp != null) {
            TransformedMetrics m = TransformedMetrics.measure(gateBp, Direction.WEST);
            int lotMinX = cx + aveClearHalf + 1;
            int lotMaxZ = innerMaxZ;
            tryAddLot(
                    "defense_gate_1",
                    CityDistrict.PERIMETER_DEFENSE,
                    CityBuildStage.CORE_LANDMARKS,
                    gateBp,
                    Direction.WEST,
                    lotMinX,
                    lotMaxZ - m.spanZ() + 1,
                    groundY,
                    m,
                    options,
                    innerMinX, innerMaxX, innerMinZ, innerMaxZ,
                    plazaExclusion, nsAveExclusion, ewAveExclusion,
                    placedBoxes, lots
            );
        }
        if (defenseQueue.size() > 1) {
            BlueprintDefinition towerBp = pickTemplateByIndex(defenseQueue, 1, catalog, options);
            if (towerBp != null) {
                TransformedMetrics m = TransformedMetrics.measure(towerBp, Direction.EAST);
                int lotMaxX = cx - aveClearHalf - 1;
                int lotMinZ = innerMinZ;
                tryAddLot(
                        "defense_tower_1",
                        CityDistrict.PERIMETER_DEFENSE,
                        CityBuildStage.CORE_LANDMARKS,
                        towerBp,
                        Direction.EAST,
                        lotMaxX - m.spanX() + 1,
                        lotMinZ,
                        groundY,
                        m,
                        options,
                        innerMinX, innerMaxX, innerMinZ, innerMaxZ,
                        plazaExclusion, nsAveExclusion, ewAveExclusion,
                        placedBoxes, lots
                );
            }
        }

                // 2B. DEDICATED CROP FARM & CATTLE FARM (guaranteed in EVERY tier; + Underground Redstone Ore/Gem Farm in Underground City)
        placeDedicatedCityFarms(
                effectiveWidth,
                options,
                cx,
                cz,
                groundY,
                aveClearHalf,
                innerMinX,
                innerMaxX,
                innerMinZ,
                innerMaxZ,
                plazaExclusion,
                nsAveExclusion,
                ewAveExclusion,
                placedBoxes,
                lots,
                preset
        );

        // 3. ARTISAN & MARKET QUARTER (Secondary Stage — NE quadrant front strip facing SOUTH)
        List<BlueprintDefinition> artisanPool = resolveCandidates(
                mergePreferred(options.preferredTemplates(), preset.artisanTemplates()), catalog, options);
        int artisanCounter = 1;
        int cursorX = cx + 6;
        int neRowMaxZ = cz - aveClearHalf - 1;
        int tallestNeRow = 0;
        for (BlueprintDefinition bp : artisanPool) {
            TransformedMetrics m = TransformedMetrics.measure(bp, Direction.SOUTH);
            if (cursorX + m.spanX() - 1 > innerMaxX) {
                break;
            }
            if (tryAddLot(
                    "artisan_" + artisanCounter,
                    CityDistrict.ARTISAN_MARKET,
                    CityBuildStage.SECONDARY_BUILDINGS,
                    bp,
                    Direction.SOUTH,
                    cursorX,
                    neRowMaxZ - m.spanZ() + 1,
                    groundY,
                    m,
                    options,
                    innerMinX, innerMaxX, innerMinZ, innerMaxZ,
                    plazaExclusion, nsAveExclusion, ewAveExclusion,
                    placedBoxes, lots
            )) {
                artisanCounter++;
                cursorX += m.spanX() + options.lotSpacing();
                tallestNeRow = Math.max(tallestNeRow, m.spanZ());
            } else {
                cursorX += m.spanX() + options.lotSpacing();
            }
        }

        // 4. RESIDENTIAL QUARTER (Secondary Stage — SW quadrant strip facing NORTH + NE second row)
        List<BlueprintDefinition> residentialPool = resolveCandidates(preset.residentialTemplates(), catalog, options);
        int resCounter = 1;
        int swCursorX = cx - 6;
        int swRowMinZ = cz + aveClearHalf + 1;
        for (int i = 0; i < residentialPool.size(); i++) {
            BlueprintDefinition bp = residentialPool.get(i);
            TransformedMetrics m = TransformedMetrics.measure(bp, Direction.NORTH);
            int minX = swCursorX - m.spanX() + 1;
            if (minX < innerMinX) {
                break;
            }
            if (tryAddLot(
                    "residential_" + resCounter,
                    CityDistrict.RESIDENTIAL,
                    CityBuildStage.SECONDARY_BUILDINGS,
                    bp,
                    Direction.NORTH,
                    minX,
                    swRowMinZ,
                    groundY,
                    m,
                    options,
                    innerMinX, innerMaxX, innerMinZ, innerMaxZ,
                    plazaExclusion, nsAveExclusion, ewAveExclusion,
                    placedBoxes, lots
            )) {
                resCounter++;
                swCursorX = minX - options.lotSpacing() - 1;
            }
        }

        // Second residential row in NE north of artisan strip if space permits
        if (!residentialPool.isEmpty()) {
            int neSecondRowMaxZ = neRowMaxZ - Math.max(10, tallestNeRow) - options.lotSpacing();
            int neSecondX = cx + aveClearHalf + 1;
            for (int i = 0; i < Math.min(3, residentialPool.size()); i++) {
                BlueprintDefinition bp = residentialPool.get(i % residentialPool.size());
                TransformedMetrics m = TransformedMetrics.measure(bp, Direction.WEST);
                if (neSecondX + m.spanX() - 1 > innerMaxX) {
                    break;
                }
                if (tryAddLot(
                        "residential_" + resCounter,
                        CityDistrict.RESIDENTIAL,
                        CityBuildStage.SECONDARY_BUILDINGS,
                        bp,
                        Direction.WEST,
                        neSecondX,
                        neSecondRowMaxZ - m.spanZ() + 1,
                        groundY,
                        m,
                        options,
                        innerMinX, innerMaxX, innerMinZ, innerMaxZ,
                        plazaExclusion, nsAveExclusion, ewAveExclusion,
                        placedBoxes, lots
                )) {
                    resCounter++;
                    neSecondX += m.spanX() + options.lotSpacing();
                }
            }
        }

        // Additional residential/artisan row in SE north of defense gate
        if (!residentialPool.isEmpty()) {
            int seRowMinZ = cz + aveClearHalf + 1;
            int seCursorX = cx + 6;
            for (int i = 0; i < Math.min(2, residentialPool.size()); i++) {
                BlueprintDefinition bp = residentialPool.get((i + 1) % residentialPool.size());
                TransformedMetrics m = TransformedMetrics.measure(bp, Direction.NORTH);
                if (seCursorX + m.spanX() - 1 > innerMaxX) {
                    break;
                }
                if (tryAddLot(
                        "residential_" + resCounter,
                        CityDistrict.RESIDENTIAL,
                        CityBuildStage.SECONDARY_BUILDINGS,
                        bp,
                        Direction.NORTH,
                        seCursorX,
                        seRowMinZ,
                        groundY,
                        m,
                        options,
                        innerMinX, innerMaxX, innerMinZ, innerMaxZ,
                        plazaExclusion, nsAveExclusion, ewAveExclusion,
                        placedBoxes, lots
                )) {
                    resCounter++;
                    seCursorX += m.spanX() + options.lotSpacing();
                }
            }
        }

        // 5. CITY-EXCLUSIVE QUADRANT STRUCTURES (populate open interior city blocks cleanly)
        placeQuadrantExclusiveLots(
                preset,
                catalog,
                options,
                cx,
                cz,
                groundY,
                aveClearHalf,
                innerMinX,
                innerMaxX,
                innerMinZ,
                innerMaxZ,
                plazaExclusion,
                nsAveExclusion,
                ewAveExclusion,
                placedBoxes,
                lots
        );

        if (effectiveWidth <= 56 && lots.stream().noneMatch(l -> l.district() == CityDistrict.RESIDENTIAL)) {
            BlueprintDefinition compactHome = resolveByName("watchpost_starter", catalog);
            if (compactHome != null) {
                TransformedMetrics m = TransformedMetrics.measure(compactHome, Direction.NORTH);
                tryPlaceInQuadrants(
                        "residential_outpost_1",
                        CityDistrict.RESIDENTIAL,
                        CityBuildStage.SECONDARY_BUILDINGS,
                        compactHome,
                        m,
                        new int[][]{
                                {cx + aveClearHalf + 1, innerMaxX, innerMinZ, cz - aveClearHalf - 1, 0},
                                {innerMinX, cx - aveClearHalf - 1, cz + aveClearHalf + 1, innerMaxZ, 2},
                                {cx + aveClearHalf + 1, innerMaxX, cz + aveClearHalf + 1, innerMaxZ, 2},
                                {innerMinX, cx - aveClearHalf - 1, innerMinZ, cz - aveClearHalf - 1, 0}
                        },
                        groundY, options, innerMinX, innerMaxX, innerMinZ, innerMaxZ,
                        plazaExclusion, nsAveExclusion, ewAveExclusion, placedBoxes, lots
                );
            }
        }

        RoadNetworkPlanner.RoadNetworkPlan roadNetwork = RoadNetworkPlanner.planNetwork(
                centerOrigin,
                cityBounds,
                lots,
                options.roadWidth(),
                options.palette(),
                options.includePerimeterWall(),
                preset
        );

        return new CityLayoutPlan(
                UUID.randomUUID(),
                customPlanName,
                preset,
                options.palette(),
                centerOrigin,
                cityBounds,
                options.roadWidth(),
                options.lotSpacing(),
                options.includePerimeterWall(),
                lots,
                roadNetwork
        );
    }

    private static void placeDedicatedCityFarms(
            int effectiveCityWidth,
            PlanningOptions options,
            int cx,
            int cz,
            int groundY,
            int aveClearHalf,
            int innerMinX,
            int innerMaxX,
            int innerMinZ,
            int innerMaxZ,
            BoundingBox plazaExclusion,
            BoundingBox nsAveExclusion,
            BoundingBox ewAveExclusion,
            List<BoundingBox> placedBoxes,
            List<ZonedLot> outLots,
            @Nullable CityPreset preset
    ) {
        int[][] nwFirst = {
                {cx + aveClearHalf + 1, innerMaxX, innerMinZ, cz - aveClearHalf - 1, 0}, // NE (faces SOUTH)
                {innerMinX, cx - aveClearHalf - 1, cz + aveClearHalf + 1, innerMaxZ, 2}, // SW (faces NORTH)
                {cx + aveClearHalf + 1, innerMaxX, cz + aveClearHalf + 1, innerMaxZ, 2}, // SE (faces NORTH)
                {innerMinX, cx - aveClearHalf - 1, innerMinZ, cz - aveClearHalf - 1, 0}  // NW (faces SOUTH)
        };
        int[][] seFirst = {
                {cx + aveClearHalf + 1, innerMaxX, cz + aveClearHalf + 1, innerMaxZ, 2}, // SE (faces NORTH)
                {innerMinX, cx - aveClearHalf - 1, cz + aveClearHalf + 1, innerMaxZ, 2}, // SW (faces NORTH)
                {cx + aveClearHalf + 1, innerMaxX, innerMinZ, cz - aveClearHalf - 1, 0}, // NE (faces SOUTH)
                {innerMinX, cx - aveClearHalf - 1, innerMinZ, cz - aveClearHalf - 1, 0}  // NW (faces SOUTH)
        };

        BlueprintDefinition cropBp = CityFarmPlanner.cropFarmForCityWidth(effectiveCityWidth);
        TransformedMetrics cropMetrics = TransformedMetrics.measure(cropBp, Direction.SOUTH);
        if (!tryPlaceInQuadrants(
                "crop_farm_1",
                CityDistrict.ARTISAN_MARKET,
                CityBuildStage.SECONDARY_BUILDINGS,
                cropBp,
                cropMetrics,
                nwFirst,
                groundY, options, innerMinX, innerMaxX, innerMinZ, innerMaxZ,
                plazaExclusion, nsAveExclusion, ewAveExclusion, placedBoxes, outLots
        ) && effectiveCityWidth <= 56) {
            // Compact spacing fallback for tight Outpost plots
            PlanningOptions tightOpts = new PlanningOptions(
                    options.maxCityWidth(), options.maxBuildingFootprint(), options.maxBuildingHeight(),
                    options.roadWidth(), 1, options.palette(), options.includePerimeterWall(), options.preferredTemplates());
            tryPlaceInQuadrants(
                    "crop_farm_1", CityDistrict.ARTISAN_MARKET, CityBuildStage.SECONDARY_BUILDINGS,
                    cropBp, cropMetrics, nwFirst, groundY, tightOpts,
                    innerMinX, innerMaxX, innerMinZ, innerMaxZ,
                    plazaExclusion, nsAveExclusion, ewAveExclusion, placedBoxes, outLots);
        }

        BlueprintDefinition cattleBp = CityFarmPlanner.cattleFarmForCityWidth(effectiveCityWidth);
        TransformedMetrics cattleMetrics = TransformedMetrics.measure(cattleBp, Direction.NORTH);
        if (!tryPlaceInQuadrants(
                "cattle_farm_1",
                CityDistrict.ARTISAN_MARKET,
                CityBuildStage.SECONDARY_BUILDINGS,
                cattleBp,
                cattleMetrics,
                seFirst,
                groundY, options, innerMinX, innerMaxX, innerMinZ, innerMaxZ,
                plazaExclusion, nsAveExclusion, ewAveExclusion, placedBoxes, outLots
        ) && effectiveCityWidth <= 56) {
            PlanningOptions tightOpts = new PlanningOptions(
                    options.maxCityWidth(), options.maxBuildingFootprint(), options.maxBuildingHeight(),
                    options.roadWidth(), 1, options.palette(), options.includePerimeterWall(), options.preferredTemplates());
            tryPlaceInQuadrants(
                    "cattle_farm_1", CityDistrict.ARTISAN_MARKET, CityBuildStage.SECONDARY_BUILDINGS,
                    cattleBp, cattleMetrics, seFirst, groundY, tightOpts,
                    innerMinX, innerMaxX, innerMinZ, innerMaxZ,
                    plazaExclusion, nsAveExclusion, ewAveExclusion, placedBoxes, outLots);
        }

        if (preset == CityPreset.UNDERGROUND_CITY) {
            BlueprintDefinition extractorBp = CityFarmPlanner.undergroundMineralExtractor();
            TransformedMetrics extractorMetrics = TransformedMetrics.measure(extractorBp, Direction.SOUTH);
            int[][] swFirst = {
                    {innerMinX, cx - aveClearHalf - 1, innerMinZ, cz - aveClearHalf - 1, 0}, // NW (faces SOUTH)
                    {cx + aveClearHalf + 1, innerMaxX, innerMinZ, cz - aveClearHalf - 1, 0}, // NE (faces SOUTH)
                    {innerMinX, cx - aveClearHalf - 1, cz + aveClearHalf + 1, innerMaxZ, 2}, // SW (faces NORTH)
                    {cx + aveClearHalf + 1, innerMaxX, cz + aveClearHalf + 1, innerMaxZ, 2}  // SE (faces NORTH)
            };
            if (!tryPlaceInQuadrants(
                    "underground_mineral_farm_1",
                    CityDistrict.ARTISAN_MARKET,
                    CityBuildStage.SECONDARY_BUILDINGS,
                    extractorBp,
                    extractorMetrics,
                    swFirst,
                    groundY, options, innerMinX, innerMaxX, innerMinZ, innerMaxZ,
                    plazaExclusion, nsAveExclusion, ewAveExclusion, placedBoxes, outLots
            )) {
                PlanningOptions tightOpts = new PlanningOptions(
                        options.maxCityWidth(), options.maxBuildingFootprint(), options.maxBuildingHeight(),
                        options.roadWidth(), 1, options.palette(), options.includePerimeterWall(), options.preferredTemplates());
                tryPlaceInQuadrants(
                        "underground_mineral_farm_1", CityDistrict.ARTISAN_MARKET, CityBuildStage.SECONDARY_BUILDINGS,
                        extractorBp, extractorMetrics, swFirst, groundY, tightOpts,
                        innerMinX, innerMaxX, innerMinZ, innerMaxZ,
                        plazaExclusion, nsAveExclusion, ewAveExclusion, placedBoxes, outLots);
            }
        }
    }

    private static boolean tryPlaceInQuadrants(
            String lotId,
            CityDistrict district,
            CityBuildStage stage,
            BlueprintDefinition bp,
            TransformedMetrics ignoredBaseMetrics,
            int[][] quadrants,
            int groundY,
            PlanningOptions options,
            int innerMinX,
            int innerMaxX,
            int innerMinZ,
            int innerMaxZ,
            BoundingBox plazaExclusion,
            BoundingBox nsAveExclusion,
            BoundingBox ewAveExclusion,
            List<BoundingBox> placedBoxes,
            List<ZonedLot> outLots
    ) {
        for (int[] q : quadrants) {
            Direction facing = (q[4] == 0 || q[4] == 1) ? Direction.SOUTH : Direction.NORTH;
            TransformedMetrics m = TransformedMetrics.measure(bp, facing);
            int qMinX = q[0];
            int qMaxX = q[1] - m.spanX() + 1;
            int qMinZ = q[2];
            int qMaxZ = q[3] - m.spanZ() + 1;
            if (qMaxX < qMinX || qMaxZ < qMinZ) {
                continue;
            }
            for (int candZ = qMinZ; candZ <= qMaxZ; candZ += 2) {
                for (int candX = qMinX; candX <= qMaxX; candX += 2) {
                    if (tryAddLot(
                            lotId,
                            district,
                            stage,
                            bp,
                            facing,
                            candX,
                            candZ,
                            groundY,
                            m,
                            options,
                            innerMinX, innerMaxX, innerMinZ, innerMaxZ,
                            plazaExclusion, nsAveExclusion, ewAveExclusion,
                            placedBoxes,
                            outLots
                    )) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static void placeQuadrantExclusiveLots(
            CityPreset preset,
            Map<ResourceLocation, BlueprintDefinition> catalog,
            PlanningOptions options,
            int cx,
            int cz,
            int groundY,
            int aveClearHalf,
            int innerMinX,
            int innerMaxX,
            int innerMinZ,
            int innerMaxZ,
            BoundingBox plazaExclusion,
            BoundingBox nsAveExclusion,
            BoundingBox ewAveExclusion,
            List<BoundingBox> placedBoxes,
            List<ZonedLot> outLots
    ) {
        List<BlueprintDefinition> exclusivePool = resolveExactCandidates(
                preset.cityExclusiveTemplates(), catalog, options);
        if (exclusivePool.isEmpty()) {
            return;
        }
        int nwMinX = innerMinX;
        int nwMaxX = cx - aveClearHalf - 1;
        int nwMinZ = innerMinZ;
        int nwMaxZ = cz - aveClearHalf - 1;

        int neMinX = cx + aveClearHalf + 1;
        int neMaxX = innerMaxX;
        int neMinZ = innerMinZ;
        int neMaxZ = cz - aveClearHalf - 1;

        int swMinX = innerMinX;
        int swMaxX = cx - aveClearHalf - 1;
        int swMinZ = cz + aveClearHalf + 1;
        int swMaxZ = innerMaxZ;

        int seMinX = cx + aveClearHalf + 1;
        int seMaxX = innerMaxX;
        int seMinZ = cz + aveClearHalf + 1;
        int seMaxZ = innerMaxZ;

        int[][] quadrants = {
                {seMinX, seMaxX, seMinZ, seMaxZ, 0}, // SE: faces NORTH onto EW avenue
                {nwMinX, nwMaxX, nwMinZ, nwMaxZ, 1}, // NW: faces SOUTH onto EW avenue
                {swMinX, swMaxX, swMinZ, swMaxZ, 2}, // SW: faces NORTH onto EW avenue
                {neMinX, neMaxX, neMinZ, neMaxZ, 3}  // NE: faces SOUTH onto EW avenue
        };

        int exclusiveCounter = 1;
        for (int idx = 0; idx < exclusivePool.size(); idx++) {
            BlueprintDefinition bp = exclusivePool.get(idx);
            String path = bp.id().getPath();
            CityDistrict district = path.contains("barracks")
                    ? CityDistrict.PERIMETER_DEFENSE
                    : (path.contains("forum") ? CityDistrict.CENTRAL_SQUARE : CityDistrict.ARTISAN_MARKET);
            CityBuildStage stage = path.contains("forum")
                    ? CityBuildStage.CORE_LANDMARKS
                    : CityBuildStage.SECONDARY_BUILDINGS;

            boolean placed = false;
            for (int qOffset = 0; qOffset < quadrants.length && !placed; qOffset++) {
                int[] q = quadrants[(idx + qOffset) % quadrants.length];
                Direction facing = (q[4] == 1 || q[4] == 3) ? Direction.SOUTH : Direction.NORTH;
                TransformedMetrics m = TransformedMetrics.measure(bp, facing);
                int qMinX = q[0];
                int qMaxX = q[1] - m.spanX() + 1;
                int qMinZ = q[2];
                int qMaxZ = q[3] - m.spanZ() + 1;
                if (qMaxX < qMinX || qMaxZ < qMinZ) {
                    continue;
                }
                boolean startFromSouthEdge = (facing == Direction.SOUTH);
                int zStart = startFromSouthEdge ? qMaxZ : qMinZ;
                int zStep = startFromSouthEdge ? -3 : 3;
                for (int candZ = zStart; (startFromSouthEdge ? candZ >= qMinZ : candZ <= qMaxZ) && !placed; candZ += zStep) {
                    for (int candX = qMinX; candX <= qMaxX && !placed; candX += 3) {
                        if (tryAddLot(
                                "city_exclusive_" + exclusiveCounter + "_" + path,
                                district,
                                stage,
                                bp,
                                facing,
                                candX,
                                candZ,
                                groundY,
                                m,
                                options,
                                innerMinX, innerMaxX, innerMinZ, innerMaxZ,
                                plazaExclusion, nsAveExclusion, ewAveExclusion,
                                placedBoxes,
                                outLots
                        )) {
                            exclusiveCounter++;
                            placed = true;
                        }
                    }
                }
            }
        }
    }

    private static List<BlueprintDefinition> resolveExactCandidates(
            List<String> templateNames,
            Map<ResourceLocation, BlueprintDefinition> catalog,
            PlanningOptions options
    ) {
        List<BlueprintDefinition> list = new ArrayList<>();
        for (String name : templateNames) {
            BlueprintDefinition bp = resolveByName(name, catalog);
            if (bp != null && fitsBounds(bp, options)) {
                list.add(bp);
            }
        }
        return list;
    }

    private static boolean tryAddLot(
            String lotId,
            CityDistrict district,
            CityBuildStage stage,
            BlueprintDefinition baseBlueprint,
            Direction facing,
            int lotMinX,
            int lotMinZ,
            int groundY,
            TransformedMetrics m,
            PlanningOptions options,
            int innerMinX,
            int innerMaxX,
            int innerMinZ,
            int innerMaxZ,
            BoundingBox plazaExclusion,
            BoundingBox nsAveExclusion,
            BoundingBox ewAveExclusion,
            List<BoundingBox> placedBoxes,
            List<ZonedLot> outLots
    ) {
        int lotMaxX = lotMinX + m.spanX() - 1;
        int lotMaxZ = lotMinZ + m.spanZ() - 1;
        if (lotMinX < innerMinX || lotMaxX > innerMaxX || lotMinZ < innerMinZ || lotMaxZ > innerMaxZ) {
            return false;
        }
        if (options.includePerimeterWall()) {
            int cMinX = innerMinX - 4;
            int cMaxX = innerMaxX + 4;
            int cMinZ = innerMinZ - 4;
            int cMaxZ = innerMaxZ + 4;
            boolean inWest = lotMinX <= cMinX + 5;
            boolean inEast = lotMaxX >= cMaxX - 5;
            boolean inNorth = lotMinZ <= cMinZ + 5;
            boolean inSouth = lotMaxZ >= cMaxZ - 5;
            if ((inWest && inNorth) || (inEast && inNorth) || (inWest && inSouth) || (inEast && inSouth)) {
                return false;
            }
        }
        BoundingBox footprint = new BoundingBox(
                lotMinX, groundY, lotMinZ,
                lotMaxX, groundY + m.spanY() - 1, lotMaxZ
        );
        if (footprint.intersects(plazaExclusion)
                || footprint.intersects(nsAveExclusion)
                || footprint.intersects(ewAveExclusion)) {
            return false;
        }
        BoundingBox padded = new BoundingBox(
                lotMinX - options.lotSpacing() + 1, groundY, lotMinZ - options.lotSpacing() + 1,
                lotMaxX + options.lotSpacing() - 1, groundY + m.spanY(), lotMaxZ + options.lotSpacing() - 1
        );
        for (BoundingBox existing : placedBoxes) {
            if (padded.intersects(existing)) {
                return false;
            }
        }

        BlockPos worldOrigin = new BlockPos(
                lotMinX - m.localMinX(),
                groundY - m.localMinY(),
                lotMinZ - m.localMinZ()
        );
        BlockPos roadConnectionPoint = computeFrontThreshold(footprint, facing, groundY);
        placedBoxes.add(footprint);
        outLots.add(new ZonedLot(
                lotId,
                district,
                stage,
                baseBlueprint.id(),
                worldOrigin,
                facing,
                footprint,
                options.palette(),
                roadConnectionPoint
        ));
        return true;
    }

    private static BlockPos computeFrontThreshold(BoundingBox box, Direction facing, int y) {
        int midX = (box.minX() + box.maxX()) / 2;
        int midZ = (box.minZ() + box.maxZ()) / 2;
        BlockPos faceCenter = switch (facing) {
            case NORTH -> new BlockPos(midX, y, box.minZ());
            case SOUTH -> new BlockPos(midX, y, box.maxZ());
            case WEST -> new BlockPos(box.minX(), y, midZ);
            case EAST -> new BlockPos(box.maxX(), y, midZ);
            default -> new BlockPos(midX, y, box.maxZ());
        };
        return faceCenter.relative(facing, 1).immutable();
    }

    private static List<String> mergePreferred(List<String> preferred, List<String> defaults) {
        if (preferred == null || preferred.isEmpty()) {
            return defaults;
        }
        List<String> merged = new ArrayList<>(preferred.size() + defaults.size());
        merged.addAll(preferred);
        for (String name : defaults) {
            if (!merged.contains(name)) {
                merged.add(name);
            }
        }
        return merged;
    }

    @Nullable
    private static BlueprintDefinition pickFirstFitting(
            List<String> templateNames,
            Map<ResourceLocation, BlueprintDefinition> catalog,
            PlanningOptions options
    ) {
        for (String name : templateNames) {
            BlueprintDefinition bp = resolveByName(name, catalog);
            if (bp != null && fitsBounds(bp, options)) {
                return bp;
            }
        }
        // Fallback to any fitting template (e.g. watchpost_starter)
        for (BlueprintDefinition bp : catalog.values()) {
            if (fitsBounds(bp, options)) {
                return bp;
            }
        }
        return null;
    }

    @Nullable
    private static BlueprintDefinition pickTemplateByIndex(
            List<String> templateNames,
            int index,
            Map<ResourceLocation, BlueprintDefinition> catalog,
            PlanningOptions options
    ) {
        if (index >= 0 && index < templateNames.size()) {
            BlueprintDefinition bp = resolveByName(templateNames.get(index), catalog);
            if (bp != null && fitsBounds(bp, options)) {
                return bp;
            }
        }
        return pickFirstFitting(templateNames, catalog, options);
    }

    private static List<BlueprintDefinition> resolveCandidates(
            List<String> templateNames,
            Map<ResourceLocation, BlueprintDefinition> catalog,
            PlanningOptions options
    ) {
        List<BlueprintDefinition> list = new ArrayList<>();
        for (String name : templateNames) {
            BlueprintDefinition bp = resolveByName(name, catalog);
            if (bp != null && fitsBounds(bp, options)) {
                list.add(bp);
            }
        }
        if (list.isEmpty()) {
            BlueprintDefinition fallback = pickFirstFitting(List.of(), catalog, options);
            if (fallback != null) {
                list.add(fallback);
            }
        }
        return list;
    }

    @Nullable
    private static BlueprintDefinition resolveByName(String rawName, Map<ResourceLocation, BlueprintDefinition> catalog) {
        if (rawName == null || rawName.isBlank()) {
            return null;
        }
        String norm = rawName.trim();
        ResourceLocation id = norm.contains(":")
                ? ResourceLocation.tryParse(norm)
                : ResourceLocation.fromNamespaceAndPath("charterwright", norm);
        return id != null ? catalog.get(id) : null;
    }

    private static boolean fitsBounds(BlueprintDefinition bp, PlanningOptions options) {
        return bp.size().getX() <= options.maxBuildingFootprint()
                && bp.size().getZ() <= options.maxBuildingFootprint()
                && bp.size().getY() <= options.maxBuildingHeight();
    }
}
