package com.ziggfreed.common.track.source;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.ModGateFold;
import com.ziggfreed.common.commerce.fold.CommerceCatalogs;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.validation.Finding;

/**
 * The {@code defaults < pack < owner} fold of every {@link TrackSourceAsset}. A file may gate on a mod through its
 * top-level {@code Requires} (the mod gate): the store's fold and its owner reader count what they leave out under
 * {@link #MOD_GATE_STORE}. Every merge drops the source index ({@link TrackSources#invalidate}), so the next moment
 * reads the tables folded from what is here now, and names once the files whose gate reads more than mod presence.
 *
 * <p><b>Generated sources.</b> The source files are the {@link TrackSourceGeneratorAsset}s' sources
 * ({@link TrackSourceGenerators}, each decoded over its Base among the hand-written files) with the hand-written files
 * over them, so a file of a generated id replaces it ({@link TrackSourceGenerators#GENERATED_SOURCE_SHADOWED}); either
 * store's load rebuilds them from the other's last layer, so the owner file is read again after each
 * ({@link TrackSourceOwnerLayers#reload}). A generated source the mod gate refused is refused where no hand-written file
 * stands in its place. A skeleton ({@code Abstract}) stays a skeleton under an owner entry
 * ({@link TrackSourceAsset#keepAbstractOf}).
 *
 * <p><b>A consumer's older word.</b> A consumer whose server owners tuned its rows in files of its own before the
 * track sources existed (a skill table an owner retuned, a pattern switched off) registers a {@link Contributor}: on
 * every fold of the source files, and whenever it says its own files moved ({@link #refresh}), it is handed the files
 * as folded ({@link #files}, the generated sources among them) and answers sources to stand over them, a contributed
 * id replacing a file of the same id in the pack layer. So the owner file ({@code track-sources.json}) still has the
 * last word over both, every owner entry is read again against the contributed sources, and the contribution is built
 * from the files alone, never from what it contributed before. Before the files first fold a contribution waits for
 * that fold.
 */
public final class TrackSourceConfig extends AbstractKeyedAssetConfig<TrackSourceAsset> {

    /** The store's mod-gate label, which its drop lines carry (a contract the season boot pair parses). */
    public static final String MOD_GATE_STORE = "TrackSources";

    private static final TrackSourceConfig INSTANCE = new TrackSourceConfig();

    /**
     * What a consumer stands over the source files: given the files as folded (lower-cased id to source, read-only),
     * the sources to put over them by id (a contributed id replaces a file of that id); empty for none. Called under
     * this config's lock, so it reads its own state and these files, never this config's other reads.
     */
    @FunctionalInterface
    public interface Contributor {

        @Nonnull
        Map<String, TrackSourceAsset> contribute(@Nonnull Map<String, TrackSourceAsset> files);
    }

    /** Each consumer's contributor, by its owner id lower-cased, asked in id order. */
    private final Map<String, Contributor> contributors = new TreeMap<>();

    /** The hand-written source files as the store last folded them, by lower-cased id. */
    @Nonnull
    private Map<String, TrackSourceAsset> authored = Map.of();

    /** The generator files, by lower-cased id, as their store last loaded them. */
    @Nonnull
    private Map<String, TrackSourceGeneratorAsset> generators = Map.of();

    /** The last expansion of the generators over the hand-written files. */
    @Nonnull
    private TrackSourceGenerators.Expansion expansion = TrackSourceGenerators.Expansion.EMPTY;

    /** What the last expansion of the generators found wrong, the shadowed ids among it (the track audit's). */
    @Nonnull
    private volatile List<Finding> generatorIssues = List.of();

    /** The source files as last folded: the generated sources with the hand-written files over them. */
    @Nonnull
    private volatile Map<String, TrackSourceAsset> files = Map.of();

    /** How many times the source files have folded; 0 until the store first loads. */
    private final AtomicInteger filesGeneration = new AtomicInteger();

    /** The hand-written files' last gated fold, so a later composition keeps its refusals; null after a plain merge. */
    @Nullable
    private ModGateFold<TrackSourceAsset> lastFold;

    /** Whether a composition is being handed to the base (not the files' own merge). Touched only under the lock. */
    private boolean composing;

    /** Whether the owner file was read since the files last folded, so a refresh reads it again. */
    private volatile boolean ownerReadSinceFold;

    private TrackSourceConfig() {
        super(MOD_GATE_STORE);
    }

    @Nonnull
    public static TrackSourceConfig getInstance() {
        return INSTANCE;
    }

    @Override
    public synchronized void loadDefaults(@Nonnull Map<String, TrackSourceAsset> jarDefaults) {
        super.loadDefaults(jarDefaults);
        TrackSources.invalidate();
    }

    /** The hand-written files' gated fold: the generated sources are written again under them. */
    @Override
    public synchronized void mergePackLayer(@Nonnull ModGateFold<TrackSourceAsset> fold) {
        if (composing) {
            super.mergePackLayer(fold);
            return;
        }
        lastFold = fold;
        authored = Collections.unmodifiableMap(lowerCopy(fold.layer()));
        filesFolded();
        publish();
    }

    @Override
    public synchronized void mergePackLayer(@Nonnull Map<String, TrackSourceAsset> layer) {
        if (composing) {
            super.mergePackLayer(layer);
            folded();
            return;
        }
        lastFold = null;
        authored = Collections.unmodifiableMap(lowerCopy(layer));
        filesFolded();
        publish();
    }

    /**
     * The generator files as their store loaded them: the generated sources are written again under the hand-written
     * files of the last fold. Re-read the owner file after it ({@link TrackSourceOwnerLayers#reload}).
     */
    public synchronized void mergeGenerators(@Nonnull Map<String, TrackSourceGeneratorAsset> layer) {
        Map<String, TrackSourceGeneratorAsset> next = new LinkedHashMap<>();
        layer.forEach((id, generator) -> {
            if (id != null && generator != null) {
                next.put(id.toLowerCase(Locale.ROOT), generator);
            }
        });
        generators = Collections.unmodifiableMap(next);
        filesFolded();
        publish();
        if (!generators.isEmpty()) {
            SafeLog.info("[track] " + generators.size() + " source generator(s) wrote " + expansion.sources().size()
                    + " track source(s) (" + String.join(", ", new TreeMap<>(expansion.sources()).keySet()) + "); "
                    + files.size() + " source file(s) in all");
        }
    }

    @Override
    public synchronized void mergeOwnerLayer(@Nonnull Map<String, TrackSourceAsset> layer) {
        for (Map.Entry<String, TrackSourceAsset> entry : layer.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                entry.getValue().keepAbstractOf(resolveBelowOwner(entry.getKey()));
            }
        }
        super.mergeOwnerLayer(layer);
        ownerReadSinceFold = true;
        folded();
    }

    /**
     * Register {@code owner}'s contributor (null takes it out) and compose the pack layer again when the files have
     * folded. Setup, or whenever the consumer's answer changes shape.
     */
    public void contributor(@Nonnull String owner, @Nullable Contributor contributor) {
        String key = owner.trim().toLowerCase(Locale.ROOT);
        synchronized (this) {
            if (contributor == null) {
                contributors.remove(key);
            } else {
                contributors.put(key, contributor);
            }
        }
        refresh(owner);
    }

    /**
     * {@code owner}'s own files moved: ask every contributor again over the files as folded, put the answer in the
     * pack layer and read the owner file again against it. Nothing before the files first fold (that fold asks).
     */
    public void refresh(@Nonnull String owner) {
        boolean reread;
        synchronized (this) {
            if (filesGeneration.get() == 0) {
                return;
            }
            publish();
            reread = ownerReadSinceFold;
        }
        if (reread) {
            // Each owner entry decodes against the new pack layer; the owner merge folds the sources again.
            TrackSourceOwnerLayers.reload();
        }
    }

    /** Has {@code owner} (any case) a contributor registered, so its word stands over the files? */
    public synchronized boolean hasContributor(@Nonnull String owner) {
        return contributors.containsKey(owner.trim().toLowerCase(Locale.ROOT));
    }

    /**
     * The source files as the store last folded them (lower-cased id to source, read-only): the generated sources with
     * the hand-written files over them; empty before a fold.
     */
    @Nonnull
    public Map<String, TrackSourceAsset> files() {
        return files;
    }

    /** The source file {@code id} names (any case) as the store last folded it, below every contribution; or null. */
    @Nullable
    public TrackSourceAsset resolveFile(@Nonnull String id) {
        return files.get(id.trim().toLowerCase(Locale.ROOT));
    }

    /**
     * How many times the source files have folded since start: 0 until the store first loads, then only grows (a
     * generator load counts, since it writes files). A contribution or an owner read never moves it, so a consumer
     * building its view of the files keys on it.
     */
    public int filesGeneration() {
        return filesGeneration.get();
    }

    /** The generator files as last loaded, by lower-cased id. */
    @Nonnull
    public synchronized Map<String, TrackSourceGeneratorAsset> generators() {
        return generators;
    }

    /** What the last expansion of the generators found wrong; empty when none ran or all was well. */
    @Nonnull
    public List<Finding> generatorIssues() {
        return generatorIssues;
    }

    /**
     * The hand-written files and the generators folded into {@link #files}: each generator expanded over the
     * hand-written files (a Base the mod gate refused writes nothing), the files over what it wrote, the count moved.
     * Under the lock; the store's own load reads the owner file right after (FrameworkAssetRegistrar).
     */
    private void filesFolded() {
        Set<String> refusedBases = lastFold == null ? Set.of() : lastFold.refusedIds();
        expansion = generators.isEmpty() ? TrackSourceGenerators.Expansion.EMPTY
                : TrackSourceGenerators.expand(authored, refusedBases, generators.values(),
                        CommerceCatalogs.axisValues());
        List<Finding> issues = new ArrayList<>(expansion.issues());
        Map<String, TrackSourceAsset> out = new LinkedHashMap<>(expansion.sources());
        for (String id : expansion.sources().keySet()) {
            if (authored.containsKey(id)) {
                issues.add(TrackSourceGenerators.shadowed(id));
            }
        }
        out.keySet().removeAll(refusedBases);
        out.putAll(authored);
        generatorIssues = List.copyOf(issues);
        files = Collections.unmodifiableMap(out);
        filesGeneration.incrementAndGet();
        ownerReadSinceFold = false;
    }

    /**
     * The files with every contributor's answer over them handed to the base as the pack layer, with every refusal:
     * the hand-written files' gate's, and each generated source's own where no hand-written file stands in its place.
     * Under the lock.
     */
    private void publish() {
        Map<String, TrackSourceAsset> composed = composed();
        Map<String, String> refused = new LinkedHashMap<>();
        expansion.refused().forEach((id, mod) -> {
            if (!authored.containsKey(id)) {
                refused.put(id, mod);
            }
        });
        ModGateFold<TrackSourceAsset> fold = lastFold;
        if (fold != null) {
            refused.putAll(fold.refused());
        }
        composing = true;
        try {
            if (fold != null || !refused.isEmpty()) {
                super.mergePackLayer(new ModGateFold<>(MOD_GATE_STORE, composed, refused));
            } else {
                super.mergePackLayer(composed);
                folded();
            }
        } finally {
            composing = false;
        }
    }

    /** The files with every contributor's answer over them, by lower-cased id. Under the lock. */
    @Nonnull
    private Map<String, TrackSourceAsset> composed() {
        Map<String, TrackSourceAsset> out = new LinkedHashMap<>(files);
        for (Map.Entry<String, Contributor> entry : contributors.entrySet()) {
            try {
                Map<String, TrackSourceAsset> given = entry.getValue().contribute(files);
                if (given != null) {
                    out.putAll(lowerCopy(given));
                }
            } catch (Throwable t) {
                SafeLog.warn("[track] the sources '" + entry.getKey() + "' stands over the files could not be "
                        + "built, so its files read as shipped: " + t.getMessage());
            }
        }
        return out;
    }

    @Nonnull
    private static Map<String, TrackSourceAsset> lowerCopy(@Nonnull Map<String, TrackSourceAsset> layer) {
        Map<String, TrackSourceAsset> out = new LinkedHashMap<>();
        for (Map.Entry<String, TrackSourceAsset> entry : layer.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                out.put(entry.getKey().toLowerCase(Locale.ROOT), entry.getValue());
            }
        }
        return out;
    }

    private void folded() {
        TrackSources.invalidate();
        List<String> widened = new ArrayList<>();
        for (Map.Entry<String, TrackSourceAsset> entry : all().entrySet()) {
            if (entry.getValue() != null && !entry.getValue().isAbstract() && entry.getValue().liveRequires() != null) {
                widened.add(entry.getKey());
            }
        }
        StoreGates.reportWidened(MOD_GATE_STORE, widened);
    }
}
