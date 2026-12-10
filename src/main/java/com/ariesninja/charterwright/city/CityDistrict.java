package com.ariesninja.charterwright.city;

/**
 * Zoned urban district categories used by {@link CityLayoutPlanner}.
 */
public enum CityDistrict {
    CENTRAL_SQUARE("Central Square & Landmark"),
    PERIMETER_DEFENSE("Perimeter Wall & Gates"),
    ARTISAN_MARKET("Artisan & Market Quarter"),
    RESIDENTIAL("Residential Quarter");

    private final String displayName;

    CityDistrict(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }
}
