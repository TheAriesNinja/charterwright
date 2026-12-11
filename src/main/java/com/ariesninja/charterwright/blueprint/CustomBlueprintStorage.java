package com.ariesninja.charterwright.blueprint;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.TemplateRegistry;
import net.minecraft.resources.ResourceLocation;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Disk persistence manager storing player-scanned custom blueprints as Schema v1 JSON
 * files under {@code config/charterwright/blueprints/} and auto-registering them in {@link TemplateRegistry}.
 */
public final class CustomBlueprintStorage {

    public static final Path DEFAULT_DIRECTORY = Path.of("config", "charterwright", "blueprints");

    private CustomBlueprintStorage() {
    }

    public static Path saveAndRegister(BlueprintDefinition blueprint) throws IOException {
        return saveAndRegister(blueprint, DEFAULT_DIRECTORY);
    }

    public static Path saveAndRegister(BlueprintDefinition blueprint, Path directory) throws IOException {
        Objects.requireNonNull(blueprint, "blueprint");
        Objects.requireNonNull(directory, "directory");
        String fileSlug = BlueprintShareCodec.sanitizeBlueprintPathName(blueprint.id().getPath());
        Path targetFile = directory.resolve(fileSlug + ".json");
        BlueprintShareCodec.exportToFile(blueprint, targetFile);
        TemplateRegistry.registerRuntime(blueprint);
        return targetFile;
    }

    public static int loadAllFromDefaultDirectory() {
        return loadAllFromDirectory(DEFAULT_DIRECTORY);
    }

    public static int loadAllFromDirectory(Path directory) {
        if (directory == null || !Files.isDirectory(directory)) {
            return 0;
        }
        int loaded = 0;
        try (Stream<Path> files = Files.list(directory)) {
            List<Path> sorted = files
                    .filter(p -> Files.isRegularFile(p) && p.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".json"))
                    .sorted()
                    .toList();
            for (Path jsonFile : sorted) {
                try {
                    String fileName = jsonFile.getFileName().toString();
                    String baseName = fileName.substring(0, fileName.length() - 5);
                    ResourceLocation id = ResourceLocation.fromNamespaceAndPath(
                            Charterwright.MODID,
                            BlueprintShareCodec.sanitizeBlueprintPathName(baseName)
                    );
                    BlueprintDefinition def = BlueprintShareCodec.importFromFile(id, jsonFile);
                    TemplateRegistry.registerRuntime(def);
                    loaded++;
                } catch (Exception ex) {
                    Charterwright.LOGGER.warn("Skipping invalid custom blueprint '{}': {}", jsonFile, ex.getMessage());
                }
            }
        } catch (IOException ex) {
            Charterwright.LOGGER.warn("Failed reading custom blueprints from '{}': {}", directory, ex.getMessage());
        }
        return loaded;
    }
}
