package com.ariesninja.charterwright.registry;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.block.CityPlannerBlockEntity;
import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity;
import com.ariesninja.charterwright.block.GarrisonCommandPostBlockEntity;
import com.ariesninja.charterwright.block.InformationPodiumBlockEntity;
import com.ariesninja.charterwright.block.MineralExtractorBlockEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * BlockEntityType registrations for Charterwright.
 */
public final class CWBlockEntities {

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, Charterwright.MODID);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ConstructionControllerBlockEntity>>
            CONSTRUCTION_CONTROLLER = BLOCK_ENTITIES.register(
            "construction_controller",
            () -> BlockEntityType.Builder.of(
                    ConstructionControllerBlockEntity::new,
                    CWBlocks.CONSTRUCTION_CONTROLLER.get()
            ).build(null)
    );

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CityPlannerBlockEntity>>
            CITY_PLANNER = BLOCK_ENTITIES.register(
            "city_planner",
            () -> BlockEntityType.Builder.of(
                    CityPlannerBlockEntity::new,
                    CWBlocks.CITY_PLANNER.get()
            ).build(null)
    );

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<GarrisonCommandPostBlockEntity>>
            GARRISON_COMMAND_POST = BLOCK_ENTITIES.register(
            "garrison_command_post",
            () -> BlockEntityType.Builder.of(
                    GarrisonCommandPostBlockEntity::new,
                    CWBlocks.GARRISON_COMMAND_POST.get()
            ).build(null)
    );

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<InformationPodiumBlockEntity>>
            INFORMATION_PODIUM = BLOCK_ENTITIES.register(
            "information_podium",
            () -> BlockEntityType.Builder.of(
                    InformationPodiumBlockEntity::new,
                    CWBlocks.INFORMATION_PODIUM.get()
            ).build(null)
    );

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MineralExtractorBlockEntity>>
            MINERAL_EXTRACTOR = BLOCK_ENTITIES.register(
            "mineral_extractor",
            () -> BlockEntityType.Builder.of(
                    MineralExtractorBlockEntity::new,
                    CWBlocks.MINERAL_EXTRACTOR.get()
            ).build(null)
    );

    private CWBlockEntities() {
    }

    public static void register(IEventBus modEventBus) {
        BLOCK_ENTITIES.register(modEventBus);
    }
}
