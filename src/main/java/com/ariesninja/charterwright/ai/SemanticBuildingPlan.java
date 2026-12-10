package com.ariesninja.charterwright.ai;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Immutable high-level semantic architectural plan emitted by an AI provider
 * before deterministic parametric compilation.
 */
public record SemanticBuildingPlan(
        String style,
        String displayName,
        int width,
        int length,
        int floorHeight,
        int floors,
        RoofType roofType,
        int roofPitch,
        int roofOverhang,
        Palette palette,
        List<Opening> openings,
        List<String> interiorFeatures
) {
    public static final int MIN_FOOTPRINT = 5;
    public static final int MIN_FLOOR_HEIGHT = 3;
    public static final int MAX_FLOOR_HEIGHT = 6;
    public static final int DEFAULT_FLOOR_HEIGHT = 4;
    public static final int MIN_FLOORS = 1;
    public static final int MIN_ROOF_PITCH = 0;
    public static final int MAX_ROOF_PITCH = 3;
    public static final int MIN_ROOF_OVERHANG = 0;
    public static final int MAX_ROOF_OVERHANG = 2;

    private static final Gson STRICT_GSON = new Gson();
    private static final Pattern CODE_FENCE_PATTERN =
            Pattern.compile("```(?:json|JSON)?\\s*([\\s\\S]*?)```");

    public enum RoofType {
        GABLE,
        HIP,
        FLAT,
        PYRAMID,
        SHED;

        public static RoofType fromString(@Nullable String raw) {
            if (raw == null || raw.isBlank()) {
                return GABLE;
            }
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "gable", "gabled", "pitched" -> GABLE;
                case "hip", "hipped" -> HIP;
                case "flat" -> FLAT;
                case "pyramid", "pyramidal" -> PYRAMID;
                case "shed", "sloped", "lean_to", "leanto" -> SHED;
                default -> GABLE;
            };
        }
    }

    public record Palette(
            String foundation,
            String wall,
            String trim,
            String floor,
            String roof
    ) {
        private static final String DEFAULT_FOUNDATION = "cobblestone";
        private static final String DEFAULT_WALL = "oak_planks";
        private static final String DEFAULT_TRIM = "oak_log";
        private static final String DEFAULT_FLOOR = "oak_planks";
        private static final String DEFAULT_ROOF = "oak_stairs";

        public static final Palette DEFAULTS = new Palette(
                DEFAULT_FOUNDATION,
                DEFAULT_WALL,
                DEFAULT_TRIM,
                DEFAULT_FLOOR,
                DEFAULT_ROOF
        );

        public Palette {
            foundation = nonBlankOrDefault(foundation, DEFAULT_FOUNDATION);
            wall = nonBlankOrDefault(wall, DEFAULT_WALL);
            trim = nonBlankOrDefault(trim, DEFAULT_TRIM);
            floor = nonBlankOrDefault(floor, DEFAULT_FLOOR);
            roof = nonBlankOrDefault(roof, DEFAULT_ROOF);
        }

        private static String nonBlankOrDefault(@Nullable String value, String fallback) {
            return (value == null || value.isBlank()) ? fallback : value.trim().toLowerCase(Locale.ROOT);
        }
    }

    public record Opening(
            String type,
            String side,
            int floor,
            int count
    ) {
        public Opening {
            type = (type == null || type.isBlank()) ? "window" : type.trim().toLowerCase(Locale.ROOT);
            side = (side == null || side.isBlank()) ? "front" : side.trim().toLowerCase(Locale.ROOT);
            floor = Math.max(0, floor);
            count = Math.max(1, count);
        }
    }

    public SemanticBuildingPlan {
        Objects.requireNonNull(style, "style");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(roofType, "roofType");
        Objects.requireNonNull(palette, "palette");
        Objects.requireNonNull(openings, "openings");
        Objects.requireNonNull(interiorFeatures, "interiorFeatures");

        if (width < MIN_FOOTPRINT || length < MIN_FOOTPRINT) {
            throw new IllegalArgumentException(
                    "Plan width and length must be >= " + MIN_FOOTPRINT + ", got " + width + "x" + length);
        }
        if (floorHeight < MIN_FLOOR_HEIGHT || floorHeight > MAX_FLOOR_HEIGHT) {
            throw new IllegalArgumentException(
                    "Plan floorHeight must be in [" + MIN_FLOOR_HEIGHT + ", " + MAX_FLOOR_HEIGHT + "], got " + floorHeight);
        }
        if (floors < MIN_FLOORS) {
            throw new IllegalArgumentException("Plan floors must be >= " + MIN_FLOORS + ", got " + floors);
        }
        if (roofPitch < MIN_ROOF_PITCH || roofPitch > MAX_ROOF_PITCH) {
            throw new IllegalArgumentException(
                    "Plan roofPitch must be in [" + MIN_ROOF_PITCH + ", " + MAX_ROOF_PITCH + "], got " + roofPitch);
        }
        if (roofOverhang < MIN_ROOF_OVERHANG || roofOverhang > MAX_ROOF_OVERHANG) {
            throw new IllegalArgumentException(
                    "Plan roofOverhang must be in [" + MIN_ROOF_OVERHANG + ", " + MAX_ROOF_OVERHANG + "], got " + roofOverhang);
        }

        openings = List.copyOf(openings);
        interiorFeatures = List.copyOf(interiorFeatures);
    }

    /**
     * Alias for {@link #parse(String, AiProviderConfig)}.
     */
    public static SemanticBuildingPlan fromJson(String rawResponse, AiProviderConfig config) {
        return parse(rawResponse, config);
    }

    /**
     * Alias for {@link #parse(String, int, int, int)}.
     */
    public static SemanticBuildingPlan fromJson(String rawResponse, int maxWidth, int maxLength, int maxFloors) {
        return parse(rawResponse, maxWidth, maxLength, maxFloors);
    }

    /**
     * Parses a raw AI response into a {@link SemanticBuildingPlan}, clamping footprint and floors
     * to the configured {@link AiProviderConfig} limits.
     */
    public static SemanticBuildingPlan parse(String rawResponse, AiProviderConfig config) {
        Objects.requireNonNull(config, "config");
        return parse(rawResponse, config.maxFootprintWidth(), config.maxFootprintLength(), config.maxFloors());
    }

    /**
     * Parses strict JSON, markdown-fenced JSON, or prose-wrapped JSON into a clamped {@link SemanticBuildingPlan}.
     */
    public static SemanticBuildingPlan parse(String rawResponse, int maxWidth, int maxLength, int maxFloors) {
        int effectiveMaxWidth = Math.max(MIN_FOOTPRINT, maxWidth);
        int effectiveMaxLength = Math.max(MIN_FOOTPRINT, maxLength);
        int effectiveMaxFloors = Math.max(MIN_FLOORS, maxFloors);

        String extractedJson = extractJsonObject(rawResponse);
        JsonElement rootEl;
        try (JsonReader reader = new JsonReader(new StringReader(extractedJson))) {
            reader.setLenient(false);
            rootEl = STRICT_GSON.getAdapter(JsonElement.class).read(reader);
            if (rootEl == null || (!rootEl.isJsonNull() && reader.peek() != JsonToken.END_DOCUMENT)) {
                throw new JsonParseException("Unexpected trailing data in semantic building plan JSON");
            }
        } catch (IOException | RuntimeException ex) {
            if (ex instanceof JsonParseException jpe) {
                throw jpe;
            }
            throw new JsonParseException("Invalid JSON in semantic building plan: " + ex.getMessage(), ex);
        }
        if (!rootEl.isJsonObject()) {
            throw new JsonParseException("Semantic building plan root must be a JSON object");
        }

        JsonObject json = rootEl.getAsJsonObject();
        String style = getString(json, "style", null, "rustic_timber");
        String displayName = getString(json, "display_name", "displayName", "Generated Structure");

        int width = clamp(getInt(json, "width", null, 9), MIN_FOOTPRINT, effectiveMaxWidth);
        int length = clamp(getInt(json, "length", null, 9), MIN_FOOTPRINT, effectiveMaxLength);
        int floorHeight = clamp(getInt(json, "floor_height", "floorHeight", DEFAULT_FLOOR_HEIGHT),
                MIN_FLOOR_HEIGHT, MAX_FLOOR_HEIGHT);
        int floors = clamp(getInt(json, "floors", null, 1), MIN_FLOORS, effectiveMaxFloors);

        RoofType roofType = RoofType.fromString(getString(json, "roof_type", "roofType", "gable"));
        int defaultPitch = roofType == RoofType.FLAT ? 0 : 1;
        int roofPitch = clamp(getInt(json, "roof_pitch", "roofPitch", defaultPitch),
                MIN_ROOF_PITCH, MAX_ROOF_PITCH);
        if (roofType == RoofType.FLAT) {
            roofPitch = 0;
        }
        int roofOverhang = clamp(getInt(json, "roof_overhang", "roofOverhang", 1),
                MIN_ROOF_OVERHANG, MAX_ROOF_OVERHANG);

        Palette palette = parsePalette(json.get("palette"));
        List<Opening> openings = parseOpenings(json.get("openings"), floors);
        JsonElement featuresEl = null;
        for (String key : List.of("interior_features", "interiorFeatures", "interior_furnishings", "interiorFurnishings")) {
            if (json.has(key)) {
                featuresEl = json.get(key);
                break;
            }
        }
        List<String> interiorFeatures = parseInteriorFeatures(featuresEl);

        return new SemanticBuildingPlan(
                style,
                displayName,
                width,
                length,
                floorHeight,
                floors,
                roofType,
                roofPitch,
                roofOverhang,
                palette,
                openings,
                interiorFeatures
        );
    }

    /**
     * Extracts a single balanced JSON object from strict JSON, markdown code fences, or prose-wrapped text.
     */
    public static String extractJsonObject(@Nullable String rawResponse) {
        if (rawResponse == null || rawResponse.isBlank()) {
            throw new JsonParseException("Semantic building plan response must not be blank");
        }

        String candidate = rawResponse.trim();
        Matcher fenceMatcher = CODE_FENCE_PATTERN.matcher(candidate);
        if (fenceMatcher.find()) {
            String fenced = fenceMatcher.group(1).trim();
            if (fenced.contains("{")) {
                candidate = fenced;
            }
        }

        int start = candidate.indexOf('{');
        if (start < 0) {
            throw new JsonParseException("No JSON object found in semantic building plan response");
        }

        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = start; i < candidate.length(); i++) {
            char c = candidate.charAt(i);
            if (escaped) {
                escaped = false;
                continue;
            }
            if (inString) {
                if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return candidate.substring(start, i + 1);
                }
            }
        }

        throw new JsonParseException("Unterminated JSON object in semantic building plan response");
    }

    private static Palette parsePalette(@Nullable JsonElement paletteEl) {
        if (paletteEl == null || !paletteEl.isJsonObject()) {
            return Palette.DEFAULTS;
        }
        JsonObject obj = paletteEl.getAsJsonObject();
        return new Palette(
                getString(obj, "foundation", null, Palette.DEFAULTS.foundation()),
                getString(obj, "wall", null, Palette.DEFAULTS.wall()),
                getString(obj, "trim", null, Palette.DEFAULTS.trim()),
                getString(obj, "floor", null, Palette.DEFAULTS.floor()),
                getString(obj, "roof", null, Palette.DEFAULTS.roof())
        );
    }

    private static List<Opening> parseOpenings(@Nullable JsonElement openingsEl, int clampedFloors) {
        if (openingsEl == null || !openingsEl.isJsonArray()) {
            return List.of();
        }
        JsonArray arr = openingsEl.getAsJsonArray();
        List<Opening> result = new ArrayList<>(arr.size());
        for (JsonElement element : arr) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject obj = element.getAsJsonObject();
            String type = getString(obj, "type", null, "window");
            String side = getString(obj, "side", null, "front");
            int floor = clamp(getInt(obj, "floor", null, 0), 0, clampedFloors - 1);
            int count = clamp(getInt(obj, "count", null, 1), 1, 8);
            result.add(new Opening(type, side, floor, count));
        }
        return result;
    }

    private static List<String> parseInteriorFeatures(@Nullable JsonElement featuresEl) {
        if (featuresEl == null || !featuresEl.isJsonArray()) {
            return List.of();
        }
        Set<String> unique = new LinkedHashSet<>();
        for (JsonElement element : featuresEl.getAsJsonArray()) {
            if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
                String value = element.getAsString().trim();
                if (!value.isBlank()) {
                    unique.add(value.toLowerCase(Locale.ROOT));
                }
            } else if (element.isJsonObject()) {
                JsonObject obj = element.getAsJsonObject();
                for (String key : List.of("type", "item", "block", "name", "feature")) {
                    if (obj.has(key) && obj.get(key).isJsonPrimitive()) {
                        String val = obj.get(key).getAsString().trim();
                        if (!val.isBlank()) {
                            unique.add(val.toLowerCase(Locale.ROOT));
                            break;
                        }
                    }
                }
            }
        }
        return List.copyOf(unique);
    }

    private static String getString(
            JsonObject obj,
            String primaryKey,
            @Nullable String altKey,
            String defaultValue
    ) {
        JsonElement el = getField(obj, primaryKey, altKey);
        if (el != null && el.isJsonPrimitive()) {
            String value = el.getAsString().trim();
            if (!value.isBlank()) {
                return value;
            }
        }
        return defaultValue;
    }

    private static int getInt(
            JsonObject obj,
            String primaryKey,
            @Nullable String altKey,
            int defaultValue
    ) {
        JsonElement el = getField(obj, primaryKey, altKey);
        if (el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isNumber()) {
            try {
                return (int) Math.round(el.getAsDouble());
            } catch (NumberFormatException ignored) {
                return defaultValue;
            }
        }
        return defaultValue;
    }

    @Nullable
    private static JsonElement getField(JsonObject obj, String primaryKey, @Nullable String altKey) {
        if (obj.has(primaryKey)) {
            return obj.get(primaryKey);
        }
        if (altKey != null && obj.has(altKey)) {
            return obj.get(altKey);
        }
        return null;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
