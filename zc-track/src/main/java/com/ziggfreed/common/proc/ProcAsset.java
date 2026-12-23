package com.ziggfreed.common.proc;

import java.util.ArrayList;
import java.util.List;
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
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.ziggfreed.common.asset.EditorDataSets;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.factor.FactorCondition;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.match.MatchKey;
import com.ziggfreed.common.progress.gate.GateClause;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.stats.condition.ConditionalStatAsset;
import com.ziggfreed.common.track.TrackFactors;
import com.ziggfreed.common.util.Internal;

/**
 * A proc: when a moment happens to a player who meets its {@code Requires} (a talent through
 * {@code ziggfreedcommon:track_pick}, a held item, anything the factor vocabulary reads), and the moment passes its
 * filters, roll its {@code Chance} and run its {@code Actions} at its {@code Strength}, then wait its
 * {@code Cooldown}. One proc per file at {@code Server/ZiggfreedCommon/Procs/<Id>.json}, the filename its id; a
 * server owner retunes or switches one off by id in {@code mods/ziggfreedcommon/procs.json}.
 *
 * <pre>{@code
 * {
 *   "Trigger": "Dodge",
 *   "Requires": { "Factors": [ { "Factor": "ziggfreedcommon:track_pick", "Param": "Defense/My_Cleanse", "Min": 1 } ] },
 *   "Cooldown": { "Seconds": { "Base": 10 } },
 *   "Actions": [ { "RemoveEffect": { "Families": [ "Burning", "Poisoned" ], "OnSelf": true } } ]
 * }
 * }</pre>
 *
 * <p><b>Filters.</b> A moment that carries a hit (Hit, Crit, SprintHit, HitTaken, Blocked) is read by {@code Hit},
 * the same group a conditional stat reads (zc-entity's {@code HitReads}: first hit, projectile, class, distance, the
 * weapon's head branch), read as the hit's attacker dealt it, and {@code OverTime} is false unless written (a
 * damage-over-time tick never procs by accident); {@code Like} counts it only where a damage line counts.
 * {@code Holder} conditions are asked of the holder (a hit-aware one, zc-entity's {@code HitAwareCondition}, of the
 * hit on a moment the holder dealt one), {@code Target} conditions of the moment's target (a foe family,
 * an effect family, a health band, the engine's own {@code Wielding} for a guard that is up); a moment with no target
 * of its own finds one through {@code Seek}. {@code Ability} asks which move a hit or a cast came from, and
 * {@code Effect} names what an effect moment watches. A coming hit (HitIncoming, AllyHitIncoming) is read by
 * {@code LeavesUnder} (how low it would drop the one it lands on), an ally's by {@code AllyRadius}, and a block by
 * {@code WouldBreakGuard}; a coming hit's {@code OverTime} asks nothing unless written. {@code Match} asks what the
 * moment is about by id (the block broken or harvested, the item eaten, the creature slain, the shape finished),
 * through zc-core's one {@code MatchKey} (a name pattern, or a set the thing's own asset is in: a block family, an item
 * tag, an NPC group).
 *
 * <p><b>Order.</b> The procs on one moment run by their {@code Order}, lower first, then in the order of their ids,
 * compared lower-cased ({@link ProcConfig}), so a proc that must act before another on the same moment writes a lower
 * {@code Order}, never an id spelt to sort first.
 */
@Internal
public final class ProcAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, ProcAsset>> {

    /** Where the procs live under a pack's {@code Server/} folder. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/Procs";

    /** How far an AllyHitIncoming's ally may stand unless written, in blocks. */
    public static final double DEFAULT_ALLY_RADIUS = 8.0;

    /** The farthest an AllyHitIncoming's ally may stand, whatever {@code AllyRadius} says. */
    public static final double ALLY_RADIUS_CAP = 64.0;

    /** The Cooldown group: how long the proc waits after it runs, for the player or for each target. */
    public static final class Cooldown {

        @Nullable protected FactorFormula seconds;
        @Nullable protected String secondsKey;
        @Nullable protected FactorFormula gameHours;
        @Nullable protected Boolean perTarget;

        public static final BuilderCodec<Cooldown> CODEC = BuilderCodec.builder(Cooldown.class, Cooldown::new)
                .appendInherited(new KeyedCodec<>("Seconds", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.seconds = v, o -> o.seconds, (o, p) -> o.seconds = p.seconds)
                .documentation("Seconds before it can run again, a formula (a talent's rank shortens it), cut by "
                        + "the holder's ProcCooldownCut stat held at the cap that stat's file names in its ZigCeiling "
                        + "tag. 0 or less: no wait.").add()
                .appendInherited(new KeyedCodec<>("SecondsKey", Codec.STRING, false),
                        (o, v) -> o.secondsKey = v, o -> o.secondsKey, (o, p) -> o.secondsKey = p.secondsKey)
                .documentation("The lang key a talent's page reads Seconds under, its {0} the seconds: write it where "
                        + "one talent waits on two things (\"Wait before the next reset\"), so each says what it is "
                        + "for. The plain line when unauthored.").add()
                .appendInherited(new KeyedCodec<>("GameHours", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.gameHours = v, o -> o.gameHours, (o, p) -> o.gameHours = p.gameHours)
                .documentation("Hours of the world's own game clock before it can run again, a formula (24 is once "
                        + "an in-game day, 1 once an in-game hour), cut by ProcCooldownCut as Seconds is. Kept per "
                        + "world, since each world keeps its own clock; a world whose clock stands still never ends "
                        + "it. Written beside Seconds, both waits must end. 0 or less: no wait.").add()
                .appendInherited(new KeyedCodec<>("PerTarget", Codec.BOOLEAN, false),
                        (o, v) -> o.perTarget = v, o -> o.perTarget, (o, p) -> o.perTarget = p.perTarget)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the wait is kept for each target apart (once per foe every few seconds). "
                        + "False: one wait for the player. False when unauthored.").add()
                .build();

        public Cooldown() {
        }

        @Nullable
        public FactorFormula seconds() {
            return seconds;
        }

        /** The wait counted on the world's game clock, in game hours; null when unwritten. */
        @Nullable
        public FactorFormula gameHours() {
            return gameHours;
        }

        public boolean perTarget() {
            return Boolean.TRUE.equals(perTarget);
        }
    }

    /** The Seek group: where a moment with no target of its own finds one. */
    public static final class Seek {

        /** The radius in blocks unless written. */
        public static final double DEFAULT_RADIUS = 3.0;

        @Nullable protected Double radius;

        public static final BuilderCodec<Seek> CODEC = BuilderCodec.builder(Seek.class, Seek::new)
                .appendInherited(new KeyedCodec<>("Radius", Codec.DOUBLE, false),
                        (o, v) -> o.radius = v, o -> o.radius, (o, p) -> o.radius = p.radius)
                .metadata(EditorSchema.defaultValue(DEFAULT_RADIUS))
                .documentation("How far, in blocks, a foe may stand. The nearest foe meeting the proc's Target "
                        + "conditions and off its wait is the target. 3 when unauthored.").add()
                .build();

        public Seek() {
        }

        public double radius() {
            return radius == null || !Double.isFinite(radius) ? DEFAULT_RADIUS : Math.max(0.0, radius);
        }
    }

    /**
     * The Ability group: which move a hit or a cast must come from, by the RootInteraction its chain started from or
     * by the ability a mod names for its own moves. Either list matching passes; neither written asks nothing.
     */
    public static final class Ability {

        @Nullable protected String[] roots;
        @Nullable protected String[] names;
        @Nullable protected String[] skipKinds;

        public static final BuilderCodec<Ability> CODEC = BuilderCodec.builder(Ability.class, Ability::new)
                .appendInherited(new KeyedCodec<>("SkipKinds", Codec.STRING_ARRAY, false),
                        (o, v) -> o.skipKinds = v, o -> o.skipKinds, (o, p) -> o.skipKinds = p.skipKinds)
                .documentation("Hit kinds a mod gives its own hits within an ability (the kind of a flying orb's zap, "
                        + "say), any case: a hit of one of these does not count, however its ability matches. None "
                        + "when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Roots", Codec.STRING_ARRAY, false),
                        (o, v) -> o.roots = v, o -> o.roots, (o, p) -> o.roots = p.roots)
                .metadata(EditorSchema.assetRef(RootInteraction.class))
                .documentation("RootInteraction ids: a hit counts when the chain that dealt it started from one of "
                        + "these (a direct hit, while that chain still runs; a projectile's hit lands after it), a "
                        + "cast when its chain did. None when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Names", Codec.STRING_ARRAY, false),
                        (o, v) -> o.names = v, o -> o.names, (o, p) -> o.names = p.names)
                .documentation("Ability ids a mod names for its own moves (its abilities' ids, such as Fireball or "
                        + "Leap_Strike), any case: a hit that mod says one of these dealt (a damage-over-time tick of "
                        + "it included) or whose readied next hit it spent, a cast of one of these. None when "
                        + "unauthored.").add()
                .build();

        public Ability() {
        }

        @Nonnull
        public List<String> roots() {
            return ProcAction.trimmed(roots);
        }

        @Nonnull
        public List<String> names() {
            return ProcAction.trimmed(names);
        }

        @Nonnull
        public List<String> skipKinds() {
            return ProcAction.trimmed(skipKinds);
        }

        public boolean isEmpty() {
            return roots().isEmpty() && names().isEmpty() && skipKinds().isEmpty();
        }

        /** Does a move from {@code root}, or named {@code ability}, match (any case)? True when nothing is asked. */
        public boolean matches(@Nullable String root, @Nullable String ability) {
            return matches(root, ability, null);
        }

        /**
         * {@link #matches(String, String)} for a hit that also spent the readied next hit of the ability
         * {@code spent}: either name matching passes.
         */
        boolean matches(@Nullable String root, @Nullable String ability, @Nullable String spent) {
            List<String> wantedRoots = roots();
            List<String> wantedNames = names();
            if (wantedRoots.isEmpty() && wantedNames.isEmpty()) {
                return true;
            }
            return containsIgnoreCase(wantedRoots, root) || containsIgnoreCase(wantedNames, ability)
                    || containsIgnoreCase(wantedNames, spent);
        }
    }

    /** The Effect group: which effects an EffectLanded or EffectEnded proc watches, and on whom. */
    public static final class Effect {

        @Nullable protected String[] effects;
        @Nullable protected String[] families;
        @Nullable protected Boolean onFoe;

        public static final BuilderCodec<Effect> CODEC = BuilderCodec.builder(Effect.class, Effect::new)
                .appendInherited(new KeyedCodec<>("Effects", Codec.STRING_ARRAY, false),
                        (o, v) -> o.effects = v, o -> o.effects, (o, p) -> o.effects = p.effects)
                .metadata(EditorSchema.assetRef(EntityEffect.class))
                .documentation("Native effects watched, by id. None when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Families", Codec.STRING_ARRAY, false),
                        (o, v) -> o.families = v, o -> o.families, (o, p) -> o.families = p.families)
                .documentation("Effect families (Server/ZiggfreedCommon/EffectFamilies: Stunned, Frozen) whose "
                        + "effects are watched. None when unauthored.").add()
                .appendInherited(new KeyedCodec<>("OnFoe", Codec.BOOLEAN, false),
                        (o, v) -> o.onFoe = v, o -> o.onFoe, (o, p) -> o.onFoe = p.onFoe)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: watch the effects the holder put on a foe they struck in the last half "
                        + "minute (or that a proc of theirs put on), the foe the moment's target. False: watch the "
                        + "holder's own, whoever put them on (that one the moment's target). False when "
                        + "unauthored.").add()
                .build();

        public Effect() {
        }

        @Nonnull
        public List<String> effects() {
            return ProcAction.trimmed(effects);
        }

        @Nonnull
        public List<String> families() {
            return ProcAction.trimmed(families);
        }

        public boolean onFoe() {
            return Boolean.TRUE.equals(onFoe);
        }

        public boolean isEmpty() {
            return effects().isEmpty() && families().isEmpty();
        }
    }

    /**
     * The Thrown group: where a ThrownLanding's creature came down, or what a ThrownImpact's creature struck. Each leaf
     * asks one thing of it, true only, false only, or either when unauthored.
     */
    public static final class Thrown {

        @Nullable protected Boolean onCreature;
        @Nullable protected Boolean inWater;

        public static final BuilderCodec<Thrown> CODEC = BuilderCodec.builder(Thrown.class, Thrown::new)
                .appendInherited(new KeyedCodec<>("OnCreature", Codec.BOOLEAN, false),
                        (o, v) -> o.onCreature = v, o -> o.onCreature, (o, p) -> o.onCreature = p.onCreature)
                .documentation("True: only a creature that came down on another (one standing where it landed, "
                        + "never the holder; reach it with an Area around the Target that skips it), or on a "
                        + "ThrownImpact one that slammed into another creature. False: only one that did not (on a "
                        + "ThrownImpact, one that slammed into a wall). Either when unauthored.").add()
                .appendInherited(new KeyedCodec<>("InWater", Codec.BOOLEAN, false),
                        (o, v) -> o.inWater = v, o -> o.inWater, (o, p) -> o.inWater = p.inWater)
                .documentation("True: only a creature (or, on ProjectileMiss, a projectile) that came down in water. "
                        + "False: only one that landed dry. Either when unauthored.").add()
                .build();

        public Thrown() {
        }

        @Nullable
        public Boolean onCreature() {
            return onCreature;
        }

        @Nullable
        public Boolean inWater() {
            return inWater;
        }

        public boolean isEmpty() {
            return onCreature == null && inWater == null;
        }
    }

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable protected Boolean isAbstract;
    @Nullable protected Boolean enabled;
    @Nullable protected Integer order;
    @Nullable protected String trigger;
    @Nullable protected GateSpec requires;
    @Nullable protected ConditionalStatAsset.Hit hit;
    @Nullable protected String like;
    @Nullable protected Ability ability;
    @Nullable protected Effect effect;
    @Nullable protected Condition[] holder;
    @Nullable protected Condition[] target;
    @Nullable protected Seek seek;
    @Nullable protected Double minAmount;
    @Nullable protected Boolean oncePerCrouch;
    @Nullable protected Boolean guests;
    @Nullable protected Double leavesUnder;
    @Nullable protected Double allyRadius;
    @Nullable protected AllyKinds allyKinds;
    @Nullable protected Condition[] companion;
    @Nullable protected Boolean wouldBreakGuard;
    @Nullable protected Thrown thrown;
    @Nullable protected String[] projectiles;
    @Nullable protected Boolean ownHit;
    @Nullable protected ProcUse use;
    @Nullable protected String[] match;
    @Nullable private volatile List<MatchKey> matchKeys;
    @Nullable protected String[] alsoMatch;
    @Nullable private volatile List<MatchKey> alsoKeys;
    @Nullable protected String[] care;
    @Nullable protected WorkNotice.Filter notice;
    @Nullable protected FactorFormula chance;
    @Nullable protected FactorFormula strength;
    @Nullable protected Cooldown cooldown;
    @Nullable protected ProcAction[] actions;
    @Nullable private volatile GateSpec[] live;
    @Nullable private volatile String[] track;

    public static final AssetBuilderCodec<String, ProcAsset> CODEC = AssetBuilderCodec.builder(
                    ProcAsset.class,
                    ProcAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id,
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .append(new KeyedCodec<>("Abstract", Codec.BOOLEAN, false), (a, v) -> a.isAbstract = v, a -> a.isAbstract)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("A skeleton other procs take their fields from through Parent: it never runs. Never "
                    + "inherited. False when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled, (a, p) -> a.enabled = p.enabled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Set false to switch the proc off. True when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Order", Codec.INTEGER, false),
                    (a, v) -> a.order = v, a -> a.order, (a, p) -> a.order = p.order)
            .metadata(EditorSchema.defaultValue(0L))
            .documentation("Where it runs among the procs answering the same moment: lower first, so a proc that must "
                    + "act before another (one that breaks a freeze, before every one that lays one) writes a lower "
                    + "Order. Procs of one Order run in the order of their ids, compared lower-cased. 0 when "
                    + "unauthored.").add()
            .appendInherited(new KeyedCodec<>("Trigger", Codec.STRING, false),
                    (a, v) -> a.trigger = v, a -> a.trigger, (a, p) -> a.trigger = p.trigger)
            .metadata(EditorSchema.oneOfDocumented(ProcTrigger.documented()))
            .documentation("The moment the proc answers. A proc naming none, or an unknown one, never runs.").add()
            .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                    (a, v) -> a.requires = v, a -> a.requires, (a, p) -> a.requires = p.requires)
            .documentation(StoreGates.DOCUMENTATION).add()
            .appendInherited(new KeyedCodec<>("Hit", ConditionalStatAsset.Hit.CODEC, false),
                    (a, v) -> a.hit = v, a -> a.hit, (a, p) -> a.hit = p.hit)
            .documentation("What the hit must be, on a moment that carries one: the conditional stats' Hit group "
                    + "(FirstHit, Projectile, Classes, distances, Headshot), read as the attacker dealt it. OverTime "
                    + "is false unless written. Nothing else asked when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Like", Codec.STRING, false),
                    (a, v) -> a.like = v, a -> a.like, (a, p) -> a.like = p.like)
            .metadata(EditorSchema.assetRef(EntityStatType.class))
            .documentation("A damage stat: count only a hit on which that stat's own damage line counts (a weapon "
                    + "skill's line, which counts only with its weapon). Every hit when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Ability", Ability.CODEC, false),
                    (a, v) -> a.ability = v, a -> a.ability, (a, p) -> a.ability = p.ability)
            .documentation("For a hit or a cast: which move it must come from, by the RootInteraction its chain "
                    + "started from (Roots) or the ability a mod names for its own moves (Names). Any move when "
                    + "unauthored.").add()
            .appendInherited(new KeyedCodec<>("Effect", Effect.CODEC, false),
                    (a, v) -> a.effect = v, a -> a.effect, (a, p) -> a.effect = p.effect)
            .documentation("For EffectLanded and EffectEnded: the effects (by id or family) watched, on the holder "
                    + "or on the foes they struck. An effect proc naming none never runs.").add()
            .appendInherited(new KeyedCodec<>("Holder", new ArrayCodec<>(Condition.CODEC, Condition[]::new), false),
                    (a, v) -> a.holder = v, a -> a.holder, (a, p) -> a.holder = p.holder)
            .documentation("Entity conditions every one of which must hold on the holder (Sprinting, "
                    + "ZigCrouching, ZigStatPercent). On a hit the holder dealt, a condition a mod made hit-aware (a "
                    + "weapon skill's, which holds on a hit that earns that skill) is asked of that hit. None when "
                    + "unauthored.").add()
            .appendInherited(new KeyedCodec<>("Target", new ArrayCodec<>(Condition.CODEC, Condition[]::new), false),
                    (a, v) -> a.target = v, a -> a.target, (a, p) -> a.target = p.target)
            .documentation("Entity conditions every one of which must hold on the moment's target (ZigFoeFamily, "
                    + "ZigEffectFamily, ZigStatPercent for a health band). Written, a moment with no target never "
                    + "runs the proc. None when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Seek", Seek.CODEC, false),
                    (a, v) -> a.seek = v, a -> a.seek, (a, p) -> a.seek = p.seek)
            .documentation("For a moment with no target of its own (CrouchStill, Dodge, Landing, Cast, Jump, "
                    + "ProjectileMiss): the "
                    + "nearest foe within Radius becomes it, or the proc does not run. No target sought when "
                    + "unauthored.").add()
            .appendInherited(new KeyedCodec<>("MinAmount", Codec.DOUBLE, false),
                    (a, v) -> a.minAmount = v, a -> a.minAmount, (a, p) -> a.minAmount = p.minAmount)
            .documentation("The least the moment's amount may be: the damage of a hit dealt or taken, the blocks "
                    + "fallen on Landing, the seconds held on CrouchStill. No least when unauthored.").add()
            .appendInherited(new KeyedCodec<>("OncePerCrouch", Codec.BOOLEAN, false),
                    (a, v) -> a.oncePerCrouch = v, a -> a.oncePerCrouch, (a, p) -> a.oncePerCrouch = p.oncePerCrouch)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("For CrouchStill: run at most once for each crouch, so holding the crouch on never runs "
                    + "it again (a mark that would otherwise replace the older ones every wait); the crouch must "
                    + "end first. False when unauthored: it runs whenever its wait is over.").add()
            .appendInherited(new KeyedCodec<>("Guests", Codec.BOOLEAN, false),
                    (a, v) -> a.guests = v, a -> a.guests, (a, p) -> a.guests = p.guests)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("For Woke: the proc answers any player who wakes, and its Requires is not asked of the "
                    + "waker, so a guest who has not the talent is served too. Its Holder conditions then carry the "
                    + "rule (a ZigRoom naming BuiltBy asks that a holder of the talent built the room). False when "
                    + "unauthored: Requires is asked of whoever wakes.").add()
            .appendInherited(new KeyedCodec<>("LeavesUnder", Codec.DOUBLE, false),
                    (a, v) -> a.leavesUnder = v, a -> a.leavesUnder, (a, p) -> a.leavesUnder = p.leavesUnder)
            .documentation("For HitIncoming and AllyHitIncoming: only a hit that would drop the one it lands on from "
                    + "above this share of their maximum health to it or under, a percent (25 is a quarter); 0 asks "
                    + "only for a hit that would kill them. For ItemWore: only a wear that takes the piece from above "
                    + "this share of its durability to it or under, so it answers once as the piece crosses it. Every "
                    + "coming hit or wear when unauthored.").add()
            .appendInherited(new KeyedCodec<>("AllyRadius", Codec.DOUBLE, false),
                    (a, v) -> a.allyRadius = v, a -> a.allyRadius, (a, p) -> a.allyRadius = p.allyRadius)
            .metadata(EditorSchema.defaultValue(DEFAULT_ALLY_RADIUS))
            .documentation("For AllyHitIncoming: how far, in blocks, the ally may stand from the holder, never past "
                    + "64. 8 when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Ally", AllyKinds.CODEC, false),
                    (a, v) -> a.allyKinds = v, a -> a.allyKinds, (a, p) -> a.allyKinds = p.allyKinds)
            .documentation("For AllyHitIncoming: whose coming hit counts: the holder's allies (Players), the "
                    + "creatures that act for them (Owned), any tamed creature (Tamed). The allies alone when "
                    + "unauthored.").add()
            .appendInherited(new KeyedCodec<>("Companion", new ArrayCodec<>(Condition.CODEC, Condition[]::new),
                            false),
                    (a, v) -> a.companion = v, a -> a.companion, (a, p) -> a.companion = p.companion)
            .documentation("For CompanionHit: entity conditions every one of which must hold on the creature that "
                    + "struck (ZigFoeFamily naming its NPC group: only one kind of companion). None when "
                    + "unauthored.").add()
            .appendInherited(new KeyedCodec<>("WouldBreakGuard", Codec.BOOLEAN, false),
                    (a, v) -> a.wouldBreakGuard = v, a -> a.wouldBreakGuard,
                    (a, p) -> a.wouldBreakGuard = p.wouldBreakGuard)
            .documentation("For Blocked: true runs only on a block whose stamina cost is more than the holder has "
                    + "left (it would break their guard), false only on one that would not. Either when "
                    + "unauthored.").add()
            .appendInherited(new KeyedCodec<>("Thrown", Thrown.CODEC, false),
                    (a, v) -> a.thrown = v, a -> a.thrown, (a, p) -> a.thrown = p.thrown)
            .documentation("For ThrownLanding: where the creature came down (on another creature, in water); "
                    + "MinAmount asks how far it dropped. For ProjectileMiss: InWater asks whether the projectile "
                    + "landed in water (a fluid whose id holds Water, at the block it came to rest or burst in), and a "
                    + "miss never came down on a creature. For ThrownImpact: what the creature slammed into (another "
                    + "creature or a wall, OnCreature); MinAmount asks how fast. Anywhere when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Projectiles", Codec.STRING_ARRAY, false),
                    (a, v) -> a.projectiles = v, a -> a.projectiles, (a, p) -> a.projectiles = p.projectiles)
            .documentation("For ProjectileMiss: the projectiles that count, by their asset id, any case, a * "
                    + "matching any run of letters (Spear_* for every thrown spear). A projectile a Projectile "
                    + "interaction spawned (a bomb) answers to the id of the item it was thrown from (Weapon_Bomb*), "
                    + "the engine keeping no other name on it. Every projectile when unauthored.").add()
            .appendInherited(new KeyedCodec<>("OwnHit", Codec.BOOLEAN, false),
                    (a, v) -> a.ownHit = v, a -> a.ownHit, (a, p) -> a.ownHit = p.ownHit)
            .documentation("For a hit the holder takes: true only a hit they dealt themselves (their own blast or "
                    + "fire, which reaches them only while they wear an effect tagged ZigOwnHits or the world's PvP is "
                    + "on, and only HitIncoming hears it), false only one someone or something else dealt. Either "
                    + "when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Use", ProcUse.CODEC, false),
                    (a, v) -> a.use = v, a -> a.use, (a, p) -> a.use = p.use)
            .documentation("For HandUse: which press counts (the use key unless Press names the secondary press), "
                    + "what the hand must hold, and the block or the one it must aim at. A HandUse proc with none "
                    + "never runs.").add()
            .appendInherited(new KeyedCodec<>("Match", Codec.STRING_ARRAY, false),
                    (a, v) -> a.match = v, a -> a.match, (a, p) -> a.match = p.match)
            .documentation("What the moment must be about, by id, any one of these passing: on BlockBreak the block "
                    + "broken, on Harvest the block harvested (else the item picked), on Consume the item eaten, on "
                    + "Kill the creature's role, on ShapeDone the gather shape's id, on Ripened the farming block, on "
                    + "Release the role of the creature set free. "
                    + "Each is a name pattern (a * matching any run of letters, Ore_Iron_*), or a set the thing's own "
                    + "asset says it is in: BlockFamily:Ore, ItemTag:Type=Ore, NpcGroup:Fish. A moment naming "
                    + "nothing never runs a proc that writes it. Anything when unauthored.").add()
            .appendInherited(new KeyedCodec<>("AlsoMatch", Codec.STRING_ARRAY, false),
                    (a, v) -> a.alsoMatch = v, a -> a.alsoMatch, (a, p) -> a.alsoMatch = p.alsoMatch)
            .documentation("A second group any one of which the item the moment is about must pass, written as Match "
                    + "is (a name pattern or a set such as ItemQuality:Rare): the proc runs only when the subject "
                    + "passes Match and the item passes this too. On Harvest the item is the one picked, while "
                    + "Match reads the block harvested (else that item), so a Rare-or-better catch is a fish or a "
                    + "trap in Match and Rare, Epic or Legendary here. Nothing more asked when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Care", Codec.STRING_ARRAY, false),
                    (a, v) -> a.care = v, a -> a.care, (a, p) -> a.care = p.care)
            .metadata(EditorSchema.oneOfDocumented(AnimalCare.documented()))
            .documentation("For AnimalCare: the cares that count (Feed, Harvest, Pet, Breed). Every care when "
                    + "unauthored.").add()
            .appendInherited(new KeyedCodec<>("Notice", WorkNotice.Filter.CODEC, false),
                    (a, v) -> a.notice = v, a -> a.notice, (a, p) -> a.notice = p.notice)
            .documentation("For WorkNotice: the kinds of notice that count (Kinds), the pieces that may still be "
                    + "waiting (MaxLeft, MinLeft) and how far the holder may stand from the work (Within). Every "
                    + "notice, anywhere in the holder's world, when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Chance", FactorFormula.codec(EditorDataSets.FACTORS), false),
                    (a, v) -> a.chance = v, a -> a.chance, (a, p) -> a.chance = p.chance)
            .documentation("The percent chance it runs when everything else holds, a formula (25 is one time in "
                    + "four), raised by the holder's ProcChance stat. 0 or less never runs. Always when "
                    + "unauthored.").add()
            .appendInherited(new KeyedCodec<>("Strength", FactorFormula.codec(EditorDataSets.FACTORS), false),
                    (a, v) -> a.strength = v, a -> a.strength, (a, p) -> a.strength = p.strength)
            .documentation("What the actions' amounts are multiplied by, a formula (a talent's rank, a stat), "
                    + "raised by the holder's ProcStrength stat. 0 or less: the proc never runs. 1 when "
                    + "unauthored.").add()
            .appendInherited(new KeyedCodec<>("Cooldown", Cooldown.CODEC, false),
                    (a, v) -> a.cooldown = v, a -> a.cooldown, (a, p) -> a.cooldown = p.cooldown)
            .documentation("How long it waits after it runs. No wait when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Actions", new ArrayCodec<>(ProcAction.CODEC, ProcAction[]::new), false),
                    (a, v) -> a.actions = v, a -> a.actions, (a, p) -> a.actions = p.actions)
            .documentation("What it does, in order. A proc with none does nothing.").add()
            .build();

    public ProcAsset() {
    }

    @Override
    public String getId() {
        return id;
    }

    public boolean isAbstract() {
        return Boolean.TRUE.equals(isAbstract);
    }

    /**
     * Carry {@code below}'s {@code Abstract} onto this owner entry, decoded against it: {@code Abstract} is never
     * inherited, so without this an owner's retune of a skeleton (its {@code Order}, its chance) would make the skeleton
     * run as a proc of its own. An owner retunes a proc's leaves, never whether it is a skeleton, as a pick's owner
     * entry keeps its lineage. The owner layer's merge calls it ({@link ProcConfig#mergeOwnerLayer}).
     */
    void keepAbstractOf(@Nonnull ProcAsset below) {
        isAbstract = below.isAbstract;
    }

    public boolean isEnabled() {
        return enabled == null || enabled;
    }

    /** Where it runs among the procs on one moment, lower first; 0 when unauthored. */
    public int order() {
        return order == null ? 0 : order;
    }

    /** The trigger named, or null when none or an unknown one was. */
    @Nullable
    public ProcTrigger trigger() {
        return ProcTrigger.parse(trigger);
    }

    @Nullable
    public String rawTrigger() {
        return trigger;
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

    /**
     * The track this proc's talent sits on: the track the first {@code ziggfreedcommon:track_pick} it asks for names
     * ({@code Param} {@code <Track>/<Pick>}, a {@code Min} of 1 or more, at the top of its {@code Requires} or in an
     * {@code AllOf} group), lifted once; null for a proc gated on no pick. What a heal the proc gives names as its
     * source, so that track's healing source can pay it.
     */
    @Nullable
    public String track() {
        String[] held = track;
        if (held == null) {
            held = new String[] {trackOf(requires)};
            track = held;
        }
        return held[0];
    }

    /** The track of the first pick {@code requires} asks for, or null. */
    @Nullable
    static String trackOf(@Nullable GateSpec requires) {
        for (FactorCondition condition : askedPicks(requires)) {
            String param = condition.getParam();
            int slash = param == null ? -1 : param.indexOf('/');
            if (slash > 0) {
                return param.substring(0, slash).trim();
            }
        }
        return null;
    }

    /**
     * Every {@code ziggfreedcommon:track_pick} condition with a {@code Min} of 1 or more at the top of
     * {@code requires} or in one of its {@code AllOf} groups, in order: the picks it asks for (the validator's reach
     * audit and {@link #track} read the same list).
     */
    @Nonnull
    static List<FactorCondition> askedPicks(@Nullable GateSpec requires) {
        if (requires == null) {
            return List.of();
        }
        List<FactorCondition> asked = new ArrayList<>(List.of(requires.factorsOrEmpty()));
        for (GateClause clause : requires.allOfOrEmpty()) {
            if (clause != null) {
                asked.addAll(List.of(clause.factorsOrEmpty()));
            }
        }
        List<FactorCondition> picks = new ArrayList<>(asked.size());
        for (FactorCondition condition : asked) {
            if (condition != null && TrackFactors.PICK.equalsIgnoreCase(condition.getFactor())
                    && condition.getMin() != null && condition.getMin() >= 1.0) {
                picks.add(condition);
            }
        }
        return picks;
    }

    @Nullable
    public ConditionalStatAsset.Hit hit() {
        return hit;
    }

    @Nullable
    public String like() {
        return like == null || like.isBlank() ? null : like.trim();
    }

    @Nullable
    public Ability ability() {
        return ability == null || ability.isEmpty() ? null : ability;
    }

    @Nullable
    public Effect effect() {
        return effect == null || effect.isEmpty() ? null : effect;
    }

    @Nonnull
    public Condition[] holderConditions() {
        return holder == null ? new Condition[0] : holder;
    }

    @Nonnull
    public Condition[] targetConditions() {
        return target == null ? new Condition[0] : target;
    }

    @Nullable
    public Seek seek() {
        return seek;
    }

    public boolean oncePerCrouch() {
        return Boolean.TRUE.equals(oncePerCrouch);
    }

    /** Does this Woke proc answer a waking player whatever they hold (its Requires not asked of them)? */
    public boolean guests() {
        return Boolean.TRUE.equals(guests);
    }

    @Nullable
    public Double minAmount() {
        return minAmount == null || !Double.isFinite(minAmount) ? null : minAmount;
    }

    /** The health share, a percent held to [0, 100], a coming hit must drop its target to; null asks nothing. */
    @Nullable
    public Double leavesUnder() {
        return leavesUnder == null || !Double.isFinite(leavesUnder) ? null
                : Math.max(0.0, Math.min(100.0, leavesUnder));
    }

    /** How far an AllyHitIncoming's ally may stand, in blocks, held to [0, {@value #ALLY_RADIUS_CAP}]. */
    public double allyRadius() {
        return allyRadius == null || !Double.isFinite(allyRadius) ? DEFAULT_ALLY_RADIUS
                : Math.max(0.0, Math.min(ALLY_RADIUS_CAP, allyRadius));
    }

    /** Is {@code AllyRadius} written? */
    public boolean allyRadiusWritten() {
        return allyRadius != null;
    }

    /** Whose coming hit an AllyHitIncoming answers: the player allies alone when unauthored. */
    @Nonnull
    public AllyKinds allyKinds() {
        return allyKinds == null ? AllyKinds.PLAYERS_ONLY : allyKinds;
    }

    /** Is the {@code Ally} group written? */
    public boolean allyKindsWritten() {
        return allyKinds != null;
    }

    /** The conditions a CompanionHit asks of the creature that struck; empty for none. */
    @Nonnull
    public Condition[] companionConditions() {
        return companion == null ? new Condition[0] : companion;
    }

    /**
     * The Ally group of an AllyHitIncoming: whose coming hit it answers. The holder's allies (zc-core's {@code Allies}
     * rule) unless {@code Players} is false; with {@code Owned} also the creatures that act for the holder (zc-core's
     * {@code CreatureOwners}), with {@code Tamed} every tamed creature (the {@code Zig_Tamed} NPC group, and each one
     * a player owns).
     */
    public static final class AllyKinds {

        /** What an unwritten group reads as. */
        static final AllyKinds PLAYERS_ONLY = new AllyKinds();

        @Nullable protected Boolean players;
        @Nullable protected Boolean owned;
        @Nullable protected Boolean tamed;
        @Nullable protected Boolean friends;

        public static final BuilderCodec<AllyKinds> CODEC = BuilderCodec.builder(AllyKinds.class, AllyKinds::new)
                .append(new KeyedCodec<>("Players", Codec.BOOLEAN, false), (o, v) -> o.players = v, o -> o.players)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("False: no player ally's hit counts. True when unauthored.").add()
                .append(new KeyedCodec<>("Owned", Codec.BOOLEAN, false), (o, v) -> o.owned = v, o -> o.owned)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: a hit on a creature that acts for the holder counts. False when unauthored.")
                .add()
                .append(new KeyedCodec<>("Tamed", Codec.BOOLEAN, false), (o, v) -> o.tamed = v, o -> o.tamed)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: a hit on any tamed creature counts (anyone's). False when unauthored.").add()
                .append(new KeyedCodec<>("Friends", Codec.BOOLEAN, false), (o, v) -> o.friends = v, o -> o.friends)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: a hit on a creature that acts for the holder or for one of their allies (a "
                        + "pet or summon of theirs or their allies'; never one whose owner is no ally, with PvP on a "
                        + "player outside the party, while with PvP off every player is an ally) counts, by the "
                        + "library's one friendly-creature rule. False when unauthored.").add()
                .build();

        public AllyKinds() {
        }

        public boolean friends() {
            return Boolean.TRUE.equals(friends);
        }

        public boolean players() {
            return players == null || players;
        }

        public boolean owned() {
            return Boolean.TRUE.equals(owned);
        }

        public boolean tamed() {
            return Boolean.TRUE.equals(tamed);
        }

        /** Does it count any creature's coming hit? */
        public boolean creatures() {
            return owned() || tamed() || friends();
        }
    }

    /** True: only a block that would break the guard; false: only one that would not; null: either. */
    @Nullable
    public Boolean wouldBreakGuard() {
        return wouldBreakGuard;
    }

    /** The Thrown group, or null when it asks nothing. */
    @Nullable
    public Thrown thrown() {
        return thrown == null || thrown.isEmpty() ? null : thrown;
    }

    /** The projectile ids a ProjectileMiss must be about, trimmed; empty for every one. */
    @Nonnull
    public List<String> projectiles() {
        return ProcAction.trimmed(projectiles);
    }

    /** The OwnHit ask: true only a hit the holder dealt themselves, false only another's, null either. */
    @Nullable
    public Boolean ownHit() {
        return ownHit;
    }

    /** The {@code Match} keys, parsed once; empty when unwritten (anything passes). */
    @Nonnull
    public List<MatchKey> matchKeys() {
        List<MatchKey> held = matchKeys;
        if (held == null) {
            List<MatchKey> parsed = new ArrayList<>();
            for (String raw : ProcAction.trimmed(match)) {
                parsed.add(MatchKey.parse(raw));
            }
            held = List.copyOf(parsed);
            matchKeys = held;
        }
        return held;
    }

    /**
     * Does {@code subjectId} pass the proc's {@code Match}: one of its keys covers it (a name pattern, or a set the
     * thing's own asset is in)? True when nothing is written; false for a blank id when something is.
     */
    public boolean matchesSubject(@Nullable String subjectId) {
        return matchesSubject(subjectId, subjectId);
    }

    /**
     * {@link #matchesSubject(String)} where {@code AlsoMatch} reads {@code itemId}, the item a harvest picked, while
     * {@code Match} reads the subject (the block harvested, else that item): a trap harvest names the trap in
     * {@code Match} and the catch it gave in {@code AlsoMatch}.
     */
    public boolean matchesSubject(@Nullable String subjectId, @Nullable String itemId) {
        List<MatchKey> keys = matchKeys();
        List<MatchKey> also = alsoKeys();
        if (keys.isEmpty() && also.isEmpty()) {
            return true;
        }
        if (!keys.isEmpty()) {
            if (subjectId == null || subjectId.isBlank()) {
                return false;
            }
            String id = subjectId.trim();
            if (!anyCovers(keys, id, id.toLowerCase(Locale.ROOT))) {
                return false;
            }
        }
        if (!also.isEmpty()) {
            if (itemId == null || itemId.isBlank()) {
                return false;
            }
            String id = itemId.trim();
            return anyCovers(also, id, id.toLowerCase(Locale.ROOT));
        }
        return true;
    }

    /** Does one of {@code keys} cover the id? True for none (an unwritten group asks nothing). */
    private static boolean anyCovers(@Nonnull List<MatchKey> keys, @Nonnull String id, @Nonnull String lower) {
        if (keys.isEmpty()) {
            return true;
        }
        for (MatchKey key : keys) {
            if (key.matches(id, lower)) {
                return true;
            }
        }
        return false;
    }

    /** The {@code AlsoMatch} keys, parsed once; empty when unwritten. */
    @Nonnull
    public List<MatchKey> alsoKeys() {
        List<MatchKey> held = alsoKeys;
        if (held == null) {
            List<MatchKey> parsed = new ArrayList<>();
            for (String raw : ProcAction.trimmed(alsoMatch)) {
                parsed.add(MatchKey.parse(raw));
            }
            held = List.copyOf(parsed);
            alsoKeys = held;
        }
        return held;
    }

    /** The cares an AnimalCare must be, as written, trimmed (an unknown one kept for the validator); empty for all. */
    @Nonnull
    public List<String> care() {
        return ProcAction.trimmed(care);
    }

    /** The Notice group a WorkNotice is read by, or null when it asks nothing. */
    @Nullable
    public WorkNotice.Filter notice() {
        return notice == null || notice.isEmpty() ? null : notice;
    }

    /** Does an AnimalCare of {@code seen} pass {@link #care()}: none written, or one naming it (any case)? */
    public boolean caresFor(@Nullable AnimalCare seen) {
        List<String> wanted = care();
        if (wanted.isEmpty()) {
            return true;
        }
        if (seen == null) {
            return false;
        }
        for (String raw : wanted) {
            if (AnimalCare.parse(raw) == seen) {
                return true;
            }
        }
        return false;
    }

    /**
     * Does {@code id} match one of {@code wanted} (any case, a {@code *} in one matching any run of characters)?
     * False for a blank id. Pure.
     */
    public static boolean namesId(@Nonnull List<String> wanted, @Nullable String id) {
        if (id == null || id.isBlank()) {
            return false;
        }
        String folded = id.trim().toLowerCase(Locale.ROOT);
        for (String pattern : wanted) {
            if (globMatches(pattern.toLowerCase(Locale.ROOT), folded)) {
                return true;
            }
        }
        return false;
    }

    /** Does {@code text} match {@code pattern}, a {@code *} matching any run of characters? Pure. */
    static boolean globMatches(@Nonnull String pattern, @Nonnull String text) {
        int star = pattern.indexOf('*');
        if (star < 0) {
            return pattern.equals(text);
        }
        String[] parts = pattern.split("\\*", -1);
        int at = 0;
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (part.isEmpty()) {
                continue;
            }
            int found = text.indexOf(part, at);
            if (found < 0 || (i == 0 && found != 0)) {
                return false;
            }
            at = found + part.length();
        }
        String last = parts[parts.length - 1];
        return last.isEmpty() || text.endsWith(last);
    }

    /** The Use group a HandUse proc asks of the press, or null. */
    @Nullable
    public ProcUse use() {
        return use;
    }

    @Nullable
    public FactorFormula chance() {
        return chance;
    }

    @Nullable
    public FactorFormula strength() {
        return strength;
    }

    @Nullable
    public Cooldown cooldown() {
        return cooldown;
    }

    @Nonnull
    public List<ProcAction> actions() {
        if (actions == null || actions.length == 0) {
            return List.of();
        }
        List<ProcAction> out = new ArrayList<>(actions.length);
        for (ProcAction action : actions) {
            if (action != null && !action.isEmpty()) {
                out.add(action);
            }
        }
        return List.copyOf(out);
    }

    private static boolean containsIgnoreCase(@Nonnull List<String> values, @Nullable String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String wanted = value.trim();
        for (String candidate : values) {
            if (candidate.equalsIgnoreCase(wanted)) {
                return true;
            }
        }
        return false;
    }
}
