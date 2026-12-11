package com.ariesninja.charterwright.city;

import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.blueprint.RegionalPalette;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Built-in offline city presets composed from Charterwright's furnished templates.
 */
public enum CityPreset {
    MEDIEVAL_MARKET_TOWN(
            "medieval_market_town",
            "Medieval Market Town",
            112,
            RegionalPalette.DARK_OAK_STONE_BRICK,
            true,
            List.of("guildhall_manor", "charter_hall"),
            List.of("gatehouse_fort", "guard_tower"),
            List.of("market_hall", "blacksmith_forge", "bakery_mill", "apothecary_shop", "tavern_inn"),
            List.of("cottage_oak", "chapel_stone", "library_archive", "stables_yard",
                    "city_townhouse", "duplex_cottage", "boarding_house", "courtyard_villa"),
            List.of("city_civic_forum", "city_artisan_bazaar", "city_royal_apothecary",
                    "city_grand_foundry", "city_granary_mill", "city_garrison_barracks",
                    "city_civic_guildhall", "city_grand_clocktower", "city_public_bathhouse",
                    "city_cartwright_stables", "city_grand_cathedral", "city_royal_conservatory",
                    "city_grand_amphitheater", "city_triumphal_arch", "city_goldsmith_atelier")
    ),
    FORTIFIED_BORDER_KEEP(
            "fortified_border_keep",
            "Fortified Border Keep",
            112,
            RegionalPalette.SPRUCE_DEEPSLATE,
            true,
            List.of("castle_keep", "guard_tower"),
            List.of("gatehouse_fort", "barracks_hall", "guard_tower", "watchpost_starter"),
            List.of("blacksmith_forge", "stables_yard", "supply_depot", "granary_silo"),
            List.of("tavern_inn", "cottage_oak", "hunter_cabin",
                    "city_townhouse", "boarding_house", "duplex_cottage"),
            List.of("city_garrison_barracks", "city_artisan_bazaar", "city_grand_foundry",
                    "city_granary_mill", "city_royal_apothecary", "city_civic_forum",
                    "city_garrison_armory", "city_grand_clocktower", "city_cartwright_stables",
                    "city_grand_cathedral", "city_triumphal_arch", "city_goldsmith_atelier",
                    "city_grand_amphitheater", "city_royal_conservatory")
    ),
    TIMBERLAND_HAMLET(
            "timberland_hamlet",
            "Timberland Hamlet",
            80,
            RegionalPalette.OAK_COBBLE,
            false,
            List.of("charter_hall", "tavern_inn"),
            List.of("watchpost_starter"),
            List.of("woodcutter_shack", "blacksmith_forge", "bakery_mill", "farmhouse_barn", "storage_shed"),
            List.of("cottage_oak", "hunter_cabin", "timber_cabin", "duplex_cottage", "city_townhouse"),
            List.of("city_granary_mill", "city_artisan_bazaar", "city_cartwright_stables")
    ),
    SKY_FORTRESS(
            "sky_fortress",
            "Sky Fortress",
            112,
            RegionalPalette.CHERRY_CALCITE,
            true,
            List.of("castle_keep", "guildhall_manor"),
            List.of("gatehouse_fort", "guard_tower", "barracks_hall"),
            List.of("market_hall", "apothecary_shop", "blacksmith_forge", "bakery_mill"),
            List.of("courtyard_villa", "city_townhouse", "duplex_cottage", "boarding_house"),
            List.of("city_grand_clocktower", "city_artisan_bazaar", "city_civic_guildhall",
                    "city_garrison_armory", "city_public_bathhouse", "city_civic_forum",
                    "city_royal_apothecary", "city_grand_cathedral", "city_royal_conservatory",
                    "city_grand_amphitheater", "city_triumphal_arch", "city_goldsmith_atelier")
    ),
    UNDERGROUND_CITY(
            "underground_city",
            "Underground City",
            112,
            RegionalPalette.SPRUCE_DEEPSLATE,
            true,
            List.of("guildhall_manor", "castle_keep"),
            List.of("gatehouse_fort", "barracks_hall", "guard_tower"),
            List.of("blacksmith_forge", "bakery_mill", "apothecary_shop", "supply_depot"),
            List.of("boarding_house", "city_townhouse", "duplex_cottage", "courtyard_villa"),
            List.of("city_grand_foundry", "city_artisan_bazaar", "city_public_bathhouse",
                    "city_civic_guildhall", "city_garrison_armory", "city_grand_clocktower",
                    "city_grand_cathedral", "city_royal_conservatory", "city_grand_amphitheater",
                    "city_triumphal_arch", "city_goldsmith_atelier")
    );

    private final String id;
    private final String displayName;
    private final int defaultCityWidth;
    private final RegionalPalette defaultPalette;
    private final boolean includePerimeterWall;
    private final List<String> landmarkTemplates;
    private final List<String> defenseTemplates;
    private final List<String> artisanTemplates;
    private final List<String> residentialTemplates;
    private final List<String> cityExclusiveTemplates;

    CityPreset(
            String id,
            String displayName,
            int defaultCityWidth,
            RegionalPalette defaultPalette,
            boolean includePerimeterWall,
            List<String> landmarkTemplates,
            List<String> defenseTemplates,
            List<String> artisanTemplates,
            List<String> residentialTemplates,
            List<String> cityExclusiveTemplates
    ) {
        this.id = id;
        this.displayName = displayName;
        this.defaultCityWidth = defaultCityWidth;
        this.defaultPalette = defaultPalette;
        this.includePerimeterWall = includePerimeterWall;
        this.landmarkTemplates = landmarkTemplates;
        this.defenseTemplates = defenseTemplates;
        this.artisanTemplates = artisanTemplates;
        this.residentialTemplates = residentialTemplates;
        this.cityExclusiveTemplates = cityExclusiveTemplates;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public int defaultCityWidth() {
        return defaultCityWidth;
    }

    public RegionalPalette defaultPalette() {
        return defaultPalette;
    }

    public boolean includePerimeterWall() {
        return includePerimeterWall;
    }

    public List<String> landmarkTemplates() {
        return landmarkTemplates;
    }

    public List<String> defenseTemplates() {
        return defenseTemplates;
    }

    public List<String> artisanTemplates() {
        return artisanTemplates;
    }

    public List<String> residentialTemplates() {
        return residentialTemplates;
    }

    public List<String> cityExclusiveTemplates() {
        return cityExclusiveTemplates;
    }

    public static Optional<CityPreset> fromString(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String norm = raw.trim().toLowerCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
        for (CityPreset preset : values()) {
            if (preset.id.equals(norm)
                    || preset.name().toLowerCase(Locale.ROOT).equals(norm)
                    || preset.displayName.toLowerCase(Locale.ROOT).equals(raw.trim().toLowerCase(Locale.ROOT))) {
                return Optional.of(preset);
            }
        }
        return Optional.empty();
    }

    public static CityPreset forSettlementTier(@Nullable SettlementTier tier) {
        if (tier == null) {
            return TIMBERLAND_HAMLET;
        }
        return switch (tier) {
            case OUTPOST, HAMLET -> TIMBERLAND_HAMLET;
            case VILLAGE -> MEDIEVAL_MARKET_TOWN;
            case TOWN -> FORTIFIED_BORDER_KEEP;
        };
    }
}
