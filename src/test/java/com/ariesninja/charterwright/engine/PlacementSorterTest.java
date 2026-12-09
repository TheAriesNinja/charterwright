package com.ariesninja.charterwright.engine;

import com.ariesninja.charterwright.api.TemplateRegistry.PlacedBlock;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlacementSorterTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void partitionsStructuralAndAttachedBlocksAndOrdersMultipartHalves() {
        PlacedBlock upperDoor = new PlacedBlock(
                new BlockPos(1, 2, 0),
                Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER)
        );
        PlacedBlock lowerDoor = new PlacedBlock(
                new BlockPos(1, 1, 0),
                Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER)
        );
        PlacedBlock headBed = new PlacedBlock(
                new BlockPos(2, 1, 1),
                Blocks.RED_BED.defaultBlockState().setValue(BedBlock.PART, BedPart.HEAD)
        );
        PlacedBlock footBed = new PlacedBlock(
                new BlockPos(2, 1, 2),
                Blocks.RED_BED.defaultBlockState().setValue(BedBlock.PART, BedPart.FOOT)
        );
        PlacedBlock roofPlank = new PlacedBlock(new BlockPos(0, 3, 0), Blocks.OAK_PLANKS.defaultBlockState());
        PlacedBlock floorStone = new PlacedBlock(new BlockPos(0, 0, 0), Blocks.STONE.defaultBlockState());
        PlacedBlock wallLog = new PlacedBlock(new BlockPos(0, 1, 0), Blocks.OAK_LOG.defaultBlockState());
        PlacedBlock stair = new PlacedBlock(new BlockPos(1, 0, 0), Blocks.OAK_STAIRS.defaultBlockState());
        PlacedBlock slab = new PlacedBlock(new BlockPos(2, 0, 0), Blocks.OAK_SLAB.defaultBlockState());
        PlacedBlock fence = new PlacedBlock(new BlockPos(3, 0, 0), Blocks.OAK_FENCE.defaultBlockState());
        PlacedBlock glass = new PlacedBlock(new BlockPos(3, 1, 0), Blocks.GLASS.defaultBlockState());
        PlacedBlock torch = new PlacedBlock(new BlockPos(0, 2, 1), Blocks.TORCH.defaultBlockState());
        PlacedBlock wallTorch = new PlacedBlock(
                new BlockPos(1, 2, 1),
                Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.SOUTH)
        );
        PlacedBlock lantern = new PlacedBlock(new BlockPos(2, 2, 0), Blocks.LANTERN.defaultBlockState());
        PlacedBlock ladder = new PlacedBlock(
                new BlockPos(3, 1, 1),
                Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.NORTH)
        );
        PlacedBlock sign = new PlacedBlock(new BlockPos(0, 1, 2), Blocks.OAK_SIGN.defaultBlockState());
        PlacedBlock banner = new PlacedBlock(new BlockPos(0, 2, 2), Blocks.WHITE_BANNER.defaultBlockState());
        PlacedBlock button = new PlacedBlock(new BlockPos(1, 1, 2), Blocks.OAK_BUTTON.defaultBlockState());
        PlacedBlock lever = new PlacedBlock(new BlockPos(1, 2, 2), Blocks.LEVER.defaultBlockState());
        PlacedBlock redstone = new PlacedBlock(new BlockPos(2, 1, 0), Blocks.REDSTONE_WIRE.defaultBlockState());
        PlacedBlock carpet = new PlacedBlock(new BlockPos(3, 1, 2), Blocks.RED_CARPET.defaultBlockState());
        PlacedBlock wheat = new PlacedBlock(new BlockPos(3, 2, 2), Blocks.WHEAT.defaultBlockState());

        List<PlacedBlock> input = List.of(
                upperDoor, roofPlank, headBed, torch, wallLog, floorStone, lowerDoor, footBed,
                wallTorch, lantern, ladder, sign, banner, button, lever, redstone, carpet, wheat,
                stair, slab, fence, glass
        );

        PlacementSorter.SortedPasses passes = PlacementSorter.partition(input);

        // Pass 1: 7 structural blocks sorted bottom-to-top (Y ascending)
        assertEquals(7, passes.primaryPass().size());
        assertEquals(15, passes.secondaryPass().size());
        assertEquals(input.size(), passes.primaryPass().size() + passes.secondaryPass().size());

        for (int i = 1; i < passes.primaryPass().size(); i++) {
            assertTrue(passes.primaryPass().get(i - 1).relativePos().getY()
                    <= passes.primaryPass().get(i).relativePos().getY());
        }

        // Pass 2: base halves (LOWER door, FOOT bed) precede upper halves, which precede attached items
        int idxLowerDoor = passes.secondaryPass().indexOf(lowerDoor);
        int idxUpperDoor = passes.secondaryPass().indexOf(upperDoor);
        int idxFootBed = passes.secondaryPass().indexOf(footBed);
        int idxHeadBed = passes.secondaryPass().indexOf(headBed);
        int idxTorch = passes.secondaryPass().indexOf(torch);
        int idxLadder = passes.secondaryPass().indexOf(ladder);

        assertTrue(idxLowerDoor >= 0 && idxUpperDoor > idxLowerDoor);
        assertTrue(idxFootBed >= 0 && idxHeadBed > idxFootBed);
        assertTrue(idxTorch > idxUpperDoor && idxLadder > idxHeadBed);

        // Returned lists are strictly immutable
        assertThrows(UnsupportedOperationException.class, () -> passes.primaryPass().add(floorStone));
        assertThrows(UnsupportedOperationException.class, () -> passes.secondaryPass().add(torch));
    }
}
