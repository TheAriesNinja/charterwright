package com.ariesninja.charterwright.economy;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.FoundationMode;
import com.ariesninja.charterwright.api.TerrainPolicy;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class BlueprintMaterialCalculatorTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void materialRequirementValidatesPositiveCountsAndNonAirItem() {
        assertThrows(NullPointerException.class, () -> new MaterialRequirement(null, 1));
        assertThrows(IllegalArgumentException.class, () -> new MaterialRequirement(Items.AIR, 1));
        assertThrows(IllegalArgumentException.class, () -> new MaterialRequirement(Items.OAK_PLANKS, 0));
        assertThrows(IllegalArgumentException.class, () -> new MaterialRequirement(Items.OAK_PLANKS, -4));

        MaterialRequirement req = new MaterialRequirement(Items.OAK_PLANKS, 12);
        assertEquals(Items.OAK_PLANKS, req.item());
        assertEquals(12, req.count());
    }

    @Test
    void foldsDoorsBedsDoublePlantsAndSlabsWithoutCountingDuplicates() {
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        // Two-half oak door -> 1 OAK_DOOR
        blocks.put(new BlockPos(0, 0, 0), Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        blocks.put(new BlockPos(0, 1, 0), Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));

        // Two-part red bed -> 1 RED_BED
        blocks.put(new BlockPos(1, 0, 0), Blocks.RED_BED.defaultBlockState().setValue(BedBlock.PART, BedPart.FOOT));
        blocks.put(new BlockPos(1, 0, 1), Blocks.RED_BED.defaultBlockState().setValue(BedBlock.PART, BedPart.HEAD));

        // Two-half rose bush -> 1 ROSE_BUSH
        blocks.put(new BlockPos(2, 0, 0), Blocks.ROSE_BUSH.defaultBlockState().setValue(DoublePlantBlock.HALF, DoubleBlockHalf.LOWER));
        blocks.put(new BlockPos(2, 1, 0), Blocks.ROSE_BUSH.defaultBlockState().setValue(DoublePlantBlock.HALF, DoubleBlockHalf.UPPER));

        // Slabs: 1 bottom + 1 double -> 3 OAK_SLAB
        blocks.put(new BlockPos(3, 0, 0), Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM));
        blocks.put(new BlockPos(4, 0, 0), Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.DOUBLE));

        BlueprintDefinition bp = new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("charterwright", "multipart_test"),
                "Multipart Test",
                "test",
                new Vec3i(5, 2, 2),
                BlockPos.ZERO,
                Direction.NORTH,
                TerrainPolicy.STRICT_AIR_ONLY,
                FoundationMode.NONE,
                blocks,
                Map.of()
        );

        Map<Item, Integer> reqs = BlueprintMaterialCalculator.calculateRequirements(bp);
        assertEquals(1, reqs.get(Items.OAK_DOOR));
        assertEquals(1, reqs.get(Items.RED_BED));
        assertEquals(1, reqs.get(Items.ROSE_BUSH));
        assertEquals(3, reqs.get(Items.OAK_SLAB));
        assertEquals(4, reqs.size());
    }

    @Test
    void skipsAirUnobtainablesAndLiquidsWhileKeepingWaterloggedBlocksAndWallMappings() {
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        // Skipped blocks
        blocks.put(new BlockPos(0, 0, 0), Blocks.AIR.defaultBlockState());
        blocks.put(new BlockPos(1, 0, 0), Blocks.STRUCTURE_VOID.defaultBlockState());
        blocks.put(new BlockPos(2, 0, 0), Blocks.BARRIER.defaultBlockState());
        blocks.put(new BlockPos(3, 0, 0), Blocks.BEDROCK.defaultBlockState());
        blocks.put(new BlockPos(4, 0, 0), Blocks.COMMAND_BLOCK.defaultBlockState());
        blocks.put(new BlockPos(5, 0, 0), Blocks.STRUCTURE_BLOCK.defaultBlockState());
        blocks.put(new BlockPos(6, 0, 0), Blocks.NETHER_PORTAL.defaultBlockState());
        blocks.put(new BlockPos(7, 0, 0), Blocks.WATER.defaultBlockState());
        blocks.put(new BlockPos(8, 0, 0), Blocks.LAVA.defaultBlockState());

        // Kept blocks: waterlogged oak stairs (1), wall torch + standing torch (2), soul wall torch (1), oak wall sign (1), lantern (1), cobblestone (3)
        blocks.put(new BlockPos(0, 1, 0), Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.WATERLOGGED, true));
        blocks.put(new BlockPos(1, 1, 0), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.NORTH));
        blocks.put(new BlockPos(2, 1, 0), Blocks.TORCH.defaultBlockState());
        blocks.put(new BlockPos(3, 1, 0), Blocks.SOUL_WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.EAST));
        blocks.put(new BlockPos(4, 1, 0), Blocks.OAK_WALL_SIGN.defaultBlockState());
        blocks.put(new BlockPos(5, 1, 0), Blocks.LANTERN.defaultBlockState());
        blocks.put(new BlockPos(6, 1, 0), Blocks.COBBLESTONE.defaultBlockState());
        blocks.put(new BlockPos(7, 1, 0), Blocks.COBBLESTONE.defaultBlockState());
        blocks.put(new BlockPos(8, 1, 0), Blocks.COBBLESTONE.defaultBlockState());

        BlueprintDefinition bp = new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("charterwright", "filter_test"),
                "Filter Test",
                "test",
                new Vec3i(9, 2, 1),
                BlockPos.ZERO,
                Direction.NORTH,
                TerrainPolicy.STRICT_AIR_ONLY,
                FoundationMode.NONE,
                blocks,
                Map.of()
        );

        Map<Item, Integer> reqs = BlueprintMaterialCalculator.calculateRequirements(bp);
        assertEquals(1, reqs.get(Items.OAK_STAIRS));
        assertEquals(2, reqs.get(Items.TORCH));
        assertEquals(1, reqs.get(Items.SOUL_TORCH));
        assertEquals(1, reqs.get(Items.OAK_SIGN));
        assertEquals(1, reqs.get(Items.LANTERN));
        assertEquals(3, reqs.get(Items.COBBLESTONE));
        assertEquals(6, reqs.size());

        List<MaterialRequirement> ordered = BlueprintMaterialCalculator.toRequirementList(reqs);
        assertEquals(6, ordered.size());
        assertThrows(UnsupportedOperationException.class, () -> reqs.put(Items.DIRT, 1));
    }
}
