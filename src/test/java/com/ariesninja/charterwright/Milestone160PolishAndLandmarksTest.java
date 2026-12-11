package com.ariesninja.charterwright;

import com.ariesninja.charterwright.ai.ParametricBlueprintCompiler;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TemplateRegistry.PlacedBlock;
import com.ariesninja.charterwright.blueprint.BlueprintReloadListener;
import com.ariesninja.charterwright.blueprint.BlueprintTransformer;
import com.ariesninja.charterwright.blueprint.PaletteRemapper;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.city.CityLandscapingPlanner;
import com.ariesninja.charterwright.city.CityLayoutPlan;
import com.ariesninja.charterwright.city.CityLayoutPlanner;
import com.ariesninja.charterwright.city.CityPreset;
import com.ariesninja.charterwright.city.RoadNetworkPlanner;
import com.ariesninja.charterwright.city.RoadNetworkPlanner.CityTerrainPrepResult;
import com.ariesninja.charterwright.city.RoadNetworkPlanner.RoadBlockOp;
import com.ariesninja.charterwright.city.RoadNetworkPlanner.RoadNetworkPlan;
import com.ariesninja.charterwright.engine.ExteriorDoorwayStairPlanner;
import com.ariesninja.charterwright.engine.ExteriorPolishPlanner;
import com.ariesninja.charterwright.engine.PlacementSorter;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.ariesninja.charterwright.entity.GuardCombatStyle;
import com.ariesninja.charterwright.entity.GuardLoadout;
import com.ariesninja.charterwright.entity.LeaderCombatLoadout;
import com.ariesninja.charterwright.entity.LeaderRank;
import com.ariesninja.charterwright.item.BlueprintBookSelection;
import com.ariesninja.charterwright.registry.RecipeUnlockHandler;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Milestone160PolishAndLandmarksTest {

    private static final List<String> OVERHAULED_TEMPLATES = List.of(
            "castle_keep",
            "gatehouse_fort",
            "city_grand_clocktower",
            "apothecary_shop",
            "city_royal_apothecary",
            "city_civic_guildhall",
            "guard_tower",
            "market_hall"
    );

    private static final List<String> SHOWCASE_TEMPLATES = List.of(
            "city_grand_cathedral",
            "city_royal_conservatory",
            "city_grand_amphitheater",
            "city_triumphal_arch",
            "city_goldsmith_atelier"
    );

    private static final List<String> RECIPE_IDS = List.of(
            "blueprint_book",
            "charter_stone",
            "city_planner",
            "construction_controller",
            "garrison_command_post",
            "information_podium"
    );

    private static final class SimpleWorld implements StructuralSanitizer.WorldView, ExteriorPolishPlanner.PolishWorldView {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();
        final int groundY;

        SimpleWorld(int groundY) {
            this.groundY = groundY;
        }

        @Override
        public ResourceKey<Level> dimension() {
            return Level.OVERWORLD;
        }

        @Override
        public boolean isWithinWorldBorder(BoundingBox box) {
            return true;
        }

        @Override
        public boolean hasChunksAt(BoundingBox box) {
            return true;
        }

        @Override
        public boolean isLoaded(BlockPos pos) {
            return true;
        }

        @Override
        public boolean isInWorldBounds(BlockPos pos) {
            return pos.getY() >= -64 && pos.getY() < 320;
        }

        @Override
        public int getMinBuildHeight() {
            return -64;
        }

        @Override
        public int getMaxBuildHeight() {
            return 320;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return blocks.getOrDefault(pos.immutable(),
                    pos.getY() < groundY ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
        }

        @Override
        public boolean hasBlockEntity(BlockPos pos) {
            return false;
        }
    }

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("charterwright", path);
    }

    private Map<ResourceLocation, BlueprintDefinition> loadTemplatesFromResources(List<String> names) throws Exception {
        Map<ResourceLocation, JsonElement> jsonMap = new LinkedHashMap<>();
        for (String name : names) {
            String path = "data/charterwright/charterwright_templates/" + name + ".json";
            try (InputStream stream = getClass().getClassLoader().getResourceAsStream(path)) {
                assertNotNull(stream, "Missing blueprint template JSON: " + path);
                try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                    jsonMap.put(id(name), JsonParser.parseReader(reader));
                }
            }
        }
        BlueprintReloadListener listener = new BlueprintReloadListener(BuiltInRegistries.BLOCK.asLookup());
        int loaded = listener.loadFromJsonMap(jsonMap);
        assertEquals(names.size(), loaded, "Expected all requested templates to load cleanly");

        Map<ResourceLocation, BlueprintDefinition> out = new LinkedHashMap<>();
        for (String name : names) {
            out.put(id(name), TemplateRegistry.get(id(name))
                    .orElseThrow(() -> new AssertionError("Missing loaded blueprint: " + name)));
        }
        return out;
    }

    private static void verifyDoorsAndBeds(String name, BlueprintDefinition bp) {
        for (Map.Entry<BlockPos, BlockState> entry : bp.blocks().entrySet()) {
            BlockPos pos = entry.getKey();
            BlockState state = entry.getValue();
            if (state.getBlock() instanceof DoorBlock && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER) {
                BlockState above = bp.blocks().get(pos.above());
                assertNotNull(above, name + " door at " + pos + " missing upper half");
                assertTrue(above.getBlock() instanceof DoorBlock
                        && above.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER,
                        name + " block above lower door is not upper door half at " + pos.above());
            }
            if (state.getBlock() instanceof BedBlock && state.getValue(BedBlock.PART) == BedPart.FOOT) {
                Direction facing = state.getValue(BedBlock.FACING);
                BlockState head = bp.blocks().get(pos.relative(facing));
                assertNotNull(head, name + " bed at " + pos + " missing head half");
                assertTrue(head.getBlock() instanceof BedBlock
                        && head.getValue(BedBlock.PART) == BedPart.HEAD,
                        name + " bed head mismatch at " + pos.relative(facing));
            }
        }
    }

    private static boolean isMineralBeaconBase(Block block) {
        return block == Blocks.IRON_BLOCK
                || block == Blocks.GOLD_BLOCK
                || block == Blocks.EMERALD_BLOCK
                || block == Blocks.DIAMOND_BLOCK
                || block == Blocks.NETHERITE_BLOCK;
    }

    @Test
    void overhauledAndShowcaseTemplatesLoadCleanlyAndContainRichInteriorsAndClocktowerBeacon() throws Exception {
        List<String> combined = new ArrayList<>(OVERHAULED_TEMPLATES);
        combined.addAll(SHOWCASE_TEMPLATES);
        Map<ResourceLocation, BlueprintDefinition> loaded = loadTemplatesFromResources(combined);

        for (String name : combined) {
            BlueprintDefinition bp = loaded.get(id(name));
            assertNotNull(bp, "Missing loaded template " + name);
            if (name.startsWith("city_")) {
                assertEquals("city_exclusive", bp.category(), name + " must use category city_exclusive");
            }
            assertTrue(bp.blocks().size() >= 150, name + " unexpectedly small: " + bp.blocks().size());
            assertTrue(bp.markers().containsKey("entrance") && !bp.markers().get("entrance").isEmpty(),
                    name + " missing entrance marker");

            int furnishingCount = ParametricBlueprintCompiler.countInteriorFurnishingBlocks(bp);
            assertTrue(furnishingCount >= 12,
                    name + " interior furnishing count too low after overhaul (" + furnishingCount + ")");

            verifyDoorsAndBeds(name, bp);

            List<PlacedBlock> allBlocks = bp.blocks().entrySet().stream()
                    .map(e -> new PlacedBlock(e.getKey(), e.getValue()))
                    .toList();
            PlacementSorter.SortedPasses passes = PlacementSorter.partition(allBlocks);
            assertFalse(passes.primaryPass().isEmpty(), name + " primary pass empty");
            assertFalse(passes.secondaryPass().isEmpty(), name + " secondary pass empty");

            for (Rotation rot : Rotation.values()) {
                for (Mirror mirror : Mirror.values()) {
                    BlueprintDefinition transformed = BlueprintTransformer.transform(bp, rot, mirror);
                    assertEquals(bp.blocks().size(), transformed.blocks().size(),
                            name + " lost blocks under " + rot + "/" + mirror);
                }
            }
        }

        // Verify Grand Clocktower carries an active Minecraft Beacon on a 3x3 mineral base with sky/stained glass above
        BlueprintDefinition clocktower = loaded.get(id("city_grand_clocktower"));
        List<BlockPos> beaconPositions = clocktower.blocks().entrySet().stream()
                .filter(e -> e.getValue().is(Blocks.BEACON))
                .map(Map.Entry::getKey)
                .toList();
        assertEquals(1, beaconPositions.size(), "city_grand_clocktower should contain exactly 1 active beacon");
        BlockPos beaconPos = beaconPositions.getFirst();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BlockState base = clocktower.blocks().get(beaconPos.offset(dx, -1, dz));
                assertNotNull(base, "Clocktower beacon 3x3 base missing cell at dx=" + dx + ", dz=" + dz);
                assertTrue(isMineralBeaconBase(base.getBlock()),
                        "Clocktower beacon base must be mineral block, found " + base.getBlock());
            }
        }
        for (int y = beaconPos.getY() + 1; y < clocktower.size().getY(); y++) {
            BlockState above = clocktower.blocks().get(new BlockPos(beaconPos.getX(), y, beaconPos.getZ()));
            if (above != null) {
                assertTrue(above.is(Blocks.YELLOW_STAINED_GLASS) || above.is(Blocks.GLASS) || above.isAir(),
                        "Block above clocktower beacon must not block sky beam, found " + above.getBlock());
            }
        }

        // Verify CityPreset updates: city presets include artisan_bazaar + 5 showcase landmarks, while Timberland Hamlet stays intact
        for (CityPreset preset : List.of(
                CityPreset.MEDIEVAL_MARKET_TOWN,
                CityPreset.FORTIFIED_BORDER_KEEP,
                CityPreset.SKY_FORTRESS,
                CityPreset.UNDERGROUND_CITY
        )) {
            assertTrue(preset.artisanTemplates().contains("city_artisan_bazaar")
                    || preset.cityExclusiveTemplates().contains("city_artisan_bazaar"),
                    preset + " missing city_artisan_bazaar");
            for (String showcase : SHOWCASE_TEMPLATES) {
                assertTrue(preset.cityExclusiveTemplates().contains(showcase),
                        preset + " missing showcase template " + showcase);
            }
        }
        assertFalse(CityPreset.TIMBERLAND_HAMLET.cityExclusiveTemplates().contains("city_grand_cathedral"),
                "TIMBERLAND_HAMLET building set should remain preserved");
    }

    @Test
    void cityStreetsSolidBeaconsActiveAndWalledPresetsHavePatrolWallsAndCornerWatchtowers() throws Exception {
        List<String> presetTemplates = new ArrayList<>(List.of(
                "watchpost_starter", "cottage_oak", "woodcutter_shack", "hunter_cabin", "storage_shed",
                "blacksmith_forge", "bakery_mill", "farmhouse_barn", "granary_silo", "guard_tower",
                "tavern_inn", "chapel_stone", "market_hall", "apothecary_shop", "stables_yard",
                "castle_keep", "guildhall_manor", "barracks_hall", "library_archive", "gatehouse_fort",
                "city_artisan_bazaar"
        ));
        presetTemplates.addAll(OVERHAULED_TEMPLATES);
        presetTemplates.addAll(SHOWCASE_TEMPLATES);
        Map<ResourceLocation, BlueprintDefinition> catalog = loadTemplatesFromResources(
                presetTemplates.stream().distinct().toList());

        BlockPos centerOrigin = new BlockPos(0, 70, 0);
        int surfaceY = centerOrigin.getY() - 1;

        for (CityPreset preset : CityPreset.values()) {
            CityLayoutPlanner.PlanningOptions options = CityLayoutPlanner.PlanningOptions.forTier(SettlementTier.VILLAGE, preset);
            CityLayoutPlan plan = CityLayoutPlanner.planCity(centerOrigin, preset, options, catalog, null);
            RoadNetworkPlan road = plan.roadNetwork();

            // 1. Solid street walkways: every road block and central avenue/plaza cell is solid, non-air, non-fluid
            Map<BlockPos, BlockState> roadAtSurface = new HashMap<>();
            for (RoadBlockOp op : road.roadBlocks()) {
                assertFalse(op.state().isAir(), preset + " road op is air at " + op.pos());
                assertTrue(op.state().getFluidState().isEmpty(), preset + " road op is fluid at " + op.pos());
                if (op.pos().getY() == surfaceY) {
                    roadAtSurface.put(op.pos(), op.state());
                }
            }
            assertFalse(road.roadBlocks().isEmpty(), preset + " produced empty road blocks");
            for (int x = plan.cityBounds().minX(); x <= plan.cityBounds().maxX(); x++) {
                boolean insideLot = false;
                for (var lot : plan.lots()) {
                    BoundingBox f = lot.footprint();
                    if (x >= f.minX() && x <= f.maxX() && centerOrigin.getZ() >= f.minZ() && centerOrigin.getZ() <= f.maxZ()) {
                        insideLot = true;
                        break;
                    }
                }
                if (!insideLot) {
                    BlockPos surfPos = new BlockPos(x, surfaceY, centerOrigin.getZ());
                    assertNotNull(roadAtSurface.get(surfPos), preset + " has street gap along EW avenue at " + surfPos);
                }
            }

            // 2. Guaranteed Minecraft Beacon (either clocktower lot or fallback Civic Beacon Monument)
            BlockPos beaconPos = RoadNetworkPlanner.resolveCityBeaconBlockPos(plan);
            assertNotNull(beaconPos, preset + " failed to resolve a city beacon position");
            if (preset == CityPreset.TIMBERLAND_HAMLET) {
                // Hamlet has no clocktower lot, so RoadNetworkPlanner lampBlocks must place the fallback Civic Beacon Monument
                Map<BlockPos, BlockState> monumentMap = new HashMap<>();
                for (RoadBlockOp op : road.lampBlocks()) {
                    monumentMap.put(op.pos(), op.state());
                }
                BlockState beaconState = monumentMap.get(beaconPos);
                assertNotNull(beaconState, "Timberland Hamlet fallback Civic Beacon Monument missing beacon op at " + beaconPos);
                assertEquals(Blocks.BEACON, beaconState.getBlock(),
                        "Timberland Hamlet fallback Civic Beacon Monument wrong block at " + beaconPos);
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockState base = roadAtSurface.get(beaconPos.offset(dx, -1, dz));
                        assertNotNull(base, "Fallback beacon 3x3 base missing at dx=" + dx + ", dz=" + dz);
                        assertTrue(isMineralBeaconBase(base.getBlock()),
                                "Fallback beacon base must be mineral block");
                    }
                }
            }

            // 3. Walled presets: 3-wide walkable catwalk, gate ladders, 4 corner watchtowers & archer patrol posts
            if (plan.includePerimeterWall()) {
                assertFalse(road.perimeterWallBlocks().isEmpty(), preset + " wall ops empty");
                boolean hasCatwalkSlabOrDeck = road.perimeterWallBlocks().stream()
                        .anyMatch(op -> op.pos().getY() == centerOrigin.getY() + 2 && !op.state().isAir());
                boolean hasLadder = road.perimeterWallBlocks().stream()
                        .anyMatch(op -> op.state().is(Blocks.LADDER));
                assertTrue(hasCatwalkSlabOrDeck, preset + " missing walkable catwalk deck at groundY+2");
                assertTrue(hasLadder, preset + " missing gate access ladder onto patrol wall");

                List<BlockPos> cornerPosts = RoadNetworkPlanner.computeCornerWatchtowerPatrolPosts(
                        plan.cityBounds(), centerOrigin.getY());
                assertEquals(4, cornerPosts.size(), preset + " should expose 4 corner watchtower patrol posts");
                for (BlockPos post : cornerPosts) {
                    assertTrue(post.getY() > centerOrigin.getY(), "Watchtower patrol post should be elevated");
                }
            }

            // 4. Underground City beacon sky-access skylight shaft carving
            if (preset == CityPreset.UNDERGROUND_CITY) {
                SimpleWorld undergroundWorld = new SimpleWorld(centerOrigin.getY());
                // Fill mountain overburden above the beacon
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        for (int y = beaconPos.getY() + 2; y <= beaconPos.getY() + 18; y++) {
                            undergroundWorld.blocks.put(new BlockPos(beaconPos.getX() + dx, y, beaconPos.getZ() + dz),
                                    Blocks.STONE.defaultBlockState());
                        }
                    }
                }
                CityTerrainPrepResult prep = RoadNetworkPlanner.planCitySitePrepAndGateApproaches(
                        undergroundWorld, plan, 8, Blocks.DIRT.defaultBlockState());
                Set<BlockPos> clearedToAir = new HashSet<>();
                for (var op : prep.sitePrepOps()) {
                    if (op.targetState().isAir()) {
                        clearedToAir.add(op.pos());
                    }
                }
                assertTrue(clearedToAir.contains(new BlockPos(beaconPos.getX(), beaconPos.getY() + 10, beaconPos.getZ())),
                        "Underground City site prep must carve vertical skylight shaft above beacon");
            }
        }
    }

    @Test
    void guardClassesAndTenLeaderRanksHaveDistinctLoadoutsAndStyles() {
        assertEquals(3, GuardCombatStyle.values().length);
        assertEquals("Swordsman", GuardCombatStyle.MELEE.displayName());
        assertEquals("Archer", GuardCombatStyle.RANGED.displayName());
        assertEquals("Battlemage", GuardCombatStyle.BATTLEMAGE.displayName());

        // Every tier from Hamlet upward deploys all 3 classes
        for (SettlementTier tier : List.of(SettlementTier.HAMLET, SettlementTier.VILLAGE, SettlementTier.TOWN)) {
            assertTrue(GuardLoadout.garrisonMeleeCount(tier) > 0, tier + " missing Swordsman guards");
            assertTrue(GuardLoadout.garrisonRangedCount(tier) > 0, tier + " missing Archer guards");
            assertTrue(GuardLoadout.garrisonBattlemageCount(tier) > 0, tier + " missing Battlemage guards");
            assertEquals(GuardLoadout.garrisonTotal(tier),
                    GuardLoadout.garrisonMeleeCount(tier)
                            + GuardLoadout.garrisonRangedCount(tier)
                            + GuardLoadout.garrisonBattlemageCount(tier));

            GuardLoadout melee = GuardLoadout.forTier(tier, GuardCombatStyle.MELEE);
            GuardLoadout ranged = GuardLoadout.forTier(tier, GuardCombatStyle.RANGED);
            GuardLoadout mage = GuardLoadout.forTier(tier, GuardCombatStyle.BATTLEMAGE);
            assertEquals(GuardCombatStyle.MELEE, melee.combatStyle());
            assertEquals(GuardCombatStyle.RANGED, ranged.combatStyle());
            assertEquals(GuardCombatStyle.BATTLEMAGE, mage.combatStyle());
        }

        // All 10 royal ranks have distinct trim + banner/tint signatures
        assertEquals(10, LeaderRank.values().length);
        Set<String> signatures = new HashSet<>();
        for (LeaderRank rank : LeaderRank.values()) {
            LeaderCombatLoadout loadout = LeaderCombatLoadout.forRank(rank);
            assertNotNull(loadout);
            String sig = loadout.trimPattern().location() + "|" + loadout.trimMaterial().location()
                    + "|" + loadout.bannerColor() + "|" + loadout.mainHand();
            assertTrue(signatures.add(sig), "Duplicate visual/equipment signature on rank " + rank + ": " + sig);
        }
    }

    @Test
    void packGatedPalettesFilterDynamicallyAndRemapCleanly() throws Exception {
        assertEquals(11, RegionalPalette.standardPalettes().size());
        assertEquals(15, RegionalPalette.values().length);

        List<String> vanillaOnly = List.of("vanilla", "mod_resources");
        List<RegionalPalette> defaultAvailable = RegionalPalette.availableForPacks(vanillaOnly);
        assertEquals(11, defaultAvailable.size(), "Pack-gated palettes must stay hidden with vanilla-only packs");
        assertFalse(defaultAvailable.contains(RegionalPalette.PROGRAMMER_ART_HERITAGE));
        assertFalse(defaultAvailable.contains(RegionalPalette.HIGH_CONTRAST_CITADEL));
        assertFalse(defaultAvailable.contains(RegionalPalette.WINTER_DROP_FROST));
        assertFalse(defaultAvailable.contains(RegionalPalette.TRADE_REBALANCE_GUILD));

        List<RegionalPalette> withProgrammerArt = RegionalPalette.availableForPacks(
                List.of("vanilla", "mod_resources", "programmer_art"));
        assertTrue(withProgrammerArt.contains(RegionalPalette.PROGRAMMER_ART_HERITAGE));
        assertFalse(withProgrammerArt.contains(RegionalPalette.HIGH_CONTRAST_CITADEL));

        List<RegionalPalette> withWinterAndTrade = RegionalPalette.availableForPacks(
                List.of("vanilla", "mod_resources", "vanilla/winter_drop", "builtin:trade_rebalance"));
        assertTrue(withWinterAndTrade.contains(RegionalPalette.WINTER_DROP_FROST));
        assertTrue(withWinterAndTrade.contains(RegionalPalette.TRADE_REBALANCE_GUILD));
        assertFalse(withWinterAndTrade.contains(RegionalPalette.PROGRAMMER_ART_HERITAGE));

        BlueprintBookSelection sel = BlueprintBookSelection.DEFAULT.withPalette(RegionalPalette.CRIMSON_BLACKSTONE);
        BlueprintBookSelection cycledVanilla = sel.cyclePalette(vanillaOnly);
        assertEquals(RegionalPalette.DEFAULT, cycledVanilla.palette(),
                "Vanilla cycle should wrap around standard palettes without leaking gated ones");
        BlueprintBookSelection cycledProgArt = sel.cyclePalette(List.of("vanilla", "programmer_art"));
        assertEquals(RegionalPalette.PROGRAMMER_ART_HERITAGE, cycledProgArt.palette(),
                "Cycling with programmer_art active should expose Classic Heritage");

        BlueprintDefinition sample = loadTemplatesFromResources(List.of("apothecary_shop"))
                .get(id("apothecary_shop"));
        for (RegionalPalette gated : List.of(
                RegionalPalette.PROGRAMMER_ART_HERITAGE,
                RegionalPalette.HIGH_CONTRAST_CITADEL,
                RegionalPalette.WINTER_DROP_FROST,
                RegionalPalette.TRADE_REBALANCE_GUILD
        )) {
            BlueprintDefinition themed = PaletteRemapper.apply(sample, gated);
            assertEquals(sample.blocks().size(), themed.blocks().size(),
                    "Pack-gated palette " + gated + " lost blocks during remapping");
            assertNotNull(RoadNetworkPlanner.planNetwork(
                    BlockPos.ZERO, new BoundingBox(-16, 0, -16, 16, 16, 16), List.of(), 3, gated, true));
            assertNotNull(CityLandscapingPlanner.planOutdoorDecor(
                    BlockPos.ZERO, new BoundingBox(-16, 0, -16, 16, 16, 16), List.of(), new HashSet<>(), new HashSet<>(), 1, 1, gated, true));
            assertNotNull(ExteriorPolishPlanner.planPolish(
                    new SimpleWorld(0), new BoundingBox(-5, 0, -5, 5, 5, 5), BlockPos.ZERO, Direction.NORTH, gated,
                    "Shop", "village", Config.getExteriorPolishConfig(), null));
            assertNotNull(ExteriorDoorwayStairPlanner.planDoorwayStairs(
                    new SimpleWorld(0), sample, BlockPos.ZERO, gated, null));
        }
    }

    @Test
    void survivalRecipeUnlockAdvancementsAndGameModeSyncWorkCleanly() throws Exception {
        for (String recipeId : RECIPE_IDS) {
            String recipePath = "data/charterwright/recipe/" + recipeId + ".json";
            try (InputStream stream = getClass().getClassLoader().getResourceAsStream(recipePath)) {
                assertNotNull(stream, "Missing recipe JSON: " + recipePath);
                JsonObject obj = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
                assertEquals("charterwright:" + recipeId, obj.getAsJsonObject("result").get("id").getAsString());
            }

            String advPath = "data/charterwright/advancement/recipes/misc/" + recipeId + ".json";
            try (InputStream stream = getClass().getClassLoader().getResourceAsStream(advPath)) {
                assertNotNull(stream, "Missing recipe advancement JSON: " + advPath);
                JsonObject obj = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
                assertEquals("minecraft:recipes/root", obj.get("parent").getAsString());
                String rewarded = obj.getAsJsonObject("rewards").getAsJsonArray("recipes").get(0).getAsString();
                assertEquals("charterwright:" + recipeId, rewarded);
            }
        }

        assertTrue(RecipeUnlockHandler.shouldForceRecipeSyncOnGameModeChange(GameType.SURVIVAL));
        assertTrue(RecipeUnlockHandler.shouldForceRecipeSyncOnGameModeChange(GameType.ADVENTURE));
        assertFalse(RecipeUnlockHandler.shouldForceRecipeSyncOnGameModeChange(GameType.CREATIVE));
        assertFalse(RecipeUnlockHandler.shouldForceRecipeSyncOnGameModeChange(GameType.SPECTATOR));
    }
}
