package com.ariesninja.charterwright.entity;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.api.SettlementTier;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.util.Locale;
import java.util.Optional;

/**
 * 10 tiered nobility ranks for {@link SettlementLeaderEntity}, mapping outfits, 3D crowns/coronets,
 * shoulder mantles/capes, held ceremonial regalia, and ARGB trim palettes.
 */
public enum LeaderRank {
    LORD(
            "lord", "Lord", "Lady",
            CrownStyle.VELVET_CAP, MantleStyle.NONE, HeldRegalia.NONE,
            0xFF2B5B38, 0xFFF2E6C9, 0xFF396B45, 0xFFD9C07A
    ),
    KNIGHT(
            "knight", "Knight", "Dame",
            CrownStyle.KNIGHT_HELM_CIRCLET, MantleStyle.HERALDIC_CAPE, HeldRegalia.CEREMONIAL_SWORD,
            0xFF8C2424, 0xFFB8C0C8, 0xFFBFC8D0, 0xFFE6C85A
    ),
    BARON(
            "baron", "Baron", "Baroness",
            CrownStyle.BARONIAL_CORONET, MantleStyle.FUR_MANTLE, HeldRegalia.NONE,
            0xFF7D3B26, 0xFF1F3254, 0xFFD4DBE4, 0xFFEDE2CE
    ),
    VISCOUNT(
            "viscount", "Viscount", "Viscountess",
            CrownStyle.GILDED_CORONET, MantleStyle.CIVIC_MANTLE, HeldRegalia.NONE,
            0xFF1F6E73, 0xFFE6BD47, 0xFFF2C94C, 0xFFF7E599
    ),
    COUNT(
            "count", "Count", "Countess",
            CrownStyle.COMITAL_CORONET, MantleStyle.ERMINE_MANTLE, HeldRegalia.NONE,
            0xFF1B3F8A, 0xFFF5F3EC, 0xFFF2C641, 0xFFF7F5EE
    ),
    MARQUESS(
            "marquess", "Marquess", "Marchioness",
            CrownStyle.STEEL_GOLD_DIADEM, MantleStyle.BORDERED_CLOAK, HeldRegalia.NONE,
            0xFF8E1B24, 0xFF32363D, 0xFFE6BE44, 0xFFB4BDC7
    ),
    PRINCE(
            "prince", "Prince", "Princess",
            CrownStyle.ROYAL_FILIGREE_CROWN, MantleStyle.BROCADE_MANTLE, HeldRegalia.NONE,
            0xFFF3EFE4, 0xFFB31D2D, 0xFFF5CA45, 0xFFCC2838
    ),
    DUKE(
            "duke", "Duke", "Duchess",
            CrownStyle.DUCAL_CROWN, MantleStyle.ERMINE_CAPE, HeldRegalia.NONE,
            0xFF56287C, 0xFFF0C644, 0xFFF5CC4B, 0xFFF7F5EE
    ),
    KING(
            "king", "King", "Queen",
            CrownStyle.SOVEREIGN_CROWN, MantleStyle.ERMINE_CAPE, HeldRegalia.SCEPTER,
            0xFFAB1A24, 0xFFF6CB45, 0xFFFFD84D, 0xFFF7F5EE
    ),
    EMPEROR(
            "emperor", "Emperor", "Empress",
            CrownStyle.IMPERIAL_ARCHED_CROWN, MantleStyle.IMPERIAL_ERMINE_CAPE, HeldRegalia.IMPERIAL_STAFF,
            0xFF4B125E, 0xFFFFD84A, 0xFFFFDC55, 0xFFF7F5EE
    );

    public enum CrownStyle {
        VELVET_CAP,
        KNIGHT_HELM_CIRCLET,
        BARONIAL_CORONET,
        GILDED_CORONET,
        COMITAL_CORONET,
        STEEL_GOLD_DIADEM,
        ROYAL_FILIGREE_CROWN,
        DUCAL_CROWN,
        SOVEREIGN_CROWN,
        IMPERIAL_ARCHED_CROWN
    }

    public enum MantleStyle {
        NONE,
        HERALDIC_CAPE,
        FUR_MANTLE,
        CIVIC_MANTLE,
        ERMINE_MANTLE,
        BORDERED_CLOAK,
        BROCADE_MANTLE,
        ERMINE_CAPE,
        IMPERIAL_ERMINE_CAPE
    }

    public enum HeldRegalia {
        NONE,
        CEREMONIAL_SWORD,
        SCEPTER,
        IMPERIAL_STAFF
    }

    private final String id;
    private final String maleTitle;
    private final String femaleTitle;
    private final CrownStyle crownStyle;
    private final MantleStyle mantleStyle;
    private final HeldRegalia heldRegalia;
    private final int primaryColor;
    private final int accentColor;
    private final int crownColor;
    private final int trimColor;

    LeaderRank(
            String id,
            String maleTitle,
            String femaleTitle,
            CrownStyle crownStyle,
            MantleStyle mantleStyle,
            HeldRegalia heldRegalia,
            int primaryColor,
            int accentColor,
            int crownColor,
            int trimColor
    ) {
        this.id = id;
        this.maleTitle = maleTitle;
        this.femaleTitle = femaleTitle;
        this.crownStyle = crownStyle;
        this.mantleStyle = mantleStyle;
        this.heldRegalia = heldRegalia;
        this.primaryColor = primaryColor;
        this.accentColor = accentColor;
        this.crownColor = crownColor;
        this.trimColor = trimColor;
    }

    public String id() {
        return id;
    }

    public String maleTitle() {
        return maleTitle;
    }

    public String femaleTitle() {
        return femaleTitle;
    }

    public String titleFor(@Nullable LeaderGender gender) {
        return gender == LeaderGender.FEMALE ? femaleTitle : maleTitle;
    }

    public CrownStyle crownStyle() {
        return crownStyle;
    }

    public MantleStyle mantleStyle() {
        return mantleStyle;
    }

    public HeldRegalia heldRegalia() {
        return heldRegalia;
    }

    public int primaryColor() {
        return primaryColor;
    }

    public int accentColor() {
        return accentColor;
    }

    public int crownColor() {
        return crownColor;
    }

    public int trimColor() {
        return trimColor;
    }

    public ResourceLocation textureLocation(@Nullable LeaderGender gender) {
        LeaderGender effective = gender == null ? LeaderGender.MALE : gender;
        return ResourceLocation.fromNamespaceAndPath(
                Charterwright.MODID,
                "textures/entity/leader/" + id + "_" + effective.textureSuffix() + ".png"
        );
    }

    public static LeaderRank defaultForTier(@Nullable SettlementTier tier) {
        if (tier == null) {
            return LORD;
        }
        return switch (tier) {
            case OUTPOST -> LORD;
            case HAMLET -> BARON;
            case VILLAGE -> COUNT;
            case TOWN -> DUKE;
        };
    }

    public static LeaderGender inferGenderFromToken(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return LeaderGender.MALE;
        }
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        for (LeaderRank r : values()) {
            if (r.femaleTitle.toLowerCase(Locale.ROOT).equals(norm)) {
                return LeaderGender.FEMALE;
            }
        }
        return LeaderGender.MALE;
    }

    public static Optional<LeaderRank> parseOptional(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        if (norm.equals("earl")) {
            return Optional.of(COUNT);
        }
        for (LeaderRank r : values()) {
            if (r.id.equals(norm)
                    || r.name().equalsIgnoreCase(norm)
                    || r.maleTitle.equalsIgnoreCase(norm)
                    || r.femaleTitle.equalsIgnoreCase(norm)) {
                return Optional.of(r);
            }
        }
        return Optional.empty();
    }

    public static LeaderRank fromString(@Nullable String raw) {
        return parseOptional(raw).orElse(LORD);
    }
}
