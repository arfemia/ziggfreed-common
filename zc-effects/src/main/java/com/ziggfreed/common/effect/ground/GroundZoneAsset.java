package com.ziggfreed.common.effect.ground;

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
import com.ziggfreed.common.asset.EditorDataSets;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.damage.DamageCauseIds;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.util.Internal;

/**
 * A ground zone, mine or trap: what a placed deployable whose config is {@code ZigGround} does while it stands, one
 * file per zone at {@code Server/ZiggfreedCommon/GroundZones/<Id>.json} (the filename its id, which is also its kind:
 * a cap counts an owner's zones of one id, a {@code ZigInGround} condition names ids). The deployable itself (its
 * model, sounds, particles, shape) is the game's own {@code DeployableSpawner}; this file carries every number an owner
 * tunes, each a factor formula read off the zone's owner as it is placed, so a talent's rank sizes it.
 *
 * <pre>{@code
 * {
 *   "Requires": { "Factors": [ { "Factor": "ziggfreedcommon:track_pick", "Param": "My_Track/My_Mines", "Min": 1 } ] },
 *   "Holder": [ { "Id": "ZigCrouching" } ],
 *   "Life": { "Base": 60 }, "Reach": { "Base": 2 }, "Cap": { "Base": 3 }, "Arm": { "Base": 1 },
 *   "Burst": { "Blast": { "Damage": { "Base": 20 }, "Radius": { "Base": 3 }, "Particles": "Explosion_Medium" } },
 *   "Link": { "Range": { "Base": 6 } }, "Chain": { "Base": 6 }
 * }
 * }</pre>
 *
 * <p>A zone with no {@code Burst} is a field: every {@code Every} seconds it puts its {@code Effects} on who stands in
 * its {@code Reach} (foes, its owner's allies, its owner, as each row says), its spawner's own damage on its foes, and
 * its {@code Hide} on them. A zone with a {@code Burst} is a mine: once armed it waits for a foe to come within its
 * trigger, then bursts once (and with {@code Link} or {@code Chain} sets others off) and is gone. A field's
 * {@code OnDeath} bursts at a foe that dies inside it. A server owner retunes or switches off a zone by id in
 * {@code mods/ziggfreedcommon/ground-zones.json}, the Ground Zones screen on {@code /zigadmin}.
 */
@Internal
public final class GroundZoneAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, GroundZoneAsset>> {

    /** Where the zones live under a pack's {@code Server/} folder. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/GroundZones";

    /** Seconds between a zone's looks when {@code Every} is unwritten. */
    public static final double DEFAULT_EVERY = 0.5;

    /** The fewest seconds between a zone's looks. */
    public static final double MIN_EVERY = 0.1;

    private static final Codec<Condition[]> CONDITIONS = new ArrayCodec<>(Condition.CODEC, Condition[]::new);

    /** A control's own overrides, as a proc's {@code ApplyEffect} writes them. Each leaf left out reads its kind's. */
    public static final class Control {

        @Nullable protected Double ramp;
        @Nullable protected Boolean diminish;
        @Nullable protected Boolean spareBossOrElite;

        public static final BuilderCodec<Control> CODEC = BuilderCodec.builder(Control.class, Control::new)
                .appendInherited(new KeyedCodec<>("Ramp", Codec.DOUBLE, false),
                        (o, v) -> o.ramp = v, o -> o.ramp, (o, p) -> o.ramp = p.ramp)
                .documentation("The Immunity each landing adds, over its kind's ramp (0 adds none). A zone lands "
                        + "on who stands in it again and again, so a slow there usually ramps less.").add()
                .appendInherited(new KeyedCodec<>("Diminish", Codec.BOOLEAN, false),
                        (o, v) -> o.diminish = v, o -> o.diminish, (o, p) -> o.diminish = p.diminish)
                .documentation("Whether it lands shorter for the foe's Immunity, over its kind's own rule.").add()
                .appendInherited(new KeyedCodec<>("SpareBossOrElite", Codec.BOOLEAN, false),
                        (o, v) -> o.spareBossOrElite = v, o -> o.spareBossOrElite,
                        (o, p) -> o.spareBossOrElite = p.spareBossOrElite)
                .documentation("True (the default): asked of a boss's or an elite's rules as a talent's control, "
                        + "so under the family default it never lands on one. False: as the move's own.").add()
                .build();

        public Control() {
        }

        @Nullable
        public Double ramp() {
            return ramp;
        }

        @Nullable
        public Boolean diminish() {
            return diminish;
        }

        /** Asked as a talent's unless written false. */
        public boolean byTalent() {
            return spareBossOrElite == null || spareBossOrElite;
        }
    }

    /** One effect a zone puts on who it reaches. */
    public static final class Row {

        @Nullable protected String effect;
        @Nullable protected FactorFormula seconds;
        @Nullable protected Boolean foes;
        @Nullable protected Boolean allies;
        @Nullable protected Boolean owner;
        @Nullable protected GateSpec requires;
        @Nullable protected Condition[] target;
        @Nullable protected Control control;
        @Nullable private volatile GateSpec[] live;

        public static final BuilderCodec<Row> CODEC = BuilderCodec.builder(Row.class, Row::new)
                .appendInherited(new KeyedCodec<>("Effect", Codec.STRING, false),
                        (o, v) -> o.effect = v, o -> o.effect, (o, p) -> o.effect = p.effect)
                .metadata(EditorSchema.assetRef(EntityEffect.class))
                .documentation("The native effect put on, by id. One whose families name a kind of control (a "
                        + "slow, a stun) lands on a foe through the one control landing, owned by the zone's owner.")
                .add()
                .appendInherited(new KeyedCodec<>("Seconds", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.seconds = v, o -> o.seconds, (o, p) -> o.seconds = p.seconds)
                .documentation("How long it lasts, a formula read off the owner. The effect's own Duration when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("Foes", Codec.BOOLEAN, false),
                        (o, v) -> o.foes = v, o -> o.foes, (o, p) -> o.foes = p.foes)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("On the owner's foes it reaches. True when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Allies", Codec.BOOLEAN, false),
                        (o, v) -> o.allies = v, o -> o.allies, (o, p) -> o.allies = p.allies)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("On the owner's allies it reaches (their party, else other players while PvP is "
                        + "off). False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Owner", Codec.BOOLEAN, false),
                        (o, v) -> o.owner = v, o -> o.owner, (o, p) -> o.owner = p.owner)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("On the owner, when it reaches them. False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                        (o, v) -> o.requires = v, o -> o.requires, (o, p) -> o.requires = p.requires)
                .documentation("What the owner must meet, asked as the zone is placed, for this row to count (a "
                        + "talent that adds a slow to a cloud). Every owner when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Target", CONDITIONS, false),
                        (o, v) -> o.target = v, o -> o.target, (o, p) -> o.target = p.target)
                .documentation("Entity conditions each one it reaches must meet (a small foe family). None when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("Control", Control.CODEC, false),
                        (o, v) -> o.control = v, o -> o.control, (o, p) -> o.control = p.control)
                .documentation("A control's own Ramp, Diminish and SpareBossOrElite, over its kind's.").add()
                .build();

        public Row() {
        }

        @Nullable
        public String effect() {
            return effect == null || effect.isBlank() ? null : effect;
        }

        @Nullable
        public FactorFormula seconds() {
            return seconds;
        }

        public boolean foes() {
            return foes == null || foes;
        }

        public boolean allies() {
            return Boolean.TRUE.equals(allies);
        }

        public boolean owner() {
            return Boolean.TRUE.equals(owner);
        }

        @Nullable
        public Condition[] target() {
            return target;
        }

        @Nullable
        public Control control() {
            return control;
        }

        /** The part of {@code Requires} asked of the owner, lifted once; null when nothing is. */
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

    /** A blast at a point: a mine's burst, a death's. */
    public static final class Blast {

        @Nullable protected FactorFormula damage;
        @Nullable protected String cause;
        @Nullable protected FactorFormula radius;
        @Nullable protected FactorFormula arc;
        @Nullable protected Row[] effects;
        @Nullable protected String particles;
        @Nullable protected String sound;

        public static final BuilderCodec<Blast> CODEC = BuilderCodec.builder(Blast.class, Blast::new)
                .appendInherited(new KeyedCodec<>("Damage", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.damage = v, o -> o.damage, (o, p) -> o.damage = p.damage)
                .documentation("What it deals each foe it catches, a formula read off the owner as the zone is "
                        + "placed, dealt as the owner's own hit. None when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Cause", Codec.STRING, false),
                        (o, v) -> o.cause = v, o -> o.cause, (o, p) -> o.cause = p.cause)
                .metadata(EditorSchema.defaultValue(DamageCauseIds.PHYSICAL))
                .documentation("The damage cause it deals (a native DamageCause id). Physical when unauthored.")
                .add()
                .appendInherited(new KeyedCodec<>("Radius", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.radius = v, o -> o.radius, (o, p) -> o.radius = p.radius)
                .documentation("Blocks it reaches around the point, a formula. 3 when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Arc", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.arc = v, o -> o.arc, (o, p) -> o.arc = p.arc)
                .documentation("Degrees across of a cone that keeps only the foes ahead of the point, level with the "
                        + "ground, aimed from the point at the nearest foe in reach (the one that set a mine "
                        + "off), a formula. Every side when unauthored or 360 and more.").add()
                .appendInherited(new KeyedCodec<>("Effects", new ArrayCodec<>(Row.CODEC, Row[]::new), false),
                        (o, v) -> o.effects = v, o -> o.effects, (o, p) -> o.effects = p.effects)
                .documentation("Effects it puts on who it catches, each row as a field's (a stun on small "
                        + "foes).").add()
                .appendInherited(new KeyedCodec<>("Particles", Codec.STRING, false),
                        (o, v) -> o.particles = v, o -> o.particles, (o, p) -> o.particles = p.particles)
                .documentation("A particle system played at the point.").add()
                .appendInherited(new KeyedCodec<>("Sound", Codec.STRING, false),
                        (o, v) -> o.sound = v, o -> o.sound, (o, p) -> o.sound = p.sound)
                .documentation("A sound event played at the point.").add()
                .build();

        public Blast() {
        }

        @Nullable
        public FactorFormula damage() {
            return damage;
        }

        @Nonnull
        public String cause() {
            return cause == null || cause.isBlank() ? DamageCauseIds.PHYSICAL : cause;
        }

        @Nullable
        public FactorFormula radius() {
            return radius;
        }

        @Nullable
        public FactorFormula arc() {
            return arc;
        }

        @Nonnull
        public Row[] effects() {
            return effects == null ? new Row[0] : effects;
        }

        @Nullable
        public String particles() {
            return particles == null || particles.isBlank() ? null : particles;
        }

        @Nullable
        public String sound() {
            return sound == null || sound.isBlank() ? null : sound;
        }
    }

    /** A mine's burst: a blast, set off by a foe coming within its trigger. */
    public static final class Burst {

        @Nullable protected Blast blast;
        @Nullable protected FactorFormula trigger;

        public static final BuilderCodec<Burst> CODEC = BuilderCodec.builder(Burst.class, Burst::new)
                .appendInherited(new KeyedCodec<>("Blast", Blast.CODEC, false),
                        (o, v) -> o.blast = v, o -> o.blast, (o, p) -> o.blast = p.blast)
                .documentation("What the burst does at the mine.").add()
                .appendInherited(new KeyedCodec<>("Trigger", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.trigger = v, o -> o.trigger, (o, p) -> o.trigger = p.trigger)
                .documentation("Blocks a foe must come within to set it off, a formula. The zone's Reach when "
                        + "unauthored.").add()
                .build();

        public Burst() {
        }

        @Nonnull
        public Blast blast() {
            return blast == null ? new Blast() : blast;
        }

        @Nullable
        public FactorFormula trigger() {
            return trigger;
        }
    }

    /** What a field keeps from its foes: their target, and their aim at its owner's allies. */
    public static final class Hide {

        @Nullable protected Boolean foes;
        @Nullable protected FactorFormula allies;
        @Nullable protected Double radius;

        public static final BuilderCodec<Hide> CODEC = BuilderCodec.builder(Hide.class, Hide::new)
                .appendInherited(new KeyedCodec<>("Foes", Codec.BOOLEAN, false),
                        (o, v) -> o.foes = v, o -> o.foes, (o, p) -> o.foes = p.foes)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: every foe standing in the zone forgets whom it was after, at every look, so it "
                        + "keeps losing its target while it stays.").add()
                .appendInherited(new KeyedCodec<>("Allies", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.allies = v, o -> o.allies, (o, p) -> o.allies = p.allies)
                .documentation("How many times, a formula read off the owner, each of the owner's allies (the "
                        + "owner too) standing in the zone is dropped by the foes after them. None when unauthored.")
                .add()
                .appendInherited(new KeyedCodec<>("Radius", Codec.DOUBLE, false),
                        (o, v) -> o.radius = v, o -> o.radius, (o, p) -> o.radius = p.radius)
                .metadata(EditorSchema.defaultValue(16.0))
                .documentation("Blocks around a hidden ally the drop reaches. 16 when unauthored.").add()
                .build();

        public Hide() {
        }

        public boolean foes() {
            return Boolean.TRUE.equals(foes);
        }

        @Nullable
        public FactorFormula allies() {
            return allies;
        }

        public double radius() {
            return radius == null || !(radius > 0.0) ? 16.0 : radius;
        }
    }

    /** Mines tied to each other: a link to the nearest, crossed between them. */
    public static final class Link {

        @Nullable protected FactorFormula range;
        @Nullable protected Double width;

        public static final BuilderCodec<Link> CODEC = BuilderCodec.builder(Link.class, Link::new)
                .appendInherited(new KeyedCodec<>("Range", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.range = v, o -> o.range, (o, p) -> o.range = p.range)
                .documentation("Blocks: a mine links to the owner's nearest unlinked mine of the same id within "
                        + "this, and a foe crossing the line between them sets both off. A formula; 0 links none.")
                .add()
                .appendInherited(new KeyedCodec<>("Width", Codec.DOUBLE, false),
                        (o, v) -> o.width = v, o -> o.width, (o, p) -> o.width = p.width)
                .metadata(EditorSchema.defaultValue(1.0))
                .documentation("How close to the line a foe must pass, in blocks. 1 when unauthored.").add()
                .build();

        public Link() {
        }

        @Nullable
        public FactorFormula range() {
            return range;
        }

        public double width() {
            return width == null || !(width > 0.0) ? 1.0 : width;
        }
    }

    /** A field's blast at a foe that dies inside it. */
    public static final class OnDeath {

        @Nullable protected Blast blast;
        @Nullable protected FactorFormula grow;
        @Nullable protected GateSpec requires;
        @Nullable private volatile GateSpec[] live;

        public static final BuilderCodec<OnDeath> CODEC = BuilderCodec.builder(OnDeath.class, OnDeath::new)
                .appendInherited(new KeyedCodec<>("Blast", Blast.CODEC, false),
                        (o, v) -> o.blast = v, o -> o.blast, (o, p) -> o.blast = p.blast)
                .documentation("What bursts where the foe fell, once a foe.").add()
                .appendInherited(new KeyedCodec<>("Grow", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.grow = v, o -> o.grow, (o, p) -> o.grow = p.grow)
                .documentation("Blocks the zone's reach grows by at each such death, a formula. None when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                        (o, v) -> o.requires = v, o -> o.requires, (o, p) -> o.requires = p.requires)
                .documentation("What the owner must meet, asked as the zone is placed. Every owner when "
                        + "unauthored.").add()
                .build();

        public OnDeath() {
        }

        @Nonnull
        public Blast blast() {
            return blast == null ? new Blast() : blast;
        }

        @Nullable
        public FactorFormula grow() {
            return grow;
        }

        /** The part of {@code Requires} asked of the owner, lifted once; null when nothing is. */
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

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable private GateSpec requires;
    @Nullable private Condition[] holder;
    @Nullable private FactorFormula life;
    @Nullable private FactorFormula reach;
    @Nullable private FactorFormula cap;
    @Nullable private FactorFormula arm;
    @Nullable private Double every;
    @Nullable private Row[] effects;
    @Nullable private Hide hide;
    @Nullable private Burst burst;
    @Nullable private Link link;
    @Nullable private FactorFormula chain;
    @Nullable private OnDeath onDeath;
    @Nullable private Boolean enabled;
    @Nullable private volatile GateSpec[] live;

    public static final AssetBuilderCodec<String, GroundZoneAsset> CODEC = AssetBuilderCodec.builder(
                    GroundZoneAsset.class,
                    GroundZoneAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id,
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                    (a, v) -> a.requires = v, a -> a.requires, (a, p) -> a.requires = p.requires)
            .documentation(StoreGates.DOCUMENTATION
                    + " Asked of the owner as the zone is placed: one who falls short places nothing, silently.")
            .add()
            .appendInherited(new KeyedCodec<>("Holder", CONDITIONS, false),
                    (a, v) -> a.holder = v, a -> a.holder, (a, p) -> a.holder = p.holder)
            .documentation("Entity conditions every one of which must hold on the owner as the zone is placed "
                    + "(ZigCrouching for a crouched throw). None when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Life", FactorFormula.codec(EditorDataSets.FACTORS), false),
                    (a, v) -> a.life = v, a -> a.life, (a, p) -> a.life = p.life)
            .documentation("Seconds the zone stands, a formula read off the owner. Its spawner's LiveDuration "
                    + "when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Reach", FactorFormula.codec(EditorDataSets.FACTORS), false),
                    (a, v) -> a.reach = v, a -> a.reach, (a, p) -> a.reach = p.reach)
            .documentation("Blocks the zone reaches around it, a formula. Its spawner's radius when unauthored.")
            .add()
            .appendInherited(new KeyedCodec<>("Cap", FactorFormula.codec(EditorDataSets.FACTORS), false),
                    (a, v) -> a.cap = v, a -> a.cap, (a, p) -> a.cap = p.cap)
            .documentation("How many zones of this id one owner keeps standing, a formula: placing one more takes "
                    + "the oldest away. No cap but the spawner's own MaxLiveCount when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Arm", FactorFormula.codec(EditorDataSets.FACTORS), false),
                    (a, v) -> a.arm = v, a -> a.arm, (a, p) -> a.arm = p.arm)
            .documentation("Seconds after it is placed before the zone acts at all, a formula. None when "
                    + "unauthored.").add()
            .appendInherited(new KeyedCodec<>("Every", Codec.DOUBLE, false),
                    (a, v) -> a.every = v, a -> a.every, (a, p) -> a.every = p.every)
            .metadata(EditorSchema.defaultValue(DEFAULT_EVERY))
            .documentation("Seconds between the zone's looks at who stands in it (a field's effects, a mine's "
                    + "trigger), never under a tenth. Half a second when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Effects", new ArrayCodec<>(Row.CODEC, Row[]::new), false),
                    (a, v) -> a.effects = v, a -> a.effects, (a, p) -> a.effects = p.effects)
            .documentation("Effects a field puts on who it reaches at every look.").add()
            .appendInherited(new KeyedCodec<>("Hide", Hide.CODEC, false),
                    (a, v) -> a.hide = v, a -> a.hide, (a, p) -> a.hide = p.hide)
            .documentation("What a field keeps from its foes (smoke): their target, their aim at the owner's "
                    + "allies inside.").add()
            .appendInherited(new KeyedCodec<>("Burst", Burst.CODEC, false),
                    (a, v) -> a.burst = v, a -> a.burst, (a, p) -> a.burst = p.burst)
            .documentation("Makes the zone a mine: armed, it bursts once a foe comes within its trigger, then is "
                    + "gone.").add()
            .appendInherited(new KeyedCodec<>("Link", Link.CODEC, false),
                    (a, v) -> a.link = v, a -> a.link, (a, p) -> a.link = p.link)
            .documentation("A mine's link to the owner's nearest other mine of this id: a foe crossing between "
                    + "them sets both off.").add()
            .appendInherited(new KeyedCodec<>("Chain", FactorFormula.codec(EditorDataSets.FACTORS), false),
                    (a, v) -> a.chain = v, a -> a.chain, (a, p) -> a.chain = p.chain)
            .documentation("Blocks: a mine bursting sets off every other of the owner's mines of this id within "
                    + "this, a formula. None when unauthored.").add()
            .appendInherited(new KeyedCodec<>("OnDeath", OnDeath.CODEC, false),
                    (a, v) -> a.onDeath = v, a -> a.onDeath, (a, p) -> a.onDeath = p.onDeath)
            .documentation("A field's blast where a foe that stood in it dies, once a foe, growing the field.")
            .add()
            .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled, (a, p) -> a.enabled = p.enabled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Set false to switch the zone off: its spawner places nothing.").add()
            .build();

    public GroundZoneAsset() {
    }

    @Override
    public String getId() {
        return id;
    }

    @Nullable
    public GateSpec requires() {
        return requires;
    }

    @Nullable
    public Condition[] holder() {
        return holder;
    }

    @Nullable
    public FactorFormula life() {
        return life;
    }

    @Nullable
    public FactorFormula reach() {
        return reach;
    }

    @Nullable
    public FactorFormula cap() {
        return cap;
    }

    @Nullable
    public FactorFormula arm() {
        return arm;
    }

    /** Seconds between looks, at least {@link #MIN_EVERY}. */
    public double every() {
        return every == null || !Double.isFinite(every) ? DEFAULT_EVERY : Math.max(MIN_EVERY, every);
    }

    @Nonnull
    public Row[] effects() {
        return effects == null ? new Row[0] : effects;
    }

    @Nullable
    public Hide hide() {
        return hide;
    }

    @Nullable
    public Burst burst() {
        return burst;
    }

    @Nullable
    public Link link() {
        return link;
    }

    @Nullable
    public FactorFormula chain() {
        return chain;
    }

    @Nullable
    public OnDeath onDeath() {
        return onDeath;
    }

    public boolean isEnabled() {
        return enabled == null || enabled;
    }

    /** The part of {@link #requires()} asked of the owner, lifted once; null when nothing is. */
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
