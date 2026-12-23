package com.ziggfreed.common.effect;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.OverlapBehavior;
import com.hypixel.hytale.server.core.entity.effect.ActiveEntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.combat.DamageCalculator;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.effect.duration.EffectDurations;
import com.ziggfreed.common.stats.damage.SentOnHits;
import com.ziggfreed.common.util.SafeLog;

/**
 * Puts a damage-over-time effect on an entity for someone, at a strength: the engine's own effect deals every
 * tick (its {@code DamageCalculator}, its {@code DamageCalculatorCooldown} cadence, its {@code DamageEffects}),
 * each tick credited to the owner (kill credit, the owner's outgoing damage lines, a hit step reading the
 * attacker), and this only says how hard a tick hits, through the instance's damage multiplier, and how long it
 * lasts, through the effect families' {@code Duration} rules ({@link EffectDurations#lengthAsLanded}).
 *
 * <p><b>Stacks.</b> The engine keeps one instance per entity and effect. A repeat while it is on adds one stack,
 * up to the cap, and starts its time again from the full length, or keeps what it has left when that is longer
 * ({@link EffectDurations#notShorter}); each tick then deals {@code perStack} damage a stack, the newest
 * {@code perStack} holding. Whoever repeats it takes over the credit, so two appliers build one shared set of stacks.
 * The count and the cap are kept per active instance in a weak table, so an instance that ends drops out on its own,
 * and an instance this did not put on reads as one stack of a cap of one.
 *
 * <p><b>Reading and changing it.</b> {@link #stacksOf}, {@link #capOf} and {@link #tickDamage} read an instance;
 * {@link #setStacks} leaves it at a number of stacks (its strength a stack kept, 0 taking it off), {@link #renew}
 * starts its time again from its full length, and {@link #copyOnto} puts one entity's onto another (its owner, its
 * strength a stack, its cap and its full length), so a talent can burst, thin, keep or spread one by data.
 *
 * <p>Transient and single-process; world thread only; never throws.
 */
public final class DamageOverTime {

    /** The stacks an instance this put on carries, and the most it builds to. */
    private record Held(int stacks, int cap) {
    }

    /** Each active instance this put on, and its stacks and cap. */
    private static final Map<ActiveEntityEffect, Held> STACKS = Collections.synchronizedMap(new WeakHashMap<>());

    private static volatile boolean failureWarned;

    private DamageOverTime() {
    }

    /**
     * Put {@code effectId} on {@code target} for {@code seconds} (before the Duration rules), owned by
     * {@code owner}, each tick dealing {@code perStack} damage a stack.
     *
     * @param owner     who the ticks are credited to; null or the target itself leaves the effect unowned
     * @param maxStacks the most stacks it builds to (at least one)
     * @return the stacks now on, or 0 when nothing landed: an unknown effect, one that deals no damage of its own
     *         (no {@code DamageCalculator}) or is infinite, a target with no effect controller, a refusal by the
     *         effect's {@code ApplyConditions}, or a throw
     */
    public static int land(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> target,
            @Nonnull String effectId, float seconds, @Nullable Ref<EntityStore> owner, float perStack, int maxStacks) {
        try {
            if (!target.isValid() || effectId.isBlank() || !(seconds > 0f) || !(perStack > 0f)) {
                return 0;
            }
            int index = indexOf(effectId);
            EntityEffect effect = dealing(index);
            EffectControllerComponent ctrl = effect == null ? null
                    : accessor.getComponent(target, EffectControllerComponent.getComponentType());
            if (ctrl == null) {
                return 0;
            }
            ActiveEntityEffect before = ctrl.getActiveEffects().get(index);
            if (before != null && before.isInfinite()) {
                return 0;
            }
            int cap = Math.max(1, maxStacks);
            int stacks = before == null ? 1 : Math.min(cap, stacksOf(before) + 1);
            Ref<EntityStore> credit = owner != null && owner.isValid() && !owner.equals(target) ? owner : null;
            float lasting = EffectDurations.lengthAsLanded(accessor, target, index, credit, seconds);
            return put(accessor, target, ctrl, index, effect, lasting, credit, perStack, SentOnHits.Share.NONE, stacks,
                    cap);
        } catch (Throwable t) {
            warnOnce(t);
            return 0;
        }
    }

    /** The stacks {@code active} carries: what this put on, else one. */
    public static int stacksOf(@Nonnull ActiveEntityEffect active) {
        Held held = STACKS.get(active);
        return held == null ? 1 : Math.max(1, held.stacks());
    }

    /** The most stacks {@code active} builds to: what its last landing here said, else one. */
    public static int capOf(@Nonnull ActiveEntityEffect active) {
        Held held = STACKS.get(active);
        return held == null ? 1 : Math.max(1, held.cap());
    }

    /**
     * The damage one tick of {@code active} deals now, before the carrier's resistances and the owner's outgoing
     * bonuses: its calculator's base ({@link #baseDamage}, at the instance's first length) times the instance's damage
     * multiplier, which for one this put on is its stacks times its strength a stack. 0 when it deals none.
     */
    public static float tickDamage(@Nonnull ActiveEntityEffect active, @Nullable EntityEffect effect) {
        if (effect == null) {
            return 0f;
        }
        float tick = baseDamage(effect.getDamageCalculator(), active.getInitialDuration()) * active.getDamageMultiplier();
        return Float.isFinite(tick) ? Math.max(0f, tick) : 0f;
    }

    /**
     * The active instance of the damage over time {@code effectId} on {@code carrier}, or null when it is not on, is
     * unknown, deals no damage of its own, or is infinite.
     */
    @Nullable
    public static ActiveEntityEffect activeOn(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nullable Ref<EntityStore> carrier, @Nullable String effectId) {
        try {
            if (carrier == null || !carrier.isValid() || effectId == null || effectId.isBlank()) {
                return null;
            }
            int index = indexOf(effectId);
            if (dealing(index) == null) {
                return null;
            }
            EffectControllerComponent ctrl = accessor.getComponent(carrier, EffectControllerComponent.getComponentType());
            ActiveEntityEffect active = ctrl == null ? null : ctrl.getActiveEffects().get(index);
            return active == null || active.isInfinite() ? null : active;
        } catch (Throwable t) {
            warnOnce(t);
            return null;
        }
    }

    /**
     * Leave the damage over time {@code effectId} on {@code carrier} at {@code stacks} (held to its cap), each tick
     * still dealing its strength a stack; 0 or fewer takes it off. Nothing when it is not on.
     *
     * @return the stacks now on (0 when it was taken off or was not on)
     */
    public static int setStacks(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> carrier,
            @Nonnull String effectId, int stacks) {
        try {
            ActiveEntityEffect active = activeOn(accessor, carrier, effectId);
            if (active == null) {
                return 0;
            }
            int index = active.getEntityEffectIndex();
            if (stacks <= 0) {
                EffectControllerComponent ctrl = accessor.getComponent(carrier,
                        EffectControllerComponent.getComponentType());
                if (ctrl != null) {
                    ctrl.removeEffect(carrier, index, accessor);
                }
                STACKS.remove(active);
                return 0;
            }
            int cap = capOf(active);
            int now = Math.min(cap, stacks);
            int was = stacksOf(active);
            if (now != was) {
                active.setDamageMultiplier(active.getDamageMultiplier() * now / was);
            }
            STACKS.put(active, new Held(now, cap));
            return now;
        } catch (Throwable t) {
            warnOnce(t);
            return 0;
        }
    }

    /**
     * Start the time of the damage over time {@code effectId} on {@code carrier} again from its full length (the
     * length it first landed with), its stacks, strength and owner kept. Nothing when it is not on.
     *
     * @return whether it was renewed
     */
    public static boolean renew(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> carrier,
            @Nonnull String effectId) {
        try {
            ActiveEntityEffect active = activeOn(accessor, carrier, effectId);
            EffectControllerComponent ctrl = active == null ? null
                    : accessor.getComponent(carrier, EffectControllerComponent.getComponentType());
            EntityEffect effect = active == null ? null : dealing(active.getEntityEffectIndex());
            if (ctrl == null || effect == null) {
                return false;
            }
            float full = active.getInitialDuration();
            if (!(full > 0f) || !(full > active.getRemainingDuration())) {
                return false;
            }
            // Overwrite keeps the instance (and so its stacks and strength) and sets its time; marked, so the
            // Duration pass does not read the longer time as a fresh landing and lengthen it again.
            if (!ctrl.addEffect(carrier, active.getEntityEffectIndex(), effect, full, OverlapBehavior.OVERWRITE,
                    accessor, active.getOwner())) {
                return false;
            }
            EffectDurations.markLanded(active, full);
            return true;
        } catch (Throwable t) {
            warnOnce(t);
            return false;
        }
    }

    /**
     * Put the damage over time {@code effectId} that {@code source} carries onto {@code target}: its owner, its
     * strength a stack, its cap and its full length, carrying {@code carried} stacks (every stack the source has when
     * null) on top of what the target already holds of it, held to the cap. The ticks are the owner's, as the source's
     * are. Nothing when the source does not carry it, or the target is the source.
     *
     * @return the stacks now on the target, or 0 when nothing landed
     */
    public static int copyOnto(@Nonnull ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> source,
            @Nonnull Ref<EntityStore> target, @Nonnull String effectId, @Nullable Integer carried) {
        try {
            if (!target.isValid() || target.equals(source)) {
                return 0;
            }
            ActiveEntityEffect from = activeOn(accessor, source, effectId);
            if (from == null) {
                return 0;
            }
            int index = from.getEntityEffectIndex();
            EntityEffect effect = dealing(index);
            EffectControllerComponent ctrl = effect == null ? null
                    : accessor.getComponent(target, EffectControllerComponent.getComponentType());
            if (ctrl == null) {
                return 0;
            }
            float base = baseDamage(effect.getDamageCalculator(), from.getInitialDuration());
            int fromStacks = stacksOf(from);
            float perStack = base > 0f ? from.getDamageMultiplier() * base / fromStacks : 0f;
            int moving = carried == null ? fromStacks : carried;
            if (!(perStack > 0f) || moving <= 0) {
                return 0;
            }
            ActiveEntityEffect before = ctrl.getActiveEffects().get(index);
            if (before != null && before.isInfinite()) {
                return 0;
            }
            int cap = Math.max(capOf(from), before == null ? 1 : capOf(before));
            int stacks = Math.min(cap, (before == null ? 0 : stacksOf(before)) + moving);
            Ref<EntityStore> owner = from.getOwner();
            Ref<EntityStore> credit = owner != null && owner.isValid() && !owner.equals(target) ? owner : null;
            return put(accessor, target, ctrl, index, effect, from.getInitialDuration(), credit, perStack,
                    SentOnHits.shareOf(from), stacks, cap);
        } catch (Throwable t) {
            warnOnce(t);
            return 0;
        }
    }

    /**
     * The damage one tick of a calculator deals before any strength, across its types and the middle of its random
     * spread; 0 when it deals none. {@code durationSeconds} matters only to a {@code DPS} calculator.
     */
    public static float baseDamage(@Nullable DamageCalculator calculator, double durationSeconds) {
        if (calculator == null) {
            return 0f;
        }
        float[] range = new float[2];
        calculator.computeDamageRange(durationSeconds, range);
        float mid = (range[0] + range[1]) / 2f;
        return Float.isFinite(mid) ? Math.max(0f, mid) : 0f;
    }

    /**
     * Land (or restart) the instance at {@code lasting} seconds, or what it has left when that is longer, for
     * {@code credit}, at {@code stacks} of {@code perStack} each ({@code sentOn}: how much of it is a hit's share,
     * already through the owner's side, {@link SentOnHits}), and keep its count. 0 when the engine refused it.
     */
    private static int put(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> target,
            @Nonnull EffectControllerComponent ctrl, int index, @Nonnull EntityEffect effect, float lasting,
            @Nullable Ref<EntityStore> credit, float perStack, @Nonnull SentOnHits.Share sentOn,
            int stacks, int cap) {
        float runs = EffectDurations.notShorter(accessor, target, index, lasting);
        if (!ctrl.addEffect(target, index, effect, runs, OverlapBehavior.OVERWRITE, accessor, credit)) {
            return 0;
        }
        ActiveEntityEffect active = ctrl.getActiveEffects().get(index);
        if (active == null) {
            return 0;
        }
        float base = baseDamage(effect.getDamageCalculator(), active.getInitialDuration());
        if (!(base > 0f)) {
            return 0;
        }
        active.setDamageMultiplier(perStack * stacks / base);
        SentOnHits.mark(active, sentOn);
        STACKS.put(active, new Held(stacks, cap));
        EffectDurations.markLanded(active, runs);
        return stacks;
    }

    /** The effect store's index of {@code effectId}, or {@link Integer#MIN_VALUE} when unknown. */
    private static int indexOf(@Nonnull String effectId) {
        return EntityEffect.getAssetMap().getIndex(effectId.trim());
    }

    /** The effect at {@code index} when it deals damage of its own and is timed, else null. */
    @Nullable
    private static EntityEffect dealing(int index) {
        EntityEffect effect = index == Integer.MIN_VALUE ? null : EntityEffect.getAssetMap().getAsset(index);
        return effect == null || effect.isInfinite() || effect.getDamageCalculator() == null ? null : effect;
    }

    private static void warnOnce(@Nonnull Throwable t) {
        if (!failureWarned) {
            failureWarned = true;
            SafeLog.warn("[dot] putting or changing a damage over time failed (named once): " + t);
        }
    }
}
