package com.ziggfreed.common.track.asset;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.AssetRegistry;
import com.hypixel.hytale.assetstore.AssetStore;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.progress.gate.GateEpochs;
import com.ziggfreed.common.track.TrackEpoch;
import com.ziggfreed.common.track.gain.GainPlans;
import com.ziggfreed.common.track.gain.TrackGainStatTypes;
import com.ziggfreed.common.track.pick.TrackPicks;
import com.ziggfreed.common.track.source.TrackSources;
import com.ziggfreed.common.util.OwnerFiles;
import com.ziggfreed.common.util.SafeLog;

/**
 * The {@code defaults < pack < owner} fold of every {@link TrackAsset}. A file may gate on a mod through its
 * top-level {@code Requires} (the mod gate): the store's fold and its owner reader count what they leave out
 * under {@link #MOD_GATE_STORE}, and so does the count of unlock reward rows a row's own gate leaves out.
 *
 * <p>A track's {@code Cap} has two owner-side writers, kept apart as the curves' owner layer keeps its two: the
 * owner file {@code tracks.json} ({@link TrackOwnerLayers}) and a consumer turning the server owner's own older
 * settings into a track's Cap ({@link #ownerCap}, per owner). A consumer's Cap sits in the owner layer as if
 * {@code tracks.json} wrote that Cap and nothing else, and a {@code tracks.json} entry for the same id decodes against
 * it ({@link #resolveBelowOwner}), so the file's own {@code Cap} wins while its other leaves keep the consumer's.
 * Nobody writing one, a track's own Cap stands.
 *
 * <p><b>Under the owner file.</b> What an owner entry decodes against is the packs' answer with two more words over it,
 * both rebuilt at every read of {@code tracks.json} ({@link #refoldBelowOwner}):
 * <ul>
 *   <li>a consumer's contribution ({@link #contribute}, per owner): leaves of a track its own older pack content spoke
 *       for, decoded over the packs' answer, so its {@code Unlocks} rows merge by key into the track's own;</li>
 *   <li>the parent refold: a track whose file names a {@code Parent} that an owner entry (or a contribution) changed is
 *       decoded again from its own file over that parent's new answer, as the engine decodes a pack override's
 *       children again, so an owner entry on a parent such as a skill skeleton reaches every track under it, while
 *       each child's own leaves still win, and an owner entry on the child decodes over that in turn.</li>
 * </ul>
 */
public final class TrackConfig extends AbstractKeyedAssetConfig<TrackAsset> {

    /** The store's mod-gate label, which its drop lines carry (a contract the season boot pair parses). */
    public static final String MOD_GATE_STORE = "Tracks";

    private static final TrackConfig INSTANCE = new TrackConfig();

    /** The tracks modules derive in code, per owner: the defaults layer. */
    private final ProvidedLayer<TrackAsset> provided = new ProvidedLayer<>();

    /** The Caps consumers write from the server owner's own older settings, per owner: under tracks.json's Cap. */
    private final ProvidedLayer<Integer> capWords = new ProvidedLayer<>();

    /** What every consumer's Cap word says now, by lower-cased track id. */
    @Nonnull
    private volatile Map<String, Integer> fromConsumers = Map.of();

    /** Has the pack layer been folded yet? Before it, the owner file has nothing to decode against. */
    private volatile boolean packsLanded;

    /** The ids the owner file's last read holds an entry for, lower-cased. */
    @Nonnull
    private volatile Set<String> fileIds = Set.of();

    /** What consumers contribute over the packs' answer, per owner: a track id to the leaves it speaks for. */
    private final ProvidedLayer<JsonObject> contributions = new ProvidedLayer<>();

    /** What every consumer's contribution says now, by lower-cased track id. */
    @Nonnull
    private volatile Map<String, JsonObject> contributed = Map.of();

    /**
     * Each track the last refold changed under the owner file (a contribution over it, or its parent refolded), by
     * lower-cased id: what an owner entry for it decodes against, and what it reads with no entry of its own.
     */
    @Nonnull
    private volatile Map<String, TrackAsset> refolded = Map.of();

    /** The owner file's entries the last read kept out, each for a track that has not loaded (as the file spells it). */
    @Nonnull
    private volatile List<String> waitingIds = List.of();

    /**
     * The owner file's entries the last read kept out of the fold: each names an id no layer under the owner holds and
     * no {@code Curve} of its own, so it is no track yet, and waits for a track of that id to load. Read by the audit.
     */
    @Nonnull
    public List<String> waitingOwnerEntries() {
        return waitingIds;
    }

    /** Where a pack track's own file is read from for the parent refold: the engine's asset map unless a test says. */
    @Nonnull
    private volatile Function<TrackAsset, JsonObject> fileBodies = TrackConfig::engineBody;

    private TrackConfig() {
        super(MOD_GATE_STORE);
    }

    @Nonnull
    public static TrackConfig getInstance() {
        return INSTANCE;
    }

    /**
     * The tracks {@code owner} derives in code from assets of its own (a reputation's track, from its native
     * group and companion file), by id, replacing whatever it provided before; an empty map withdraws them. They
     * sit under every pack file and the owner's word: a pack's file of the same id replaces one whole, and an
     * owner entry in {@code tracks.json} retunes it leaf by leaf once {@link TrackOwnerLayers#reload} runs again,
     * which the provider calls after this. Any thread.
     */
    public synchronized void provide(@Nonnull String owner, @Nonnull Map<String, TrackAsset> tracks) {
        loadDefaults(provided.provide(owner, tracks));
    }

    /**
     * The {@code Cap} {@code owner} writes for each track id from the server owner's own settings kept in that
     * consumer's older files (a max level per skill), replacing whatever it wrote before; an empty map withdraws
     * them, and two owners writing one id leave it to the first. Each sits in the owner layer over every pack file
     * and the track's own Cap, as an entry in {@code tracks.json} writing that Cap alone would, so every read of the
     * track's Cap (its ceiling, a gain's stop, the validator) reads it; a {@code tracks.json} entry for the same id
     * keeps it unless it writes a Cap of its own, which wins. An id no loaded track has is kept for when one loads.
     * When the word moved and the packs have landed, {@code tracks.json} is read again, so every entry decodes
     * against it. Any thread.
     */
    public void ownerCap(@Nonnull String owner, @Nonnull Map<String, Integer> caps) {
        boolean moved;
        synchronized (this) {
            Map<String, Integer> next = Map.copyOf(capWords.provide(owner, caps));
            moved = !next.equals(fromConsumers);
            fromConsumers = next;
        }
        if (moved && packsLanded) {
            TrackOwnerLayers.reload();
        }
    }

    /**
     * The leaves {@code owner} speaks for on each track id from its own older pack content (rows of level rewards an
     * older store of that consumer's packs still ships), replacing whatever it contributed before; an empty map
     * withdraws them, and two owners writing one id leave it to the first. Each body decodes over the packs' answer
     * for its id through the track codec, so its {@code Unlocks} rows merge by key into the track's own and a written
     * leaf replaces the packs'; it sits under {@code tracks.json}, whose entry for the id decodes over it, and a body on
     * a parent track reaches every track under it ({@link #refoldBelowOwner}). An id no loaded track has is kept for
     * when one loads. Once the packs have landed, {@code tracks.json} is read again. Any thread.
     */
    public void contribute(@Nonnull String owner, @Nonnull Map<String, JsonObject> bodies) {
        boolean moved;
        synchronized (this) {
            Map<String, JsonObject> next = Map.copyOf(contributions.provide(owner, bodies));
            moved = !next.equals(contributed);
            contributed = next;
        }
        if (moved && packsLanded) {
            TrackOwnerLayers.reload();
        }
    }

    /** What every consumer contributes now, by lower-cased track id (read-only). */
    @Nonnull
    public Map<String, JsonObject> contributions() {
        return contributed;
    }

    /**
     * Read a pack track's own file through {@code source} for the parent refold, in place of the engine's asset map:
     * for a test, which has no engine store; null puts the engine's reader back.
     */
    public void setFileBodies(@Nullable Function<TrackAsset, JsonObject> source) {
        fileBodies = source == null ? TrackConfig::engineBody : source;
    }

    /**
     * Rebuild what an owner entry decodes against, before {@code tracks.json} is read ({@link TrackOwnerLayers#reload}):
     * each pack track with every consumer's contribution decoded over it, then, from the top of each family down, each
     * track whose file names a {@code Parent} that changed (an owner entry in {@code ownerRoot}, a contribution, or a
     * refold of its own) decoded again from its own file over that parent's new answer, its own contribution over that.
     * A parent's new answer decodes its owner entry here too, held to {@code missingMod} as the owner read holds it (an
     * entry gated on a missing mod changes nothing under it). A track whose file cannot be read again keeps its packs'
     * answer (one warning). Nothing else changes: the owner read that follows decodes every entry over this.
     *
     * @param ownerRoot the owner file's entries as written, or null when it holds none
     * @return the ids changed, lower-cased
     */
    @Nonnull
    public synchronized Set<String> refoldBelowOwner(@Nullable JsonObject ownerRoot,
            @Nonnull Function<TrackAsset, String> missingMod) {
        Map<String, TrackAsset> pack = packLayer();
        Map<String, JsonObject> owned = ownerEntries(ownerRoot);
        Map<String, JsonObject> words = contributed;
        Map<String, TrackAsset> next = new LinkedHashMap<>();
        Map<String, TrackAsset> answers = new LinkedHashMap<>();
        Set<String> changed = new HashSet<>();
        Map<String, String> refused = packModGateRefused();
        for (String id : familyOrder(pack)) {
            TrackAsset file = pack.get(id);
            String parent = parentKey(file, pack);
            TrackAsset base = super.resolveBelowOwner(id);
            if (parent != null && changed.contains(parent) && answers.get(parent) != null) {
                TrackAsset again = decodeAgain(file, answers.get(parent));
                if (again != null) {
                    base = again;
                    changed.add(id);
                }
            }
            JsonObject word = words.get(id);
            if (word != null && base != null) {
                TrackAsset over = decodeWord(word, base, id);
                if (over != base) {
                    base = over;
                    changed.add(id);
                }
            }
            if (changed.contains(id)) {
                next.put(id, base);
            }
            TrackAsset answer = base;
            JsonObject entry = owned.get(id);
            if (entry != null && base != null && !refused.containsKey(id)) {
                Integer cap = fromConsumers.get(id);
                TrackAsset under = cap == null ? base : base.cappedAt(cap);
                TrackAsset decoded = decodeWord(entry, under, id);
                if (decoded != under && missingMod.apply(decoded) == null) {
                    answer = decoded;
                    changed.add(id);
                }
            }
            answers.put(id, answer);
        }
        // A contribution for an id no pack file has (a track a module provides in code) still lands over it.
        for (Map.Entry<String, JsonObject> word : words.entrySet()) {
            if (!pack.containsKey(word.getKey())) {
                TrackAsset below = super.resolveBelowOwner(word.getKey());
                if (below != null) {
                    TrackAsset over = decodeWord(word.getValue(), below, word.getKey());
                    if (over != below) {
                        next.put(word.getKey(), over);
                    }
                }
            }
        }
        refolded = Map.copyOf(next);
        return Set.copyOf(next.keySet());
    }

    /** The owner file's entries by lower-cased id ({@code $} keys and non-objects left out); empty for none. */
    @Nonnull
    private static Map<String, JsonObject> ownerEntries(@Nullable JsonObject root) {
        Map<String, JsonObject> out = new LinkedHashMap<>();
        if (root == null) {
            return out;
        }
        for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
            if (!OwnerFiles.isReservedKey(entry.getKey()) && entry.getValue() != null
                    && entry.getValue().isJsonObject()) {
                out.putIfAbsent(key(entry.getKey()), entry.getValue().getAsJsonObject());
            }
        }
        return out;
    }

    /** The lower-cased id of the pack track {@code file}'s {@code Parent}, when the packs hold that track; else null. */
    @Nullable
    private static String parentKey(@Nullable TrackAsset file, @Nonnull Map<String, TrackAsset> pack) {
        String parent = file == null ? null : file.parentId();
        return parent == null || !pack.containsKey(key(parent)) ? null : key(parent);
    }

    /**
     * The pack's ids, every parent before the tracks naming it, the rest in pack order: a track whose parent is not a
     * pack track counts as a top; a loop of parents (which the engine refuses) is left in pack order at the end. Pure.
     */
    @Nonnull
    static List<String> familyOrder(@Nonnull Map<String, TrackAsset> pack) {
        List<String> out = new ArrayList<>(pack.size());
        Set<String> placed = new HashSet<>();
        boolean moved = true;
        while (moved && placed.size() < pack.size()) {
            moved = false;
            for (Map.Entry<String, TrackAsset> track : pack.entrySet()) {
                if (placed.contains(track.getKey())) {
                    continue;
                }
                String parent = parentKey(track.getValue(), pack);
                if (parent == null || parent.equals(track.getKey()) || placed.contains(parent)) {
                    out.add(track.getKey());
                    placed.add(track.getKey());
                    moved = true;
                }
            }
        }
        for (String id : pack.keySet()) {
            if (placed.add(id)) {
                out.add(id);
            }
        }
        return out;
    }

    /**
     * {@code file} decoded again from its own file over {@code parent}'s new answer, its {@code Parent} recorded as
     * before; null (and one warning) when its file cannot be read.
     */
    @Nullable
    private TrackAsset decodeAgain(@Nonnull TrackAsset file, @Nonnull TrackAsset parent) {
        JsonObject body;
        try {
            body = fileBodies.apply(file);
        } catch (Throwable t) {
            body = null;
        }
        if (body == null) {
            SafeLog.warn("[track] the track '" + file.getId() + "' could not be read again over the owner's word on "
                    + file.parentId() + ", so that word does not reach it");
            return null;
        }
        JsonObject own = body.deepCopy();
        own.remove("Parent");
        try {
            return TrackAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(own.toString()), parent,
                    new AssetExtraInfo<>(new AssetExtraInfo.Data(TrackAsset.class, file.getId(), file.parentId())));
        } catch (Exception e) {
            SafeLog.warn("[track] the track '" + file.getId() + "' could not be decoded again over the owner's word on "
                    + file.parentId() + ", so that word does not reach it: " + e.getMessage());
            return null;
        }
    }

    /** {@code word} decoded over {@code base} as an owner entry decodes; {@code base} itself when it cannot be. */
    @Nonnull
    private static TrackAsset decodeWord(@Nonnull JsonObject word, @Nonnull TrackAsset base, @Nonnull String id) {
        try {
            return TrackAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(word.toString()), base,
                    new AssetExtraInfo<>(new AssetExtraInfo.Data(TrackAsset.class,
                            base.getId() == null ? id : base.getId(), base.parentId())));
        } catch (Exception e) {
            SafeLog.warn("[track] the leaves written for the track '" + id + "' could not be read, so they were left"
                    + " out: " + e.getMessage());
            return base;
        }
    }

    /** A pack track's own file as the engine read it, or null where none is on disk. */
    @Nullable
    private static JsonObject engineBody(@Nonnull TrackAsset track) {
        try {
            AssetStore<String, TrackAsset, DefaultAssetMap<String, TrackAsset>> store =
                    AssetRegistry.getAssetStore(TrackAsset.class);
            Path path = store == null ? null : store.getAssetMap().getPath(track.getId());
            if (path == null) {
                return null;
            }
            JsonElement parsed = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8));
            return parsed != null && parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
        } catch (Throwable t) {
            return null;
        }
    }

    // A fold may switch a track on or off, or move its curve or cap, which every player's track readings answer:
    // the gate server epoch moves, so no verdict kept over them outlives it. It may also change a track's gain
    // factors or switch off a track a source pays or a pick sits on, so every compiled gain plan, the source index
    // and the folded picks go too (the picks' fold rebuilds every online player's grants). The defaults layer (what
    // modules provide) moves them the same way. Each layer change lands inside TrackEpoch.fold, so a write reading a
    // track while it lands never takes the fold for one it was caught up for (TrackCatchUps).
    @Override
    public synchronized void loadDefaults(@Nonnull Map<String, TrackAsset> jarDefaults) {
        TrackEpoch.fold(() -> {
            super.loadDefaults(jarDefaults);
            refolded = Map.of(); // decoded over the layers just replaced: the next owner read refolds them
        });
        folded();
    }

    @Override
    public synchronized void mergePackLayer(@Nonnull Map<String, TrackAsset> layer) {
        TrackEpoch.fold(() -> {
            super.mergePackLayer(layer);
            refolded = Map.of(); // decoded over the layers just replaced: the next owner read refolds them
            packsLanded = true;
        });
        folded();
    }

    /** The owner file's layer ({@link TrackOwnerLayers}), with every consumer's Cap word under it id by id. */
    @Override
    public synchronized void mergeOwnerLayer(@Nonnull Map<String, TrackAsset> layer) {
        TrackEpoch.fold(() -> super.mergeOwnerLayer(withCapWords(layer)));
        folded();
    }

    /**
     * What an owner entry for {@code id} decodes against: the packs' answer (else a module's), with the consumers'
     * Cap word for it written over, so a {@code tracks.json} entry keeps that Cap unless it writes its own.
     */
    @Nullable
    @Override
    public TrackAsset resolveBelowOwner(@Nonnull String id) {
        TrackAsset below = underWords(key(id));
        Integer cap = below == null ? null : fromConsumers.get(key(id));
        return cap == null ? below : below.cappedAt(cap);
    }

    /** The packs' answer for a lower-cased id with the last refold's word over it ({@link #refoldBelowOwner}). */
    @Nullable
    private TrackAsset underWords(@Nonnull String id) {
        TrackAsset again = refolded.get(id);
        return again != null ? again : super.resolveBelowOwner(id);
    }

    /**
     * The owner file's {@code layer} with, for every id the file has no entry for, what the refold and the Cap words
     * make of it: a capped track for every Cap word, and every track the last refold changed.
     */
    @Nonnull
    private Map<String, TrackAsset> withCapWords(@Nonnull Map<String, TrackAsset> layer) {
        Map<String, TrackAsset> file = new LinkedHashMap<>();
        List<String> waiting = new ArrayList<>();
        layer.forEach((id, track) -> {
            if (id != null && track != null) {
                // An entry for an id no layer under the owner holds that names no Curve is no track of its own: leaves
                // written for a track that has not loaded (a skill whose file comes later, a pack not installed now).
                // It waits in the file, out of the fold, and lands the moment a track of its id loads.
                if (track.curveId() == null && underWords(key(id)) == null) {
                    waiting.add(id);
                    return;
                }
                file.put(key(id), track);
            }
        });
        fileIds = Set.copyOf(file.keySet());
        // Named once the stores have all loaded, by the track audit (TrackValidator's OWNER_ENTRY_WAITING): a read made
        // while the packs are still landing finds every entry waiting.
        waitingIds = List.copyOf(waiting);
        Map<String, Integer> words = fromConsumers;
        Map<String, TrackAsset> again = refolded;
        if (words.isEmpty() && again.isEmpty()) {
            return file;
        }
        Map<String, TrackAsset> out = new LinkedHashMap<>();
        Set<String> ids = new LinkedHashSet<>(again.keySet());
        ids.addAll(words.keySet());
        for (String id : ids) {
            // An id the file writes was decoded against the words already (resolveBelowOwner).
            TrackAsset below = file.containsKey(id) ? null : underWords(id);
            if (below != null) {
                Integer cap = words.get(id);
                out.put(id, cap == null ? below : below.cappedAt(cap));
            }
        }
        out.putAll(file);
        return out;
    }

    /**
     * The Cap the owner file's own entry for {@code trackId} holds over what that entry decoded against (the packs'
     * Cap and every consumer's Cap word), or null when the file writes no other Cap there: what a consumer's page
     * reads to say that {@code tracks.json}, not its own older setting, decides the track's Cap. Any thread.
     */
    @Nullable
    public Integer ownerFileCap(@Nullable String trackId) {
        if (trackId == null || trackId.isBlank() || !fileIds.contains(key(trackId))) {
            return null;
        }
        TrackAsset owned = resolve(trackId.trim());
        TrackAsset below = resolveBelowOwner(trackId.trim());
        Integer cap = owned == null ? null : owned.cap();
        return cap == null || below == null || cap.equals(below.cap()) ? null : cap;
    }

    @Nonnull
    private static String key(@Nonnull String id) {
        return id.trim().toLowerCase(Locale.ROOT);
    }

    private static void folded() {
        GateEpochs.bumpServer();
        GainPlans.invalidateAll();
        TrackSources.invalidate();
        TrackPicks.invalidate();
        // A track that arrived gets its own gain stat (TrackGain_<Track>), before an item or effect naming it decodes.
        TrackGainStatTypes.refresh();
    }

    /**
     * The track {@code trackId} names (any case) when it is switched on and its id is usable, else null: what
     * every reading and every write asks first, so a switched-off track is absent everywhere.
     */
    @Nullable
    public TrackAsset live(@Nullable String trackId) {
        if (!TrackAsset.usableId(trackId)) {
            return null;
        }
        TrackAsset track = resolve(trackId.trim());
        return track != null && track.isEnabled() ? track : null;
    }

    /** Every switched-on track with a usable id, by {@code Order} then id. */
    @Nonnull
    public List<TrackAsset> liveTracks() {
        List<TrackAsset> out = new ArrayList<>();
        for (TrackAsset track : all().values()) {
            if (track != null && track.isEnabled() && TrackAsset.usableId(track.getId())) {
                out.add(track);
            }
        }
        out.sort(Comparator.comparingInt(TrackAsset::order).thenComparing(TrackAsset::getId,
                String.CASE_INSENSITIVE_ORDER));
        return out;
    }
}
