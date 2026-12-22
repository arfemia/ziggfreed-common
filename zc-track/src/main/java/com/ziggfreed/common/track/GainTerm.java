package com.ziggfreed.common.track;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.stats.condition.BoundGrants;
import com.ziggfreed.common.stats.sources.StatContribution;
import com.ziggfreed.common.stats.sources.StatContribution.How;
import com.ziggfreed.common.stats.sources.StatContribution.State;

/**
 * One thing that raised or cut a gain, as the step that applied it wrote it down ({@link GainCall#say}), only while the
 * gain is explained. A plain value: nothing here is live. The terms of a gain, folded ({@link #fold}), are what lands.
 *
 * <p>Who, how much, whether it counts and for how long is a {@link StatContribution}, so one row draws a stat's giver
 * and a gain's alike. In a gain its {@code how} reads:
 * <ul>
 *   <li>{@link How#ADDS}: percent points (25 is a quarter more), added to the others of the same {@link #link};</li>
 *   <li>{@link How#MULTIPLIES}: a multiplier (1.1 is a tenth more), each on its own;</li>
 *   <li>{@link How#ADDS_LAST}: points added on top out of a {@link #pool}, for the amount this gain asked.</li>
 * </ul>
 *
 * <p>Made with {@link #adds}, {@link #multiplies}, {@link #stops(String, String)}, {@link #fromPool} and {@link #held}
 * and the methods that answer a copy with one thing more, never the constructor: its components may
 * grow. The step and the link are the chain's to fill.
 *
 * @param by       who gives it: {@link #BOOST}{@code <id>}, {@link #STAT}{@code <id>}, {@link #BOUND},
 *                 {@link #PRESTIGE}, {@link #WORLD}, {@link #RESTED}, {@link #IDLE}, {@link #HELD}{@code <step>},
 *                 {@link #STEP}{@code <step>} for a step that said nothing itself, or a mod's own key
 * @param step     the id of the gain factor that wrote it, as the track names it; empty until the chain places it
 * @param link     where in the chain it applied, from 0: the terms of one link add up together before the next one
 *                 runs; -1 until the chain places it
 * @param pool     what the pool it adds from held as the gain came, or null for one that spends none
 * @param requires what must hold of the player for it to count (a boost's {@code Requires}), or null
 * @param grants   the grants it sums, for the one term that stands for several ({@link #BOUND}); else empty
 * @param stops    the full lang key of what a player reads where it stops the gain ("XP is paused until you move.",
 *                 {@code {0}} the track's name), or null for one with nothing to say
 */
public record GainTerm(@Nonnull StatContribution by, @Nonnull String step, int link, @Nullable Long pool,
        @Nullable GateSpec requires, @Nonnull List<BoundGrants.Held> grants, @Nullable String stops) {

    /** A boost: {@code boost:<id>}, as its file spells the id. */
    public static final String BOOST = "boost:";

    /** A gain stat: {@code stat:<id>}; who raises that stat is {@code StatSheet}'s to say. */
    public static final String STAT = "stat:";

    /** The grants that count on this gain alone ({@code ZigOnGain}), together. */
    public static final String BOUND = "bound";

    /** A prestiged climb's extra. */
    public static final String PRESTIGE = "prestige";

    /** The world's track rules. */
    public static final String WORLD = "world";

    /** The rested pool. */
    public static final String RESTED = "rested";

    /** The player has been idle too long. */
    public static final String IDLE = "idle";

    /**
     * What a limit of a step took back: {@code held:<step>}, lower-cased, the points below nothing at the step's most
     * and above it at its least (a gain never pays less than nothing).
     */
    public static final String HELD = "held:";

    /** A step that changed the gain and did not say why: {@code step:<step>}, lower-cased. */
    public static final String STEP = "step:";

    /** How far a fold and what landed may part, as a share of the larger: rounding, never a term left out. */
    private static final double ROUNDING = 1e-9;

    public GainTerm {
        Objects.requireNonNull(by, "by");
        Objects.requireNonNull(step, "step");
        grants = List.copyOf(grants);
    }

    /** {@code giver} adds {@code points} percent points. */
    @Nonnull
    public static GainTerm adds(@Nonnull String giver, double points) {
        return of(StatContribution.of(giver, points, How.ADDS));
    }

    /** {@code giver} multiplies by {@code multiplier}; 0 stops the gain. */
    @Nonnull
    public static GainTerm multiplies(@Nonnull String giver, double multiplier) {
        return of(StatContribution.of(giver, multiplier, How.MULTIPLIES));
    }

    /** {@code giver} adds {@code amount} on top out of a pool that held {@code pool}. */
    @Nonnull
    public static GainTerm fromPool(@Nonnull String giver, double amount, long pool) {
        return new GainTerm(StatContribution.of(giver, amount, How.ADDS_LAST), "", -1, pool, null, List.of(), null);
    }

    /** {@code giver} stops the gain, and a player reads the lang line {@code key} for it ({@link #because}). */
    @Nonnull
    public static GainTerm stops(@Nonnull String giver, @Nullable String key) {
        return multiplies(giver, 0.0).because(key);
    }

    /** A limit of the step {@code step} moved its sum by {@code points} percent points. */
    @Nonnull
    public static GainTerm held(@Nonnull String step, double points) {
        return adds(HELD + step.trim().toLowerCase(Locale.ROOT), points);
    }

    /** The step {@code step} multiplied by {@code multiplier} and did not say why. */
    @Nonnull
    public static GainTerm ofStep(@Nonnull String step, double multiplier) {
        return multiplies(STEP + step.trim().toLowerCase(Locale.ROOT), multiplier);
    }

    @Nonnull
    private static GainTerm of(@Nonnull StatContribution by) {
        return new GainTerm(by, "", -1, null, null, List.of(), null);
    }

    /** The same for {@code seconds} more (null for one that does not run out). */
    @Nonnull
    public GainTerm lasting(@Nullable Double seconds) {
        return with(by.lasting(seconds));
    }

    /** The same, asking {@code gate} of the player (null for nothing). */
    @Nonnull
    public GainTerm requiring(@Nullable GateSpec gate) {
        return new GainTerm(by, step, link, pool, gate, grants, stops);
    }

    /**
     * The same, a player reading the lang line {@code key} (its full key, {@code {0}} the track's name) where this is
     * what stops the gain; null for nothing to say. It counts for nothing while the gain pays.
     */
    @Nonnull
    public GainTerm because(@Nullable String key) {
        return new GainTerm(by, step, link, pool, requires, grants, key);
    }

    /** The same, summing {@code summed}. */
    @Nonnull
    public GainTerm summing(@Nonnull List<BoundGrants.Held> summed) {
        return new GainTerm(by, step, link, pool, requires, summed, stops);
    }

    /** The same standing at {@code state}, and so not counting: {@link State#WAITING}, {@link State#OUTDONE}. */
    @Nonnull
    public GainTerm notCounting(@Nonnull State state) {
        return with(by.standing(state, false));
    }

    /** The same as {@code points} percent points: what a multiplier comes to beside others it adds up with. */
    @Nonnull
    public GainTerm asPoints(double points) {
        return with(StatContribution.of(by.giver(), points, How.ADDS).fromItem(by.itemId()).lasting(by.secondsLeft())
                .boundTo(by.conditions(), by.holdSeconds()).standing(by.state(), by.inTotal()).sharing(by.shared()));
    }

    /** The same written by the step {@code id}, unless a step inside it is on it already. */
    @Nonnull
    public GainTerm writtenBy(@Nonnull String id) {
        return step.isEmpty() ? new GainTerm(by, id, link, pool, requires, grants, stops) : this;
    }

    /** The same at {@code place} in the chain. */
    @Nonnull
    GainTerm at(int place) {
        return new GainTerm(by, step, place, pool, requires, grants, stops);
    }

    /** The same, given by {@code giver} for what {@code giver} says it is worth. */
    @Nonnull
    GainTerm with(@Nonnull StatContribution giver) {
        return new GainTerm(giver, step, link, pool, requires, grants, stops);
    }

    /** Does it count in what lands? One that does not is there to say what would. */
    public boolean counts() {
        return by.inTotal();
    }

    /**
     * What {@code asked} lands as through {@code terms}, in the chain's order: link by link, the percent points of the
     * link added together, times its multipliers, plus what it adds from a pool. A term that does not count is passed
     * over. Pure.
     */
    public static double fold(@Nonnull List<GainTerm> terms, double asked) {
        double amount = asked;
        int i = 0;
        while (i < terms.size()) {
            int link = terms.get(i).link();
            double points = 0.0;
            double times = 1.0;
            double onTop = 0.0;
            for (; i < terms.size() && terms.get(i).link() == link; i++) {
                GainTerm term = terms.get(i);
                if (!term.counts()) {
                    continue;
                }
                switch (term.by().how()) {
                    case ADDS -> points += term.by().amount();
                    case MULTIPLIES -> times *= term.by().amount();
                    default -> onTop += term.by().amount();
                }
            }
            amount = amount * (1.0 + points / 100.0) * times + onTop;
        }
        return amount;
    }

    /** Do {@code terms} fold {@code asked} to {@code landed}, but for rounding? */
    public static boolean foldsTo(@Nonnull List<GainTerm> terms, double asked, double landed) {
        return Math.abs(fold(terms, asked) - landed) <= ROUNDING * Math.max(Math.abs(asked), Math.abs(landed));
    }
}
