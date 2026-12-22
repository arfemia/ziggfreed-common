package com.ziggfreed.common.loot.trigger;

import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.ziggfreed.common.asset.EditorDataSets;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.asset.SeasonLeaf;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.loot.LootRef;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.season.SeasonGate;

/**
 * Something extra a moment hands over, ON TOP of what the game already gives for it: a find in a
 * broken block, a bonus for a kill, an extra in a hand harvest, a find in work at a station. One row per file at
 * {@code Server/ZiggfreedCommon/BonusRows/<Id>.json}; the filename is the row's id, so prefix it
 * with your pack's own prefix, since two packs' rows with one filename are one row.
 *
 * <pre>{@code
 * {
 *   "When":   { "Kind": "BreakBlock", "Match": "Rock_*" },
 *   "Chance": { "Base": 2.0 },
 *   "Loot":   { "Rolls": [ { "Grants": { "Items": [ { "Item": "My_Pack_Geode", "Count": 1 } ] },
 *                            "Cue": "My_Pack_Geode_Found" } ] }
 * }
 * }</pre>
 *
 * <p>A row fires on every matching moment with no other gate: any block a player breaks that they
 * did not place, any kill credited to a player, any item a player harvests by hand, any work a player finishes at a
 * station that reports it. {@code Match} is
 * a name pattern or a set the thing's own files put it in ({@code ItemTag:Type=Ore},
 * {@code BlockFamily:Ore}, {@code NpcGroup:Goblin}; zc-core's {@code match.MatchKey}). Where several
 * rows match one name the exact name wins, then the pattern pinning down the most characters, then a
 * set key, then {@code *}; a calendar event's run is the
 * row's own {@code Season}; anything else more selective than a name (a skill, a held tool) belongs in
 * a roll's own {@code Conditions}. A row with no {@code Loot} is a deliberate hole that stops a
 * broader pattern covering the name; {@code Enabled: false} takes the row out entirely, and so does
 * its {@code Season} while that event is not running. A server owner retunes or switches off a row
 * by id in {@code mods/ziggfreedcommon/bonus-rows.json} ({@link BonusRowOwnerLayers}).
 *
 * <p>A row's {@code Group} says which rows it competes with: rows of one group give one answer for a
 * name, and each group answers on its own, so a mod's rows in a group of their own pay beside every
 * other mod's and a narrower row elsewhere never takes their place. {@code AddsYield: false} keeps a
 * written {@code Chance} exactly as written, with no moment yield added.
 *
 * <p>A family of rows, one per member of a roster, is one file of the bonus row generators
 * ({@code Server/ZiggfreedCommon/BonusRowGenerators/}, zc-objectives'), which write ordinary rows under these files.
 */
public final class BonusRowAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, BonusRowAsset>> {

    /** Where the rows live under a pack's {@code Server/} folder. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/BonusRows";

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable private When when;
    @Nullable private FactorFormula chance;
    @Nullable private LootRef loot;
    @Nullable private Boolean enabled;
    @Nullable private String season;
    @Nullable private GateSpec requires;
    @Nullable private String group;
    @Nullable private Boolean addsYield;
    @Nullable private Condition[] holder;
    @Nullable private Harvested harvested;
    @Nullable private String findKey;
    /** The live part of {@link #requires}, lifted once per instance ({@link StoreGates#live}). */
    @Nullable private volatile GateSpec[] live;

    /**
     * WHEN the row fires: the moment, and which block, mob, item or station within it. The bonus rows' dialect of
     * zc-core's {@code match.When}: its {@code Kind} reads as an objective kind id ({@link #kindId()}), so a row may
     * write {@code BREAK_BLOCK}, {@code KILL_ENTITY}, {@code PICKUP_ITEM} or {@code WORK_STATION} as well as its first
     * spellings, and the table matches it through the shared {@code MomentTable}.
     */
    public static final class When {

        @Nullable protected String kind;
        @Nullable protected String match;

        public static final BuilderCodec<When> CODEC = BuilderCodec.builder(When.class, When::new)
                .appendInherited(new KeyedCodec<>("Kind", Codec.STRING, false),
                        (o, v) -> o.kind = v, o -> o.kind, (o, p) -> o.kind = p.kind)
                .metadata(EditorSchema.oneOfDocumented(
                        "BreakBlock", "Fires when a player breaks a matching block they did not place",
                        "KillMob", "Fires when a player is credited with killing a matching mob",
                        "PickupItem", "Fires when a player harvests a matching item by hand, after the harvest lands",
                        "WorkStation", "Fires each time a player finishes a piece of work at a matching station",
                        "BREAK_BLOCK", "The same moment as BreakBlock, by its objective kind id",
                        "KILL_ENTITY", "The same moment as KillMob, by its objective kind id",
                        "PICKUP_ITEM", "The same moment as PickupItem, by its objective kind id",
                        "WORK_STATION", "The same moment as WorkStation, by its objective kind id"))
                .documentation("Which moment this row answers for: \"BreakBlock\", \"KillMob\", \"PickupItem\" or "
                        + "\"WorkStation\", or the same four by their objective kind ids, \"BREAK_BLOCK\", "
                        + "\"KILL_ENTITY\", \"PICKUP_ITEM\" and \"WORK_STATION\". Each fires with no other gate; "
                        + "WorkStation needs a mod whose stations report finished work, and hands what it finds to "
                        + "the worker. A row naming no moment never fires, and /zigloot validate names it.").add()
                .appendInherited(new KeyedCodec<>("Match", Codec.STRING, false),
                        (o, v) -> o.match = v, o -> o.match, (o, p) -> o.match = p.match)
                .documentation("Which block, mob, item or station, as a name pattern: \"Rock_Stone\" exactly, "
                        + "\"Rock_*\" starting with, \"*_Cracked\" ending with, \"*Geode*\" anywhere in the "
                        + "name, \"*\" everything. "
                        + com.ziggfreed.common.match.When.MATCH_FORMS // FQN-OK: this nested class is also named When
                        + " Where several pattern rows match one name the one pinning down the most "
                        + "characters wins. Omit it to cover everything in the moment.").add()
                .build();

        public When() {
        }

        /** Java-side factory; sets the same fields the codec fills. */
        @Nonnull
        public static When of(@Nullable BonusMoment moment, @Nullable String match) {
            When when = new When();
            when.kind = moment == null ? null : moment.token();
            when.match = match;
            return when;
        }

        /** The moment named, or null when none was named or the name was unknown. */
        @Nullable
        public BonusMoment moment() {
            return BonusMoment.parse(kind);
        }

        /**
         * The objective kind id the row answers for ({@code BREAK_BLOCK}, {@code KILL_ENTITY},
         * {@code PICKUP_ITEM}, {@code WORK_STATION}), or null when it names no bonus moment.
         */
        @Nullable
        public String kindId() {
            BonusMoment moment = moment();
            return moment == null ? null : moment.kindId();
        }

        /** This group as zc-core's shared matcher (its kind as the kind id), for a reader of {@code When}. */
        @Nonnull
        public com.ziggfreed.common.match.When toWhen() { // FQN-OK: this nested class is also named When
            return com.ziggfreed.common.match.When.of(kindId(), match, null); // FQN-OK: as above
        }

        /** The moment exactly as authored, for a message that has to quote an unknown one. */
        @Nonnull
        public String rawKind() {
            return kind == null ? "" : kind.trim();
        }

        /** The key (a name pattern or a set key), trimmed; blank means everything in the moment. */
        @Nonnull
        public String match() {
            return match == null ? "" : match.trim();
        }
    }

    /**
     * What a {@code PickupItem} row asks of the block the harvest was of (zc-objectives' harvest payload: the block, its
     * state at the harvest, how long it sat at its last stage), each leaf asking nothing when unwritten: a trap's baited
     * catch, a crop left ripe a while. A harvest that names no block (a loose item picked) fails a row that writes any.
     */
    public static final class Harvested {

        @Nullable protected String match;
        @Nullable protected String state;
        @Nullable protected Double minFullSeconds;

        public static final BuilderCodec<Harvested> CODEC = BuilderCodec.builder(Harvested.class, Harvested::new)
                .appendInherited(new KeyedCodec<>("Match", Codec.STRING, false),
                        (o, v) -> o.match = v, o -> o.match, (o, p) -> o.match = p.match)
                .documentation("The block harvested, as a name pattern or a set key (BlockFamily:Fishing_Trap). Any "
                        + "block when unauthored.").add()
                .appendInherited(new KeyedCodec<>("State", Codec.STRING, false),
                        (o, v) -> o.state = v, o -> o.state, (o, p) -> o.state = p.state)
                .documentation("The block's state at the harvest, as a name pattern (Baited_*), any case. Any state "
                        + "when unauthored.").add()
                .appendInherited(new KeyedCodec<>("MinFullSeconds", Codec.DOUBLE, false),
                        (o, v) -> o.minFullSeconds = v, o -> o.minFullSeconds,
                        (o, p) -> o.minFullSeconds = p.minFullSeconds)
                .documentation("The least time the block sat at its last stage before the harvest, in seconds (a "
                        + "trap left full a while). No least when unauthored.").add()
                .build();

        public Harvested() {
        }

        /** The block key, trimmed; blank asks nothing. */
        @Nonnull
        public String match() {
            return match == null ? "" : match.trim();
        }

        /** The state pattern, trimmed; blank asks nothing. */
        @Nonnull
        public String state() {
            return state == null ? "" : state.trim();
        }

        /** The least seconds full, or null to ask nothing. */
        @Nullable
        public Double minFullSeconds() {
            return minFullSeconds == null || !Double.isFinite(minFullSeconds) ? null : minFullSeconds;
        }
    }

    public static final AssetBuilderCodec<String, BonusRowAsset> CODEC = SeasonLeaf.append(AssetBuilderCodec.builder(
                    BonusRowAsset.class,
                    BonusRowAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id,
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .appendInherited(new KeyedCodec<>("When", When.CODEC, false),
                    (a, v) -> a.when = v, a -> a.when, (a, p) -> a.when = p.when)
            .documentation("Which moments this row answers for: the Kind of moment, and the name pattern "
                    + "or the ItemTag, BlockFamily or NpcGroup key within it. A row that names no moment never "
                    + "fires.").add()
            .appendInherited(new KeyedCodec<>("Chance", FactorFormula.codec(EditorDataSets.FACTORS), false),
                    (a, v) -> a.chance = v, a -> a.chance, (a, p) -> a.chance = p.chance)
            .documentation("How likely the row is, as a PERCENT: Base plus each factor's value * Weight, "
                    + "held inside Clamp, so 5 is five percent, not 0.05. The moment's yield (a break's or "
                    + "a harvest's gathering yield, a kill's kill yield) adds to it unless AddsYield is "
                    + "false, so {\"Base\": 0} is as likely as the player's own yield. Omit it and the row "
                    + "always fires, leaving the odds to the rolls in its Loot.").add()
            .appendInherited(new KeyedCodec<>("Loot", LootRef.CODEC, false),
                    (a, v) -> a.loot = v, a -> a.loot, (a, p) -> a.loot = p.loot)
            .documentation("What the moment hands over: shared Lootables by id (a named table's Pool "
                    + "draws too), Rolls written here, or both. A Moment_Item reward hands over another of "
                    + "the harvested stack in a PickupItem row, and another of what the broken block drops "
                    + "(its own breaking item) in a BreakBlock row. A Cue on a roll names the "
                    + "FeedbackMoment that announces the find; a find with no Cue is announced by the "
                    + "library's own note. A row granting nothing is a deliberate hole that stops a broader "
                    + "pattern covering the same name.").add()
            .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled, (a, p) -> a.enabled = p.enabled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Set false to take this row out of the table entirely, which lets a broader "
                    + "pattern cover the same names again. To keep the row but hand nothing over, leave it "
                    + "on and write no Loot.").add()
            .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                    (a, v) -> a.requires = v, a -> a.requires, (a, p) -> a.requires = p.requires)
            .documentation(StoreGates.DOCUMENTATION).add()
            .appendInherited(new KeyedCodec<>("Group", Codec.STRING, false),
                    (a, v) -> a.group = v, a -> a.group, (a, p) -> a.group = p.group)
            .documentation("The rows this row competes with. Rows in one Group give one answer for a name, the "
                    + "most specific; each Group answers on its own, so a row in a Group of its own pays beside "
                    + "the best row of every other Group, and a narrower row elsewhere never takes its place. Leave "
                    + "it out for the shared Group every row joins by default. Case is ignored.").add()
            .appendInherited(new KeyedCodec<>("AddsYield", Codec.BOOLEAN, false),
                    (a, v) -> a.addsYield = v, a -> a.addsYield, (a, p) -> a.addsYield = p.addsYield)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Whether the moment's yield adds to the Chance this row writes: a break's or a hand "
                    + "harvest's gathering yield, a kill's kill yield. Set false to keep the Chance exactly as "
                    + "written. A row writing no Chance always fires either way.").add()
            .appendInherited(new KeyedCodec<>("Holder", new ArrayCodec<>(Condition.CODEC, Condition[]::new), false),
                    (a, v) -> a.holder = v, a -> a.holder, (a, p) -> a.holder = p.holder)
            .documentation("Entity conditions every one of which must hold on the player at the moment, asked before "
                    + "the chance (InFluid for a find dug while standing in water, ZigBlocksNear for one near ruins). "
                    + "None when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Harvested", Harvested.CODEC, false),
                    (a, v) -> a.harvested = v, a -> a.harvested, (a, p) -> a.harvested = p.harvested)
            .documentation("For a PickupItem row: what the block harvested must be (its block, its state, how long "
                    + "it sat full). Nothing asked when unauthored.").add()
            .appendInherited(new KeyedCodec<>("FindKey", Codec.STRING, false),
                    (a, v) -> a.findKey = v, a -> a.findKey, (a, p) -> a.findKey = p.findKey)
            .documentation("The lang key of the headline this row's find is announced under, in place of the "
                    + "library's own \"Lucky find!\": the same one note, under the same player switch. A roll that "
                    + "writes a Cue announces itself instead. The library's own words when unauthored.").add(),
                    (a, v) -> a.season = v, a -> a.season)
            .build();

    public BonusRowAsset() {
    }

    /** Java-side factory; sets the same fields the codec fills. */
    @Nonnull
    public static BonusRowAsset of(@Nullable BonusMoment moment, @Nullable String match,
            @Nullable FactorFormula chance, @Nullable LootRef loot, @Nullable Boolean enabled) {
        BonusRowAsset asset = new BonusRowAsset();
        asset.when = When.of(moment, match);
        asset.chance = chance;
        asset.loot = loot;
        asset.enabled = enabled;
        return asset;
    }

    @Override
    public String getId() {
        return id;
    }

    /** The moment group, or null when the file wrote none. */
    @Nullable
    public When getWhen() {
        return when;
    }

    /** The conditions asked of the player before the chance; empty when unwritten. */
    @Nonnull
    public Condition[] holder() {
        return holder == null ? new Condition[0] : holder;
    }

    /** What a harvest's block must be, or null to ask nothing. */
    @Nullable
    public Harvested harvested() {
        return harvested;
    }

    /** The lang key of this row's find headline, trimmed, or null for the library's own words. */
    @Nullable
    public String findKey() {
        return findKey == null || findKey.isBlank() ? null : findKey.trim();
    }

    /** The moment this row answers for, or null when none was named or the name was unknown. */
    @Nullable
    public BonusMoment moment() {
        return when == null ? null : when.moment();
    }

    /** The key (a name pattern or a set key); blank means everything in its moment. */
    @Nonnull
    public String match() {
        return when == null ? "" : when.match();
    }

    /** The odds the row states for itself as a percent, or null to always fire. */
    @Nullable
    public FactorFormula getChance() {
        return chance;
    }

    @Nullable
    public LootRef getLoot() {
        return loot;
    }

    /** True unless the row was switched off. */
    public boolean isEnabled() {
        return enabled == null || enabled;
    }

    /** The group this row competes in, trimmed and lower-cased; blank for the shared group. */
    @Nonnull
    public String getGroup() {
        return group == null ? "" : group.trim().toLowerCase(Locale.ROOT);
    }

    /** Whether the moment's yield adds to a {@code Chance} this row writes; true unless set false. */
    public boolean addsYield() {
        return addsYield == null || addsYield;
    }

    /**
     * The calendar event this row belongs to, trimmed, or null when it rolls all year. Out of its
     * season the row is out of the table, exactly as {@code Enabled: false} would leave it.
     */
    @Nullable
    public String getSeason() {
        return SeasonGate.normalize(season);
    }

    /**
     * What a player must meet for this row to pay, or null when it authors none: its plain mod-presence
     * condition decides whether the row loads at all, and every other condition is asked of the player the
     * moment fires for ({@link #liveRequires}).
     */
    @Nullable
    public GateSpec requires() {
        return requires;
    }

    /** The part of {@link #requires()} asked of the player per moment, lifted once; null when nothing is. */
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
