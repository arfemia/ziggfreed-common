package com.ziggfreed.common.track.gain;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.track.GainCall;
import com.ziggfreed.common.track.GainTerm;

/**
 * One factor compiled for one player's track: what it does to a gain on the hot path, with nothing left to look
 * up. A factor whose answer is fixed until the plan's epoch moves compiles to {@link #times}; one that reads the
 * gain itself (the rested pool spends what the record keeps) is a step of its own.
 *
 * <p><b>A step has no side effect outside its call.</b> A page may run the chain on a trial call to show a player what a
 * gain would pay ({@code TrackService.preview}), and a reward may to ask whether it would land, so a step that writes a
 * save, counts a streak, starts a wait or sends a message would do it with nothing earned. What it spends goes back
 * through {@link GainCall#record} and a cap through {@link GainCall#capAtLevel}, which a trial throws away.
 *
 * <p>While the call is {@link GainCall#explaining() explaining}, a step writes what it applied, from the numbers it has
 * just used ({@link GainCall#say}), so a page can name it. One that says nothing is still accounted for: the chain writes
 * its multiplier, under the name it was registered with ({@link GainFactors#register}).
 */
@FunctionalInterface
public interface GainStep {

    /** Changes nothing: what a factor with nothing to say for this track compiles to. */
    GainStep NONE = (call, amount) -> amount;

    /**
     * What {@code amount} (already through the steps before this one) becomes. On the subject's own thread; a step
     * that spends something the record keeps writes the spent record back through {@link GainCall#record}.
     */
    double apply(@Nonnull GainCall call, double amount);

    /**
     * Does this step say what it did itself ({@link GainCall#explain}), so the pipeline says nothing for it? Only
     * a step standing for several factors at once does (the factors a track adds together, {@code AdditiveStep}).
     */
    default boolean explainsItself() {
        return false;
    }

    /**
     * A fixed multiplier: 1 is {@link #NONE}, 0 (or anything below it, or not a number) stops the gain, so the
     * steps after it never run.
     */
    @Nonnull
    static GainStep times(double multiplier) {
        if (multiplier == 1.0) {
            return NONE;
        }
        double m = orNothing(multiplier);
        return (call, amount) -> amount * m;
    }

    /** {@link #times(double)} that says {@code giver} is what multiplies ({@link GainTerm#by}'s key). */
    @Nonnull
    static GainStep times(@Nonnull String giver, double multiplier) {
        return times(giver, multiplier, null);
    }

    /**
     * {@link #times(String, double)} that also says what a player reads where a multiplier of 0 stops the gain: the
     * full lang key {@code stops}, {@code {0}} the track's name ({@link GainTerm#because}); null for nothing.
     */
    @Nonnull
    static GainStep times(@Nonnull String giver, double multiplier, @Nullable String stops) {
        if (multiplier == 1.0) {
            return NONE;
        }
        double m = orNothing(multiplier);
        return (call, amount) -> {
            if (call.explaining()) {
                call.say(GainTerm.multiplies(giver, m).because(m == 0.0 ? stops : null));
            }
            return amount * m;
        };
    }

    private static double orNothing(double multiplier) {
        return Double.isFinite(multiplier) && multiplier > 0.0 ? multiplier : 0.0;
    }
}
