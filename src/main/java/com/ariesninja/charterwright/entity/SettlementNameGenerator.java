package com.ariesninja.charterwright.entity;

import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CitizenRosterRecord;
import net.minecraft.util.RandomSource;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Procedural NPC name generator producing diverse medieval/fantasy names salted by settlement ID,
 * role, slot index, and runtime entropy, while enforcing per-settlement first-name uniqueness across
 * leaders, guards, and citizens.
 */
public final class SettlementNameGenerator {

    private static final List<String> MALE_FIRST_NAMES = List.of(
            "Alden", "Alaric", "Alistair", "Anselm", "Balthazar", "Bastian", "Benedict", "Beric",
            "Bram", "Bran", "Cadmus", "Cedric", "Corin", "Darian", "Dorian", "Dunstan",
            "Edric", "Edmund", "Emrys", "Evander", "Fabian", "Fenwick", "Florian", "Gareth",
            "Garrick", "Gideon", "Godric", "Halden", "Henrik", "Hugh", "Ivor", "Jasper",
            "Julian", "Kendrick", "Leander", "Lorcan", "Lucian", "Malcolm", "Marcus", "Nolan",
            "Orin", "Oswin", "Percival", "Quentin", "Roland", "Theron", "Tristan", "Willem"
    );

    private static final List<String> FEMALE_FIRST_NAMES = List.of(
            "Adelaide", "Agnes", "Alys", "Anora", "Astrid", "Aurelia", "Beatrix", "Brenna",
            "Brigid", "Bryn", "Camille", "Catrin", "Cecily", "Clara", "Cora", "Cordelia",
            "Eleanor", "Elena", "Elowen", "Emmeline", "Evelyn", "Fiora", "Freya", "Genevieve",
            "Gwendolyn", "Helena", "Hilda", "Imogen", "Ingrid", "Isolde", "Juliana", "Linnea",
            "Lyra", "Maeve", "Maren", "Margot", "Matilda", "Miriam", "Nadia", "Odette",
            "Philippa", "Rosamund", "Rowan", "Saffron", "Seraphina", "Sylvia", "Tamsin", "Vivian"
    );

    private static final List<String> SURNAMES = List.of(
            "Ashworth", "Blackwood", "Briar", "Caldwell", "Croft", "Dunmore", "Fairbairn", "Fletcher",
            "Greaves", "Hawthorne", "Holbrook", "Ironwood", "Kestrel", "Langston", "Mercer", "Millward",
            "Northcott", "Oakhaven", "Pemberton", "Redfern", "Riverton", "Sawyer", "Sheffield", "Stonebridge",
            "Thatcher", "Thornfield", "Vale", "Ward", "Weaver", "Whitmore", "Wilder", "Woodwright"
    );

    private static final Set<String> KNOWN_NORMALIZED_FIRST_NAMES = buildKnownFirstNameSet();

    private static Set<String> buildKnownFirstNameSet() {
        Set<String> set = new HashSet<>(MALE_FIRST_NAMES.size() + FEMALE_FIRST_NAMES.size());
        for (String name : MALE_FIRST_NAMES) {
            set.add(name.toLowerCase(Locale.ROOT));
        }
        for (String name : FEMALE_FIRST_NAMES) {
            set.add(name.toLowerCase(Locale.ROOT));
        }
        return Set.copyOf(set);
    }

    private SettlementNameGenerator() {
    }

    public static List<String> maleFirstNames() {
        return MALE_FIRST_NAMES;
    }

    public static List<String> femaleFirstNames() {
        return FEMALE_FIRST_NAMES;
    }

    public static String extractFirstName(@Nullable String fullName) {
        if (fullName == null) {
            return "";
        }
        String trimmed = fullName.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        int spaceIdx = trimmed.indexOf(' ');
        return spaceIdx < 0 ? trimmed : trimmed.substring(0, spaceIdx);
    }

    public static String normalizeFirstName(@Nullable String fullName) {
        return extractFirstName(fullName).toLowerCase(Locale.ROOT);
    }

    public static boolean isKnownGeneratedFirstName(@Nullable String name) {
        String norm = normalizeFirstName(name);
        return !norm.isEmpty() && KNOWN_NORMALIZED_FIRST_NAMES.contains(norm);
    }

    public static Set<String> collectUsedFirstNames(@Nullable CharterZoneSavedData zoneData, @Nullable UUID settlementId) {
        Set<String> used = new HashSet<>();
        if (zoneData == null || settlementId == null) {
            return used;
        }
        zoneData.getLeader(settlementId).ifPresent(leader -> addUsedName(used, leader.baseName()));
        zoneData.getGarrison(settlementId).ifPresent(garrison -> {
            for (String guardName : garrison.slotGuardNames().values()) {
                addUsedName(used, guardName);
            }
        });
        zoneData.getCitizenRoster(settlementId).ifPresent(roster -> {
            for (CitizenRosterRecord.CitizenSlotEntry entry : roster.entries()) {
                addUsedName(used, entry.citizenName());
            }
        });
        return used;
    }

    public static Set<String> collectLeaderAndCitizenFirstNames(@Nullable CharterZoneSavedData zoneData, @Nullable UUID settlementId) {
        Set<String> used = new HashSet<>();
        if (zoneData == null || settlementId == null) {
            return used;
        }
        zoneData.getLeader(settlementId).ifPresent(leader -> addUsedName(used, leader.baseName()));
        zoneData.getCitizenRoster(settlementId).ifPresent(roster -> {
            for (CitizenRosterRecord.CitizenSlotEntry entry : roster.entries()) {
                addUsedName(used, entry.citizenName());
            }
        });
        return used;
    }

    public static Set<String> collectLeaderAndGuardFirstNames(@Nullable CharterZoneSavedData zoneData, @Nullable UUID settlementId) {
        Set<String> used = new HashSet<>();
        if (zoneData == null || settlementId == null) {
            return used;
        }
        zoneData.getLeader(settlementId).ifPresent(leader -> addUsedName(used, leader.baseName()));
        zoneData.getGarrison(settlementId).ifPresent(garrison -> {
            for (String guardName : garrison.slotGuardNames().values()) {
                addUsedName(used, guardName);
            }
        });
        return used;
    }

    public static void addUsedName(@Nullable Set<String> usedFirstNames, @Nullable String fullName) {
        if (usedFirstNames == null) {
            return;
        }
        String norm = normalizeFirstName(fullName);
        if (!norm.isEmpty()) {
            usedFirstNames.add(norm);
        }
    }

    public static String pickUniqueName(
            @Nullable UUID zoneId,
            String roleTag,
            int slotIndex,
            @Nullable LeaderGender gender,
            @Nullable Set<String> usedFirstNames,
            boolean includeSurname
    ) {
        String safeRole = roleTag == null ? "npc" : roleTag;
        long seed = 0x517CC1B727220A95L;
        if (zoneId != null) {
            seed ^= zoneId.getMostSignificantBits() ^ Long.rotateLeft(zoneId.getLeastSignificantBits(), 17);
        }
        seed ^= ((long) safeRole.hashCode()) * 0x9E3779B97F4A7C15L;
        seed ^= (slotIndex + 1L) * 0xBF58476D1CE4E5B9L;
        seed ^= ThreadLocalRandom.current().nextLong();
        seed ^= System.nanoTime();

        RandomSource rng = RandomSource.create(seed);

        List<String> pool = new ArrayList<>(gender == null
                ? (MALE_FIRST_NAMES.size() + FEMALE_FIRST_NAMES.size())
                : MALE_FIRST_NAMES.size());
        if (gender == LeaderGender.MALE) {
            pool.addAll(MALE_FIRST_NAMES);
        } else if (gender == LeaderGender.FEMALE) {
            pool.addAll(FEMALE_FIRST_NAMES);
        } else {
            pool.addAll(MALE_FIRST_NAMES);
            pool.addAll(FEMALE_FIRST_NAMES);
        }

        // Fisher-Yates shuffle with salted RandomSource
        for (int i = pool.size() - 1; i > 0; i--) {
            int j = rng.nextInt(i + 1);
            String tmp = pool.get(i);
            pool.set(i, pool.get(j));
            pool.set(j, tmp);
        }

        String chosenFirst = null;
        for (String candidate : pool) {
            String norm = normalizeFirstName(candidate);
            if (usedFirstNames == null || !usedFirstNames.contains(norm)) {
                chosenFirst = candidate;
                break;
            }
        }

        if (chosenFirst == null) {
            // Fallback only if every single first name in the pool is already taken
            String base = pool.get(0);
            int suffix = 2;
            while (usedFirstNames != null && usedFirstNames.contains((base + suffix).toLowerCase(Locale.ROOT))) {
                suffix++;
            }
            chosenFirst = base + suffix;
        }

        addUsedName(usedFirstNames, chosenFirst);
        if (!includeSurname) {
            return chosenFirst;
        }
        String surname = SURNAMES.get(rng.nextInt(SURNAMES.size()));
        return chosenFirst + " " + surname;
    }

    public static String pickUniqueName(
            @Nullable UUID zoneId,
            String roleTag,
            int slotIndex,
            @Nullable Set<String> usedFirstNames
    ) {
        return pickUniqueName(zoneId, roleTag, slotIndex, null, usedFirstNames, false);
    }

    public static boolean containsNonBlank(@Nullable String value) {
        return value != null && !value.isBlank();
    }

    public static String safeFallbackName(@Nullable String candidate, UUID zoneId, String roleTag, int slotIndex) {
        Objects.requireNonNull(zoneId, "zoneId");
        return containsNonBlank(candidate)
                ? candidate.trim()
                : pickUniqueName(zoneId, roleTag, slotIndex, null, null, false);
    }
}
