package com.ariesninja.charterwright;

import com.ariesninja.charterwright.client.BuilderNpcRenderer;
import com.ariesninja.charterwright.client.SettlerNpcRenderer;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies Milestone 7-2 custom PNG textures, model/renderer references,
 * generated neoforge.mods.toml metadata, and README.md documentation.
 */
class Milestone7AssetMetadataTest {

    @Test
    void customPngTexturesExistAndHaveExpectedRgbaDimensions() throws Exception {
        assertPngDimensions("assets/charterwright/textures/block/charter_stone.png", 16, 16, false);
        assertPngDimensions("assets/charterwright/textures/block/construction_controller.png", 16, 16, false);
        assertPngDimensions("assets/charterwright/textures/block/city_planner.png", 16, 16, false);
        assertPngDimensions("assets/charterwright/textures/item/blueprint_book.png", 16, 16, true);
        assertPngDimensions("assets/charterwright/textures/entity/builder_npc.png", 64, 64, true);
        assertPngDimensions("assets/charterwright/textures/entity/settler_npc.png", 64, 64, true);
        assertPngDimensions("assets/charterwright/textures/entity/guard_npc.png", 64, 64, true);
    }

    @Test
    void blockAndItemModelsAndRendererPointToCustomCharterwrightTextures() throws Exception {
        try (InputStream stream = getClass().getClassLoader()
                .getResourceAsStream("assets/charterwright/models/block/charter_stone.json")) {
            assertNotNull(stream, "Missing charter_stone block model");
            JsonObject json = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            assertEquals("minecraft:block/cube_all", json.get("parent").getAsString());
            assertEquals("charterwright:block/charter_stone",
                    json.getAsJsonObject("textures").get("all").getAsString());
        }

        try (InputStream stream = getClass().getClassLoader()
                .getResourceAsStream("assets/charterwright/models/block/construction_controller.json")) {
            assertNotNull(stream, "Missing construction_controller block model");
            JsonObject json = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            assertEquals("minecraft:block/cube_all", json.get("parent").getAsString());
            assertEquals("charterwright:block/construction_controller",
                    json.getAsJsonObject("textures").get("all").getAsString());
        }

        try (InputStream stream = getClass().getClassLoader()
                .getResourceAsStream("assets/charterwright/models/block/city_planner.json")) {
            assertNotNull(stream, "Missing city_planner block model");
            JsonObject json = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            assertEquals("minecraft:block/cube_all", json.get("parent").getAsString());
            assertEquals("charterwright:block/city_planner",
                    json.getAsJsonObject("textures").get("all").getAsString());
        }

        try (InputStream stream = getClass().getClassLoader()
                .getResourceAsStream("assets/charterwright/models/item/blueprint_book.json")) {
            assertNotNull(stream, "Missing blueprint_book item model");
            JsonObject json = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            assertEquals("minecraft:item/generated", json.get("parent").getAsString());
            assertEquals("charterwright:item/blueprint_book",
                    json.getAsJsonObject("textures").get("layer0").getAsString());
        }

        assertEquals(
                ResourceLocation.fromNamespaceAndPath("charterwright", "textures/entity/builder_npc.png"),
                BuilderNpcRenderer.TEXTURE
        );
        assertEquals(
                ResourceLocation.fromNamespaceAndPath("charterwright", "textures/entity/settler_npc.png"),
                SettlerNpcRenderer.SETTLER_TEXTURE
        );
        assertEquals(
                ResourceLocation.fromNamespaceAndPath("charterwright", "textures/entity/guard_npc.png"),
                SettlerNpcRenderer.GUARD_TEXTURE
        );
    }

    @Test
    void generatedModsTomlMetadataMatchesCharterwrightReleaseSpec() throws Exception {
        try (InputStream stream = getClass().getClassLoader()
                .getResourceAsStream("META-INF/neoforge.mods.toml")) {
            assertNotNull(stream, "Missing generated META-INF/neoforge.mods.toml");
            String toml = new String(stream.readAllBytes(), StandardCharsets.UTF_8);

            assertTrue(toml.contains("modId=\"charterwright\""), "Expected modId=charterwright");
            assertTrue(toml.contains("version=\"1.5.0\""), "Expected version=1.5.0");
            assertTrue(toml.contains("displayName=\"Charterwright\""), "Expected displayName=Charterwright");
            assertTrue(toml.contains("authors=\"TheAriesNinja\""), "Expected authors=TheAriesNinja");
            assertTrue(toml.contains("https://github.com/TheAriesNinja/charterwright"),
                    "Expected GitHub repository URL");
            assertTrue(toml.contains("modId=\"neoforge\""), "Expected NeoForge dependency");
            assertTrue(toml.contains("versionRange=\"[21.1,)\""), "Expected NeoForge 21.1+ versionRange");
            assertTrue(toml.contains("modId=\"minecraft\""), "Expected Minecraft dependency");
            assertTrue(toml.contains("versionRange=\"[1.21.1]\""), "Expected Minecraft 1.21.1 versionRange");
            assertFalse(toml.contains("${mod_"), "Generated mods.toml must not contain unexpanded placeholders");
        }
    }

    @Test
    void readmeDocumentsAllCoreSubsystemsAndCommands() throws Exception {
        Path readmePath = findRepoReadme();
        assertNotNull(readmePath, "Expected README.md at repository root");
        String readme = Files.readString(readmePath, StandardCharsets.UTF_8);

        assertTrue(readme.contains("Charterwright"));
        assertTrue(readme.contains("OUTPOST") && readme.contains("HAMLET")
                && readme.contains("VILLAGE") && readme.contains("TOWN"));
        assertTrue(readme.contains("ConstructionController"));
        assertTrue(readme.contains("ConstructionSavedData"));
        assertTrue(readme.contains("BuilderNpcEntity"));
        assertTrue(readme.contains("BlueprintBook"));
        assertTrue(readme.contains("/charterwright build"));
        assertTrue(readme.contains("schema_version"));
        assertTrue(readme.contains("OPENAI_COMPATIBLE"));
    }

    private static Path findRepoReadme() {
        Path current = Path.of("").toAbsolutePath().normalize();
        for (int i = 0; i < 6 && current != null; i++) {
            Path candidate = current.resolve("README.md");
            if (Files.isRegularFile(candidate) && Files.isRegularFile(current.resolve("build.gradle"))) {
                return candidate;
            }
            current = current.getParent();
        }
        return null;
    }

    private void assertPngDimensions(String classpathResource, int expectedWidth, int expectedHeight,
                                     boolean expectTransparentCorner) throws Exception {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(classpathResource)) {
            assertNotNull(stream, "Missing texture resource: " + classpathResource);
            BufferedImage image = ImageIO.read(stream);
            assertNotNull(image, "ImageIO could not decode PNG: " + classpathResource);
            assertEquals(expectedWidth, image.getWidth(), "Unexpected width for " + classpathResource);
            assertEquals(expectedHeight, image.getHeight(), "Unexpected height for " + classpathResource);
            assertTrue(image.getColorModel().hasAlpha(), "Expected RGBA alpha channel for " + classpathResource);
            if (expectTransparentCorner) {
                int alpha = (image.getRGB(0, 0) >>> 24) & 0xFF;
                assertEquals(0, alpha, "Expected transparent corner pixel at (0,0) in " + classpathResource);
            }
        }
    }
}
