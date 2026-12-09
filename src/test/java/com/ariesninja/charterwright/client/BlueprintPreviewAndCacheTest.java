package com.ariesninja.charterwright.client;

import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.blueprint.MirrorMode;
import com.ariesninja.charterwright.client.render.PreviewBoundsCalculator;
import com.ariesninja.charterwright.item.BlueprintBookSelection;
import com.ariesninja.charterwright.network.BlueprintCatalogEntry;
import com.ariesninja.charterwright.network.SyncBlueprintCatalogPayload;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class BlueprintPreviewAndCacheTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    @AfterEach
    void resetCache() {
        ClientBlueprintCatalogCache.clear();
        TemplateRegistry.registerDefaults();
    }

    @Test
    void previewBoundsCalculatorRotatesDimensionsAndEntranceFaceAcrossAllFourRotations() {
        BlockPos anchor = new BlockPos(10, 64, 20);
        int width = 7;
        int height = 5;
        int length = 11;

        // 0° -> NORTH: X[10..17], Y[64..69], Z[20..31], entrance at minZ edge
        PreviewBoundsCalculator.PreviewBox r0 = PreviewBoundsCalculator.calculate(
                anchor, width, height, length, Direction.NORTH, 0);
        assertEquals(Direction.NORTH, r0.effectiveFacing());
        assertEquals(new AABB(10, 64, 20, 17, 69, 31), r0.footprintBox());
        assertEquals(20.0D, r0.entranceMarkerBox().minZ, 1e-6);
        assertEquals(20.12D, r0.entranceMarkerBox().maxZ, 1e-6);

        // 90° -> EAST: X[10..21], Y[64..69], Z[20..27], entrance at maxX edge
        PreviewBoundsCalculator.PreviewBox r1 = PreviewBoundsCalculator.calculate(
                anchor, width, height, length, Direction.NORTH, 1);
        assertEquals(Direction.EAST, r1.effectiveFacing());
        assertEquals(new AABB(10, 64, 20, 21, 69, 27), r1.footprintBox());
        assertEquals(20.88D, r1.entranceMarkerBox().minX, 1e-6);
        assertEquals(21.0D, r1.entranceMarkerBox().maxX, 1e-6);

        // 180° -> SOUTH: X[10..17], Y[64..69], Z[20..31], entrance at maxZ edge
        PreviewBoundsCalculator.PreviewBox r2 = PreviewBoundsCalculator.calculate(
                anchor, width, height, length, Direction.NORTH, 2);
        assertEquals(Direction.SOUTH, r2.effectiveFacing());
        assertEquals(new AABB(10, 64, 20, 17, 69, 31), r2.footprintBox());
        assertEquals(30.88D, r2.entranceMarkerBox().minZ, 1e-6);
        assertEquals(31.0D, r2.entranceMarkerBox().maxZ, 1e-6);

        // 270° -> WEST: X[10..21], Y[64..69], Z[20..27], entrance at minX edge
        PreviewBoundsCalculator.PreviewBox r3 = PreviewBoundsCalculator.calculate(
                anchor, width, height, length, Direction.NORTH, 3);
        assertEquals(Direction.WEST, r3.effectiveFacing());
        assertEquals(new AABB(10, 64, 20, 21, 69, 27), r3.footprintBox());
        assertEquals(10.0D, r3.entranceMarkerBox().minX, 1e-6);
        assertEquals(10.12D, r3.entranceMarkerBox().maxX, 1e-6);

        // Player-facing base EAST + 90° -> SOUTH (swaps back to 7x5x11)
        PreviewBoundsCalculator.PreviewBox eastBase = PreviewBoundsCalculator.calculate(
                anchor, width, height, length, Direction.EAST, 1);
        assertEquals(Direction.SOUTH, eastBase.effectiveFacing());
        assertEquals(new AABB(10, 64, 20, 17, 69, 31), eastBase.footprintBox());
    }

    @Test
    void clientBlueprintCatalogCacheUpdatesAndResolvesSelectedEntryCleanly() {
        ResourceLocation watchpostId = ResourceLocation.fromNamespaceAndPath("charterwright", "watchpost_starter");
        BlueprintBookSelection initialSelection = new BlueprintBookSelection(
                watchpostId, 1, MirrorMode.Z, TerrainPolicy.STRICT_AIR_ONLY);

        SyncBlueprintCatalogPayload synced = SyncBlueprintCatalogPayload.fromCurrentRegistry(initialSelection);
        SyncBlueprintCatalogPayload payloadWithAi = new SyncBlueprintCatalogPayload(
                synced.entries(), true, initialSelection);

        ClientBlueprintCatalogCache.updateFromPayload(payloadWithAi);

        assertTrue(ClientBlueprintCatalogCache.isAiEnabled());
        assertEquals(initialSelection, ClientBlueprintCatalogCache.getCurrentSelection());
        assertEquals(synced.entries().size(), ClientBlueprintCatalogCache.getEntries().size());

        Optional<BlueprintCatalogEntry> selected = ClientBlueprintCatalogCache.getSelectedEntry();
        assertTrue(selected.isPresent());
        assertEquals(watchpostId, selected.get().id());
        assertFalse(selected.get().materialCounts().isEmpty());

        BlueprintBookSelection rotated = initialSelection.rotateClockwise();
        ClientBlueprintCatalogCache.setCurrentSelection(rotated);
        assertEquals(180, ClientBlueprintCatalogCache.getCurrentSelection().rotationDegrees());

        // Missing ID falls back to first catalog entry cleanly
        ClientBlueprintCatalogCache.setCurrentSelection(
                rotated.withSelectedBlueprint(ResourceLocation.fromNamespaceAndPath("charterwright", "does_not_exist")));
        assertTrue(ClientBlueprintCatalogCache.getSelectedEntry().isPresent());

        // Clearing resets entries, aiEnabled, and selection
        ClientBlueprintCatalogCache.clear();
        assertEquals(List.of(), ClientBlueprintCatalogCache.getEntries());
        assertFalse(ClientBlueprintCatalogCache.isAiEnabled());
        assertEquals(BlueprintBookSelection.DEFAULT, ClientBlueprintCatalogCache.getCurrentSelection());
    }
}
