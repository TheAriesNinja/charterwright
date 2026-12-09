package com.ariesninja.charterwright.blueprint;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlueprintReloadListenerTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void reloadSkipsMalformedEntriesPreservesFallbacksAndUpdatesAtomically() {
        TemplateRegistry.registerDefaults();
        BlueprintReloadListener listener = new BlueprintReloadListener(BuiltInRegistries.BLOCK.asLookup());

        ResourceLocation validId = ResourceLocation.fromNamespaceAndPath("charterwright", "test_cottage");
        ResourceLocation badVersionId = ResourceLocation.fromNamespaceAndPath("charterwright", "bad_version");
        ResourceLocation badBlockId = ResourceLocation.fromNamespaceAndPath("charterwright", "bad_block");
        ResourceLocation notObjectId = ResourceLocation.fromNamespaceAndPath("charterwright", "not_object");
        ResourceLocation fallbackId = ResourceLocation.fromNamespaceAndPath("charterwright", "watchpost_starter");

        Map<ResourceLocation, JsonElement> firstReload = new LinkedHashMap<>();
        firstReload.put(validId, JsonParser.parseString("""
                {
                  "schema_version": 1,
                  "display_name": "Test Cottage",
                  "blocks": [
                    { "pos": [0, 0, 0], "state": "minecraft:oak_planks" }
                  ]
                }
                """));
        firstReload.put(badVersionId, JsonParser.parseString("""
                {
                  "schema_version": 99,
                  "blocks": [
                    { "pos": [0, 0, 0], "state": "minecraft:stone" }
                  ]
                }
                """));
        firstReload.put(badBlockId, JsonParser.parseString("""
                {
                  "schema_version": 1,
                  "blocks": [
                    { "pos": [0, 0, 0], "state": "minecraft:nonexistent_block" }
                  ]
                }
                """));
        firstReload.put(notObjectId, new JsonPrimitive("not_an_object"));

        int loadedCount = listener.loadFromJsonMap(firstReload);
        assertEquals(1, loadedCount);
        assertTrue(TemplateRegistry.get(validId).isPresent());
        assertFalse(TemplateRegistry.get(badVersionId).isPresent());
        assertFalse(TemplateRegistry.get(badBlockId).isPresent());
        assertFalse(TemplateRegistry.get(notObjectId).isPresent());
        assertTrue(TemplateRegistry.get(fallbackId).isPresent(), "Built-in fallback must remain available");

        // Second reload replaces previous data-pack entries and overrides fallback cleanly
        ResourceLocation secondValidId = ResourceLocation.fromNamespaceAndPath("charterwright", "granary");
        Map<ResourceLocation, JsonElement> secondReload = new LinkedHashMap<>();
        secondReload.put(secondValidId, JsonParser.parseString("""
                {
                  "schema_version": 1,
                  "display_name": "Granary",
                  "blocks": [
                    { "pos": [0, 0, 0], "state": "minecraft:hay_block" }
                  ]
                }
                """));
        secondReload.put(fallbackId, JsonParser.parseString("""
                {
                  "schema_version": 1,
                  "display_name": "Overridden Watchpost",
                  "blocks": [
                    { "pos": [0, 0, 0], "state": "minecraft:stone_bricks" }
                  ]
                }
                """));

        assertEquals(2, listener.loadFromJsonMap(secondReload));
        assertFalse(TemplateRegistry.get(validId).isPresent(), "Stale data blueprint should be removed on reload");
        assertTrue(TemplateRegistry.get(secondValidId).isPresent());
        assertEquals("Overridden Watchpost", TemplateRegistry.get(fallbackId).map(BlueprintDefinition::displayName).orElseThrow());

        // Third reload with empty data pack restores built-in fallback
        assertEquals(0, listener.loadFromJsonMap(Map.of()));
        assertEquals("Starter Watchpost", TemplateRegistry.get(fallbackId).map(BlueprintDefinition::displayName).orElseThrow());
    }
}
