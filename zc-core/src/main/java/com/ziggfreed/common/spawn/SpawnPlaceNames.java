package com.ziggfreed.common.spawn;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.util.Internal;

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
@Internal
public final class SpawnPlaceNames {

    /** The most places one sentence names: the commonest ones. */
    public static final int CAP = 3;

    /** The lang key family a place word resolves under ({@code found.place.plains}). */
    public static final String PLACE_KEY = "found.place.";

    /** The lang key family a time reads under ({@code found.when.day}, {@code found.when.night}). */
    public static final String WHEN_KEY = "found.when.";

    /**
     * The lang key family a group of places reads under with its own hours ({@code found.hours.night}: "{0} at
     * night"), and the joins of two or three such groups ({@code found.hours.two}, {@code found.hours.three}).
     */
    public static final String HOURS_KEY = "found.hours.";

    /**
     * The lang key family a zone reads under ({@code found.zone.zone3}), named by the zone tier of an environment id
     * ({@link #zoneOf}); a pack adds its own zone's word in its own lang file.
     */
    public static final String ZONE_KEY = "found.zone.";

    /** The key a place said with its zone reads under: "{0} of {1}", the place word, then the zone word. */
    public static final String ZONED_KEY = "found.zoned";

    /** What joins a place word to its zone in a reading's entry ({@code forests@zone3}); no place word holds it. */
    private static final char ZONE_MARK = '@';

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

    /**
     * The zone tier an environment id names, lowercased ({@code Env_Zone3_Forests} reads {@code zone3}), or null for an
     * id with no {@code Zone<n>_} tier. Pure.
     */
    @Nullable
    public static String zoneOf(@Nullable String environmentId) {
        if (environmentId == null) {
            return null;
        }
        String tail = environmentId.trim();
        if (tail.regionMatches(true, 0, "Env_", 0, 4)) {
            tail = tail.substring(4);
        }
        if (tail.length() > 5 && tail.regionMatches(true, 0, "Zone", 0, 4) && Character.isDigit(tail.charAt(4))) {
            int under = tail.indexOf('_');
            if (under > 0) {
                return tail.substring(0, under).toLowerCase(Locale.ROOT);
            }
        }
        return null;
    }

    /** A reading's entry for {@code place} said with its {@code zone} ({@code forests@zone3}). Pure. */
    @Nonnull
    public static String zoned(@Nonnull String place, @Nonnull String zone) {
        return place + ZONE_MARK + zone;
    }

    /** The place word of a reading's entry ({@code forests} for {@code forests@zone3}, the entry itself unzoned). Pure. */
    @Nonnull
    public static String placeOf(@Nonnull String entry) {
        int mark = entry.indexOf(ZONE_MARK);
        return mark < 0 ? entry : entry.substring(0, mark);
    }

    /** The zone of a reading's entry ({@code zone3} for {@code forests@zone3}), or null for an unzoned one. Pure. */
    @Nullable
    public static String zoneOfEntry(@Nonnull String entry) {
        int mark = entry.indexOf(ZONE_MARK);
        return mark < 0 ? null : entry.substring(mark + 1);
    }

    /**
     * The place words to say with their zone: those whose zones keep different hours ({@code timesByZone}: a place
     * word to each zone it is seen in, {@code ""} for an environment with no zone tier, to the hours each rule naming
     * it there keeps), when every one of its zones has a word ({@code zoneNamed}), so no player reads "the forests at
     * any hour" while his own zone's forests hold the creature only at night. A word whose zones agree, or with a zone
     * no word names, stays whole. Pure.
     */
    @Nonnull
    public static Set<String> splitByZone(@Nonnull Map<String, Map<String, List<Time>>> timesByZone,
            @Nonnull Predicate<String> zoneNamed) {
        Set<String> out = new TreeSet<>();
        for (Map.Entry<String, Map<String, List<Time>>> word : timesByZone.entrySet()) {
            Map<String, List<Time>> zones = word.getValue();
            if (zones.size() < 2) {
                continue;
            }
            Time first = null;
            boolean differ = false;
            boolean named = true;
            for (Map.Entry<String, List<Time>> zone : zones.entrySet()) {
                named = named && !zone.getKey().isEmpty() && zoneNamed.test(zone.getKey());
                Time time = agreed(zone.getValue());
                differ = differ || (first != null && first != time);
                first = first == null ? time : first;
            }
            if (differ && named) {
                out.add(word.getKey());
            }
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

    /** When a creature's spawn rules let it appear, as far as their hours honestly say. */
    public enum Time {
        /** The rules span the whole day, or name no hours, or disagree: nothing is said. */
        ANY,
        /** Every rule keeps it to the daylight hours. */
        DAY,
        /** Every rule keeps it to the night hours. */
        NIGHT
    }

    /** A rule keeping a creature to this many hours of the day or more is read as the whole day. */
    private static final double WHOLE_DAY_HOURS = 16;

    /**
     * What one rule's {@code DayTimeRange} (hours of a 24-hour day; a range that wraps midnight has {@code from}
     * above {@code to}) says: its middle hour decides day (6 to 18) or night, and a range of 16 hours or more, or none
     * at all, says nothing.
     */
    @Nonnull
    public static Time classify(@Nullable Double from, @Nullable Double to) {
        if (from == null || to == null) {
            return Time.ANY;
        }
        double span = to >= from ? to - from : to + 24 - from;
        if (span <= 0 || span >= WHOLE_DAY_HOURS) {
            return Time.ANY;
        }
        double middle = (from + span / 2) % 24;
        return middle >= 6 && middle < 18 ? Time.DAY : Time.NIGHT;
    }

    /** The one time every reading in {@code times} agrees on, else {@link Time#ANY} (also for none at all). */
    @Nonnull
    public static Time agreed(@Nonnull Collection<Time> times) {
        Time out = null;
        for (Time time : times) {
            if (time == Time.ANY || (out != null && out != time)) {
                return Time.ANY;
            }
            out = time;
        }
        return out == null ? Time.ANY : out;
    }

    /** Places a creature keeps the same hours in, in the order the sentence names them. */
    public record HoursGroup(@Nonnull Time time, @Nonnull List<String> places) {
    }

    /**
     * {@code places} (in their order) grouped by each one's own hours ({@code hours}; a place it does not name reads
     * {@link Time#ANY}), the groups in the order their first place comes: one group when every place keeps the same
     * hours, so a sentence says them once, and two or three when they differ, so each place is said with its own
     * ("in the autumn woods and the plains at night, and in the forests at any hour"). Empty for no places.
     */
    @Nonnull
    public static List<HoursGroup> byHours(@Nonnull List<String> places, @Nonnull Map<String, Time> hours) {
        return byHours(places, hours, Integer.MAX_VALUE);
    }

    /**
     * {@link #byHours(List, Map)} with each group naming at most {@code cap} places (its first, in {@code places}'
     * order): a sentence that splits a creature's places by their hours caps each part as a sentence caps its one list,
     * so a place kept to other hours is never cut for a commoner place of the same hours. Pure.
     */
    @Nonnull
    public static List<HoursGroup> byHours(@Nonnull List<String> places, @Nonnull Map<String, Time> hours, int cap) {
        Map<Time, List<String>> grouped = new LinkedHashMap<>();
        for (String place : places) {
            Time time = hours.getOrDefault(place, Time.ANY);
            grouped.computeIfAbsent(time == null ? Time.ANY : time, k -> new ArrayList<>()).add(place);
        }
        List<HoursGroup> out = new ArrayList<>(grouped.size());
        grouped.forEach((time, named) -> out.add(new HoursGroup(time,
                List.copyOf(named.subList(0, Math.min(named.size(), Math.max(0, cap)))))));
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
