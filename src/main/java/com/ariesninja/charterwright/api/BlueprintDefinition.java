package com.ariesninja.charterwright.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonPrimitive;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable representation of a Charterwright architectural blueprint (Schema v1).
 */
public record BlueprintDefinition(
        ResourceLocation id,
        String displayName,
        String category,
        Vec3i size,
        BlockPos anchorOffset,
        Direction defaultFacing,
        TerrainPolicy defaultTerrainPolicy,
        FoundationMode foundationMode,
        Map<BlockPos, BlockState> blocks,
        Map<String, List<BlockPos>> markers
) {
    public static final int SCHEMA_VERSION = 1;

    public BlueprintDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(size, "size");
        Objects.requireNonNull(anchorOffset, "anchorOffset");
        Objects.requireNonNull(defaultFacing, "defaultFacing");
        Objects.requireNonNull(defaultTerrainPolicy, "defaultTerrainPolicy");
        Objects.requireNonNull(foundationMode, "foundationMode");
        Objects.requireNonNull(blocks, "blocks");
        Objects.requireNonNull(markers, "markers");

        if (size.getX() < 1 || size.getY() < 1 || size.getZ() < 1) {
            throw new IllegalArgumentException("Blueprint size dimensions must all be >= 1, got " + size);
        }
        if (defaultFacing.getAxis() == Direction.Axis.Y) {
            throw new IllegalArgumentException("Blueprint defaultFacing must be horizontal, got " + defaultFacing);
        }

        size = new Vec3i(size.getX(), size.getY(), size.getZ());
        anchorOffset = anchorOffset.immutable();

        Map<BlockPos, BlockState> blocksCopy = new LinkedHashMap<>(blocks.size());
        for (Map.Entry<BlockPos, BlockState> entry : blocks.entrySet()) {
            BlockPos pos = Objects.requireNonNull(entry.getKey(), "block position").immutable();
            BlockState state = Objects.requireNonNull(entry.getValue(), "block state");
            blocksCopy.put(pos, state);
        }
        blocks = Collections.unmodifiableMap(blocksCopy);

        Map<String, List<BlockPos>> markersCopy = new LinkedHashMap<>(markers.size());
        for (Map.Entry<String, List<BlockPos>> entry : markers.entrySet()) {
            String key = Objects.requireNonNull(entry.getKey(), "marker name");
            List<BlockPos> rawList = Objects.requireNonNull(entry.getValue(), "marker positions");
            List<BlockPos> immutableList = rawList.stream()
                    .map(pos -> Objects.requireNonNull(pos, "marker position").immutable())
                    .toList();
            markersCopy.put(key, immutableList);
        }
        markers = Collections.unmodifiableMap(markersCopy);
    }

    /**
     * Parses a Schema v1 blueprint JSON object using {@link BuiltInRegistries#BLOCK}.
     */
    public static BlueprintDefinition fromJson(@Nullable ResourceLocation id, JsonObject json) {
        return fromJson(id, json, BuiltInRegistries.BLOCK.asLookup());
    }

    /**
     * Parses a Schema v1 blueprint JSON object using the supplied block lookup.
     */
    public static BlueprintDefinition fromJson(
            @Nullable ResourceLocation id,
            JsonObject json,
            HolderLookup<Block> blockLookup
    ) {
        if (json == null) {
            throw new JsonParseException("Blueprint JSON object must not be null");
        }
        if (blockLookup == null) {
            throw new JsonParseException("Block lookup must not be null");
        }

        int schemaVersion = requireSchemaVersion(json);
        if (schemaVersion != SCHEMA_VERSION) {
            throw new JsonParseException("Unsupported blueprint schema_version: " + schemaVersion
                    + " (expected " + SCHEMA_VERSION + ")");
        }

        ResourceLocation resolvedId = resolveId(id, json);
        String displayName = GsonHelper.getAsString(json, "display_name", resolvedId.getPath());
        String category = GsonHelper.getAsString(json, "category", "general");
        Direction defaultFacing = parseHorizontalDirection(GsonHelper.getAsString(json, "default_facing", "north"));
        TerrainPolicy terrainPolicy = parseTerrainPolicy(GsonHelper.getAsString(json, "terrain_policy", TerrainPolicy.STRICT_AIR_ONLY.name()));
        FoundationMode foundationMode = parseFoundationMode(GsonHelper.getAsString(json, "foundation_mode", FoundationMode.FULL_FOOTPRINT.name()));
        BlockPos anchorOffset = parseAnchor(json);

        Map<String, BlockState> palette = parsePalette(json, blockLookup);
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();

        boolean hasLayers = json.has("layers");
        boolean hasBlocks = json.has("blocks");
        if (!hasLayers && !hasBlocks) {
            throw new JsonParseException("Blueprint must define at least one of 'layers' or 'blocks'");
        }

        if (hasLayers) {
            parseLayers(json.get("layers"), palette, blocks);
        }
        if (hasBlocks) {
            parseExplicitBlocks(json.get("blocks"), palette, blockLookup, blocks);
        }
        if (blocks.isEmpty()) {
            throw new JsonParseException("Blueprint defines no blocks");
        }

        Vec3i size = parseOrInferSize(json, blocks);
        Map<String, List<BlockPos>> markers = parseMarkers(json);

        return new BlueprintDefinition(
                resolvedId,
                displayName,
                category,
                size,
                anchorOffset,
                defaultFacing,
                terrainPolicy,
                foundationMode,
                blocks,
                markers
        );
    }

    private static int requireSchemaVersion(JsonObject json) {
        if (!json.has("schema_version")) {
            throw new JsonParseException("Missing required 'schema_version' field");
        }
        JsonElement versionEl = json.get("schema_version");
        if (!versionEl.isJsonPrimitive() || !versionEl.getAsJsonPrimitive().isNumber()) {
            throw new JsonParseException("'schema_version' must be an integer");
        }
        try {
            return versionEl.getAsInt();
        } catch (NumberFormatException ex) {
            throw new JsonParseException("'schema_version' must be an integer", ex);
        }
    }

    private static ResourceLocation resolveId(@Nullable ResourceLocation explicitId, JsonObject json) {
        if (explicitId != null) {
            return explicitId;
        }
        if (!json.has("id")) {
            throw new JsonParseException("Missing required 'id' field");
        }
        String rawId = GsonHelper.getAsString(json, "id");
        try {
            return ResourceLocation.parse(rawId);
        } catch (RuntimeException ex) {
            throw new JsonParseException("Invalid blueprint id '" + rawId + "': " + ex.getMessage(), ex);
        }
    }

    private static Direction parseHorizontalDirection(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new JsonParseException("'default_facing' must not be blank");
        }
        Direction dir = Direction.byName(raw.trim().toLowerCase(Locale.ROOT));
        if (dir == null || dir.getAxis() == Direction.Axis.Y) {
            throw new JsonParseException("Invalid horizontal 'default_facing': '" + raw + "'");
        }
        return dir;
    }

    private static TerrainPolicy parseTerrainPolicy(String raw) {
        try {
            return TerrainPolicy.fromString(raw);
        } catch (IllegalArgumentException ex) {
            throw new JsonParseException(ex.getMessage(), ex);
        }
    }

    private static FoundationMode parseFoundationMode(String raw) {
        try {
            return FoundationMode.fromString(raw);
        } catch (IllegalArgumentException ex) {
            throw new JsonParseException(ex.getMessage(), ex);
        }
    }

    private static BlockPos parseAnchor(JsonObject json) {
        if (json.has("anchor")) {
            return parseBlockPos(json.get("anchor"), "anchor");
        }
        if (json.has("anchor_offset")) {
            return parseBlockPos(json.get("anchor_offset"), "anchor_offset");
        }
        return BlockPos.ZERO;
    }

    private static Map<String, BlockState> parsePalette(JsonObject json, HolderLookup<Block> blockLookup) {
        if (!json.has("palette")) {
            return Map.of();
        }
        JsonElement paletteEl = json.get("palette");
        if (!paletteEl.isJsonObject()) {
            throw new JsonParseException("'palette' must be a JSON object");
        }
        JsonObject paletteObj = paletteEl.getAsJsonObject();
        Map<String, BlockState> palette = new LinkedHashMap<>(paletteObj.size());
        for (Map.Entry<String, JsonElement> entry : paletteObj.entrySet()) {
            String key = entry.getKey();
            if (key.isEmpty()) {
                throw new JsonParseException("Palette key must not be empty");
            }
            palette.put(key, parsePaletteEntry(key, entry.getValue(), blockLookup));
        }
        return palette;
    }

    private static BlockState parsePaletteEntry(String key, JsonElement element, HolderLookup<Block> blockLookup) {
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            return parseBlockStateString(element.getAsString(), "palette['" + key + "']", blockLookup);
        }
        if (element.isJsonObject()) {
            return parseBlockObject(element.getAsJsonObject(), "palette['" + key + "']", blockLookup);
        }
        throw new JsonParseException("Palette entry '" + key + "' must be a blockstate string or object");
    }

    private static BlockState parseBlockObject(JsonObject obj, String context, HolderLookup<Block> blockLookup) {
        if (!obj.has("block")) {
            throw new JsonParseException(context + " is missing required 'block' field");
        }
        String blockId = GsonHelper.getAsString(obj, "block");
        StringBuilder stateSpec = new StringBuilder(blockId);

        if (obj.has("properties")) {
            JsonElement propsEl = obj.get("properties");
            if (!propsEl.isJsonObject()) {
                throw new JsonParseException(context + " 'properties' must be a JSON object");
            }
            JsonObject propsObj = propsEl.getAsJsonObject();
            if (!propsObj.isEmpty()) {
                stateSpec.append('[');
                boolean first = true;
                for (Map.Entry<String, JsonElement> prop : propsObj.entrySet()) {
                    JsonElement valEl = prop.getValue();
                    if (!valEl.isJsonPrimitive()) {
                        throw new JsonParseException(context + " property '" + prop.getKey() + "' must be a primitive");
                    }
                    if (!first) {
                        stateSpec.append(',');
                    }
                    first = false;
                    stateSpec.append(prop.getKey()).append('=').append(valEl.getAsJsonPrimitive().getAsString());
                }
                stateSpec.append(']');
            }
        }

        return parseBlockStateString(stateSpec.toString(), context, blockLookup);
    }

    private static BlockState parseBlockStateString(String spec, String context, HolderLookup<Block> blockLookup) {
        try {
            return BlockStateParser.parseForBlock(blockLookup, spec, false).blockState();
        } catch (CommandSyntaxException ex) {
            throw new JsonParseException("Invalid blockstate in " + context + " ('" + spec + "'): " + ex.getMessage(), ex);
        }
    }

    private static void parseLayers(JsonElement layersEl, Map<String, BlockState> palette, Map<BlockPos, BlockState> outBlocks) {
        if (!layersEl.isJsonArray()) {
            throw new JsonParseException("'layers' must be a JSON array");
        }
        JsonArray layersArr = layersEl.getAsJsonArray();
        for (int i = 0; i < layersArr.size(); i++) {
            JsonElement layerEl = layersArr.get(i);
            int y = i;
            JsonArray rows;
            if (layerEl.isJsonArray()) {
                rows = layerEl.getAsJsonArray();
            } else if (layerEl.isJsonObject()) {
                JsonObject layerObj = layerEl.getAsJsonObject();
                y = GsonHelper.getAsInt(layerObj, "y", i);
                if (layerObj.has("rows")) {
                    rows = GsonHelper.getAsJsonArray(layerObj, "rows");
                } else if (layerObj.has("grid")) {
                    rows = GsonHelper.getAsJsonArray(layerObj, "grid");
                } else {
                    throw new JsonParseException("Layer object at index " + i + " must contain 'rows' or 'grid'");
                }
            } else {
                throw new JsonParseException("Layer at index " + i + " must be a 2D array or layer object");
            }

            for (int z = 0; z < rows.size(); z++) {
                JsonElement rowEl = rows.get(z);
                if (rowEl.isJsonPrimitive() && rowEl.getAsJsonPrimitive().isString()) {
                    String rowStr = rowEl.getAsString();
                    for (int x = 0; x < rowStr.length(); x++) {
                        String symbol = String.valueOf(rowStr.charAt(x));
                        placeLayerSymbol(symbol, x, y, z, palette, outBlocks);
                    }
                } else if (rowEl.isJsonArray()) {
                    JsonArray rowTokens = rowEl.getAsJsonArray();
                    for (int x = 0; x < rowTokens.size(); x++) {
                        JsonElement tokenEl = rowTokens.get(x);
                        if (!tokenEl.isJsonPrimitive() || !tokenEl.getAsJsonPrimitive().isString()) {
                            throw new JsonParseException("Layer token at (" + x + "," + y + "," + z + ") must be a string");
                        }
                        placeLayerSymbol(tokenEl.getAsString(), x, y, z, palette, outBlocks);
                    }
                } else {
                    throw new JsonParseException("Layer row at y=" + y + ", z=" + z + " must be a string or string array");
                }
            }
        }
    }

    private static void placeLayerSymbol(
            String symbol,
            int x,
            int y,
            int z,
            Map<String, BlockState> palette,
            Map<BlockPos, BlockState> outBlocks
    ) {
        BlockState state = palette.get(symbol);
        if (state != null) {
            outBlocks.put(new BlockPos(x, y, z), state);
            return;
        }
        if (symbol.isEmpty() || " ".equals(symbol) || ".".equals(symbol)) {
            return;
        }
        throw new JsonParseException("Unknown palette key '" + symbol + "' at (" + x + "," + y + "," + z + ")");
    }

    private static void parseExplicitBlocks(
            JsonElement blocksEl,
            Map<String, BlockState> palette,
            HolderLookup<Block> blockLookup,
            Map<BlockPos, BlockState> outBlocks
    ) {
        if (!blocksEl.isJsonArray()) {
            throw new JsonParseException("'blocks' must be a JSON array");
        }
        JsonArray arr = blocksEl.getAsJsonArray();
        for (int i = 0; i < arr.size(); i++) {
            JsonElement el = arr.get(i);
            if (!el.isJsonObject()) {
                throw new JsonParseException("Block entry at index " + i + " must be a JSON object");
            }
            JsonObject entry = el.getAsJsonObject();
            String context = "blocks[" + i + "]";

            BlockPos pos;
            if (entry.has("pos")) {
                pos = parseBlockPos(entry.get("pos"), context + ".pos");
            } else if (entry.has("x") && entry.has("y") && entry.has("z")) {
                pos = new BlockPos(
                        GsonHelper.getAsInt(entry, "x"),
                        GsonHelper.getAsInt(entry, "y"),
                        GsonHelper.getAsInt(entry, "z")
                );
            } else {
                throw new JsonParseException(context + " must define 'pos' or 'x'/'y'/'z'");
            }

            BlockState state;
            if (entry.has("palette")) {
                String key = GsonHelper.getAsString(entry, "palette");
                state = palette.get(key);
                if (state == null) {
                    throw new JsonParseException(context + " references unknown palette key '" + key + "'");
                }
            } else if (entry.has("state")) {
                state = parseBlockStateString(GsonHelper.getAsString(entry, "state"), context + ".state", blockLookup);
            } else if (entry.has("block")) {
                state = parseBlockObject(entry, context, blockLookup);
            } else {
                throw new JsonParseException(context + " must define 'palette', 'state', or 'block'");
            }

            outBlocks.put(pos.immutable(), state);
        }
    }

    private static Vec3i parseOrInferSize(JsonObject json, Map<BlockPos, BlockState> blocks) {
        if (json.has("size")) {
            BlockPos parsed = parseBlockPos(json.get("size"), "size");
            if (parsed.getX() < 1 || parsed.getY() < 1 || parsed.getZ() < 1) {
                throw new JsonParseException("'size' dimensions must all be >= 1");
            }
            return new Vec3i(parsed.getX(), parsed.getY(), parsed.getZ());
        }
        int maxX = 0;
        int maxY = 0;
        int maxZ = 0;
        for (BlockPos pos : blocks.keySet()) {
            maxX = Math.max(maxX, pos.getX());
            maxY = Math.max(maxY, pos.getY());
            maxZ = Math.max(maxZ, pos.getZ());
        }
        return new Vec3i(Math.max(1, maxX + 1), Math.max(1, maxY + 1), Math.max(1, maxZ + 1));
    }

    private static Map<String, List<BlockPos>> parseMarkers(JsonObject json) {
        if (!json.has("markers")) {
            return Map.of();
        }
        JsonElement markersEl = json.get("markers");
        if (!markersEl.isJsonObject()) {
            throw new JsonParseException("'markers' must be a JSON object");
        }
        JsonObject markersObj = markersEl.getAsJsonObject();
        Map<String, List<BlockPos>> result = new LinkedHashMap<>(markersObj.size());
        for (Map.Entry<String, JsonElement> entry : markersObj.entrySet()) {
            String markerName = entry.getKey();
            JsonElement val = entry.getValue();
            if (val.isJsonObject()) {
                result.put(markerName, List.of(parseBlockPos(val, "markers['" + markerName + "']")));
            } else if (val.isJsonArray()) {
                JsonArray arr = val.getAsJsonArray();
                if (isFlatCoordinateArray(arr)) {
                    result.put(markerName, List.of(parseBlockPos(arr, "markers['" + markerName + "']")));
                } else {
                    List<BlockPos> positions = new ArrayList<>(arr.size());
                    for (int i = 0; i < arr.size(); i++) {
                        positions.add(parseBlockPos(arr.get(i), "markers['" + markerName + "'][" + i + "]"));
                    }
                    result.put(markerName, Collections.unmodifiableList(positions));
                }
            } else {
                throw new JsonParseException("Marker '" + markerName + "' must be a position or array of positions");
            }
        }
        return result;
    }

    private static boolean isFlatCoordinateArray(JsonArray arr) {
        if (arr.size() != 3) {
            return false;
        }
        for (int i = 0; i < 3; i++) {
            JsonElement el = arr.get(i);
            if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isNumber()) {
                return false;
            }
        }
        return true;
    }

    private static BlockPos parseBlockPos(JsonElement el, String context) {
        if (el.isJsonArray()) {
            JsonArray arr = el.getAsJsonArray();
            if (arr.size() != 3) {
                throw new JsonParseException(context + " coordinate array must have 3 integers");
            }
            return new BlockPos(
                    asInt(arr.get(0), context + "[0]"),
                    asInt(arr.get(1), context + "[1]"),
                    asInt(arr.get(2), context + "[2]")
            );
        }
        if (el.isJsonObject()) {
            JsonObject obj = el.getAsJsonObject();
            if (!obj.has("x") || !obj.has("y") || !obj.has("z")) {
                throw new JsonParseException(context + " coordinate object must have x, y, z");
            }
            return new BlockPos(
                    asInt(obj.get("x"), context + ".x"),
                    asInt(obj.get("y"), context + ".y"),
                    asInt(obj.get("z"), context + ".z")
            );
        }
        throw new JsonParseException(context + " must be a [x, y, z] array or {x, y, z} object");
    }

    private static int asInt(JsonElement el, String context) {
        if (!el.isJsonPrimitive()) {
            throw new JsonParseException(context + " must be an integer");
        }
        JsonPrimitive prim = el.getAsJsonPrimitive();
        if (!prim.isNumber()) {
            throw new JsonParseException(context + " must be an integer");
        }
        try {
            return prim.getAsInt();
        } catch (NumberFormatException ex) {
            throw new JsonParseException(context + " must be an integer", ex);
        }
    }
}
