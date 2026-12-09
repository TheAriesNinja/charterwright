package com.ariesninja.charterwright;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TemplateRegistry.PlacedBlock;
import com.ariesninja.charterwright.blueprint.BlueprintReloadListener;
import com.ariesninja.charterwright.blueprint.BlueprintTransformer;
import com.ariesninja.charterwright.engine.ActiveReservationTracker;
import com.ariesninja.charterwright.engine.BuildQueueManager;
import com.ariesninja.charterwright.engine.JobLifecycle;
import com.ariesninja.charterwright.engine.JobSnapshot;
import com.ariesninja.charterwright.engine.JobType;
import com.ariesninja.charterwright.engine.PlacementSorter;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Milestone2VerificationTest {

    private static final List<String> DATA_TEMPLATES = List.of("timber_cabin", "charter_hall", "supply_depot");

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    @AfterEach
    void resetEnvironment() {
        BuildQueueManager.clearQueue();
        ActiveReservationTracker.clearAll();
        TemplateRegistry.registerDefaults();
    }

    @Test
    void loadsAllThreeStarterJsonBlueprintsAlongsideBuiltinWatchpostFallback() throws Exception {
        int loaded = loadAllStarterJsonBlueprints();
        assertEquals(3, loaded);
        assertEquals(4, TemplateRegistry.all().size());

        BlueprintDefinition watchpost = TemplateRegistry.get(id("watchpost_starter")).orElseThrow();
        BlueprintDefinition cabin = TemplateRegistry.get(id("timber_cabin")).orElseThrow();
        BlueprintDefinition hall = TemplateRegistry.get(id("charter_hall")).orElseThrow();
        BlueprintDefinition depot = TemplateRegistry.get(id("supply_depot")).orElseThrow();

        assertEquals(new Vec3i(3, 5, 3), watchpost.size());
        assertEquals(new Vec3i(7, 5, 7), cabin.size());
        assertEquals(new Vec3i(11, 6, 9), hall.size());
        assertEquals(new Vec3i(9, 5, 7), depot.size());

        // Markers
        assertTrue(watchpost.markers().containsKey("entrance"));
        assertTrue(watchpost.markers().containsKey("foundation_post"));
        assertTrue(cabin.markers().containsKey("entrance"));
        assertTrue(hall.markers().containsKey("entrance"));
        assertTrue(hall.markers().containsKey("workstation"));
        assertTrue(depot.markers().containsKey("entrance"));
        assertTrue(depot.markers().containsKey("supply_chest"));

        // Key architectural blocks present
        assertTrue(watchpost.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof LadderBlock));
        assertTrue(watchpost.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof WallTorchBlock));
        assertTrue(cabin.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof DoorBlock));
        assertTrue(cabin.blocks().values().stream().anyMatch(s -> s.is(Blocks.GLASS_PANE)));
        assertTrue(hall.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof LecternBlock));
        assertTrue(hall.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof LanternBlock));
        assertEquals(4, hall.blocks().values().stream().filter(s -> s.getBlock() instanceof DoorBlock).count());
        assertTrue(depot.blocks().values().stream().anyMatch(s -> s.getBlock() instanceof BarrelBlock));
        assertTrue(depot.blocks().values().stream().anyMatch(s -> s.is(Blocks.OAK_SLAB)));
    }

    @Test
    void transformsAllFourStarterTemplatesAcrossAllRotationsAndMirrors() throws Exception {
        loadAllStarterJsonBlueprints();
        List<BlueprintDefinition> starters = List.of(
                TemplateRegistry.get(id("watchpost_starter")).orElseThrow(),
                TemplateRegistry.get(id("timber_cabin")).orElseThrow(),
                TemplateRegistry.get(id("charter_hall")).orElseThrow(),
                TemplateRegistry.get(id("supply_depot")).orElseThrow()
        );

        for (BlueprintDefinition original : starters) {
            for (Rotation rotation : Rotation.values()) {
                for (Mirror mirror : Mirror.values()) {
                    BlueprintDefinition transformed = BlueprintTransformer.transform(original, rotation, mirror);

                    // No coordinate collisions or dropped blocks
                    assertEquals(original.blocks().size(), transformed.blocks().size(),
                            () -> "Block count mismatch for " + original.id() + " under " + rotation + "/" + mirror);

                    // Dimension swap on 90/270 deg
                    Vec3i expectedSize = (rotation == Rotation.CLOCKWISE_90 || rotation == Rotation.COUNTERCLOCKWISE_90)
                            ? new Vec3i(original.size().getZ(), original.size().getY(), original.size().getX())
                            : original.size();
                    assertEquals(expectedSize, transformed.size());

                    // Markers preserve counts and match transformPos
                    assertEquals(original.markers().keySet(), transformed.markers().keySet());
                    for (String markerName : original.markers().keySet()) {
                        List<BlockPos> origMarkers = original.markers().get(markerName);
                        List<BlockPos> transMarkers = transformed.markers().get(markerName);
                        assertEquals(origMarkers.size(), transMarkers.size());
                        for (int i = 0; i < origMarkers.size(); i++) {
                            assertEquals(
                                    BlueprintTransformer.transformPos(origMarkers.get(i), original.anchorOffset(), rotation, mirror),
                                    transMarkers.get(i));
                        }
                    }

                    // Directional blockstates (stairs, logs, doors, wall torches) match canonical transformState
                    for (Map.Entry<BlockPos, BlockState> entry : original.blocks().entrySet()) {
                        BlockPos expectedPos = BlueprintTransformer.transformPos(
                                entry.getKey(), original.anchorOffset(), rotation, mirror);
                        BlockState actualState = transformed.blocks().get(expectedPos);
                        assertNotNull(actualState, "Missing transformed block at " + expectedPos);

                        BlockState origState = entry.getValue();
                        if (origState.getBlock() instanceof StairBlock
                                || origState.getBlock() instanceof RotatedPillarBlock
                                || origState.getBlock() instanceof DoorBlock
                                || origState.getBlock() instanceof WallTorchBlock) {
                            assertEquals(
                                    BlueprintTransformer.transformState(origState, rotation, mirror),
                                    actualState,
                                    () -> "Directional BlockState mismatch for " + origState + " in " + original.id()
                                            + " under " + rotation + "/" + mirror);
                        }
                    }
                }
            }
        }
    }

    @Test
    void placementSorterSeparatesStructuralPassAndOrdersDoorHalvesOnStarterTemplates() throws Exception {
        loadAllStarterJsonBlueprints();
        List<BlueprintDefinition> starters = List.of(
                TemplateRegistry.get(id("watchpost_starter")).orElseThrow(),
                TemplateRegistry.get(id("timber_cabin")).orElseThrow(),
                TemplateRegistry.get(id("charter_hall")).orElseThrow(),
                TemplateRegistry.get(id("supply_depot")).orElseThrow()
        );

        for (BlueprintDefinition bp : starters) {
            List<PlacedBlock> allBlocks = bp.blocks().entrySet().stream()
                    .map(e -> new PlacedBlock(e.getKey(), e.getValue()))
                    .toList();
            PlacementSorter.SortedPasses sorted = PlacementSorter.partition(allBlocks);

            assertEquals(allBlocks.size(), sorted.primaryPass().size() + sorted.secondaryPass().size());
            assertFalse(sorted.primaryPass().isEmpty());
            assertFalse(sorted.secondaryPass().isEmpty(), "Expected Pass 2 items in " + bp.id());

            // Pass 1 must not contain doors, torches, wall torches, lanterns, or ladders
            for (PlacedBlock pb : sorted.primaryPass()) {
                assertFalse(PlacementSorter.isSecondaryPassBlock(pb.state()),
                        "Pass 1 unexpectedly contains secondary block " + pb.state() + " in " + bp.id());
            }

            // Lower door halves must strictly precede upper door halves
            int lastLowerIdx = -1;
            int firstUpperIdx = Integer.MAX_VALUE;
            List<PlacedBlock> secondary = sorted.secondaryPass();
            for (int i = 0; i < secondary.size(); i++) {
                BlockState state = secondary.get(i).state();
                if (state.getBlock() instanceof DoorBlock) {
                    if (state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER) {
                        lastLowerIdx = Math.max(lastLowerIdx, i);
                    } else {
                        firstUpperIdx = Math.min(firstUpperIdx, i);
                    }
                }
            }
            if (lastLowerIdx >= 0 && firstUpperIdx < Integer.MAX_VALUE) {
                assertTrue(lastLowerIdx < firstUpperIdx,
                        "All LOWER door halves must precede UPPER halves in " + bp.id());
            }
        }
    }

    @Test
    void activeReservationTrackerBlocksOverlapsAndReleasesOnCancellationAndCompletion() throws Exception {
        loadAllStarterJsonBlueprints();
        BlueprintDefinition cabin = BlueprintTransformer.transform(
                TemplateRegistry.get(id("timber_cabin")).orElseThrow(),
                Rotation.CLOCKWISE_90,
                Mirror.NONE
        );
        BlueprintDefinition depot = TemplateRegistry.get(id("supply_depot")).orElseThrow();

        BlockPos cabinOrigin = new BlockPos(0, 64, 0);
        BoundingBox cabinBounds = StructuralSanitizer.computeBoundingBox(cabinOrigin, cabin);
        PlacementSorter.SortedPasses cabinPasses = PlacementSorter.partition(
                cabin.blocks().entrySet().stream().map(e -> new PlacedBlock(e.getKey(), e.getValue())).toList());

        JobSnapshot cabinJob = new JobSnapshot(
                UUID.randomUUID(),
                BuildQueueManager.SYSTEM_OWNER_ID,
                Optional.empty(),
                cabin.id(),
                Level.OVERWORLD,
                cabinOrigin,
                cabinBounds,
                JobType.BUILD,
                List.of(),
                cabinPasses.primaryPass(),
                cabinPasses.secondaryPass()
        );

        BuildQueueManager.ActiveBuildJob activeCabin = BuildQueueManager.enqueue(cabinJob);
        assertEquals(1, ActiveReservationTracker.count());

        // Overlapping depot at (2, 64, 2) must be rejected by both tracker and BuildQueueManager
        BlockPos overlappingOrigin = new BlockPos(2, 64, 2);
        BoundingBox depotBounds = StructuralSanitizer.computeBoundingBox(overlappingOrigin, depot);
        assertTrue(ActiveReservationTracker.isOverlapping(Level.OVERWORLD, depotBounds));

        PlacementSorter.SortedPasses depotPasses = PlacementSorter.partition(
                depot.blocks().entrySet().stream().map(e -> new PlacedBlock(e.getKey(), e.getValue())).toList());
        JobSnapshot overlappingJob = new JobSnapshot(
                UUID.randomUUID(),
                BuildQueueManager.SYSTEM_OWNER_ID,
                Optional.empty(),
                depot.id(),
                Level.OVERWORLD,
                overlappingOrigin,
                depotBounds,
                JobType.BUILD,
                List.of(),
                depotPasses.primaryPass(),
                depotPasses.secondaryPass()
        );
        assertThrows(IllegalStateException.class, () -> BuildQueueManager.enqueue(overlappingJob));

        // Cancelling cabin job releases reservation immediately
        assertTrue(BuildQueueManager.cancelJob(activeCabin.jobId));
        assertEquals(JobLifecycle.CANCELLED, activeCabin.state());
        assertEquals(0, ActiveReservationTracker.count());
        assertFalse(ActiveReservationTracker.isOverlapping(Level.OVERWORLD, depotBounds));

        // Enqueueing depot now succeeds and releases reservation on clearQueue
        BuildQueueManager.enqueue(overlappingJob);
        assertEquals(1, ActiveReservationTracker.count());
        assertEquals(1, BuildQueueManager.clearQueue());
        assertEquals(0, ActiveReservationTracker.count());
    }

    private int loadAllStarterJsonBlueprints() throws Exception {
        Map<ResourceLocation, JsonElement> jsonMap = new LinkedHashMap<>();
        for (String name : DATA_TEMPLATES) {
            String path = "data/charterwright/charterwright_templates/" + name + ".json";
            try (InputStream stream = getClass().getClassLoader().getResourceAsStream(path)) {
                assertNotNull(stream, "Missing classpath template: " + path);
                try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                    jsonMap.put(id(name), JsonParser.parseReader(reader));
                }
            }
        }
        BlueprintReloadListener listener = new BlueprintReloadListener(BuiltInRegistries.BLOCK.asLookup());
        return listener.loadFromJsonMap(jsonMap);
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("charterwright", path);
    }
}
