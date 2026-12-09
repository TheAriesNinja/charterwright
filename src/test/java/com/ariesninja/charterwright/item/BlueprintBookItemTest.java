package com.ariesninja.charterwright.item;

import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.blueprint.MirrorMode;
import com.ariesninja.charterwright.registry.CWItems;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BlueprintBookItemTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void selectionNbtRoundTripRotationMirrorAndPolicyCycling() {
        BlueprintBookSelection defaults = BlueprintBookSelection.DEFAULT;
        assertEquals(ResourceLocation.fromNamespaceAndPath("charterwright", "watchpost_starter"),
                defaults.selectedBlueprintId());
        assertEquals(0, defaults.rotationSteps());
        assertEquals(0, defaults.rotationDegrees());
        assertEquals(Rotation.NONE, defaults.toVanillaRotation());
        assertEquals(MirrorMode.NONE, defaults.mirrorMode());
        assertEquals(TerrainPolicy.SURFACE_CLEARING, defaults.terrainPolicy());

        // Rotation cycling wraps cleanly across 0/90/180/270
        BlueprintBookSelection r1 = defaults.rotateClockwise();
        BlueprintBookSelection r2 = r1.rotateClockwise();
        BlueprintBookSelection r3 = r2.rotateClockwise();
        BlueprintBookSelection r4 = r3.rotateClockwise();
        assertEquals(90, r1.rotationDegrees());
        assertEquals(Rotation.CLOCKWISE_90, r1.toVanillaRotation());
        assertEquals(180, r2.rotationDegrees());
        assertEquals(Rotation.CLOCKWISE_180, r2.toVanillaRotation());
        assertEquals(270, r3.rotationDegrees());
        assertEquals(Rotation.COUNTERCLOCKWISE_90, r3.toVanillaRotation());
        assertEquals(0, r4.rotationDegrees());

        // Mirror cycling NONE -> X -> Z -> NONE and vanilla mirror conversion
        BlueprintBookSelection mx = defaults.cycleMirror();
        BlueprintBookSelection mz = mx.cycleMirror();
        BlueprintBookSelection mn = mz.cycleMirror();
        assertEquals(MirrorMode.X, mx.mirrorMode());
        assertEquals(Mirror.FRONT_BACK, mx.mirrorMode().toVanillaMirror());
        assertEquals(MirrorMode.Z, mz.mirrorMode());
        assertEquals(Mirror.LEFT_RIGHT, mz.mirrorMode().toVanillaMirror());
        assertEquals(MirrorMode.NONE, mn.mirrorMode());

        // Terrain policy cycling & blueprint switch
        BlueprintBookSelection custom = mx
                .withSelectedBlueprint(ResourceLocation.fromNamespaceAndPath("charterwright", "timber_cabin"))
                .rotateClockwise()
                .cycleTerrainPolicy();
        assertEquals(TerrainPolicy.TERRAIN_REPLACEMENT, custom.terrainPolicy());

        CompoundTag tag = custom.toTag();
        BlueprintBookSelection restored = BlueprintBookSelection.fromTag(tag);
        assertEquals(custom, restored);

        // Missing/empty tag safely yields defaults
        assertEquals(BlueprintBookSelection.DEFAULT, BlueprintBookSelection.fromTag(new CompoundTag()));
    }

    @Test
    void customDataReadWriteAndTooltipFormattingAreAccurate() {
        ItemStack stack = new ItemStack(Items.BOOK);
        assertEquals(BlueprintBookSelection.DEFAULT, BlueprintBookItem.getSelection(stack));

        BlueprintBookSelection custom = new BlueprintBookSelection(
                ResourceLocation.fromNamespaceAndPath("charterwright", "charter_hall"),
                3,
                MirrorMode.Z,
                TerrainPolicy.STRICT_AIR_ONLY
        );
        BlueprintBookItem.setSelection(stack, custom);

        BlueprintBookSelection readBack = BlueprintBookItem.getSelection(stack);
        assertEquals(custom, readBack);

        List<Component> tooltip = BlueprintBookItem.formatTooltipLines(readBack);
        assertEquals(3, tooltip.size());
        assertTrue(tooltip.get(0).getString().contains("charterwright:charter_hall"));
        assertTrue(tooltip.get(1).getString().contains("270°"));
        assertTrue(tooltip.get(1).getString().contains("Z"));
        assertTrue(tooltip.get(2).getString().contains("STRICT_AIR_ONLY"));
    }

    @Test
    void registryIdAndItemModelAndLangAssetsExist() throws Exception {
        assertEquals(
                ResourceLocation.fromNamespaceAndPath("charterwright", "blueprint_book"),
                CWItems.BLUEPRINT_BOOK.getId()
        );

        try (InputStream modelStream = getClass().getClassLoader()
                .getResourceAsStream("assets/charterwright/models/item/blueprint_book.json")) {
            assertNotNull(modelStream, "Missing blueprint_book item model JSON");
            JsonObject model = JsonParser.parseReader(new InputStreamReader(modelStream, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            assertEquals("minecraft:item/generated", model.get("parent").getAsString());
            assertEquals("charterwright:item/blueprint_book", model.getAsJsonObject("textures").get("layer0").getAsString());
        }

        try (InputStream langStream = getClass().getClassLoader()
                .getResourceAsStream("assets/charterwright/lang/en_us.json")) {
            assertNotNull(langStream);
            JsonObject lang = JsonParser.parseReader(new InputStreamReader(langStream, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            assertTrue(lang.has("item.charterwright.blueprint_book"));
        }
    }
}
