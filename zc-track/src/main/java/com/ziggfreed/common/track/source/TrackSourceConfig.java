package com.ziggfreed.common.track.source;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.ModGateFold;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.util.SafeLog;

/**
 * The {@code defaults < pack < owner} fold of every {@link TrackSourceAsset}. A file may gate on a mod through its
 * top-level {@code Requires} (the mod gate): the store's fold and its owner reader count what they leave out under
 * {@link #MOD_GATE_STORE}. Every merge drops the source index ({@link TrackSources#invalidate}), so the next moment
 * reads the tables folded from what is here now, and names once the files whose gate reads more than mod presence.
 *
 * <p><b>A consumer's older word.</b> A consumer whose server owners tuned its rows in files of its own before the
 * track sources existed (a skill table an owner retuned, a pattern switched off) registers a {@link Contributor}: on
 * every fold of the source files, and whenever it says its own files moved ({@link #refresh}), it is handed the files
 * as folded ({@link #files}) and answers sources to stand over them, a contributed id replacing a file of the same id
 * in the pack layer. So the owner file ({@code track-sources.json}) still has the last word over both, every owner
 * entry is read again against the contributed sources, and the contribution is built from the files alone, never
 * from what it contributed before. Before the files first fold a contribution waits for that fold.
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

    /** The source files as the store last folded them, by lower-cased id. */
    @Nonnull
    private volatile Map<String, TrackSourceAsset> files = Map.of();

    /** How many times the source files have folded; 0 until the store first loads. */
    private final AtomicInteger filesGeneration = new AtomicInteger();

    /** The last gated fold, so a later composition keeps its refusals; null after a plain merge. */
    @Nullable
    private ModGateFold<TrackSourceAsset> lastFold;

    /** Whether the gated fold is running (its plain merge is the files' own). Touched only under the lock. */
    private boolean gating;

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

    @Override
    public synchronized void mergePackLayer(@Nonnull ModGateFold<TrackSourceAsset> fold) {
        lastFold = fold;
        gating = true;
        try {
            super.mergePackLayer(fold);
        } finally {
            gating = false;
        }
    }

    @Override
    public synchronized void mergePackLayer(@Nonnull Map<String, TrackSourceAsset> layer) {
        if (composing) {
            super.mergePackLayer(layer);
            folded();
            return;
        }
        if (!gating) {
            lastFold = null;
        }
        files = Collections.unmodifiableMap(lowerCopy(layer));
        filesGeneration.incrementAndGet();
        // The store's own load reads the owner file right after this fold (FrameworkAssetRegistrar).
        ownerReadSinceFold = false;
        super.mergePackLayer(composed());
        folded();
    }

    @Override
    public synchronized void mergeOwnerLayer(@Nonnull Map<String, TrackSourceAsset> layer) {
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
            Map<String, TrackSourceAsset> composed = composed();
            ModGateFold<TrackSourceAsset> fold = lastFold;
            composing = true;
            try {
                if (fold != null) {
                    super.mergePackLayer(new ModGateFold<>(fold.store(), composed, fold.refused()));
                } else {
                    super.mergePackLayer(composed);
                    folded();
                }
            } finally {
                composing = false;
            }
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

    /** The source files as the store last folded them (lower-cased id to source, read-only); empty before a fold. */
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
     * How many times the source files have folded since start: 0 until the store first loads, then only grows. A
     * contribution or an owner read never moves it, so a consumer building its view of the files keys on it.
     */
    public int filesGeneration() {
        return filesGeneration.get();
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
            if (entry.getValue() != null && entry.getValue().liveRequires() != null) {
                widened.add(entry.getKey());
            }
        }
        StoreGates.reportWidened(MOD_GATE_STORE, widened);
    }
}
