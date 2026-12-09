package com.ariesninja.charterwright.blueprint;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.FoundationMode;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlueprintDefinitionParserTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void parsesLayeredSchemaV1WithPalettePropertiesAnchorAndMarkers() {
        String rawJson = """
                {
                  "schema_version": 1,
                  "display_name": "Timber Gate",
                  "category": "fortification",
                  "default_facing": "east",
                  "terrain_policy": "SURFACE_CLEARING",
                  "foundation_mode": "PERIMETER_ONLY",
                  "anchor": [1, 0, 1],
                  "size": [3, 2, 2],
                  "palette": {
                    "C": { "block": "minecraft:cobblestone" },
                    "S": {
                      "block": "minecraft:oak_stairs",
                      "properties": {
                        "facing": "south",
                        "half": "top"
                      }
                    }
                  },
                  "layers": [
                    [
                      "C.C",
                      ".S."
                    ],
                    [
                      "CCC",
                      "..."
                    ]
                  ],
                  "markers": {
                    "entrance": [[1, 0, 1]],
                    "bell": [0, 1, 0]
                  }
                }
                """;

        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("charterwright", "timber_gate");
        JsonObject obj = JsonParser.parseString(rawJson).getAsJsonObject();
        BlueprintDefinition def = BlueprintDefinition.fromJson(id, obj);

        assertEquals(id, def.id());
        assertEquals("Timber Gate", def.displayName());
        assertEquals("fortification", def.category());
        assertEquals(Direction.EAST, def.defaultFacing());
        assertEquals(TerrainPolicy.SURFACE_CLEARING, def.defaultTerrainPolicy());
        assertEquals(FoundationMode.PERIMETER_ONLY, def.foundationMode());
        assertEquals(new BlockPos(1, 0, 1), def.anchorOffset());
        assertEquals(new Vec3i(3, 2, 2), def.size());
        assertEquals(6, def.blocks().size());

        BlockState stairState = def.blocks().get(new BlockPos(1, 0, 1));
        assertNotNull(stairState);
        assertTrue(stairState.is(Blocks.OAK_STAIRS));
        assertEquals(Direction.SOUTH, stairState.getValue(StairBlock.FACING));
        assertEquals(Half.TOP, stairState.getValue(StairBlock.HALF));

        assertEquals(List.of(new BlockPos(1, 0, 1)), def.markers().get("entrance"));
        assertEquals(List.of(new BlockPos(0, 1, 0)), def.markers().get("bell"));
    }

    @Test
    void parsesExplicitBlockEntriesAndInfersSizeDefaults() {
        String rawJson = """
                {
                  "schema_version": 1,
                  "id": "charterwright:explicit_pillar",
                  "palette": {
                    "B": "minecraft:stone_bricks"
                  },
                  "blocks": [
                    { "pos": [0, 0, 0], "palette": "B" },
                    { "x": 2, "y": 3, "z": 1, "block": "minecraft:oak_log", "properties": { "axis": "x" } },
                    { "pos": [1, 0, 0], "state": "minecraft:torch" }
                  ]
                }
                """;

        BlueprintDefinition def = BlueprintDefinition.fromJson(null, JsonParser.parseString(rawJson).getAsJsonObject());

        assertEquals(ResourceLocation.fromNamespaceAndPath("charterwright", "explicit_pillar"), def.id());
        assertEquals("explicit_pillar", def.displayName());
        assertEquals("general", def.category());
        assertEquals(Direction.NORTH, def.defaultFacing());
        assertEquals(TerrainPolicy.STRICT_AIR_ONLY, def.defaultTerrainPolicy());
        assertEquals(FoundationMode.FULL_FOOTPRINT, def.foundationMode());
        assertEquals(BlockPos.ZERO, def.anchorOffset());
        assertEquals(new Vec3i(3, 4, 2), def.size());
        assertEquals(3, def.blocks().size());
        assertTrue(def.blocks().get(new BlockPos(0, 0, 0)).is(Blocks.STONE_BRICKS));
        assertTrue(def.blocks().get(new BlockPos(1, 0, 0)).is(Blocks.TORCH));
        assertTrue(def.blocks().get(new BlockPos(2, 3, 1)).is(Blocks.OAK_LOG));
    }

    @Test
    void parsesBundledTimberCabinResource() throws Exception {
        String resourcePath = "data/charterwright/charterwright_templates/timber_cabin.json";
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(resourcePath)) {
            assertNotNull(stream, "Bundled template resource should exist on classpath: " + resourcePath);
            JsonObject json = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            BlueprintDefinition def = BlueprintDefinition.fromJson(
                    ResourceLocation.fromNamespaceAndPath("charterwright", "timber_cabin"),
                    json
            );
            assertEquals("Timber Cabin", def.displayName());
            assertEquals(new Vec3i(7, 5, 7), def.size());
            assertEquals(List.of(new BlockPos(3, 1, 0)), def.markers().get("entrance"));
        }
    }

    @Test
    void rejectsMalformedOrUnsupportedSchemaBlueprints() {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("charterwright", "bad");

        assertThrows(JsonParseException.class, () -> BlueprintDefinition.fromJson(id,
                JsonParser.parseString("""
                        {"schema_version": 2, "blocks": [{"pos":[0,0,0], "state":"minecraft:stone"}]}
                        """).getAsJsonObject()));

        assertThrows(JsonParseException.class, () -> BlueprintDefinition.fromJson(id,
                JsonParser.parseString("""
                        {"blocks": [{"pos":[0,0,0], "state":"minecraft:stone"}]}
                        """).getAsJsonObject()));

        assertThrows(JsonParseException.class, () -> BlueprintDefinition.fromJson(id,
                JsonParser.parseString("""
                        {"schema_version": 1, "blocks": [{"pos":[0,0,0], "state":"minecraft:does_not_exist"}]}
                        """).getAsJsonObject()));

        assertThrows(JsonParseException.class, () -> BlueprintDefinition.fromJson(id,
                JsonParser.parseString("""
                        {"schema_version": 1, "blocks": [{"pos":[0,0,0], "block":"minecraft:oak_stairs", "properties":{"facing":"up"}}]}
                        """).getAsJsonObject()));

        assertThrows(JsonParseException.class, () -> BlueprintDefinition.fromJson(id,
                JsonParser.parseString("""
                        {"schema_version": 1, "palette": {"C": "minecraft:cobblestone"}, "layers": [["Z"]]}
                        """).getAsJsonObject()));

        assertThrows(JsonParseException.class, () -> BlueprintDefinition.fromJson(id,
                JsonParser.parseString("""
                        {"schema_version": 1, "default_facing": "up", "blocks": [{"pos":[0,0,0], "state":"minecraft:stone"}]}
                        """).getAsJsonObject()));

        assertThrows(JsonParseException.class, () -> BlueprintDefinition.fromJson(id,
                JsonParser.parseString("""
                        {"schema_version": 1, "terrain_policy": "INVALID", "blocks": [{"pos":[0,0,0], "state":"minecraft:stone"}]}
                        """).getAsJsonObject()));
    }
}
