package com.ariesninja.charterwright.registry;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.block.CharterStoneBlock;
import com.ariesninja.charterwright.block.CityPlannerBlock;
import com.ariesninja.charterwright.block.ConstructionControllerBlock;
import com.ariesninja.charterwright.block.GarrisonCommandPostBlock;
import com.ariesninja.charterwright.block.InformationPodiumBlock;
import com.ariesninja.charterwright.block.MineralExtractorBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Block registrations for Charterwright.
 */
public final class CWBlocks {

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Charterwright.MODID);

    public static final DeferredBlock<CharterStoneBlock> CHARTER_STONE = BLOCKS.registerBlock(
            "charter_stone",
            CharterStoneBlock::new,
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.STONE)
                    .strength(3.5F, 6.0F)
                    .sound(SoundType.STONE)
                    .requiresCorrectToolForDrops()
    );

    public static final DeferredBlock<ConstructionControllerBlock> CONSTRUCTION_CONTROLLER = BLOCKS.registerBlock(
            "construction_controller",
            ConstructionControllerBlock::new,
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.STONE)
                    .strength(3.5F, 6.0F)
                    .sound(SoundType.STONE)
                    .requiresCorrectToolForDrops()
    );

    public static final DeferredBlock<CityPlannerBlock> CITY_PLANNER = BLOCKS.registerBlock(
            "city_planner",
            CityPlannerBlock::new,
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.GOLD)
                    .strength(3.5F, 6.0F)
                    .sound(SoundType.STONE)
                    .requiresCorrectToolForDrops()
    );

    public static final DeferredBlock<GarrisonCommandPostBlock> GARRISON_COMMAND_POST = BLOCKS.registerBlock(
            "garrison_command_post",
            GarrisonCommandPostBlock::new,
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(3.5F, 6.0F)
                    .sound(SoundType.STONE)
                    .requiresCorrectToolForDrops()
    );

    public static final DeferredBlock<InformationPodiumBlock> INFORMATION_PODIUM = BLOCKS.registerBlock(
            "information_podium",
            InformationPodiumBlock::new,
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.5F, 4.0F)
                    .sound(SoundType.WOOD)
    );

    public static final DeferredBlock<MineralExtractorBlock> MINERAL_EXTRACTOR = BLOCKS.registerBlock(
            "mineral_extractor",
            MineralExtractorBlock::new,
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.DEEPSLATE)
                    .strength(3.5F, 6.0F)
                    .sound(SoundType.DEEPSLATE)
                    .requiresCorrectToolForDrops()
    );

    private CWBlocks() {
    }

    public static void register(IEventBus modEventBus) {
        BLOCKS.register(modEventBus);
    }
}
