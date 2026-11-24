package com.ziggfreed.common.track;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.track.asset.DerivedReading;
import com.ziggfreed.common.track.asset.TrackAsset;

/**
 * A derived track resolved against what loaded ({@link TrackService#derivation}): the track, how it reads its sources,
 * the level a source counts from, and its usable sources in order (the ones its {@code From.Tracks} names, then its
 * categories' tracks, then the tracks carrying one of its tags, each by {@code Order} then id and each once, less its
 * {@code From.Except}; a source switched off, curve-less, itself derived or the track itself left out). Never empty: a
 * derived track with no usable source has no derivation and is not usable.
 *
 * <p>The rule is one place for every reader: {@link #combine} (the highest, or the sum, of the levels at or above
 * {@code MinLevel}), {@link #highest} (the first source at the highest level) and {@link #counted} (the sources that
 * count on this server now: every one a consumer's {@link DerivedSources} rule keeps). A reader that keeps its sources'
 * levels elsewhere (a consumer's own record of the same climbs) reads them through {@link #level}, so the two never
 * disagree.
 *
 * @param def     the derived track and its curve
 * @param reading how it reads its sources
 * @param sources its usable sources, in order
 */
public record TrackDerivation(@Nonnull TrackDef def, @Nonnull DerivedReading reading, @Nonnull List<TrackDef> sources) {

    public TrackDerivation {
        sources = List.copyOf(sources);
    }

    /** The level a source counts from ({@code Derived.MinLevel}, at least 1). */
    public int minLevel() {
        TrackAsset.Derived derived = def.asset().derived();
        return derived == null ? TrackAsset.Derived.DEFAULT_MIN_LEVEL : derived.minLevel();
    }

    /**
     * The sources that count on this server now: every usable source a consumer's rule keeps ({@link DerivedSources},
     * asked live, so a switch the consumer keeps outside the track files moves the reading at once). In source order.
     */
    @Nonnull
    public List<TrackDef> counted() {
        List<TrackDef> out = new ArrayList<>(sources.size());
        for (TrackDef source : sources) {
            if (DerivedSources.counts(source.asset())) {
                out.add(source);
            }
        }
        return out;
    }

    /** The derived track's level when {@code levelOf} gives each source's: the highest, or the sum, of the counted. */
    public int level(@Nonnull ToIntFunction<TrackDef> levelOf) {
        return combine(reading, minLevel(), counted(), levelOf);
    }

    /**
     * The source a write on this track lands on when {@code levelOf} gives each source's level: under Highest the
     * first counted source at the highest level; under Sum none (null), since no one source holds the sum.
     */
    @Nullable
    public TrackDef writeTarget(@Nonnull ToIntFunction<TrackDef> levelOf) {
        return reading == DerivedReading.HIGHEST ? highest(counted(), levelOf) : null;
    }

    /** Does this track read {@code trackId} (any case), counted now or not? */
    public boolean readsFrom(@Nullable String trackId) {
        String wanted = TrackKey.normalize(trackId);
        for (TrackDef source : sources) {
            if (source.id().equals(wanted)) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code items}' levels read as {@code reading} reads them, every level counting: the highest, or the sum (held at
     * {@link Integer#MAX_VALUE}); 0 for none. Pure.
     */
    public static <T> int combine(@Nonnull DerivedReading reading, @Nonnull List<T> items,
            @Nonnull ToIntFunction<T> levelOf) {
        return combine(reading, TrackAsset.Derived.DEFAULT_MIN_LEVEL, items, levelOf);
    }

    /**
     * {@code items}' levels read as {@code reading} reads them, an item below {@code minLevel} counting for nothing:
     * the highest of the rest, or their sum (held at {@link Integer#MAX_VALUE}); 0 for none. Pure.
     */
    public static <T> int combine(@Nonnull DerivedReading reading, int minLevel, @Nonnull List<T> items,
            @Nonnull ToIntFunction<T> levelOf) {
        int floor = Math.max(TrackAsset.Derived.DEFAULT_MIN_LEVEL, minLevel);
        if (reading == DerivedReading.SUM) {
            long sum = 0L;
            for (T item : items) {
                int level = levelOf.applyAsInt(item);
                if (level >= floor) {
                    sum += level;
                }
            }
            return (int) Math.min(Integer.MAX_VALUE, sum);
        }
        int highest = 0;
        for (T item : items) {
            int level = levelOf.applyAsInt(item);
            if (level >= floor) {
                highest = Math.max(highest, level);
            }
        }
        return highest;
    }

    /** The first of {@code items} at the highest level {@code levelOf} gives, or null for none. Pure. */
    @Nullable
    public static <T> T highest(@Nonnull List<T> items, @Nonnull ToIntFunction<T> levelOf) {
        T best = null;
        int bestLevel = Integer.MIN_VALUE;
        for (T item : items) {
            int level = levelOf.applyAsInt(item);
            if (best == null || level > bestLevel) {
                best = item;
                bestLevel = level;
            }
        }
        return best;
    }

    /**
     * The sources {@code derived}'s {@code From} brings out of {@code live} (every switched-on track, any order): the
     * tracks {@code From.Tracks} names (looked up in {@code live} without regard to case), in that order, then every
     * track of a category {@code From.Categories} names, then every track carrying a tag {@code From.Tags} names
     * ({@link TrackAsset#hasTag}), the last two each by {@code Order} then id; each once, never one {@code From.Except}
     * names, the derived track itself, a derived track or one {@code usable} refuses (a track whose curve is not
     * loaded). Empty for an ordinary track. Pure: what loaded is the caller's to pass.
     */
    @Nonnull
    public static List<TrackAsset> sourcesOf(@Nonnull TrackAsset derived, @Nonnull Collection<TrackAsset> live,
            @Nonnull Predicate<TrackAsset> usable) {
        TrackAsset.Derived from = derived.derived();
        if (from == null) {
            return List.of();
        }
        Set<String> seen = new LinkedHashSet<>();
        seen.add(TrackKey.normalize(derived.getId()));
        for (String id : from.except()) {
            seen.add(TrackKey.normalize(id));
        }
        List<TrackAsset> ordered = new ArrayList<>();
        for (TrackAsset track : live) {
            if (track != null && track.getId() != null) {
                ordered.add(track);
            }
        }
        ordered.sort(Comparator.comparingInt(TrackAsset::order)
                .thenComparing(track -> track.getId().toLowerCase(Locale.ROOT)));
        Function<String, TrackAsset> byId = id -> {
            for (TrackAsset track : ordered) {
                if (track.getId().equalsIgnoreCase(id)) {
                    return track;
                }
            }
            return null;
        };
        List<TrackAsset> out = new ArrayList<>();
        for (String id : from.tracks()) {
            add(byId.apply(id), seen, usable, out);
        }
        for (String category : from.categories()) {
            for (TrackAsset candidate : ordered) {
                if (category.equalsIgnoreCase(candidate.category() == null ? "" : candidate.category())) {
                    add(candidate, seen, usable, out);
                }
            }
        }
        for (String tag : from.tags()) {
            for (TrackAsset candidate : ordered) {
                if (candidate.hasTag(tag)) {
                    add(candidate, seen, usable, out);
                }
            }
        }
        return out;
    }

    /** Add {@code candidate} as a source when it is usable, not derived and not seen yet (or left out). */
    private static void add(@Nullable TrackAsset candidate, @Nonnull Set<String> seen,
            @Nonnull Predicate<TrackAsset> usable, @Nonnull List<TrackAsset> out) {
        if (candidate == null || candidate.isDerived() || !usable.test(candidate)) {
            return;
        }
        if (seen.add(TrackKey.normalize(candidate.getId()))) {
            out.add(candidate);
        }
    }
}
