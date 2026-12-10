package com.ziggfreed.common.objectives.title;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.progress.asset.GeneratorCore;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.validation.ValidationReport;

/**
 * The {@code defaults < pack < owner} fold of {@link TitleAsset}, keyed by title id. The one place
 * a reader asks whether a title is on offer ({@link #shown}), in what order a player's titles
 * list ({@link #listing}), and how a player stands against what is on offer ({@link #tally}), so
 * the picker, the menus, the Settings tile and a command agree.
 */
public final class TitleConfig extends AbstractKeyedAssetConfig<TitleAsset> {

    /**
     * A player's titles against what is on offer, each list lower-cased in picker order: the earned
     * titles on offer, the titles on offer still to earn that they may see (every one not
     * {@code Hidden}), and how many {@code Hidden} ones they have still to earn. Its {@link #earnedCount}
     * of {@link #total} is every "n of N" a title surface shows.
     */
    public record Tally(@Nonnull List<String> earned, @Nonnull List<String> toEarn, int secret) {

        /** Nothing on offer and nothing earned. */
        public static final Tally NONE = new Tally(List.of(), List.of(), 0);

        public Tally {
            earned = List.copyOf(earned);
            toEarn = List.copyOf(toEarn);
        }

        /** The n of "n of N": the titles on offer they have earned. */
        public int earnedCount() {
            return earned.size();
        }

        /** The N of "n of N": those plus the ones still to earn they may see; a Hidden title counts once earned. */
        public int total() {
            return earned.size() + toEarn.size();
        }
    }

    private static final TitleConfig INSTANCE = new TitleConfig();

    /** The title files the last store load handed over, by id as handed, before the generated titles join them. */
    @Nonnull
    private Map<String, TitleAsset> files = Map.of();

    /** The loaded title generators ({@link TitleGeneratorAsset}), by lower-cased id. */
    @Nonnull
    private Map<String, TitleGeneratorAsset> generators = Map.of();

    /** Where a generator's axis naming a registered {@code Source} reads its rows; none until the wiring root fills it. */
    @Nullable
    private volatile Supplier<GeneratorCore.AxisValueSource> axisValues;

    /** The ids the generators wrote at the last fold, so a fold that writes the same family says nothing again. */
    @Nonnull
    private List<String> lastGenerated = List.of();

    private TitleConfig() {
    }

    /**
     * The pack layer from the title files: each generated title ({@link TitleGenerators}, over these files) first, the
     * files over them, so a file of a generated id replaces it. Idempotent on re-import.
     */
    @Override
    public synchronized void mergePackLayer(@Nonnull Map<String, TitleAsset> layer) {
        Map<String, TitleAsset> held = new LinkedHashMap<>();
        layer.forEach((id, title) -> {
            if (id != null && title != null) {
                held.put(id, title);
            }
        });
        files = Collections.unmodifiableMap(held);
        super.mergePackLayer(withGenerated());
    }

    /** Rebuild the generator layer from a load event's generators and fold the pack layer again over it. */
    public synchronized void mergeGenerators(@Nonnull Map<String, TitleGeneratorAsset> layer) {
        Map<String, TitleGeneratorAsset> next = new LinkedHashMap<>();
        layer.forEach((id, generator) -> {
            if (id != null && generator != null) {
                next.put(id.toLowerCase(Locale.ROOT), generator);
            }
        });
        generators = Collections.unmodifiableMap(next);
        super.mergePackLayer(withGenerated());
    }

    /** Expand the loaded generators again over the loaded files (their rows moved) and fold the pack layer again. */
    public synchronized void refoldGenerators() {
        super.mergePackLayer(withGenerated());
    }

    /** The loaded title generators, by lower-cased id. */
    @Nonnull
    public Map<String, TitleGeneratorAsset> generators() {
        return generators;
    }

    /** Fill where a generator's registered axis sources come from (the wiring root, at setup). */
    public void axisValues(@Nullable Supplier<GeneratorCore.AxisValueSource> source) {
        axisValues = source;
    }

    /** The generated titles with the files over them; the expansion's findings logged. */
    @Nonnull
    private Map<String, TitleAsset> withGenerated() {
        if (generators.isEmpty()) {
            return files;
        }
        GeneratorCore.AxisValueSource values = null;
        Supplier<GeneratorCore.AxisValueSource> source = axisValues;
        if (source != null) {
            try {
                values = source.get();
            } catch (Throwable t) {
                SafeLog.warn("[title] the generator value source could not be read, so a family naming one writes "
                        + "nothing this fold", t);
            }
        }
        TitleGenerators.Expansion expansion = TitleGenerators.expand(files, generators.values(), values);
        ValidationReport.logAll("[title] title generators", expansion.issues(), SafeLog::warn, SafeLog::info);
        List<String> written = new ArrayList<>(expansion.titles().keySet());
        if (!written.equals(lastGenerated)) {
            lastGenerated = List.copyOf(written);
            SafeLog.info("[title] " + generators.size() + " title generator(s) wrote " + written.size() + " title(s)"
                    + (written.isEmpty() ? "" : " (" + String.join(", ", written) + ")"));
        }
        Map<String, TitleAsset> merged = new LinkedHashMap<>(expansion.titles());
        merged.putAll(files);
        return merged;
    }

    @Nonnull
    public static TitleConfig getInstance() {
        return INSTANCE;
    }

    /** What each provider last handed the defaults layer, by provider, in the order they first spoke. */
    private final Map<String, Map<String, TitleAsset>> providers = new LinkedHashMap<>();

    /**
     * Hand the defaults layer the titles {@code owner} derives (a prestige's, an offer's), replacing what that owner
     * handed before and leaving every other owner's, so two derivations never clear each other. The layer is under
     * every pack file and the owner's own file, as {@link #loadDefaults} is.
     */
    public synchronized void provide(@Nonnull String owner, @Nonnull Map<String, TitleAsset> titles) {
        providers.put(owner, Map.copyOf(titles));
        Map<String, TitleAsset> union = new LinkedHashMap<>();
        for (Map<String, TitleAsset> provided : providers.values()) {
            union.putAll(provided);
        }
        loadDefaults(union);
    }

    /** The folded title under {@code titleId} when one exists and is on offer, else null. */
    @Nullable
    public TitleAsset shown(@Nullable String titleId) {
        if (titleId == null || titleId.isBlank()) {
            return null;
        }
        TitleAsset title = resolve(titleId.trim());
        return title != null && title.enabled() && !title.isAbstract() ? title : null;
    }

    /**
     * Of {@code titleIds}, the ids on offer, lower-cased, in picker order: {@code Order}, then id.
     * Unknown, switched-off and repeated ids are left out.
     */
    @Nonnull
    public List<String> listing(@Nonnull Collection<String> titleIds) {
        return listingOf(titleIds, this::shown, TitleAsset::order, TitleAsset::getId);
    }

    /**
     * How a player holding {@code unlocked} stands against every title on offer: what they have earned, what they
     * may see still to earn, and how many Hidden titles stay a secret from them (R166).
     */
    @Nonnull
    public Tally tally(@Nonnull Collection<String> unlocked) {
        return tallyOf(unlocked, ids(), this::shown, TitleAsset::order, TitleAsset::getId, TitleAsset::hidden);
    }

    /**
     * The one picker order of what a player holds and chooses one of (titles, marks, looks): of {@code ids}, those
     * {@code shown} answers, lower-cased, by {@code order} then id, unknown, switched-off and repeated ids left out.
     */
    @Nonnull
    public static <T> List<String> listingOf(@Nonnull Collection<String> ids, @Nonnull Function<String, T> shown,
            @Nonnull ToIntFunction<T> order, @Nonnull Function<T, String> idOf) {
        Set<String> seen = new LinkedHashSet<>();
        List<T> offered = new ArrayList<>();
        for (String id : ids) {
            T item = id == null ? null : shown.apply(id);
            if (item != null && seen.add(idOf.apply(item).toLowerCase(Locale.ROOT))) {
                offered.add(item);
            }
        }
        offered.sort(Comparator.comparingInt(order).thenComparing(idOf));
        List<String> out = new ArrayList<>(offered.size());
        for (T item : offered) {
            out.add(idOf.apply(item));
        }
        return out;
    }

    /** The one tally of what a player holds and chooses one of (titles, marks, looks), over {@link #listingOf}. */
    @Nonnull
    public static <T> Tally tallyOf(@Nonnull Collection<String> held, @Nonnull Collection<String> all,
            @Nonnull Function<String, T> shown, @Nonnull ToIntFunction<T> order, @Nonnull Function<T, String> idOf,
            @Nonnull Predicate<T> hidden) {
        List<String> earned = listingOf(held, shown, order, idOf);
        List<String> toEarn = new ArrayList<>();
        int secret = 0;
        for (String id : listingOf(all, shown, order, idOf)) {
            if (earned.contains(id)) {
                continue;
            }
            T item = shown.apply(id);
            if (item != null && hidden.test(item)) {
                secret++;
            } else {
                toEarn.add(id);
            }
        }
        return new Tally(earned, toEarn, secret);
    }

    /** Whether any title is on offer at all, a Hidden one included. */
    public boolean anyOnOffer() {
        for (String id : ids()) {
            if (shown(id) != null) {
                return true;
            }
        }
        return false;
    }
}
