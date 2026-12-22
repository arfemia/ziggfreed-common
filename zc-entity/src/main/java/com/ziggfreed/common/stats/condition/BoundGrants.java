package com.ziggfreed.common.stats.condition;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.Modifier;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.StaticModifier;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.health.HealthUtil;
import com.ziggfreed.common.stats.StatIndexCache;
import com.ziggfreed.common.stats.damage.TypedDamageBonuses;
import com.ziggfreed.common.util.SafeLog;

/**
 * Bound grants (R933, R934): stat modifiers that count only while their conditions hold on their holder, a talent or
 * a gear set tier bound {@code While} its weapon is in hand. A writer hands an entity's bound modifiers here per owner
 * ({@link #set}: the stat grant writer for a track's picks, the gear set engine for a tier, zc-track's counters for a
 * {@code PerStack} row); the conditional holder pass ({@code ConditionalStatSystems.HolderPass}: a player every tick,
 * so a weapon swap counts on the next swing; a creature on its {@code StatCarriers} cadence) reads each one's
 * conditions and puts its modifier on the stat under {@value #MODIFIER_PREFIX}{@code <owner>:<id>}, or takes it off,
 * only on a change, so every reader of the stat (a hit's crit step, a page) sees it as one more modifier. The
 * conditions are the engine's own entity conditions ({@code Condition.CODEC}), the one vocabulary a conditional stat's
 * {@code Holder} and an effect's {@code ApplyConditions} read, so a mod's own condition kind binds a grant too.
 *
 * <p><b>The hit term</b> (R945). A modifier whose conditions name a {@link HitAwareCondition} may also count on one
 * hit its holder dealt while it is off: when every one of its conditions holds on that hit (a hit-aware one asked on
 * the hit, every other as the pass reads it), the hit's reader adds its amount ({@link #hitPoints}): the per-type
 * damage bonus (a route term of {@code TypedDamageBonuses}), the crit, weak-spot and lifesteal steps, the conditional
 * stats' hit payouts and zc-track's procs. A modifier that is on is already on the stat and is never paid again; a
 * list with no hit-aware condition cannot flip on a hit and is never asked. Only an additive modifier on the stat's
 * maximum is paid on a hit (a talent's and a counter's grants are): a multiplying one counts only while it is on.
 *
 * <p>The key sits under the track grants' owner behind an {@code @}, like the conditional fold's, so the stat grant
 * writer leaves it alone and the 1.7.x rollback sweep of {@code zigtrack:} keys clears it (R755). The modifiers are
 * saved with the entity like any other, so an entity's first pass sweeps every one it finds that is not wanted now.
 * In memory only, keyed by the entity's reference: a holder that leaves its store is forgotten, and its next rebuild
 * (a player's ready settle, the gear set recompute) hands its modifiers over again. World thread.
 *
 * <p><b>The off reading</b> ({@link #offPoints}). A roll made away from the act a modifier binds to (a reward rolled
 * when a player collects it, a payout gathered from a station nobody worked) may count a modifier that is off as if
 * the conditions a consumer names held: a consumer's reader adds the amount of each off modifier whose list names a
 * condition its predicate accepts and whose every other condition holds as the pass reads it. Its hold is taken as
 * met, as those conditions are: the hold measures a stand the roll is away from. As on a hit, an on
 * modifier is already on the stat and is never counted again, and only an additive amount on the maximum counts. Its
 * twin {@link #onPoints} sums the on modifiers whose list names a condition a predicate accepts, so a reader can take
 * another owner's share back out of the stat's value.
 *
 * <p><b>The hold</b> ({@link Bound#holdSeconds}, a Stat grant's and a gear set tier's {@code HoldSeconds}). A modifier
 * with a hold goes on only once its conditions have held without a break that long ({@link Entry#since}, the pass's
 * own clock, read through {@code ConditionalStats.heldLongEnough}, the conditional files' one rule), and a hit pays an
 * off one only once it has (a "while still" talent's weapon share). The hold is measured over the list's conditions on
 * the holder's own state, the ones that are not hit-aware, so a weapon swap never restarts a stand; a list of hit-aware
 * conditions alone measures it over the whole list as the pass reads it.
 *
 * <p><b>The act term</b> ({@link #actPoints}). A modifier whose conditions name an {@link ActCondition} counts only at
 * the act it names (a heal given, a gain on one track, a block broken or placed), never as its holder stands: its
 * act condition never holds on the pass, so it is never on, and the reader of its stat at that act (zc-core's healing
 * applier through the installed healing term, zc-track's gain factor, zc-world's gather steps) adds its amount when
 * every one of its conditions holds there ({@link ActConditions#holdsOnAct}: the act condition asked of the act, every
 * other as the pass reads it). {@code ZigOnHit} is the act condition of a hit, read through the hit term above. As on a
 * hit, only an additive amount on the maximum counts, held long enough. The modifiers whose act condition names one
 * {@link ActShare} pay together at most its {@code Max} on one act or hit, the smallest written winning; every other
 * amount adds whole. An act-scoped modifier with no hold costs the holder pass nothing: it is passed over.
 *
 * <p><b>Cost.</b> A hit by an entity with no hit-aware bound modifier costs each reader one map read; otherwise each
 * reader walks that entity's hit-aware modifiers (a handful) and asks the conditions only of an off one on its stat.
 * An act read the same: one map read for an entity with no act-scoped modifier, else a walk of its act-scoped ones,
 * an int compare each, the conditions asked only of one on the read stat.
 * The pass reads each distinct condition list once (a pick's grants share theirs), {@code ZigHolding} answers from its
 * per-item memo, a {@code ZigFoesNear} or {@code ZigPlayersNear} answers from a per-entity memo read again every
 * {@code ConditionalStats.EVALUATE_EVERY_NANOS} (the conditional pass's own cadence, so a crowd talent walks who is
 * near no more often than its conditional stat did), the hit term reading the same memo, and the stat map is written
 * only when a condition flips. A condition that throws counts as not holding.
 */
public final class BoundGrants {

    /** The prefix of every modifier key this writes. */
    public static final String MODIFIER_PREFIX = "zigtrack:@bound:";

    /** The route term's owner name in the per-type damage step. */
    static final String ROUTE_TERM_OWNER = "ziggfreedcommon:bound";

    /** Whether a condition that threw has been logged: the pass runs every tick, so it logs once a process. */
    private static final AtomicBoolean CONDITION_FAILED_LOGGED = new AtomicBoolean();

    /**
     * One bound modifier: {@code id} is unique among its owner's and stays the same across rebuilds, {@code statId}
     * the stat it lands on, {@code modifier} what it adds while every one of {@code conditions} holds and has held
     * {@code holdSeconds} (0 or more; not finite reads 0).
     */
    public record Bound(@Nonnull String id, @Nonnull String statId, @Nonnull StaticModifier modifier,
            @Nonnull Condition[] conditions, double holdSeconds) {

        public Bound {
            holdSeconds = Double.isFinite(holdSeconds) ? Math.max(0.0, holdSeconds) : 0.0;
        }

        /** One that counts the moment its conditions hold. */
        public Bound(@Nonnull String id, @Nonnull String statId, @Nonnull StaticModifier modifier,
                @Nonnull Condition[] conditions) {
            this(id, statId, modifier, conditions, 0.0);
        }

        /** A flat amount added to the stat's maximum while {@code conditions} hold (a talent's grant). */
        @Nonnull
        public static Bound additive(@Nonnull String id, @Nonnull String statId, double amount,
                @Nonnull Condition[] conditions) {
            return additive(id, statId, amount, conditions, 0.0);
        }

        /** {@link #additive(String, String, double, Condition[])} once the conditions have held {@code holdSeconds}. */
        @Nonnull
        public static Bound additive(@Nonnull String id, @Nonnull String statId, double amount,
                @Nonnull Condition[] conditions, double holdSeconds) {
            return new Bound(id, statId, new StaticModifier(Modifier.ModifierTarget.MAX,
                    StaticModifier.CalculationType.ADDITIVE, (float) amount), conditions, holdSeconds);
        }
    }

    /** What the pass read of one condition list: its holder-state conditions, and the whole list. */
    private record ListRead(boolean rest, boolean all) {
        static final ListRead NEITHER = new ListRead(false, false);
    }

    /** One entity's last answer for one spatial condition and when it is read again ({@link #isSpatial}). */
    private static final class SpatialMemo {
        boolean read;
        boolean holds;
        long nextNanos;
    }

    /** What one bound modifier resolved to on a stat map, and whether it is on now. */
    static final class Entry {
        final String key;
        final int stat;
        final String statId;
        final StaticModifier modifier;
        final Condition[] conditions;
        /** Whether a condition of its list can answer a hit ({@link HitAwareCondition}). */
        final boolean hitAware;
        /** Whether its list names an act condition, so it counts only at that act and is never on ({@link ActCondition}). */
        final boolean actAware;
        /** The share its act condition names, or null: its amount is held with the share's others to one Max. */
        @Nullable
        final ActShare share;
        /** How long its conditions must have held before it counts, in seconds (0: at once). */
        final double holdSeconds;
        boolean on;
        /** When its holder-state conditions began to hold without a break (the pass's clock), or -1 while they do not. */
        long since = -1L;

        Entry(@Nonnull String key, int stat, @Nonnull String statId, @Nonnull StaticModifier modifier,
                @Nonnull Condition[] conditions) {
            this(key, stat, statId, modifier, conditions, 0.0);
        }

        Entry(@Nonnull String key, int stat, @Nonnull String statId, @Nonnull StaticModifier modifier,
                @Nonnull Condition[] conditions, double holdSeconds) {
            this.key = key;
            this.stat = stat;
            this.statId = statId;
            this.modifier = modifier;
            this.conditions = conditions;
            this.hitAware = HitAwareCondition.anyIn(conditions);
            this.actAware = ActConditions.isActScoped(conditions);
            this.share = ActConditions.shareOf(conditions);
            this.holdSeconds = Double.isFinite(holdSeconds) ? Math.max(0.0, holdSeconds) : 0.0;
        }

        boolean sameAs(@Nonnull Entry other) {
            return stat == other.stat && modifier.getTarget() == other.modifier.getTarget()
                    && modifier.getCalculationType() == other.modifier.getCalculationType()
                    && Float.compare(modifier.getAmount(), other.modifier.getAmount()) == 0
                    && Double.compare(holdSeconds, other.holdSeconds) == 0;
        }

        /** Have its conditions held long enough by {@code nanos} (always, with no hold)? */
        boolean heldBy(long nanos) {
            return holdSeconds <= 0.0 || ConditionalStats.heldLongEnough(since, nanos, holdSeconds);
        }

        /** Is it an additive amount on the stat's maximum, the one shape a hit adds in? */
        boolean additiveOnMax() {
            return modifier.getTarget() == Modifier.ModifierTarget.MAX
                    && modifier.getCalculationType() == StaticModifier.CalculationType.ADDITIVE;
        }

        /**
         * May a hit at {@code nanos} pay it: off (an on one is already on the stat), hit-aware, additive on the maximum,
         * and held long enough?
         */
        boolean paysOnHit(long nanos) {
            return !on && hitAware && additiveOnMax() && heldBy(nanos);
        }

        /** May an act at {@code nanos} pay it: off, act-scoped, additive on the maximum, and held long enough? */
        boolean paysOnAct(long nanos) {
            return !on && actAware && additiveOnMax() && heldBy(nanos);
        }
    }

    /**
     * What a reader adds up on one hit or act: the amounts outside any share, and each share's sum with the smallest
     * {@code Max} its modifiers wrote ({@link ActShare}).
     */
    static final class Tally {
        private double free;
        @Nullable
        private Map<String, double[]> shares;

        void add(@Nonnull Entry entry, double amount) {
            String key = entry.share == null ? null : entry.share.key();
            if (key == null) {
                free += amount;
                return;
            }
            if (shares == null) {
                shares = new HashMap<>(4);
            }
            double[] share = shares.computeIfAbsent(key, k -> new double[] {0.0, Double.POSITIVE_INFINITY});
            share[0] += amount;
            share[1] = Math.min(share[1], entry.share.max());
        }

        double total() {
            double total = free;
            if (shares != null) {
                for (double[] share : shares.values()) {
                    total += Math.min(share[0], share[1]);
                }
            }
            return total;
        }
    }

    /** Does a condition list hold on the act being read? */
    @FunctionalInterface
    interface ActHolds {
        boolean holds(@Nonnull Condition[] conditions);
    }

    /** Which stats a hit's reader adds up: the stat at {@code stat}, id {@code statId}. */
    @FunctionalInterface
    interface HitLine {
        boolean counts(int stat, @Nonnull String statId);
    }

    /** Does a condition list hold on the hit being read? */
    @FunctionalInterface
    interface HitHolds {
        boolean holds(@Nonnull Condition[] conditions);
    }

    /** Each entity's bound modifiers by owner, then by modifier key. */
    private static final Map<Ref<EntityStore>, Map<String, Map<String, Entry>>> BY_REF = new ConcurrentHashMap<>();

    /** Each entity's hit-aware bound modifiers, every owner's, the ones a hit's reader walks; absent for none. */
    private static final Map<Ref<EntityStore>, List<Entry>> HIT_AWARE = new ConcurrentHashMap<>();

    /** Each entity's act-scoped bound modifiers, every owner's, the ones an act's reader walks; absent for none. */
    private static final Map<Ref<EntityStore>, List<Entry>> ACT_AWARE = new ConcurrentHashMap<>();

    /** Entities whose saved bound modifiers were swept this session. */
    private static final Map<Ref<EntityStore>, Boolean> SWEPT = new ConcurrentHashMap<>();

    /** Each entity's spatial condition answers ({@link #isSpatial}), by condition; read on its world thread only. */
    private static final Map<Ref<EntityStore>, Map<Condition, SpatialMemo>> SPATIAL = new ConcurrentHashMap<>();

    private BoundGrants() {
    }

    /** Whether {@code key} is one this writes. */
    public static boolean writesKey(@Nullable String key) {
        return key != null && key.startsWith(MODIFIER_PREFIX);
    }

    /**
     * Make {@code owner}'s bound modifiers on the entity at {@code ref} exactly {@code bound}, replacing what it handed
     * over before: one no longer listed is taken off at once; one whose amount or shape changed under the same
     * conditions (a counter's stacks, a talent's rank) is written over at once while it is on, else taken off; a new
     * one waits for the next pass to read its conditions. A blank or unknown stat, or a zero or non-finite amount, is
     * passed over; a retired stat id lands on each of its successors ({@code StatIndexCache.landingsOf}). World thread.
     */
    public static void set(@Nullable EntityStatMap stats, @Nonnull Ref<EntityStore> ref, @Nonnull String owner,
            @Nonnull List<Bound> bound) {
        Map<String, Map<String, Entry>> owners = BY_REF.get(ref);
        if (bound.isEmpty() && (owners == null || !owners.containsKey(owner))) {
            return;
        }
        if (owners == null) {
            owners = BY_REF.computeIfAbsent(ref, r -> new ConcurrentHashMap<>());
        }
        Map<String, Entry> before = owners.getOrDefault(owner, Map.of());
        Map<String, Entry> now = new HashMap<>();
        for (Bound one : bound) {
            float amount = one.modifier().getAmount();
            if (one.statId().isBlank() || !Float.isFinite(amount) || amount == 0.0f) {
                continue;
            }
            // A retired id lands on each successor at its alias's scale, each under a key of its own.
            for (StatIndexCache.Landing landing : StatIndexCache.landingsOf(one.statId())) {
                String key = MODIFIER_PREFIX + owner + ":" + one.id()
                        + (landing.statId().equals(one.statId()) ? "" : ":" + landing.statId());
                Entry entry = new Entry(key, landing.index(), landing.statId(), landing.scaled(one.modifier()),
                        one.conditions(), one.holdSeconds());
                Entry old = before.get(key);
                if (old != null && old.conditions == entry.conditions) {
                    // Under the same conditions how long they have held carries over (a rank taken mid-stand).
                    entry.since = old.since;
                }
                if (old != null && old.sameAs(entry)) {
                    // A modifier that stayed the same keeps its state, and how long its conditions have held.
                    entry.on = old.on;
                    entry.since = old.since;
                } else if (old != null && old.on && stats != null) {
                    if (old.conditions == entry.conditions) {
                        // Same conditions, which held at the last pass: written over now, so the stat never drops a
                        // tick.
                        if (old.stat != entry.stat) {
                            stats.removeModifier(old.stat, old.key);
                        }
                        stats.putModifier(entry.stat, entry.key, entry.modifier);
                        entry.on = true;
                    } else {
                        // Other conditions: taken off, and the next pass reads them.
                        stats.removeModifier(old.stat, old.key);
                    }
                }
                now.put(key, entry);
            }
        }
        for (Entry old : before.values()) {
            if (!now.containsKey(old.key) && old.on && stats != null) {
                stats.removeModifier(old.stat, old.key);
            }
        }
        if (now.isEmpty()) {
            owners.remove(owner);
            if (owners.isEmpty()) {
                BY_REF.remove(ref);
            }
        } else {
            owners.put(owner, now);
        }
        indexHitAware(ref, BY_REF.get(ref));
    }

    /** Keep {@link #HIT_AWARE} and {@link #ACT_AWARE} in step with the entity's modifiers. */
    private static void indexHitAware(@Nonnull Ref<EntityStore> ref,
            @Nullable Map<String, Map<String, Entry>> owners) {
        List<Entry> hitAware = new ArrayList<>();
        List<Entry> actAware = new ArrayList<>();
        if (owners != null) {
            for (Map<String, Entry> entries : owners.values()) {
                for (Entry entry : entries.values()) {
                    if (entry.hitAware) {
                        hitAware.add(entry);
                    }
                    if (entry.actAware) {
                        actAware.add(entry);
                    }
                }
            }
        }
        if (hitAware.isEmpty()) {
            HIT_AWARE.remove(ref);
        } else {
            HIT_AWARE.put(ref, List.copyOf(hitAware));
        }
        if (actAware.isEmpty()) {
            ACT_AWARE.remove(ref);
        } else {
            ACT_AWARE.put(ref, List.copyOf(actAware));
        }
    }

    /** Whether the entity at {@code ref} holds any bound modifier. */
    public static boolean has(@Nullable Ref<EntityStore> ref) {
        return ref != null && BY_REF.containsKey(ref);
    }

    /**
     * Whether the entity at {@code ref} holds a bound modifier a hit may pay ({@link #hitPoints}): one whose conditions
     * name a {@link HitAwareCondition}. One map read: what a per-hit step's fast path asks before skipping an attacker
     * whose stats all read 0.
     */
    public static boolean hasHitTerms(@Nullable Ref<EntityStore> ref) {
        return ref != null && HIT_AWARE.containsKey(ref);
    }

    /**
     * Whether the entity at {@code ref} holds a bound modifier an act may pay ({@link #actPoints}): one whose
     * conditions name an {@link ActCondition}. One map read: what an act's reader asks before it builds the act.
     */
    public static boolean hasActTerms(@Nullable Ref<EntityStore> ref) {
        return ref != null && ACT_AWARE.containsKey(ref);
    }

    /**
     * What the bound modifiers of the entity at {@code ref} scoped to an act add to the stat at {@code stat} on
     * {@code act}, an act it does: the sum of each additive amount on the stat's maximum that is off (an act-scoped
     * one always is), held long enough, whose conditions all hold there (each {@link ActCondition} asked of the act,
     * every other as the pass reads it, {@link ActConditions#holdsOnAct}), a share's amounts held to its {@code Max}.
     * 0 for an entity with none, for {@link StatIndexCache#UNRESOLVED}, or when anything throws. The act's own thread
     * (the world thread for a heal, a gain or a block).
     */
    public static double actPoints(@Nullable ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> ref,
            int stat, @Nonnull Act act) {
        return actPoints(accessor, ref, stat, act, null);
    }

    /**
     * {@link #actPoints(ComponentAccessor, Ref, int, Act)} that also adds each modifier it summed to {@code summed}, for
     * a page saying who gave them: one walk, so the list is the sum's own. Their amounts are as written: those naming one
     * {@link ActShare} may add up to more than the share let them pay. Nothing is added when it answers 0 for a failure;
     * null for a reader that wants the sum alone.
     */
    public static double actPoints(@Nullable ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> ref,
            int stat, @Nonnull Act act, @Nullable List<Held> summed) {
        List<Entry> entries = ref == null ? null : ACT_AWARE.get(ref);
        if (entries == null || stat == StatIndexCache.UNRESOLVED || !anyOn(entries, stat)) {
            return 0.0;
        }
        try {
            long nanos = System.nanoTime();
            Instant now = accessor == null ? Instant.now() : ConditionalStats.now(accessor);
            List<Entry> paid = summed == null ? null : new ArrayList<>();
            double points = actSum(entries, stat, conditions -> ActConditions.holdsOnAct(accessor, ref, conditions, act,
                    now, condition -> accessor != null && holdsNow(accessor, ref, condition, now, nanos)), nanos, paid);
            if (paid != null) {
                for (Entry entry : paid) {
                    summed.add(heldOf(entry));
                }
            }
            return points;
        } catch (Throwable t) {
            return 0.0;
        }
    }

    /** {@link #actPoints(ComponentAccessor, Ref, int, Act)} for a stat id; 0 for one not loaded. */
    public static double actPoints(@Nullable ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> ref,
            @Nonnull String statId, @Nonnull Act act) {
        if (ref == null || !ACT_AWARE.containsKey(ref)) {
            return 0.0;
        }
        return actPoints(accessor, ref, StatIndexCache.resolveCurrent(statId), act);
    }

    /**
     * Does one of {@code entries} sit on the stat at {@code stat}? The act term's first read, int compares alone, so
     * a stat no act-scoped grant raises costs no clock, no condition and no allocation.
     */
    private static boolean anyOn(@Nonnull List<Entry> entries, int stat) {
        for (Entry entry : entries) {
            if (entry.stat == stat) {
                return true;
            }
        }
        return false;
    }

    /**
     * The act term over {@code entries}: each one an act may pay ({@link Entry#paysOnAct}) on the stat at
     * {@code stat}, its conditions asked last through {@code holds}, a share's amounts held to its {@code Max}. Pure over
     * the entries and the read.
     */
    static double actSum(@Nonnull List<Entry> entries, int stat, @Nonnull ActHolds holds, long nanos) {
        return actSum(entries, stat, holds, nanos, null);
    }

    /** {@link #actSum(List, int, ActHolds, long)}, each modifier it sums added to {@code summed} unless that is null. */
    static double actSum(@Nonnull List<Entry> entries, int stat, @Nonnull ActHolds holds, long nanos,
            @Nullable List<Entry> summed) {
        Tally tally = new Tally();
        for (Entry entry : entries) {
            if (entry.stat != stat || !entry.paysOnAct(nanos) || !holds.holds(entry.conditions)) {
                continue;
            }
            float amount = entry.modifier.getAmount();
            if (Float.isFinite(amount)) {
                tally.add(entry, amount);
                if (summed != null) {
                    summed.add(entry);
                }
            }
        }
        return tally.total();
    }

    /**
     * The healing term's bound half: what the healer's grants of {@code HealingPower} scoped to a heal
     * ({@link ZigOnHealCondition}) add on this heal of {@code target} ({@link HealAct}), whole percent points beside
     * the stat. 0 for no healer or one with no act-scoped modifier. Never throws.
     */
    public static double healPoints(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nullable Ref<EntityStore> healer, @Nonnull Ref<EntityStore> target) {
        if (healer == null || !ACT_AWARE.containsKey(healer)) {
            return 0.0;
        }
        return actPoints(accessor, healer, HealthUtil.HEALING_POWER_STAT,
                new HealAct(target, Nearby.same(healer, target)));
    }

    /**
     * What the bound modifiers of {@code attacker} that are off add to the stat at {@code stat} on this hit: the sum of
     * each additive amount on the stat's maximum whose conditions all hold on {@code damage}, a hit the attacker dealt
     * (a hit-aware one asked on the hit, every other as the pass reads it), at least one of them hit-aware. An on
     * modifier is already on the stat, so it is never in it. 0 for an attacker with none, or for
     * {@link StatIndexCache#UNRESOLVED}. World thread; never throws.
     */
    public static double hitPoints(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> attacker, int stat, @Nonnull Damage damage) {
        List<Entry> entries = HIT_AWARE.get(attacker);
        if (entries == null || stat == StatIndexCache.UNRESOLVED) {
            return 0.0;
        }
        try {
            long nanos = System.nanoTime();
            return hitSum(entries, (index, statId) -> index == stat, holdsOn(accessor, attacker, damage, nanos),
                    nanos);
        } catch (Throwable t) {
            return 0.0;
        }
    }

    /** {@link #hitPoints(ComponentAccessor, Ref, int, Damage)} for a stat id; 0 for one not loaded. */
    public static double hitPoints(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> attacker, @Nonnull String statId, @Nonnull Damage damage) {
        if (!HIT_AWARE.containsKey(attacker)) {
            return 0.0;
        }
        return hitPoints(accessor, attacker, StatIndexCache.resolveCurrent(statId), damage);
    }

    /**
     * The per-type damage step's route term ({@code TypedDamageBonuses.registerRouteTerm}): the summed percent of the
     * off bound modifiers of {@code attacker} whose stat's own damage line counts on this hit
     * ({@code TypedDamageBonuses.countsOn}: the hit's {@code DamageBonus_<Type>}, the every-type {@code DamageBonus}, a
     * consumer's registered source) and whose conditions all hold on it. Held with the route lines under the attacker's
     * {@code DamageBonusMax}. Never throws.
     */
    static double damagePoints(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> attacker,
            @Nullable Ref<EntityStore> target, @Nonnull Damage damage, @Nullable String causeId) {
        List<Entry> entries = HIT_AWARE.get(attacker);
        if (entries == null) {
            return 0.0;
        }
        try {
            long nanos = System.nanoTime();
            // The step is handed the target: noted again, so a target read on this hit agrees with it.
            HitReads.noteTarget(damage, target);
            return hitSum(entries,
                    (index, statId) -> TypedDamageBonuses.countsOn(accessor, attacker, damage, causeId, statId),
                    holdsOn(accessor, attacker, damage, nanos), nanos);
        } catch (Throwable t) {
            return 0.0;
        }
    }

    /**
     * May a hit pay the entity at {@code ref} a bound modifier on {@code statId}: a hit-aware additive one on the stat's
     * maximum? What the conditional holder pass asks before it drops a stat reading 0.
     */
    static boolean mayPayOnHit(@Nullable Ref<EntityStore> ref, @Nonnull String statId) {
        List<Entry> entries = ref == null ? null : HIT_AWARE.get(ref);
        if (entries == null) {
            return false;
        }
        int stat = StatIndexCache.resolveCurrent(statId);
        for (Entry entry : entries) {
            if (entry.stat == stat && entry.additiveOnMax()) {
                return true;
            }
        }
        return false;
    }

    /**
     * The hit read every hit term asks of a condition list: a hit-aware condition asked on the hit, a spatial one from
     * the entity's memo ({@link #isSpatial}), every other as the pass reads it ({@link HitAwareCondition#allHold}'s
     * rule). True for none; one that throws does not hold.
     */
    @Nonnull
    private static HitHolds holdsOn(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> attacker, @Nonnull Damage damage, long nanos) {
        Instant now = ConditionalStats.now(accessor);
        return conditions -> {
            if (conditions == null) {
                return true;
            }
            for (Condition condition : conditions) {
                if (condition == null) {
                    continue;
                }
                boolean holds;
                if (condition instanceof HitAwareCondition onHit) {
                    try {
                        holds = onHit.evalOnHit(accessor, attacker, damage, now);
                    } catch (Throwable t) {
                        holds = false;
                    }
                } else {
                    holds = holdsNow(accessor, attacker, condition, now, nanos);
                }
                if (!holds) {
                    return false;
                }
            }
            return true;
        };
    }

    /**
     * The hit term over {@code entries}: each one a hit may pay ({@link Entry#paysOnHit}: off, hit-aware, additive on
     * the maximum, held long enough) whose stat {@code line} counts, its conditions asked last through {@code holds}.
     * Pure over the entries and the two reads.
     */
    static double hitSum(@Nonnull List<Entry> entries, @Nonnull HitLine line, @Nonnull HitHolds holds) {
        return hitSum(entries, line, holds, System.nanoTime());
    }

    /** {@link #hitSum(List, HitLine, HitHolds)} on a hit at {@code nanos}, the pass's clock. */
    static double hitSum(@Nonnull List<Entry> entries, @Nonnull HitLine line, @Nonnull HitHolds holds, long nanos) {
        Tally tally = new Tally();
        for (Entry entry : entries) {
            if (!entry.paysOnHit(nanos) || !line.counts(entry.stat, entry.statId) || !holds.holds(entry.conditions)) {
                continue;
            }
            float amount = entry.modifier.getAmount();
            if (Float.isFinite(amount)) {
                tally.add(entry, amount);
            }
        }
        return tally.total();
    }

    /**
     * What the bound modifiers of the entity at {@code ref} that are OFF add to the stat at {@code stat} when each
     * condition {@code standsIn} accepts is taken as holding: the sum of each additive amount on the stat's maximum
     * whose condition list names at least one condition {@code standsIn} accepts and whose every other condition holds
     * as the holder pass reads it. What a reader of the stat away from the act a modifier binds to adds to the stat's
     * own value (a consumer counting a skill's bound shares whatever is in hand when a reward it rolls is collected).
     * An on modifier is already on the stat, so it is never in it. 0 for an entity with none, for
     * {@link StatIndexCache#UNRESOLVED}, or when anything throws. World thread; a walk of the entity's bound modifiers,
     * asking the other conditions only of one {@code standsIn} names.
     */
    public static double offPoints(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            int stat, @Nonnull Predicate<Condition> standsIn) {
        Map<String, Map<String, Entry>> owners = BY_REF.get(ref);
        if (owners == null || stat == StatIndexCache.UNRESOLVED) {
            return 0.0;
        }
        try {
            List<Entry> entries = new ArrayList<>();
            for (Map<String, Entry> byKey : owners.values()) {
                entries.addAll(byKey.values());
            }
            Instant now = ConditionalStats.now(accessor);
            return offSum(entries, stat, standsIn, condition -> {
                try {
                    return condition.eval(accessor, ref, now);
                } catch (Throwable t) {
                    return false;
                }
            });
        } catch (Throwable t) {
            return 0.0;
        }
    }

    /**
     * The on twin of {@link #offPoints}: what the bound modifiers of the entity at {@code ref} that are ON add to the
     * stat at {@code stat} (already in its value), each additive amount on the stat's maximum whose condition list
     * names a condition {@code names} accepts. A consumer reading a stat as one owner's grants give it takes these
     * away for another owner's (a skill reading the shared stat without another skill's tool share in it). An off
     * modifier is never in it, so a modifier is counted by at most one of the two. 0 for an entity with none, for
     * {@link StatIndexCache#UNRESOLVED}, or when anything throws. World thread; no condition is asked.
     */
    public static double onPoints(@Nonnull Ref<EntityStore> ref, int stat, @Nonnull Predicate<Condition> names) {
        Map<String, Map<String, Entry>> owners = BY_REF.get(ref);
        if (owners == null || stat == StatIndexCache.UNRESOLVED) {
            return 0.0;
        }
        try {
            List<Entry> entries = new ArrayList<>();
            for (Map<String, Entry> byKey : owners.values()) {
                entries.addAll(byKey.values());
            }
            return onSum(entries, stat, names);
        } catch (Throwable t) {
            return 0.0;
        }
    }

    /** {@link #onPoints(Ref, int, Predicate)} for a stat id; 0 for one not loaded. */
    public static double onPoints(@Nonnull Ref<EntityStore> ref, @Nonnull String statId,
            @Nonnull Predicate<Condition> names) {
        if (!BY_REF.containsKey(ref)) {
            return 0.0;
        }
        return onPoints(ref, StatIndexCache.resolveCurrent(statId), names);
    }

    /**
     * The on reading over {@code entries}: each one that is on and an additive amount on the maximum of the stat at
     * {@code stat}, whose list names a condition {@code names} accepts. Pure over the entries and the predicate.
     */
    static double onSum(@Nonnull Collection<Entry> entries, int stat, @Nonnull Predicate<Condition> names) {
        double sum = 0.0;
        for (Entry entry : entries) {
            if (!entry.on || entry.stat != stat || !entry.additiveOnMax() || !namesAny(entry.conditions, names)) {
                continue;
            }
            float amount = entry.modifier.getAmount();
            if (Float.isFinite(amount)) {
                sum += amount;
            }
        }
        return sum;
    }

    /** Does {@code conditions} name one {@code names} accepts? */
    private static boolean namesAny(@Nullable Condition[] conditions, @Nonnull Predicate<Condition> names) {
        if (conditions != null) {
            for (Condition condition : conditions) {
                if (condition != null && names.test(condition)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** {@link #offPoints(ComponentAccessor, Ref, int, Predicate)} for a stat id; 0 for one not loaded. */
    public static double offPoints(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull String statId, @Nonnull Predicate<Condition> standsIn) {
        if (!BY_REF.containsKey(ref)) {
            return 0.0;
        }
        return offPoints(accessor, ref, StatIndexCache.resolveCurrent(statId), standsIn);
    }

    /**
     * The off reading over {@code entries}: each one that is off and an additive amount on the maximum of the stat at
     * {@code stat}, whose list names a condition {@code standsIn} accepts, and whose every other condition
     * {@code holds}, asked last and only of such a modifier. Pure over the entries and the two reads.
     */
    static double offSum(@Nonnull Collection<Entry> entries, int stat, @Nonnull Predicate<Condition> standsIn,
            @Nonnull Predicate<Condition> holds) {
        double sum = 0.0;
        for (Entry entry : entries) {
            if (entry.on || entry.stat != stat || !entry.additiveOnMax()
                    || !standsInFor(entry.conditions, standsIn, holds)) {
                continue;
            }
            float amount = entry.modifier.getAmount();
            if (Float.isFinite(amount)) {
                sum += amount;
            }
        }
        return sum;
    }

    /** Does {@code conditions} name one {@code standsIn} accepts, with every other one holding? */
    private static boolean standsInFor(@Nullable Condition[] conditions, @Nonnull Predicate<Condition> standsIn,
            @Nonnull Predicate<Condition> holds) {
        if (!namesAny(conditions, standsIn)) {
            return false;
        }
        for (Condition condition : conditions) {
            if (condition != null && !standsIn.test(condition) && !holds.test(condition)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Read every bound modifier's conditions on the entity at {@code ref} and put or take it off where that changed;
     * the entity's first pass also sweeps every saved {@value #MODIFIER_PREFIX} modifier not wanted now. Never throws.
     */
    static void evaluate(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull EntityStatMap stats, @Nonnull Instant now) {
        evaluate(accessor, ref, stats, now, System.nanoTime());
    }

    /** {@link #evaluate(ComponentAccessor, Ref, EntityStatMap, Instant)} at {@code nanos}, the pass's clock. */
    static void evaluate(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull EntityStatMap stats, @Nonnull Instant now, long nanos) {
        Map<String, Map<String, Entry>> owners = BY_REF.get(ref);
        if (SWEPT.putIfAbsent(ref, Boolean.TRUE) == null) {
            sweep(stats, owners);
        }
        if (owners == null) {
            return;
        }
        // Every grant one pick or tier writes shares one condition list: read each list once a pass.
        Map<Condition[], ListRead> read = new IdentityHashMap<>();
        for (Map<String, Entry> entries : owners.values()) {
            for (Entry entry : entries.values()) {
                if (entry.actAware && entry.holdSeconds <= 0.0) {
                    // Scoped to an act: never on, and no stand to measure, so the pass has nothing to read.
                    continue;
                }
                ListRead list = read.get(entry.conditions);
                if (list == null) {
                    list = readList(accessor, ref, entry.conditions, now, nanos);
                    read.put(entry.conditions, list);
                }
                boolean holds = list.all();
                if (entry.holdSeconds > 0.0) {
                    entry.since = list.rest() ? (entry.since < 0L ? nanos : entry.since) : -1L;
                    holds = holds && entry.heldBy(nanos);
                }
                if (holds == entry.on) {
                    continue;
                }
                if (holds) {
                    stats.putModifier(entry.stat, entry.key, entry.modifier);
                } else {
                    stats.removeModifier(entry.stat, entry.key);
                }
                entry.on = holds;
            }
        }
    }

    /**
     * One list as the pass reads it: {@code rest}, whether its conditions on the holder's own state (every one that is
     * neither hit-aware nor an act condition) hold, and {@code all}, whether every one does; for a list of hit-aware
     * and act conditions alone both are the whole list's answer. Those are asked only when the rest hold.
     */
    @Nonnull
    private static ListRead readList(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            @Nullable Condition[] conditions, @Nonnull Instant now, long nanos) {
        if (conditions == null || conditions.length == 0) {
            return new ListRead(true, true);
        }
        boolean anyRest = false;
        for (Condition condition : conditions) {
            if (condition == null || answersAnAct(condition)) {
                continue;
            }
            anyRest = true;
            if (!holdsNow(accessor, ref, condition, now, nanos)) {
                return ListRead.NEITHER;
            }
        }
        boolean all = true;
        for (Condition condition : conditions) {
            if (answersAnAct(condition) && !holdsNow(accessor, ref, condition, now, nanos)) {
                all = false;
                break;
            }
        }
        return new ListRead(anyRest || all, all);
    }

    /** Does {@code condition} answer a hit or an act, rather than the holder's own state alone? */
    private static boolean answersAnAct(@Nullable Condition condition) {
        return condition instanceof HitAwareCondition || condition instanceof ActCondition;
    }

    /**
     * Does {@code condition} hold on the entity at {@code ref} as the pass reads it: a spatial one from the entity's
     * memo, read again once {@link ConditionalStats#EVALUATE_EVERY_NANOS} has passed, every other asked now. One that
     * throws does not hold (named once a process).
     */
    private static boolean holdsNow(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Condition condition, @Nonnull Instant now, long nanos) {
        try {
            if (!isSpatial(condition)) {
                return condition.eval(accessor, ref, now);
            }
            SpatialMemo memo = SPATIAL.computeIfAbsent(ref, r -> new IdentityHashMap<>())
                    .computeIfAbsent(condition, c -> new SpatialMemo());
            if (!memo.read || nanos - memo.nextNanos >= 0L) {
                memo.holds = condition.eval(accessor, ref, now);
                memo.nextNanos = nanos + ConditionalStats.EVALUATE_EVERY_NANOS;
                memo.read = true;
            }
            return memo.holds;
        } catch (Throwable t) {
            if (CONDITION_FAILED_LOGGED.compareAndSet(false, true)) {
                SafeLog.warn("[bound] a bound grant's condition threw; it counts as not holding (logged once): " + t);
            }
            return false;
        }
    }

    /**
     * Is {@code condition} one that walks who is near ({@code ZigFoesNear}, {@code ZigPlayersNear},
     * {@code ZigOutnumbered}), read from a memo at the conditional pass's cadence rather than every tick?
     */
    static boolean isSpatial(@Nullable Condition condition) {
        return condition instanceof ZigFoesNearCondition || condition instanceof ZigPlayersNearCondition
                || condition instanceof ZigOutnumberedCondition || condition instanceof ZigTamedNearCondition;
    }

    /** Take off every saved bound modifier on {@code stats}; a wanted one is written again on this same pass. */
    private static void sweep(@Nonnull EntityStatMap stats, @Nullable Map<String, Map<String, Entry>> owners) {
        for (int i = 0; i < stats.size(); i++) {
            EntityStatValue value = stats.get(i);
            Map<String, Modifier> modifiers = value == null ? null : value.getModifiers();
            if (modifiers == null || modifiers.isEmpty()) {
                continue;
            }
            for (String key : new ArrayList<>(modifiers.keySet())) {
                if (writesKey(key)) {
                    stats.removeModifier(i, key);
                }
            }
        }
        if (owners != null) {
            for (Map<String, Entry> entries : owners.values()) {
                for (Entry entry : entries.values()) {
                    entry.on = false;
                }
            }
        }
    }

    /** How a bound modifier stands on its holder ({@link #heldBy}). */
    public enum Standing {
        /** Its conditions hold: it is on the stat. */
        ON,
        /** Off until its conditions hold on the holder. */
        WAITING,
        /** Never on: it pays at an act or on a hit its conditions name. */
        ON_ACT
    }

    /**
     * One bound modifier as it stood when read, for a page: the key it is written under while it is on, the stat it
     * lands on, what it adds, what it waits for and how it stands. A plain value.
     */
    public record Held(@Nonnull String key, int stat, @Nonnull String statId, @Nonnull StaticModifier modifier,
            @Nonnull List<Condition> conditions, double holdSeconds, @Nonnull Standing standing) {
    }

    /**
     * Every bound modifier the entity at {@code ref} holds, on or off, in no order: what a page listing who gives a
     * stat reads. It asks no condition and changes nothing, and it allocates a value each, so nothing a tick or a hit
     * runs reads it. Empty for an entity with none. World thread.
     */
    @Nonnull
    public static List<Held> heldBy(@Nullable Ref<EntityStore> ref) {
        Map<String, Map<String, Entry>> owners = ref == null ? null : BY_REF.get(ref);
        if (owners == null) {
            return List.of();
        }
        List<Held> out = new ArrayList<>();
        for (Map<String, Entry> entries : owners.values()) {
            for (Entry entry : entries.values()) {
                out.add(heldOf(entry));
            }
        }
        return out;
    }

    /** {@code entry} as it stands, a plain value. */
    @Nonnull
    private static Held heldOf(@Nonnull Entry entry) {
        return new Held(entry.key, entry.stat, entry.statId, entry.modifier, named(entry.conditions),
                entry.holdSeconds, entry.on ? Standing.ON : standingOff(entry.conditions));
    }

    /**
     * How an off modifier bound to {@code conditions} stands: it waits for its holder when every condition can hold on
     * them (a weapon in hand is one, though a hit may answer it too: {@link ActWords#namesHolding}), else it pays at the
     * act or the hit one of them names.
     */
    @Nonnull
    private static Standing standingOff(@Nullable Condition[] conditions) {
        for (Condition condition : named(conditions)) {
            if (condition instanceof ActCondition
                    || (condition instanceof HitAwareCondition && !ActWords.namesHolding(condition))) {
                return Standing.ON_ACT;
            }
        }
        return Standing.WAITING;
    }

    /** {@code conditions} as a list, an absent one left out. */
    @Nonnull
    private static List<Condition> named(@Nullable Condition[] conditions) {
        List<Condition> out = new ArrayList<>();
        if (conditions != null) {
            for (Condition condition : conditions) {
                if (condition != null) {
                    out.add(condition);
                }
            }
        }
        return List.copyOf(out);
    }

    /** Forget the entity at {@code ref} (it left its store). */
    public static void forget(@Nonnull Ref<EntityStore> ref) {
        BY_REF.remove(ref);
        HIT_AWARE.remove(ref);
        ACT_AWARE.remove(ref);
        SWEPT.remove(ref);
        SPATIAL.remove(ref);
    }

    /** Forget every entity (a test). */
    public static void clear() {
        BY_REF.clear();
        HIT_AWARE.clear();
        ACT_AWARE.clear();
        SWEPT.clear();
        SPATIAL.clear();
    }
}
