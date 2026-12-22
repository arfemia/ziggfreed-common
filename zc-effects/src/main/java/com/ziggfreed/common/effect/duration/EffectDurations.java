package com.ziggfreed.common.effect.duration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.DoubleUnaryOperator;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.OverlapBehavior;
import com.hypixel.hytale.server.core.entity.effect.ActiveEntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.effect.landing.EffectLandings;
import com.ziggfreed.common.stats.CeilingTags;
import com.ziggfreed.common.stats.StatHolds;
import com.ziggfreed.common.stats.StatIndexCache;
import com.ziggfreed.common.stats.condition.ControlKinds;
import com.ziggfreed.common.stats.condition.EffectFamilies;
import com.ziggfreed.common.stats.condition.EffectFamilyAsset;
import com.ziggfreed.common.stats.condition.EffectFamilyConfig;
import com.ziggfreed.common.stats.damage.TypedDamageBonuses;
import com.ziggfreed.common.util.SafeLog;

/**
 * How long an effect lasts as it lands, by stats (R757): an effect family's {@code Duration} rule
 * ({@code EffectFamilyAsset.Duration}) names a stat of whoever put the effect on, each point a second more
 * ({@code EffectDuration_Dot}: your poisons last longer), and one of whoever carries it, each point a percent off
 * held to the family's cap ({@code EffectTaken_Control}: stuns on you end sooner); and a kind of control's
 * {@code MaxSeconds} (zc-entity's {@code ControlKinds}, the Control Kinds screen) is the longest an effect of that kind
 * lasts on anyone. A fixed control (its effect tagged {@code "ZigControl": ["Fixed"]}) skips what the Crowd Control
 * settings say: the carrier's percent off, the owner's added seconds.
 *
 * <p><b>When.</b> The engine has no moment for an effect landing, so this reads every active effect through the one
 * landing watch ({@link EffectLandings}: a player each tick, a creature a few times a second, each tick a creature a
 * hit landed on lately, and any carrier the tick an effect is put on it), the first time it is seen and again each time
 * it is put on anew while it runs, and changes its remaining time once through the engine's own {@code addEffect} with
 * the owner kept. An applier that puts an effect on itself reads the rules as it lands ({@link #landOwned},
 * {@link #lengthAsLanded} then {@link #markLanded}) so the watch never changes it twice.
 *
 * <p><b>Put on again while it runs</b> ({@link #runsOn}). The engine sets the time left to the new put's plain length,
 * however much was left. An effect an owner's stat may lengthen ({@link #lengthens}) then runs on for the longer of
 * what it had left and the new put's length through the rules, so a second burn never ends the first one's added
 * seconds and nobody's short one cuts another's long one. Any other effect is the engine's to restart.
 *
 * <p>What was seen is kept per active effect object in a weak table, so a removed effect drops out on its own.
 * Transient and single-process; world thread only; never throws.
 */
public final class EffectDurations {

    /** A change in remaining time smaller than this is not a refresh. */
    private static final float EPSILON = 0.05f;

    /**
     * An active effect as last left: its remaining time, and when, on which world's clock. No clock: an applier landed
     * it through the rules itself since the last look ({@link #markLanded}).
     */
    record Seen(float seconds, @Nullable EffectLandings.Clock clock, double at) {

        Seen(float seconds, @Nonnull EffectLandings.Clock clock) {
            this(seconds, clock, clock.now());
        }

        /** Landed through the rules by its own applier. */
        static Seen marked(float seconds) {
            return new Seen(seconds, null, 0.0);
        }

        /** Is it this tick's: landed by its own applier, or read at this very time on the clock? */
        boolean isNow(@Nonnull EffectLandings.Clock now) {
            return clock == null || (clock == now && at == now.now());
        }

        /** What it would have left now, had nothing been put on since. */
        float left(@Nonnull EffectLandings.Clock now) {
            return clock == now ? (float) Math.max(0.0, seconds - (now.now() - at)) : seconds;
        }
    }

    /** Each active effect seen, as last left. */
    private static final Map<ActiveEntityEffect, Seen> SEEN = Collections.synchronizedMap(new WeakHashMap<>());

    /** The length pass as a reader of the landing watch, registered by {@link DurationBootstrap}. */
    static final EffectLandings.Watcher WATCHER = new EffectLandings.Watcher() {
        @Override
        public boolean listening() {
            return EffectFamilies.anyDurationRule() || ControlKinds.cappedMask() != 0;
        }

        @Override
        public void seen(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> carrier,
                @Nonnull ActiveEntityEffect active, @Nonnull EffectLandings.Sight sight) {
            adjust(store, carrier, active, sight);
        }
    };

    private static volatile boolean failureWarned;

    private EffectDurations() {
    }

    /**
     * Read one active effect of {@code ref}: if it landed or was put on again since it was last read, change its
     * remaining time by its families' rules and its kinds' cap ({@link #runsOn}). Never throws.
     */
    private static void adjust(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull ActiveEntityEffect active, @Nonnull EffectLandings.Sight sight) {
        try {
            if (active.isInfinite()) {
                return;
            }
            float remaining = active.getRemainingDuration();
            Seen last = SEEN.put(active, new Seen(remaining, sight.clock()));
            int index = active.getEntityEffectIndex();
            if (!hasRule(index)) {
                return;
            }
            float changed = runsOn(last, sight, remaining, lengthens(index),
                    seconds -> changedLength(accessor, ref, index, active.getOwner(), (float) seconds));
            if (Math.abs(changed - remaining) < EPSILON) {
                return;
            }
            EntityEffect effect = EntityEffect.getAssetMap().getAsset(index);
            EffectControllerComponent ctrl = accessor.getComponent(ref, EffectControllerComponent.getComponentType());
            if (effect == null || ctrl == null) {
                return;
            }
            if (ctrl.addEffect(ref, index, effect, changed, OverlapBehavior.OVERWRITE, accessor, active.getOwner())) {
                SEEN.put(active, new Seen(changed, sight.clock()));
            }
        } catch (Throwable t) {
            warnOnce("changing an effect's length", t);
        }
    }

    /**
     * How long an active effect with {@code remaining} seconds left runs on from this look: {@code remaining} itself
     * when nothing put it on since it was {@code last} seen (null: never), else its length {@code asLanded}. One a stat
     * may lengthen ({@code lengthens}) lands as the longest plain put of the tick, since an earlier one may be longer
     * than the last and no put has been through the rules yet, and never runs on for less than it still had, which has.
     * Pure.
     */
    static float runsOn(@Nullable Seen last, @Nonnull EffectLandings.Sight sight, float remaining, boolean lengthens,
            @Nonnull DoubleUnaryOperator asLanded) {
        if (!(remaining > 0f) || (last != null && !putOnAgain(last, sight, remaining, lengthens))) {
            return remaining;
        }
        if (!lengthens) {
            return (float) asLanded.applyAsDouble(remaining);
        }
        EffectLandings.Put put = sight.put();
        // The earlier put that is this tick's own ruled landing is no plain one: it counts as what is left.
        boolean plainEarlier = put != null
                && !(last != null && last.isNow(sight.clock()) && put.earlier() == last.seconds());
        float lasting = (float) asLanded.applyAsDouble(plainEarlier ? Math.max(remaining, put.earlier()) : remaining);
        float left = last == null || (put != null && put.afresh()) ? 0f : last.left(sight.clock());
        return Math.max(lasting, left);
    }

    /**
     * Was an effect put on since it was {@code last} seen? One that runs longer than it did was. One a stat may lengthen
     * also was when the engine says so (this tick's put, one already through the rules aside), or when it has less left
     * than the clock took off it (a put the queue dropped before a look). What was seen in another world says nothing.
     * Pure.
     */
    private static boolean putOnAgain(@Nonnull Seen last, @Nonnull EffectLandings.Sight sight, float remaining,
            boolean lengthens) {
        if (remaining > last.seconds() + EPSILON) {
            return true;
        }
        if (!lengthens) {
            return false;
        }
        if (last.isNow(sight.clock())) {
            return sight.put() != null && sight.put().seconds() != last.seconds();
        }
        return last.clock() == sight.clock()
                && (sight.put() != null || remaining < last.left(sight.clock()) - EPSILON);
    }

    /** May an owner's stat lengthen the effect at {@code index}: a family's {@code AddedBy}, a fixed control aside? */
    private static boolean lengthens(int index) {
        if (EffectFamilies.isFixed(index) && ControlKinds.fixedSkipsAddedSeconds()) {
            return false;
        }
        for (EffectFamilies.DurationRule rule : EffectFamilies.durationRules(index)) {
            if (rule.addedBy() != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * The length to overwrite the effect at {@code effectIndex} on {@code carrier} with, for an applier that lands
     * {@code lasting} seconds (already through the rules, {@link #lengthAsLanded}) where it may be on already: never
     * less than it runs on for when an owner's stat may lengthen it, so a short one never cuts a long one. What it runs
     * on for is read as the watch would read it now ({@link #runsOn}), so a plain put of this tick the watch has not
     * seen yet counts through the rules too. {@code lasting} when it is not on, is timeless, or no stat lengthens it.
     * World thread; changes nothing; never throws.
     */
    public static float notShorter(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> carrier, int effectIndex, float lasting) {
        try {
            EffectControllerComponent ctrl = lengthens(effectIndex)
                    ? accessor.getComponent(carrier, EffectControllerComponent.getComponentType()) : null;
            ActiveEntityEffect running = ctrl == null ? null : ctrl.getActiveEffects().get(effectIndex);
            if (running == null || running.isInfinite()) {
                return lasting;
            }
            float left = runsOn(SEEN.get(running), EffectLandings.sightOf(ctrl, carrier, effectIndex),
                    running.getRemainingDuration(), true,
                    seconds -> changedLength(accessor, carrier, effectIndex, running.getOwner(), (float) seconds));
            return Math.max(lasting, left);
        } catch (Throwable t) {
            warnOnce("reading an effect's time left", t);
            return lasting;
        }
    }

    /**
     * How long an effect lasts as it lands, for an applier that puts it on itself (a stacking damage over time, whose
     * refresh may shorten what is left, which the watch would not read as a landing): {@code seconds} through the
     * Duration rules of every family the effect at {@code effectIndex} is in, {@code owner}'s added seconds and
     * {@code carrier}'s cut, held to its kinds' cap. Pair it with {@link #markLanded} on the instance it lands as, so
     * the watch does not change it again. {@code seconds} unchanged when nothing rules it. Never throws.
     */
    public static float lengthAsLanded(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> carrier, int effectIndex, @Nullable Ref<EntityStore> owner, float seconds) {
        try {
            return hasRule(effectIndex) ? changedLength(accessor, carrier, effectIndex, owner, seconds) : seconds;
        } catch (Throwable t) {
            warnOnce("changing an effect's length", t);
            return seconds;
        }
    }

    /** Record that {@code active} landed with {@code remaining} seconds already through the rules ({@link #lengthAsLanded}). */
    public static void markLanded(@Nonnull ActiveEntityEffect active, float remaining) {
        SEEN.put(active, Seen.marked(remaining));
    }

    /**
     * Put the timed effect {@code effectId} on {@code target} for {@code seconds} (before the Duration rules) under
     * {@code overlap}, owned by {@code owner}, so the families' rules read the owner's stats as it lands (your roots
     * hold longer) and the carrier's cut: {@link #lengthAsLanded}, times {@code scale} (0 to 1, what a control that
     * shrinks on repeat keeps of it, so the owner's added seconds shrink with the rest), then {@link #markLanded}, as
     * {@code DamageOverTime} lands one. Overwriting one a stat may lengthen never leaves it shorter
     * ({@link #notShorter}). A null owner, or the target itself, leaves it unowned: none of anyone's stats lengthens
     * it (a step that spares a boss or an elite passes none). World thread; never throws.
     *
     * @return true when it landed; false for an unknown or infinite effect, a target with no effect controller, a
     *         refusal by the effect's own {@code ApplyConditions} (an immunity), a non-positive length, or a throw
     */
    public static boolean landOwned(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> target, @Nullable String effectId, float seconds,
            @Nonnull OverlapBehavior overlap, @Nullable Ref<EntityStore> owner, float scale) {
        try {
            if (effectId == null || effectId.isBlank() || !target.isValid() || !(seconds > 0f)) {
                return false;
            }
            int index = EntityEffect.getAssetMap().getIndex(effectId);
            EntityEffect effect = index == Integer.MIN_VALUE ? null : EntityEffect.getAssetMap().getAsset(index);
            if (effect == null || effect.isInfinite()) {
                return false;
            }
            EffectControllerComponent ctrl = accessor.getComponent(target, EffectControllerComponent.getComponentType());
            if (ctrl == null) {
                return false;
            }
            Ref<EntityStore> credit = owner != null && owner.isValid() && !owner.equals(target) ? owner : null;
            float kept = Math.max(0f, Math.min(1f, scale));
            float lasting = lengthAsLanded(accessor, target, index, credit, seconds) * kept;
            if (!(lasting > 0f)) {
                return false;
            }
            ActiveEntityEffect running = ctrl.getActiveEffects().get(index);
            if (overlap == OverlapBehavior.OVERWRITE) {
                lasting = notShorter(accessor, target, index, lasting);
            }
            if (!ctrl.addEffect(target, index, effect, lasting, overlap, accessor, credit)) {
                return false;
            }
            ActiveEntityEffect active = ctrl.getActiveEffects().get(index);
            // An Ignore over one that runs changed nothing, so whatever put that one on is still to be read.
            if (active != null && (running == null || overlap != OverlapBehavior.IGNORE)) {
                markLanded(active, active.getRemainingDuration());
            }
            EffectLandings.watch(target, System.nanoTime());
            return true;
        } catch (Throwable t) {
            warnOnce("landing an owned effect", t);
            return false;
        }
    }

    /** {@link #landOwned(ComponentAccessor, Ref, String, float, OverlapBehavior, Ref, float)} kept whole. */
    public static boolean landOwned(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> target, @Nullable String effectId, float seconds,
            @Nonnull OverlapBehavior overlap, @Nullable Ref<EntityStore> owner) {
        return landOwned(accessor, target, effectId, seconds, overlap, owner, 1f);
    }

    /**
     * The length after the rules: {@code remaining} plus {@code addedSeconds} (a negative amount shortens it: a
     * talent's "your freezes are shorter"), then less {@code cutPercent} (held to [0, {@code cutCap}]) of that, never
     * below a tenth of a second, and never past {@code maxSeconds} when that is above 0. Pure.
     */
    public static double lasting(double remaining, double addedSeconds, double cutPercent, double cutCap,
            double maxSeconds) {
        return lasting(remaining, addedSeconds, cutPercent, 0.0, cutCap, maxSeconds);
    }

    /**
     * The length after the rules: {@code remaining} plus {@code addedSeconds} (a negative amount shortens it), then
     * less {@code cutSeconds} and {@code cutPercent} of that, the two together never past {@code cutCap} percent of it
     * (so no stat makes anyone immune), never below a tenth of a second, and never past {@code maxSeconds} when that
     * is above 0. Pure.
     */
    public static double lasting(double remaining, double addedSeconds, double cutPercent, double cutSeconds,
            double cutCap, double maxSeconds) {
        double longer = remaining + (Double.isFinite(addedSeconds) ? addedSeconds : 0.0);
        double cap = Math.max(0.0, cutCap);
        double percent = Double.isFinite(cutPercent) ? Math.max(0.0, Math.min(cap, cutPercent)) : 0.0;
        double seconds = Double.isFinite(cutSeconds) ? Math.max(0.0, cutSeconds) : 0.0;
        double cut = Math.min(Math.max(0.0, longer) * cap / 100.0, seconds + Math.max(0.0, longer) * percent / 100.0);
        double held = Math.max(0.1, longer - cut);
        return maxSeconds > 0.0 && Double.isFinite(maxSeconds) ? Math.min(held, Math.max(0.1, maxSeconds)) : held;
    }

    /** Does anything rule the effect at {@code index}'s length: a family's Duration rule, or a kind's cap? */
    private static boolean hasRule(int index) {
        return !EffectFamilies.durationRules(index).isEmpty()
                || (EffectFamilies.controlKindMask(index) & ControlKinds.cappedMask()) != 0;
    }

    /**
     * {@link #lasting}, for a fixed control ({@code fixed}) dropping the owner's added seconds when
     * {@code skipsAddedSeconds} and the carrier's percent off when {@code skipsResist}; a kind's cap holds either way.
     * Pure.
     */
    public static double lasting(double remaining, double addedSeconds, double cutPercent, double cutCap,
            double maxSeconds, boolean fixed, boolean skipsAddedSeconds, boolean skipsResist) {
        return lasting(remaining, addedSeconds, cutPercent, 0.0, cutCap, maxSeconds, fixed, skipsAddedSeconds,
                skipsResist);
    }

    /**
     * {@link #lasting(double, double, double, double, double, double)}, for a fixed control ({@code fixed}) dropping
     * the owner's added seconds when {@code skipsAddedSeconds} and the carrier's cuts (percent and seconds) when
     * {@code skipsResist}; a kind's cap holds either way. Pure.
     */
    public static double lasting(double remaining, double addedSeconds, double cutPercent, double cutSeconds,
            double cutCap, double maxSeconds, boolean fixed, boolean skipsAddedSeconds, boolean skipsResist) {
        boolean resisted = !(fixed && skipsResist);
        return lasting(remaining, fixed && skipsAddedSeconds ? 0.0 : addedSeconds, resisted ? cutPercent : 0.0,
                resisted ? cutSeconds : 0.0, cutCap, maxSeconds);
    }

    /** {@code seconds} through the effect at {@code index}'s rules, as {@link #lasting} reads them. */
    private static float changedLength(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> carrier, int index, @Nullable Ref<EntityStore> owner, float seconds) {
        List<EffectFamilies.DurationRule> rules = EffectFamilies.durationRules(index);
        return (float) lasting(seconds, secondsAdded(accessor, owner, rules), percentCut(accessor, carrier, rules),
                secondsCut(accessor, carrier, rules), cap(rules),
                ControlKinds.maxSeconds(EffectFamilies.controlKindMask(index)), EffectFamilies.isFixed(index),
                ControlKinds.fixedSkipsAddedSeconds(), ControlKinds.fixedSkipsResist());
    }

    /** The owner's added seconds: each rule's {@code AddedBy} stat, each stat counted once. */
    private static double secondsAdded(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nullable Ref<EntityStore> owner, @Nonnull List<EffectFamilies.DurationRule> rules) {
        if (owner == null || !owner.isValid() || rules.isEmpty()) {
            return 0.0;
        }
        EntityStatMap stats = accessor.getComponent(owner, EntityStatMap.getComponentType());
        if (stats == null) {
            return 0.0;
        }
        double sum = 0.0;
        List<Integer> counted = new ArrayList<>();
        for (EffectFamilies.DurationRule rule : rules) {
            sum += readOnce(stats, rule.addedBy(), counted);
        }
        return sum;
    }

    /** The carrier's percent off: each rule's {@code CutBy} stat, each stat counted once. */
    private static double percentCut(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull List<EffectFamilies.DurationRule> rules) {
        if (rules.isEmpty()) {
            return 0.0;
        }
        EntityStatMap stats = accessor.getComponent(ref, EntityStatMap.getComponentType());
        if (stats == null) {
            return 0.0;
        }
        double sum = 0.0;
        List<Integer> counted = new ArrayList<>();
        for (EffectFamilies.DurationRule rule : rules) {
            sum += readOnce(stats, rule.cutBy(), counted);
        }
        return sum;
    }

    /** The carrier's seconds off: each rule's {@code CutSecondsBy} stat, each stat counted once. */
    private static double secondsCut(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull List<EffectFamilies.DurationRule> rules) {
        if (rules.isEmpty()) {
            return 0.0;
        }
        EntityStatMap stats = accessor.getComponent(ref, EntityStatMap.getComponentType());
        if (stats == null) {
            return 0.0;
        }
        double sum = 0.0;
        List<Integer> counted = new ArrayList<>();
        for (EffectFamilies.DurationRule rule : rules) {
            sum += readOnce(stats, rule.cutSecondsBy(), counted);
        }
        return sum;
    }

    /** The lowest cap among the rules that cut, in percent or in seconds (the strictest family wins). */
    private static double cap(@Nonnull List<EffectFamilies.DurationRule> rules) {
        double cap = 99.0;
        for (EffectFamilies.DurationRule rule : rules) {
            if (rule.cuts()) {
                cap = Math.min(cap, rule.cutCap());
            }
        }
        return cap;
    }

    /**
     * The seconds {@code owner}'s {@code statId} adds to an effect or a heal over time they give, read as a family's
     * {@code AddedBy} is: the stat's maximum, held at the cap its file's {@code ZigCeiling} tag names when it writes
     * one (zc-entity's {@code CeilingTags}), never below 0. For a consumer's own timed thing on a clock of its own
     * ({@link HealLength}); 0 for no owner, no such stat, or a throw. World thread; never throws.
     */
    public static double addedSeconds(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nullable Ref<EntityStore> owner, @Nullable String statId) {
        try {
            if (owner == null || !owner.isValid() || statId == null) {
                return 0.0;
            }
            EntityStatMap stats = accessor.getComponent(owner, EntityStatMap.getComponentType());
            return stats == null ? 0.0 : Math.max(0.0, readOnce(stats, statId, new ArrayList<>()));
        } catch (Throwable t) {
            warnOnce("reading an added length", t);
            return 0.0;
        }
    }

    /**
     * {@code statId}'s maximum (a family file's stat, so a retired id reads its one successor,
     * {@code StatIndexCache.resolveCurrent}), held at the cap its file's {@code ZigCeiling} tag names when it writes
     * one, 0 for none, or for a stat already in {@code counted}, which it joins: a rule naming a renamed id and one
     * naming its successor count it once.
     */
    private static double readOnce(@Nonnull EntityStatMap stats, @Nullable String statId,
            @Nonnull List<Integer> counted) {
        int index = statId == null ? StatIndexCache.UNRESOLVED : StatIndexCache.resolveCurrent(statId);
        if (index == StatIndexCache.UNRESOLVED || counted.contains(index)) {
            return 0.0;
        }
        counted.add(index);
        EntityStatValue value = stats.get(index);
        double max = value == null ? 0.0 : value.getMax();
        if (!Double.isFinite(max)) {
            return 0.0;
        }
        Double cap = CeilingTags.writtenCeiling(StatIndexCache.currentId(statId));
        return cap == null ? max : Math.min(max, cap);
    }

    /**
     * How a stat an effect family's {@code CutBy} names is held, for a page ({@link StatHolds}): never below nothing,
     * and at the most the highest {@code CutCap} of the families naming it (a lower one holds it lower on its own
     * effects), under the stat file's own ceiling. Null for any other stat.
     */
    @Nullable
    static StatHolds.Hold cutHoldOf(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nonnull EntityStatMap stats, @Nonnull String statId) {
        double cap = Double.NEGATIVE_INFINITY;
        for (EffectFamilyAsset family : EffectFamilyConfig.getInstance().all().values()) {
            EffectFamilyAsset.Duration rule = family.duration();
            if (rule != null && rule.cutBy() != null && StatIndexCache.currentId(rule.cutBy()).equalsIgnoreCase(statId)) {
                cap = Math.max(cap, rule.cutCap());
            }
        }
        if (cap == Double.NEGATIVE_INFINITY) {
            return null;
        }
        Double written = CeilingTags.writtenCeiling(statId);
        return StatHolds.Hold.of(TypedDamageBonuses.readMax(stats, statId), true)
                .within(0.0, written == null ? cap : Math.min(cap, written));
    }

    private static void warnOnce(@Nonnull String what, @Nonnull Throwable t) {
        if (!failureWarned) {
            failureWarned = true;
            SafeLog.warn("[duration] " + what + " failed (named once): " + t);
        }
    }
}
