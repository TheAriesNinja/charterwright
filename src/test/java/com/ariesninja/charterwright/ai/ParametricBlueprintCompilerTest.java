package com.ariesninja.charterwright.ai;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.FoundationMode;
import com.ariesninja.charterwright.api.TemplateRegistry.PlacedBlock;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.blueprint.BlueprintTransformer;
import com.ariesninja.charterwright.engine.PlacementSorter;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParametricBlueprintCompilerTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void compilesOneStoryGabledCabinWithWallsRoofDoorHalvesTorchesAndEntranceMarker() {
        SemanticBuildingPlan plan = new SemanticBuildingPlan(
                "rustic_timber",
                "Timber Cabin",
                7,
                9,
                4,
                1,
                SemanticBuildingPlan.RoofType.GABLE,
                1,
                1,
                SemanticBuildingPlan.Palette.DEFAULTS,
                List.of(
                        new SemanticBuildingPlan.Opening("door", "front", 0, 1),
                        new SemanticBuildingPlan.Opening("window", "left", 0, 2)
                ),
                List.of("torches")
        );

        BlueprintDefinition compiled = ParametricBlueprintCompiler.compile(
                ResourceLocation.fromNamespaceAndPath("charterwright", "ai_timber_cabin"),
                plan
        );

        assertEquals(Direction.NORTH, compiled.defaultFacing());
        assertEquals(TerrainPolicy.SURFACE_CLEARING, compiled.defaultTerrainPolicy());
        assertEquals(FoundationMode.PERIMETER_ONLY, compiled.foundationMode());

        // Overhang=1 around 7x9 => total footprint 9x11
        assertEquals(9, compiled.size().getX());
        assertEquals(11, compiled.size().getZ());
        assertTrue(compiled.size().getY() >= 6);

        // Foundation at y=0 (wallMinX=1..7, wallMinZ=1..9)
        assertTrue(compiled.blocks().get(new BlockPos(1, 0, 1)).is(Blocks.COBBLESTONE));
        assertTrue(compiled.blocks().get(new BlockPos(4, 0, 5)).is(Blocks.OAK_PLANKS));

        // Centered north front door at wallMinX + 7/2 = 4, wallMinZ = 1
        List<BlockPos> entrances = compiled.markers().get("entrance");
        assertNotNull(entrances);
        assertEquals(List.of(new BlockPos(4, 1, 1)), entrances);

        BlockState lowerDoor = compiled.blocks().get(new BlockPos(4, 1, 1));
        BlockState upperDoor = compiled.blocks().get(new BlockPos(4, 2, 1));
        assertNotNull(lowerDoor);
        assertNotNull(upperDoor);
        assertTrue(lowerDoor.getBlock() instanceof DoorBlock);
        assertTrue(upperDoor.getBlock() instanceof DoorBlock);
        assertEquals(DoubleBlockHalf.LOWER, lowerDoor.getValue(DoorBlock.HALF));
        assertEquals(DoubleBlockHalf.UPPER, upperDoor.getValue(DoorBlock.HALF));
        assertEquals(Direction.NORTH, lowerDoor.getValue(DoorBlock.FACING));

        // Windows, roof stairs/slabs, and interior torches
        assertTrue(compiled.blocks().values().stream().anyMatch(s -> s.is(Blocks.GLASS_PANE)));
        assertTrue(compiled.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof StairBlock));
        assertTrue(compiled.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof SlabBlock));
        assertTrue(compiled.blocks().values().stream().anyMatch(s -> s.is(Blocks.TORCH)));

        // Must transform and sort cleanly via existing engine components
        BlueprintDefinition rotated = BlueprintTransformer.transform(compiled, Rotation.CLOCKWISE_90, Mirror.LEFT_RIGHT);
        assertEquals(compiled.blocks().size(), rotated.blocks().size());

        List<PlacedBlock> placed = compiled.blocks().entrySet().stream()
                .map(e -> new PlacedBlock(e.getKey(), e.getValue()))
                .toList();
        PlacementSorter.SortedPasses passes = PlacementSorter.partition(placed);
        assertFalse(passes.primaryPass().isEmpty());
        assertFalse(passes.secondaryPass().isEmpty());
    }

    @Test
    void compilesTwoStoryHippedManorWithInterFloorDeckLadderAndLanterns() {
        SemanticBuildingPlan plan = new SemanticBuildingPlan(
                "spruce_manor",
                "Northwatch Manor",
                11,
                11,
                4,
                2,
                SemanticBuildingPlan.RoofType.HIP,
                2,
                1,
                new SemanticBuildingPlan.Palette(
                        "stone_bricks",
                        "spruce_planks",
                        "spruce_log",
                        "oak_planks",
                        "spruce_stairs"
                ),
                List.of(new SemanticBuildingPlan.Opening("double_door", "front", 0, 2)),
                List.of("lanterns", "tables")
        );

        BlueprintDefinition compiled = ParametricBlueprintCompiler.compile(
                ResourceLocation.fromNamespaceAndPath("charterwright", "ai_northwatch_manor"),
                plan
        );

        assertEquals(13, compiled.size().getX());
        assertEquals(13, compiled.size().getZ());
        assertTrue(compiled.size().getY() >= 10);

        // Paired spruce double doors on front north wall (y=1..2)
        long lowerDoors = compiled.blocks().values().stream()
                .filter(s -> s.getBlock() instanceof DoorBlock && s.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER)
                .count();
        long upperDoors = compiled.blocks().values().stream()
                .filter(s -> s.getBlock() instanceof DoorBlock && s.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER)
                .count();
        assertEquals(2, lowerDoors);
        assertEquals(2, upperDoors);

        // Inter-floor deck at y=4 (floor 0 deckY = 1 + 4 - 2 + 1 = 4)
        assertTrue(compiled.blocks().get(new BlockPos(5, 4, 5)).is(Blocks.OAK_PLANKS));

        // Second-floor windows at wallStartY(1 + 4 = 5) + 1 = 6
        assertTrue(compiled.blocks().get(new BlockPos(1, 6, 6)).is(Blocks.GLASS_PANE));

        // Multi-story ladder & lanterns
        assertTrue(compiled.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof LadderBlock));
        assertTrue(compiled.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof LanternBlock));
        assertTrue(compiled.blocks().values().stream().anyMatch(s -> s.is(Blocks.SPRUCE_STAIRS)));
    }

    @Test
    void sanitizesUnsafeOrUnknownPaletteBlocksAndSupportsFlatRoof() {
        SemanticBuildingPlan unsafePlan = new SemanticBuildingPlan(
                "fortress",
                "Safe Bunker",
                7,
                7,
                3,
                1,
                SemanticBuildingPlan.RoofType.FLAT,
                0,
                0,
                new SemanticBuildingPlan.Palette(
                        "minecraft:bedrock",
                        "nonexistent_block_id",
                        "minecraft:tnt",
                        "minecraft:water",
                        "minecraft:command_block"
                ),
                List.of(),
                List.of()
        );

        BlueprintDefinition compiled = ParametricBlueprintCompiler.compile(
                ResourceLocation.fromNamespaceAndPath("charterwright", "ai_safe_bunker"),
                unsafePlan
        );

        assertEquals(7, compiled.size().getX());
        assertEquals(7, compiled.size().getZ());
        assertFalse(compiled.blocks().values().stream().anyMatch(s ->
                s.is(Blocks.BEDROCK) || s.is(Blocks.TNT) || s.is(Blocks.WATER) || s.is(Blocks.COMMAND_BLOCK)));
        assertTrue(compiled.blocks().get(new BlockPos(0, 0, 0)).is(Blocks.COBBLESTONE));
        assertTrue(compiled.blocks().get(new BlockPos(1, 1, 0)).is(Blocks.OAK_PLANKS));
    }
}
