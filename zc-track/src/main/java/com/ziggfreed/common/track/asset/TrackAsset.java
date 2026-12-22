package com.ziggfreed.common.track.asset;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.codec.InheritKeyedArrayCodec;
import com.ziggfreed.common.codec.InheritMapCodec;
import com.ziggfreed.common.commerce.asset.CostAsset;
import com.ziggfreed.common.grant.BuiltInGrants;
import com.ziggfreed.common.grant.Grant;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.progress.asset.RewardEntryAsset;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.text.ContentTextAsset;
import com.ziggfreed.common.track.gain.GainFactors;
import com.ziggfreed.common.track.gain.TrackSettingsAsset;
import com.ziggfreed.common.ui.page.PlateComposition;
import com.ziggfreed.common.util.SafeLog;

/**
 * One track, at {@code Server/ZiggfreedCommon/Tracks/<Owner>/<Id>.json}: a named value a player climbs, read
 * as levels on a shared curve. The FILE NAME is the id (matched without regard to case; it may not contain
 * {@code @}, which a seasonal run's key reserves); the folders are the author's own grouping.
 *
 * <pre>{@code
 * { "Text": { "TitleKey": "yourmod.track.mining" },
 *   "Icon": "Tool_Pickaxe_Iron",
 *   "Category": "Gathering",
 *   "Curve": "Skill_Hybrid",
 *   "Cap": 200,
 *   "Mirror": { "Stat": "Yourmod_Level_Mining" },
 *   "Prestige": { "Ranks": 10 },
 *   "Unlocks": [ { "At": [ 25, 50, 75 ], "Rewards": [ { "Kind": "Item", "Params": { "Item": "Your_Cache" } } ] },
 *                { "Every": 15, "Rewards": [ { "Kind": "Yourmod_Point", "Params": { "Amount": 1 } } ] } ] }
 * }</pre>
 *
 * <p>A player's climb keeps its current value (with the fraction a gain left over), the best level they ever
 * reached and how often they prestiged. Every read of a level that gates content reads the best ever, so a
 * prestige, which resets only the current climb, never locks anything again. Each {@code Unlocks} row pays a
 * Claim the first time the best level reaches one of its levels, never twice. Every leaf is nullable and
 * inherited through {@code Parent}: {@code Unlocks} rows merge by their name ({@link Unlock#key()}), every group
 * merges leaf by leaf. The server owner retunes any of it in {@code mods/ziggfreedcommon/tracks.json}.
 */
public final class TrackAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, TrackAsset>> {

    /** The store's content path; the folders below it are the author's own grouping. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/Tracks";

    /** The character a track id may not contain: a seasonal run's key puts it between the track and the run. */
    public static final char RUN_SEPARATOR = '@';

    /** The prestige ranks a track allows when its Prestige group names none. */
    public static final int DEFAULT_PRESTIGE_RANKS = 10;

    /** The level the nth prestige needs is this plus n, unless a track's Prestige group says otherwise. */
    public static final int DEFAULT_PRESTIGE_BASE = 100;

    /**
     * What a prestiged climb earns on top of every gain, as a percent, unless its Prestige group says otherwise: none.
     * A consumer's own tracks write theirs (a skill's +10%, R642, is its own file's word).
     */
    public static final double DEFAULT_PRESTIGE_GAIN_PERCENT = 0.0;

    /** The sentence the Asset Editor shows beside a track's own {@code Requires}. */
    static final String REQUIRES_DOCUMENTATION = "What a player must meet for this track to be theirs, in the "
            + "Requires shape quests use, every condition read. A plain { \"Factor\": \"hytale:mod_installed\", "
            + "\"Param\": \"Group:Name\", \"Min\": 1 } keeps the track out entirely where that mod is not installed; "
            + "the rest is asked of the player each time the track would grow, and a player who does not meet it "
            + "gains nothing on it. Write Min 1 on a presence check.";

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable protected Boolean enabled;
    @Nullable protected ContentTextAsset text;
    @Nullable protected String icon;
    @Nullable protected PlateComposition plate;
    @Nullable protected String[] plateItems;
    @Nullable protected Integer order;
    @Nullable protected String category;
    @Nullable private GateSpec gate;
    @Nullable protected String curve;
    @Nullable protected Integer cap;
    @Nullable protected Points points;
    @Nullable protected Map<String, Branch> branches;
    @Nullable protected String[] starter;
    @Nullable protected Tree tree;
    @Nullable protected Loadouts loadouts;
    @Nullable protected Respec respec;
    @Nullable protected Mirror mirror;
    @Nullable protected Prestige prestige;
    @Nullable protected Unlock[] unlocks;
    @Nullable protected Gain gain;
    @Nullable protected Boolean pooled;
    @Nullable protected Derived derived;

    /** The live part of the {@code Requires} block, lifted once per instance ({@link StoreGates#live}). */
    @Nullable private volatile GateSpec[] live;

    static {
        // Points.Grants decodes the library's own grant kinds in any JVM, setup or none.
        BuiltInGrants.ensure();
    }

    /** The {@code Unlocks} field's codec: its rows merge by their name under Parent and in the owner file. */
    private static final InheritKeyedArrayCodec<Unlock> UNLOCKS_CODEC = new InheritKeyedArrayCodec<>(Unlock.CODEC,
            Unlock[]::new, Unlock::key, Unlock::over);

    public static final AssetBuilderCodec<String, TrackAsset> CODEC = AssetBuilderCodec.builder(
                    TrackAsset.class,
                    TrackAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id,
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled, (a, p) -> a.enabled = p.enabled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Whether this track exists on this server; unauthored means true. False makes it "
                    + "absent: its readings answer nothing, rewards naming it are refused and it pays nothing. "
                    + "What players already hold on it is kept.").add()
            .appendInherited(new KeyedCodec<>("Text", ContentTextAsset.CODEC, false),
                    (a, v) -> a.text = v, a -> a.text, (a, p) -> a.text = p.text)
            .documentation("What the track is called (TitleKey) and its description (FlavorKey), as "
                    + "localization keys in your own lang file. Without a TitleKey it is named by its id.").add()
            .appendInherited(new KeyedCodec<>("Icon", Codec.STRING, false),
                    (a, v) -> a.icon = v, a -> a.icon, (a, p) -> a.icon = p.icon)
            .metadata(EditorSchema.assetRef(Item.class))
            .documentation("The item whose picture stands for the track wherever it is shown, its rewards "
                    + "included.").add()
            .appendInherited(new KeyedCodec<>("Plate", PlateComposition.whole("track's Plate"), false),
                    (a, v) -> a.plate = v, a -> a.plate, (a, p) -> a.plate = p.plate)
            .documentation("The banner across the top of the track's page, made from pictures the game already "
                    + "has: a colour or a gradient, an optional glow and texture, and item or NPC pictures placed on "
                    + "the banner, the track's own picture drawn first. Leave it out for its category's Plate with "
                    + "the track's own pictures in its places (PlateItems), else those pictures on a plain plate in "
                    + "its category's colour. One piece: a layer that writes it replaces the inherited one whole.")
            .add()
            .appendInherited(new KeyedCodec<>("PlateItems", Codec.STRING_ARRAY, false),
                    (a, v) -> a.plateItems = v, a -> a.plateItems, (a, p) -> a.plateItems = p.plateItems)
            .metadata(EditorSchema.assetRef(Item.class))
            .documentation("The items pictured on the track's banner, in order: they take the places its Plate "
                    + "(else its category's) puts pictures, so tracks sharing a category's Plate each show their own. "
                    + "Fewer items than places draws fewer pictures; an item the server does not have is skipped. "
                    + "Leave it out to keep the pictures of a Plate the track writes itself; under its category's "
                    + "Plate the pictures are then read from the track: its branches' pictures, the items its "
                    + "sources name, then its own picture, and with none of those the category's.")
            .add()
            .appendInherited(new KeyedCodec<>("Order", Codec.INTEGER, false),
                    (a, v) -> a.order = v, a -> a.order, (a, p) -> a.order = p.order)
            .metadata(EditorSchema.defaultValue(0L))
            .documentation("Where the track sorts among the others: lower first, then by id.").add()
            .appendInherited(new KeyedCodec<>("Category", Codec.STRING, false),
                    (a, v) -> a.category = v, a -> a.category, (a, p) -> a.category = p.category)
            .metadata(EditorSchema.assetRef(TrackCategoryAsset.class))
            .documentation("The category the track sits in, by id (a file under "
                    + "Server/ZiggfreedCommon/TrackCategories): Combat, Gathering and Crafting ship with the "
                    + "library. Its Prestige.Build is this track's default.").add()
            .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                    (a, v) -> a.gate = v, a -> a.gate, (a, p) -> a.gate = p.gate)
            .documentation(REQUIRES_DOCUMENTATION).add()
            .appendInherited(new KeyedCodec<>("Curve", Codec.STRING, false),
                    (a, v) -> a.curve = v, a -> a.curve, (a, p) -> a.curve = p.curve)
            .metadata(EditorSchema.assetRef(TrackCurveAsset.class))
            .documentation("The curve that turns this track's value into levels, by id (a file under "
                    + "Server/ZiggfreedCommon/TrackCurves); tracks share one. Skill_Hybrid ships with the library. "
                    + "A track whose curve is not loaded answers nothing.").add()
            .appendInherited(new KeyedCodec<>("Cap", Codec.INTEGER, false),
                    (a, v) -> a.cap = v, a -> a.cap, (a, p) -> a.cap = p.cap)
            .documentation("The highest level a player can reach: a gain past it stops at its start. Leave it out "
                    + "to climb the whole curve (and its Beyond, without end).").add()
            .appendInherited(new KeyedCodec<>("Points", Points.CODEC, false),
                    (a, v) -> a.points = v, a -> a.points, (a, p) -> a.points = p.points)
            .documentation("Points a player earns to spend on this track's picks as it levels. Leave it out for "
                    + "a track whose picks cost no points.").add()
            .appendInherited(new KeyedCodec<>("Branches", new InheritMapCodec<>(Branch.CODEC), false),
                    (a, v) -> a.branches = v, a -> a.branches, (a, p) -> a.branches = p.branches)
            .documentation("The branches of this track's tree, by id: what each is called and where it sorts. A "
                    + "pick names its branch in its own Branch, and a row's Requires opens on the points spent in "
                    + "it (the ziggfreedcommon:track_branch_spent reading, Param <Track>:<Branch>). Merges branch by "
                    + "branch under Parent and in the owner file.").add()
            .appendInherited(new KeyedCodec<>("Starter", Codec.STRING_ARRAY, false),
                    (a, v) -> a.starter = v, a -> a.starter, (a, p) -> a.starter = p.starter)
            .documentation("The starter build: pick ids in the order they are spent, a pick written again for each "
                    + "further rank. Read by a one-time claim of points a player earned before the tree existed, and "
                    + "offered at a trainer teaching the track as its suggested build, which spends what of it the "
                    + "player has not taken yet.").add()
            .appendInherited(new KeyedCodec<>("Tree", Tree.CODEC, false),
                    (a, v) -> a.tree = v, a -> a.tree, (a, p) -> a.tree = p.tree)
            .documentation("What the track audit holds this track's tree to: what each branch's nodes add up to, the "
                    + "spare points a row gate leaves, and the most the whole tree may grant a stat. Read by the "
                    + "audit alone, never in play. Leave it out to check only that each row can open.").add()
            .appendInherited(new KeyedCodec<>("Loadouts", Loadouts.CODEC, false),
                    (a, v) -> a.loadouts = v, a -> a.loadouts, (a, p) -> a.loadouts = p.loadouts)
            .documentation("Saved builds: how many a player keeps on this track, the further ones that open on their "
                    + "own row (Slots), and what swapping to one costs. Each leaf left out reads from the track's "
                    + "category, else none are kept and a swap is free.")
            .add()
            .appendInherited(new KeyedCodec<>("Respec", Respec.CODEC, false),
                    (a, v) -> a.respec = v, a -> a.respec, (a, p) -> a.respec = p.respec)
            .documentation("What a player pays to clear every pick on this track and get every point back; what "
                    + "a trainer taught stays. Left out, the track's category decides, else it is free.").add()
            .appendInherited(new KeyedCodec<>("Mirror", Mirror.CODEC, false),
                    (a, v) -> a.mirror = v, a -> a.mirror, (a, p) -> a.mirror = p.mirror)
            .documentation("A native stat this track's level is written onto, so anything reading stats (an "
                    + "item, an effect, a hytale:stat requirement) sees it. Leave it out for no stat.").add()
            .appendInherited(new KeyedCodec<>("Prestige", Prestige.CODEC, false),
                    (a, v) -> a.prestige = v, a -> a.prestige, (a, p) -> a.prestige = p.prestige)
            .documentation("Whether a player may prestige this track: start the climb again from the bottom, "
                    + "keeping the best level they ever reached, so nothing they unlocked locks again and no "
                    + "unlock pays twice. Leave it out for a track that never prestiges.").add()
            .appendInherited(new KeyedCodec<>("Unlocks", UNLOCKS_CODEC, false),
                    (a, v) -> a.unlocks = v, a -> a.unlocks, (a, p) -> a.unlocks = p.unlocks)
            .documentation("Rewards for reaching levels: each row pays its Rewards as a Claim the player "
                    + "collects, once for each of its levels the best level ever reached passes, and never "
                    + "twice, whatever a prestige does. A row added later pays what is already behind the "
                    + "player. A player's record knows each row by its Id (or, unauthored, by its levels), never "
                    + "by its place, so the rows can be reordered freely. Under Parent, and in the owner file, "
                    + "rows merge by that name: a row of the same name changes only the leaves it writes, and "
                    + "every other row is kept, so one ladder on a parent track serves every track under it and "
                    + "a track adds or retunes one row of its own. A reward's leaf may write {Track} for the id "
                    + "of the track paying it (Cape_{Track} on a parent track hands each track its own), and "
                    + "{TrackName} for what that track is called in the server's language (a command naming the "
                    + "track a level paid on).").add()
            .appendInherited(new KeyedCodec<>("Gain", Gain.CODEC, false),
                    (a, v) -> a.gain = v, a -> a.gain, (a, p) -> a.gain = p.gain)
            .documentation("How a gain on this track is worked out before it lands: the named factors it runs, "
                    + "in order, the ones that add together, and the rested pool. Leave it out for the usual order "
                    + "(Idle, World, Bonus, Boost, Prestige, Rested), Bonus and Boost adding together, and no "
                    + "rested pool.").add()
            .appendInherited(new KeyedCodec<>("Pooled", Codec.BOOLEAN, false),
                    (a, v) -> a.pooled = v, a -> a.pooled, (a, p) -> a.pooled = p.pooled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Whether the shared pools may pay this track: a lamp that offers every track or a "
                    + "category, and the gain stats that lift every track (TrackGain) or every track of a category "
                    + "(CategoryGain_<Category>). False keeps the track to its own sources and its own TrackGain_<Id> "
                    + "stat: a lamp that names it by id still reaches it. True when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Derived", Derived.CODEC, false),
                    (a, v) -> a.derived = v, a -> a.derived, (a, p) -> a.derived = p.derived)
            .documentation("Makes this track a reading of other tracks instead of a climb of its own: its level, "
                    + "its best level and whether it is usable are read live from its sources, so every "
                    + "requirement, level tag and reading that names it sees them with no change of its own. It "
                    + "holds no value: a gain or a set on it lands on its highest source under Highest, and is "
                    + "refused under Sum. A source that is itself derived is skipped. A derived track with no usable "
                    + "source is not usable. Its Unlocks pay as an ordinary track's do, each level once, as its "
                    + "reading reaches it. It still names a Curve, which its tiers read on. Leave it out for an "
                    + "ordinary track.").add()
            .build();

    public TrackAsset() {
    }

    /**
     * Java-side factory for a track a module derives in code from assets of its own ({@link TrackConfig#provide}):
     * its name, picture, place, category, curve and Prestige group, every other leaf unauthored. Sets the same
     * fields the codec fills, so an owner entry decodes against it leaf by leaf.
     */
    @Nonnull
    public static TrackAsset of(@Nonnull String id, @Nullable ContentTextAsset text, @Nullable String icon,
            @Nullable Integer order, @Nullable String category, @Nonnull String curve, @Nullable Prestige prestige) {
        TrackAsset a = new TrackAsset();
        a.id = id;
        a.text = text;
        a.icon = blankToNull(icon);
        a.order = order;
        a.category = blankToNull(category);
        a.curve = curve;
        a.prestige = prestige;
        return a;
    }

    /**
     * This track with its {@code Gain.Factors} written as {@code factors}, the rest of its Gain group kept: for a
     * module that provides its tracks in code ({@code TrackConfig.provide}) and runs other than the usual order (a
     * reputation, whose own gain stat already raises its gains, runs no Bonus). An owner's {@code tracks.json} still
     * rewrites the list. Returns this track.
     */
    @Nonnull
    public TrackAsset withGainFactors(@Nonnull List<String> factors) {
        Gain written = gain == null ? new Gain() : gain;
        written.factors = factors.toArray(new String[0]);
        gain = written;
        return this;
    }

    /**
     * What an owner entry writing {@code "Cap": cap} and nothing else decodes to against this track: the same id,
     * every other leaf inherited. What a consumer's cap word ({@link TrackConfig#ownerCap}) stands for in the owner
     * layer. This track itself, with a warning, when the entry cannot be read (never with a whole library jar).
     */
    @Nonnull
    TrackAsset cappedAt(int cap) {
        try {
            return CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString("{ \"Cap\": " + cap + " }"), this,
                    new AssetExtraInfo<>(new AssetExtraInfo.Data(TrackAsset.class, id, id)));
        } catch (Exception e) {
            SafeLog.warn("[track] a consumer's Cap for the track '" + id + "' could not be applied, so its own Cap "
                    + "stands: " + e.getMessage());
            return this;
        }
    }

    /** The track id, exactly as the filename spells it. */
    @Override
    public String getId() {
        return id;
    }

    /**
     * May the shared pools pay this track (a lamp offering every track or a category, the {@code TrackGain} and
     * {@code CategoryGain_<Category>} stats)? The one read each of those asks; unauthored means true.
     */
    public boolean pooled() {
        return pooled == null || pooled;
    }

    /** Is the track switched on in its own file? Unauthored means true. */
    public boolean isEnabled() {
        return enabled == null || enabled;
    }

    @Nullable
    public ContentTextAsset getText() {
        return text;
    }

    /** The localization key the track is named by, or null when the file names none. */
    @Nullable
    public String titleKey() {
        return text == null ? null : blankToNull(text.getTitleKey());
    }

    /** The item standing for it, or null. */
    @Nullable
    public String icon() {
        return blankToNull(icon);
    }

    /** The banner its page composes (its {@code Plate}), or null when it writes none (its category's then stands). */
    @Nullable
    public PlateComposition plate() {
        return plate;
    }

    /** The items its banner pictures ({@code PlateItems}), trimmed, blanks left out, in order; empty when it names none. */
    @Nonnull
    public List<String> plateItems() {
        if (plateItems == null) {
            return List.of();
        }
        List<String> out = new ArrayList<>(plateItems.length);
        for (String item : plateItems) {
            String kept = blankToNull(item);
            if (kept != null) {
                out.add(kept);
            }
        }
        return List.copyOf(out);
    }

    /** Its place among the tracks; 0 unless authored. */
    public int order() {
        return order == null ? 0 : order;
    }

    /** The category id as written, trimmed, or null. */
    @Nullable
    public String category() {
        return blankToNull(category);
    }

    /** The curve id as written, trimmed, or null. */
    @Nullable
    public String curveId() {
        return blankToNull(curve);
    }

    /** The highest level, or null for the whole curve. A cap below 1 reads as 1. */
    @Nullable
    public Integer cap() {
        return cap == null ? null : Math.max(1, cap);
    }

    /** Points earned per level past the first; 0 when unauthored or below 0. */
    public int pointsPerLevel() {
        Integer per = points == null ? null : points.perLevel;
        return per == null ? 0 : Math.max(0, per);
    }

    /** The last level that earns a point ({@code Points.To}), at least 1; {@link Integer#MAX_VALUE} unauthored. */
    public int pointsTo() {
        Integer to = points == null ? null : points.to;
        return to == null ? Integer.MAX_VALUE : Math.max(1, to);
    }

    /** What each point spent on this track grants ({@code Points.Grants}, null entries left out); empty for none. */
    @Nonnull
    public List<Grant> pointsGrants() {
        List<Grant> out = new ArrayList<>();
        if (points != null && points.grants != null) {
            for (Grant grant : points.grants) {
                if (grant != null) {
                    out.add(grant);
                }
            }
        }
        return List.copyOf(out);
    }

    /** The branches as written, by lower-cased id in authored order (a null entry left out); empty for none. */
    @Nonnull
    public Map<String, Branch> branches() {
        Map<String, Branch> out = new LinkedHashMap<>();
        if (branches != null) {
            branches.forEach((key, branch) -> {
                String id = key == null ? "" : key.trim().toLowerCase(Locale.ROOT);
                if (!id.isEmpty() && branch != null) {
                    out.put(id, branch);
                }
            });
        }
        return Collections.unmodifiableMap(out);
    }

    /** The branch {@code id} names (any case), or null when this track declares none by that id. */
    @Nullable
    public Branch branch(@Nullable String id) {
        return id == null ? null : branches().get(id.trim().toLowerCase(Locale.ROOT));
    }

    /** The starter build's pick ids, lower-cased, in order, a repeat kept as a further rank; empty for none. */
    @Nonnull
    public List<String> starter() {
        List<String> out = new ArrayList<>();
        if (starter != null) {
            for (String id : starter) {
                if (id != null && !id.isBlank()) {
                    out.add(id.trim().toLowerCase(Locale.ROOT));
                }
            }
        }
        return List.copyOf(out);
    }

    /** The {@code Tree} group (what the audit holds the tree to) as written, or null. */
    @Nullable
    public Tree tree() {
        return tree;
    }

    /**
     * The most points this track's pool ever holds: {@code Points.PerLevel} for each level from 2 to {@code Points.To}
     * (else to {@code Cap}); 0 for a track that earns none, -1 when it has no last level (no To and no Cap).
     */
    public int pointsCap() {
        int per = pointsPerLevel();
        if (per <= 0) {
            return 0;
        }
        int to = pointsTo();
        if (to == Integer.MAX_VALUE) {
            Integer top = cap();
            if (top == null) {
                return -1;
            }
            to = top;
        }
        return (int) Math.min(Integer.MAX_VALUE, (long) per * Math.max(0, to - 1));
    }

    /** The {@code Loadouts} group as written, or null. */
    @Nullable
    public Loadouts loadouts() {
        return loadouts;
    }

    /** The {@code Respec} group as written, or null. */
    @Nullable
    public Respec respec() {
        return respec;
    }

    /** The stat id the level is read as (and mirrored onto where it loads), trimmed, or null for none. */
    @Nullable
    public String mirrorStat() {
        return mirror == null ? null : blankToNull(mirror.stat);
    }

    /** Does the mirror carry the current climb's level rather than the best level ever? Unauthored: no. */
    public boolean mirrorsCurrent() {
        return mirror != null && Boolean.TRUE.equals(mirror.current);
    }

    /** Is prestige on for this track: a Prestige group allowing at least one rank? */
    public boolean prestiges() {
        return prestige != null && prestigeRanks() > 0;
    }

    /**
     * May a player take this track's next prestige now: prestige on for it ({@link #prestiges}) and on for the server
     * (the track settings' {@code Prestige.Enabled}, the owner's one switch for every track). What the prestige itself,
     * a trainer's offer and every "ready" prompt ask; a rank already earned keeps its extra gain, badge and title
     * whatever the server switch says.
     */
    public boolean prestigeOpen() {
        return prestiges() && TrackSettingsAsset.Config.getInstance().settings().prestigeEnabled();
    }

    /**
     * Can any player ever take this track's first prestige on this server: a track that climbs a value of its own
     * (not {@code Derived}), prestige open for it ({@link #prestigeOpen}: its Ranks and the server switch), and its
     * first prestige's level ({@link #prestigeLevel}) no higher than {@code capLevel}, the highest level its climb
     * reaches ({@code TrackDef.capLevel}). What decides whether something only a prestige can use is offered at all.
     */
    public boolean prestigeReachable(int capLevel) {
        return !isDerived() && prestigeOpen() && prestigeLevel(1) <= capLevel;
    }

    /**
     * How many times a player may prestige: {@link Integer#MAX_VALUE} with {@code Unlimited}, else the group's
     * {@code Ranks} ({@link #DEFAULT_PRESTIGE_RANKS} unauthored); 0 with no Prestige group.
     */
    public int prestigeRanks() {
        if (prestige == null) {
            return 0;
        }
        if (Boolean.TRUE.equals(prestige.unlimited)) {
            return Integer.MAX_VALUE;
        }
        return prestige.ranks == null ? DEFAULT_PRESTIGE_RANKS : Math.max(0, prestige.ranks);
    }

    /** The level the {@code nth} prestige (1 for the first) needs: the group's {@code Base} plus n. */
    public int prestigeLevel(int nth) {
        int base = prestige == null || prestige.base == null ? DEFAULT_PRESTIGE_BASE : Math.max(0, prestige.base);
        return (int) Math.min(Integer.MAX_VALUE, (long) base + Math.max(1, nth));
    }

    /** The build this track's own Prestige group names, or null when it names none. */
    @Nullable
    public PrestigeBuild ownPrestigeBuild() {
        return prestige == null ? null : PrestigeBuild.of(prestige.build);
    }

    /**
     * The unlock rows that pay, in authored order (a null row and a row switched off left out: a row is known by its
     * {@link Unlock#key()}, never its place); empty when none.
     */
    @Nonnull
    public List<Unlock> unlocks() {
        List<Unlock> out = new ArrayList<>();
        if (unlocks != null) {
            for (Unlock row : unlocks) {
                if (row != null && row.isEnabled()) {
                    out.add(row);
                }
            }
        }
        return List.copyOf(out);
    }

    /**
     * The lowest level above {@code level} at which a row that pays something pays, or 0 when none does: what a page
     * shows as the next reward a player is climbing toward. Pure.
     */
    public int nextUnlockAbove(int level) {
        int next = Integer.MAX_VALUE;
        for (Unlock row : unlocks()) {
            if (!row.rewards().isEmpty()) {
                next = Math.min(next, row.nextLevelAfter(level));
            }
        }
        return next == Integer.MAX_VALUE ? 0 : next;
    }

    /**
     * What a player must meet for this track to be theirs, or null when it authors none: its plain mod-presence
     * condition decides whether the track loads at all, and every other condition is asked of the player each
     * time it would grow ({@link #liveRequires}).
     */
    @Nullable
    public GateSpec requires() {
        return gate;
    }

    /** The part of {@link #requires()} asked of the player, lifted once per instance; null when nothing is. */
    @Nullable
    public GateSpec liveRequires() {
        GateSpec[] held = live;
        if (held == null) {
            held = new GateSpec[] {StoreGates.live(gate)};
            live = held;
        }
        return held[0];
    }

    /** Add to {@code into} the missing mod of each unlock reward row its own {@code Requires} keeps off this server. */
    public void collectGatedRows(@Nonnull Collection<String> into) {
        if (prestige != null) {
            RewardEntryAsset.collectMissingMods(prestige.rewards, into);
        }
        if (unlocks == null) {
            return;
        }
        for (Unlock row : unlocks) {
            if (row != null) {
                RewardEntryAsset.collectMissingMods(row.rewards, into);
            }
        }
    }

    /** Does an unlock reward row gate on more than mod presence (a live {@code Requires})? */
    public boolean widensRows() {
        if (prestige != null && RewardEntryAsset.anyWidened(prestige.rewards)) {
            return true;
        }
        if (unlocks == null) {
            return false;
        }
        for (Unlock row : unlocks) {
            if (row != null && RewardEntryAsset.anyWidened(row.rewards)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The gain factors this track runs, in order, as written ({@code Gain.Factors}, blank ids left out), or the
     * usual order ({@link GainFactors#DEFAULT_ORDER}) when it names none.
     */
    @Nonnull
    public List<String> gainFactors() {
        String[] written = gain == null ? null : gain.factors;
        if (written == null) {
            return GainFactors.DEFAULT_ORDER;
        }
        List<String> out = new ArrayList<>(written.length);
        for (String id : written) {
            if (id != null && !id.isBlank()) {
                out.add(id.trim());
            }
        }
        return List.copyOf(out);
    }

    /** Does this track run the gain factor {@code factor} (any case)? */
    public boolean runs(@Nonnull String factor) {
        return gainFactors().stream().anyMatch(factor::equalsIgnoreCase);
    }

    /** Does this track write its own {@code Gain.Factors} list (rather than the usual order)? */
    public boolean writesGainFactors() {
        return gain != null && gain.factors != null;
    }

    /**
     * The gain factors this track adds together rather than multiplying, as written ({@code Gain.Additive}, blank
     * ids left out; an empty list multiplies every factor), or the usual pair ({@link GainFactors#DEFAULT_ADDITIVE},
     * Bonus and Boost) when it names none.
     */
    @Nonnull
    public List<String> additiveFactors() {
        String[] written = gain == null ? null : gain.additive;
        if (written == null) {
            return GainFactors.DEFAULT_ADDITIVE;
        }
        List<String> out = new ArrayList<>(written.length);
        for (String id : written) {
            if (id != null && !id.isBlank()) {
                out.add(id.trim());
            }
        }
        return List.copyOf(out);
    }

    /**
     * What a prestiged climb earns on top of every gain, as a percent ({@code Prestige.GainPercent}): none unless
     * written ({@link #DEFAULT_PRESTIGE_GAIN_PERCENT}), and none for a track with no Prestige group.
     */
    public double prestigeGainPercent() {
        if (prestige == null) {
            return 0.0;
        }
        Double percent = prestige.gainPercent;
        return percent == null || !Double.isFinite(percent) ? DEFAULT_PRESTIGE_GAIN_PERCENT : percent;
    }

    /**
     * Does the prestige extra count inside the boosts' cap ({@code Prestige.InBoostCap})? Then the {@code Boost}
     * factor adds it to the boosts it sums, under the cap, and the {@code Prestige} factor pays nothing of its own.
     * Unauthored: no, the extra runs as its own factor outside the cap.
     */
    public boolean prestigeInBoostCap() {
        return prestige != null && Boolean.TRUE.equals(prestige.inBoostCap);
    }

    /**
     * Does each prestige rank of this track earn a title of its own ({@code Prestige.Titles})? True unless written
     * false; false for a track that never prestiges.
     */
    public boolean prestigeTitles() {
        return prestiges() && !Boolean.FALSE.equals(prestige.titles);
    }

    /**
     * What each prestige rank of this track pays as a Claim ({@code Prestige.Rewards}), as reward specs (rows its mod
     * gate keeps out dropped); empty when none, and for a track that never prestiges.
     */
    @Nonnull
    public List<RewardSpec> prestigeRewards() {
        if (!prestiges() || prestige.rewards == null) {
            return List.of();
        }
        List<RewardSpec> out = new ArrayList<>();
        for (RewardEntryAsset entry : prestige.rewards) {
            RewardSpec spec = entry == null ? null : entry.toSpec();
            if (spec != null) {
                out.add(spec);
            }
        }
        return List.copyOf(out);
    }

    /**
     * Does a climb of this track owe Claims of its own: an unlock row, or a reward its prestige ranks pay? What decides
     * whether a move and a login run the track's Claims pass at all.
     */
    public boolean paysClaims() {
        // Asked at every gain: the prestige half reads the array as written, never building the specs.
        return !unlocks().isEmpty() || (prestiges() && prestige.rewards != null && prestige.rewards.length > 0);
    }

    /** The {@code Prestige.Rewards} entries as written, for an audit (the mod gate's absent rows left out). */
    @Nonnull
    public RewardEntryAsset[] presentPrestigeRewards() {
        return RewardEntryAsset.present(prestige == null ? null : prestige.rewards);
    }

    /**
     * Does a Remember or Clear prestige of this track reset picks of {@code kind} ({@code Prestige.Resets}, R852)? The
     * group's leaf for that kind as written, else the kind's own default (R876: the tree's picks and Techniques reset,
     * the Mastery row, what a trainer taught and learned abilities stay). A Keep build resets nothing whatever this
     * answers (R895). A track with no Prestige group answers the default too, though it never prestiges.
     */
    public boolean prestigeResets(@Nonnull PrestigeReset kind) {
        Boolean written = prestige == null || prestige.resets == null ? null : prestige.resets.leaf(kind);
        return written == null ? kind.resetByDefault() : written;
    }

    /** The rested pool's settings when this track turns one on, else null: off unless written (R572). */
    @Nullable
    public Rested rested() {
        Rested rested = gain == null ? null : gain.rested;
        return rested == null || !rested.isEnabled() ? null : rested;
    }

    /** The Derived group when this track reads others instead of climbing its own value, else null. */
    @Nullable
    public Derived derived() {
        return derived;
    }

    /** Does this track read other tracks ({@code Derived}) instead of climbing a value of its own? */
    public boolean isDerived() {
        return derived != null;
    }

    /**
     * Does this track's file carry the native tag {@code tag} (its own or by {@code Parent}, the engine merging a
     * parent's tags into its child's), matched without regard to case against every key the engine expands a file's
     * tags into: a tag's name, each of its values, and {@code Name=Value}? False for a blank tag or a track a module
     * provided in code, which carries none.
     */
    public boolean hasTag(@Nullable String tag) {
        if (tag == null || tag.isBlank() || data == null) {
            return false;
        }
        Map<String, String[]> tags;
        try {
            tags = data.getRawTags();
        } catch (Throwable t) {
            return false;
        }
        String wanted = tag.trim();
        for (String key : tags.keySet()) {
            if (key != null && key.equalsIgnoreCase(wanted)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The {@code Parent} this track's file names, trimmed, or null for a file naming none (and for a track a module
     * provided in code, or one an owner entry wrote, which records its own id): what {@link TrackConfig}'s parent
     * refold reads to find the tracks an owner entry on a parent reaches.
     */
    @Nullable
    public String parentId() {
        if (data == null) {
            return null;
        }
        try {
            Object parent = data.getParentKey();
            String written = parent == null ? null : blankToNull(String.valueOf(parent));
            return written == null || written.equalsIgnoreCase(id) ? null : written;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * The values this track's file lists under the native tag {@code tag} (its own or by {@code Parent}, the engine
     * merging a parent's tags into its child's), the tag's name matched without regard to case, each value trimmed, in
     * the order written; empty for a blank tag, no such tag, or a track a module provided in code, which carries none.
     */
    @Nonnull
    public List<String> tagValues(@Nullable String tag) {
        if (tag == null || tag.isBlank() || data == null) {
            return List.of();
        }
        Map<String, String[]> tags;
        try {
            tags = data.getRawTags();
        } catch (Throwable t) {
            return List.of();
        }
        String wanted = tag.trim();
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, String[]> entry : tags.entrySet()) {
            if (entry.getKey() == null || !entry.getKey().equalsIgnoreCase(wanted) || entry.getValue() == null) {
                continue;
            }
            for (String value : entry.getValue()) {
                if (value != null && !value.isBlank()) {
                    out.add(value.trim());
                }
            }
        }
        return out;
    }

    /** Is {@code trackId} usable as a track id: not blank, and free of the run separator? */
    public static boolean usableId(@Nullable String trackId) {
        return trackId != null && !trackId.isBlank() && trackId.indexOf(RUN_SEPARATOR) < 0;
    }

    @Nullable
    static String blankToNull(@Nullable String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** The Points group: what a level earns toward the track's picks, and what each point spent grants. */
    public static final class Points {

        @Nullable protected Integer perLevel;
        @Nullable protected Integer to;
        @Nullable protected Grant[] grants;

        public static final BuilderCodec<Points> CODEC = BuilderCodec.builder(Points.class, Points::new)
                .appendInherited(new KeyedCodec<>("PerLevel", Codec.INTEGER, false),
                        (o, v) -> o.perLevel = v, o -> o.perLevel, (o, p) -> o.perLevel = p.perLevel)
                .metadata(EditorSchema.defaultValue(0L))
                .documentation("Points each level past the first earns, to spend on the picks priced in this "
                        + "track's points (a pick's Cost). A respec gives back what was spent. 0 when unauthored.")
                .add()
                .appendInherited(new KeyedCodec<>("To", Codec.INTEGER, false),
                        (o, v) -> o.to = v, o -> o.to, (o, p) -> o.to = p.to)
                .documentation("The last level that earns a point: 100 earns one at every level from 2 to 100 "
                        + "and none past it. Leave it out for every level the track reaches.").add()
                .appendInherited(new KeyedCodec<>("Grants", Grant.ARRAY_CODEC, false),
                        (o, v) -> o.grants = v, o -> o.grants, (o, p) -> o.grants = p.grants)
                .documentation("What each point spent on this track grants, wherever it was spent: the main line "
                        + "a skill gains with every point placed. Paid only for points a player spent, so a point "
                        + "waiting to be spent grants nothing; a world rule that takes a kind of grant away takes "
                        + "these too. Leave it out for none.").add()
                .build();

        public Points() {
        }
    }

    /** One branch of a track's tree: what it is called, the item standing for it, where it sorts, and its colour. */
    public static final class Branch {

        @Nullable protected ContentTextAsset text;
        @Nullable protected String icon;
        @Nullable protected Integer order;
        @Nullable protected String color;

        public static final BuilderCodec<Branch> CODEC = BuilderCodec.builder(Branch.class, Branch::new)
                .appendInherited(new KeyedCodec<>("Text", ContentTextAsset.CODEC, false),
                        (o, v) -> o.text = v, o -> o.text, (o, p) -> o.text = p.text)
                .documentation("What the branch is called (TitleKey) and its description (FlavorKey), as "
                        + "localization keys in your own lang file. Without a TitleKey it is named by its id.").add()
                .appendInherited(new KeyedCodec<>("Icon", Codec.STRING, false),
                        (o, v) -> o.icon = v, o -> o.icon, (o, p) -> o.icon = p.icon)
                .metadata(EditorSchema.assetRef(Item.class))
                .documentation("The item whose picture stands for the branch: on its track's banner, and on each "
                        + "of its picks that names no picture of its own and raises no pictured stat.").add()
                .appendInherited(new KeyedCodec<>("Order", Codec.INTEGER, false),
                        (o, v) -> o.order = v, o -> o.order, (o, p) -> o.order = p.order)
                .metadata(EditorSchema.defaultValue(0L))
                .documentation("Where the branch sorts among the track's others: lower first, then by id.").add()
                .appendInherited(new KeyedCodec<>("Color", Codec.STRING, false),
                        (o, v) -> o.color = v, o -> o.color, (o, p) -> o.color = p.color)
                .documentation("The branch's colour on its track's page, as #rrggbb: its name over its column, its "
                        + "bar, and the marks of the points spent in it. One too dark to read on a row is drawn in the "
                        + "page's gold instead. Leave it out for the page's own branch colours, given by the branch's "
                        + "place (copper, blue, rust, violet).").add()
                .build();

        public Branch() {
        }

        /** The colour the branch writes, as a lower-case {@code #rrggbb}, or null when it writes none it can read. */
        @Nullable
        public String color() {
            return PlateComposition.hex(color);
        }

        /** Whether the branch writes a {@code Color} that is no {@code #rrggbb}. */
        public boolean colorMalformed() {
            return blankToNull(color) != null && color() == null;
        }

        /** The localization key the branch is named by, or null. */
        @Nullable
        public String titleKey() {
            return text == null ? null : blankToNull(text.getTitleKey());
        }

        @Nullable
        public ContentTextAsset getText() {
            return text;
        }

        @Nullable
        public String icon() {
            return blankToNull(icon);
        }

        public int order() {
            return order == null ? 0 : order;
        }
    }

    /**
     * The Tree group: what the track audit holds a track's tree to, read by the audit alone. Each leaf left out checks
     * nothing of its own, and a {@code Parent} carries the whole family's template.
     */
    public static final class Tree {

        @Nullable protected Integer branchPoints;
        @Nullable protected Integer gateSlack;
        @Nullable protected Map<String, Double> ceilings;

        public static final BuilderCodec<Tree> CODEC = BuilderCodec.builder(Tree.class, Tree::new)
                .appendInherited(new KeyedCodec<>("BranchPoints", Codec.INTEGER, false),
                        (o, v) -> o.branchPoints = v, o -> o.branchPoints, (o, p) -> o.branchPoints = p.branchPoints)
                .documentation("What every branch's nodes add up to, each node at its full rank and a choice node "
                        + "at its dearest face: the audit warns on a branch that adds up to anything else. Leave it "
                        + "out to let branches differ.").add()
                .appendInherited(new KeyedCodec<>("GateSlack", Codec.INTEGER, false),
                        (o, v) -> o.gateSlack = v, o -> o.gateSlack, (o, p) -> o.gateSlack = p.gateSlack)
                .documentation("The fewest spare points a row gate leaves: the nodes below a row opening at 10 points "
                        + "spent in its branch should add up to 10 and this many more, so a player can skip a node "
                        + "they dislike. Leave it out to warn only on a row the nodes below can never open.").add()
                .appendInherited(new KeyedCodec<>("Ceilings", new InheritMapCodec<>(Codec.DOUBLE), false),
                        (o, v) -> o.ceilings = v, o -> o.ceilings, (o, p) -> o.ceilings = p.ceilings)
                .documentation("The most one build of this tree may grant each native stat, by stat id: its "
                        + "Points.Grants for every point the track earns plus the nodes the earned points can buy at "
                        + "most. The audit warns on a stat the tree can raise past it. Merges stat by stat under "
                        + "Parent.").add()
                .build();

        public Tree() {
        }

        /** What every branch should add up to, or 0 when unauthored. */
        public int branchPoints() {
            return branchPoints == null ? 0 : Math.max(0, branchPoints);
        }

        /** The fewest spare points a row gate should leave, 0 when unauthored. */
        public int gateSlack() {
            return gateSlack == null ? 0 : Math.max(0, gateSlack);
        }

        /** The ceilings by stat id as written (a non-number left out); empty for none. */
        @Nonnull
        public Map<String, Double> ceilings() {
            Map<String, Double> out = new LinkedHashMap<>();
            if (ceilings != null) {
                ceilings.forEach((stat, max) -> {
                    if (stat != null && !stat.isBlank() && max != null && Double.isFinite(max)) {
                        out.put(stat.trim(), max);
                    }
                });
            }
            return Collections.unmodifiableMap(out);
        }
    }

    /**
     * The Loadouts group: how many saved builds a player keeps on a track, the further builds that open on their own
     * condition ({@code Slots}, rows of the shared {@link SlotRow} shape, each the next build past {@code Max} in
     * order), and what a swap costs. A category writes the same group as its tracks' default, leaf by leaf.
     */
    public static final class Loadouts {

        @Nullable protected Integer max;
        @Nullable protected SlotRow[] slots;
        @Nullable protected CostAsset swapCost;

        public static final BuilderCodec<Loadouts> CODEC = BuilderCodec.builder(Loadouts.class, Loadouts::new)
                .appendInherited(new KeyedCodec<>("Max", Codec.INTEGER, false),
                        (o, v) -> o.max = v, o -> o.max, (o, p) -> o.max = p.max)
                .metadata(EditorSchema.defaultValue(0L))
                .documentation("How many builds every player may save on the track and swap between. 0 when "
                        + "unauthored (here and on the category): no saved builds but those Slots opens.").add()
                .appendInherited(new KeyedCodec<>("Slots", SlotRow.ARRAY_CODEC, false),
                        (o, v) -> o.slots = v, o -> o.slots, (o, p) -> o.slots = p.slots)
                .documentation("Further saved builds past Max, one for each row, in order: the first row is build "
                        + "Max + 1, the next Max + 2, each open while its Requires holds and its Pick is owned ({Track} "
                        + "in the Pick stands for this track's id, so one row on a parent track serves every track "
                        + "under it). So Max is the one number to change for another start: the rows, and every word "
                        + "naming a build by its number, follow it. A build saved in a slot that later closes stays "
                        + "saved, out of use until it opens again, so a change of Max or of the rows' order on a live "
                        + "server moves a saved build, never loses it. Under Parent this list replaces the parent's "
                        + "whole; left out here, the category's.").add()
                .appendInherited(new KeyedCodec<>("SwapCost", CostAsset.CODEC, false),
                        (o, v) -> o.swapCost = v, o -> o.swapCost, (o, p) -> o.swapCost = p.swapCost)
                .documentation("What a swap to a saved build costs, in any wallet or item (the one price shape "
                        + "shops use). An empty group is free. Unauthored here and on the category: free.").add()
                .build();

        public Loadouts() {
        }

        /** The most saved builds as written (0 or more), or null when unauthored. */
        @Nullable
        public Integer max() {
            return max == null ? null : Math.max(0, max);
        }

        /**
         * The further builds' rows as written ({@link SlotRow#rows}: a row with no id, or repeating one, left out), or
         * null when unauthored (so a track's own empty list stands over its category's).
         */
        @Nullable
        public List<SlotRow> slots() {
            return slots == null ? null : SlotRow.rows(slots);
        }

        /** The swap's price as written, or null when unauthored. */
        @Nullable
        public CostAsset swapCost() {
            return swapCost;
        }
    }

    /**
     * The Respec group: what clearing every pick on a track but the trainer-taught costs. A category writes it as its
     * tracks' default.
     */
    public static final class Respec {

        @Nullable protected CostAsset cost;
        @Nullable protected Double perLevel;

        public static final BuilderCodec<Respec> CODEC = BuilderCodec.builder(Respec.class, Respec::new)
                .appendInherited(new KeyedCodec<>("Cost", CostAsset.CODEC, false),
                        (o, v) -> o.cost = v, o -> o.cost, (o, p) -> o.cost = p.cost)
                .documentation("What a respec costs, in any wallet or item (the one price shape shops use). An "
                        + "empty group is free. Unauthored here and on the category: free.").add()
                .appendInherited(new KeyedCodec<>("PerLevel", Codec.DOUBLE, false),
                        (o, v) -> o.perLevel = v, o -> o.perLevel, (o, p) -> o.perLevel = p.perLevel)
                .documentation("How the price grows with the track's best level: Cost is paid this many times per "
                        + "level, rounded up and at least once, so 1 pays Cost once per level and 0.5 once per two "
                        + "levels (cheap early, a real price near the top). Leave it out, or 0, to pay Cost once "
                        + "whatever the level. Unauthored here, the category's.").add()
                .build();

        public Respec() {
        }

        /** The respec's price as written, or null when unauthored. */
        @Nullable
        public CostAsset cost() {
            return cost;
        }

        /** How many times Cost is paid per level of the best level, as written, or null when unauthored. */
        @Nullable
        public Double perLevel() {
            return perLevel;
        }
    }

    /** The Mirror group: the stat id the level is read as, and written onto where that stat loads. */
    public static final class Mirror {

        @Nullable protected String stat;
        @Nullable protected Boolean current;

        public static final BuilderCodec<Mirror> CODEC = BuilderCodec.builder(Mirror.class, Mirror::new)
                .appendInherited(new KeyedCodec<>("Stat", Codec.STRING, false),
                        (o, v) -> o.stat = v, o -> o.stat, (o, p) -> o.stat = p.stat)
                .metadata(EditorSchema.assetRef(EntityStatType.class))
                .documentation("The stat id the level is read as: hytale:stat on it answers this track's level "
                        + "wherever it is read. Where an EntityStatType of that id loads, its maximum also carries "
                        + "the level, written whenever it changes and again at login; where none loads, nothing is "
                        + "written and the reading still answers, so a track needs no stat file for it.").add()
                .appendInherited(new KeyedCodec<>("Current", Codec.BOOLEAN, false),
                        (o, v) -> o.current = v, o -> o.current, (o, p) -> o.current = p.current)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True writes the current climb's level, which a prestige starts again; false, "
                        + "or unauthored, writes the best level ever reached, which a prestige never lowers.")
                .add()
                .build();

        public Mirror() {
        }
    }

    /**
     * The Prestige group: whether, how often and when a player may start the climb again, what a prestige resets,
     * and what a prestiged climb earns on top.
     */
    public static final class Prestige {

        @Nullable protected Integer ranks;
        @Nullable protected Boolean unlimited;
        @Nullable protected Integer base;
        @Nullable protected String build;
        @Nullable protected Resets resets;
        @Nullable protected Double gainPercent;
        @Nullable protected Boolean inBoostCap;
        @Nullable protected Boolean titles;
        @Nullable protected RewardEntryAsset[] rewards;

        public static final BuilderCodec<Prestige> CODEC = BuilderCodec.builder(Prestige.class, Prestige::new)
                .appendInherited(new KeyedCodec<>("Ranks", Codec.INTEGER, false),
                        (o, v) -> o.ranks = v, o -> o.ranks, (o, p) -> o.ranks = p.ranks)
                .metadata(EditorSchema.defaultValue((long) DEFAULT_PRESTIGE_RANKS))
                .documentation("How many times a player may prestige this track. 10 when unauthored; 0 turns "
                        + "prestige off.").add()
                .appendInherited(new KeyedCodec<>("Unlimited", Codec.BOOLEAN, false),
                        (o, v) -> o.unlimited = v, o -> o.unlimited, (o, p) -> o.unlimited = p.unlimited)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True lets a player prestige without limit, whatever Ranks says.").add()
                .appendInherited(new KeyedCodec<>("Base", Codec.INTEGER, false),
                        (o, v) -> o.base = v, o -> o.base, (o, p) -> o.base = p.base)
                .metadata(EditorSchema.defaultValue((long) DEFAULT_PRESTIGE_BASE))
                .documentation("The level each prestige needs, before the rank: the first needs Base + 1, the "
                        + "second Base + 2, and so on. 100 when unauthored, so the first prestige needs level "
                        + "101. Keep it below the track's Cap, or nobody can prestige.").add()
                .appendInherited(new KeyedCodec<>("Build", Codec.STRING, false),
                        (o, v) -> o.build = v, o -> o.build, (o, p) -> o.build = p.build)
                .metadata(PrestigeBuild.editorHint())
                .documentation(PrestigeBuild.DOCUMENTATION + " Keep resets nothing, whatever Resets says; "
                        + "Remember and Clear act on the picks Resets says a prestige resets, and the rest stay as "
                        + "they are. Unauthored, the track's category decides (Combat keeps, Gathering and Crafting "
                        + "remember), and Keep where it says nothing.").add()
                .appendInherited(new KeyedCodec<>("Resets", Resets.CODEC, false),
                        (o, v) -> o.resets = v, o -> o.resets, (o, p) -> o.resets = p.resets)
                .documentation("Which picks a Remember or Clear prestige resets, kind by kind (a pick names its "
                        + "kind in its own ResetsAs): the ones it resets follow Build, the others stay exactly as "
                        + "they are. Under a Keep build nothing resets, whatever this says. Each leaf left out keeps "
                        + "its default: the tree's picks and Techniques reset, the Mastery row, what a trainer taught "
                        + "and learned abilities stay.").add()
                .appendInherited(new KeyedCodec<>("GainPercent", Codec.DOUBLE, false),
                        (o, v) -> o.gainPercent = v, o -> o.gainPercent, (o, p) -> o.gainPercent = p.gainPercent)
                .metadata(EditorSchema.defaultValue(DEFAULT_PRESTIGE_GAIN_PERCENT))
                .documentation("What a player who has prestiged this track earns on top of every gain on it, as a "
                        + "percent: the same after one prestige or ten. 0 when unauthored, which pays nothing extra. "
                        + "It runs as the Prestige gain factor, so the track's Gain.Factors must name Prestige, "
                        + "unless InBoostCap puts it with the boosts.").add()
                .appendInherited(new KeyedCodec<>("InBoostCap", Codec.BOOLEAN, false),
                        (o, v) -> o.inBoostCap = v, o -> o.inBoostCap, (o, p) -> o.inBoostCap = p.inBoostCap)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True counts GainPercent as one more boost: the Boost factor adds it to the boosts "
                        + "it sums, under the boosts' cap, and the Prestige factor pays nothing of its own. False, or "
                        + "unauthored, pays it as its own factor, outside the cap.").add()
                .appendInherited(new KeyedCodec<>("Titles", Codec.BOOLEAN, false),
                        (o, v) -> o.titles = v, o -> o.titles, (o, p) -> o.titles = p.titles)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("Whether each prestige rank of this track earns a title of its own (\"Mining "
                        + "Prestige III\"), kept secret until earned, for as many ranks as the track settings' "
                        + "Prestige.TitleRanks says. True when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Rewards", RewardEntryAsset.rows(), false),
                        (o, v) -> o.rewards = v, o -> o.rewards, (o, p) -> o.rewards = p.rewards)
                .documentation("What each prestige rank of this track pays, as one Claim the player collects (the "
                        + "same reward entries a quest pays): a rank pays once, when it is earned, and a rank earned "
                        + "before a reward was written here pays at the player's next login. Leave it out for none.")
                .add()
                .build();

        public Prestige() {
        }

        /** Java-side factory; sets the same fields the codec fills, null leaves unauthored. */
        @Nonnull
        public static Prestige of(@Nullable Integer ranks, @Nullable Boolean unlimited, @Nullable Integer base,
                @Nullable String build) {
            Prestige p = new Prestige();
            p.ranks = ranks;
            p.unlimited = unlimited;
            p.base = base;
            p.build = blankToNull(build);
            return p;
        }

        /**
         * This group as written, with {@code ranks} and {@code base} filling the two leaves when it leaves them out
         * (each null leaves its leaf to the usual default): what a module providing its tracks in code
         * ({@code TrackConfig.provide}) hands over when its own file writes the group and its own rules give those
         * two leaves another default (a reputation never prestiges unless its file says so, and its first prestige
         * asks its top rank). Every other leaf is shared with this group, never copied, so it is read as written.
         */
        @Nonnull
        public Prestige withDefaults(@Nullable Integer ranks, @Nullable Integer base) {
            Prestige p = new Prestige();
            p.ranks = this.ranks != null ? this.ranks : ranks;
            p.unlimited = this.unlimited;
            p.base = this.base != null ? this.base : base;
            p.build = this.build;
            p.resets = this.resets;
            p.gainPercent = this.gainPercent;
            p.inBoostCap = this.inBoostCap;
            p.titles = this.titles;
            p.rewards = this.rewards;
            return p;
        }
    }

    /**
     * The Resets group of a track's Prestige: which kinds of pick a Remember or Clear prestige resets
     * ({@link PrestigeReset}, R852), one switch each; a Keep prestige resets nothing (R895). A leaf left out keeps
     * its kind's default (R876).
     */
    public static final class Resets {

        @Nullable protected Boolean picks;
        @Nullable protected Boolean mastery;
        @Nullable protected Boolean trainerPicks;
        @Nullable protected Boolean abilities;
        @Nullable protected Boolean techniques;

        public static final BuilderCodec<Resets> CODEC = BuilderCodec.builder(Resets.class, Resets::new)
                .appendInherited(new KeyedCodec<>(PrestigeReset.PICKS.word(), Codec.BOOLEAN, false),
                        (o, v) -> o.picks = v, o -> o.picks, (o, p) -> o.picks = p.picks)
                .metadata(EditorSchema.defaultValue(PrestigeReset.PICKS.resetByDefault()))
                .documentation("Does a prestige reset the tree's own picks (every pick naming no other kind)? True "
                        + "when unauthored.").add()
                .appendInherited(new KeyedCodec<>(PrestigeReset.MASTERY.word(), Codec.BOOLEAN, false),
                        (o, v) -> o.mastery = v, o -> o.mastery, (o, p) -> o.mastery = p.mastery)
                .metadata(EditorSchema.defaultValue(PrestigeReset.MASTERY.resetByDefault()))
                .documentation("Does a prestige reset the Mastery row (picks writing ResetsAs Mastery)? False when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>(PrestigeReset.TRAINER_PICKS.word(), Codec.BOOLEAN, false),
                        (o, v) -> o.trainerPicks = v, o -> o.trainerPicks, (o, p) -> o.trainerPicks = p.trainerPicks)
                .metadata(EditorSchema.defaultValue(PrestigeReset.TRAINER_PICKS.resetByDefault()))
                .documentation("Does a prestige reset what a trainer taught (a pick whose Where names a trainer and "
                        + "which names no other kind)? False when unauthored.").add()
                .appendInherited(new KeyedCodec<>(PrestigeReset.ABILITIES.word(), Codec.BOOLEAN, false),
                        (o, v) -> o.abilities = v, o -> o.abilities, (o, p) -> o.abilities = p.abilities)
                .metadata(EditorSchema.defaultValue(PrestigeReset.ABILITIES.resetByDefault()))
                .documentation("Does a prestige reset learned abilities (picks writing ResetsAs Abilities)? False "
                        + "when unauthored.").add()
                .appendInherited(new KeyedCodec<>(PrestigeReset.TECHNIQUES.word(), Codec.BOOLEAN, false),
                        (o, v) -> o.techniques = v, o -> o.techniques, (o, p) -> o.techniques = p.techniques)
                .metadata(EditorSchema.defaultValue(PrestigeReset.TECHNIQUES.resetByDefault()))
                .documentation("Does a prestige reset Techniques (picks writing ResetsAs Techniques)? True when "
                        + "unauthored.").add()
                .build();

        public Resets() {
        }

        /** The leaf for {@code kind} as written, or null when unauthored. */
        @Nullable
        Boolean leaf(@Nonnull PrestigeReset kind) {
            return switch (kind) {
                case PICKS -> picks;
                case MASTERY -> mastery;
                case TRAINER_PICKS -> trainerPicks;
                case ABILITIES -> abilities;
                case TECHNIQUES -> techniques;
            };
        }
    }

    /** The Gain group: the factors a gain runs through, and the rested pool. */
    public static final class Gain {

        @Nullable protected String[] factors;
        @Nullable protected String[] additive;
        @Nullable protected Rested rested;

        public static final BuilderCodec<Gain> CODEC = BuilderCodec.builder(Gain.class, Gain::new)
                .appendInherited(new KeyedCodec<>("Factors", Codec.STRING_ARRAY, false),
                        (o, v) -> o.factors = v, o -> o.factors, (o, p) -> o.factors = p.factors)
                .documentation("The named factors every gain on this track runs through, in this order: Idle "
                        + "(nothing while the player is idle, as the track settings' Idle.Minutes says), World "
                        + "(the world's track rules), Bonus (the player's TrackGain stats), Boost (boosts), Prestige "
                        + "(the extra a prestiged climb earns), Rested (the rested pool below), and any another mod "
                        + "registers. A name nothing registered changes nothing. Leave it out for Idle, World, Bonus, "
                        + "Boost, Prestige, Rested. A loss is never changed.").add()
                .appendInherited(new KeyedCodec<>("Additive", Codec.STRING_ARRAY, false),
                        (o, v) -> o.additive = v, o -> o.additive, (o, p) -> o.additive = p.additive)
                .documentation("The factors whose extras add together rather than multiplying, run where the first "
                        + "of them stands in Factors: with a Bonus of 1.2 and a Boost of 1.5 a gain pays 1.7 times "
                        + "(1 + 0.2 + 0.5), not 1.8. Leave it out for Bonus and Boost; an empty list multiplies every "
                        + "factor.").add()
                .appendInherited(new KeyedCodec<>("Rested", Rested.CODEC, false),
                        (o, v) -> o.rested = v, o -> o.rested, (o, p) -> o.rested = p.rested)
                .documentation("A rested pool for this track: while a player is away it fills, and gains pay "
                        + "extra until it is spent. Leave it out for none; no track has one unless it is "
                        + "written.").add()
                .build();

        public Gain() {
        }
    }

    /**
     * The Derived group: the tracks a derived track reads ({@code From}), how it reads them ({@code Reading}) and
     * from what level a source counts ({@code MinLevel}). Shaped so a later reading (a level mirror on a derived
     * track) adds leaves beside these without reshaping them.
     */
    public static final class Derived {

        /** The level a source counts from when {@code MinLevel} is unwritten: every level counts. */
        public static final int DEFAULT_MIN_LEVEL = 1;

        @Nullable protected From from;
        @Nullable protected String reading;
        @Nullable protected Integer minLevel;

        public static final BuilderCodec<Derived> CODEC = BuilderCodec.builder(Derived.class, Derived::new)
                .appendInherited(new KeyedCodec<>("From", From.CODEC, false),
                        (o, v) -> o.from = v, o -> o.from, (o, p) -> o.from = p.from)
                .documentation("The tracks this one reads: the ones Tracks names, in that order, then every "
                        + "track in the categories Categories names, then every track carrying a tag Tags names, "
                        + "each by Order then id and each once, less the ones Except names. A track that is "
                        + "switched off, has no loaded curve, is itself derived or is this track is left out.").add()
                .appendInherited(new KeyedCodec<>("Reading", Codec.STRING, false),
                        (o, v) -> o.reading = v, o -> o.reading, (o, p) -> o.reading = p.reading)
                .metadata(DerivedReading.editorHint())
                .metadata(EditorSchema.defaultValue(DerivedReading.HIGHEST.word()))
                .documentation(DerivedReading.DOCUMENTATION).add()
                .appendInherited(new KeyedCodec<>("MinLevel", Codec.INTEGER, false),
                        (o, v) -> o.minLevel = v, o -> o.minLevel, (o, p) -> o.minLevel = p.minLevel)
                .metadata(EditorSchema.defaultValue((long) DEFAULT_MIN_LEVEL))
                .documentation("The level a source must stand at to count: below it a source adds nothing to a Sum "
                        + "and is passed over by Highest. 2 leaves out every source still at its first level, so a "
                        + "track added to the sources later moves nobody's reading until it is climbed. 1 when "
                        + "unauthored: every level counts.").add()
                .build();

        public Derived() {
        }

        /** The track ids {@code From.Tracks} names, trimmed, blanks left out, in authored order. */
        @Nonnull
        public List<String> tracks() {
            return from == null ? List.of() : words(from.tracks);
        }

        /** The category ids {@code From.Categories} names, trimmed, blanks left out, in authored order. */
        @Nonnull
        public List<String> categories() {
            return from == null ? List.of() : words(from.categories);
        }

        /** The native tags {@code From.Tags} names, trimmed, blanks left out, in authored order. */
        @Nonnull
        public List<String> tags() {
            return from == null ? List.of() : words(from.tags);
        }

        /** The track ids {@code From.Except} leaves out, trimmed, blanks left out, in authored order. */
        @Nonnull
        public List<String> except() {
            return from == null ? List.of() : words(from.except);
        }

        /** Does {@code From} name any source at all: a track, a category or a tag? */
        public boolean namesAnySource() {
            return !tracks().isEmpty() || !categories().isEmpty() || !tags().isEmpty();
        }

        /** The level a source counts from: the authored {@code MinLevel}, at least 1; 1 when unwritten. */
        public int minLevel() {
            return minLevel == null ? DEFAULT_MIN_LEVEL : Math.max(DEFAULT_MIN_LEVEL, minLevel);
        }

        /** How the sources are read: the authored word, {@link DerivedReading#HIGHEST} when unwritten or unknown. */
        @Nonnull
        public DerivedReading reading() {
            DerivedReading read = DerivedReading.of(reading);
            return read == null ? DerivedReading.HIGHEST : read;
        }

        @Nonnull
        private static List<String> words(@Nullable String[] written) {
            if (written == null) {
                return List.of();
            }
            List<String> out = new ArrayList<>(written.length);
            for (String word : written) {
                String kept = blankToNull(word);
                if (kept != null) {
                    out.add(kept);
                }
            }
            return List.copyOf(out);
        }
    }

    /**
     * The From group of a derived track: the tracks it reads, by id, by category and by a native tag on the track
     * itself, and the ones it leaves out.
     */
    public static final class From {

        @Nullable protected String[] tracks;
        @Nullable protected String[] categories;
        @Nullable protected String[] tags;
        @Nullable protected String[] except;

        public static final BuilderCodec<From> CODEC = BuilderCodec.builder(From.class, From::new)
                .appendInherited(new KeyedCodec<>("Tracks", Codec.STRING_ARRAY, false),
                        (o, v) -> o.tracks = v, o -> o.tracks, (o, p) -> o.tracks = p.tracks)
                .documentation("Track ids this track reads, in order: under Highest the first one listed wins a "
                        + "tie, so a write lands there.").add()
                .appendInherited(new KeyedCodec<>("Categories", Codec.STRING_ARRAY, false),
                        (o, v) -> o.categories = v, o -> o.categories, (o, p) -> o.categories = p.categories)
                .documentation("Category ids (a track's Category) whose every track this track reads too, after "
                        + "the ones Tracks names, by Order then id.").add()
                .appendInherited(new KeyedCodec<>("Tags", Codec.STRING_ARRAY, false),
                        (o, v) -> o.tags = v, o -> o.tags, (o, p) -> o.tags = p.tags)
                .documentation("Native tags a track file carries in its own Tags (or its Parent's): every track "
                        + "carrying one is read too, after the ones Tracks and Categories bring, by Order then id. "
                        + "Write a tag's name, or Name=Value for one value of it. A track joins by carrying the tag "
                        + "in its own file, so another mod's track counts with no edit here.").add()
                .appendInherited(new KeyedCodec<>("Except", Codec.STRING_ARRAY, false),
                        (o, v) -> o.except = v, o -> o.except, (o, p) -> o.except = p.except)
                .documentation("Track ids this track never reads, whatever Tracks, Categories or Tags bring: a "
                        + "server owner's way to leave one track out.").add()
                .build();

        public From() {
        }
    }

    /**
     * The Rested group: how a track's rested pool fills while a player is away and how fast gains spend it. Off
     * unless written; each leaf has a default, and the pool fills from {@code PerHour} and {@code PercentPerHour}
     * together.
     */
    public static final class Rested {

        /** What a gain pays while the pool lasts, unauthored. */
        public static final double DEFAULT_MULTIPLIER = 2.0;
        /** The shortest time away that fills anything, unauthored. */
        public static final int DEFAULT_MIN_OFFLINE_MINUTES = 30;
        /** The longest time away that counts, unauthored. */
        public static final int DEFAULT_MAX_OFFLINE_HOURS = 168;
        /** The most the pool holds, unauthored. */
        public static final long DEFAULT_MAX_POOL = 50_000L;

        @Nullable protected Boolean enabled;
        @Nullable protected Double multiplier;
        @Nullable protected Double perHour;
        @Nullable protected Double percentPerHour;
        @Nullable protected Long maxPool;
        @Nullable protected Integer minOfflineMinutes;
        @Nullable protected Integer maxOfflineHours;

        public static final BuilderCodec<Rested> CODEC = BuilderCodec.builder(Rested.class, Rested::new)
                .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                        (o, v) -> o.enabled = v, o -> o.enabled, (o, p) -> o.enabled = p.enabled)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("Whether the pool is on. Unauthored means true once this group is written; false "
                        + "turns it off (a server owner's way to switch off a pool a pack wrote).").add()
                .appendInherited(new KeyedCodec<>("Multiplier", Codec.DOUBLE, false),
                        (o, v) -> o.multiplier = v, o -> o.multiplier, (o, p) -> o.multiplier = p.multiplier)
                .metadata(EditorSchema.defaultValue(DEFAULT_MULTIPLIER))
                .documentation("What a gain pays while the pool lasts: 2 doubles it, the extra taken from the "
                        + "pool. 2 when unauthored; 1 or less pays nothing extra.").add()
                .appendInherited(new KeyedCodec<>("PerHour", Codec.DOUBLE, false),
                        (o, v) -> o.perHour = v, o -> o.perHour, (o, p) -> o.perHour = p.perHour)
                .metadata(EditorSchema.defaultValue(0.0))
                .documentation("How much the pool fills for each hour away. 0 when unauthored.").add()
                .appendInherited(new KeyedCodec<>("PercentPerHour", Codec.DOUBLE, false),
                        (o, v) -> o.percentPerHour = v, o -> o.percentPerHour,
                        (o, p) -> o.percentPerHour = p.percentPerHour)
                .metadata(EditorSchema.defaultValue(0.0))
                .documentation("How much the pool fills for each hour away as a percent of the player's next "
                        + "level (5 is five percent of what that level takes), on top of PerHour. 0 when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("MaxPool", Codec.LONG, false),
                        (o, v) -> o.maxPool = v, o -> o.maxPool, (o, p) -> o.maxPool = p.maxPool)
                .metadata(EditorSchema.defaultValue(DEFAULT_MAX_POOL))
                .documentation("The most the pool holds. 50000 when unauthored; 0 or less sets no limit.").add()
                .appendInherited(new KeyedCodec<>("MinOfflineMinutes", Codec.INTEGER, false),
                        (o, v) -> o.minOfflineMinutes = v, o -> o.minOfflineMinutes,
                        (o, p) -> o.minOfflineMinutes = p.minOfflineMinutes)
                .metadata(EditorSchema.defaultValue((long) DEFAULT_MIN_OFFLINE_MINUTES))
                .documentation("The shortest time away, in minutes, that fills the pool at all; at or past it the "
                        + "whole time away counts. 30 when unauthored.").add()
                .appendInherited(new KeyedCodec<>("MaxOfflineHours", Codec.INTEGER, false),
                        (o, v) -> o.maxOfflineHours = v, o -> o.maxOfflineHours,
                        (o, p) -> o.maxOfflineHours = p.maxOfflineHours)
                .metadata(EditorSchema.defaultValue((long) DEFAULT_MAX_OFFLINE_HOURS))
                .documentation("The longest time away, in hours, that counts. 168 (a week) when unauthored.").add()
                .build();

        public Rested() {
        }

        /** Is the pool on (the group written, and not switched off)? */
        public boolean isEnabled() {
            return enabled == null || enabled;
        }

        /** What a gain pays while the pool lasts, at least 1. */
        public double multiplier() {
            double m = multiplier == null || !Double.isFinite(multiplier) ? DEFAULT_MULTIPLIER : multiplier;
            return Math.max(1.0, m);
        }

        /** How much the pool fills an hour away, 0 or more. */
        public double perHour() {
            return perHour == null || !Double.isFinite(perHour) ? 0.0 : Math.max(0.0, perHour);
        }

        /** How much the pool fills an hour away, as a percent of the next level, 0 or more. */
        public double percentPerHour() {
            return percentPerHour == null || !Double.isFinite(percentPerHour) ? 0.0 : Math.max(0.0, percentPerHour);
        }

        /** The most the pool holds: {@link #DEFAULT_MAX_POOL} unauthored, {@link Long#MAX_VALUE} for no limit. */
        public long maxPool() {
            if (maxPool == null) {
                return DEFAULT_MAX_POOL;
            }
            return maxPool <= 0L ? Long.MAX_VALUE : maxPool;
        }

        /** The shortest time away that counts, in minutes, 0 or more. */
        public int minOfflineMinutes() {
            return minOfflineMinutes == null ? DEFAULT_MIN_OFFLINE_MINUTES : Math.max(0, minOfflineMinutes);
        }

        /** The longest time away that counts, in hours, 0 or more. */
        public int maxOfflineHours() {
            return maxOfflineHours == null ? DEFAULT_MAX_OFFLINE_HOURS : Math.max(0, maxOfflineHours);
        }
    }

    /**
     * One unlock row: what it is known by, the levels it pays at, and what it pays. A player's record keeps how
     * far each row has paid under the row's {@link #key()}, never its place in the list, so rows can be added,
     * removed or reordered on a live track and each keeps its own mark.
     */
    public static final class Unlock {

        /** The key of a row that names no level (it never pays, so its key reaches nothing). */
        static final String NO_LEVEL_KEY = "none";

        @Nullable protected String id;
        @Nullable protected Boolean enabled;
        @Nullable protected int[] at;
        @Nullable protected Integer every;
        @Nullable protected RewardEntryAsset[] rewards;
        @Nullable protected RewardEntryAsset[] auto;
        @Nullable protected UnlockText text;

        /** {@link #key()}, worked out on first ask (a row is never changed once decoded). */
        @Nullable private volatile String key;

        public static final BuilderCodec<Unlock> CODEC = BuilderCodec.builder(Unlock.class, Unlock::new)
                .appendInherited(new KeyedCodec<>("Id", Codec.STRING, false),
                        (o, v) -> o.id = v, o -> o.id, (o, p) -> o.id = p.id)
                .documentation("What this row is known by in a player's record and in the ids of its Claims "
                        + "(letters, digits, _ and -; anything else reads as _, and case does not matter). Rows can "
                        + "then be added, removed or reordered on a live track and none pays twice or is skipped. "
                        + "Unauthored, the row is known by its lowest At level and its Every (At [2, 5] is at_2, "
                        + "Every 4 is every_4, both together at_2_every_4), so adding a higher level to a live row "
                        + "keeps its record, while changing its lowest level or its Every makes it a new row that "
                        + "pays again: give it an Id before you do. Two rows known by the same name share one "
                        + "record, so the later one pays no level the first has passed. A row a Parent track or "
                        + "the owner file writes under the same name is that row: write only the leaves you change "
                        + "(its Rewards, its At, Enabled false).").add()
                .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                        (o, v) -> o.enabled = v, o -> o.enabled, (o, p) -> o.enabled = p.enabled)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("False takes this row out: it pays nothing and a player's record of it stays where "
                        + "it stood, so switching it back on pays every level of it already behind the player. "
                        + "To settle a row's levels without paying anything, keep it on and leave its Rewards "
                        + "empty instead. Unauthored means true.").add()
                .appendInherited(new KeyedCodec<>("At", Codec.INT_ARRAY, false),
                        (o, v) -> o.at = v, o -> o.at, (o, p) -> o.at = p.at)
                .documentation("The levels this row pays at, each once.").add()
                .appendInherited(new KeyedCodec<>("Every", Codec.INTEGER, false),
                        (o, v) -> o.every = v, o -> o.every, (o, p) -> o.every = p.every)
                .documentation("Pay at every multiple of this level as well (15 pays at 15, 30, 45, ...). Zero "
                        + "or less, or unauthored, adds no levels.").add()
                .appendInherited(new KeyedCodec<>("Rewards",
                                RewardEntryAsset.rows(), false),
                        (o, v) -> o.rewards = v, o -> o.rewards, (o, p) -> o.rewards = p.rewards)
                .documentation("What each level of this row pays, as one Claim the player collects: the same "
                        + "reward entries a quest pays.").add()
                .appendInherited(new KeyedCodec<>("Auto",
                                RewardEntryAsset.rows(), false),
                        (o, v) -> o.auto = v, o -> o.auto, (o, p) -> o.auto = p.auto)
                .documentation("What reaching each level of this row grants on the spot, beside its Claim, the way "
                        + "an achievement's Auto rewards land: for a title, which lands the moment it is earned. "
                        + "Anything a player should collect belongs in Rewards. A grant that cannot land now (the "
                        + "player gone) waits with its level for the next pass.").add()
                .appendInherited(new KeyedCodec<>("Text", UnlockText.CODEC, false),
                        (o, v) -> o.text = v, o -> o.text, (o, p) -> o.text = p.text)
                .documentation("This row's own words: its NameKey names what a level of it pays on a track's road "
                        + "(\"Level 50 cache\"). Unauthored, the road reads \"Level 50 reward\".").add()
                .build();

        public Unlock() {
        }

        /** The lang key naming what a level of this row pays (its {@code Text.NameKey}), or null for none. */
        @Nullable
        public String nameKey() {
            return text == null ? null : blankToNull(text.nameKey);
        }

        /** Java-side factory, for a test or a consumer's own default; sets the same fields the codec fills. */
        @Nonnull
        public static Unlock of(@Nullable int[] at, @Nullable Integer every, @Nullable RewardEntryAsset[] rewards) {
            Unlock u = new Unlock();
            u.at = at == null ? null : at.clone();
            u.every = every;
            u.rewards = rewards == null ? null : rewards.clone();
            return u;
        }

        /**
         * This row written over {@code parent}, the row of the same name a Parent track or the shipped file holds:
         * each leaf this row writes wins, each it leaves out is the parent row's. Pure.
         */
        @Nonnull
        public Unlock over(@Nonnull Unlock parent) {
            Unlock u = new Unlock();
            u.id = id != null ? id : parent.id;
            u.enabled = enabled != null ? enabled : parent.enabled;
            u.at = at != null ? at.clone() : parent.at == null ? null : parent.at.clone();
            u.every = every != null ? every : parent.every;
            u.rewards = rewards != null ? rewards.clone() : parent.rewards == null ? null : parent.rewards.clone();
            u.auto = auto != null ? auto.clone() : parent.auto == null ? null : parent.auto.clone();
            u.text = text != null ? text : parent.text;
            return u;
        }

        /** Is the row switched on (unauthored means on)? */
        public boolean isEnabled() {
            return enabled == null || enabled;
        }

        /**
         * What this row is known by in a player's record and in its Claims' ids: its {@code Id}, lower-cased, or,
         * unauthored, a name built from its lowest At level and its Every ({@code at_2}, {@code every_4},
         * {@code at_2_every_4}; {@value #NO_LEVEL_KEY} for a row naming none), never its place in the list. Any
         * character other than a
         * letter, a digit, {@code _} or {@code -} reads as {@code _}, so a key never carries a Claim id's
         * {@code :}.
         */
        @Nonnull
        public String key() {
            String held = key;
            if (held == null) {
                held = deriveKey();
                key = held;
            }
            return held;
        }

        /**
         * {@link #key()} worked out; once per row instance, since every gain asks it of every row. A keyless row is
         * known by its lowest At level and its Every alone, which stay as they are when a later level is added
         * to a live row, so its paid mark keeps standing and no level it already paid pays again.
         */
        @Nonnull
        private String deriveKey() {
            String own = blankToNull(id);
            if (own != null) {
                return keyChars(own);
            }
            StringBuilder out = new StringBuilder();
            int lowest = at == null ? 0 : Arrays.stream(at).filter(l -> l >= 1).min().orElse(0);
            if (lowest > 0) {
                out.append("at_").append(lowest);
            }
            if (every() > 0) {
                out.append(out.length() == 0 ? "" : "_").append("every_").append(every());
            }
            return out.length() == 0 ? NO_LEVEL_KEY : out.toString();
        }

        /** {@code raw} as a key: lower-cased, every character but a letter, a digit, {@code _} and {@code -} as _. */
        @Nonnull
        static String keyChars(@Nonnull String raw) {
            String lower = raw.toLowerCase(Locale.ROOT);
            StringBuilder out = new StringBuilder(lower.length());
            for (int i = 0; i < lower.length(); i++) {
                char c = lower.charAt(i);
                out.append(Character.isLetterOrDigit(c) || c == '_' || c == '-' ? c : '_');
            }
            return out.toString();
        }

        /** The At levels as written, or an empty array. */
        @Nonnull
        public int[] atLevels() {
            return at == null ? new int[0] : at.clone();
        }

        /** The Every step, 0 when unauthored or not positive. */
        public int every() {
            return every == null || every <= 0 ? 0 : every;
        }

        /** Does this row pay at {@code level}: one of its At levels, or a multiple of its Every? */
        public boolean paysAt(int level) {
            if (level < 1) {
                return false;
            }
            if (at != null) {
                for (int l : at) {
                    if (l == level) {
                        return true;
                    }
                }
            }
            int step = every();
            return step > 0 && level % step == 0;
        }

        /** The first level above {@code level} this row pays at, or {@link Integer#MAX_VALUE} when none is. */
        public int nextLevelAfter(int level) {
            long next = Integer.MAX_VALUE;
            if (at != null) {
                for (int l : at) {
                    if (l > level && l >= 1 && l < next) {
                        next = l;
                    }
                }
            }
            int step = every();
            if (step > 0) {
                long multiple = ((long) Math.max(0, level) / step + 1) * step;
                next = Math.min(next, multiple);
            }
            return (int) Math.min(Integer.MAX_VALUE, next);
        }

        /** Does this row name any level at all? */
        public boolean namesALevel() {
            if (every() > 0) {
                return true;
            }
            if (at != null) {
                for (int l : at) {
                    if (l >= 1) {
                        return true;
                    }
                }
            }
            return false;
        }

        /** What one level of this row pays, as reward specs (rows its mod gate keeps out dropped); empty when none. */
        @Nonnull
        public List<RewardSpec> rewards() {
            List<RewardSpec> out = new ArrayList<>();
            if (rewards == null) {
                return out;
            }
            for (RewardEntryAsset entry : rewards) {
                RewardSpec spec = entry == null ? null : entry.toSpec();
                if (spec != null) {
                    out.add(spec);
                }
            }
            return List.copyOf(out);
        }

        /** The reward entries as written, for an audit (the mod gate's absent rows left out). */
        @Nonnull
        public RewardEntryAsset[] presentEntries() {
            return RewardEntryAsset.present(rewards);
        }

        /**
         * What one level of this row grants on the spot ({@code Auto}), as reward specs (rows its mod gate keeps out
         * dropped); empty when none.
         */
        @Nonnull
        public List<RewardSpec> autoRewards() {
            List<RewardSpec> out = new ArrayList<>();
            if (auto == null) {
                return out;
            }
            for (RewardEntryAsset entry : auto) {
                RewardSpec spec = entry == null ? null : entry.toSpec();
                if (spec != null) {
                    out.add(spec);
                }
            }
            return List.copyOf(out);
        }

        /** The {@code Auto} entries as written, for an audit (the mod gate's absent rows left out). */
        @Nonnull
        public RewardEntryAsset[] presentAutoEntries() {
            return RewardEntryAsset.present(auto);
        }
    }

    /** An unlock row's own words ({@code Text}): its {@code NameKey}, what a level of it pays. */
    public static final class UnlockText {

        @Nullable protected String nameKey;

        public static final BuilderCodec<UnlockText> CODEC = BuilderCodec.builder(UnlockText.class, UnlockText::new)
                .appendInherited(new KeyedCodec<>("NameKey", Codec.STRING, false),
                        (o, v) -> o.nameKey = v, o -> o.nameKey, (o, p) -> o.nameKey = p.nameKey)
                .documentation("The lang key naming what a level of this row pays on a track's road, written in "
                        + "full (\"yourmod.track.mining.cache\" reading \"Level {0} cache\", its level as {0}).").add()
                .build();

        public UnlockText() {
        }
    }
}
