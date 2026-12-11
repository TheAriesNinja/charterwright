package com.ariesninja.charterwright.block;

import com.ariesninja.charterwright.entity.CitizenProfession;
import com.ariesninja.charterwright.entity.SettlementCitizenEntity;
import com.ariesninja.charterwright.registry.CWBlockEntities;
import com.ariesninja.charterwright.registry.CWItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Periodic server-friendly mineral vein extractor for Underground City geode farms.
 */
public class MineralExtractorBlockEntity extends BlockEntity {

    public static final int DEFAULT_EXTRACT_INTERVAL_TICKS = 80;
    public static final int MASON_BOOSTED_INTERVAL_TICKS = 40;

    private static final List<Block> VEIN_BLOCKS = List.of(
            Blocks.COBBLESTONE,
            Blocks.COBBLED_DEEPSLATE,
            Blocks.COAL_ORE,
            Blocks.IRON_ORE,
            Blocks.COPPER_ORE,
            Blocks.GOLD_ORE,
            Blocks.REDSTONE_ORE,
            Blocks.LAPIS_ORE,
            Blocks.DIAMOND_ORE,
            Blocks.EMERALD_ORE,
            Blocks.DEEPSLATE_REDSTONE_ORE
    );

    private int tickCounter = 0;
    private int cycleIndex = 0;
    private int totalExtracted = 0;

    public MineralExtractorBlockEntity(BlockPos pos, BlockState state) {
        super(CWBlockEntities.MINERAL_EXTRACTOR.get(), pos, state);
    }

    public int getCycleIndex() {
        return cycleIndex;
    }

    public int getTotalExtracted() {
        return totalExtracted;
    }

    public static BlockState veinBlockForCycle(int cycleIndex) {
        Block block = VEIN_BLOCKS.get(Math.floorMod(cycleIndex, VEIN_BLOCKS.size()));
        return block.defaultBlockState();
    }

    public static boolean isExtractorVeinBlock(@Nullable BlockState state) {
        return state != null && VEIN_BLOCKS.contains(state.getBlock());
    }

    public static boolean isRubyCycle(int cycleIndex) {
        return Math.floorMod(cycleIndex, 12) == 11;
    }

    public static ItemStack rollCycleDrop(int cycleIndex) {
        int slot = Math.floorMod(cycleIndex, 12);
        return switch (slot) {
            case 0 -> new ItemStack(Items.COBBLESTONE, 2);
            case 1 -> new ItemStack(Items.COBBLED_DEEPSLATE, 2);
            case 2 -> new ItemStack(Items.COAL, 1);
            case 3 -> new ItemStack(Items.RAW_IRON, 1);
            case 4 -> new ItemStack(Items.RAW_COPPER, 2);
            case 5 -> new ItemStack(Items.COBBLESTONE, 2);
            case 6 -> new ItemStack(Items.REDSTONE, 2);
            case 7 -> new ItemStack(Items.RAW_GOLD, 1);
            case 8 -> new ItemStack(Items.LAPIS_LAZULI, 2);
            case 9 -> new ItemStack(Items.EMERALD, 1);
            case 10 -> new ItemStack(Items.DIAMOND, 1);
            case 11 -> CWItems.RUBY.isBound()
                    ? new ItemStack(CWItems.RUBY.get(), 1)
                    : new ItemStack(Items.EMERALD, 1);
            default -> new ItemStack(Items.COBBLESTONE, 1);
        };
    }

    public static void serverTick(
            Level level,
            BlockPos pos,
            BlockState state,
            MineralExtractorBlockEntity extractor
    ) {
        if (level.isClientSide() || !(level instanceof ServerLevel serverLevel)) {
            return;
        }
        extractor.tickCounter++;
        int interval = DEFAULT_EXTRACT_INTERVAL_TICKS;
        if ((extractor.tickCounter % 20) == 0 && extractor.hasNearbyMason(serverLevel, pos)) {
            interval = MASON_BOOSTED_INTERVAL_TICKS;
        }
        if (extractor.tickCounter < interval) {
            return;
        }
        extractor.tickCounter = 0;

        BlockPos veinPos = pos.above();
        if (serverLevel.isLoaded(veinPos) && serverLevel.isInWorldBounds(veinPos)) {
            BlockState above = serverLevel.getBlockState(veinPos);
            if (above.isAir() || isExtractorVeinBlock(above)) {
                serverLevel.setBlock(veinPos, veinBlockForCycle(extractor.cycleIndex), Block.UPDATE_CLIENTS);
            }
        }

        ItemStack drop = rollCycleDrop(extractor.cycleIndex);
        extractor.cycleIndex++;
        if (insertIntoNearbyContainer(serverLevel, pos, drop)) {
            extractor.totalExtracted += drop.getCount();
        }
        extractor.setChanged();
    }

    private boolean hasNearbyMason(ServerLevel level, BlockPos pos) {
        AABB box = new AABB(pos).inflate(12.0D, 6.0D, 12.0D);
        List<SettlementCitizenEntity> citizens = level.getEntitiesOfClass(SettlementCitizenEntity.class, box);
        for (SettlementCitizenEntity citizen : citizens) {
            if (citizen.isAlive()
                    && (citizen.getProfession() == CitizenProfession.MASON
                    || citizen.getProfession() == CitizenProfession.BLACKSMITH)) {
                return true;
            }
        }
        return false;
    }

    private static boolean insertIntoNearbyContainer(ServerLevel level, BlockPos extractorPos, ItemStack drop) {
        if (drop.isEmpty()) {
            return false;
        }
        Direction[] scanOrder = {
                Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST
        };
        ItemStack remaining = drop.copy();
        for (Direction dir : scanOrder) {
            BlockPos targetPos = extractorPos.relative(dir);
            if (!level.isLoaded(targetPos)) {
                continue;
            }
            IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, targetPos, dir.getOpposite());
            if (handler == null) {
                handler = level.getCapability(Capabilities.ItemHandler.BLOCK, targetPos, null);
            }
            if (handler == null) {
                continue;
            }
            for (int slot = 0; slot < handler.getSlots() && !remaining.isEmpty(); slot++) {
                remaining = handler.insertItem(slot, remaining, false);
            }
            if (remaining.isEmpty()) {
                return true;
            }
        }
        return remaining.getCount() < drop.getCount();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("TickCounter", this.tickCounter);
        tag.putInt("CycleIndex", this.cycleIndex);
        tag.putInt("TotalExtracted", this.totalExtracted);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.tickCounter = Math.max(0, tag.getInt("TickCounter"));
        this.cycleIndex = Math.max(0, tag.getInt("CycleIndex"));
        this.totalExtracted = Math.max(0, tag.getInt("TotalExtracted"));
    }
}
