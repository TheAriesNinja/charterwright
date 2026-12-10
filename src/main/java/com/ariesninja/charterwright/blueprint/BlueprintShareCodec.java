package com.ariesninja.charterwright.blueprint;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Exports and imports {@link BlueprintDefinition} instances as Schema v1 JSON documents
 * or compact URL-safe GZIP+Base64 share codes ({@code CW1:...}).
 */
public final class BlueprintShareCodec {

    public static final String SHARE_PREFIX = "CW1:";
    public static final int MAX_SHARE_CODE_LENGTH = 32768;
    public static final int MAX_DECOMPRESSED_BYTES = 512 * 1024;

    private static final Gson PRETTY_GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Gson COMPACT_GSON = new GsonBuilder().disableHtmlEscaping().create();

    private BlueprintShareCodec() {}

    public static JsonObject toJsonObject(BlueprintDefinition blueprint) {
        Objects.requireNonNull(blueprint, "blueprint");

        JsonObject root = new JsonObject();
        root.addProperty("schema_version", BlueprintDefinition.SCHEMA_VERSION);
        root.addProperty("id", blueprint.id().toString());
        root.addProperty("display_name", blueprint.displayName());
        root.addProperty("category", blueprint.category());
        root.addProperty("default_facing", blueprint.defaultFacing().getSerializedName());
        root.addProperty("terrain_policy", blueprint.defaultTerrainPolicy().name());
        root.addProperty("foundation_mode", blueprint.foundationMode().name());
        root.add("anchor", posArray(blueprint.anchorOffset()));

        JsonArray sizeArr = new JsonArray();
        sizeArr.add(blueprint.size().getX());
        sizeArr.add(blueprint.size().getY());
        sizeArr.add(blueprint.size().getZ());
        root.add("size", sizeArr);

        Map<BlockState, String> stateToKey = new LinkedHashMap<>();
        JsonObject paletteObj = new JsonObject();
        int nextKey = 0;
        for (BlockState state : blueprint.blocks().values()) {
            if (!stateToKey.containsKey(state)) {
                String key = "p" + nextKey++;
                stateToKey.put(state, key);
                paletteObj.addProperty(key, BlockStateParser.serialize(state));
            }
        }
        root.add("palette", paletteObj);

        JsonArray blocksArr = new JsonArray();
        for (Map.Entry<BlockPos, BlockState> entry : blueprint.blocks().entrySet()) {
            JsonObject bObj = new JsonObject();
            bObj.add("pos", posArray(entry.getKey()));
            bObj.addProperty("palette", stateToKey.get(entry.getValue()));
            blocksArr.add(bObj);
        }
        root.add("blocks", blocksArr);

        if (!blueprint.markers().isEmpty()) {
            JsonObject markersObj = new JsonObject();
            for (Map.Entry<String, List<BlockPos>> marker : blueprint.markers().entrySet()) {
                JsonArray positions = new JsonArray();
                for (BlockPos pos : marker.getValue()) {
                    positions.add(posArray(pos));
                }
                markersObj.add(marker.getKey(), positions);
            }
            root.add("markers", markersObj);
        }

        return root;
    }

    public static String exportToJson(BlueprintDefinition blueprint) {
        return PRETTY_GSON.toJson(toJsonObject(blueprint)) + "\n";
    }

    public static BlueprintDefinition importFromJson(ResourceLocation targetId, String jsonText) {
        return importFromJson(targetId, jsonText, BuiltInRegistries.BLOCK.asLookup());
    }

    public static BlueprintDefinition importFromJson(
            ResourceLocation targetId,
            String jsonText,
            HolderLookup<Block> blockLookup
    ) {
        Objects.requireNonNull(targetId, "targetId");
        Objects.requireNonNull(jsonText, "jsonText");
        Objects.requireNonNull(blockLookup, "blockLookup");
        JsonElement el = JsonParser.parseString(jsonText);
        if (el == null || !el.isJsonObject()) {
            throw new JsonParseException("Blueprint JSON root must be a JSON object");
        }
        return BlueprintDefinition.fromJson(targetId, el.getAsJsonObject(), blockLookup);
    }

    public static String encodeShareCode(BlueprintDefinition blueprint) {
        Objects.requireNonNull(blueprint, "blueprint");
        String compactJson = COMPACT_GSON.toJson(toJsonObject(blueprint));
        byte[] rawBytes = compactJson.getBytes(StandardCharsets.UTF_8);
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            try (GZIPOutputStream gzip = new GZIPOutputStream(baos)) {
                gzip.write(rawBytes);
            }
            return SHARE_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(baos.toByteArray());
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to encode blueprint share code", ex);
        }
    }

    public static BlueprintDefinition decodeShareCode(ResourceLocation targetId, String shareCode) {
        return decodeShareCode(targetId, shareCode, BuiltInRegistries.BLOCK.asLookup());
    }

    public static BlueprintDefinition decodeShareCode(
            ResourceLocation targetId,
            String shareCode,
            HolderLookup<Block> blockLookup
    ) {
        Objects.requireNonNull(targetId, "targetId");
        Objects.requireNonNull(blockLookup, "blockLookup");
        if (shareCode == null || shareCode.isBlank()) {
            throw new IllegalArgumentException("Share code must not be blank");
        }
        String trimmed = shareCode.trim();
        if (trimmed.length() > MAX_SHARE_CODE_LENGTH) {
            throw new IllegalArgumentException("Share code exceeds maximum length (" + MAX_SHARE_CODE_LENGTH + ")");
        }
        if (trimmed.startsWith("{")) {
            return importFromJson(targetId, trimmed, blockLookup);
        }
        if (!trimmed.startsWith(SHARE_PREFIX)) {
            throw new IllegalArgumentException("Share code must start with '" + SHARE_PREFIX + "' or valid JSON");
        }

        String payload = trimmed.substring(SHARE_PREFIX.length());
        byte[] compressed;
        try {
            compressed = Base64.getUrlDecoder().decode(payload);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid Base64 share code payload", ex);
        }

        byte[] decompressed = gunzipBounded(compressed);
        String jsonText = new String(decompressed, StandardCharsets.UTF_8);
        return importFromJson(targetId, jsonText, blockLookup);
    }

    public static Path exportToFile(BlueprintDefinition blueprint, Path targetFile) throws IOException {
        Objects.requireNonNull(blueprint, "blueprint");
        Objects.requireNonNull(targetFile, "targetFile");
        if (targetFile.getParent() != null) {
            Files.createDirectories(targetFile.getParent());
        }
        Files.writeString(targetFile, exportToJson(blueprint), StandardCharsets.UTF_8);
        return targetFile;
    }

    public static BlueprintDefinition importFromFile(ResourceLocation targetId, Path sourceFile) throws IOException {
        Objects.requireNonNull(sourceFile, "sourceFile");
        String content = Files.readString(sourceFile, StandardCharsets.UTF_8);
        return importFromJson(targetId, content);
    }

    public static String sanitizeBlueprintPathName(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            return "imported_blueprint";
        }
        String cleaned = rawName.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9_]+", "_")
                .replaceAll("^_+|_+$", "");
        if (cleaned.isEmpty()) {
            return "imported_blueprint";
        }
        return cleaned.length() > 48 ? cleaned.substring(0, 48) : cleaned;
    }

    private static byte[] gunzipBounded(byte[] compressed) {
        try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(compressed));
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int total = 0;
            int read;
            while ((read = gzip.read(buf)) != -1) {
                total += read;
                if (total > MAX_DECOMPRESSED_BYTES) {
                    throw new IllegalArgumentException(
                            "Decompressed blueprint exceeds limit of " + MAX_DECOMPRESSED_BYTES + " bytes");
                }
                out.write(buf, 0, read);
            }
            return out.toByteArray();
        } catch (IOException ex) {
            throw new IllegalArgumentException("Corrupt GZIP share code payload: " + ex.getMessage(), ex);
        }
    }

    private static JsonArray posArray(BlockPos pos) {
        JsonArray arr = new JsonArray();
        arr.add(pos.getX());
        arr.add(pos.getY());
        arr.add(pos.getZ());
        return arr;
    }
}
