package com.ariesninja.charterwright;

import com.ariesninja.charterwright.ai.ParametricBlueprintCompiler;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TemplateRegistry.PlacedBlock;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.blueprint.BlueprintReloadListener;
import com.ariesninja.charterwright.blueprint.BlueprintTransformer;
import com.ariesninja.charterwright.blueprint.CustomBlueprintStorage;
import com.ariesninja.charterwright.blueprint.MirrorMode;
import com.ariesninja.charterwright.blueprint.PaletteRemapper;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.blueprint.StructureScannerService;
import com.ariesninja.charterwright.economy.BlueprintMaterialCalculator;
import com.ariesninja.charterwright.engine.ActiveReservationTracker;
import com.ariesninja.charterwright.engine.PlacementSorter;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.ariesninja.charterwright.engine.ZoneBuildJobEngine;
import com.ariesninja.charterwright.entity.CitizenProfession;
import com.ariesninja.charterwright.item.BlueprintBookSelection;
import com.ariesninja.charterwright.network.SaveScannedBlueprintPayload;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import com.ariesninja.charterwright.zone.ZoneStructureRecord;
import com.ariesninja.charterwright.zone.ZoneStructureStatus;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.items.IItemHandler;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.annotation.Nullable;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Milestone160Stage3QaAuditTest {

    private static final List<String> STAGE3_TEMPLATES = List.of(
            "manor_house",
            "stone_watchtower",
            "library_archive",
            "harbor_lighthouse",
            "herbalist_greenhouse",
            "cozy_tavern",
            "stonemason_workshop",
            "royal_chapel"
    );

    private static final class InMemoryZoneWorld implements StructuralSanitizer.WorldView, ZoneBuildJobEngine.EngineWorld {
        final Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();

        @Override
        public ResourceKey<Level> dimension() {
            return Level.OVERWORLD;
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
        public boolean isInWorldBounds(BlockPos pos) {
            return pos.getY() >= -64 && pos.getY() < 320;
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
        public BlockState getBlockState(BlockPos pos) {
            return blocks.getOrDefault(pos.immutable(), Blocks.AIR.defaultBlockState());
        }

        @Override
        public boolean hasBlockEntity(BlockPos pos) {
            return false;
        }

        @Override
        public void setBlock(BlockPos pos, BlockState state) {
            if (state.isAir()) {
                blocks.remove(pos.immutable());
            } else {
                blocks.put(pos.immutable(), state);
            }
        }

        @Override
        public List<IItemHandler> getZoneInventories(@Nullable BlockPos controllerPos) {
            return List.of();
        }

        @Override
        public void dropOverflowStack(BlockPos dropPos, ItemStack stack) {
        }
    }

    @BeforeAll
    static void bootstrapRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        TemplateRegistry.registerDefaults();
    }

    @Test
    void structureScannerCapturesClassifiesSavesReloadsAndDeconstructsCleanly(@TempDir Path tempDir) throws Exception {
        TemplateRegistry.clearRuntime();
        ActiveReservationTracker.clearAll();

        Map<BlockPos, BlockState> worldBlocks = new LinkedHashMap<>();
        // 5x5 foundation at y=64 (with stone bricks) + oak plank walls + interior fixtures
        for (int x = 10; x <= 14; x++) {
            for (int z = 20; z <= 24; z++) {
                worldBlocks.put(new BlockPos(x, 64, z), Blocks.STONE_BRICKS.defaultBlockState());
            }
        }
        for (int y = 65; y <= 67; y++) {
            for (int x = 10; x <= 14; x++) {
                for (int z = 20; z <= 24; z++) {
                    if (x == 10 || x == 14 || z == 20 || z == 24) {
                        worldBlocks.put(new BlockPos(x, y, z), Blocks.OAK_PLANKS.defaultBlockState());
                    }
                }
            }
        }
        // Carve north doorway + place paired door preserving hinge/facing/half
        BlockPos doorLower = new BlockPos(12, 65, 20);
        BlockPos doorUpper = new BlockPos(12, 66, 20);
        worldBlocks.put(doorLower, Blocks.OAK_DOOR.defaultBlockState()
                .setValue(DoorBlock.FACING, Direction.SOUTH)
                .setValue(DoorBlock.HINGE, DoorHingeSide.RIGHT)
                .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        worldBlocks.put(doorUpper, Blocks.OAK_DOOR.defaultBlockState()
                .setValue(DoorBlock.FACING, Direction.SOUTH)
                .setValue(DoorBlock.HINGE, DoorHingeSide.RIGHT)
                .setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));

        // Roof slabs/stairs at y=68
        for (int x = 10; x <= 14; x++) {
            for (int z = 20; z <= 24; z++) {
                worldBlocks.put(new BlockPos(x, 68, z), Blocks.OAK_SLAB.defaultBlockState());
            }
        }

        // Interior furnishings (Pass 2)
        worldBlocks.put(new BlockPos(11, 65, 22), Blocks.RED_BED.defaultBlockState()
                .setValue(BedBlock.FACING, Direction.SOUTH)
                .setValue(BedBlock.PART, BedPart.FOOT));
        worldBlocks.put(new BlockPos(11, 65, 23), Blocks.RED_BED.defaultBlockState()
                .setValue(BedBlock.FACING, Direction.SOUTH)
                .setValue(BedBlock.PART, BedPart.HEAD));
        worldBlocks.put(new BlockPos(13, 65, 23), Blocks.CHEST.defaultBlockState()
                .setValue(ChestBlock.FACING, Direction.NORTH));
        worldBlocks.put(new BlockPos(13, 65, 22), Blocks.CRAFTING_TABLE.defaultBlockState());
        worldBlocks.put(new BlockPos(12, 67, 22), Blocks.LANTERN.defaultBlockState()
                .setValue(LanternBlock.HANGING, true));
        worldBlocks.put(new BlockPos(12, 65, 22), Blocks.RED_CARPET.defaultBlockState());

        // Excluded protected block inside scan bounds
        worldBlocks.put(new BlockPos(10, 64, 20), Blocks.BEDROCK.defaultBlockState());

        StructureScannerService.BlockGridSource source = new StructureScannerService.BlockGridSource() {
            @Override
            public BlockState getBlockState(BlockPos pos) {
                return worldBlocks.getOrDefault(pos.immutable(), Blocks.AIR.defaultBlockState());
            }

            @Override
            public boolean isLoaded(BlockPos pos) {
                return true;
            }
        };

        // Oversized box (> 48) must fail cleanly
        StructureScannerService.ScanResult tooBig = StructureScannerService.scanRegion(
                source,
                new BlockPos(0, 64, 0),
                new BlockPos(48, 67, 3),
                "Too Big",
                "custom"
        );
        assertFalse(tooBig.success());
        assertTrue(tooBig.message().contains("48"));

        // Valid scan captures non-air, skips bedrock, splits Pass 1 and Pass 2 cleanly
        StructureScannerService.ScanResult scan = StructureScannerService.scanRegion(
                source,
                new BlockPos(14, 68, 24),
                new BlockPos(10, 64, 20),
                "Player Cozy Lodge",
                "custom"
        );
        assertTrue(scan.success(), scan.message());
        BlueprintDefinition scanned = scan.blueprint();
        assertNotNull(scanned);
        assertEquals(new net.minecraft.core.Vec3i(5, 5, 5), scanned.size());
        assertFalse(scanned.blocks().values().stream().anyMatch(s -> s.is(Blocks.BEDROCK)));

        StructureScannerService.PassPartition passes = StructureScannerService.classifyPasses(scanned);
        assertTrue(passes.pass1Structural().size() > 20);
        assertTrue(passes.pass2InteriorAndFixtures().size() >= 6);
        assertTrue(passes.pass1Structural().stream().noneMatch(pb -> StructureScannerService.isPass2InteriorOrFixture(pb.state())));
        assertTrue(passes.pass2InteriorAndFixtures().stream().anyMatch(pb -> pb.state().getBlock() instanceof BedBlock));
        assertTrue(passes.pass2InteriorAndFixtures().stream().anyMatch(pb -> pb.state().getBlock() instanceof DoorBlock));
        assertTrue(passes.pass2InteriorAndFixtures().stream().anyMatch(pb -> pb.state().getBlock() instanceof ChestBlock));
        assertTrue(passes.pass2InteriorAndFixtures().stream().anyMatch(pb -> pb.state().getBlock() instanceof LanternBlock));

        BlockState capturedDoorLower = scanned.blocks().get(new BlockPos(2, 1, 0));
        assertNotNull(capturedDoorLower);
        assertEquals(DoorHingeSide.RIGHT, capturedDoorLower.getValue(DoorBlock.HINGE));

        // Save to disk, wipe runtime registry, and reload from disk
        Path savedFile = CustomBlueprintStorage.saveAndRegister(scanned, tempDir);
        assertTrue(Files.exists(savedFile));
        TemplateRegistry.clearRuntime();
        assertFalse(TemplateRegistry.get(scanned.id()).isPresent());

        int reloaded = CustomBlueprintStorage.loadAllFromDirectory(tempDir);
        assertEquals(1, reloaded);
        BlueprintDefinition fromDisk = TemplateRegistry.get(scanned.id()).orElseThrow();
        assertEquals(scanned.blocks().size(), fromDisk.blocks().size());
        assertEquals(DoorHingeSide.RIGHT, fromDisk.blocks().get(new BlockPos(2, 1, 0)).getValue(DoorBlock.HINGE));

        // Transform, build via ZoneBuildJobEngine, and cleanly deconstruct to 0 blocks
        InMemoryZoneWorld world = new InMemoryZoneWorld();
        BlockPos stonePos = new BlockPos(0, 64, 0);
        BlockPos ctrlPos = new BlockPos(1, 64, 0);
        UUID ownerId = UUID.randomUUID();
        UUID zoneId = UUID.randomUUID();
        CivicZoneRecord zone = new CivicZoneRecord(
                zoneId,
                "Scan Test Zone",
                ownerId,
                Level.OVERWORLD,
                stonePos,
                ctrlPos,
                true,
                false,
                SettlementTier.OUTPOST,
                stonePos,
                -30, 0, -30, 30, 128, 30,
                List.of(),
                true,
                false,
                List.of()
        );
        // Put floor beneath target anchor so site-prep/build has clear room
        BlockPos anchorOrigin = new BlockPos(6, 64, 6);
        ZoneBuildJobEngine.EnqueueResult startRes = ZoneBuildJobEngine.startZoneBuild(
                zone,
                fromDisk,
                anchorOrigin,
                Direction.EAST,
                MirrorMode.X,
                RegionalPalette.SPRUCE_DEEPSLATE,
                TerrainPolicy.SURFACE_CLEARING,
                true,
                world,
                null
        );
        assertTrue(startRes.started(), startRes.message());
        ZoneStructureRecord builtRecord = startRes.structure();
        assertNotNull(builtRecord);

        for (int i = 0; i < 40; i++) {
            ZoneBuildJobEngine.tick(dim -> world, 50);
        }
        assertFalse(world.blocks.isEmpty(), "Expected scanned blocks placed in world");

        ZoneBuildJobEngine.EnqueueResult tearRes = ZoneBuildJobEngine.startDeconstruct(
                zone,
                builtRecord.withStatusAndProgress(ZoneStructureStatus.COMPLETED, builtRecord.totalBlocks(), builtRecord.totalBlocks()),
                null
        );
        assertTrue(tearRes.started(), tearRes.message());
        for (int i = 0; i < 40; i++) {
            ZoneBuildJobEngine.tick(dim -> world, 50);
        }

        // Only pre-existing site-prep foundation below y=64 (if any) may exist; structure volume [64..69] must be empty
        long leftoverStructureBlocks = world.blocks.keySet().stream()
                .filter(p -> p.getY() >= 64)
                .count();
        assertEquals(0L, leftoverStructureBlocks, "Deconstruction left stray structure blocks: " + world.blocks);
        ActiveReservationTracker.clearAll();
        TemplateRegistry.clearRuntime();
    }

    @Test
    void blueprintBookScanSelectionAndSavePayloadCodecRoundTrip() {
        BlueprintBookSelection initial = BlueprintBookSelection.DEFAULT
                .withScanMode(true)
                .withScanCorner1(new BlockPos(12, 64, -8))
                .withScanCorner2(new BlockPos(20, 72, 4));
        assertTrue(initial.isScanVolumeValid());
        BoundingBox box = initial.scanBoundingBox().orElseThrow();
        assertNotNull(box);
        assertEquals(9, box.getXSpan());
        assertEquals(9, box.getYSpan());
        assertEquals(13, box.getZSpan());

        CompoundTag tag = initial.toTag();
        BlueprintBookSelection fromTag = BlueprintBookSelection.fromTag(tag);
        assertEquals(initial, fromTag);

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        BlueprintBookSelection.STREAM_CODEC.encode(buf, initial);
        BlueprintBookSelection fromNet = BlueprintBookSelection.STREAM_CODEC.decode(buf);
        assertEquals(initial, fromNet);

        SaveScannedBlueprintPayload payload = new SaveScannedBlueprintPayload(
                "My Guild Annex",
                "town",
                new BlockPos(12, 64, -8),
                new BlockPos(20, 72, 4)
        );
        FriendlyByteBuf pBuf = new FriendlyByteBuf(Unpooled.buffer());
        SaveScannedBlueprintPayload.STREAM_CODEC.encode(pBuf, payload);
        SaveScannedBlueprintPayload decoded = SaveScannedBlueprintPayload.STREAM_CODEC.decode(pBuf);
        assertEquals(payload, decoded);
    }

    @Test
    void allEightStage3TemplatesValidateFurnishingsPalettesTransformsAndProfessions() throws Exception {
        Map<ResourceLocation, JsonElement> jsonMap = new LinkedHashMap<>();
        for (String name : STAGE3_TEMPLATES) {
            String path = "data/charterwright/charterwright_templates/" + name + ".json";
            try (InputStream stream = getClass().getClassLoader().getResourceAsStream(path)) {
                assertNotNull(stream, "Missing Stage 3 template JSON: " + path);
                try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                    jsonMap.put(id(name), JsonParser.parseReader(reader));
                }
            }
        }

        BlueprintReloadListener listener = new BlueprintReloadListener(BuiltInRegistries.BLOCK.asLookup());
        int loaded = listener.loadFromJsonMap(jsonMap);
        assertEquals(STAGE3_TEMPLATES.size(), loaded);

        for (String name : STAGE3_TEMPLATES) {
            BlueprintDefinition bp = TemplateRegistry.get(id(name))
                    .orElseThrow(() -> new AssertionError("Stage 3 template missing in registry: " + name));
            assertTrue(bp.blocks().size() >= 100, name + " unexpectedly small");
            assertTrue(bp.markers().containsKey("entrance") && !bp.markers().get("entrance").isEmpty(),
                    name + " missing entrance marker");

            int furnishingCount = ParametricBlueprintCompiler.countInteriorFurnishingBlocks(bp);
            assertTrue(furnishingCount >= 8,
                    name + " interior furnishing count too low (" + furnishingCount + ")");

            // Verify paired doors & beds cleanly formed
            verifyDoorsAndBeds(name, bp);

            // Verify regional palettes & rotations/mirroring preserve block counts cleanly
            for (RegionalPalette palette : RegionalPalette.values()) {
                BlueprintDefinition themed = PaletteRemapper.apply(bp, palette);
                assertEquals(bp.blocks().size(), themed.blocks().size(),
                        name + " palette " + palette + " changed block count");
            }
            for (Rotation rot : Rotation.values()) {
                for (Mirror mirror : Mirror.values()) {
                    BlueprintDefinition rotated = BlueprintTransformer.transform(bp, rot, mirror);
                    assertEquals(bp.blocks().size(), rotated.blocks().size(),
                            name + " transform " + rot + "/" + mirror + " lost blocks");
                }
            }

            // Two-pass sorting and survival materials
            List<PlacedBlock> allBlocks = bp.blocks().entrySet().stream()
                    .map(e -> new PlacedBlock(e.getKey(), e.getValue()))
                    .toList();
            PlacementSorter.SortedPasses sorted = PlacementSorter.partition(allBlocks);
            assertFalse(sorted.primaryPass().isEmpty(), name + " Pass 1 empty");
            assertFalse(sorted.secondaryPass().isEmpty(), name + " Pass 2 empty");

            Map<Item, Integer> mats = BlueprintMaterialCalculator.calculateRequirements(bp);
            assertFalse(mats.isEmpty(), name + " material list empty");
        }

        // Verify profession & guard associations for themed Stage 3 templates
        assertEquals(CitizenProfession.SCRIBE,
                CitizenProfession.resolveForSingleBuilding(id("library_archive"), "Library Archive").citizenProfession());
        assertEquals(CitizenProfession.ALCHEMIST,
                CitizenProfession.resolveForSingleBuilding(id("herbalist_greenhouse"), "Herbalist Greenhouse").citizenProfession());
        assertEquals(CitizenProfession.INNKEEPER,
                CitizenProfession.resolveForSingleBuilding(id("cozy_tavern"), "Cozy Tavern").citizenProfession());
        assertEquals(CitizenProfession.MASON,
                CitizenProfession.resolveForSingleBuilding(id("stonemason_workshop"), "Stonemason Workshop").citizenProfession());
        assertTrue(CitizenProfession.resolveForSingleBuilding(id("stone_watchtower"), "Stone Watchtower").spawnGuard());
    }

    private static void verifyDoorsAndBeds(String name, BlueprintDefinition bp) {
        Map<BlockPos, BlockState> blocks = bp.blocks();
        int doors = 0;
        int beds = 0;
        for (Map.Entry<BlockPos, BlockState> entry : blocks.entrySet()) {
            BlockPos pos = entry.getKey();
            BlockState state = entry.getValue();
            Block block = state.getBlock();
            if (block instanceof DoorBlock && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER) {
                doors++;
                BlockState upper = blocks.get(pos.above());
                assertNotNull(upper, name + " missing upper door half at " + pos.above());
                assertEquals(block, upper.getBlock());
                assertEquals(DoubleBlockHalf.UPPER, upper.getValue(DoorBlock.HALF));
                assertEquals(state.getValue(DoorBlock.FACING), upper.getValue(DoorBlock.FACING));
                assertEquals(state.getValue(DoorBlock.HINGE), upper.getValue(DoorBlock.HINGE));
            } else if (block instanceof BedBlock && state.getValue(BedBlock.PART) == BedPart.FOOT) {
                beds++;
                Direction facing = state.getValue(BedBlock.FACING);
                BlockPos headPos = pos.relative(facing);
                BlockState head = blocks.get(headPos);
                assertNotNull(head, name + " missing bed head at " + headPos);
                assertEquals(block, head.getBlock());
                assertEquals(BedPart.HEAD, head.getValue(BedBlock.PART));
                assertNull(blocks.get(pos.above()), name + " blocked headroom above bed foot at " + pos.above());
                assertNull(blocks.get(headPos.above()), name + " blocked headroom above bed head at " + headPos.above());
            }
        }
        assertTrue(doors >= 1, name + " must have at least 1 paired door");
        assertTrue(beds >= 1 || "stonemason_workshop".equals(name) || "herbalist_greenhouse".equals(name)
                        || "library_archive".equals(name) || "royal_chapel".equals(name) || "stone_watchtower".equals(name),
                name + " residential/civic building missing bed");
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("charterwright", path);
    }
}
