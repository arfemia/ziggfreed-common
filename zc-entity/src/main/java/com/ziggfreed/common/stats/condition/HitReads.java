package com.ziggfreed.common.stats.condition;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.map.AssetMapWithIndexes;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.effect.ActiveEntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.meta.MetaKey;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCalculatorSystems;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSourceType;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.combat.DamageCalculator;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.combat.DamageClass;
import com.hypixel.hytale.server.core.modules.projectile.component.ProjectileLaunchContext;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.match.NamePattern;
import com.ziggfreed.common.damage.DamageCauseIds;
import com.ziggfreed.common.damage.HitTags;
import com.ziggfreed.common.damage.onhit.Crits;
import com.ziggfreed.common.damage.weakspot.WeakSpots;

/**
 * The reads a conditional stat's {@code Hit} group asks of one hit ({@link ConditionalStatAsset.Hit}): the first hit,
 * the target's lock, distance and height, the hit's class, projectile, damage-over-time, the weapon's own head
 * branch ({@link WeakSpots#headBranch}), whether the weak-spot step paid it ({@link WeakSpots#isWeakSpot}), whether the
 * crit step made it a critical hit ({@link Crits#isCrit}), whether it is a basic attack of the weapon in hand
 * ({@link #isBasicAttack}) and whether
 * its swing struck a foe before this one (the engine's own count of a swing's hits, noted before the engine counts
 * this one, {@link #stampSwingOrder}). A proc's {@code Hit} group (zc-track's {@code proc/}) asks the same reads.
 * All but the class, the swing's order and the
 * first hit read the entities as they stand; those three are decided ONCE per hit, on its first damage (the one the
 * engine puts the interaction's calculator on), and every later damage of the same strike (another cause, the same
 * source object and target) takes the same answer, as the weak-spot step decides vanilla's branch.
 */
public final class HitReads {

    /**
     * The native {@code Tags} key an effect carries to give its wearer's classless hits a damage class
     * ({@code "Tags": { "ZigHitClass": ["Charged"] }}, its first value a damage class name): while the attacker wears it,
     * a hit whose own damage names no class (the engine's {@code UNKNOWN}, as the game's held axe swing's) reads as that
     * class to every {@code Hit.Classes} read, a conditional stat's and a proc's alike ({@link #classFor}). A hit that
     * names its own class keeps it, a damage-over-time tick is never given one (a tick carries its effect's calculator,
     * and reads that calculator's own class as it always did), and the engine's own damage class (what armor's class
     * enhancement reads) is never touched, so the tag changes only what a {@code Hit.Classes} read hears.
     */
    public static final String CLASS_TAG = "ZigHitClass";

    /** The last hit decided on this thread: its source object and target, and what was read on it. */
    private static final class LastHit {
        @Nullable Damage.Source source;
        @Nullable Ref<EntityStore> target;
        boolean first;
        boolean later;
        @Nullable String damageClass;
    }

    private static final ThreadLocal<LastHit> LAST = ThreadLocal.withInitial(LastHit::new);

    /**
     * The hit's place in its swing, put on the hit's first damage before the engine counts that hit into its swing
     * (its sequence step runs after the Filter group): how many foes the swing struck before this one.
     */
    private static final class Meta {
        static final MetaKey<Integer> SWING_ORDER = Damage.META_REGISTRY.registerMetaObject();
        /** The class the attacker's tag gave this damage, looked up once ({@code ""} for none). */
        static final MetaKey<String> TAGGED_CLASS = Damage.META_REGISTRY.registerMetaObject();
        /** The entity the damage lands on, noted as it enters the pipeline ({@link #noteTarget}). */
        static final MetaKey<Ref<EntityStore>> TARGET = Damage.META_REGISTRY.registerMetaObject();
        /** A mod dealt this damage as the weapon's own attack ({@link #markBasicAttack}). */
        static final MetaKey<Boolean> WEAPON_ATTACK = Damage.META_REGISTRY.registerMetaObject();
    }

    private HitReads() {
    }

    /**
     * Note the hit's place in its swing on {@code damage}, once, while the engine's count still names the foes struck
     * before it: every read of a later step takes this note ({@link #laterInSwing}). A damage with no swing behind it
     * is left alone. Never throws.
     */
    public static void stampSwingOrder(@Nonnull Damage damage) {
        try {
            if (damage.getIfPresentMetaObject(Meta.SWING_ORDER) != null) {
                return;
            }
            DamageCalculatorSystems.DamageSequence sequence =
                    damage.getIfPresentMetaObject(DamageCalculatorSystems.DAMAGE_SEQUENCE);
            if (sequence != null) {
                damage.putMetaObject(Meta.SWING_ORDER, sequence.getSequentialHits());
            }
        } catch (Throwable ignored) {
            // A meta store that cannot be read or written: the hit reads as a swing's first.
        }
    }

    /**
     * Note on {@code damage} the entity it lands on, so a reader of the hit that is handed only the damage (a bound
     * grant's hit term, an act condition asking the hit's target) reads the same target the damage step does: the
     * library notes it as the damage enters the pipeline ({@code ConditionalStatSystems.HitTargetStamp}, the Gather
     * group, before every Filter and Inspect step), each time the engine hands the damage to an entity. Never throws.
     */
    public static void noteTarget(@Nonnull Damage damage, @Nullable Ref<EntityStore> target) {
        if (target == null) {
            return;
        }
        try {
            damage.putMetaObject(Meta.TARGET, target);
        } catch (Throwable ignored) {
            // A meta store that cannot be written: the hit reads as one with no known target.
        }
    }

    /**
     * The entity {@code damage} lands on, as noted when it entered the pipeline ({@link #noteTarget}); null for a
     * damage no pipeline step has seen (a tooltip's sample). Never throws.
     */
    @Nullable
    public static Ref<EntityStore> targetOf(@Nonnull Damage damage) {
        try {
            return damage.getIfPresentMetaObject(Meta.TARGET);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Is {@code damage} on a foe past the first its swing struck? Read off the note {@link #stampSwingOrder} put on it
     * (stamped here when no step has yet); false for a damage with no swing behind it. Never throws.
     */
    static boolean laterInSwing(@Nonnull Damage damage) {
        stampSwingOrder(damage);
        try {
            Integer order = damage.getIfPresentMetaObject(Meta.SWING_ORDER);
            return order != null && order > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Does the hit meet every leaf of {@code hit} (null or empty: always)? {@code target} may be null (a hit whose
     * target is not known), which no target read meets.
     */
    public static boolean meets(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            @Nullable Ref<EntityStore> target, @Nonnull Damage damage, @Nullable ConditionalStatAsset.Hit hit) {
        if (hit == null || hit.isEmpty()) {
            return true;
        }
        if (hit.overTime() != null && hit.overTime() != isOverTime(damage)) {
            return false;
        }
        if (hit.projectile() != null && hit.projectile() != (damage.getSource() instanceof Damage.ProjectileSource)) {
            return false;
        }
        if (!projectileIdMeets(accessor, damage, hit)) {
            return false;
        }
        if (!causeAndFallMeet(accessor, target, damage, hit)) {
            return false;
        }
        if (hit.onSelf() != null && hit.onSelf() != (target != null && Nearby.Targets.same(holder, target))) {
            return false;
        }
        if (hit.weakSpot() != null && hit.weakSpot() != WeakSpots.isWeakSpot(damage)) {
            return false;
        }
        if (hit.crit() != null && hit.crit() != Crits.isCrit(damage)) {
            return false;
        }
        if (hit.laterTarget() != null && hit.laterTarget() != decide(accessor, damage, target).later) {
            return false;
        }
        if (hit.basic() != null && hit.basic() != isBasicAttack(accessor, damage)) {
            return false;
        }
        Set<String> classes = hit.classes();
        if (!classes.isEmpty()) {
            String damageClass = decide(accessor, damage, target).damageClass;
            if (damageClass == null || !classes.contains(damageClass)) {
                return false;
            }
        }
        if (target == null) {
            return hit.firstHit() == null && hit.notTargeted() == null && hit.minDistance() == null
                    && hit.maxDistance() == null && hit.minHeightAbove() == null && hit.headshot() == null;
        }
        if (hit.headshot() != null && hit.headshot() != WeakSpots.headBranch(damage, target)) {
            return false;
        }
        if (hit.firstHit() != null && hit.firstHit() != decide(accessor, damage, target).first) {
            return false;
        }
        if (hit.notTargeted() != null) {
            boolean notTargeted = Nearby.unaware(accessor, target, holder);
            if (hit.notTargeted() != notTargeted) {
                return false;
            }
        }
        if (hit.minDistance() != null || hit.maxDistance() != null || hit.minHeightAbove() != null) {
            Vector3d from = Nearby.positionOf(accessor, holder);
            Vector3d to = Nearby.positionOf(accessor, target);
            if (from == null || to == null) {
                return false;
            }
            double distance = from.distance(to);
            if (hit.minDistance() != null && distance < hit.minDistance()) {
                return false;
            }
            if (hit.maxDistance() != null && distance > hit.maxDistance()) {
                return false;
            }
            if (hit.minHeightAbove() != null && from.y - to.y < hit.minHeightAbove()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Does a hit no entity dealt (a fall, a burn, a drowning: no attacker to read) meet {@code hit}? Only a group that
     * asks nothing but what such a hit can answer ({@link ConditionalStatAsset.Hit#asksNoAttacker}: its cause, its
     * fall's height, damage over time, a projectile) can; {@code struck} is the one it lands on, whose fall
     * {@code MinFall} and {@code MaxFall} read. Null or empty: always.
     */
    public static boolean meetsWithoutAttacker(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nullable Ref<EntityStore> struck, @Nonnull Damage damage, @Nullable ConditionalStatAsset.Hit hit) {
        if (hit == null || hit.isEmpty()) {
            return true;
        }
        if (!hit.asksNoAttacker()) {
            return false;
        }
        if (hit.overTime() != null && hit.overTime() != isOverTime(damage)) {
            return false;
        }
        if (hit.projectile() != null && hit.projectile() != (damage.getSource() instanceof Damage.ProjectileSource)) {
            return false;
        }
        if (!projectileIdMeets(accessor, damage, hit)) {
            return false;
        }
        return causeAndFallMeet(accessor, struck, damage, hit);
    }

    /**
     * Does the projectile behind {@code damage} wear one of {@code hit}'s {@code Projectiles} (true when it asks
     * none)? False for a hit no projectile dealt, or one whose projectile is gone or names no asset.
     */
    private static boolean projectileIdMeets(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Damage damage, @Nonnull ConditionalStatAsset.Hit hit) {
        List<String> wanted = hit.projectiles();
        if (wanted.isEmpty()) {
            return true;
        }
        try {
            String id = ProjectileHits.projectileId(accessor, damage);
            if (id == null) {
                return false;
            }
            String folded = id.toLowerCase(Locale.ROOT);
            for (String pattern : wanted) {
                if (NamePattern.parse(pattern).matches(folded)) {
                    return true;
                }
            }
            return false;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Does the hit's cause and, on a fall, its height meet {@code hit}'s {@code Causes}, {@code MinFall} and
     * {@code MaxFall}? A fall's height is the struck player's fall as the game counted it: the engine deals a fall's
     * damage while that count still stands, and clears it right after. Never throws.
     */
    private static boolean causeAndFallMeet(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nullable Ref<EntityStore> struck, @Nonnull Damage damage, @Nonnull ConditionalStatAsset.Hit hit) {
        List<String> causes = hit.causes();
        if (!causes.isEmpty() && !causeMatches(damage.getDamageCauseIndex(), causes)) {
            return false;
        }
        if (hit.minFall() == null && hit.maxFall() == null) {
            return true;
        }
        Double fallen = fallOf(accessor, struck, damage);
        return fallen != null && withinFall(fallen, hit.minFall(), hit.maxFall());
    }

    /** Is {@code fallen} blocks at least {@code min} and at most {@code max} (null: no bound)? Pure. */
    static boolean withinFall(double fallen, @Nullable Double min, @Nullable Double max) {
        return (min == null || fallen >= min) && (max == null || fallen <= max);
    }

    /**
     * The hit that killed {@code slain}, as the engine keeps it on the dead ({@code DeathComponent.getDeathInfo}), or
     * null for one that is not dead, is gone or whose killing hit is not known. Never throws. World thread.
     */
    @Nullable
    public static Damage killingHit(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nullable Ref<EntityStore> slain) {
        if (slain == null || !slain.isValid()) {
            return null;
        }
        try {
            DeathComponent death = accessor.getComponent(slain, DeathComponent.getComponentType());
            return death == null ? null : death.getDeathInfo();
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Is the cause at {@code causeIndex} one of {@code wanted}, or does it inherit from one of them (its
     * {@code Inherits} line, any case)? False for an unknown cause. Never throws.
     */
    static boolean causeMatches(int causeIndex, @Nonnull List<String> wanted) {
        try {
            DamageCause cause = DamageCause.getAssetMap().getAsset(causeIndex);
            return causeMatches(cause == null ? null : cause.getId(), wanted, id -> {
                DamageCause named = id == null ? null : DamageCause.getAssetMap().getAsset(id);
                return named == null ? null : named.getInherits();
            });
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Is {@code causeId} one of {@code wanted}, or one up its inheritance line ({@code inherits} answers a cause's
     * parent id, or null at the top), any case, at most eight steps up? Pure over the lookup.
     */
    static boolean causeMatches(@Nullable String causeId, @Nonnull List<String> wanted,
            @Nonnull UnaryOperator<String> inherits) {
        String at = causeId;
        for (int step = 0; step < 8 && at != null && !at.isBlank(); step++) {
            for (String asked : wanted) {
                if (asked.trim().equalsIgnoreCase(at.trim())) {
                    return true;
                }
            }
            at = inherits.apply(at);
        }
        return false;
    }

    /**
     * The blocks the struck player fell, on a hit of the game's Fall cause (the engine's own fall count, which it
     * clears only after dealing the fall's damage); null for any other hit, a struck entity that is no player, or
     * whenever it cannot tell.
     */
    @Nullable
    static Double fallOf(@Nonnull ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> struck,
            @Nonnull Damage damage) {
        try {
            int fall = DamageCause.getAssetMap().getIndex(DamageCauseIds.FALL);
            if (struck == null || !struck.isValid() || fall == AssetMapWithIndexes.NOT_FOUND
                    || damage.getDamageCauseIndex() != fall) {
                return null;
            }
            Player player = accessor.getComponent(struck, Player.getComponentType());
            double fallen = player == null ? Double.NaN : player.getCurrentFallDistance();
            return Double.isFinite(fallen) && fallen > 0.0 ? fallen : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Does the hit carry one of {@code tags} in the native {@code Tags} {@code Hit} list of the interaction that dealt
     * it ({@link HitTags}: the damage node's tags, merged with its {@code Parent}'s and every asset containing it)? Never
     * for none asked, nor for a hit with no interaction behind it (no calculator: a fall, an explosion). Never throws.
     */
    public static boolean carriesTag(@Nonnull Damage damage, @Nonnull Collection<String> tags) {
        return !tags.isEmpty() && anyTag(HitTags.of(damage), tags);
    }

    /** Is one of {@code wanted} among {@code hitTags}, without regard to case? Pure. */
    static boolean anyTag(@Nonnull List<String> hitTags, @Nonnull Collection<String> wanted) {
        for (String tag : hitTags) {
            for (String asked : wanted) {
                if (tag != null && asked != null && tag.trim().equalsIgnoreCase(asked.trim())) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Is the hit a damage-over-time tick? */
    public static boolean isOverTime(@Nonnull Damage damage) {
        return damage.getSource() instanceof Damage.EntitySource source && source.getSourceType() == DamageSourceType.DoT;
    }

    /**
     * Is the hit a basic attack of the weapon in its dealer's hand: a swing, a held strike or a shot from the weapon's
     * Primary or Secondary key? It is what "your next swing" means, so a state that waits for one asks this. Read off
     * what the engine itself notes on the hit, the rule its own ability charge follows
     * ({@code AbilityChargeHitSystem}): the type of the chain that dealt it ({@code Damage.INTERACTION_TYPE}) and, for
     * a projectile's hit, how that projectile was launched ({@link ProjectileLaunchContext}). An ability's hit, a
     * weapon's signature move, a damage-over-time tick, a proc's hit, an explosion and a hit a mod deals itself are
     * none of them, unless that mod marked the hit as the weapon's own attack ({@link #markBasicAttack}). The engine's
     * older {@code LaunchProjectile} notes nothing on its shot, and the game still throws
     * a spear and casts from a staff, a wand and a spellbook through it, so its shot striking a foe
     * ({@link ProjectileHits#isOlderShot}) counts, whichever key launched it. Never throws.
     */
    public static boolean isBasicAttack(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Damage damage) {
        try {
            if (isOverTime(damage)) {
                return false;
            }
            InteractionType dealtBy = damage.getIfPresentMetaObject(Damage.INTERACTION_TYPE);
            Ref<EntityStore> projectile = dealtBy == InteractionType.ProjectileHit
                    ? ProjectileHits.projectileOf(damage) : null;
            ProjectileLaunchContext launch = projectile == null ? null
                    : accessor.getComponent(projectile, ProjectileLaunchContext.getComponentType());
            return basicAttack(Boolean.TRUE.equals(damage.getIfPresentMetaObject(Meta.WEAPON_ATTACK)), dealtBy,
                    launch == null ? null : launch.getInteractionType(),
                    launch != null && launch.isLaunchedByWeapon(),
                    dealtBy == null && ProjectileHits.isOlderShot(accessor, damage));
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Mark {@code damage} as a basic attack of the weapon in its dealer's hand ({@link #isBasicAttack}), before it is
     * dealt: for a mod that deals the weapon's own attack itself, in place of the game's (a talent that turns a held
     * shot into another), since the engine notes how it was dealt only on the hits its own steps deal. A hit beside the
     * attack (an ability's, a proc's, a zone's tick) is never marked. Never throws.
     */
    public static void markBasicAttack(@Nonnull Damage damage) {
        try {
            damage.putMetaObject(Meta.WEAPON_ATTACK, Boolean.TRUE);
        } catch (Throwable ignored) {
            // A meta store that cannot be written: the hit reads as the engine noted it.
        }
    }

    /**
     * {@link #isBasicAttack}'s decision: {@code marked} is whether the mod that dealt the hit marked it as the weapon's
     * own attack, {@code dealtBy} the type of the chain that dealt it, {@code launchedBy}
     * the type of the chain that launched its projectile, {@code byWeapon} whether a weapon launched it,
     * {@code olderShot} whether it is a shot of the engine's older launch, which names no chain. Pure.
     */
    static boolean basicAttack(boolean marked, @Nullable InteractionType dealtBy, @Nullable InteractionType launchedBy,
            boolean byWeapon, boolean olderShot) {
        if (marked) {
            return true;
        }
        if (dealtBy == null) {
            return olderShot;
        }
        if (dealtBy == InteractionType.ProjectileHit) {
            return byWeapon && isAttackKey(launchedBy);
        }
        return isAttackKey(dealtBy);
    }

    /** A weapon attacks from its Primary key, and some (a staff, a spellbook, a bash) from their Secondary too. */
    private static boolean isAttackKey(@Nullable InteractionType type) {
        return type == InteractionType.Primary || type == InteractionType.Secondary;
    }

    /** The hit's first-hit answer and class, decided on its first damage and shared by the rest of the strike. */
    @Nonnull
    private static LastHit decide(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Damage damage,
            @Nullable Ref<EntityStore> target) {
        LastHit last = LAST.get();
        DamageCalculatorSystems.DamageSequence sequence = null;
        try {
            sequence = damage.getIfPresentMetaObject(DamageCalculatorSystems.DAMAGE_SEQUENCE);
        } catch (Throwable ignored) {
            // A meta store that cannot be read: decided as a hit carrying no calculator.
        }
        boolean sameStrike = last.source == damage.getSource() && last.target == target;
        if (sequence == null && sameStrike) {
            return last;
        }
        last.source = damage.getSource();
        last.target = target;
        last.damageClass = classFor(sequence != null, isOverTime(damage), calculatorClass(sequence),
                () -> taggedClass(accessor, damage));
        last.later = sequence != null && laterInSwing(damage);
        // An attacker with no id is never noted, so it never reads as a first hit (it would on every hit).
        UUID attacker = target != null && damage.getSource() instanceof Damage.EntitySource entity
                && entity.getRef() != null ? FirstHits.idOf(accessor, entity.getRef()) : null;
        last.first = attacker != null && !FirstHits.hitBefore(attacker, target);
        return last;
    }

    /**
     * The class a classless hit takes from its attacker's effects ({@link #CLASS_TAG}): the first worn effect's tag
     * value, lower-cased, or null when the attacker wears none or is no entity. Looked up once per damage and kept on
     * it, so every later read of the same damage takes the answer. Never throws.
     */
    @Nullable
    private static String taggedClass(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Damage damage) {
        try {
            String kept = damage.getIfPresentMetaObject(Meta.TAGGED_CLASS);
            if (kept != null) {
                return kept.isEmpty() ? null : kept;
            }
            String found = lookUpTag(accessor, damage);
            damage.putMetaObject(Meta.TAGGED_CLASS, found == null ? "" : found);
            return found;
        } catch (Throwable ignored) {
            // A meta store that cannot be read or written: looked up again on the next read.
            return lookUpTag(accessor, damage);
        }
    }

    /** {@link #taggedClass}'s lookup over the attacker's worn effects. Never throws. */
    @Nullable
    private static String lookUpTag(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Damage damage) {
        if (!(damage.getSource() instanceof Damage.EntitySource entity) || entity.getRef() == null
                || !entity.getRef().isValid()) {
            return null;
        }
        try {
            EffectControllerComponent ctrl =
                    accessor.getComponent(entity.getRef(), EffectControllerComponent.getComponentType());
            if (ctrl == null || ctrl.getActiveEffects().isEmpty()) {
                return null;
            }
            for (ActiveEntityEffect active : ctrl.getActiveEffects().values()) {
                EntityEffect effect = EntityEffect.getAssetMap().getAsset(active.getEntityEffectIndex());
                AssetExtraInfo.Data data = effect == null ? null : EntityEffect.CODEC.getData(effect);
                String tagged = classTag(data == null ? null : data.getRawTags());
                if (tagged != null) {
                    return tagged;
                }
            }
        } catch (Throwable ignored) {
            // An attacker whose effects cannot be read wears no class.
        }
        return null;
    }

    /**
     * The class an effect's raw tags give its wearer's classless hits ({@link #CLASS_TAG}), lower-cased, or null.
     * Pure.
     */
    @Nullable
    static String classTag(@Nullable Map<String, String[]> rawTags) {
        if (rawTags == null) {
            return null;
        }
        for (Map.Entry<String, String[]> entry : rawTags.entrySet()) {
            if (entry.getKey() == null || !entry.getKey().equalsIgnoreCase(CLASS_TAG) || entry.getValue() == null) {
                continue;
            }
            for (String value : entry.getValue()) {
                if (value != null && !value.isBlank()) {
                    return value.trim().toLowerCase(Locale.ROOT);
                }
            }
        }
        return null;
    }

    /**
     * The class a hit reads as, lower-cased, or null for none. Pure. A hit with no calculator has none. Otherwise its
     * calculator's own class wins, a damage-over-time tick's included (a tick carries its effect's calculator), unless
     * that is {@code UNKNOWN}: the engine gives a damage that names no class {@code UNKNOWN}, never null, and a
     * {@code Classes} entry never names it, so it reads as no class. Such a hit takes the class its attacker's tagged
     * effect gives ({@link #CLASS_TAG}; {@code tagged} is asked only then), unless it is a damage-over-time tick, which
     * never takes one.
     */
    @Nullable
    static String classFor(boolean hasCalculator, boolean overTime, @Nullable DamageClass own,
            @Nonnull Supplier<String> tagged) {
        if (!hasCalculator) {
            return null;
        }
        if (own != null && own != DamageClass.UNKNOWN) {
            return own.name().toLowerCase(Locale.ROOT);
        }
        return overTime ? null : tagged.get();
    }

    /** The class the hit's calculator names (the engine's {@code UNKNOWN} for none), or null with no calculator. */
    @Nullable
    private static DamageClass calculatorClass(@Nullable DamageCalculatorSystems.DamageSequence sequence) {
        if (sequence == null) {
            return null;
        }
        DamageCalculator calculator = sequence.getDamageCalculator();
        return calculator == null ? null : calculator.getDamageClass();
    }
}
