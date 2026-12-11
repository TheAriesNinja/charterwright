package com.ariesninja.charterwright;

import com.ariesninja.charterwright.ai.ParametricBlueprintCompiler;
import com.ariesninja.charterwright.ai.SemanticBuildingPlan;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.city.CityFarmPlanner;
import com.ariesninja.charterwright.city.CityLayoutPlan;
import com.ariesninja.charterwright.city.CityLayoutPlanner;
import com.ariesninja.charterwright.city.CityPreset;
import com.ariesninja.charterwright.city.RoadNetworkPlanner;
import com.ariesninja.charterwright.city.ZonedLot;
import com.ariesninja.charterwright.economy.CitizenEconomyService;
import com.ariesninja.charterwright.entity.CitizenProfession;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.CraftingTableBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Milestone160Stage1QaAuditTest {

    private static final List<String> BUILT_IN_TEMPLATES = List.of(
            "watchpost_starter", "timber_cabin", "woodcutter_shack", "hunter_cabin", "storage_shed",
            "blacksmith_forge", "bakery_mill", "farmhouse_barn", "granary_silo", "guard_tower",
            "tavern_inn", "chapel_stone", "market_hall", "apothecary_shop", "stables_yard",
            "castle_keep", "guildhall_manor", "barracks_hall", "library_archive", "gatehouse_fort",
            "charter_hall", "supply_depot"
    );

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    @AfterEach
    void resetRegistry() {
        TemplateRegistry.registerDefaults();
    }

    private static Map<ResourceLocation, BlueprintDefinition> loadBuiltInCatalog() throws Exception {
        Map<ResourceLocation, BlueprintDefinition> map = new LinkedHashMap<>();
        BlueprintDefinition fallback = TemplateRegistry.get(
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "watchpost_starter")).orElseThrow();
        map.put(fallback.id(), fallback);
        for (String name : BUILT_IN_TEMPLATES) {
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, name);
            String path = "/data/charterwright/charterwright_templates/" + name + ".json";
            try (InputStream in = Milestone160Stage1QaAuditTest.class.getResourceAsStream(path)) {
                if (in == null) {
                    continue;
                }
                BlueprintDefinition def = BlueprintDefinition.fromJson(
                        id,
                        JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject()
                );
                map.put(id, def);
            }
        }
        return map;
    }

    @Test
    void versionBumpProfessionsSkinsAndMoraleTradeDiscounts() throws Exception {
        try (InputStream tomlStream = getClass().getClassLoader().getResourceAsStream("META-INF/neoforge.mods.toml")) {
            assertNotNull(tomlStream, "Missing generated META-INF/neoforge.mods.toml");
            String toml = new String(tomlStream.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(toml.contains("version=\"1.6.0\""), "Generated mods.toml must declare version=1.6.0");
        }

        assertEquals(14, CitizenProfession.values().length);
        assertEquals(CitizenProfession.MASON, CitizenProfession.fromString("miner"));
        assertEquals(CitizenProfession.HERDER, CitizenProfession.fromString("rancher"));
        assertEquals(CitizenProfession.HERDER, CitizenProfession.resolveForSingleBuilding(
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "city_cattle_farm_medium"),
                "Cattle Ranch"
        ).citizenProfession());

        for (CitizenProfession profession : CitizenProfession.values()) {
            String texPath = "/assets/charterwright/textures/entity/citizen/" + profession.id() + ".png";
            try (InputStream in = Milestone160Stage1QaAuditTest.class.getResourceAsStream(texPath)) {
                assertNotNull(in, "Missing citizen skin texture: " + texPath);
                BufferedImage img = ImageIO.read(in);
                assertNotNull(img, "Corrupt citizen PNG: " + texPath);
                assertEquals(64, img.getWidth(), "Citizen skin must be 64x64: " + texPath);
                assertEquals(64, img.getHeight(), "Citizen skin must be 64x64: " + texPath);
            }
        }

        // Preserve established tier roster counts
        assertEquals(2, CitizenProfession.rosterFor(SettlementTier.OUTPOST, false).size());
        assertEquals(5, CitizenProfession.rosterFor(SettlementTier.HAMLET, false).size());
        assertEquals(8, CitizenProfession.rosterFor(SettlementTier.VILLAGE, false).size());
        assertEquals(12, CitizenProfession.rosterFor(SettlementTier.TOWN, false).size());
        assertEquals(14, CitizenProfession.rosterFor(SettlementTier.TOWN, true).size());

        // High morale improves trade value on every profession
        for (CitizenProfession profession : CitizenProfession.values()) {
            MerchantOffers normal = profession.createOffers(null, CitizenEconomyService.MORALE_BASE);
            MerchantOffers boosted = profession.createOffers(null, CitizenEconomyService.MORALE_HIGH_THRESHOLD);
            assertEquals(normal.size(), boosted.size());
            boolean anyImproved = false;
            for (int i = 0; i < normal.size(); i++) {
                MerchantOffer n = normal.get(i);
                MerchantOffer b = boosted.get(i);
                assertTrue(b.getBaseCostA().getCount() <= n.getBaseCostA().getCount());
                assertTrue(b.getResult().getCount() >= n.getResult().getCount());
                if (b.getBaseCostA().getCount() < n.getBaseCostA().getCount()
                        || b.getResult().getCount() > n.getResult().getCount()) {
                    anyImproved = true;
                }
            }
            assertTrue(anyImproved, "Expected morale trade improvement for " + profession.id());
        }
    }

    @Test
    void citizenEconomyWorkCyclesMoraleAndStockpileRouting() {
        int baseMorale = CitizenEconomyService.computeMorale(false, false);
        int housedMorale = CitizenEconomyService.computeMorale(true, true);
        assertEquals(CitizenEconomyService.MORALE_BASE, baseMorale);
        assertTrue(housedMorale >= CitizenEconomyService.MORALE_HIGH_THRESHOLD);
        assertTrue(CitizenEconomyService.computeWorkIntervalTicks(housedMorale)
                < CitizenEconomyService.computeWorkIntervalTicks(baseMorale));

        ItemStackHandler stockpile = new ItemStackHandler(18);
        assertTrue(CitizenEconomyService.produceForProfession(CitizenProfession.RESIDENT, 0, false).isEmpty());
        for (CitizenProfession profession : CitizenProfession.values()) {
            if (profession.isResidentialOnly()) {
                continue;
            }
            List<ItemStack> normalProd = CitizenEconomyService.produceForProfession(profession, 0, false);
            List<ItemStack> highProd = CitizenEconomyService.produceForProfession(profession, 0, true);
            assertFalse(normalProd.isEmpty(), profession + " must produce items");
            int normalTotal = normalProd.stream().mapToInt(ItemStack::getCount).sum();
            int highTotal = highProd.stream().mapToInt(ItemStack::getCount).sum();
            assertTrue(highTotal > normalTotal, "High morale must raise output for " + profession);

            ItemStackHandler smallDepot = new ItemStackHandler(9);
            CitizenEconomyService.StockpileDepositResult deposit =
                    CitizenEconomyService.depositToSettlementStockpile(List.of(smallDepot), highProd);
            assertEquals(highTotal, deposit.itemsInserted());
            assertEquals(0, deposit.itemsOverflowed());
        }

        // Overflow safety when stockpile is full
        ItemStackHandler fullHandler = new ItemStackHandler(1);
        fullHandler.setStackInSlot(0, new ItemStack(net.minecraft.world.item.Items.COBBLESTONE, 64));
        CitizenEconomyService.StockpileDepositResult fullResult = CitizenEconomyService.depositToSettlementStockpile(
                List.of(fullHandler),
                CitizenEconomyService.produceForProfession(CitizenProfession.WOODCUTTER, 1, false)
        );
        assertEquals(0, fullResult.itemsInserted());
        assertTrue(fullResult.itemsOverflowed() > 0);
        assertEquals(18, stockpile.getSlots());
    }

    @Test
    void everyCityTierIncludesDedicatedNonOverlappingCropAndCattleFarms() throws Exception {
        Map<ResourceLocation, BlueprintDefinition> catalog = loadBuiltInCatalog();
        assertFalse(TemplateRegistry.all().keySet().stream()
                        .anyMatch(id -> CityFarmPlanner.isCropFarm(id) || CityFarmPlanner.isCattleFarm(id)),
                "Standalone TemplateRegistry must not contain city-exclusive farm blueprints");

        BlockPos center = new BlockPos(0, 64, 0);
        for (SettlementTier tier : SettlementTier.values()) {
            CityLayoutPlanner.PlanningOptions opts =
                    CityLayoutPlanner.PlanningOptions.forTier(tier, CityPreset.MEDIEVAL_MARKET_TOWN);
            CityLayoutPlan plan = CityLayoutPlanner.planCity(center, CityPreset.MEDIEVAL_MARKET_TOWN, opts, catalog, null);

            List<ZonedLot> cropFarms = plan.lots().stream()
                    .filter(lot -> CityFarmPlanner.isCropFarm(lot.templateId()))
                    .toList();
            List<ZonedLot> cattleFarms = plan.lots().stream()
                    .filter(lot -> CityFarmPlanner.isCattleFarm(lot.templateId()))
                    .toList();

            assertEquals(1, cropFarms.size(), tier + " city must include exactly 1 dedicated Crop Farm");
            assertEquals(1, cattleFarms.size(), tier + " city must include exactly 1 dedicated Cattle Farm");

            List<ZonedLot> lots = plan.lots();
            for (int i = 0; i < lots.size(); i++) {
                ZonedLot a = lots.get(i);
                assertTrue(a.footprint().minX() >= plan.cityBounds().minX()
                                && a.footprint().maxX() <= plan.cityBounds().maxX()
                                && a.footprint().minZ() >= plan.cityBounds().minZ()
                                && a.footprint().maxZ() <= plan.cityBounds().maxZ(),
                        tier + " lot " + a.lotId() + " escaped cityBounds");
                for (int j = i + 1; j < lots.size(); j++) {
                    assertFalse(a.footprint().intersects(lots.get(j).footprint()),
                            tier + " lots overlapped: " + a.lotId() + " & " + lots.get(j).lotId());
                }
            }

            BlueprintDefinition cropBp = CityFarmPlanner.get(cropFarms.getFirst().templateId()).orElseThrow();
            assertTrue(cropBp.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof FarmBlock));
            assertTrue(cropBp.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof CropBlock));
            assertTrue(cropBp.blocks().values().stream().anyMatch(s -> s.is(Blocks.WATER)));
            assertTrue(cropBp.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof ComposterBlock));
            assertTrue(cropBp.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof ChestBlock));

            BlueprintDefinition cattleBp = CityFarmPlanner.get(cattleFarms.getFirst().templateId()).orElseThrow();
            assertTrue(cattleBp.blocks().values().stream().anyMatch(s -> s.is(Blocks.HAY_BLOCK)));
            assertTrue(cattleBp.blocks().values().stream().anyMatch(s -> s.is(Blocks.CAULDRON)));
            assertTrue(cattleBp.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof FenceBlock));
            assertTrue(cattleBp.markers().containsKey("pasture_spawn"));
        }

        assertEquals(2, CityFarmPlanner.cattleSpawnCountForCityWidth(48));
        assertEquals(3, CityFarmPlanner.cattleSpawnCountForCityWidth(80));
        assertEquals(4, CityFarmPlanner.cattleSpawnCountForCityWidth(144));
    }

    @Test
    void richPass2InteriorFurnishingsForTimberCabinAndAiThemes() throws Exception {
        Map<ResourceLocation, BlueprintDefinition> catalog = loadBuiltInCatalog();
        BlueprintDefinition cabin = catalog.get(
                ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "timber_cabin"));
        assertNotNull(cabin);
        assertTrue(ParametricBlueprintCompiler.countInteriorFurnishingBlocks(cabin) >= 12,
                "timber_cabin should have >= 12 interior furnishing/lighting blocks");
        assertTrue(cabin.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof BedBlock));
        assertTrue(cabin.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof CraftingTableBlock));
        assertTrue(cabin.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof AbstractFurnaceBlock));
        assertTrue(cabin.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof ChestBlock));
        assertTrue(cabin.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof BarrelBlock));
        assertTrue(cabin.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof CarpetBlock));
        assertTrue(cabin.blocks().values().stream().anyMatch(s -> s.is(Blocks.BOOKSHELF)));
        assertFalse(cabin.blocks().containsKey(new BlockPos(3, 1, 1)), "Doorway inward cell must stay clear");

        String[] themes = {"residential timber tavern", "blacksmith forge", "royal library", "apothecary potion shop"};
        for (int i = 0; i < themes.length; i++) {
            SemanticBuildingPlan sem = new SemanticBuildingPlan(
                    "medieval",
                    themes[i],
                    9,
                    9,
                    4,
                    2,
                    SemanticBuildingPlan.RoofType.GABLE,
                    1,
                    1,
                    SemanticBuildingPlan.Palette.DEFAULTS,
                    List.of(),
                    List.of("lanterns", "flower pot")
            );
            BlueprintDefinition compiled = ParametricBlueprintCompiler.compile(
                    ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "ai_theme_" + i),
                    sem
            );
            assertTrue(ParametricBlueprintCompiler.countInteriorFurnishingBlocks(compiled) >= 8,
                    "Compiled 9x9 theme '" + themes[i] + "' should have >= 8 Pass-2 furnishings");
            BlockPos entrance = compiled.markers().get("entrance").getFirst();
            BlockState inward = compiled.blocks().get(new BlockPos(entrance.getX(), 1, entrance.getZ() + 1));
            assertTrue(inward == null || inward.isAir(),
                    "Compiled entrance threshold must stay clear for " + themes[i]);
        }

        // Fallback post-processor scales target count by footprint
        assertEquals(8, ParametricBlueprintCompiler.desiredFurnishingsForFootprint(9, 9));
        assertEquals(6, ParametricBlueprintCompiler.desiredFurnishingsForFootprint(7, 7));
        assertEquals(4, ParametricBlueprintCompiler.desiredFurnishingsForFootprint(5, 5));
    }

    @Test
    void outdoorLandscapingPlacesVariedDecorSafelyAndFeedsDemolitionManifest() throws Exception {
        Map<ResourceLocation, BlueprintDefinition> catalog = loadBuiltInCatalog();
        BlockPos center = new BlockPos(0, 64, 0);

        CityLayoutPlan plan = CityLayoutPlanner.planCity(
                center,
                CityPreset.MEDIEVAL_MARKET_TOWN,
                CityLayoutPlanner.PlanningOptions.fromPreset(CityPreset.MEDIEVAL_MARKET_TOWN),
                catalog,
                null
        );
        RoadNetworkPlanner.RoadNetworkPlan roads = plan.roadNetwork();
        List<RoadNetworkPlanner.RoadBlockOp> decor = roads.decorBlocks();
        assertFalse(decor.isEmpty(), "City RoadNetworkPlan must generate outdoor decorBlocks");

        boolean hasWellWater = decor.stream().anyMatch(op -> op.state().is(Blocks.WATER));
        boolean hasPersistentTreeLeaves = decor.stream().anyMatch(op ->
                op.state().getBlock() instanceof LeavesBlock
                        && Boolean.TRUE.equals(op.state().getValue(LeavesBlock.PERSISTENT)));
        boolean hasBench = decor.stream().anyMatch(op -> op.state().getBlock() instanceof StairBlock);
        boolean hasFlowerOrCargo = decor.stream().anyMatch(op ->
                op.state().is(Blocks.BARREL) || op.state().is(Blocks.HAY_BLOCK)
                        || op.state().is(Blocks.POPPY) || op.state().is(Blocks.CORNFLOWER)
                        || op.state().is(Blocks.DANDELION));

        assertTrue(hasWellWater, "Outdoor landscaping should include a courtyard well/fountain");
        assertTrue(hasPersistentTreeLeaves, "Outdoor landscaping should include persistent-leaf sculpted trees");
        assertTrue(hasBench, "Outdoor landscaping should include avenue benches");
        assertTrue(hasFlowerOrCargo, "Outdoor landscaping should include flowers or market cargo");

        // Verify all decor ops fit cleanly inside cityBounds and avoid all lots & entrances
        Set<BlockPos> roadSurfaceXZ = new HashSet<>();
        for (RoadNetworkPlanner.RoadBlockOp rop : roads.roadBlocks()) {
            roadSurfaceXZ.add(new BlockPos(rop.pos().getX(), 0, rop.pos().getZ()));
        }
        Set<RoadNetworkPlanner.RoadBlockOp> orderedSet = new HashSet<>(roads.allOrderedOps());
        BoundingBox bounds = plan.cityBounds();

        for (RoadNetworkPlanner.RoadBlockOp op : decor) {
            BlockPos p = op.pos();
            assertTrue(orderedSet.contains(op), "Decor op must be included in allOrderedOps() for demolition tracking");
            assertTrue(p.getX() >= bounds.minX() && p.getX() <= bounds.maxX()
                            && p.getZ() >= bounds.minZ() && p.getZ() <= bounds.maxZ(),
                    "Decor escaped cityBounds: " + p);
            for (ZonedLot lot : plan.lots()) {
                BoundingBox f = lot.footprint();
                assertFalse(p.getX() >= f.minX() && p.getX() <= f.maxX()
                                && p.getZ() >= f.minZ() && p.getZ() <= f.maxZ(),
                        "Decor overlapped lot " + lot.lotId() + " at " + p);
                BlockPos conn = lot.roadConnectionPoint();
                assertFalse(Math.abs(p.getX() - conn.getX()) <= 1 && Math.abs(p.getZ() - conn.getZ()) <= 1,
                        "Decor encroached on entrance of lot " + lot.lotId() + " at " + p);
            }
            if (p.getY() >= center.getY()) {
                assertFalse(roadSurfaceXZ.contains(new BlockPos(p.getX(), 0, p.getZ())),
                        "Decor obstructed road surface at " + p);
            }
        }
    }
}
