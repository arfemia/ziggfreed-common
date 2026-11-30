package com.ziggfreed.common.spawn;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The pure half of the spawn-place reading ({@link SpawnPlaces}): what an environment id says about WHERE it is,
 * and how many places a sentence names. No engine class, so it is unit-tested directly.
 *
 * <p>The game gives an environment no display name of its own (its spawn files list environment ids such as
 * {@code Env_Zone3_Glacial}; the only names in its lang files belong to map regions). The place is read from the id
 * itself: {@code Env_} and the {@code Zone<n>_} tier are dropped, and what is left, lowercased, is the place word
 * ({@code glacial}), with each narrower id falling back to its parent word ({@code caves_volcanic_t3},
 * {@code caves_volcanic}, {@code caves}). Each place word is one lang key, {@code found.place.<word>}, shipped for the
 * game's own places and extended by any pack's lang file.
 */
public final class SpawnPlaceNames {

    /** The most places one sentence names: the commonest ones. */
    public static final int CAP = 3;

    /** The lang key family a place word resolves under ({@code found.place.plains}). */
    public static final String PLACE_KEY = "found.place.";

    private SpawnPlaceNames() {
    }

    /**
     * The place words an environment id can be read as, most specific first, or empty for an id that names no place
     * ({@code Env_Zone3_Caves_Volcanic_T3} reads {@code caves_volcanic_t3, caves_volcanic, caves}).
     */
    @Nonnull
    public static List<String> chain(@Nullable String environmentId) {
        if (environmentId == null) {
            return List.of();
        }
        String tail = environmentId.trim();
        if (tail.regionMatches(true, 0, "Env_", 0, 4)) {
            tail = tail.substring(4);
        }
        tail = stripZone(tail).toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        while (!tail.isEmpty()) {
            out.add(tail);
            int cut = tail.lastIndexOf('_');
            tail = cut < 0 ? "" : tail.substring(0, cut);
        }
        return out;
    }

    /** {@code Zone3_Glacial} as {@code Glacial}; an id without a zone tier is returned as it is. */
    @Nonnull
    private static String stripZone(@Nonnull String tail) {
        if (tail.length() > 5 && tail.regionMatches(true, 0, "Zone", 0, 4) && Character.isDigit(tail.charAt(4))) {
            int under = tail.indexOf('_');
            if (under > 0) {
                return tail.substring(under + 1);
            }
        }
        return tail;
    }

    /**
     * The places of {@code weightByPlace}, commonest first (the larger summed spawn weight; a tie by place word, so the
     * order is the same on every boot), at most {@code cap} of them.
     */
    @Nonnull
    public static List<String> ranked(@Nonnull Map<String, Double> weightByPlace, int cap) {
        List<Map.Entry<String, Double>> entries = new ArrayList<>(weightByPlace.entrySet());
        // Shares are compared to six places, so a sum's rounding never decides a tie that the place word should.
        entries.sort(Comparator.<Map.Entry<String, Double>>comparingLong(e -> Math.round(e.getValue() * 1_000_000d))
                .reversed()
                .thenComparing(Map.Entry::getKey));
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Double> entry : entries) {
            if (out.size() >= Math.max(0, cap)) {
                break;
            }
            out.add(entry.getKey());
        }
        return out;
    }

    /** The role ids of an authored list ({@code Wolf_Black,Wolf_White}): trimmed, blanks dropped, in order, no repeat. */
    @Nonnull
    public static List<String> roles(@Nullable String list) {
        List<String> out = new ArrayList<>();
        if (list == null) {
            return out;
        }
        for (String part : list.split(",")) {
            String role = part.trim();
            if (!role.isEmpty() && out.stream().noneMatch(role::equalsIgnoreCase)) {
                out.add(role);
            }
        }
        return out;
    }
}
