package com.ariesninja.charterwright.ai;

import com.google.gson.JsonParseException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SemanticBuildingPlanTest {

    @Test
    void parsesStrictJsonWithAllSemanticFields() {
        String strictJson = """
                {
                  "style": "nordic_timber",
                  "display_name": "Fjord Longhouse",
                  "width": 13,
                  "length": 19,
                  "floor_height": 4,
                  "floors": 2,
                  "roof_type": "gable",
                  "roof_pitch": 2,
                  "roof_overhang": 1,
                  "palette": {
                    "foundation": "stone_bricks",
                    "wall": "spruce_planks",
                    "trim": "spruce_log",
                    "floor": "oak_planks",
                    "roof": "spruce_stairs"
                  },
                  "openings": [
                    { "type": "door", "side": "front", "floor": 0, "count": 1 },
                    { "type": "window", "side": "left", "floor": 1, "count": 3 }
                  ],
                  "interior_features": ["hearth", "dining_table", "lanterns"]
                }
                """;

        SemanticBuildingPlan plan = SemanticBuildingPlan.parse(strictJson, AiProviderConfig.defaults());

        assertEquals("nordic_timber", plan.style());
        assertEquals("Fjord Longhouse", plan.displayName());
        assertEquals(13, plan.width());
        assertEquals(19, plan.length());
        assertEquals(4, plan.floorHeight());
        assertEquals(2, plan.floors());
        assertEquals(SemanticBuildingPlan.RoofType.GABLE, plan.roofType());
        assertEquals(2, plan.roofPitch());
        assertEquals(1, plan.roofOverhang());
        assertEquals("stone_bricks", plan.palette().foundation());
        assertEquals("spruce_planks", plan.palette().wall());
        assertEquals("spruce_log", plan.palette().trim());
        assertEquals("oak_planks", plan.palette().floor());
        assertEquals("spruce_stairs", plan.palette().roof());
        assertEquals(2, plan.openings().size());
        assertEquals(new SemanticBuildingPlan.Opening("door", "front", 0, 1), plan.openings().get(0));
        assertEquals(List.of("hearth", "dining_table", "lanterns"), plan.interiorFeatures());

        assertThrows(UnsupportedOperationException.class, () -> plan.openings().clear());
        assertThrows(UnsupportedOperationException.class, () -> plan.interiorFeatures().add("extra"));
    }

    @Test
    void extractsMarkdownFencedAndProseWrappedJsonIncludingQuotedBraces() {
        String fenced = """
                Here is your architectural design:
                ```json
                {
                  "style": "stone_keep",
                  "displayName": "Border Keep {North}",
                  "width": 11,
                  "length": 11,
                  "floorHeight": 5,
                  "floors": 2,
                  "roofType": "flat",
                  "roofPitch": 2,
                  "roofOverhang": 0,
                  "interiorFeatures": ["ladder", "chests"]
                }
                ```
                Let me know if you want changes!
                """;

        SemanticBuildingPlan fencedPlan = SemanticBuildingPlan.parse(fenced, AiProviderConfig.defaults());
        assertEquals("Border Keep {North}", fencedPlan.displayName());
        assertEquals(SemanticBuildingPlan.RoofType.FLAT, fencedPlan.roofType());
        assertEquals(0, fencedPlan.roofPitch(), "FLAT roofs must clamp pitch to 0");
        assertEquals(5, fencedPlan.floorHeight());
        assertEquals(List.of("ladder", "chests"), fencedPlan.interiorFeatures());

        String proseWrapped = "Sure! {\"style\":\"cottage\",\"display_name\":\"Meadow Cottage\",\"width\":7,\"length\":9,\"floors\":1} Hope that helps.";
        SemanticBuildingPlan prosePlan = SemanticBuildingPlan.parse(proseWrapped, AiProviderConfig.defaults());
        assertEquals("Meadow Cottage", prosePlan.displayName());
        assertEquals(7, prosePlan.width());
        assertEquals(9, prosePlan.length());
        assertEquals(SemanticBuildingPlan.Palette.DEFAULTS, prosePlan.palette());
    }

    @Test
    void clampsOversizedAndUndersizedFootprintFloorsHeightAndOpenings() {
        String extremeJson = """
                {
                  "style": "megatower",
                  "display_name": "Citadel",
                  "width": 120,
                  "length": 2,
                  "floor_height": 15,
                  "floors": 12,
                  "roof_type": "hipped",
                  "roof_pitch": 9,
                  "roof_overhang": 5,
                  "openings": [
                    { "type": "window", "side": "right", "floor": 9, "count": 20 },
                    { "type": "door", "side": "front", "floor": -3, "count": 0 }
                  ]
                }
                """;

        AiProviderConfig limits = new AiProviderConfig(
                AiProviderMode.OLLAMA,
                "http://localhost:11434",
                "llama3.1",
                null,
                20,
                2,
                10,
                24,
                20,
                3,
                false
        );

        SemanticBuildingPlan clamped = SemanticBuildingPlan.parse(extremeJson, limits);
        assertEquals(24, clamped.width());
        assertEquals(SemanticBuildingPlan.MIN_FOOTPRINT, clamped.length());
        assertEquals(SemanticBuildingPlan.MAX_FLOOR_HEIGHT, clamped.floorHeight());
        assertEquals(3, clamped.floors());
        assertEquals(SemanticBuildingPlan.RoofType.HIP, clamped.roofType());
        assertEquals(SemanticBuildingPlan.MAX_ROOF_PITCH, clamped.roofPitch());
        assertEquals(SemanticBuildingPlan.MAX_ROOF_OVERHANG, clamped.roofOverhang());

        assertEquals(2, clamped.openings().get(0).floor(), "Opening floor must clamp to floors - 1");
        assertEquals(8, clamped.openings().get(0).count());
        assertEquals(0, clamped.openings().get(1).floor());
        assertEquals(1, clamped.openings().get(1).count());
    }

    @Test
    void rejectsBlankMissingOrBrokenJson() {
        assertThrows(JsonParseException.class, () -> SemanticBuildingPlan.parse(null, AiProviderConfig.defaults()));
        assertThrows(JsonParseException.class, () -> SemanticBuildingPlan.parse("   ", AiProviderConfig.defaults()));
        assertThrows(JsonParseException.class, () -> SemanticBuildingPlan.parse("no json here", AiProviderConfig.defaults()));
        assertThrows(JsonParseException.class, () -> SemanticBuildingPlan.parse("{\"width\": 9", AiProviderConfig.defaults()));
        assertThrows(JsonParseException.class, () -> SemanticBuildingPlan.parse("{invalid: json}", AiProviderConfig.defaults()));

        assertTrue(SemanticBuildingPlan.RoofType.fromString("unknown_shape") == SemanticBuildingPlan.RoofType.GABLE);
    }
}
