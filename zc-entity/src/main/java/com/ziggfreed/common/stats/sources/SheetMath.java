package com.ziggfreed.common.stats.sources;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.stats.StatHolds.Hold;
import com.ziggfreed.common.stats.StatHolds.Share;
import com.ziggfreed.common.stats.condition.ConditionalStats.Standing;
import com.ziggfreed.common.stats.sources.StatContribution.How;
import com.ziggfreed.common.stats.sources.StatLine.Held;

/**
 * The arithmetic of a {@link StatLine}, pure over plain values: the game's own fold of a stat's modifiers
 * ({@code EntityStatValue.computeModifiers}: the adds summed onto the base, then the multipliers summed and applied
 * once), what a named split leaves over, and what of a total counts under a ceiling.
 */
final class SheetMath {

    /** The least gap that is a remainder rather than the game's float rounding, in the stat's own unit. */
    private static final double LEAST_GAP = 1.0e-4;

    /** The same as a share of the numbers summed. */
    private static final double GAP_SHARE = 1.0e-5;

    /** The order a line lists its contributions in: what counts first, the largest first, then by giver. */
    static final Comparator<StatContribution> ORDER = Comparator.comparing(StatContribution::state)
            .thenComparing(StatContribution::how)
            .thenComparing(one -> -Math.abs(one.amount()))
            .thenComparing(StatContribution::giver);

    /**
     * One named part of an amount the game sums under one key; {@code secondsLeft} as
     * {@link StatContribution#secondsLeft}.
     */
    record Part(@Nonnull String giver, @Nullable String itemId, double amount, @Nullable Double secondsLeft) {

        /** One on no clock. */
        Part(@Nonnull String giver, @Nullable String itemId, double amount) {
            this(giver, itemId, amount, null);
        }

        /** The same part times {@code factor}. */
        @Nonnull
        Part times(double factor) {
            return new Part(giver, itemId, amount * factor, secondsLeft);
        }
    }

    /** What applies of a stat and whether it is full: {@link StatLine#counts} and {@link StatLine#capped}. */
    record Counted(double counts, boolean capped) {
    }

    private SheetMath() {
    }

    /** The game's fold over {@code base} of every contribution in the total. */
    static double fold(double base, @Nonnull Collection<StatContribution> contributions) {
        double adds = 0.0;
        double multipliers = 0.0;
        double last = 0.0;
        boolean multiplied = false;
        for (StatContribution one : contributions) {
            if (!one.inTotal()) {
                continue;
            }
            switch (one.how()) {
                case ADDS -> adds += one.amount();
                case MULTIPLIES -> {
                    multipliers += one.amount();
                    multiplied = true;
                }
                case ADDS_LAST -> last += one.amount();
            }
        }
        double sum = base + adds;
        return (multiplied ? sum * multipliers : sum) + last;
    }

    /**
     * {@code whole}, an amount the game keeps as one, as {@code parts} plus what they leave over under
     * {@code restGiver}: a part that adds nothing is left out, and a whole the parts reach has no remainder.
     */
    @Nonnull
    static List<StatContribution> split(double whole, @Nonnull List<Part> parts, @Nonnull How how,
            @Nonnull String restGiver) {
        List<StatContribution> out = new ArrayList<>();
        double sum = 0.0;
        double reach = Math.abs(whole);
        for (Part part : parts) {
            sum += part.amount();
            reach = Math.max(reach, Math.abs(part.amount()));
            // A multiplier of 0 is no part of nothing: alone it takes the stat to 0.
            if (part.amount() != 0.0 || how == How.MULTIPLIES) {
                out.add(StatContribution.of(part.giver(), part.amount(), how).fromItem(part.itemId())
                        .lasting(part.secondsLeft()));
            }
        }
        if (isGap(whole - sum, reach)) {
            out.add(StatContribution.of(restGiver, whole - sum, how));
        }
        return out;
    }

    /** What {@code total} holds past the fold of {@code contributions}, or null when they reach it. */
    @Nullable
    static StatContribution rest(double base, double total, @Nonnull Collection<StatContribution> contributions) {
        double folded = fold(base, contributions);
        double gap = total - folded;
        return isGap(gap, Math.max(Math.abs(base), Math.max(Math.abs(total), Math.abs(folded))))
                ? StatContribution.of(StatContribution.REST, gap, How.ADDS_LAST) : null;
    }

    /**
     * What applies where the stat's reader reads it: the stat (never past a ceiling of its own) and what is added to it,
     * as one sum between the reader's floor and ceiling. The game's share beside it is never cut by them.
     *
     * @param hold     how the reader holds the stat
     * @param taken    the game's own share that takes its room under the ceiling first (a resistance's), 0 for none
     * @param given    the game's own share on this line, added to what counts
     * @param hasGiver whether anything in the total gives the stat (a base alone is never capped)
     */
    @Nonnull
    static Counted counted(@Nonnull Hold hold, double taken, double given, boolean hasGiver) {
        if (!hold.allowed()) {
            return new Counted(given, false);
        }
        double room = hold.ceiling() == null ? Double.POSITIVE_INFINITY
                : taken > 0.0 ? Math.max(0.0, hold.ceiling() - taken) : hold.ceiling();
        double sum = sum(hold);
        boolean full = hold.points() >= alone(hold) || sum >= room;
        return new Counted(Math.max(hold.floor(), Math.min(room, sum)) + given,
                full && (hasGiver || !hold.with().isEmpty()));
    }

    /**
     * What else than a cap parts what counts from what the player has. A sum under the floor with the game's own share
     * ({@code given}) beside it is no named case: what counts is then not the floor itself.
     *
     * @param standing null for no conditional stat
     */
    @Nonnull
    static Held held(@Nonnull Hold hold, double given, @Nullable Standing standing) {
        if (!hold.allowed()) {
            return Held.OFF_HERE;
        }
        if (sum(hold) < hold.floor()) {
            return given == 0.0 ? Held.FLOORED : Held.PLAIN;
        }
        return standing != null && standing.factor() > 1.0 ? Held.EACH_FOE : Held.PLAIN;
    }

    /** The stat, never past a ceiling of its own, and what is added to it. */
    private static double sum(@Nonnull Hold hold) {
        double sum = Math.min(alone(hold), hold.points());
        for (Share share : hold.with()) {
            sum += share.points();
        }
        return sum;
    }

    private static double alone(@Nonnull Hold hold) {
        return hold.ownCeiling() == null ? Double.POSITIVE_INFINITY : hold.ownCeiling();
    }

    /**
     * The rows of a conditional stat that stands at {@code standing}: as they are while it pays, each waiting for what
     * the stat asks while it pays nothing. Null standing (no conditional stat) changes nothing.
     */
    @Nonnull
    static List<StatContribution> standing(@Nonnull List<StatContribution> rows, @Nullable Standing standing) {
        if (standing == null || standing.factor() > 0.0) {
            return rows;
        }
        List<StatContribution> out = new ArrayList<>(rows);
        out.replaceAll(row -> row.waitingFor(standing.waitsFor(), standing.holdSeconds()));
        return out;
    }

    /** Is {@code row} what a split or the fold left over: something the sheet could not name? */
    static boolean isRest(@Nonnull StatContribution row) {
        return StatContribution.WORN_REST.equals(row.giver()) || StatContribution.EFFECT_REST.equals(row.giver())
                || StatContribution.REST.equals(row.giver());
    }

    private static boolean isGap(double gap, double reach) {
        return Double.isFinite(gap) && Math.abs(gap) > Math.max(LEAST_GAP, GAP_SHARE * reach);
    }
}
