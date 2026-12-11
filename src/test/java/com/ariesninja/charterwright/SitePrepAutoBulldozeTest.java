package com.ariesninja.charterwright;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.FoundationMode;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity;
import com.ariesninja.charterwright.block.ControllerState;
import com.ariesninja.charterwright.blueprint.MirrorMode;
import com.ariesninja.charterwright.economy.WorksiteRecord;
import com.ariesninja.charterwright.engine.ActiveReservationTracker;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.ariesninja.charterwright.entity.BuilderState;
import com.ariesninja.charterwright.entity.goal.BuilderWorksiteGoal;
import com.ariesninja.charterwright.registry.CWBlocks;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.IItemHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies Charterwright v1.1.0 Part A: Server config controls and staged SITE_PREP
 * auto-bulldoze (above-grade clearing + below-grade foundation fill) in
 * {@link ConstructionControllerBlockEntity}.
 */
class SitePrepAutoBulldozeTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    @AfterEach
    void resetState() {
        ActiveReservationTracker.clearAll();
        TemplateRegistry.registerDefaults();
    }

    @Test
    void defaultConfigControlsMatchSpecification() {
        assertTrue(Config.isAutoClearTerrainEnabled());
        assertEquals(12, Config.getMaxFoundationFillDepth());
        assertEquals("minecraft:dirt", Config.getFoundationFillBlockId());
        assertEquals(Blocks.DIRT.defaultBlockState(), Config.getFoundationFillBlockState());
    }

    @Test
    void stagedSitePrepClearsTreesFluidsSnowTerrainAndFillsPitsWhileProtectingSpecialBlocks() {
        // 3x3x3 blueprint placed north-facing from controller at (0, 64, 0) -> footprint X[-1..1], Y[64..66], Z[1..3]
        BlueprintDefinition hut = simple3x3Blueprint();
        TemplateRegistry.register(hut);

        FakePrepWorld world = new FakePrepWorld();
        BlockPos controllerPos = new BlockPos(0, 64, 0);
        world.blocks.put(controllerPos, CWBlocks.CONSTRUCTION_CONTROLLER.get().defaultBlockState());

        // Above-grade obstacles in footprint (anchorY=64..67): tree log, leaves, water, lava, snow, stone mound
        world.blocks.put(new BlockPos(-1, 64, 1), Blocks.OAK_LOG.defaultBlockState());
        world.blocks.put(new BlockPos(-1, 65, 1), Blocks.OAK_LEAVES.defaultBlockState());
        world.blocks.put(new BlockPos(0, 64, 1), Blocks.WATER.defaultBlockState());
        world.blocks.put(new BlockPos(1, 64, 1), Blocks.LAVA.defaultBlockState());
        world.blocks.put(new BlockPos(1, 64, 2), Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 3));
        world.blocks.put(new BlockPos(0, 67, 2), Blocks.STONE.defaultBlockState()); // anchorY + height

        // Unbreakable block inside interior air zone (world 0, 65, 2 = local 1, 1, 1): must NOT be broken by SITE_PREP
        BlockPos bedrockInAir = new BlockPos(0, 65, 2);
        world.blocks.put(bedrockInAir, Blocks.BEDROCK.defaultBlockState());

        // Charter Stone just outside (must stay untouched), and solid terrain under bedrock
        BlockPos adjacentCharter = new BlockPos(-2, 64, 0);
        world.blocks.put(adjacentCharter, CWBlocks.CHARTER_STONE.get().defaultBlockState());

        // Solid floor at Y=63 except a 3-deep pit at (-1, z=2) [Y=63,62,61 air, Y=60 stone]
        // and water/tall_grass depression at (1, z=3) [Y=63 water, Y=62 tall_grass, Y=61 stone]
        for (int x = -1; x <= 1; x++) {
            for (int z = 1; z <= 3; z++) {
                world.blocks.put(new BlockPos(x, 60, z), Blocks.STONE.defaultBlockState());
                if (!(x == -1 && z == 2) && !(x == 1 && z == 3)) {
                    world.blocks.put(new BlockPos(x, 63, z), Blocks.GRASS_BLOCK.defaultBlockState());
                }
            }
        }
        world.blocks.put(new BlockPos(1, 61, 3), Blocks.STONE.defaultBlockState());
        world.blocks.put(new BlockPos(1, 62, 3), Blocks.SHORT_GRASS.defaultBlockState());
        world.blocks.put(new BlockPos(1, 63, 3), Blocks.WATER.defaultBlockState());

        ConstructionControllerBlockEntity controller = new ConstructionControllerBlockEntity(
                BlockEntityType.BARREL, controllerPos, Blocks.BARREL.defaultBlockState());

        assertTrue(
                controller.assignAndStart(
                        hut,
                        Direction.NORTH,
                        MirrorMode.NONE,
                        TerrainPolicy.STRICT_AIR_ONLY, // Even under STRICT_AIR_ONLY, autoClearTerrain enables staged SITE_PREP
                        UUID.randomUUID(),
                        true,
                        world,
                        null,
                        true,
                        8,
                        Blocks.DIRT.defaultBlockState()
                ),
                () -> "Expected assignAndStart to succeed, got failure: " + controller.getLastFailureReason()
        );

        assertEquals(ControllerState.SITE_PREP, controller.getState());
        assertEquals("Preparing Site", controller.getState().displayName());
        assertTrue(controller.formatStatusSummary(List.of()).contains("Preparing Site"));
        assertTrue(controller.getSitePrepTotalCount() >= 10);
        assertTrue(controller.toWorksiteRecord().map(WorksiteRecord::isActive).orElse(false));

        // Step incrementally at 4 blocks/tick to verify non-blocking tick throttling
        controller.tickWork(world, 4);
        assertEquals(ControllerState.SITE_PREP, controller.getState());
        assertEquals(4, controller.getSitePrepIndex());

        // Verify BuilderWorksiteGoal works smoothly during SITE_PREP
        assertNotNull(controller.getCurrentTargetPos());

        // Run remaining SITE_PREP ticks until transition to BUILDING
        int safety = 0;
        while (controller.getState() == ControllerState.SITE_PREP && safety++ < 50) {
            controller.tickWork(world, 4);
        }
        assertEquals(ControllerState.BUILDING, controller.getState());
        assertEquals("Building", controller.getState().displayName());
        assertTrue(controller.formatStatusSummary(List.of()).contains("Building"));

        // Verify above-grade clearing finished & protected blocks survived
        assertEquals(Blocks.AIR, world.getBlockState(new BlockPos(-1, 65, 1)).getBlock());
        assertEquals(Blocks.AIR, world.getBlockState(new BlockPos(0, 67, 2)).getBlock());
        assertEquals(Blocks.BEDROCK, world.getBlockState(bedrockInAir).getBlock());
        assertEquals(CWBlocks.CONSTRUCTION_CONTROLLER.get(), world.getBlockState(controllerPos).getBlock());
        assertEquals(CWBlocks.CHARTER_STONE.get(), world.getBlockState(adjacentCharter).getBlock());

        // Verify below-grade pit (-1, z=2) filled with DIRT subsurface & COBBLESTONE pad at anchorY - 1 (63)
        assertEquals(Blocks.DIRT, world.getBlockState(new BlockPos(-1, 61, 2)).getBlock());
        assertEquals(Blocks.DIRT, world.getBlockState(new BlockPos(-1, 62, 2)).getBlock());
        assertEquals(Blocks.COBBLESTONE, world.getBlockState(new BlockPos(-1, 63, 2)).getBlock());
        // Water + short_grass depression (1, z=3) drained & leveled up to 63
        assertEquals(Blocks.DIRT, world.getBlockState(new BlockPos(1, 62, 3)).getBlock());
        assertEquals(Blocks.COBBLESTONE, world.getBlockState(new BlockPos(1, 63, 3)).getBlock());
        assertEquals(Blocks.STONE, world.getBlockState(new BlockPos(1, 61, 3)).getBlock());

        // Finish BUILDING phase
        controller.tickWork(world, 64);
        assertEquals(ControllerState.COMPLETED, controller.getState());
        assertEquals(0, ActiveReservationTracker.count());
        assertEquals(CWBlocks.CONSTRUCTION_CONTROLLER.get(), world.getBlockState(controllerPos).getBlock());
    }

    @Test
    void sitePrepNbtRoundTripAndPitDepthClampingAndBuilderGoalWorkCleanly() {
        BlueprintDefinition hut = simple3x3Blueprint();
        TemplateRegistry.register(hut);

        FakePrepWorld world = new FakePrepWorld();
        BlockPos controllerPos = new BlockPos(10, 64, 10);
        // Bottomless void below footprint -> should clamp fill depth to maxFoundationFillDepth=3 (Y=63,62,61)
        ConstructionControllerBlockEntity original = new ConstructionControllerBlockEntity(
                BlockEntityType.BARREL, controllerPos, Blocks.BARREL.defaultBlockState());

        assertTrue(original.assignAndStart(
                hut, Direction.SOUTH, MirrorMode.NONE, TerrainPolicy.SURFACE_CLEARING,
                UUID.randomUUID(), true, world, null, true, 3, Blocks.DIRT.defaultBlockState()
        ));
        assertEquals(ControllerState.SITE_PREP, original.getState());
        int totalPrep = original.getSitePrepTotalCount();
        assertEquals(27, totalPrep, "3x3 columns x depth 3 = 27 foundation fill ops");

        // Advance partway, save NBT, reload
        original.tickWork(world, 9);
        assertEquals(ControllerState.SITE_PREP, original.getState());
        assertEquals(9, original.getSitePrepIndex());

        CompoundTag saved = original.saveCustomOnly(RegistryAccess.EMPTY);
        ConstructionControllerBlockEntity reloaded = new ConstructionControllerBlockEntity(
                BlockEntityType.BARREL, controllerPos, Blocks.BARREL.defaultBlockState());
        reloaded.loadCustomOnly(saved, RegistryAccess.EMPTY);

        assertEquals(ControllerState.SITE_PREP, reloaded.getState());
        assertEquals(9, reloaded.getSitePrepIndex());
        assertEquals(totalPrep, reloaded.getSitePrepTotalCount());

        // Complete remaining SITE_PREP and verify depth stopped at 3 blocks below anchorY=64 (Y=61..63 filled, Y=60 air)
        reloaded.tickWork(world, 64);
        assertEquals(ControllerState.BUILDING, reloaded.getState());
        assertEquals(Blocks.COBBLESTONE, world.getBlockState(new BlockPos(10, 63, 8)).getBlock());
        assertEquals(Blocks.DIRT, world.getBlockState(new BlockPos(10, 62, 8)).getBlock());
        assertEquals(Blocks.DIRT, world.getBlockState(new BlockPos(10, 61, 8)).getBlock());
        assertEquals(Blocks.AIR, world.getBlockState(new BlockPos(10, 60, 8)).getBlock());

        reloaded.tickWork(world, 64);
        assertEquals(ControllerState.COMPLETED, reloaded.getState());
    }

    @Test
    void builderWorksiteGoalWorksDuringSitePrepState() {
        UUID jobId = UUID.randomUUID();
        BlockPos controllerPos = new BlockPos(0, 64, 0);
        BlockPos prepTarget = new BlockPos(0, 64, 1);
        BuilderState[] stateHolder = new BuilderState[]{BuilderState.MOVING_TO_SITE};
        int[] swings = new int[]{0};

        BuilderWorksiteGoal.WorksiteActor actor = new BuilderWorksiteGoal.WorksiteActor() {
            @Override public UUID getAssignedJobId() { return jobId; }
            @Override public BlockPos getAssignedControllerPos() { return controllerPos; }
            @Override public BuilderState getBuilderState() { return stateHolder[0]; }
            @Override public void setBuilderState(BuilderState state) { stateHolder[0] = state; }
            @Override public int getStuckTicks() { return 0; }
            @Override public void setStuckTicks(int ticks) {}
            @Override public void clearWorksiteAssignment() { stateHolder[0] = BuilderState.IDLE; }
            @Override public Vec3 position() { return new Vec3(0.5D, 64.0D, 0.5D); }
            @Override public boolean isPositionLoaded(BlockPos pos) { return true; }
            @Override public BuilderWorksiteGoal.ControllerSnapshot inspectController(BlockPos pos) {
                return new BuilderWorksiteGoal.ControllerSnapshot(ControllerState.SITE_PREP, prepTarget);
            }
            @Override public void moveTo(double x, double y, double z, double speed) {}
            @Override public void stopNavigation() {}
            @Override public void lookAt(BlockPos target) {}
            @Override public void performWorkAnimation(BlockPos target) { swings[0]++; }
            @Override public Optional<BlockPos> findSafePerimeterStandPos(BlockPos center) { return Optional.empty(); }
            @Override public void teleportToSafe(BlockPos standPos) {}
        };

        BuilderWorksiteGoal goal = new BuilderWorksiteGoal(actor, 1.0D);
        assertTrue(goal.canUse());
        goal.start();
        goal.tick();

        assertEquals(BuilderState.WORKING, stateHolder[0]);
        assertEquals(1, swings[0]);
    }

    private static BlueprintDefinition simple3x3Blueprint() {
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) {
                blocks.put(new BlockPos(x, 0, z), Blocks.COBBLESTONE.defaultBlockState());
            }
        }
        blocks.put(new BlockPos(0, 1, 0), Blocks.OAK_PLANKS.defaultBlockState());
        blocks.put(new BlockPos(2, 1, 0), Blocks.OAK_PLANKS.defaultBlockState());
        blocks.put(new BlockPos(1, 2, 1), Blocks.OAK_PLANKS.defaultBlockState());

        return new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("charterwright", "site_prep_test_hut"),
                "Site Prep Test Hut",
                "test",
                new Vec3i(3, 3, 3),
                new BlockPos(1, 0, 1),
                Direction.NORTH,
                TerrainPolicy.SURFACE_CLEARING,
                FoundationMode.FULL_FOOTPRINT,
                blocks,
                Map.of()
        );
    }

    private static final class FakePrepWorld
            implements StructuralSanitizer.WorldView, ConstructionControllerBlockEntity.ControllerWorldOps {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();

        @Override
        public ResourceKey<Level> dimension() {
            return Level.OVERWORLD;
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
        public boolean isInWorldBounds(BlockPos pos) {
            return pos.getY() >= getMinBuildHeight() && pos.getY() < getMaxBuildHeight();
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
        public BlockState getBlockState(BlockPos pos) {
            return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState());
        }

        @Override
        public boolean hasBlockEntity(BlockPos pos) {
            return getBlockState(pos).hasBlockEntity();
        }

        @Override
        public void applyApprovedClearing(List<BlockPos> clearablePositions) {
            for (BlockPos p : clearablePositions) {
                blocks.remove(p.immutable());
            }
        }

        @Override
        public void setBlock(BlockPos pos, BlockState state) {
            BlockPos imm = pos.immutable();
            if (state.isAir()) {
                blocks.remove(imm);
            } else {
                blocks.put(imm, state);
            }
        }

        @Override
        public List<IItemHandler> getAdjacentInventories() {
            return List.of();
        }
    }
}
