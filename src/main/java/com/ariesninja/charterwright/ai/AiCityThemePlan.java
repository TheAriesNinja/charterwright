package com.ariesninja.charterwright.ai;

import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.city.CityLayoutPlanner;
import com.ariesninja.charterwright.city.CityPreset;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * High-level semantic city theme overrides produced optionally by AI or preset fallbacks.
 */
public record AiCityThemePlan(
        String themeName,
        CityPreset basePreset,
        RegionalPalette palette,
        int roadWidth,
        int lotSpacing,
        boolean includePerimeterWall,
        List<String> preferredTemplates
) {
    public AiCityThemePlan {
        Objects.requireNonNull(basePreset, "basePreset");
        themeName = (themeName == null || themeName.isBlank()) ? basePreset.displayName() : themeName.trim();
        palette = palette == null ? basePreset.defaultPalette() : palette;
        roadWidth = Math.max(2, Math.min(5, roadWidth));
        lotSpacing = Math.max(2, Math.min(10, lotSpacing));
        preferredTemplates = preferredTemplates == null ? List.of() : List.copyOf(preferredTemplates);
    }

    public static AiCityThemePlan fromJson(@Nullable String rawText, @Nullable CityPreset fallbackPreset) {
        CityPreset preset = fallbackPreset != null ? fallbackPreset : CityPreset.MEDIEVAL_MARKET_TOWN;
        if (rawText == null || rawText.isBlank()) {
            throw new IllegalArgumentException("AI city theme JSON must not be blank");
        }
        String jsonSlice = extractJsonObject(rawText);
        JsonElement parsed = JsonParser.parseString(jsonSlice);
        if (!parsed.isJsonObject()) {
            throw new IllegalArgumentException("Expected a JSON object for AI city theme");
        }
        JsonObject obj = parsed.getAsJsonObject();

        String themeName = obj.has("theme_name") && obj.get("theme_name").isJsonPrimitive()
                ? obj.get("theme_name").getAsString()
                : preset.displayName();

        RegionalPalette palette = obj.has("palette") && obj.get("palette").isJsonPrimitive()
                ? parsePalette(obj.get("palette").getAsString(), preset.defaultPalette())
                : preset.defaultPalette();

        int roadWidth = obj.has("road_width") && obj.get("road_width").isJsonPrimitive()
                ? clampInt(obj.get("road_width").getAsInt(), 2, 5)
                : 3;

        int lotSpacing = obj.has("lot_spacing") && obj.get("lot_spacing").isJsonPrimitive()
                ? clampInt(obj.get("lot_spacing").getAsInt(), 2, 10)
                : 4;

        boolean includeWall = obj.has("include_perimeter_wall") && obj.get("include_perimeter_wall").isJsonPrimitive()
                ? obj.get("include_perimeter_wall").getAsBoolean()
                : preset.includePerimeterWall();

        List<String> preferred = new ArrayList<>();
        if (obj.has("preferred_templates") && obj.get("preferred_templates").isJsonArray()) {
            JsonArray arr = obj.getAsJsonArray("preferred_templates");
            for (JsonElement el : arr) {
                if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isString()) {
                    String val = el.getAsString().trim();
                    if (!val.isEmpty()) {
                        preferred.add(val);
                    }
                }
            }
        }

        return new AiCityThemePlan(themeName, preset, palette, roadWidth, lotSpacing, includeWall, preferred);
    }

    public CityLayoutPlanner.PlanningOptions toPlanningOptions(CityLayoutPlanner.PlanningOptions baseOptions) {
        return baseOptions.withTheme(palette, roadWidth, lotSpacing, includePerimeterWall, preferredTemplates);
    }

    private static RegionalPalette parsePalette(String raw, RegionalPalette fallback) {
        RegionalPalette resolved = RegionalPalette.fromString(raw);
        if (resolved == RegionalPalette.DEFAULT && !"DEFAULT".equalsIgnoreCase(raw.trim())) {
            return fallback;
        }
        return resolved;
    }

    private static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static String extractJsonObject(String raw) {
        String trimmed = raw.trim();
        int firstBrace = trimmed.indexOf('{');
        int lastBrace = trimmed.lastIndexOf('}');
        if (firstBrace >= 0 && lastBrace > firstBrace) {
            return trimmed.substring(firstBrace, lastBrace + 1);
        }
        return trimmed;
    }
}
