package com.ziggfreed.common.track.source;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.asset.KindSelectorCodec;
import com.ziggfreed.common.codec.InheritMapCodec;
import com.ziggfreed.common.loot.diminish.DiminishSpec;
import com.ziggfreed.common.match.When;
import com.ziggfreed.common.progress.asset.ObjectiveKindPicks;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.track.asset.TrackAsset;

/**
 * What a moment pays onto a track, at {@code Server/ZiggfreedCommon/TrackSources/<Id>.json}: a store of its own, so
 * any pack adds rows to anyone's track. The file name is the id; prefix it with your pack's own prefix, since two
 * packs' files with one name are one file.
 *
 * <pre>{@code
 * { "Track": "Your_Mining",
 *   "When": { "Kind": "BREAK_BLOCK" },
 *   "Rows": { "Ore_Iron*": { "Xp": 50, "Level": 10 }, "Ore_*": 6, "Rock_*": 3 } }
 *
 * { "Track": "Your_Swords",
 *   "When": { "Kind": "DEAL_DAMAGE", "Qualifier": "ItemTag:Family=Sword" },
 *   "PerAmount": 1 }
 *
 * { "Track": "Your_Hunting",
 *   "When": { "Kind": "KILL_ENTITY" },
 *   "Rows": { "Goblin_Boss": 200, "NpcGroup:Goblin": 20, "*": 5 } }
 * }</pre>
 *
 * <p>{@code When} names the moment (an objective kind id), and optionally a {@code Qualifier} every row asks of it
 * (a hit's weapon); each {@code Rows} key is zc-core's {@code MatchKey} over the moment's target (the block, mob or
 * item): a name pattern, or a set its own asset puts it in ({@code ItemTag:}, {@code BlockFamily:},
 * {@code NpcGroup:}), which ranks under every pattern and over {@code *}, so a named id still beats its set. The
 * top-level {@code Xp}, {@code PerAmount} and {@code PerMaxHealth} are a row of their own at {@code When.Match}
 * ({@code *} unwritten), held at the top-level {@code Max}, which also caps every row writing no {@code Max} of its
 * own ({@code { "When": { "Kind": "KILL_ENTITY" }, "PerMaxHealth": 1, "Max": 500 }} pays a kill its creature's
 * health, at most 500),
 * which a more specific row beats. Every source on one track shares one table: for each moment the most specific
 * matching row the player's level has reached pays ({@code MomentTable}; a row's {@code Level} is a soft gate, and
 * two files writing one pattern for one moment are one row, the later file by id winning it). A server owner
 * retunes a source by id in {@code mods/ziggfreedcommon/track-sources.json}.
 *
 * <p>The anti-abuse knobs are off until written: {@code Diminish} (zc-loot's {@link DiminishSpec}, counted per
 * player and source in its window, or per the value its {@code Key} names, {@link DiminishKeyAsset}, kept in memory)
 * scales every moment it pays, {@code SkipSpawnerMobs} pays nothing for a mob a spawn marker, a spawn beacon or an
 * item (a spawn egg, {@link ItemSpawnedMobs}) stood up, and {@code StandSeconds} pays a placement only once its block
 * has stood that long ({@link SourceStands}). A top-level {@code Requires} follows the mod gate (a plain mod-presence
 * check keeps the file out where that mod is missing) and asks the rest of the player at each moment.
 *
 * <pre>{@code
 * { "Track": "Your_Building", "When": { "Kind": "PLACE_BLOCK" }, "Rows": { "*": 8 },
 *   "StandSeconds": 60, "Diminish": { "Steps": [1, 0], "Window": "Daily", "Key": "Position" } }
 * }</pre>
 *
 * <p>Who a moment pays, beyond one source on one track: {@code AlsoKinds} answers more moments with the same rows
 * (a crop picked by hand as well as a block broken), one table and one diminishing count; {@code Exclusive} names a
 * group of sources (any track) that share each moment, so only the most specific row among them that the player has
 * reached pays (one skill per block), unless the source or the server's Track Settings say every match pays
 * ({@code EveryMatch}); and {@code Route} pays the tracks a mod names for each moment ({@link TrackRoutes}: the skill
 * a weapon trains, for a kill) in place of one {@code Track}.
 *
 * <p>A roster of like sources (one per member of a set: the same moment, rate and knobs, a member's own track and
 * rows) is one {@link TrackSourceGeneratorAsset} over a skeleton ({@code Abstract}: inherited from, never paid, never
 * listed), not a file per member; a generated source is an ordinary source an owner retunes by its id.
 */
public final class TrackSourceAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, TrackSourceAsset>> {

    /** The store's content path. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/TrackSources";

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable protected Boolean skeleton;
    @Nullable protected Boolean enabled;
    @Nullable protected String track;
    @Nullable protected When when;
    @Nullable protected Double xp;
    @Nullable protected Double perAmount;
    @Nullable protected Double perMaxHealth;
    @Nullable protected Double max;
    @Nullable protected Double minutes;
    @Nullable protected Double minutesPerAmount;
    @Nullable protected Map<String, SourceRow> rows;
    @Nullable protected GateSpec requires;
    @Nullable protected DiminishSpec diminish;
    @Nullable protected Boolean skipSpawnerMobs;
    @Nullable protected Integer standSeconds;
    @Nullable protected String[] alsoKinds;
    @Nullable protected String exclusive;
    @Nullable protected Boolean everyMatch;
    @Nullable protected String route;

    /** The live part of the {@code Requires} block, lifted once per instance ({@link StoreGates#live}). */
    @Nullable private volatile GateSpec[] live;

    /**
     * The {@code When} group as a source writes it: zc-core's {@link When#CODEC}, whose {@code Kind} picks, in the
     * Asset Editor, the suggestions its {@code Match} offers (the kind file's {@code Pick}: block ids for a
     * break, NPC roles for a kill), every pattern and set key still typeable.
     */
    private static final KindSelectorCodec<When> WHEN = ObjectiveKindPicks.selector(When.CODEC, "Kind",
            ObjectiveKindPicks::answerableKindIds, List.of("Match"), List.of());

    public static final AssetBuilderCodec<String, TrackSourceAsset> CODEC = AssetBuilderCodec.builder(
                    TrackSourceAsset.class,
                    TrackSourceAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id,
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .append(new KeyedCodec<>("Abstract", Codec.BOOLEAN, false),
                    (a, v) -> a.skeleton = v, a -> a.skeleton)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("True makes this file a skeleton other sources inherit from (their Parent, or a source "
                    + "generator's Base), never a source itself: it pays nothing, no audit weighs it and no owner "
                    + "screen lists it. Not inherited, so a source under a skeleton is a real source. False when "
                    + "unauthored.").add()
            .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled, (a, p) -> a.enabled = p.enabled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Whether this source pays. Unauthored means true; false keeps the file and pays "
                    + "nothing, which lets another file's broader pattern pay those moments again.").add()
            .appendInherited(new KeyedCodec<>("Track", Codec.STRING, false),
                    (a, v) -> a.track = v, a -> a.track, (a, p) -> a.track = p.track)
            .metadata(EditorSchema.assetRef(TrackAsset.class))
            .documentation("The track this source pays onto, by id (any pack's track). A source naming no track, "
                    + "or one this server does not have, pays nothing.").add()
            .appendInherited(new KeyedCodec<>("When", WHEN, false),
                    (a, v) -> a.when = v, a -> a.when, (a, p) -> a.when = p.when)
            .documentation("Which moment pays: its Kind (BREAK_BLOCK, KILL_ENTITY, PICKUP_ITEM, DEAL_DAMAGE, ...), "
                    + "a Qualifier every row asks of it (DEAL_DAMAGE's is the weapon that hit, by name or by "
                    + "\"ItemTag:Family=Sword\"), and a Match naming the targets the top-level Xp and PerAmount pay "
                    + "for, written as a Rows key is. A source naming no Kind pays nothing.").add()
            .appendInherited(new KeyedCodec<>("Xp", Codec.DOUBLE, false),
                    (a, v) -> a.xp = v, a -> a.xp, (a, p) -> a.xp = p.xp)
            .documentation("What a moment When.Match covers pays, once per moment, when no more specific row "
                    + "does. Leave it out to pay only through Rows.").add()
            .appendInherited(new KeyedCodec<>("PerAmount", Codec.DOUBLE, false),
                    (a, v) -> a.perAmount = v, a -> a.perAmount, (a, p) -> a.perAmount = p.perAmount)
            .documentation("What each unit of a moment's amount pays for a moment When.Match covers, when no more "
                    + "specific row does: a hit's damage (capped at what the target had left), a distance, a "
                    + "craft's count.").add()
            .appendInherited(new KeyedCodec<>("PerMaxHealth", Codec.DOUBLE, false),
                    (a, v) -> a.perMaxHealth = v, a -> a.perMaxHealth, (a, p) -> a.perMaxHealth = p.perMaxHealth)
            .documentation("What each point of the target's maximum health pays for a moment When.Match covers, "
                    + "when no more specific row does: 1 on a KILL_ENTITY source pays every creature's whole health "
                    + "bar, so a tougher creature pays more with nothing written per creature.").add()
            .appendInherited(new KeyedCodec<>("Minutes", Codec.DOUBLE, false),
                    (a, v) -> a.minutes = v, a -> a.minutes, (a, p) -> a.minutes = p.minutes)
            .documentation("What a moment When.Match covers pays, as minutes of the track's Pace at the player's "
                    + "level, when no more specific row does: it rises with the skill instead of staying flat. "
                    + "Never beside Xp, PerAmount or PerMaxHealth.").add()
            .appendInherited(new KeyedCodec<>("MinutesPerAmount", Codec.DOUBLE, false),
                    (a, v) -> a.minutesPerAmount = v, a -> a.minutesPerAmount,
                    (a, p) -> a.minutesPerAmount = p.minutesPerAmount)
            .documentation("What each unit of a moment's amount pays, as minutes of the track's Pace at the "
                    + "player's level, for a moment When.Match covers. Never beside Xp, PerAmount or "
                    + "PerMaxHealth.").add()
            .appendInherited(new KeyedCodec<>("Max", Codec.DOUBLE, false),
                    (a, v) -> a.max = v, a -> a.max, (a, p) -> a.max = p.max)
            .documentation("The most one moment pays from any row of this source that writes no Max of its own: a "
                    + "cap that keeps a boss's health bar from paying a fortune. Leave it out, or write 0, for no "
                    + "limit.").add()
            .appendInherited(new KeyedCodec<>("Rows", new InheritMapCodec<>(SourceRow.NUMBER_OR_ROW), false),
                    (a, v) -> a.rows = v, a -> a.rows, (a, p) -> a.rows = p.rows)
            .documentation("What each target pays, by name pattern (\"Ore_Iron\" exactly, \"Ore_*\" starting with, "
                    + "\"*_Cracked\" ending with, \"*Gem*\" anywhere, \"*\" everything) or by what the target's own "
                    + "files say (\"ItemTag:Type=Ore\" an item, or a block's item, carrying that native tag, "
                    + "\"BlockFamily:Ore\" a block in that block family, \"NpcGroup:Goblin\" a creature in that NPC "
                    + "group): a number is the Xp, or a group with Xp, PerAmount and Level. The most specific key "
                    + "the player's level has reached pays: an exact name, then the pattern pinning down the most "
                    + "characters, then an ItemTag, BlockFamily or NpcGroup key, then \"*\". Case is ignored. Under "
                    + "Parent, rows merge by key.").add()
            .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                    (a, v) -> a.requires = v, a -> a.requires, (a, p) -> a.requires = p.requires)
            .documentation(StoreGates.DOCUMENTATION).add()
            .appendInherited(new KeyedCodec<>("Diminish", DiminishSpec.CODEC, false),
                    (a, v) -> a.diminish = v, a -> a.diminish, (a, p) -> a.diminish = p.diminish)
            .documentation("Diminishing returns on this source: each moment it pays counts once in the window, "
                    + "and pays at that step ({ \"Steps\": [1, 1, 0.5], \"Window\": \"Daily\" }); a rolling "
                    + "Window (\"10m\") counts only the last span, and a Key (\"Cell16\", \"Position\", \"Target\", "
                    + "\"Station\", \"Victim\") keeps a count per place, thing or victim rather than one for the "
                    + "whole source. Leave it out to pay every moment in full. Counts start over when the server "
                    + "restarts.").add()
            .appendInherited(new KeyedCodec<>("SkipSpawnerMobs", Codec.BOOLEAN, false),
                    (a, v) -> a.skipSpawnerMobs = v, a -> a.skipSpawnerMobs,
                    (a, p) -> a.skipSpawnerMobs = p.skipSpawnerMobs)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("True pays nothing for a mob a spawn marker, a spawn beacon or an item such as a spawn "
                    + "egg stood up (a mob farm), on a kill or a hit. Unauthored means false.").add()
            .appendInherited(new KeyedCodec<>("StandSeconds", Codec.INTEGER, false),
                    (a, v) -> a.standSeconds = v, a -> a.standSeconds, (a, p) -> a.standSeconds = p.standSeconds)
            .metadata(EditorSchema.defaultValue(0L))
            .documentation("For a placement: pay only once the placed block has stood this many seconds, still "
                    + "the same block and still the player's; one broken or swapped before then pays nothing, so "
                    + "placing and breaking a block over and over earns nothing. Only for a source of placements: "
                    + "a source whose moment takes its block away (a break) would never pay with it. A moment that "
                    + "names no block pays at once. 0 or unauthored pays at once.").add()
            .appendInherited(new KeyedCodec<>("AlsoKinds", Codec.STRING_ARRAY, false),
                    (a, v) -> a.alsoKinds = v, a -> a.alsoKinds, (a, p) -> a.alsoKinds = p.alsoKinds)
            .documentation("More moments this source answers with the same rows, as objective kind ids (a crop "
                    + "picked by hand, PICKUP_ITEM, beside a block broken, BREAK_BLOCK): one table, one diminishing "
                    + "count and one owner entry for all of them. Leave it out to answer When.Kind alone.").add()
            .appendInherited(new KeyedCodec<>("Exclusive", Codec.STRING, false),
                    (a, v) -> a.exclusive = v, a -> a.exclusive, (a, p) -> a.exclusive = p.exclusive)
            .documentation("A group of sources, on any track, that share each moment: only the most specific row "
                    + "among them that the player has reached pays, so a block two skills list trains one skill. "
                    + "Sources writing the same group compete; leave it out to pay beside every other source.").add()
            .appendInherited(new KeyedCodec<>("EveryMatch", Codec.BOOLEAN, false),
                    (a, v) -> a.everyMatch = v, a -> a.everyMatch, (a, p) -> a.everyMatch = p.everyMatch)
            .documentation("For a source in an Exclusive group: true pays its own match even when another source "
                    + "in the group matches the moment better; false pays only the best match in the group. "
                    + "Unauthored follows the server's Track Settings (Sources.EveryMatch).").add()
            .appendInherited(new KeyedCodec<>("Route", Codec.STRING, false),
                    (a, v) -> a.route = v, a -> a.route, (a, p) -> a.route = p.route)
            .documentation("Pays the tracks a mod names for each moment in place of one Track: the id of a route a "
                    + "mod registers (the skill a weapon trains, for a kill). A source naming a route no mod "
                    + "registered pays nothing; one writing Route pays no Track of its own.").add()
            .build();

    public TrackSourceAsset() {
    }

    /** Java-side factory (a test); sets the same fields the codec fills. */
    @Nonnull
    public static TrackSourceAsset of(@Nonnull String id, @Nullable String track, @Nullable When when,
            @Nullable Double xp, @Nullable Double perAmount, @Nullable Map<String, SourceRow> rows) {
        TrackSourceAsset asset = new TrackSourceAsset();
        asset.id = id;
        asset.track = track;
        asset.when = when;
        asset.xp = xp;
        asset.perAmount = perAmount;
        asset.rows = rows == null ? null : new LinkedHashMap<>(rows);
        return asset;
    }

    @Override
    public String getId() {
        return id;
    }

    /** True unless switched off. */
    public boolean isEnabled() {
        return enabled == null || enabled;
    }

    /** Is this file a skeleton ({@code Abstract}): inherited from, never a source itself? */
    public boolean isAbstract() {
        return Boolean.TRUE.equals(skeleton);
    }

    /**
     * Carry {@code below}'s {@code Abstract} onto this owner entry, decoded over it: an owner retunes a source's leaves,
     * never whether it is a skeleton (the leaf is not inherited, so the entry would otherwise read as a live source).
     */
    public void keepAbstractOf(@Nullable TrackSourceAsset below) {
        if (below != null && below.isAbstract()) {
            skeleton = Boolean.TRUE;
        }
    }

    /** The track id as written, trimmed, or null. */
    @Nullable
    public String trackId() {
        return track == null || track.isBlank() ? null : track.trim();
    }

    /** The moment group, or null when the file writes none. */
    @Nullable
    public When when() {
        return when;
    }

    /**
     * The row the top-level Xp, PerAmount and PerMaxHealth make at {@code When.Match}, held at the top-level Max, or
     * null when none of the three is written.
     */
    @Nullable
    public SourceRow baseRow() {
        if (xp == null && perAmount == null && perMaxHealth == null && minutes == null && minutesPerAmount == null) {
            return null;
        }
        SourceRow flat = SourceRow.of(xp, perAmount, perMaxHealth, max, null);
        if (minutes == null && minutesPerAmount == null) {
            return flat;
        }
        // A base row writing both kinds keeps both, so the audit can name it; it reads as its flat leaves.
        return SourceRow.merged(flat, minutes, minutesPerAmount);
    }

    /** The rows as written, by pattern, or an empty map. */
    @Nonnull
    public Map<String, SourceRow> rows() {
        return rows == null ? Map.of() : rows;
    }

    /** The cap every row writing no Max of its own pays at most, as written, or null for none. */
    @Nullable
    public Double max() {
        return max;
    }

    /** The diminishing returns, or null for none. */
    @Nullable
    public DiminishSpec diminish() {
        return diminish;
    }

    /** Does this source pay nothing for a spawn marker's, a spawn beacon's or an item's mob? */
    public boolean skipsSpawnerMobs() {
        return Boolean.TRUE.equals(skipSpawnerMobs);
    }

    /** How long a placement's block must stand before this source pays it, in seconds; 0 pays at once. */
    public int standSeconds() {
        return standSeconds == null ? 0 : Math.max(0, standSeconds);
    }

    /** The top-level {@code Requires}, or null when none is written. */
    @Nullable
    public GateSpec requires() {
        return requires;
    }

    /**
     * Every moment kind this source answers, as objective kind ids ({@link When#normalizeKind}): {@code When.Kind}
     * first, then each of {@code AlsoKinds} in written order, blanks and repeats left out; empty when it names none.
     */
    @Nonnull
    public List<String> kindIds() {
        List<String> out = new ArrayList<>(1 + (alsoKinds == null ? 0 : alsoKinds.length));
        String first = when == null ? null : when.kindId();
        if (first != null) {
            out.add(first);
        }
        if (alsoKinds != null) {
            for (String kind : alsoKinds) {
                String id = When.normalizeKind(kind);
                if (id != null && !out.contains(id)) {
                    out.add(id);
                }
            }
        }
        return out;
    }

    /** The {@code AlsoKinds} as written (a copy), or an empty array. */
    @Nonnull
    public String[] alsoKinds() {
        return alsoKinds == null ? new String[0] : alsoKinds.clone();
    }

    /** The exclusive group as written, trimmed, or null for none. */
    @Nullable
    public String exclusive() {
        return exclusive == null || exclusive.isBlank() ? null : exclusive.trim();
    }

    /** The source's own {@code EveryMatch}, or null when it writes none (the server's Track Settings decide). */
    @Nullable
    public Boolean everyMatch() {
        return everyMatch;
    }

    /** The route id as written, trimmed, or null when the source pays its {@code Track}. */
    @Nullable
    public String route() {
        return route == null || route.isBlank() ? null : route.trim();
    }

    /**
     * The group this source competes in for each moment, or null when it pays beside every other source: its
     * {@code Exclusive}, unless it pays every match ({@code EveryMatch}, else {@code serverEveryMatch}). A routed
     * source never competes.
     */
    @Nullable
    public String competesIn(boolean serverEveryMatch) {
        String group = exclusive();
        if (group == null || route() != null) {
            return null;
        }
        boolean every = everyMatch != null ? everyMatch : serverEveryMatch;
        return every ? null : group;
    }

    /**
     * A copy of {@code from} under {@code id} to change before it is folded: what a consumer hands
     * {@link TrackSourceConfig#contributor} (its older files' rows over a pack's source). Every leaf is copied; the
     * setters change one each.
     */
    @Nonnull
    public static Copy copyOf(@Nonnull TrackSourceAsset from, @Nonnull String id) {
        TrackSourceAsset asset = new TrackSourceAsset();
        asset.id = id;
        asset.data = from.data;
        asset.skeleton = from.skeleton;
        asset.enabled = from.enabled;
        asset.track = from.track;
        asset.when = from.when;
        asset.xp = from.xp;
        asset.perAmount = from.perAmount;
        asset.perMaxHealth = from.perMaxHealth;
        asset.max = from.max;
        asset.minutes = from.minutes;
        asset.minutesPerAmount = from.minutesPerAmount;
        asset.rows = from.rows == null ? null : new LinkedHashMap<>(from.rows);
        asset.requires = from.requires;
        asset.diminish = from.diminish;
        asset.skipSpawnerMobs = from.skipSpawnerMobs;
        asset.standSeconds = from.standSeconds;
        asset.alsoKinds = from.alsoKinds == null ? null : from.alsoKinds.clone();
        asset.exclusive = from.exclusive;
        asset.everyMatch = from.everyMatch;
        asset.route = from.route;
        return new Copy(asset);
    }

    /** A source being copied ({@link #copyOf}); {@link #build} hands it over. */
    public static final class Copy {

        @Nonnull private final TrackSourceAsset asset;

        private Copy(@Nonnull TrackSourceAsset asset) {
            this.asset = asset;
        }

        /** Switch it on or off. */
        @Nonnull
        public Copy enabled(boolean on) {
            asset.enabled = on;
            return this;
        }

        /** Pay onto {@code track} (null for none). */
        @Nonnull
        public Copy track(@Nullable String track) {
            asset.track = track;
            return this;
        }

        /** Answer {@code when}. */
        @Nonnull
        public Copy when(@Nullable When when) {
            asset.when = when;
            return this;
        }

        /** Answer these kinds too (null for none). */
        @Nonnull
        public Copy alsoKinds(@Nullable List<String> kinds) {
            asset.alsoKinds = kinds == null || kinds.isEmpty() ? null : kinds.toArray(new String[0]);
            return this;
        }

        /** Its rows, whole (null for none). */
        @Nonnull
        public Copy rows(@Nullable Map<String, SourceRow> rows) {
            asset.rows = rows == null ? null : new LinkedHashMap<>(rows);
            return this;
        }

        /** Its top-level row: Xp, PerAmount and PerMaxHealth (each null to leave it unauthored). */
        @Nonnull
        public Copy base(@Nullable Double xp, @Nullable Double perAmount, @Nullable Double perMaxHealth) {
            asset.xp = xp;
            asset.perAmount = perAmount;
            asset.perMaxHealth = perMaxHealth;
            return this;
        }

        /** Compete in {@code group} (null for none). */
        @Nonnull
        public Copy exclusive(@Nullable String group) {
            asset.exclusive = group;
            return this;
        }

        /** Pay through the route {@code route} (null for its Track). */
        @Nonnull
        public Copy route(@Nullable String route) {
            asset.route = route;
            return this;
        }

        /** The copy. */
        @Nonnull
        public TrackSourceAsset build() {
            return asset;
        }
    }

    /** The part of {@link #requires()} asked of the player at each moment, lifted once; null when nothing is. */
    @Nullable
    public GateSpec liveRequires() {
        GateSpec[] held = live;
        if (held == null) {
            held = new GateSpec[] {StoreGates.live(requires)};
            live = held;
        }
        return held[0];
    }
}
