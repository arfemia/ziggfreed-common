package com.ziggfreed.common.proc;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.assetstore.map.AssetMapWithIndexes;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.ColorLight;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.OverlapBehavior;
import com.hypixel.hytale.server.core.entity.effect.ActiveEntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.effect.NativeEffectUtil;
import com.ziggfreed.common.effect.control.AggroControl;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.stats.condition.Nearby;
import com.ziggfreed.common.util.LowerKeys;

/**
 * The runtime of held effects ({@link HeldEffectAsset}): on the holder pass, every effect a file names is put on,
 * with no end, while any live file naming it is on, and taken off the first pass none is. A file is on while its hold
 * stands, once it has stood its {@code Hold} seconds, and for its {@code Linger} seconds after it stops (each file
 * keeps its own times, per holder, never saved). Only an effect worn with no end is taken off, so a timed apply of the
 * same effect by something else runs out on its own. World thread; a holder's times are its world's thread's alone.
 *
 * <p><b>Auras.</b> A file with {@code Reach} also puts its effect on the others in reach while it is on (the holder's
 * allies, the creatures their taunt holds, the creatures that act for them or every tamed one, and its {@code Share}
 * of stats, summed over the holder's files, through {@link HeldShares}; its {@code Fetch} through {@link HeldFetch}),
 * each for {@value #REACH_SECONDS} seconds at a time with the holder as its
 * owner, topped up while it has under {@value #REFRESH_BELOW} seconds left. Nothing keeps a record of who wears it, so
 * nothing goes stale: whoever steps out of reach, a hold that ends, a holder that dies, leaves or changes worlds, each
 * leaves the effect to run out on its own within that time. One that already wears it with no end (their own held
 * effect) is left alone. Bounded: one pass reaches at most {@code Max} (never past 32) within {@code Radius} (never
 * past 64), four times a second.
 *
 * <p><b>Senses and lights.</b> While a file is on, its {@code Sense} is kept up a pass more ({@link Senses#hold}) and
 * its {@code Light} shines: the brightest of the holder's own on the holder, the brightest an aura carries on each ally
 * it reached ({@link Lights#settle}, once a pass, also when no light is wanted, so the last one goes out). A file may
 * name a sense or a light and no effect.
 */
final class HeldEffects {

    /** How long one aura apply lasts on another. */
    static final float REACH_SECONDS = 1.5f;

    /** An aura on another is topped up when it has less than this left. */
    static final float REFRESH_BELOW = 0.8f;

    /** One file's times on one holder: since when its hold has stood (-1: not standing), since when it stopped. */
    static final class Times {
        long standingSince = -1L;
        long stoppedAt = -1L;
        boolean on;
    }

    private static final Map<Ref<EntityStore>, Map<String, Times>> TIMES = new ConcurrentHashMap<>();

    private HeldEffects() {
    }

    /** Reconcile every held effect on {@code holder}, and reach the others its auras reach. */
    static void pass(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            @Nonnull FactorContext context, @Nonnull Instant now, long nanos) {
        List<HeldEffectAsset> files = HeldEffectConfig.getInstance().held();
        if (files.isEmpty()) {
            Lights.settle(accessor, holder, null, List.of(), null, nanos);
            return;
        }
        Map<String, Times> times = TIMES.computeIfAbsent(holder, h -> new HashMap<>());
        Map<String, Boolean> wanted = new LinkedHashMap<>();
        Map<String, String> spelled = new LinkedHashMap<>();
        ColorLight light = null;
        ColorLight reachLight = null;
        List<Ref<EntityStore>> lightReached = new ArrayList<>();
        HeldShares.Pass shares = new HeldShares.Pass();
        for (HeldEffectAsset file : files) {
            // Every file here carries something (HeldEffectConfig keeps only those): an effect, a sense, a light, a
            // share or a fetch.
            String effect = file.effect();
            HeldEffectAsset.Reach reach = file.reach();
            // Only a file with a Reach fills or reads it (on() adds to it only then), so the rest share the empty one.
            List<Ref<EntityStore>> reached = reach == null ? List.of() : new ArrayList<>();
            boolean on = on(accessor, holder, file, reach, context, now, nanos, times, reached);
            if (effect != null) {
                String key = LowerKeys.of(effect);
                spelled.putIfAbsent(key, effect);
                wanted.merge(key, on && (reach == null || reach.self()), Boolean::logicalOr);
            }
            if (on && reach != null) {
                if (effect != null) {
                    for (Ref<EntityStore> other : reached) {
                        topUp(accessor, other, effect, holder);
                    }
                }
                shares.add(accessor, holder, context, reach.share(), reached);
                if (file.fetch() != null) {
                    HeldFetch.fetch(accessor, holder, context, file, reached, nanos);
                }
            }
            if (!on) {
                continue;
            }
            if (file.sense() != null) {
                Senses.hold(holder, file.sense(), nanos);
            }
            LightSpec spec = file.light();
            if (spec != null) {
                ColorLight shine = spec.light(Lights.radiusOf(spec, context));
                if (reach == null || reach.self()) {
                    light = brighter(light, shine);
                }
                if (reach != null && !reached.isEmpty()) {
                    reachLight = brighter(reachLight, shine);
                    lightReached.addAll(reached);
                }
            }
            if (on && file.swapBlocks() != null) {
                // Each pass re-asks the cells around the holder's feet: one already swapped is topped up, one they
                // left comes back when its time runs out.
                SwapBlocksStep.runHeld(accessor, holder, file.swapBlocks(), context);
            }
            if (on && file.pullItems() != null) {
                PullItemsStep.runHeld(accessor, holder, file.pullItems(), context);
            }
        }
        Lights.settle(accessor, holder, light, lightReached, reachLight, nanos);
        shares.give(accessor);
        for (Map.Entry<String, Boolean> entry : wanted.entrySet()) {
            String effect = spelled.get(entry.getKey());
            Float remaining = NativeEffectUtil.remaining(accessor, holder, effect);
            boolean worn = remaining != null && remaining.isInfinite();
            if (entry.getValue() && !worn) {
                NativeEffectUtil.applyInfinite(accessor, holder, effect);
            } else if (!entry.getValue() && worn) {
                NativeEffectUtil.remove(accessor, holder, effect);
            }
        }
    }

    /**
     * Is {@code file} on for {@code holder} this pass, its Hold and Linger read? With {@code Reach} (the file's own,
     * read once by the pass), the others it reaches this pass go into {@code reached} (its {@code Min} of them a part
     * of the hold standing).
     */
    private static boolean on(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            @Nonnull HeldEffectAsset file, @Nullable HeldEffectAsset.Reach reach, @Nonnull FactorContext context,
            @Nonnull Instant now, long nanos, @Nonnull Map<String, Times> times,
            @Nonnull List<Ref<EntityStore>> reached) {
        String key = file.getId() == null ? "" : LowerKeys.of(file.getId());
        if (!file.isEnabled() || !Procs.gatePasses(file.liveRequires(), context)) {
            times.remove(key);
            return false;
        }
        boolean standing = holds(accessor, holder, file, now);
        // A hold that does not stand, with no linger to keep the file on, reaches no one: skip the look around.
        if (reach != null && (standing || file.linger() != null)) {
            reached.addAll(reach(accessor, context, holder, reach, now));
            standing &= reached.size() >= reach.min() && enemiesNear(accessor, holder, reach, now);
        }
        if (file.hold() == null && file.linger() == null) {
            times.remove(key);
            return standing;
        }
        Times state = times.computeIfAbsent(key, k -> new Times());
        return step(state, standing, nanos, seconds(file.hold(), context), seconds(file.linger(), context));
    }

    /**
     * Are at least {@code Reach.EnemyPlayers} enemy players within the reach's radius of {@code holder}
     * ({@link Nearby#enemyPlayers}: the players the holder may harm, none with PvP off)? True when the file needs none.
     */
    private static boolean enemiesNear(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nonnull HeldEffectAsset.Reach reach, @Nonnull Instant now) {
        int needed = reach.enemyPlayers();
        return needed <= 0
                || Nearby.enemyPlayers(accessor, holder, reach.radius(), null, now, needed) >= needed;
    }

    /**
     * One look at a file's times: its hold {@code standing} or not at {@code nanos}, with a hold of
     * {@code holdNanos} before it goes on and a linger of {@code lingerNanos} after it stops. Answers whether it is on,
     * and keeps the times for the next look. Pure.
     */
    static boolean step(@Nonnull Times state, boolean standing, long nanos, long holdNanos, long lingerNanos) {
        if (standing) {
            state.stoppedAt = -1L;
            if (state.standingSince < 0L) {
                state.standingSince = nanos;
            }
            if (!state.on && nanos - state.standingSince >= holdNanos) {
                state.on = true;
            }
            return state.on;
        }
        state.standingSince = -1L;
        if (!state.on) {
            return false;
        }
        if (state.stoppedAt < 0L) {
            state.stoppedAt = nanos;
        }
        if (nanos - state.stoppedAt >= lingerNanos) {
            state.on = false;
            state.stoppedAt = -1L;
        }
        return state.on;
    }

    /**
     * The others an aura reaches from {@code holder}: their allies and, or, the creatures their taunt holds, within
     * the radius and meeting the conditions, behind them when asked, allies first then nearest, at most {@code Max}.
     */
    @Nonnull
    private static List<Ref<EntityStore>> reach(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull FactorContext context, @Nonnull Ref<EntityStore> holder, @Nonnull HeldEffectAsset.Reach reach,
            @Nonnull Instant now) {
        int max = Math.max(reach.max(), reach.min());
        Vector3d at = Nearby.positionOf(accessor, holder);
        if (max <= 0 || at == null || !(reach.radius() > 0.0) || reach.reachesNoKind()) {
            return List.of();
        }
        double[] look = reach.behind() ? ProcActions.levelLook(accessor, holder) : null;
        if (reach.behind() && look == null) {
            return List.of();
        }
        List<Ref<EntityStore>> out = new ArrayList<>();
        if (reach.friends()) {
            // The holder's own creatures lead, so a full party never crowds them out of the reach.
            addCreatures(accessor, Nearby.ownedAround(accessor, holder, at, reach.radius(), reach.conditions(), now,
                    0), at, look, out, max);
        }
        if (reach.allies() || reach.friends()) {
            for (Ref<EntityStore> other : Nearby.alliesAround(accessor, holder, at, reach.radius(),
                    reach.conditions(), now, 0)) {
                if (look == null || behind(at, look, Nearby.positionOf(accessor, other))) {
                    out.add(other);
                    if (out.size() >= max) {
                        return out;
                    }
                }
            }
        }
        if (reach.taunted()) {
            for (Ref<EntityStore> foe : Nearby.foesAround(accessor, holder, at, reach.radius(), reach.conditions(),
                    now, 0)) {
                if (AggroControl.tauntedBy(accessor, holder, foe)
                        && (look == null || behind(at, look, Nearby.positionOf(accessor, foe)))) {
                    out.add(foe);
                    if (out.size() >= max) {
                        return out;
                    }
                }
            }
        }
        if (reach.friends() && out.size() < max) {
            addCreatures(accessor, Nearby.alliedOwnedAround(accessor, holder, at, reach.radius(), reach.conditions(),
                    now, 0), at, look, out, max);
        }
        // The holder's own creatures first, so a full reach never leaves them out for another's.
        if (reach.owned() || reach.tamed()) {
            addCreatures(accessor, Nearby.ownedAround(accessor, holder, at, reach.radius(), reach.conditions(), now,
                    0), at, look, out, max);
        }
        if (reach.tamed() && out.size() < max) {
            addCreatures(accessor, Nearby.tamedAround(accessor, holder, at, reach.radius(), reach.conditions(), now,
                    0), at, look, out, max);
        }
        return out;
    }

    /** Add {@code found} to {@code out} (behind the holder when asked, none twice) until it holds {@code max}. */
    private static void addCreatures(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull List<Ref<EntityStore>> found, @Nonnull Vector3d at, @Nullable double[] look,
            @Nonnull List<Ref<EntityStore>> out, int max) {
        for (Ref<EntityStore> one : found) {
            if (out.size() >= max) {
                return;
            }
            if (!containsSame(out, one) && (look == null || behind(at, look, Nearby.positionOf(accessor, one)))) {
                out.add(one);
            }
        }
    }

    /** Does {@code refs} hold {@code one} (a ref holds no equality of its own)? */
    private static boolean containsSame(@Nonnull List<Ref<EntityStore>> refs, @Nonnull Ref<EntityStore> one) {
        for (Ref<EntityStore> ref : refs) {
            if (Nearby.same(ref, one)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Does one standing at {@code there} stand behind a holder at {@code at} looking along {@code look} (a level unit
     * {x, z})? Behind is the far side of the line across the holder's look. Pure.
     */
    static boolean behind(@Nonnull Vector3d at, @Nonnull double[] look, @Nullable Vector3d there) {
        if (there == null) {
            return false;
        }
        double dx = there.x - at.x;
        double dz = there.z - at.z;
        return dx * look[0] + dz * look[1] < 0.0;
    }

    /**
     * Put {@code effect} on {@code other} for {@value #REACH_SECONDS} seconds, owned by {@code holder}, unless it
     * already wears it with no end or with at least {@value #REFRESH_BELOW} seconds left.
     */
    private static void topUp(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> other,
            @Nonnull String effectId, @Nonnull Ref<EntityStore> holder) {
        try {
            if (!other.isValid() || Nearby.same(other, holder)) {
                return;
            }
            int index = EntityEffect.getAssetMap().getIndex(effectId);
            EntityEffect effect = index == AssetMapWithIndexes.NOT_FOUND ? null
                    : EntityEffect.getAssetMap().getAsset(index);
            EffectControllerComponent controller = effect == null ? null
                    : accessor.getComponent(other, EffectControllerComponent.getComponentType());
            if (controller == null) {
                return;
            }
            ActiveEntityEffect active = controller.getActiveEffects().get(index);
            if (active != null && (active.isInfinite() || active.getRemainingDuration() >= REFRESH_BELOW)) {
                return;
            }
            controller.addEffect(other, index, effect, REACH_SECONDS, OverlapBehavior.OVERWRITE, accessor, holder);
        } catch (Throwable t) {
            Procs.failed("an aura reaching another", t);
        }
    }

    /** The wider of two lights (the first on a tie); either may be null. Pure. */
    @Nullable
    static ColorLight brighter(@Nullable ColorLight a, @Nullable ColorLight b) {
        if (a == null) {
            return b;
        }
        return b == null || a.radius >= b.radius ? a : b;
    }

    private static long seconds(@Nullable FactorFormula formula, @Nonnull FactorContext context) {
        if (formula == null) {
            return 0L;
        }
        double value = Procs.evaluate(formula, context);
        return value > 0.0 ? (long) (value * 1_000_000_000.0) : 0L;
    }

    /** Does the file's hold stand for {@code holder}: its stat above 0, its conditions? */
    private static boolean holds(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            @Nonnull HeldEffectAsset file, @Nonnull Instant now) {
        String stat = file.stat();
        if (stat != null && !(Procs.statPoints(accessor, holder, stat) > 0.0)) {
            return false;
        }
        return Nearby.allHold(accessor, holder, file.holderConditions(), now);
    }

    /** Forget a holder that left its store. */
    static void forget(@Nonnull Ref<EntityStore> ref) {
        TIMES.remove(ref);
        HeldFetch.forget(ref);
    }
}
