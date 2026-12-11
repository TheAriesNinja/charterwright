package com.ariesninja.charterwright.blueprint;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.block.Block;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Server resource reload listener scanning {@code data/<namespace>/charterwright_templates/*.json}
 * and atomically refreshing {@link TemplateRegistry}.
 */
public class BlueprintReloadListener extends SimpleJsonResourceReloadListener {

    public static final String DIRECTORY = "charterwright_templates";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final HolderLookup<Block> blockLookup;

    public BlueprintReloadListener() {
        this(BuiltInRegistries.BLOCK.asLookup());
    }

    public BlueprintReloadListener(HolderLookup<Block> blockLookup) {
        super(GSON, DIRECTORY);
        this.blockLookup = Objects.requireNonNull(blockLookup, "blockLookup");
    }

    @Override
    protected void apply(
            Map<ResourceLocation, JsonElement> objects,
            ResourceManager resourceManager,
            ProfilerFiller profiler
    ) {
        loadFromJsonMap(objects);
        CustomBlueprintStorage.loadAllFromDefaultDirectory();
    }

    /**
     * Parses a map of JSON blueprint definitions and atomically updates {@link TemplateRegistry}.
     * Malformed entries are logged with their resource ID and reason and skipped without crashing.
     *
     * @return the number of valid blueprints parsed from the input map
     */
    public int loadFromJsonMap(Map<ResourceLocation, JsonElement> objects) {
        Objects.requireNonNull(objects, "objects");

        Map<ResourceLocation, BlueprintDefinition> parsed = new LinkedHashMap<>();
        for (Map.Entry<ResourceLocation, JsonElement> entry : objects.entrySet()) {
            ResourceLocation fileId = entry.getKey();
            JsonElement element = entry.getValue();

            try {
                if (element == null || !element.isJsonObject()) {
                    throw new IllegalArgumentException("Root JSON element must be an object");
                }
                BlueprintDefinition blueprint = BlueprintDefinition.fromJson(
                        fileId,
                        element.getAsJsonObject(),
                        blockLookup
                );
                parsed.put(fileId, blueprint);
            } catch (Exception ex) {
                Charterwright.LOGGER.warn("Failed to load blueprint '{}': {}", fileId, ex.getMessage());
            }
        }

        TemplateRegistry.replaceLoadedBlueprints(parsed);
        Charterwright.LOGGER.info(
                "Loaded {} data blueprint(s); {} total blueprint(s) active in TemplateRegistry.",
                parsed.size(),
                TemplateRegistry.all().size()
        );
        return parsed.size();
    }
}
