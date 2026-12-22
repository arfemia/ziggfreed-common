package com.ziggfreed.common.proc;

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
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType;
import com.ziggfreed.common.asset.EditorDataSets;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.util.Internal;

/**
 * A held effect: a native effect a player wears, with no end, while a pick or a stat says so (an aura, a stance, a
 * guard rule, a talent's cue), and loses cleanly the moment it no longer does. One per file at
 * {@code Server/ZiggfreedCommon/HeldEffects/<Id>.json}; a server owner retunes or switches one off by id in
 * {@code mods/ziggfreedcommon/held-effects.json}.
 *
 * <pre>{@code
 * {
 *   "Effect": "My_Braced",
 *   "Requires": { "Factors": [ { "Factor": "ziggfreedcommon:track_pick", "Param": "Polearms/My_Brace", "Min": 1 } ] },
 *   "Holder": [ { "Id": "ZigCrouching" } ]
 * }
 * }</pre>
 *
 * <p>It is held while its {@code Requires} passes, its {@code Stat} (when written) reads above 0 and every
 * {@code Holder} condition holds, read a few times a second; a condition the engine can say on its own belongs in
 * the effect's own {@code ApplyConditions}, which the engine checks every tick. {@code Hold} makes the hold stand a
 * while before the effect goes on (a stance planted), {@code Linger} keeps it on a while after (a cover that fades).
 * Only an effect worn with no end is taken off, so a timed apply of the same effect by something else is left alone.
 * {@code Reach} makes it an aura: while it is on, the holder's allies (or the creatures their taunt holds) in reach
 * wear it too, applied a moment at a time with the holder as its owner and kept up while they stay, so nothing is
 * left on anyone once they step away, the hold ends or the holder leaves.
 */
@Internal
public final class HeldEffectAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, HeldEffectAsset>> {

    /** Where the held effects live under a pack's {@code Server/} folder. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/HeldEffects";

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable protected Boolean isAbstract;
    @Nullable protected Boolean enabled;
    @Nullable protected String effect;
    @Nullable protected GateSpec requires;
    @Nullable protected String stat;
    @Nullable protected Condition[] holder;
    @Nullable protected FactorFormula hold;
    @Nullable protected FactorFormula linger;
    @Nullable protected Reach reach;
    @Nullable protected String sense;
    @Nullable protected LightSpec light;
    @Nullable protected SwapBlocksStep swapBlocks;
    @Nullable protected PullItemsStep pullItems;
    @Nullable protected Fetch fetch;
    @Nullable private volatile GateSpec[] live;

    /**
     * The Reach group: the others the effect reaches while it is on, an aura: the holder's allies, or the creatures
     * their taunt holds, in reach and meeting the group's conditions, each wearing the effect for a moment at a time,
     * kept up while they stay in reach and it stays on, so it comes off on its own soon after either ends (or the
     * holder goes).
     */
    public static final class Reach {

        /** The radius in blocks unless written. */
        public static final double DEFAULT_RADIUS = 8.0;

        /** The farthest it reaches, whatever {@code Radius} says. */
        public static final double RADIUS_CAP = 64.0;

        /** How many it reaches unless written. */
        public static final int DEFAULT_MAX = 8;

        /** The most it ever reaches, whatever {@code Max} says. */
        public static final int MAX_CAP = 32;

        @Nullable protected Boolean allies;
        @Nullable protected Boolean taunted;
        @Nullable protected Double radius;
        @Nullable protected Integer max;
        @Nullable protected Integer min;
        @Nullable protected Integer enemyPlayers;
        @Nullable protected Boolean behind;
        @Nullable protected Boolean self;
        @Nullable protected Condition[] conditions;
        @Nullable protected Boolean owned;
        @Nullable protected Boolean tamed;
        @Nullable protected Boolean friends;
        @Nullable protected ShareRow[] share;

        /**
         * One row of the Share group: a stat each one reached is given while the aura reaches it, worked out from the
         * holder each pass: its {@code Amount} formula (read on the holder: a talent's ranks), plus its {@code Percent}
         * of the holder's own points of that stat, rounded to whole points and summed over every live file of the
         * holder's that gives it. A {@code Stat} ending in {@code *} names every loaded stat it starts (a share of every
         * resistance the holder has: {@code DamageResist*}). With {@code Every} written it is a regain instead: the
         * stat moves by {@code Amount} percent of its range every {@code Every} seconds (Health, 1, every 5: a
         * hundredth of its health every five seconds), its maximum untouched.
         */
        public static final class ShareRow {

            /** The longest a regain may wait between two steps, in seconds. */
            public static final double EVERY_CAP = 60.0;

            @Nullable protected String stat;
            @Nullable protected FactorFormula amount;
            @Nullable protected Double percent;
            @Nullable protected Double every;
            @Nullable protected Boolean ofMax;

            public static final BuilderCodec<ShareRow> CODEC = BuilderCodec.builder(ShareRow.class, ShareRow::new)
                    .append(new KeyedCodec<>("Stat", Codec.STRING, false), (o, v) -> o.stat = v, o -> o.stat)
                    .documentation("The stat given, by id (DamageBonus, DamageResist, Health), or ending in * for "
                            + "every loaded stat whose id starts so (DamageResist* names the every-type resistance "
                            + "and each type's own).").add()
                    .append(new KeyedCodec<>("Amount", FactorFormula.codec(EditorDataSets.FACTORS), false),
                            (o, v) -> o.amount = v, o -> o.amount)
                    .documentation("Points given, a formula read on the holder (a talent's ranks times its points); "
                            + "with Every, the percent of the stat's range regained each step. None when "
                            + "unauthored.").add()
                    .append(new KeyedCodec<>("Percent", Codec.DOUBLE, false), (o, v) -> o.percent = v, o -> o.percent)
                    .metadata(EditorSchema.defaultValue(0.0))
                    .documentation("This share, in percent, of the holder's own points of the stat, added to Amount "
                            + "(50: half of what the holder has). Never read with Every. 0 when unauthored.").add()
                    .append(new KeyedCodec<>("Every", Codec.DOUBLE, false), (o, v) -> o.every = v, o -> o.every)
                    .documentation("Make it a regain: seconds between two steps, never past 60, each step moving the "
                            + "stat by Amount percent of its range. A raised maximum when unauthored.").add()
                    .append(new KeyedCodec<>("OfMax", Codec.BOOLEAN, false), (o, v) -> o.ofMax = v, o -> o.ofMax)
                    .metadata(EditorSchema.defaultValue(false))
                    .documentation("True: Amount (and Percent) is a percent of each one's own maximum of the stat, "
                            + "never points (Health, 25: a quarter more max health, whatever the creature's size). "
                            + "Never read with Every. Points when unauthored.").add()
                    .build();

            public ShareRow() {
            }

            /** Is the share a percent of each one's own maximum of the stat, never points? */
            public boolean ofMax() {
                return Boolean.TRUE.equals(ofMax) && everySeconds() == 0;
            }

            @Nullable
            public String stat() {
                return stat == null || stat.isBlank() ? null : stat.trim();
            }

            @Nullable
            public FactorFormula amount() {
                return amount;
            }

            public double percent() {
                return percent == null || !Double.isFinite(percent) ? 0.0 : percent;
            }

            /** The seconds between two regain steps, held to [1, {@value #EVERY_CAP}], or 0 for a raised maximum. */
            public int everySeconds() {
                if (every == null || !Double.isFinite(every) || every <= 0.0) {
                    return 0;
                }
                return (int) Math.max(1L, Math.min((long) EVERY_CAP, Math.round(every)));
            }
        }

        public static final BuilderCodec<Reach> CODEC = BuilderCodec.builder(Reach.class, Reach::new)
                .appendInherited(new KeyedCodec<>("Allies", Codec.BOOLEAN, false),
                        (o, v) -> o.allies = v, o -> o.allies, (o, p) -> o.allies = p.allies)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the holder's allies in reach (the members of their party, or with no party "
                        + "every other player while the world's PvP is off). False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Taunted", Codec.BOOLEAN, false),
                        (o, v) -> o.taunted = v, o -> o.taunted, (o, p) -> o.taunted = p.taunted)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the creatures in reach the holder's taunt holds right now (pinned onto them, "
                        + "or locked on them while their area taunt is open). False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Radius", Codec.DOUBLE, false),
                        (o, v) -> o.radius = v, o -> o.radius, (o, p) -> o.radius = p.radius)
                .metadata(EditorSchema.defaultValue(DEFAULT_RADIUS))
                .documentation("How far, in blocks, from the holder, never past 64. 8 when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Max", Codec.INTEGER, false),
                        (o, v) -> o.max = v, o -> o.max, (o, p) -> o.max = p.max)
                .metadata(EditorSchema.defaultValue((long) DEFAULT_MAX))
                .documentation("The most it reaches, nearest first, never past 32. 8 when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Min", Codec.INTEGER, false),
                        (o, v) -> o.min = v, o -> o.min, (o, p) -> o.min = p.min)
                .metadata(EditorSchema.defaultValue(0L))
                .documentation("How many others must be in reach (meeting the conditions) for the hold to stand at "
                        + "all (2: with two or more allies near), the holder not counted. 0 when unauthored.").add()
                .appendInherited(new KeyedCodec<>("EnemyPlayers", Codec.INTEGER, false),
                        (o, v) -> o.enemyPlayers = v, o -> o.enemyPlayers, (o, p) -> o.enemyPlayers = p.enemyPlayers)
                .metadata(EditorSchema.defaultValue(0L))
                .documentation("How many enemy players must be within Radius of the holder for the hold to stand "
                        + "(1: only while an enemy player is near). An enemy player is another living player the "
                        + "holder may harm: the world's PvP is on and they are not in the holder's party. Creatures "
                        + "never count, so the effect stays off against monsters. 0 when unauthored: no enemy "
                        + "needed.").add()
                .appendInherited(new KeyedCodec<>("Behind", Codec.BOOLEAN, false),
                        (o, v) -> o.behind = v, o -> o.behind, (o, p) -> o.behind = p.behind)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: only those behind the holder (on the far side of the way they look). False "
                        + "when unauthored: all around.").add()
                .appendInherited(new KeyedCodec<>("Self", Codec.BOOLEAN, false),
                        (o, v) -> o.self = v, o -> o.self, (o, p) -> o.self = p.self)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("False: only the others wear it, never the holder. True when unauthored: the holder "
                        + "wears it too, as every held effect is worn.").add()
                .appendInherited(new KeyedCodec<>("Conditions",
                                new ArrayCodec<>(Condition.CODEC, Condition[]::new), false),
                        (o, v) -> o.conditions = v, o -> o.conditions, (o, p) -> o.conditions = p.conditions)
                .documentation("Entity conditions each one reached must meet (Sprinting: only allies who sprint). "
                        + "None when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Owned", Codec.BOOLEAN, false),
                        (o, v) -> o.owned = v, o -> o.owned, (o, p) -> o.owned = p.owned)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the creatures in reach that act for the holder (their companions, summons and "
                        + "the animals they tamed, as the mods that keep them say). False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Tamed", Codec.BOOLEAN, false),
                        (o, v) -> o.tamed = v, o -> o.tamed, (o, p) -> o.tamed = p.tamed)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the tamed creatures in reach, anyone's (the Zig_Tamed NPC group, and every "
                        + "creature some player owns), the holder's own first. False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Friends", Codec.BOOLEAN, false),
                        (o, v) -> o.friends = v, o -> o.friends, (o, p) -> o.friends = p.friends)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the holder's friends and no one else: their allies and the creatures in reach "
                        + "that act for the holder or for an ally (companions, summons, tamed animals), never a wild "
                        + "animal, an enemy player or the pet of a player who is no ally (with PvP on, one outside the "
                        + "party; with PvP off every player is an ally, so every player's pet is in). False when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("Share", new ArrayCodec<>(ShareRow.CODEC, ShareRow[]::new), false),
                        (o, v) -> o.share = v, o -> o.share, (o, p) -> o.share = p.share)
                .documentation("Stats each one reached is given while it is reached (never the holder), worked out "
                        + "from the holder: a talent's points through Amount, a share of the holder's own through "
                        + "Percent, a regain through Every. With Share written the file may name no Effect. None when "
                        + "unauthored.").add()
                .build();

        public Reach() {
        }

        public boolean owned() {
            return Boolean.TRUE.equals(owned);
        }

        public boolean tamed() {
            return Boolean.TRUE.equals(tamed);
        }

        public boolean friends() {
            return Boolean.TRUE.equals(friends);
        }

        @Nonnull
        public ShareRow[] share() {
            return share == null ? new ShareRow[0] : share;
        }

        public boolean allies() {
            return Boolean.TRUE.equals(allies);
        }

        public boolean taunted() {
            return Boolean.TRUE.equals(taunted);
        }

        /** The reach in blocks, held to [0, {@value #RADIUS_CAP}]. */
        public double radius() {
            return radius == null || !Double.isFinite(radius) ? DEFAULT_RADIUS
                    : Math.max(0.0, Math.min(RADIUS_CAP, radius));
        }

        /** Is {@code Radius} written past {@value #RADIUS_CAP}, so it is held there? */
        public boolean radiusPastCap() {
            return radius != null && Double.isFinite(radius) && radius > RADIUS_CAP;
        }

        public int max() {
            return Math.max(0, Math.min(MAX_CAP, max == null ? DEFAULT_MAX : max));
        }

        public int min() {
            return Math.max(0, min == null ? 0 : min);
        }

        /** The enemy players the hold needs within the radius; 0 when none are. */
        public int enemyPlayers() {
            return enemyPlayers == null ? 0 : Math.max(0, enemyPlayers);
        }

        public boolean behind() {
            return Boolean.TRUE.equals(behind);
        }

        public boolean self() {
            return self == null || self;
        }

        @Nonnull
        public Condition[] conditions() {
            return conditions == null ? new Condition[0] : conditions;
        }

        /** Does it name no one to reach (no allies, taunted, owned or tamed creatures)? */
        public boolean reachesNoKind() {
            return !allies() && !taunted() && !owned() && !tamed() && !friends();
        }
    }

    public static final AssetBuilderCodec<String, HeldEffectAsset> CODEC = AssetBuilderCodec.builder(
                    HeldEffectAsset.class,
                    HeldEffectAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id,
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .append(new KeyedCodec<>("Abstract", Codec.BOOLEAN, false), (a, v) -> a.isAbstract = v, a -> a.isAbstract)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("A skeleton other files take their fields from through Parent. Never inherited. False "
                    + "when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled, (a, p) -> a.enabled = p.enabled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Set false to switch it off: the effect comes off. True when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Effect", Codec.STRING, false),
                    (a, v) -> a.effect = v, a -> a.effect, (a, p) -> a.effect = p.effect)
            .metadata(EditorSchema.assetRef(EntityEffect.class))
            .documentation("The native effect held, by id, worn with no end.").add()
            .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                    (a, v) -> a.requires = v, a -> a.requires, (a, p) -> a.requires = p.requires)
            .documentation(StoreGates.DOCUMENTATION).add()
            .appendInherited(new KeyedCodec<>("Stat", Codec.STRING, false),
                    (a, v) -> a.stat = v, a -> a.stat, (a, p) -> a.stat = p.stat)
            .metadata(EditorSchema.assetRef(EntityStatType.class))
            .documentation("A native stat that must read above 0 (its maximum, where gear, effects and picks "
                    + "raise it). Not asked when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Holder", new ArrayCodec<>(Condition.CODEC, Condition[]::new), false),
                    (a, v) -> a.holder = v, a -> a.holder, (a, p) -> a.holder = p.holder)
            .documentation("Entity conditions every one of which must hold on the player (ZigCrouching, "
                    + "ZigMoving). None when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Hold", FactorFormula.codec(EditorDataSets.FACTORS), false),
                    (a, v) -> a.hold = v, a -> a.hold, (a, p) -> a.hold = p.hold)
            .documentation("Seconds the hold must stand, unbroken, before the effect goes on, a formula (a guard "
                    + "held two seconds; a talent's rank shortens it). On at once when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Linger", FactorFormula.codec(EditorDataSets.FACTORS), false),
                    (a, v) -> a.linger = v, a -> a.linger, (a, p) -> a.linger = p.linger)
            .documentation("Seconds the effect stays on after the hold stops standing, a formula; a hold that "
                    + "stands again inside them keeps it on. Off at once when unauthored. A file switched off, or "
                    + "whose Requires fails, takes it off at once.").add()
            .appendInherited(new KeyedCodec<>("Reach", Reach.CODEC, false),
                    (a, v) -> a.reach = v, a -> a.reach, (a, p) -> a.reach = p.reach)
            .documentation("Make it an aura: while it is on, the holder's allies (or the creatures their taunt "
                    + "holds) in reach wear it too, a moment at a time, so it leaves them soon after they step out of "
                    + "reach or it goes off. Worn by the holder alone when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Sense", Codec.STRING, false),
                    (a, v) -> a.sense = v, a -> a.sense, (a, p) -> a.sense = p.sense)
            .metadata(EditorSchema.assetRef(SenseAsset.class))
            .documentation("A sense (Server/ZiggfreedCommon/Senses) kept up while this is on: what it shows is marked "
                    + "to the holder alone (and their allies near, with its Party). A file may name a sense and no "
                    + "Effect. None when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Light", LightSpec.CODEC, false),
                    (a, v) -> a.light = v, a -> a.light, (a, p) -> a.light = p.light)
            .documentation("A light the holder shines while this is on (the engine's own dynamic light, as a held "
                    + "torch's), its Color and Radius read; with Reach, each ally reached shines it too, unless they "
                    + "shine their own. The brightest of a holder's held lights wins. A file may name a light and no "
                    + "Effect. None when unauthored.").add()
            .appendInherited(new KeyedCodec<>("SwapBlocks", SwapBlocksStep.CODEC, false),
                    (a, v) -> a.swapBlocks = v, a -> a.swapBlocks, (a, p) -> a.swapBlocks = p.swapBlocks)
            .documentation("While it is on, trade the blocks around the holder's feet for another, each cell coming "
                    + "back as it was once they move on (ice under a player crossing water). Asked like the holder's "
                    + "own building. Nothing swapped when unauthored.").add()
            .appendInherited(new KeyedCodec<>("PullItems", PullItemsStep.CODEC, false),
                    (a, v) -> a.pullItems = v, a -> a.pullItems, (a, p) -> a.pullItems = p.pullItems)
            .documentation("While it is on, loose items around the holder come to them, a little further than the "
                    + "game's own pickup reaches (its Radius a formula a stat may raise). Nothing pulled when "
                    + "unauthored.").add()
            .appendInherited(new KeyedCodec<>("Fetch", Fetch.CODEC, false),
                    (a, v) -> a.fetch = v, a -> a.fetch, (a, p) -> a.fetch = p.fetch)
            .documentation("While it is on, each creature its Reach reaches brings the holder the loose items lying "
                    + "near it, set down at their feet for the game's own pickup. None when unauthored.").add()
            .build();

    /**
     * The Fetch group: while the file is on, each creature its {@code Reach} reaches brings the holder the loose items
     * lying within {@code Radius} blocks of it, every {@code Every} seconds: each such item is set down at the
     * holder's feet, where the game's own pickup takes it (a full bag leaves it lying there).
     */
    public static final class Fetch {

        /** Seconds between two fetches unless written. */
        public static final double DEFAULT_EVERY = 3.0;

        /** The farthest a creature fetches from, in blocks. */
        public static final double RADIUS_CAP = 24.0;

        @Nullable protected FactorFormula radius;
        @Nullable protected Double every;

        public static final BuilderCodec<Fetch> CODEC = BuilderCodec.builder(Fetch.class, Fetch::new)
                .append(new KeyedCodec<>("Radius", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.radius = v, o -> o.radius)
                .documentation("How far from each creature it fetches from, in blocks, a formula read on the holder "
                        + "(a talent's rank), never past 24. Nothing when unauthored.").add()
                .append(new KeyedCodec<>("Every", Codec.DOUBLE, false), (o, v) -> o.every = v, o -> o.every)
                .metadata(EditorSchema.defaultValue(DEFAULT_EVERY))
                .documentation("Seconds between two fetches, at least 1. 3 when unauthored.").add()
                .build();

        public Fetch() {
        }

        @Nullable
        public FactorFormula radius() {
            return radius;
        }

        public double every() {
            return every == null || !Double.isFinite(every) || every <= 0.0 ? DEFAULT_EVERY : Math.max(1.0, every);
        }
    }

    public HeldEffectAsset() {
    }

    @Override
    public String getId() {
        return id;
    }

    public boolean isAbstract() {
        return Boolean.TRUE.equals(isAbstract);
    }

    public boolean isEnabled() {
        return enabled == null || enabled;
    }

    @Nullable
    public String effect() {
        return effect == null || effect.isBlank() ? null : effect.trim();
    }

    @Nullable
    public GateSpec requires() {
        return requires;
    }

    /** The part of {@link #requires()} asked of the player, lifted once; null when nothing is. */
    @Nullable
    public GateSpec liveRequires() {
        GateSpec[] held = live;
        if (held == null) {
            held = new GateSpec[] {StoreGates.live(requires)};
            live = held;
        }
        return held[0];
    }

    @Nullable
    public String stat() {
        return stat == null || stat.isBlank() ? null : stat.trim();
    }

    @Nonnull
    public Condition[] holderConditions() {
        return holder == null ? new Condition[0] : holder;
    }

    @Nullable
    public FactorFormula hold() {
        return hold;
    }

    @Nullable
    public FactorFormula linger() {
        return linger;
    }

    /** The others it reaches as an aura, or null when only the holder wears it. */
    @Nullable
    public Reach reach() {
        return reach;
    }

    /** The sense it keeps up while on, by id, or null. */
    @Nullable
    public String sense() {
        return sense == null || sense.isBlank() ? null : sense.trim();
    }

    /** The light it shines while on, or null. */
    @Nullable
    public LightSpec light() {
        return light;
    }

    /**
     * Does it do anything while on: an effect worn, a sense kept up, a light shone, blocks swapped or items pulled
     * around the holder, or what {@link #carriesMore()} names?
     */
    public boolean carriesAnything() {
        return effect() != null || sense() != null || light != null || swapBlocks != null || pullItems != null
                || carriesMore();
    }

    /** The blocks it swaps around the holder while it is on, or null. */
    @Nullable
    public SwapBlocksStep swapBlocks() {
        return swapBlocks;
    }

    /** The loose items it pulls to the holder while it is on, or null. */
    @Nullable
    public PullItemsStep pullItems() {
        return pullItems;
    }

    /** What the creatures it reaches fetch for the holder, or null for nothing. */
    @Nullable
    public Fetch fetch() {
        return fetch;
    }

    /** Does it carry anything but its effect: a Share on its Reach, or a Fetch with a Reach? */
    public boolean carriesMore() {
        return reach != null && (reach.share().length > 0 || fetch != null);
    }
}
