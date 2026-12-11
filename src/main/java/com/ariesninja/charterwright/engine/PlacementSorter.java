package com.ariesninja.charterwright.engine;

import com.ariesninja.charterwright.api.TemplateRegistry.PlacedBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.AbstractBannerBlock;
import net.minecraft.world.level.block.AbstractCandleBlock;
import net.minecraft.world.level.block.BasePressurePlateBlock;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.BaseTorchBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.BellBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraft.world.level.block.TripWireHookBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Partitions and orders blueprint blocks into two dependency-safe placement passes:
 * Pass 1 (Structural) and Pass 2 (Attached/Multipart).
 */
public final class PlacementSorter {

    public record SortedPasses(List<PlacedBlock> primaryPass, List<PlacedBlock> secondaryPass) {
        public SortedPasses {
            primaryPass = List.copyOf(primaryPass);
            secondaryPass = List.copyOf(secondaryPass);
        }
    }

    private static final Comparator<PlacedBlock> COORDINATE_ORDER = Comparator
            .comparingInt((PlacedBlock pb) -> pb.relativePos().getY())
            .thenComparingInt(pb -> pb.relativePos().getZ())
            .thenComparingInt(pb -> pb.relativePos().getX());

    private static final Comparator<PlacedBlock> SECONDARY_ORDER = Comparator
            .comparingInt((PlacedBlock pb) -> secondaryPriority(pb.state()))
            .thenComparing(COORDINATE_ORDER);

    private PlacementSorter() {}

    /**
     * Partitions {@code blocks} into structural (Pass 1) and attached/multipart (Pass 2) lists,
     * sorting Pass 1 bottom-to-top and Pass 2 with multipart base halves before upper halves.
     */
    public static SortedPasses partition(List<PlacedBlock> blocks) {
        Objects.requireNonNull(blocks, "blocks");

        List<PlacedBlock> primary = new ArrayList<>();
        List<PlacedBlock> secondary = new ArrayList<>();

        for (PlacedBlock entry : blocks) {
            Objects.requireNonNull(entry, "placed block");
            if (isSecondaryPassBlock(entry.state())) {
                secondary.add(entry);
            } else {
                primary.add(entry);
            }
        }

        primary.sort(COORDINATE_ORDER);
        secondary.sort(SECONDARY_ORDER);
        return new SortedPasses(primary, secondary);
    }

    /**
     * Returns {@code true} if {@code state} belongs to Pass 2 (attached, redstone, or multipart blocks).
     */
    public static boolean isSecondaryPassBlock(BlockState state) {
        Objects.requireNonNull(state, "state");
        Block block = state.getBlock();

        return block instanceof DoorBlock
                || block instanceof BedBlock
                || block instanceof DoublePlantBlock
                || block instanceof BaseTorchBlock
                || block instanceof LanternBlock
                || block instanceof LadderBlock
                || block instanceof SignBlock
                || block instanceof AbstractBannerBlock
                || block instanceof BellBlock
                || block instanceof FlowerPotBlock
                || block instanceof AbstractCandleBlock
                || block instanceof VineBlock
                || block instanceof ButtonBlock
                || block instanceof LeverBlock
                || block instanceof RedStoneWireBlock
                || block instanceof DiodeBlock
                || block instanceof BasePressurePlateBlock
                || block instanceof TripWireHookBlock
                || block instanceof BaseRailBlock
                || state.is(Blocks.TRIPWIRE)
                || block instanceof CarpetBlock
                || block instanceof CropBlock
                || block instanceof StainedGlassPaneBlock
                || state.is(Blocks.GLASS_PANE)
                || block instanceof BushBlock
                || block instanceof SnowLayerBlock
                || state.is(BlockTags.DOORS)
                || state.is(BlockTags.BEDS)
                || state.is(BlockTags.ALL_SIGNS)
                || state.is(BlockTags.BANNERS)
                || state.is(BlockTags.BUTTONS)
                || state.is(BlockTags.WOOL_CARPETS)
                || state.is(BlockTags.CROPS)
                || state.is(BlockTags.RAILS);
    }

    private static int secondaryPriority(BlockState state) {
        Block block = state.getBlock();
        if (block instanceof DoorBlock && state.hasProperty(DoorBlock.HALF)) {
            return state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER ? 0 : 1;
        }
        if (block instanceof BedBlock && state.hasProperty(BedBlock.PART)) {
            return state.getValue(BedBlock.PART) == BedPart.FOOT ? 0 : 1;
        }
        if (block instanceof DoublePlantBlock && state.hasProperty(DoublePlantBlock.HALF)) {
            return state.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.LOWER ? 0 : 1;
        }
        return 2;
    }
}
