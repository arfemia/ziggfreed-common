package com.ziggfreed.common.track.gain;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.hypixel.hytale.assetstore.AssetRegistry;
import com.hypixel.hytale.assetstore.AssetStore;
import com.hypixel.hytale.assetstore.RawAsset;
import com.hypixel.hytale.assetstore.codec.ContainedAssetCodec;
import com.hypixel.hytale.assetstore.map.IndexedLookupTableAssetMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType;
import com.ziggfreed.common.asset.AssetStoreWriter;
import com.ziggfreed.common.loot.stamp.StatDeclarations;
import com.ziggfreed.common.loot.stamp.StatGroups;
import com.ziggfreed.common.loot.stamp.StatPictures;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.asset.TrackConfig;
import com.ziggfreed.common.util.SafeLog;

/**
 * Every track's own gain stat, made (R1250, R1254): {@code TrackGain_<Track>} ({@link TrackGainStats#statFor}) is a
 * native {@link EntityStatType} the library writes into the engine's own stat store for every track the track stores
 * hold (switched on or off, a derived track left out, since a gain never lands on one) and every id a module names
 * through {@link #registerRoster} (zc-reputation's reputations, read off the native groups; a consumer's skills that
 * climb no track), so no track ever needs a stat file of its own. Gear, an effect, a talent or a boost raises one
 * track's gains by naming its stat like any other, and {@link TrackGainStats#statIdsFor} reads it on that track
 * whether the track is pooled or not.
 *
 * <p><b>One shape.</b> Every made stat has the track settings' {@code GainStats} group as its leaves (Min, Max, which
 * is its InitialValue too, HideFromTooltip, {@link TrackSettingsAsset}), which the owner's Track Settings screen retunes: a fold
 * of the settings writes every made stat again where its shape moved. The id is the track's id as its file spells it
 * after {@value TrackGainStats#STAT_PREFIX}, so it never moves with the roster's order; an id that is not letters,
 * digits, {@code _} and {@code -} gets no stat (one warning names it: the stat id rides item files and lang keys).
 *
 * <p><b>Shown as the stat it stands beside.</b> A made stat carries that stat's group and picture on the Your Stats page
 * (its {@code ZigStatGroup} and {@code ZigIcon} tags), read off its file, so one edit there covers every track:
 * {@code TrackGain}'s for a track that runs the {@code Bonus} factor, its category's own line for any other (a
 * reputation's, whose gains {@code TrackGain} never raises), and for a roster's id the one its module named.
 *
 * <p><b>When.</b> {@link #refresh} runs at every track fold ({@code TrackConfig}), every fold of the track settings,
 * every roster registration and at boot. During the asset load it writes on the loading thread before it returns
 * (the boot loader holds the engine's asset write lock, which a write re-enters), and before any asset loads (a
 * consumer's setup) likewise; so the track store and zc-reputation's companion store load before the item and effect
 * stores in every pack (the wiring root's edges), and an item or effect naming a track's stat, in that track's own pack
 * or a later one, finds it as it decodes. Any other time the write goes to the asset writer's thread
 * ({@link AssetStoreWriter#offThread}), so a track made in game gets its stat a moment after its file lands, and a stat
 * landing builds every gain plan again ({@code TrackBootstrap}).
 *
 * <p><b>Who wins.</b> A stat a pack ships as a file under the same id stands: an id the store already holds from any
 * other pack is never written here, and a file that loads after a made stat takes its place (the engine keeps the last
 * pack's), from then on left alone. A made stat is never removed: a track that goes away keeps its stat's slot, so no
 * stat index moves under a live entity.
 */
public final class TrackGainStatTypes {

    /** The pack every made stat is written under, beside the packs whose tracks it serves. */
    public static final String PACK = "ziggfreedcommon-track-gain";

    /** What a track id may hold to get a made stat: the id rides item files, stat lists and lang keys. */
    private static final Pattern STAT_SAFE = Pattern.compile("[A-Za-z0-9_-]+");

    private static final String LOG_TAG = "track";

    /** The tags a made stat takes from the stat it is shown as: what a page groups and pictures it by. */
    private static final List<String> SHOWN_TAGS = List.of(StatGroups.TAG, StatPictures.TAG);

    /** Each module's roster, by lower-cased owner (registering again replaces). */
    private static final Map<String, Roster> ROSTERS = new ConcurrentHashMap<>();

    /** Lower-cased id of every stat a made one was last shown as. */
    private static volatile Set<String> shownAs = Set.of();

    private static final Object LOCK = new Object();

    /** Lower-cased stat id to the stat id and the body this class last wrote for it. Guarded by {@link #LOCK}. */
    private static final Map<String, Made> MADE = new TreeMap<>();

    /** Lower-cased stat id of every id left to a pack's own stat file. Guarded by {@link #LOCK}. */
    private static final Set<String> FILED = new TreeSet<>();

    /** Track ids already named as unsafe for a stat id. */
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    /** Has the boot line been written? A stat made after it is named on a line of its own. */
    private static volatile boolean booted;

    /** One made stat: its id as written and its body. */
    private record Made(@Nonnull String statId, @Nonnull String body) {
    }

    /** One module's ids, and the stat theirs are shown as. */
    private record Roster(@Nonnull Supplier<? extends Collection<String>> ids, @Nonnull String shownAs) {
    }

    private TrackGainStatTypes() {
    }

    // ==================== the roster ====================

    /**
     * Name, under {@code owner}, the ids beside the track stores' that get a gain stat of their own ({@code ids}
     * answers them, each spelled as its stat should be): a module whose climbs are no track yet still read
     * {@code TrackGain_<Id>} (a reputation, a consumer's skill with no track file). Registering again under the same
     * owner replaces it; then the stats are made again ({@link #refresh}). A blank owner or a null supplier is ignored.
     * Each is shown as {@code TrackGain} is, unless a track of that id says otherwise.
     */
    public static void registerRoster(@Nullable String owner, @Nullable Supplier<? extends Collection<String>> ids) {
        registerRoster(owner, ids, TrackGainStats.GLOBAL_STAT);
    }

    /**
     * {@link #registerRoster(String, Supplier)} for ids whose gains another stat raises together: {@code shownAs} is
     * that stat, whose group and picture theirs take on the Your Stats page.
     */
    public static void registerRoster(@Nullable String owner, @Nullable Supplier<? extends Collection<String>> ids,
            @Nonnull String shownAs) {
        if (owner == null || owner.isBlank() || ids == null) {
            return;
        }
        ROSTERS.put(owner.trim().toLowerCase(Locale.ROOT), new Roster(ids, shownAs));
        refresh();
    }

    /**
     * The made stat id for {@code trackId} ({@code TrackGain_<Id>}), or null when the id gets none: blank, not a usable
     * track id, or holding anything but letters, digits, {@code _} and {@code -}. Pure.
     */
    @Nullable
    public static String statIdOf(@Nullable String trackId) {
        if (!TrackAsset.usableId(trackId)) {
            return null;
        }
        String id = trackId.trim();
        return STAT_SAFE.matcher(id).matches() ? TrackGainStats.statFor(id) : null;
    }

    /**
     * Every made stat id for {@code trackIds} (the track stores' tracks that are no derived reading) and
     * {@code rosterIds} (the modules' rosters), each once whatever its case, sorted by id without regard to case; an id
     * in both lists is spelled as the track list spells it. The order either list comes in never changes the answer.
     * Pure.
     */
    @Nonnull
    public static List<String> statIdsFor(@Nonnull Collection<String> trackIds, @Nonnull Collection<String> rosterIds) {
        Map<String, String> byKey = new TreeMap<>();
        for (String trackId : sortedSpellings(trackIds)) {
            String stat = statIdOf(trackId);
            if (stat != null) {
                byKey.putIfAbsent(stat.toLowerCase(Locale.ROOT), stat);
            }
        }
        for (String rosterId : sortedSpellings(rosterIds)) {
            String stat = statIdOf(rosterId);
            if (stat != null) {
                byKey.putIfAbsent(stat.toLowerCase(Locale.ROOT), stat);
            }
        }
        return new ArrayList<>(byKey.values());
    }

    /**
     * The stat {@code track}'s own is shown as: {@code TrackGain} where the track runs the {@code Bonus} factor, else its
     * category's line; null for a track of neither. Pure.
     */
    @Nullable
    static String shownAs(@Nonnull TrackAsset track) {
        if (track.runs(GainFactors.BONUS)) {
            return TrackGainStats.GLOBAL_STAT;
        }
        String category = track.category();
        return category == null ? null : TrackGainStats.categoryStatFor(category);
    }

    /**
     * The native stat body a made stat is written as, off the track settings' {@code GainStats} group, carrying
     * {@code tags} (a tag to its one value): decoded by the stat store's own codec exactly as a stat file would be. Pure.
     */
    @Nonnull
    public static String statBody(@Nonnull TrackSettingsAsset settings, @Nonnull Map<String, String> tags) {
        JsonObject body = new JsonObject();
        // A new entity's value starts where the stat stands with nothing raising it; the gain reads the Max.
        body.addProperty("InitialValue", settings.gainStatMax());
        body.addProperty("Min", settings.gainStatMin());
        body.addProperty("Max", settings.gainStatMax());
        body.addProperty("Shared", false);
        body.addProperty("HideFromTooltip", settings.gainStatHidden());
        if (!tags.isEmpty()) {
            JsonObject written = new JsonObject();
            new TreeMap<>(tags).forEach((tag, value) -> {
                JsonArray values = new JsonArray();
                values.add(value);
                written.add(tag, values);
            });
            body.add("Tags", written);
        }
        return body.toString();
    }

    /** What a page groups and pictures {@code statId} by, as its own file says it; empty for null or no such stat. */
    @Nonnull
    private static Map<String, String> shownTags(@Nullable String statId) {
        Map<String, String> out = new TreeMap<>();
        for (String tag : SHOWN_TAGS) {
            String value = statId == null ? null : StatDeclarations.tag(statId, tag);
            if (value != null && !value.isBlank()) {
                out.put(tag, value);
            }
        }
        return out;
    }

    /** Every stat id this session made, sorted without regard to case. */
    @Nonnull
    public static List<String> made() {
        synchronized (LOCK) {
            List<String> out = new ArrayList<>(MADE.size());
            for (Made made : MADE.values()) {
                out.add(made.statId());
            }
            return out;
        }
    }

    /** Every stat id left to a pack's own stat file, lower-cased, sorted. */
    @Nonnull
    public static List<String> leftToFiles() {
        synchronized (LOCK) {
            return new ArrayList<>(FILED);
        }
    }

    // ==================== the writes ====================

    /**
     * Make every gain stat the roster asks for and the store does not hold yet, and write again each made one whose
     * shape moved: on this thread while the asset load runs or before it, else on the asset writer's thread. Never
     * throws; nothing at all in a JVM with no stat store (a unit test).
     */
    public static void refresh() {
        try {
            if (store() == null) {
                return;
            }
            if (insideAssetLoad()) {
                applyNow();
            } else if (AssetRegistry.HAS_INIT) {
                AssetStoreWriter.offThread("track gain stats", TrackGainStatTypes::applyNow);
            }
            // Before the asset load begins (a module's setup) nothing is written: the game's own first stat must take
            // the store's first index, and the load's first track fold makes every stat the roster asks for.
        } catch (Throwable t) {
            SafeLog.warn("[" + LOG_TAG + "] the tracks' gain stats could not be made", t);
        }
    }

    /**
     * The stat store loaded {@code statIds}: where one is a stat the made ones are shown as and the server has booted
     * (before that, the boot's own pass reads it), they are made again on the asset writer's thread. A load of made
     * stats names none, so this never answers its own write.
     */
    public static void statsLoaded(@Nonnull Collection<String> statIds) {
        Set<String> shown = shownAs;
        if (booted && statIds.stream().anyMatch(id -> shown.contains(id.toLowerCase(Locale.ROOT)))) {
            AssetStoreWriter.offThread("track gain stats", TrackGainStatTypes::applyNow);
        }
    }

    /**
     * At boot, once every pack and module has folded: make what is still missing, then (on the writer's thread, after
     * any write still queued there) say in one line how many gain stats the tracks have and for which, and which a
     * pack's own file holds. Never throws.
     */
    public static void onBoot() {
        refresh();
        if (store() == null) {
            return;
        }
        AssetStoreWriter.offThread("track gain stats summary", TrackGainStatTypes::logSummary);
    }

    /**
     * Does this thread hold the engine's asset write lock: the boot loader's pack load, the engine's file watcher, or
     * the asset writer's own store write? Then a write re-enters it before this call returns.
     */
    private static boolean insideAssetLoad() {
        ReadWriteLock lock = AssetRegistry.ASSET_LOCK;
        return lock instanceof ReentrantReadWriteLock reentrant && reentrant.isWriteLockedByCurrentThread();
    }

    @Nullable
    private static AssetStore<String, EntityStatType, IndexedLookupTableAssetMap<String, EntityStatType>> store() {
        try {
            return AssetRegistry.getAssetStore(EntityStatType.class);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * The roster read now, the missing and moved stats written in one batch. A safe thread (the loading thread inside
     * the engine's asset write lock, or the asset writer's).
     *
     * <p>The batch is decided while the engine's asset write lock is held, the same hold its write takes
     * ({@link AssetStoreWriter#writeBuffersPlanned}): which pack holds a stat's id and whether the id is loaded cannot
     * change between the read and the write, so a pack's own stat file landing on another thread (the file watcher, a
     * later pack's load) is never shadowed by a made stat written over a read taken before it. Lock order is always
     * the engine's asset lock, then {@link #LOCK} (a hot reload's fold holds the first when it asks for the second);
     * {@link #LOCK} guards the records alone and is never held across the store write. The store map's own locks are
     * held only inside its puts, which call out to nothing, so a map read under {@link #LOCK} waits on no one who
     * waits on {@link #LOCK}. Two batches racing write the same body twice, which changes nothing.
     */
    private static void applyNow() {
        AssetStore<String, EntityStatType, IndexedLookupTableAssetMap<String, EntityStatType>> store = store();
        if (store == null) {
            return;
        }
        // Each wanted stat's lower-cased id to the stat it is shown as, a track's own word before a roster's.
        Map<String, String> shown = new HashMap<>();
        List<String> wanted = statIdsFor(trackIds(shown), rosterIds(shown));
        shownAs = shown.values().stream().map(id -> id.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
        TrackSettingsAsset settings = TrackSettingsAsset.Config.getInstance().settings();
        Map<String, String> bodies = new HashMap<>();
        String plain = statBody(settings, Map.of());
        IndexedLookupTableAssetMap<String, EntityStatType> map = store.getAssetMap();
        Map<String, Made> written = new LinkedHashMap<>();
        Set<String> fresh = new TreeSet<>();
        int[] planned = {0};
        AssetStoreWriter.Result result = AssetStoreWriter.writeBuffersPlanned("track gain stats", store, PACK, () -> {
            List<RawAsset<String>> writes = new ArrayList<>();
            synchronized (LOCK) {
                for (String statId : wanted) {
                    String key = statId.toLowerCase(Locale.ROOT);
                    String pack = map.getAssetPack(statId);
                    if (pack != null && !PACK.equals(pack)) {
                        // A pack's own stat file of this id stands (a file that came after a made stat took its place).
                        FILED.add(key);
                        MADE.remove(key);
                        continue;
                    }
                    String like = shown.get(key);
                    String body = like == null ? plain
                            : bodies.computeIfAbsent(like, id -> statBody(settings, shownTags(id)));
                    Made before = MADE.get(key);
                    if (before != null && before.body().equals(body) && map.getIndex(statId) >= 0) {
                        continue;
                    }
                    String spelled = before != null ? before.statId() : statId;
                    writes.add(new RawAsset<>(null, spelled, null, 0, body.toCharArray(), null,
                            ContainedAssetCodec.Mode.NONE));
                    written.put(key, new Made(spelled, body));
                    if (before == null) {
                        fresh.add(key);
                    }
                }
            }
            planned[0] = writes.size();
            return writes;
        });
        if (planned[0] == 0 && !result.deferred()) {
            return;
        }
        if (result.failed()) {
            return;
        }
        if (result.deferred()) {
            // Never on the threads this runs on (none holds the read lock); kept honest should that change.
            result.completion().thenRun(() -> commit(map, written, fresh));
            return;
        }
        commit(map, written, fresh);
    }

    /** Record each written stat the store now holds; name any it refused, and any made after boot. */
    private static void commit(@Nonnull IndexedLookupTableAssetMap<String, EntityStatType> map,
            @Nonnull Map<String, Made> written, @Nonnull Set<String> fresh) {
        List<String> added = new ArrayList<>();
        List<String> refused = new ArrayList<>();
        synchronized (LOCK) {
            for (Map.Entry<String, Made> made : written.entrySet()) {
                if (map.getIndex(made.getValue().statId()) < 0) {
                    refused.add(made.getValue().statId());
                    continue;
                }
                MADE.put(made.getKey(), made.getValue());
                if (fresh.contains(made.getKey())) {
                    added.add(made.getValue().statId());
                }
            }
        }
        if (!refused.isEmpty()) {
            SafeLog.warn("[" + LOG_TAG + "] the stat store refused " + refused.size() + " track gain stat(s), tried "
                    + "again at the next track fold: " + String.join(", ", refused));
        }
        if (!added.isEmpty() && booted) {
            SafeLog.info("[" + LOG_TAG + "] made the gain stat of " + added.size() + " track(s) that arrived after "
                    + "boot: " + String.join(", ", added));
            TrackGainStatLabels.rebuild();
        }
    }

    /** The boot line: how many gain stats were made and for which tracks, and which a pack's file holds. */
    private static void logSummary() {
        List<String> made = made();
        List<String> filed = leftToFiles();
        StringBuilder line = new StringBuilder("[").append(LOG_TAG).append("] ").append(made.size())
                .append(" track gain stats made (").append(TrackGainStats.STAT_PREFIX).append("<Track>), one for each of: ");
        List<String> tracks = new ArrayList<>(made.size());
        for (String statId : made) {
            tracks.add(statId.substring(TrackGainStats.STAT_PREFIX.length()));
        }
        line.append(String.join(", ", tracks));
        if (!filed.isEmpty()) {
            line.append("; left to a pack's own stat file: ").append(String.join(", ", filed));
        }
        SafeLog.info(line.toString());
        booted = true;
        TrackGainStatLabels.rebuild();
    }

    /**
     * Every track the track stores hold, switched on or off, that is no derived reading, by id as filed; the stat each
     * one's own is shown as goes into {@code shown}, by that stat's lower-cased id.
     */
    @Nonnull
    private static List<String> trackIds(@Nonnull Map<String, String> shown) {
        List<String> out = new ArrayList<>();
        for (TrackAsset track : TrackConfig.getInstance().all().values()) {
            if (track == null || track.isDerived() || track.getId() == null) {
                continue;
            }
            warnIfUnsafe(track.getId());
            out.add(track.getId());
            String like = shownAs(track);
            if (like != null) {
                shown.put(TrackGainStats.statFor(track.getId()).toLowerCase(Locale.ROOT), like);
            }
        }
        return out;
    }

    /**
     * Every id each module's roster answers now, the stat its module shows it as into {@code shown} where no track said;
     * a roster that throws adds nothing, warned.
     */
    @Nonnull
    private static List<String> rosterIds(@Nonnull Map<String, String> shown) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Roster> roster : new TreeMap<>(ROSTERS).entrySet()) {
            try {
                Collection<String> ids = roster.getValue().ids().get();
                if (ids == null) {
                    continue;
                }
                for (String id : ids) {
                    if (id != null && !id.isBlank()) {
                        warnIfUnsafe(id);
                        out.add(id.trim());
                        shown.putIfAbsent(TrackGainStats.statFor(id).toLowerCase(Locale.ROOT),
                                roster.getValue().shownAs());
                    }
                }
            } catch (Throwable t) {
                SafeLog.warn("[" + LOG_TAG + "] the gain stat roster '" + roster.getKey() + "' failed, so it adds "
                        + "nothing: " + t.getMessage());
            }
        }
        return out;
    }

    private static void warnIfUnsafe(@Nonnull String trackId) {
        if (TrackAsset.usableId(trackId) && statIdOf(trackId) == null && WARNED.add(trackId)) {
            SafeLog.warn("[" + LOG_TAG + "] the track '" + trackId + "' gets no gain stat of its own: a stat id may hold "
                    + "only letters, digits, _ and -, so its gains read TrackGain and its category's stat alone. Rename "
                    + "its file to give it one.");
        }
    }

    /** {@code ids} trimmed, each once, sorted without regard to case then by spelling, so input order never counts. */
    @Nonnull
    private static List<String> sortedSpellings(@Nonnull Collection<String> ids) {
        TreeSet<String> sorted = new TreeSet<>((a, b) -> {
            int folded = a.compareToIgnoreCase(b);
            return folded != 0 ? folded : a.compareTo(b);
        });
        for (String id : ids) {
            if (id != null && !id.isBlank()) {
                sorted.add(id.trim());
            }
        }
        return new ArrayList<>(sorted);
    }
}
