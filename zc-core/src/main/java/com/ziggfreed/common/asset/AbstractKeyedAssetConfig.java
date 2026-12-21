package com.ziggfreed.common.asset;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import com.ziggfreed.common.util.JsonOverrideWriter;
import com.ziggfreed.common.util.OwnerFiles;
import com.ziggfreed.common.util.SafeLog;

/**
 * The generic, mod-agnostic {@code defaults < pack < owner} fold for a keyed framework
 * config, lifted out of the per-type config singletons that every consumer was
 * re-deriving (Kweebec's {@code PresetConfig}/{@code HunterArchetypeConfig}/... and
 * common's own {@code InstancePresetConfig}). A
 * concrete config singleton extends this with one resolved value type {@code T} and adds
 * only its type-specific getters.
 *
 * <p>Per-id resolution: {@link #resolve} returns the owner entry, else the pack entry,
 * else the jar default, else {@code null}. Each layer is rebuilt WHOLESALE from its
 * source (the pack layer from {@link AssetMergeAdapter#layer} on every load), so a hot
 * re-import is idempotent. Common's framework stores keep the {@code defaults} layer for a
 * consumer with a JAVA baseline ({@link #loadDefaults} is optional and called once at
 * setup); a neutral default this library itself ships is an ordinary JSON file in its own
 * jar's asset pack, so it rides the PACK layer and a consumer's same-id file replaces it by
 * pack order rather than by layer.
 *
 * <p>The mod gate (M295): a gated store folds through {@link #mergePackLayer(ModGateFold)}, which keeps
 * what the gate refused, and its owner reader hands in the ids the owner's own gate took out through
 * {@link #mergeOwnerLayer(Map, Map)}. Such an id is gone from every layer, so the pack's ungated version
 * never stands in for the owner's restriction, and both kinds read as refused ({@link #modGateRefused()}).
 * A gated config declares its contract label through {@link #AbstractKeyedAssetConfig(String)}.
 *
 * <p>Ids are lower-cased on every layer so author casing never splits an entry. All
 * writes are synchronized; the maps are concurrent for lock-free reads. The instance is
 * process-wide (one framework per server); a shared store across two minigames disambiguates
 * by id, so ids should be owner-prefixed when two consumers may run together.
 *
 * <p>The store's one entry writer ({@link #putOwnerLeaves(Path, String, Map)},
 * {@link #removeOwnerEntry(Path, String)}) writes one entry of its id-keyed owner file for an
 * in-game editor: the id held to the store's id pattern ({@link #acceptsOwnerEntryId}) before
 * anything is written, the leaves to plain dotted paths, under the spelling the file already gives
 * the id. The caller reads the file back.
 *
 * @param <T> the resolved runtime model type (e.g. {@code InstancePreset})
 */
public abstract class AbstractKeyedAssetConfig<T> implements OwnerEntryStore<T> {

    /** An entry id an owner may name: letters, digits and underscores, never a reserved {@code $} key. */
    private static final Pattern OWNER_ENTRY_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_]*");

    /** A leaf inside one entry: dotted segments of letters and digits, each starting with a letter. */
    private static final Pattern OWNER_LEAF_PATH = Pattern.compile("[A-Za-z][A-Za-z0-9]*(\\.[A-Za-z][A-Za-z0-9]*)*");

    /**
     * A leaf the entry writer puts into the file: dotted segments of letters, digits, underscores and hyphens, each
     * starting with a letter, so a key the file spells with them (a currency id inside a price's {@code Currencies}, a
     * criterion key such as {@code kill-entity}) is written under its own spelling, while a form's own paths stay
     * {@link #OWNER_LEAF_PATH}.
     */
    private static final Pattern OWNER_FILE_LEAF_PATH =
            Pattern.compile("[A-Za-z][A-Za-z0-9_-]*(\\.[A-Za-z][A-Za-z0-9_-]*)*");

    /** Moves on every layer replaced in any keyed store ({@link #anyStoreGeneration()}). */
    private static final AtomicLong GENERATION = new AtomicLong();

    /** How many layers are being replaced right now, across every keyed store. */
    private static final AtomicInteger REPLACING = new AtomicInteger();

    /** Told after every replaced layer ({@link #onAnyStoreReplaced}). */
    private static final List<Runnable> WATCHERS = new CopyOnWriteArrayList<>();

    private final Map<String, T> defaults = new ConcurrentHashMap<>();
    private final Map<String, T> pack = new ConcurrentHashMap<>();
    private final Map<String, T> owner = new ConcurrentHashMap<>();

    /** The store's contract label, as the subclass declares it; null for a config that declares none. */
    @Nullable
    private final String declaredModGateStore;

    /** The last gated pack fold's store name: the label of a config that declares none. */
    @Nullable
    private volatile String foldModGateStore;

    /** What the last pack fold's mod gate refused: lower-cased id to the missing mod. */
    @Nonnull
    private volatile Map<String, String> packRefused = Map.of();

    /**
     * What the last owner read took out on the owner's own gate (M295's ruling): lower-cased id to the
     * missing mod. Such an id answers nothing on any layer, pack and jar default included.
     */
    @Nonnull
    private volatile Map<String, String> ownerGatedOut = Map.of();

    /**
     * The refusals a gated merge hands to the overridable merge it runs, so the base merge swaps the layer
     * and its refusals in one step and no reader sees them reset in between. Touched only under the lock.
     */
    @Nullable
    private Map<String, String> pendingPackRefused;

    /** The owner read's take-outs, handed over the same way. Touched only under the lock. */
    @Nullable
    private Map<String, String> pendingOwnerGatedOut;

    /** A config whose files carry no mod gate. */
    protected AbstractKeyedAssetConfig() {
        this(null);
    }

    /**
     * A config whose files may gate on a mod.
     *
     * @param modGateStore the store's contract label (its {@code MOD_GATE_STORE}), which every drop line
     *                     carries, the owner's included, whether or not a gated fold has run yet
     */
    protected AbstractKeyedAssetConfig(@Nullable String modGateStore) {
        this.declaredModGateStore = modGateStore;
    }

    /** Seed the jar baseline layer (Java-authored entries). Replaces any prior defaults. */
    public synchronized void loadDefaults(@Nonnull Map<String, T> jarDefaults) {
        REPLACING.incrementAndGet();
        try {
            defaults.clear();
            defaults.putAll(lower(jarDefaults));
        } finally {
            replaced();
        }
    }

    /** A layer's replacement has ended: the clock moves before the count falls, so no reader sees neither. */
    private static void replaced() {
        GENERATION.incrementAndGet();
        REPLACING.decrementAndGet();
        for (Runnable watcher : WATCHERS) {
            try {
                watcher.run();
            } catch (RuntimeException e) {
                SafeLog.warn("[config] a watcher of the keyed stores failed", e);
            }
        }
    }

    /**
     * Run {@code watcher} after every layer any keyed store replaces, on the thread that replaced it and under that
     * store's lock: it must only ask for work elsewhere (a reader of many stores building its index again on the
     * library's scheduler), never read a store here.
     */
    public static void onAnyStoreReplaced(@Nonnull Runnable watcher) {
        WATCHERS.add(watcher);
    }

    /**
     * Rebuild the pack layer from a load event's decoded entries (idempotent on re-import). A layer
     * handed in this way refused nothing, so no owner override follows an earlier fold's refusal; one
     * handed in by {@link #mergePackLayer(ModGateFold)} carries that fold's refusals in the same step.
     */
    public synchronized void mergePackLayer(@Nonnull Map<String, T> layer) {
        Map<String, String> refused = pendingPackRefused;
        pendingPackRefused = null;
        replacePack(layer, refused == null ? Map.of() : refused);
    }

    /**
     * Rebuild the pack layer from a gated store's fold ({@link AssetMergeAdapter#gate}) and remember
     * what its mod gate refused, so the owner layer read after it drops an override of a refused file
     * along with that file ({@link OwnerLayerReader}). The subclass's own {@link #mergePackLayer(Map)}
     * still runs, derived views and all, and the refusals land with the layer, never after it.
     */
    public synchronized void mergePackLayer(@Nonnull ModGateFold<T> fold) {
        foldModGateStore = fold.store();
        pendingPackRefused = lowerKeys(fold.refused());
        try {
            mergePackLayer(fold.layer());
        } finally {
            pendingPackRefused = null;
        }
    }

    /** The pack layer and its refusals, replaced together. */
    private void replacePack(@Nonnull Map<String, T> layer, @Nonnull Map<String, String> refused) {
        REPLACING.incrementAndGet();
        try {
            packRefused = refused;
            pack.clear();
            pack.putAll(lower(layer));
        } finally {
            replaced();
        }
    }

    /**
     * Every id the mod gate keeps out of this store, lower-cased, to its missing mod; empty when nothing.
     * The last pack fold's refusals and the ids the owner's own gate took out: what everything downstream
     * treats as absent on purpose.
     */
    @Nonnull
    public Map<String, String> modGateRefused() {
        Map<String, String> fromPack = packRefused;
        Map<String, String> fromOwner = ownerGatedOut;
        if (fromOwner.isEmpty()) {
            return fromPack;
        }
        if (fromPack.isEmpty()) {
            return fromOwner;
        }
        Map<String, String> out = new LinkedHashMap<>(fromPack);
        fromOwner.forEach(out::putIfAbsent);
        return Collections.unmodifiableMap(out);
    }

    /**
     * The pack layer as it stands, by lower-cased id, a read-only copy: what a test or a tool that swaps the layer
     * for a while hands back to {@link #mergePackLayer(Map)} afterwards.
     */
    @Nonnull
    public Map<String, T> packLayer() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(pack));
    }

    /** The owner layer as it stands, by lower-cased id, a read-only copy (as {@link #packLayer}). */
    @Nonnull
    public Map<String, T> ownerLayer() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(owner));
    }

    /** What the last owner read took out on the owner's own gate, lower-cased id to the missing mod. */
    @Nonnull
    public Map<String, String> ownerGatedOut() {
        return ownerGatedOut;
    }

    /**
     * What the last pack fold's mod gate refused, lower-cased id to the missing mod: what an owner reader
     * reads, so an override of a refused pack file goes with that file.
     */
    @Nonnull
    public Map<String, String> packModGateRefused() {
        return packRefused;
    }

    /**
     * The store's contract label, which its drop lines carry: the one the config declares, else the last
     * gated fold's store name, else the config's own class name.
     */
    @Nonnull
    public String modGateStore() {
        if (declaredModGateStore != null) {
            return declaredModGateStore;
        }
        String store = foldModGateStore;
        return store == null ? getClass().getSimpleName() : store;
    }

    /**
     * Rebuild the owner-override layer (a {@code mods/<mod>/<type>.json} file, same CODEC). A layer handed
     * in this way takes nothing out; one handed in by {@link #mergeOwnerLayer(Map, Map)} carries its
     * take-outs in the same step.
     */
    public synchronized void mergeOwnerLayer(@Nonnull Map<String, T> layer) {
        Map<String, String> gatedOut = pendingOwnerGatedOut;
        pendingOwnerGatedOut = null;
        replaceOwner(layer, gatedOut == null ? Map.of() : gatedOut);
    }

    /**
     * Rebuild the owner layer and take {@code gatedOut}'s ids out of the store whole: each is an owner
     * entry gated on a missing mod, so the pack's version and the jar default under its id answer nothing
     * either, and it counts as refused ({@link #modGateRefused()}). The subclass's own
     * {@link #mergeOwnerLayer(Map)} still runs.
     *
     * @param gatedOut each taken-out id to the missing mod that took it out
     */
    public synchronized void mergeOwnerLayer(@Nonnull Map<String, T> layer, @Nonnull Map<String, String> gatedOut) {
        pendingOwnerGatedOut = lowerKeys(gatedOut);
        try {
            mergeOwnerLayer(layer);
        } finally {
            pendingOwnerGatedOut = null;
        }
    }

    /** The owner layer and its take-outs, replaced together. */
    private void replaceOwner(@Nonnull Map<String, T> layer, @Nonnull Map<String, String> gatedOut) {
        REPLACING.incrementAndGet();
        try {
            ownerGatedOut = gatedOut;
            owner.clear();
            owner.putAll(lower(layer));
        } finally {
            replaced();
        }
    }

    /**
     * A count that moves whenever any keyed store's layer is replaced (its defaults, its pack layer or its owner
     * layer), or -1 while one is being replaced: a reader that indexes many stores at once reads this before and
     * after, and keeps what it read only when both are the same count (never -1), so a half-replaced layer never
     * lands in its index.
     */
    public static long anyStoreGeneration() {
        return REPLACING.get() > 0 ? -1L : GENERATION.get();
    }

    /**
     * Resolve {@code id}: owner, else pack, else jar default, else {@code null}. An id the owner's own gate
     * took out is {@code null} on every layer.
     */
    @Nullable
    public T resolve(@Nonnull String id) {
        String k = id.toLowerCase(Locale.ROOT);
        if (ownerGatedOut.containsKey(k)) {
            return null;
        }
        T o = owner.get(k);
        if (o != null) {
            return o;
        }
        return resolveBelow(k);
    }

    /**
     * Resolve {@code id} from the layers under the owner's: pack, else jar default, else {@code null}. What
     * an owner entry decodes against, so a re-read inherits from the packs every time and never from what
     * the last read left, an id it took out included.
     */
    @Nullable
    public T resolveBelowOwner(@Nonnull String id) {
        return resolveBelow(id.toLowerCase(Locale.ROOT));
    }

    @Nullable
    private T resolveBelow(@Nonnull String k) {
        T p = pack.get(k);
        if (p != null) {
            return p;
        }
        return defaults.get(k);
    }

    /** Resolve, falling back to {@code fallback} when no layer has the entry. */
    @Nonnull
    public T resolveOrDefault(@Nonnull String id, @Nonnull T fallback) {
        T p = resolve(id);
        return p != null ? p : fallback;
    }

    /** True when any layer holds {@code id}. */
    public boolean has(@Nonnull String id) {
        return resolve(id) != null;
    }

    /**
     * The fully-folded {@code id -> value} view (defaults overlaid by pack overlaid by
     * owner), without the ids the owner's own gate took out. A fresh snapshot; safe to iterate.
     */
    @Nonnull
    public Map<String, T> all() {
        Map<String, T> out = new LinkedHashMap<>();
        out.putAll(defaults);
        out.putAll(pack);
        out.putAll(owner);
        out.keySet().removeAll(ownerGatedOut.keySet());
        return out;
    }

    /** All effective ids (lowercase), sorted for stable listing. */
    @Nonnull
    public List<String> ids() {
        return all().keySet().stream().sorted().toList();
    }

    /** Is {@code id} an entry id an owner may name: letters, digits and underscores, starting with one of the first two? */
    public static boolean isOwnerEntryId(@Nullable String id) {
        return id != null && OWNER_ENTRY_ID.matcher(id).matches();
    }

    /** Is {@code path} a leaf an editor may write inside an entry: dotted letters and digits, each part a letter first? */
    public static boolean isOwnerLeafPath(@Nullable String path) {
        return path != null && OWNER_LEAF_PATH.matcher(path).matches();
    }

    /**
     * Is {@code path} a leaf the entry writer puts into the file: dotted letters, digits, underscores and hyphens, each
     * part a letter first? Wider than {@link #isOwnerLeafPath} by those two alone, so a binding that shows a map key to
     * a form without them (zc-core's {@code OwnerLifts.respelled}, or a key read as a word) writes it back under the
     * file's own spelling ({@code Cost.Price.Currencies.Life_Essence}, {@code Criteria.kill-entity.Amount}); never a
     * {@code $} key, never an empty part.
     */
    public static boolean isOwnerFileLeafPath(@Nullable String path) {
        return path != null && OWNER_FILE_LEAF_PATH.matcher(path).matches();
    }

    /**
     * May an owner name {@code id} for an entry of this store's owner file: the store's id pattern, by default
     * {@link #isOwnerEntryId}. A store whose ids are narrower overrides this; nothing is written under an id it
     * refuses.
     */
    public boolean acceptsOwnerEntryId(@Nullable String id) {
        return isOwnerEntryId(id);
    }

    /**
     * Write {@code leaves} (dotted paths inside one entry, {@code Stack.Cooldown}; a null value removes that leaf)
     * into {@code ownerFile}'s entry for {@code id}, under the spelling the file already gives the id (so a write never
     * adds a second entry that differs only in case), through {@link JsonOverrideWriter}: it keeps every other key and
     * never writes over a file it cannot read, and each value's boxed type is the number type written ({@code Integer}
     * {@code 16}, {@code Double} {@code 1.5}). An empty {@code leaves} makes the entry, empty, where the file has none.
     * The caller reads the file back.
     *
     * @return false, the file left as it was, when the store refuses the id, a path is not a plain dotted path
     *         ({@link #isOwnerFileLeafPath}), or the write failed
     */
    @Override
    public boolean putOwnerLeaves(@Nonnull Path ownerFile, @Nonnull String id, @Nonnull Map<String, Object> leaves) {
        return acceptsOwnerEntryId(id) && putOwnerLeavesIn(ownerFile, id, leaves);
    }

    @Override
    public boolean putOwnerLeaves(@Nonnull Path ownerFile, @Nonnull String id, @Nonnull Map<String, Object> leaves,
            @Nonnull Map<String, Object> fileLeaves) {
        return acceptsOwnerEntryId(id) && putOwnerLeavesIn(ownerFile, id, leaves, fileLeaves);
    }

    /**
     * The entry writer itself, for a store that folds its own way ({@link OwnerEntryStore}) and keeps an id-keyed owner
     * file all the same: {@link #putOwnerLeaves}'s rules, the id held only to {@link #isOwnerEntryId}.
     */
    public static boolean putOwnerLeavesIn(@Nonnull Path ownerFile, @Nonnull String id,
            @Nonnull Map<String, Object> leaves) {
        return putOwnerLeavesIn(ownerFile, id, leaves, Map.of());
    }

    /**
     * {@link #putOwnerLeavesIn(Path, String, Map)} and, in the same write, {@code fileLeaves}: dotted paths from the
     * file's root, each under a reserved {@code $} key (the rows kind's {@code $Rows}); false, nothing written, when one
     * names no {@code $} key.
     */
    public static boolean putOwnerLeavesIn(@Nonnull Path ownerFile, @Nonnull String id,
            @Nonnull Map<String, Object> leaves, @Nonnull Map<String, Object> fileLeaves) {
        if (!isOwnerEntryId(id)) {
            return false;
        }
        for (String path : leaves.keySet()) {
            if (!isOwnerFileLeafPath(path)) {
                return false;
            }
        }
        for (String path : fileLeaves.keySet()) {
            if (path == null || !path.startsWith("$")) {
                return false;
            }
        }
        String entry = ownerKeyIn(ownerFile, id);
        if (leaves.isEmpty() && !fileLeaves.isEmpty()) {
            Map<String, Object> only = new LinkedHashMap<>(fileLeaves);
            Boolean written = entryWritten(ownerFile, entry);
            if (written == null) {
                return false;
            }
            if (!written) {
                only.put(entry, new LinkedHashMap<String, Object>());
            }
            return JsonOverrideWriter.setLeaves(ownerFile, only);
        }
        if (leaves.isEmpty()) {
            Boolean written = entryWritten(ownerFile, entry);
            return written != null
                    && (written || JsonOverrideWriter.setLeaf(ownerFile, entry, new LinkedHashMap<String, Object>()));
        }
        Map<String, Object> dotted = new LinkedHashMap<>();
        for (Map.Entry<String, Object> leaf : leaves.entrySet()) {
            dotted.put(entry + "." + leaf.getKey(), leaf.getValue());
        }
        dotted.putAll(fileLeaves);
        return JsonOverrideWriter.setLeaves(ownerFile, dotted);
    }

    /**
     * Take {@code ownerFile}'s whole entry for {@code id} (any casing) out, so the id reads as the layers under the
     * owner say, or is gone when only the owner's file held it. True when nothing is left under the id; false when the
     * store refuses the id or the write failed. The caller reads the file back.
     */
    @Override
    public boolean removeOwnerEntry(@Nonnull Path ownerFile, @Nonnull String id) {
        return acceptsOwnerEntryId(id) && removeOwnerEntryIn(ownerFile, id);
    }

    /** {@link #removeOwnerEntry}'s rules for a store that folds its own way, the id held only to {@link #isOwnerEntryId}. */
    public static boolean removeOwnerEntryIn(@Nonnull Path ownerFile, @Nonnull String id) {
        if (!isOwnerEntryId(id)) {
            return false;
        }
        String entry = ownerKeyIn(ownerFile, id);
        Boolean written = entryWritten(ownerFile, entry);
        return written != null && (!written || JsonOverrideWriter.setLeaf(ownerFile, entry, null));
    }

    /**
     * The key of {@code ownerFile} that names {@code id} without regard to case (never a reserved {@code $} key), else
     * {@code id} as given. A file that is missing or cannot be read answers {@code id}; its writer refuses it anyway.
     */
    @Nonnull
    private static String ownerKeyIn(@Nonnull Path ownerFile, @Nonnull String id) {
        try {
            if (Files.isRegularFile(ownerFile)) {
                JsonElement root = JsonParser.parseString(Files.readString(ownerFile, StandardCharsets.UTF_8));
                if (root.isJsonObject()) {
                    for (String key : root.getAsJsonObject().keySet()) {
                        if (!OwnerFiles.isReservedKey(key) && isOwnerEntryId(key) && key.equalsIgnoreCase(id)) {
                            return key;
                        }
                    }
                }
            }
        } catch (Exception unreadable) {
            // The writer refuses a file it cannot read; the id as given stands.
        }
        return id;
    }

    /**
     * Does {@code ownerFile} write an entry under exactly {@code key}? False for a missing or blank file; null for one
     * that cannot be read as a JSON object, which nothing may write over.
     */
    @Nullable
    private static Boolean entryWritten(@Nonnull Path ownerFile, @Nonnull String key) {
        try {
            if (!Files.isRegularFile(ownerFile)) {
                return false;
            }
            String body = Files.readString(ownerFile, StandardCharsets.UTF_8);
            if (body.isBlank()) {
                return false;
            }
            JsonElement root = JsonParser.parseString(body);
            return root.isJsonObject() ? root.getAsJsonObject().has(key) : null;
        } catch (Exception unreadable) {
            return null;
        }
    }

    @Nonnull
    private Map<String, T> lower(@Nonnull Map<String, T> in) {
        Map<String, T> out = new LinkedHashMap<>();
        for (Map.Entry<String, T> e : in.entrySet()) {
            if (e.getValue() != null) {
                out.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue());
            }
        }
        return out;
    }

    /** A refusal map keyed by lower-cased, trimmed id (its missing mod may be null), read-only. */
    @Nonnull
    private static Map<String, String> lowerKeys(@Nonnull Map<String, String> in) {
        if (in.isEmpty()) {
            return Map.of();
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : in.entrySet()) {
            if (e.getKey() != null && !e.getKey().isBlank()) {
                out.put(e.getKey().trim().toLowerCase(Locale.ROOT), e.getValue());
            }
        }
        return Collections.unmodifiableMap(out);
    }
}
