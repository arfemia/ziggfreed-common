package com.ziggfreed.common.stats.damage;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.entity.effect.ActiveEntityEffect;
import com.hypixel.hytale.server.core.meta.MetaKey;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.ziggfreed.common.stats.condition.HitReads;
import com.ziggfreed.common.util.Internal;

/**
 * A hit whose amount was taken from another hit, and so has already been through the attacker's side: a share of an
 * ally's hit, a strike of part of the hit that set it off, an effect dealing a stored share of one. It is sent through
 * the engine's damage with the attacker as its source (kill credit, threat, the number's colour), so every attacker-side
 * step would run on it a second time. {@link #mark} says how much of the amount has been through already
 * ({@link Share}: the whole of it, or a part when a fixed amount was added to a share), and no attacker-side step
 * changes that part again.
 *
 * <p><b>The engine's step</b> cannot be told to skip a hit, so its part is undone from the sums it applied
 * ({@link NativeOutgoing#of}) by {@link SentOnUndoSystem}, which runs straight after it: whatever a server puts between
 * the engine's step and armor, everything after the undo reads the amount as it was sent on.
 *
 * <p><b>Every other step</b> goes through this class: {@link NativeOutgoing#addToSum} and {@code withFlat} leave the
 * marked part alone by themselves, a step that multiplies the hit does so through {@link #multiply}, and a step that
 * rolls, spends or shows something passes over a hit that is {@link #whole}. The one line that still counts on the
 * marked part is one only a damage-over-time tick can take ({@link #addTickOnly}), and only on what came from a direct
 * hit: a share of a tick ({@link Share#overTime}) took it with that tick. The target's side (armor, resistances, a
 * guard) is never touched: the hit meets its new target as any other does.
 *
 * <p>An effect's mark is held weakly by the applied instance, beside its damage multiplier: whoever sets the one sets
 * the other. Nothing is saved. Any thread; never throws.
 */
@Internal
public final class SentOnHits {

    /** How near the whole of a hit a part counts as the whole of it. */
    private static final double WHOLE = 1.0 - 1e-9;

    /** Each applied effect whose damage multiplier holds an amount already through its owner's side, and how much. */
    private static final Map<ActiveEntityEffect, Share> EFFECTS = Collections.synchronizedMap(new WeakHashMap<>());

    /** The part of the hit already through the attacker's side, kept up as the steps change the rest. */
    private static final class Meta {
        static final MetaKey<Share> SHARE = Damage.META_REGISTRY.registerMetaObject();
    }

    /**
     * How much of an amount has been through its attacker's side.
     *
     * @param part     the part of it (0 to 1) taken from a hit, and so through that side already
     * @param overTime the part of it (0 to {@code part}) taken from a damage-over-time tick, which took the lines only a
     *                 tick can take as well; the rest of {@code part} came from a direct hit, which never could
     */
    public record Share(double part, double overTime) {

        /** An amount no hit was the source of. */
        public static final Share NONE = new Share(0.0, 0.0);

        public Share {
            part = part > 0.0 ? Math.min(1.0, part) : 0.0;
            overTime = overTime > 0.0 ? Math.min(part, overTime) : 0.0;
        }

        /** An amount that is wholly a share of {@code first}, read once that hit's attacker-side steps have run. */
        @Nonnull
        public static Share wholeOf(@Nonnull Damage first) {
            return new Share(1.0, HitReads.isOverTime(first) ? 1.0 : 0.0);
        }

        /** The part taken from a direct hit. */
        double direct() {
            return part - overTime;
        }

        /** The same amount's share of a whole {@code 1 / factor} times as large. */
        @Nonnull
        Share times(double factor) {
            return new Share(part * factor, overTime * factor);
        }
    }

    private SentOnHits() {
    }

    // ==================== The mark ====================

    /** Say how much of {@code damage}'s amount has been through its attacker's side; {@link Share#NONE} marks nothing. */
    public static void mark(@Nonnull Damage damage, @Nonnull Share share) {
        if (share.part() > 0.0) {
            damage.putMetaObject(Meta.SHARE, share);
        }
    }

    /** The same of what {@code effect} deals at the damage multiplier just set on it; NONE takes an older mark off. */
    public static void mark(@Nullable ActiveEntityEffect effect, @Nonnull Share share) {
        if (effect == null) {
            return;
        }
        if (share.part() > 0.0) {
            EFFECTS.put(effect, share);
        } else {
            EFFECTS.remove(effect);
        }
    }

    /** What {@code damage} carries; {@link Share#NONE} for an ordinary hit. A marked effect's tick carries its mark. */
    @Nonnull
    public static Share shareOf(@Nullable Damage damage) {
        if (damage == null) {
            return Share.NONE;
        }
        Share share = damage.getIfPresentMetaObject(Meta.SHARE);
        if (share != null) {
            return share;
        }
        return damage.getSource() instanceof Damage.EntityEffectSource source ? shareOf(source.getEffect()) : Share.NONE;
    }

    /** What {@code effect} deals carries; {@link Share#NONE} for an ordinary effect. */
    @Nonnull
    public static Share shareOf(@Nullable ActiveEntityEffect effect) {
        Share share = effect == null ? null : EFFECTS.get(effect);
        return share == null ? Share.NONE : share;
    }

    /** Has any of {@code damage}'s amount been through its attacker's side already? */
    public static boolean carried(@Nullable Damage damage) {
        return shareOf(damage).part() > 0.0;
    }

    /** Has the whole of it, so that no attacker-side step has anything left to do? */
    public static boolean whole(@Nullable Damage damage) {
        return shareOf(damage).part() >= WHOLE;
    }

    // ==================== What a step does to a hit ====================

    /** An attacker-side step multiplies {@code damage} by {@code factor}: only the part not through that side yet. */
    public static void multiply(@Nonnull Damage damage, double factor) {
        settle(damage, damage.getAmount(), damage.getAmount() * factor);
    }

    /**
     * An attacker-side step takes the whole of {@code damage} from {@code before} to {@code after}: the marked part
     * keeps its share of {@code before}, the rest its share of {@code after}, and the hit is left at the two together.
     */
    static void settle(@Nonnull Damage damage, double before, double after) {
        Share share = shareOf(damage);
        double amount = settled(before, after, share.part());
        damage.setAmount((float) amount);
        if (share.part() > 0.0 && share.part() < WHOLE && amount > 0.0) {
            damage.putMetaObject(Meta.SHARE, share.times(before / amount));
        }
    }

    /** Undo the engine's outgoing step, which just applied {@code sums} to the whole hit, on the marked part. */
    static void undoOutgoing(@Nonnull Damage damage, @Nonnull NativeOutgoing.Sums sums) {
        if (!sums.isZero() && carried(damage)) {
            settle(damage, undone(damage.getAmount(), sums), damage.getAmount());
        }
    }

    /**
     * Add {@code percent} (a fraction), a line only a damage-over-time tick can take, to what a direct hit was the
     * source of; that part has taken it from then on.
     */
    static void addTickOnly(@Nonnull Damage damage, double percent) {
        Share share = shareOf(damage);
        double factor = Math.max(0.0, 1.0 + percent);
        if (!(share.direct() > 0.0) || !Double.isFinite(factor)) {
            return;
        }
        double whole = damage.getAmount();
        double added = whole * share.direct() * factor;
        double amount = whole * (1.0 - share.direct()) + added;
        damage.setAmount((float) amount);
        if (amount > 0.0) {
            double taken = (whole * share.overTime() + added) / amount;
            damage.putMetaObject(Meta.SHARE, new Share(taken, taken));
        }
    }

    // ==================== The arithmetic, pure ====================

    /**
     * The amount the engine's outgoing step was given, from what it left: the inverse of
     * {@code max(0, (amount + flat) * (1 + percent))}, floored at 0. A step that took the hit to nothing
     * (the amount, or {@code 1 + percent}, not above 0) has no inverse: the amount stays as it is.
     */
    static double undone(double amount, @Nonnull NativeOutgoing.Sums sums) {
        double factor = 1.0 + sums.percent();
        if (!(amount > 0.0) || !(factor > 1e-9)|| !Double.isFinite(factor) || !Double.isFinite(sums.flat())) {
            return amount;
        }
        return Math.max(0.0, amount / factor - sums.flat());
    }

    /** A step's answer for a hit {@code part} of which it must leave alone. */
    static double settled(double before, double after, double part) {
        if (!(part > 0.0)) {
            return after;
        }
        return part >= WHOLE ? before : part * before + (1.0 - part) * after;
    }
}
