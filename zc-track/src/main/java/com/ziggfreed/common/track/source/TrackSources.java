package com.ziggfreed.common.track.source;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntSupplier;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.loot.diminish.DiminishSpec;
import com.ziggfreed.common.match.MomentTable;
import com.ziggfreed.common.match.When;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.asset.TrackConfig;
import com.ziggfreed.common.track.gain.TrackSettingsAsset;

/**
 * Every track source folded into one table per track ({@link MomentTable}, zc-core), and the index a produced
 * moment is answered through: the kinds some source listens for, and per kind the tracks whose table has a row for
 * it. Built on the first ask after a source or track fold ({@link #invalidate}), in sorted id order, so two files
 * writing one pattern for one moment resolve to the one whose id sorts last.
 *
 * <p><b>Groups and routes.</b> A source competing in an exclusive group folds into the group's table, across tracks
 * ({@link #groupTable}: the most specific row the player has reached pays alone), a routed source into its route's
 * ({@link #routeTable}: paid onto the tracks the route names); a source answering several kinds
 * ({@code AlsoKinds}) folds its rows under each. A source naming a consumer's own climb ({@link OwnClimbs}) folds as a
 * track's would.
 *
 * <p><b>What it costs when nothing listens.</b> {@link #listens} is one lookup in a map of the kinds some source
 * names; the reaction ({@link TrackSourceReactions}) asks it before reading anything off the moment.
 *
 * <p><b>Summed kinds.</b> A kind fired many times a second ({@link #batches}: {@code DEAL_DAMAGE}, {@code HEAL_GIVEN},
 * {@code SPRINT_DISTANCE} and {@code SWIM_DISTANCE}, plus any {@link #batchKind} adds) is summed per player and
 * track and paid once a tick ({@link SourceBatch}), the same totals as one gain a moment, so the gain pipeline and
 * {@code ZigTrackChangedEvent} run once per batch.
 */
public final class TrackSources {

    /** The damage a player deals a creature: the kind zc's damage producer fires for every credited hit. */
    public static final String DEAL_DAMAGE = "DEAL_DAMAGE";

    /**
     * A heal a player gives themselves or an ally: the kind zc's heal producer fires, Target {@value #HEAL_SELF} or
     * {@value #HEAL_PLAYER}, Qualifier the heal's source (the track or skill it names), its amount the health it
     * restored out of the healed player's recent creature damage.
     */
    public static final String HEAL_GIVEN = "HEAL_GIVEN";

    /** A {@value #HEAL_GIVEN} moment's Target for a heal on oneself. */
    public static final String HEAL_SELF = "Self";

    /** A {@value #HEAL_GIVEN} moment's Target for a heal on an allied player. */
    public static final String HEAL_PLAYER = "Player";

    /** What every gain a source pays is labelled with, before the source's id. */
    public static final String SOURCE_PREFIX = "tracksource:";

    private static final Set<String> BATCHED = ConcurrentHashMap.newKeySet();

    private static final AtomicInteger GENERATION = new AtomicInteger();

    static {
        BATCHED.add(DEAL_DAMAGE);
        BATCHED.add(HEAL_GIVEN);
        BATCHED.add("SPRINT_DISTANCE");
        BATCHED.add("SWIM_DISTANCE");
    }

    /**
     * What one row pays, folded: the source it came from, the track it pays onto, its row, and the source's own
     * knobs.
     *
     * @param sourceId  the source's id, lower-cased
     * @param trackId   the track's id as its file spells it
     * @param label     what the gain is labelled with ({@value #SOURCE_PREFIX} and the source id)
     * @param row       what it pays and the level it waits for
     * @param requires  the source's live {@code Requires}, or null
     * @param diminish  the source's diminishing returns, or null
     * @param skipSpawned whether a spawner's mob pays nothing
     * @param standSeconds how long a placement's block must stand before it pays, 0 for at once
     */
    public record Paid(@Nonnull String sourceId, @Nonnull String trackId, @Nonnull String label,
                       @Nonnull SourceRow row, @Nullable GateSpec requires, @Nullable DiminishSpec diminish,
                       boolean skipSpawned, int standSeconds) {

        /** A row paying at once (no stand time). */
        public Paid(@Nonnull String sourceId, @Nonnull String trackId, @Nonnull String label,
                @Nonnull SourceRow row, @Nullable GateSpec requires, @Nullable DiminishSpec diminish,
                boolean skipSpawned) {
            this(sourceId, trackId, label, row, requires, diminish, skipSpawned, 0);
        }
    }

    /**
     * The soft gate (R609): the first of {@code ladder} (most specific first) whose row's {@code Level} the player's
     * current climb has reached, or null when none has. {@code level} is asked at most once, and only when a row
     * waits for a level above 1, so a table with no gated row never reads the track. Pure.
     */
    @Nullable
    public static Paid reached(@Nonnull List<Paid> ladder, @Nonnull IntSupplier level) {
        int read = -1;
        for (Paid paid : ladder) {
            if (paid.row().level() <= 1) {
                return paid;
            }
            if (read < 0) {
                read = Math.max(1, level.getAsInt());
            }
            if (paid.row().reachedAt(read)) {
                return paid;
            }
        }
        return null;
    }

    /**
     * What a table answers for: one track's own rows, an exclusive group's rows across every track (the most specific
     * row the player has reached among them pays, alone), or a route's rows (paid onto each track the route names).
     */
    enum Shape {
        TRACK, GROUP, ROUTE
    }

    /**
     * One table, for the moments of one kind: its shape and the id it is kept under (a track id as its file spells
     * it, a group id, a route id).
     */
    record TrackTable(@Nonnull Shape shape, @Nonnull String id, @Nonnull MomentTable<Paid> table) {
    }

    /** One fold: per kind the tables listening, and each table by its shape and lower-cased id. */
    record Folded(@Nonnull Map<String, List<TrackTable>> byKind, @Nonnull Map<String, MomentTable<Paid>> byTrack,
                  @Nonnull Map<String, MomentTable<Paid>> byGroup, @Nonnull Map<String, MomentTable<Paid>> byRoute) {
    }

    @Nullable private static volatile Folded folded;

    private TrackSources() {
    }

    /** Does some source listen for {@code kindId}? One lookup. */
    public static boolean listens(@Nullable String kindId) {
        return kindId != null && lookup(folded().byKind(), kindId) != null;
    }

    /** Is {@code kindId} summed per player and track and paid once a tick? */
    public static boolean batches(@Nullable String kindId) {
        if (kindId == null || BATCHED.contains(kindId)) {
            return kindId != null;
        }
        String kind = MomentTable.canonical(kindId) ? null : When.normalizeKind(kindId);
        return kind != null && BATCHED.contains(kind);
    }

    /** Sum {@code kindId}'s moments per player and track and pay them once a tick (a mod's own frequent kind). */
    public static void batchKind(@Nullable String kindId) {
        String kind = When.normalizeKind(kindId);
        if (kind != null) {
            BATCHED.add(kind);
        }
    }

    /**
     * {@code trackId}'s folded table (any case), or an empty one (an audit, an admin view): its own rows, without
     * those of its sources that compete in an exclusive group ({@link #groupTable}) or pay through a route.
     */
    @Nonnull
    public static MomentTable<Paid> tableOf(@Nullable String trackId) {
        MomentTable<Paid> table = trackId == null ? null : folded().byTrack().get(TrackKey.normalize(trackId));
        return table == null ? MomentTable.empty() : table;
    }

    /**
     * The exclusive group {@code group}'s folded table (any case), or an empty one: every competing source's rows
     * across every track, each row's {@link Paid#trackId} the track it pays, two tracks' rows on one key kept apart
     * and the first source by id keeping a tie. A reader asking which track a moment would pay walks its ladder.
     */
    @Nonnull
    public static MomentTable<Paid> groupTable(@Nullable String group) {
        MomentTable<Paid> table = group == null ? null
                : folded().byGroup().get(group.trim().toLowerCase(Locale.ROOT));
        return table == null ? MomentTable.empty() : table;
    }

    /**
     * The route {@code route}'s folded table (any case), or an empty one: every source naming the route, its rows'
     * {@link Paid#trackId} blank (the route names the tracks per moment). A reader asking what a target would pay
     * through the route (a consumer pricing a hit off its kill rows) walks it.
     */
    @Nonnull
    public static MomentTable<Paid> routeTable(@Nullable String route) {
        MomentTable<Paid> table = route == null ? null
                : folded().byRoute().get(route.trim().toLowerCase(Locale.ROOT));
        return table == null ? MomentTable.empty() : table;
    }

    /**
     * A source or track folded: the next ask folds again. Taken under the fold's own lock, so a fold already in
     * flight finishes first and its table is dropped here, never stored after this (a stale table outliving the
     * reload).
     */
    public static void invalidate() {
        synchronized (TrackSources.class) {
            folded = null;
            GENERATION.incrementAndGet();
        }
    }

    /**
     * How many times the sources (or the tracks they pay onto) have folded since start. Only ever grows. A consumer
     * keeping a view of its own source files (a table it reads at its own moments) folds it into its epoch and builds
     * the view again when it moves, with no callback.
     */
    public static int generation() {
        return GENERATION.get();
    }

    /** The tracks with a row for {@code kindId}, or null when none has. */
    @Nullable
    static List<TrackTable> forKind(@Nonnull String kindId) {
        return lookup(folded().byKind(), kindId);
    }

    /**
     * {@code kindId}'s tables: one lookup, and a second through {@link When#normalizeKind} only for a kind not
     * already spelt as a producer fires it (upper case), so a moment no source names allocates nothing.
     */
    @Nullable
    private static List<TrackTable> lookup(@Nonnull Map<String, List<TrackTable>> byKind, @Nonnull String kindId) {
        if (byKind.isEmpty()) {
            return null;
        }
        List<TrackTable> tables = byKind.get(kindId);
        if (tables != null || MomentTable.canonical(kindId)) {
            return tables;
        }
        String kind = When.normalizeKind(kindId);
        return kind == null ? null : byKind.get(kind);
    }

    @Nonnull
    private static Folded folded() {
        Folded local = folded;
        if (local == null) {
            synchronized (TrackSources.class) {
                local = folded;
                if (local == null) {
                    local = fold(TrackSourceConfig.getInstance().all());
                    folded = local;
                }
            }
        }
        return local;
    }

    /**
     * Fold {@code sources}: enabled ones naming a kind and a switched-on track (or a consumer's own climb,
     * {@link OwnClimbs}) or a route, never a skeleton ({@code Abstract}), in sorted id order, each answering every kind it names ({@code When.Kind} and
     * {@code AlsoKinds}). A source competing in an exclusive group ({@link TrackSourceAsset#competesIn}, the server's
     * Track Settings deciding a source that writes no {@code EveryMatch}) folds into its group's table, keyed by its
     * track too so two tracks' rows on one key stay two rows; a routed source into its route's table; every other into
     * its track's.
     */
    @Nonnull
    static Folded fold(@Nonnull Map<String, TrackSourceAsset> sources) {
        return fold(sources, serverEveryMatch());
    }

    /** {@link #fold(Map)} with the server's {@code Sources.EveryMatch} given (a test). */
    @Nonnull
    static Folded fold(@Nonnull Map<String, TrackSourceAsset> sources, boolean serverEveryMatch) {
        List<String> ids = new ArrayList<>(sources.keySet());
        Collections.sort(ids);
        Map<String, List<MomentTable.Row<Paid>>> rowsByTrack = new LinkedHashMap<>();
        Map<String, List<MomentTable.Row<Paid>>> rowsByGroup = new LinkedHashMap<>();
        Map<String, List<MomentTable.Row<Paid>>> rowsByRoute = new LinkedHashMap<>();
        Map<String, String> spelling = new LinkedHashMap<>();
        for (String id : ids) {
            TrackSourceAsset source = sources.get(id);
            When when = source == null ? null : source.when();
            List<String> kinds = source == null ? List.of() : source.kindIds();
            if (source == null || !source.isEnabled() || source.isAbstract() || when == null || kinds.isEmpty()) {
                continue;
            }
            String label = SOURCE_PREFIX + id;
            String route = source.route();
            String trackId;
            List<MomentTable.Row<Paid>> rows;
            String scope;
            if (route != null) {
                trackId = "";
                scope = "";
                String key = route.toLowerCase(Locale.ROOT);
                spelling.putIfAbsent("r:" + key, route);
                rows = rowsByRoute.computeIfAbsent(key, k -> new ArrayList<>());
            } else {
                trackId = trackIdOf(source.trackId());
                if (trackId == null) {
                    continue;
                }
                String group = source.competesIn(serverEveryMatch);
                if (group != null) {
                    String key = group.toLowerCase(Locale.ROOT);
                    spelling.putIfAbsent("g:" + key, group);
                    rows = rowsByGroup.computeIfAbsent(key, k -> new ArrayList<>());
                    scope = TrackKey.normalize(trackId) + '|';
                } else {
                    String key = TrackKey.normalize(trackId);
                    spelling.putIfAbsent("t:" + key, trackId);
                    rows = rowsByTrack.computeIfAbsent(key, k -> new ArrayList<>());
                    scope = "";
                }
            }
            SourceRow base = source.baseRow();
            for (String kind : kinds) {
                if (base != null) {
                    add(rows, MomentTable.Row.of(kind, when.match(), when.qualifier(),
                            paid(id, trackId, label, base, source)), scope);
                }
                for (Map.Entry<String, SourceRow> row : source.rows().entrySet()) {
                    if (row.getValue() != null) {
                        add(rows, MomentTable.Row.of(kind, row.getKey(), when.qualifier(),
                                paid(id, trackId, label, row.getValue().withDefaultMax(source.max()), source)), scope);
                    }
                }
            }
        }
        Map<String, List<TrackTable>> byKind = new LinkedHashMap<>();
        Map<String, MomentTable<Paid>> byTrack = tables(rowsByTrack, Shape.TRACK, "t:", spelling, byKind);
        Map<String, MomentTable<Paid>> byGroup = tables(rowsByGroup, Shape.GROUP, "g:", spelling, byKind);
        Map<String, MomentTable<Paid>> byRoute = tables(rowsByRoute, Shape.ROUTE, "r:", spelling, byKind);
        Map<String, List<TrackTable>> frozen = new LinkedHashMap<>();
        byKind.forEach((kind, tables) -> frozen.put(kind, List.copyOf(tables)));
        return new Folded(Collections.unmodifiableMap(frozen), byTrack, byGroup, byRoute);
    }

    /** {@code row} into {@code rows}, its fold key scoped by {@code scope} (a group's track; blank for none). */
    private static void add(@Nonnull List<MomentTable.Row<Paid>> rows, @Nullable MomentTable.Row<Paid> row,
            @Nonnull String scope) {
        if (row == null) {
            return;
        }
        rows.add(scope.isEmpty() ? row
                : new MomentTable.Row<>(row.kindId(), row.match(), row.qualifier(), scope + row.foldKey(), row.entry()));
    }

    /** Each id's rows folded into a table of {@code shape}, listed under every kind it answers. */
    @Nonnull
    private static Map<String, MomentTable<Paid>> tables(@Nonnull Map<String, List<MomentTable.Row<Paid>>> rowsById,
            @Nonnull Shape shape, @Nonnull String prefix, @Nonnull Map<String, String> spelling,
            @Nonnull Map<String, List<TrackTable>> byKind) {
        Map<String, MomentTable<Paid>> out = new LinkedHashMap<>();
        for (Map.Entry<String, List<MomentTable.Row<Paid>>> e : rowsById.entrySet()) {
            MomentTable<Paid> table = MomentTable.fold(e.getValue());
            if (table.size() == 0) {
                continue;
            }
            out.put(e.getKey(), table);
            TrackTable listed = new TrackTable(shape, spelling.getOrDefault(prefix + e.getKey(), e.getKey()), table);
            for (String kind : table.kinds()) {
                byKind.computeIfAbsent(kind, k -> new ArrayList<>()).add(listed);
            }
        }
        return Collections.unmodifiableMap(out);
    }

    /**
     * The id a source's {@code Track} pays onto: a switched-on track's id as its file spells it, else the id as
     * written when a consumer keeps it as a climb of its own ({@link OwnClimbs}), else null (the source pays nothing).
     */
    @Nullable
    public static String trackIdOf(@Nullable String written) {
        if (written == null || written.isBlank()) {
            return null;
        }
        TrackAsset track = TrackConfig.getInstance().live(written);
        if (track != null) {
            return track.getId();
        }
        return OwnClimbs.keeps(written) ? written.trim() : null;
    }

    /** The server's {@code Sources.EveryMatch}: false (only the best match in a group pays) when unread. */
    private static boolean serverEveryMatch() {
        try {
            return TrackSettingsAsset.Config.getInstance().settings().everyMatch();
        } catch (Throwable t) {
            return false;
        }
    }

    @Nonnull
    private static Paid paid(@Nonnull String id, @Nonnull String trackId, @Nonnull String label,
            @Nonnull SourceRow row, @Nonnull TrackSourceAsset source) {
        return new Paid(id, trackId, label, row, source.liveRequires(), source.diminish(),
                source.skipsSpawnerMobs(), source.standSeconds());
    }
}
