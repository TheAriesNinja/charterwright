package com.ariesninja.charterwright.engine;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.FoundationMode;
import com.ariesninja.charterwright.api.TerrainPolicy;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StructuralSanitizerTest {

    private static final BlockPos ORIGIN = new BlockPos(0, 64, 0);

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    @AfterEach
    void resetReservations() {
        ActiveReservationTracker.clearAll();
    }

    @Test
    void enforcesBoundsWorldBorderLoadedChunksAndReservationOverlapsWithoutMutatingWorld() {
        BlueprintDefinition bp = singleBlockBlueprint(FoundationMode.NONE, TerrainPolicy.STRICT_AIR_ONLY);

        // Out of vertical build limits
        FakeWorld lowWorld = new FakeWorld();
        assertFalse(StructuralSanitizer.sanitize(lowWorld, new BlockPos(0, -65, 0), bp, TerrainPolicy.STRICT_AIR_ONLY).valid());
        assertFalse(StructuralSanitizer.sanitize(lowWorld, new BlockPos(0, 320, 0), bp, TerrainPolicy.STRICT_AIR_ONLY).valid());

        // Outside world border
        FakeWorld borderWorld = new FakeWorld();
        borderWorld.withinBorder = false;
        assertFalse(StructuralSanitizer.sanitize(borderWorld, ORIGIN, bp, TerrainPolicy.STRICT_AIR_ONLY).valid());

        // Unloaded chunks
        FakeWorld unloadedWorld = new FakeWorld();
        unloadedWorld.chunksLoaded = false;
        assertFalse(StructuralSanitizer.sanitize(unloadedWorld, ORIGIN, bp, TerrainPolicy.STRICT_AIR_ONLY).valid());

        // Active reservation overlap
        FakeWorld world = new FakeWorld();
        UUID existingJob = UUID.randomUUID();
        assertTrue(ActiveReservationTracker.reserve(Level.OVERWORLD, existingJob, new BoundingBox(0, 64, 0, 2, 66, 2)));
        assertFalse(StructuralSanitizer.sanitize(world, ORIGIN, bp, TerrainPolicy.STRICT_AIR_ONLY).valid());

        // Releasing reservation allows sanitization to succeed, and sanitize never mutates world
        ActiveReservationTracker.release(Level.OVERWORLD, existingJob);
        StructuralSanitizer.SanitizationResult ok = StructuralSanitizer.sanitize(world, ORIGIN, bp, TerrainPolicy.STRICT_AIR_ONLY);
        assertTrue(ok.valid());
        assertEquals(0, world.writeCount);
        assertEquals(new BoundingBox(0, 64, 0, 0, 64, 0), ok.boundingBox());
    }

    @Test
    void strictAirOnlyAllowsAirAndShortGrassButRejectsFlowersThickSnowSolidAndProtectedBlocks() {
        BlueprintDefinition bp = singleBlockBlueprint(FoundationMode.NONE, TerrainPolicy.STRICT_AIR_ONLY);

        FakeWorld airWorld = new FakeWorld();
        assertTrue(StructuralSanitizer.sanitize(airWorld, ORIGIN, bp, TerrainPolicy.STRICT_AIR_ONLY).valid());

        FakeWorld grassWorld = new FakeWorld();
        grassWorld.setBlock(ORIGIN, Blocks.SHORT_GRASS.defaultBlockState());
        StructuralSanitizer.SanitizationResult grassResult =
                StructuralSanitizer.sanitize(grassWorld, ORIGIN, bp, TerrainPolicy.STRICT_AIR_ONLY);
        assertTrue(grassResult.valid());
        assertTrue(grassResult.clearablePositions().isEmpty());

        List<BlockState> rejected = List.of(
                Blocks.DANDELION.defaultBlockState(),
                Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 2),
                Blocks.DIRT.defaultBlockState(),
                Blocks.OAK_LOG.defaultBlockState(),
                Blocks.WATER.defaultBlockState(),
                Blocks.CHEST.defaultBlockState()
        );
        for (BlockState state : rejected) {
            FakeWorld w = new FakeWorld();
            w.setBlock(ORIGIN, state);
            assertFalse(StructuralSanitizer.sanitize(w, ORIGIN, bp, TerrainPolicy.STRICT_AIR_ONLY).valid(),
                    "STRICT_AIR_ONLY should reject " + state);
        }
    }

    @Test
    void surfaceClearingAllowsClutterAndThinSnowAndRejectsLogsChestsFluidsAndSolidTerrain() {
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        blocks.put(new BlockPos(0, 0, 0), Blocks.COBBLESTONE.defaultBlockState()); // air
        blocks.put(new BlockPos(1, 0, 0), Blocks.COBBLESTONE.defaultBlockState()); // dandelion
        blocks.put(new BlockPos(2, 0, 0), Blocks.COBBLESTONE.defaultBlockState()); // poppy
        blocks.put(new BlockPos(3, 0, 0), Blocks.COBBLESTONE.defaultBlockState()); // short grass
        blocks.put(new BlockPos(4, 0, 0), Blocks.COBBLESTONE.defaultBlockState()); // tall grass
        blocks.put(new BlockPos(5, 0, 0), Blocks.COBBLESTONE.defaultBlockState()); // fern
        blocks.put(new BlockPos(6, 0, 0), Blocks.COBBLESTONE.defaultBlockState()); // dead bush
        blocks.put(new BlockPos(7, 0, 0), Blocks.COBBLESTONE.defaultBlockState()); // snow layers=1
        blocks.put(new BlockPos(8, 0, 0), Blocks.COBBLESTONE.defaultBlockState()); // snow layers=2

        BlueprintDefinition multi = new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("charterwright", "clutter_test"),
                "Clutter Test",
                "test",
                new Vec3i(9, 1, 1),
                BlockPos.ZERO,
                Direction.NORTH,
                TerrainPolicy.SURFACE_CLEARING,
                FoundationMode.NONE,
                blocks,
                Map.of()
        );

        FakeWorld world = new FakeWorld();
        world.setBlock(ORIGIN.offset(1, 0, 0), Blocks.DANDELION.defaultBlockState());
        world.setBlock(ORIGIN.offset(2, 0, 0), Blocks.POPPY.defaultBlockState());
        world.setBlock(ORIGIN.offset(3, 0, 0), Blocks.SHORT_GRASS.defaultBlockState());
        world.setBlock(ORIGIN.offset(4, 0, 0), Blocks.TALL_GRASS.defaultBlockState());
        world.setBlock(ORIGIN.offset(5, 0, 0), Blocks.FERN.defaultBlockState());
        world.setBlock(ORIGIN.offset(6, 0, 0), Blocks.DEAD_BUSH.defaultBlockState());
        world.setBlock(ORIGIN.offset(7, 0, 0), Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 1));
        world.setBlock(ORIGIN.offset(8, 0, 0), Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 2));

        StructuralSanitizer.SanitizationResult res =
                StructuralSanitizer.sanitize(world, ORIGIN, multi, TerrainPolicy.SURFACE_CLEARING);
        assertTrue(res.valid(), () -> "Expected valid result, got: " + res.reason());
        assertEquals(8, res.clearablePositions().size());
        assertFalse(res.clearablePositions().contains(ORIGIN));
        assertEquals(0, world.writeCount, "sanitize() must never mutate world");

        // Verify rejections under SURFACE_CLEARING
        BlueprintDefinition single = singleBlockBlueprint(FoundationMode.NONE, TerrainPolicy.SURFACE_CLEARING);
        List<BlockState> rejected = List.of(
                Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 3),
                Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 8),
                Blocks.OAK_LOG.defaultBlockState(),
                Blocks.OAK_LEAVES.defaultBlockState(),
                Blocks.WATER.defaultBlockState(),
                Blocks.LAVA.defaultBlockState(),
                Blocks.CHEST.defaultBlockState(),
                Blocks.FURNACE.defaultBlockState(),
                Blocks.DIRT.defaultBlockState(),
                Blocks.STONE.defaultBlockState()
        );
        for (BlockState state : rejected) {
            FakeWorld w = new FakeWorld();
            w.setBlock(ORIGIN, state);
            assertFalse(StructuralSanitizer.sanitize(w, ORIGIN, single, TerrainPolicy.SURFACE_CLEARING).valid(),
                    "SURFACE_CLEARING should reject " + state);
        }
    }

    @Test
    void terrainReplacementAllowsNaturalTerrainWhileEnforcingProtectedAndBlockEntityLocks() {
        BlueprintDefinition single = singleBlockBlueprint(FoundationMode.NONE, TerrainPolicy.TERRAIN_REPLACEMENT);

        List<BlockState> allowedTerrain = List.of(
                Blocks.DIRT.defaultBlockState(),
                Blocks.GRASS_BLOCK.defaultBlockState(),
                Blocks.STONE.defaultBlockState(),
                Blocks.SAND.defaultBlockState(),
                Blocks.GRAVEL.defaultBlockState(),
                Blocks.DEEPSLATE.defaultBlockState()
        );
        for (BlockState terrain : allowedTerrain) {
            FakeWorld w = new FakeWorld();
            w.setBlock(ORIGIN, terrain);
            assertTrue(StructuralSanitizer.sanitize(w, ORIGIN, single, TerrainPolicy.TERRAIN_REPLACEMENT).valid(),
                    "TERRAIN_REPLACEMENT should allow " + terrain);
        }

        // Protected blocks & BlockEntities must never be overwritten under any policy
        List<BlockState> neverOverwrite = List.of(
                Blocks.BEDROCK.defaultBlockState(),
                Blocks.NETHER_PORTAL.defaultBlockState(),
                Blocks.END_PORTAL.defaultBlockState(),
                Blocks.END_PORTAL_FRAME.defaultBlockState(),
                Blocks.BARRIER.defaultBlockState(),
                Blocks.COMMAND_BLOCK.defaultBlockState(),
                Blocks.STRUCTURE_BLOCK.defaultBlockState(),
                Blocks.JIGSAW.defaultBlockState(),
                Blocks.CHEST.defaultBlockState(),
                Blocks.FURNACE.defaultBlockState(),
                Blocks.OAK_SIGN.defaultBlockState(),
                Blocks.OAK_PLANKS.defaultBlockState()
        );
        for (BlockState blocked : neverOverwrite) {
            FakeWorld w = new FakeWorld();
            w.setBlock(ORIGIN, blocked);
            assertFalse(StructuralSanitizer.sanitize(w, ORIGIN, single, TerrainPolicy.TERRAIN_REPLACEMENT).valid(),
                    "TERRAIN_REPLACEMENT must reject " + blocked);
        }

        // Dynamic BlockEntity presence check even when block state itself isn't an EntityBlock
        FakeWorld customBeWorld = new FakeWorld();
        customBeWorld.setBlock(ORIGIN, Blocks.DIRT.defaultBlockState());
        customBeWorld.blockEntities.add(ORIGIN);
        assertFalse(StructuralSanitizer.sanitize(customBeWorld, ORIGIN, single, TerrainPolicy.TERRAIN_REPLACEMENT).valid());
    }

    @Test
    void validatesAllFoundationModesWithinThreeBlockDepth() {
        Map<BlockPos, BlockState> footprintBlocks = new LinkedHashMap<>();
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) {
                footprintBlocks.put(new BlockPos(x, 0, z), Blocks.COBBLESTONE.defaultBlockState());
            }
        }

        // 1. FULL_FOOTPRINT requires solid ground within 3 blocks beneath every (x, z)
        BlueprintDefinition fullFp = new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("charterwright", "full_fp"),
                "Full FP",
                "test",
                new Vec3i(3, 1, 3),
                BlockPos.ZERO,
                Direction.NORTH,
                TerrainPolicy.STRICT_AIR_ONLY,
                FoundationMode.FULL_FOOTPRINT,
                footprintBlocks,
                Map.of()
        );

        FakeWorld fullSupportWorld = new FakeWorld();
        fillGround(fullSupportWorld, 0, 63, 0, 2, 2, Blocks.STONE.defaultBlockState());
        // Drop center support to dy=3 (y=61) -> still valid
        fullSupportWorld.setBlock(new BlockPos(1, 63, 1), Blocks.AIR.defaultBlockState());
        fullSupportWorld.setBlock(new BlockPos(1, 61, 1), Blocks.DIRT.defaultBlockState());
        assertTrue(StructuralSanitizer.sanitize(fullSupportWorld, ORIGIN, fullFp, TerrainPolicy.STRICT_AIR_ONLY).valid());

        // Drop center support to dy=4 (y=60) -> FULL_FOOTPRINT rejects, PERIMETER_ONLY still accepts
        fullSupportWorld.setBlock(new BlockPos(1, 61, 1), Blocks.AIR.defaultBlockState());
        fullSupportWorld.setBlock(new BlockPos(1, 60, 1), Blocks.DIRT.defaultBlockState());
        assertFalse(StructuralSanitizer.sanitize(fullSupportWorld, ORIGIN, fullFp, TerrainPolicy.STRICT_AIR_ONLY).valid());

        BlueprintDefinition perimeterFp = new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("charterwright", "perim_fp"),
                "Perim FP",
                "test",
                new Vec3i(3, 1, 3),
                BlockPos.ZERO,
                Direction.NORTH,
                TerrainPolicy.STRICT_AIR_ONLY,
                FoundationMode.PERIMETER_ONLY,
                footprintBlocks,
                Map.of()
        );
        assertTrue(StructuralSanitizer.sanitize(fullSupportWorld, ORIGIN, perimeterFp, TerrainPolicy.STRICT_AIR_ONLY).valid());

        // Remove one perimeter corner support -> PERIMETER_ONLY rejects
        fullSupportWorld.setBlock(new BlockPos(0, 63, 0), Blocks.WATER.defaultBlockState());
        assertFalse(StructuralSanitizer.sanitize(fullSupportWorld, ORIGIN, perimeterFp, TerrainPolicy.STRICT_AIR_ONLY).valid());

        // 3. ANCHOR_POINTS checks "foundation_post" markers
        BlueprintDefinition missingPosts = new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("charterwright", "anchor_missing"),
                "Anchor Missing",
                "test",
                new Vec3i(3, 1, 3),
                BlockPos.ZERO,
                Direction.NORTH,
                TerrainPolicy.STRICT_AIR_ONLY,
                FoundationMode.ANCHOR_POINTS,
                footprintBlocks,
                Map.of()
        );
        assertFalse(StructuralSanitizer.sanitize(fullSupportWorld, ORIGIN, missingPosts, TerrainPolicy.STRICT_AIR_ONLY).valid());

        BlueprintDefinition withPosts = new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("charterwright", "anchor_posts"),
                "Anchor Posts",
                "test",
                new Vec3i(3, 1, 3),
                BlockPos.ZERO,
                Direction.NORTH,
                TerrainPolicy.STRICT_AIR_ONLY,
                FoundationMode.ANCHOR_POINTS,
                footprintBlocks,
                Map.of("foundation_post", List.of(new BlockPos(0, 0, 0), new BlockPos(2, 0, 2)))
        );
        FakeWorld postWorld = new FakeWorld();
        postWorld.setBlock(new BlockPos(0, 63, 0), Blocks.STONE.defaultBlockState());
        postWorld.setBlock(new BlockPos(2, 61, 2), Blocks.COBBLESTONE.defaultBlockState());
        assertTrue(StructuralSanitizer.sanitize(postWorld, ORIGIN, withPosts, TerrainPolicy.STRICT_AIR_ONLY).valid());

        postWorld.setBlock(new BlockPos(2, 61, 2), Blocks.AIR.defaultBlockState());
        assertFalse(StructuralSanitizer.sanitize(postWorld, ORIGIN, withPosts, TerrainPolicy.STRICT_AIR_ONLY).valid());

        // 4. NONE passes over void/air
        BlueprintDefinition noneFp = new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("charterwright", "none_fp"),
                "None FP",
                "test",
                new Vec3i(3, 1, 3),
                BlockPos.ZERO,
                Direction.NORTH,
                TerrainPolicy.STRICT_AIR_ONLY,
                FoundationMode.NONE,
                footprintBlocks,
                Map.of()
        );
        assertTrue(StructuralSanitizer.sanitize(new FakeWorld(), ORIGIN, noneFp, TerrainPolicy.STRICT_AIR_ONLY).valid());
    }

    @Test
    void applyApprovedClearingRemovesOnlyApprovedClutterAndSkipsProtectedBlocks() {
        FakeWorld world = new FakeWorld();
        BlockPos flowerPos = new BlockPos(1, 64, 0);
        BlockPos grassPos = new BlockPos(2, 64, 0);
        BlockPos chestPos = new BlockPos(3, 64, 0);
        BlockPos untouchedPos = new BlockPos(4, 64, 0);

        world.setBlock(flowerPos, Blocks.DANDELION.defaultBlockState());
        world.setBlock(grassPos, Blocks.SHORT_GRASS.defaultBlockState());
        world.setBlock(chestPos, Blocks.CHEST.defaultBlockState());
        world.setBlock(untouchedPos, Blocks.POPPY.defaultBlockState());

        List<BlockPos> approved = new ArrayList<>(List.of(flowerPos, grassPos, chestPos));
        StructuralSanitizer.applyApprovedClearing(world, approved);

        assertTrue(world.getBlockState(flowerPos).isAir());
        assertTrue(world.getBlockState(grassPos).isAir());
        assertTrue(world.getBlockState(chestPos).is(Blocks.CHEST), "Protected block entity must not be cleared");
        assertTrue(world.getBlockState(untouchedPos).is(Blocks.POPPY), "Unapproved positions must remain untouched");
    }

    private static BlueprintDefinition singleBlockBlueprint(FoundationMode foundationMode, TerrainPolicy policy) {
        return new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("charterwright", "single"),
                "Single",
                "test",
                new Vec3i(1, 1, 1),
                BlockPos.ZERO,
                Direction.NORTH,
                policy,
                foundationMode,
                Map.of(BlockPos.ZERO, Blocks.COBBLESTONE.defaultBlockState()),
                Map.of()
        );
    }

    private static void fillGround(FakeWorld world, int minX, int y, int minZ, int maxX, int maxZ, BlockState state) {
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                world.setBlock(new BlockPos(x, y, z), state);
            }
        }
    }

    private static final class FakeWorld implements StructuralSanitizer.WorldView, StructuralSanitizer.ClearingTarget {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();
        final Set<BlockPos> blockEntities = new HashSet<>();
        boolean withinBorder = true;
        boolean chunksLoaded = true;
        int writeCount = 0;

        void setBlock(BlockPos pos, BlockState state) {
            BlockPos immutable = pos.immutable();
            if (state.isAir()) {
                blocks.remove(immutable);
            } else {
                blocks.put(immutable, state);
            }
        }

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
            return withinBorder;
        }

        @Override
        public boolean hasChunksAt(BoundingBox box) {
            return chunksLoaded;
        }

        @Override
        public boolean isLoaded(BlockPos pos) {
            return chunksLoaded;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState());
        }

        @Override
        public boolean hasBlockEntity(BlockPos pos) {
            return blockEntities.contains(pos);
        }

        @Override
        public void setAir(BlockPos pos) {
            writeCount++;
            blocks.remove(pos.immutable());
        }
    }
}
