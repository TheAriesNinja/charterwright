package com.ariesninja.charterwright;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TemplateRegistry.PlacedBlock;
import com.ariesninja.charterwright.blueprint.BlueprintReloadListener;
import com.ariesninja.charterwright.blueprint.BlueprintTransformer;
import com.ariesninja.charterwright.economy.BlueprintMaterialCalculator;
import com.ariesninja.charterwright.engine.PlacementSorter;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.BaseTorchBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BrewingStandBlock;
import net.minecraft.world.level.block.CartographyTableBlock;
import net.minecraft.world.level.block.CauldronBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.CraftingTableBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.minecraft.world.level.block.GrindstoneBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.LoomBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SmithingTableBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.StonecutterBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies all 20 furnished built-in templates across Outpost, Hamlet, Village, and Town tiers
 * load cleanly from mod resources without AI/external datapacks and pass all structural,
 * furnishing, rotation/mirror, sorting, and survival material checks.
 */
class BuiltInBlueprintPackTest {

    private static final List<String> OUTPOST_TEMPLATES = List.of(
            "watchpost_starter", "cottage_oak", "woodcutter_shack", "hunter_cabin", "storage_shed"
    );
    private static final List<String> HAMLET_TEMPLATES = List.of(
            "blacksmith_forge", "bakery_mill", "farmhouse_barn", "granary_silo", "guard_tower"
    );
    private static final List<String> VILLAGE_TEMPLATES = List.of(
            "tavern_inn", "chapel_stone", "market_hall", "apothecary_shop", "stables_yard"
    );
    private static final List<String> TOWN_TEMPLATES = List.of(
            "castle_keep", "guildhall_manor", "barracks_hall", "library_archive", "gatehouse_fort"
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

    @Test
    void allTwentyFurnishedTemplatesLoadValidateAndTransformCleanly() throws Exception {
        Map<String, List<String>> tiers = new LinkedHashMap<>();
        tiers.put("outpost", OUTPOST_TEMPLATES);
        tiers.put("hamlet", HAMLET_TEMPLATES);
        tiers.put("village", VILLAGE_TEMPLATES);
        tiers.put("town", TOWN_TEMPLATES);

        Map<ResourceLocation, JsonElement> jsonMap = new LinkedHashMap<>();
        for (List<String> names : tiers.values()) {
            for (String name : names) {
                String path = "data/charterwright/charterwright_templates/" + name + ".json";
                try (InputStream stream = getClass().getClassLoader().getResourceAsStream(path)) {
                    assertNotNull(stream, "Missing built-in blueprint JSON: " + path);
                    try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                        jsonMap.put(id(name), JsonParser.parseReader(reader));
                    }
                }
            }
        }

        BlueprintReloadListener listener = new BlueprintReloadListener(BuiltInRegistries.BLOCK.asLookup());
        int loadedCount = listener.loadFromJsonMap(jsonMap);
        assertEquals(20, loadedCount, "Expected all 20 furnished templates to parse cleanly");

        for (Map.Entry<String, List<String>> tierEntry : tiers.entrySet()) {
            String expectedCategory = tierEntry.getKey();
            for (String name : tierEntry.getValue()) {
                BlueprintDefinition bp = TemplateRegistry.get(id(name))
                        .orElseThrow(() -> new AssertionError("Missing registered template: " + name));

                assertEquals(expectedCategory, bp.category(), "Category mismatch for " + name);
                assertTrue(bp.size().getX() <= 24 && bp.size().getZ() <= 24,
                        () -> name + " exceeds 24x24 max footprint: " + bp.size());
                int minDim = switch (expectedCategory) {
                    case "outpost" -> 7;
                    case "hamlet" -> 10;
                    case "village" -> 14;
                    case "town" -> 18;
                    default -> 1;
                };
                int maxDim = switch (expectedCategory) {
                    case "outpost" -> 10;
                    case "hamlet" -> 14;
                    case "village" -> 18;
                    case "town" -> 24;
                    default -> 24;
                };
                assertTrue(bp.size().getX() >= minDim && bp.size().getX() <= maxDim
                                && bp.size().getZ() >= minDim && bp.size().getZ() <= maxDim,
                        () -> name + " size " + bp.size() + " outside tier bounds [" + minDim + ".." + maxDim + "]");
                assertTrue(bp.markers().containsKey("entrance") && !bp.markers().get("entrance").isEmpty(),
                        () -> name + " missing entrance marker");

                verifyFurnishingsAndBlockStates(name, bp);
                verifyTransformsAndSortingAndMaterials(name, bp);
            }
        }
    }

    private void verifyFurnishingsAndBlockStates(String name, BlueprintDefinition bp) {
        Map<BlockPos, BlockState> blocks = bp.blocks();
        int bedFeet = 0;
        int doorLower = 0;
        int seatingCount = 0;
        int workstationCount = 0;
        int storageCount = 0;
        int lightCount = 0;

        for (Map.Entry<BlockPos, BlockState> entry : blocks.entrySet()) {
            BlockPos pos = entry.getKey();
            BlockState state = entry.getValue();
            Block block = state.getBlock();

            if (block instanceof BedBlock) {
                if (state.getValue(BedBlock.PART) == BedPart.FOOT) {
                    bedFeet++;
                    Direction bedFacing = state.getValue(BedBlock.FACING);
                    BlockPos headPos = pos.relative(bedFacing);
                    BlockState headState = blocks.get(headPos);
                    assertNotNull(headState, name + " missing bed head at " + headPos);
                    assertEquals(block, headState.getBlock(), name + " bed color mismatch");
                    assertEquals(BedPart.HEAD, headState.getValue(BedBlock.PART));
                    assertEquals(bedFacing, headState.getValue(BedBlock.FACING));

                    // Solid base beneath both halves + 2 blocks air headroom + at least 1 walkable side space
                    assertTrue(blocks.containsKey(pos.below()), name + " missing floor under bed foot");
                    assertTrue(blocks.containsKey(headPos.below()), name + " missing floor under bed head");
                    assertNull(blocks.get(pos.above()), name + " blocked y+1 above bed foot");
                    assertNull(blocks.get(pos.above(2)), name + " blocked y+2 above bed foot");
                    assertNull(blocks.get(headPos.above()), name + " blocked y+1 above bed head");
                    assertNull(blocks.get(headPos.above(2)), name + " blocked y+2 above bed head");

                    boolean hasAdjacentWalkable = hasWalkableSideSpace(blocks, pos)
                            || hasWalkableSideSpace(blocks, headPos);
                    assertTrue(hasAdjacentWalkable, name + " bed at " + pos + " has no walkable side access");
                }
            }

            if (block instanceof DoorBlock && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER) {
                doorLower++;
                BlockState upper = blocks.get(pos.above());
                assertNotNull(upper, name + " missing upper door half at " + pos.above());
                assertEquals(block, upper.getBlock(), name + " door material mismatch");
                assertEquals(DoubleBlockHalf.UPPER, upper.getValue(DoorBlock.HALF));
                assertEquals(state.getValue(DoorBlock.FACING), upper.getValue(DoorBlock.FACING));
                assertEquals(state.getValue(DoorBlock.HINGE), upper.getValue(DoorBlock.HINGE));
            }

            if (block instanceof StairBlock
                    && pos.getX() > 0 && pos.getX() < bp.size().getX() - 1
                    && pos.getZ() > 0 && pos.getZ() < bp.size().getZ() - 1) {
                seatingCount++;
            }

            if (isWorkstation(block)) {
                workstationCount++;
            }

            if (block instanceof ChestBlock || block instanceof BarrelBlock) {
                storageCount++;
                if (block instanceof ChestBlock) {
                    BlockState above = blocks.get(pos.above());
                    if (above != null) {
                        assertTrue(above.getBlock() instanceof SlabBlock
                                        || above.getBlock() instanceof StairBlock
                                        || above.getBlock() instanceof LanternBlock,
                                name + " chest headroom blocked at " + pos.above() + " by " + above);
                    }
                }
            }

            if (block instanceof LanternBlock) {
                lightCount++;
                if (state.getValue(LanternBlock.HANGING)) {
                    assertTrue(blocks.containsKey(pos.above()), name + " hanging lantern unsupported at " + pos);
                } else {
                    assertTrue(blocks.containsKey(pos.below()), name + " standing lantern unsupported at " + pos);
                }
            } else if (block instanceof WallTorchBlock) {
                lightCount++;
                Direction wallDir = state.getValue(WallTorchBlock.FACING).getOpposite();
                assertTrue(blocks.containsKey(pos.relative(wallDir)), name + " wall torch unsupported at " + pos);
            } else if (block instanceof BaseTorchBlock) {
                lightCount++;
                assertTrue(blocks.containsKey(pos.below()), name + " torch unsupported at " + pos);
            } else if (block instanceof LadderBlock) {
                Direction wallDir = state.getValue(LadderBlock.FACING).getOpposite();
                assertTrue(blocks.containsKey(pos.relative(wallDir)), name + " ladder unsupported at " + pos);
            }
        }

        assertTrue(bedFeet >= 1, name + " must have at least 1 bed");
        assertTrue(doorLower >= 1, name + " must have at least 1 door");
        assertTrue(seatingCount >= 1, name + " must have interior seating/stairs");
        assertTrue(workstationCount >= 1, name + " must have at least 1 workstation");
        assertTrue(storageCount >= 1, name + " must have chest/barrel storage");
        assertTrue(lightCount >= 1, name + " must have interior lighting");
    }

    private static boolean hasWalkableSideSpace(Map<BlockPos, BlockState> blocks, BlockPos ref) {
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos adj = ref.relative(dir);
            if (!blocks.containsKey(adj) && !blocks.containsKey(adj.above()) && blocks.containsKey(adj.below())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isWorkstation(Block block) {
        return block instanceof CraftingTableBlock
                || block instanceof AbstractFurnaceBlock
                || block instanceof AnvilBlock
                || block instanceof GrindstoneBlock
                || block instanceof StonecutterBlock
                || block instanceof SmithingTableBlock
                || block instanceof CartographyTableBlock
                || block instanceof LoomBlock
                || block instanceof LecternBlock
                || block instanceof BrewingStandBlock
                || block instanceof ComposterBlock
                || block instanceof EnchantingTableBlock
                || block instanceof CauldronBlock
                || block == Blocks.FLETCHING_TABLE;
    }

    private void verifyTransformsAndSortingAndMaterials(String name, BlueprintDefinition bp) {
        for (Rotation rot : Rotation.values()) {
            for (Mirror mirror : Mirror.values()) {
                BlueprintDefinition transformed = BlueprintTransformer.transform(bp, rot, mirror);
                assertEquals(bp.blocks().size(), transformed.blocks().size(),
                        name + " dropped blocks under " + rot + "/" + mirror);
            }
        }

        List<PlacedBlock> placed = bp.blocks().entrySet().stream()
                .map(e -> new PlacedBlock(e.getKey(), e.getValue()))
                .toList();
        PlacementSorter.SortedPasses sorted = PlacementSorter.partition(placed);
        assertEquals(placed.size(), sorted.primaryPass().size() + sorted.secondaryPass().size());
        assertFalse(sorted.primaryPass().isEmpty(), name + " Pass 1 empty");
        assertFalse(sorted.secondaryPass().isEmpty(), name + " Pass 2 empty");

        int lastLowerDoor = -1;
        int firstUpperDoor = Integer.MAX_VALUE;
        int lastFootBed = -1;
        int firstHeadBed = Integer.MAX_VALUE;
        List<PlacedBlock> secondary = sorted.secondaryPass();
        for (int i = 0; i < secondary.size(); i++) {
            BlockState s = secondary.get(i).state();
            if (s.getBlock() instanceof DoorBlock) {
                if (s.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER) lastLowerDoor = Math.max(lastLowerDoor, i);
                else firstUpperDoor = Math.min(firstUpperDoor, i);
            } else if (s.getBlock() instanceof BedBlock) {
                if (s.getValue(BedBlock.PART) == BedPart.FOOT) lastFootBed = Math.max(lastFootBed, i);
                else firstHeadBed = Math.min(firstHeadBed, i);
            }
        }
        if (lastLowerDoor >= 0 && firstUpperDoor < Integer.MAX_VALUE) {
            assertTrue(lastLowerDoor < firstUpperDoor, name + " door LOWER must precede UPPER");
        }
        if (lastFootBed >= 0 && firstHeadBed < Integer.MAX_VALUE) {
            assertTrue(lastFootBed < firstHeadBed, name + " bed FOOT must precede HEAD");
        }

        Map<Item, Integer> mats = BlueprintMaterialCalculator.calculateRequirements(bp);
        assertFalse(mats.isEmpty(), name + " material list must not be empty");
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("charterwright", path);
    }
}
