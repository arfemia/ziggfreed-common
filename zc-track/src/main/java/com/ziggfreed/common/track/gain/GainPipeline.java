package com.ziggfreed.common.track.gain;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nonnull;

import com.ziggfreed.common.track.GainCall;
import com.ziggfreed.common.track.GainTerm;
import com.ziggfreed.common.track.TrackGain;
import com.ziggfreed.common.util.Internal;

/**
 * The library's gain pipeline, installed in the {@link TrackGain} seam: a gain runs through the factors its track's
 * {@code Gain.Factors} names, in that order, each compiled once per player and track ({@link GainPlans}), so the
 * hot path is a walk over a few steps with nothing to look up. A step that stops the gain (a world paying nothing
 * on the track) ends the walk; a step that throws changes nothing, warned once. A loss (a negative ask) lands as
 * asked: the factors scale what a player earns, never what an admin or a penalty takes. What each factor did is
 * said only when the call asks for a breakdown ({@link GainCall#explaining()}); the factors a track adds together
 * ({@code Gain.Additive}) run as one step that says each one's part itself.
 *
 * <p>An explained gain also carries each step's terms ({@link GainTerm}), and they always fold to what lands: a step
 * that said nothing, or said what does not add up to what it did, has its multiplier written for it.
 */
@Internal
public final class GainPipeline implements TrackGain {

    public static final GainPipeline INSTANCE = new GainPipeline();

    private GainPipeline() {
    }

    @Override
    public double apply(@Nonnull GainCall call) {
        double amount = call.asked();
        if (!(amount > 0.0)) {
            return amount;
        }
        GainPlans.Plan plan = GainPlans.planFor(call);
        GainStep[] steps = plan.steps();
        String[] ids = plan.ids();
        boolean explaining = call.explaining();
        for (int i = 0; i < steps.length && amount > 0.0; i++) {
            double in = amount;
            amount = run(steps[i], ids[i], call, in);
            if (explaining) {
                tell(steps[i], ids[i], i, call, in, amount);
            }
        }
        return Math.max(0.0, amount);
    }

    /** What {@code step} makes of {@code amount}: one that throws, or answers no number, changes nothing. */
    static double run(@Nonnull GainStep step, @Nonnull String id, @Nonnull GainCall call, double amount) {
        double out;
        try {
            out = step.apply(call, amount);
        } catch (Throwable t) {
            GainPlans.warnOnce(id, "failed on a gain", t);
            // What it said before it failed did not happen, and the warning above is the one word on it.
            call.takeSaid();
            return amount;
        }
        return Double.isFinite(out) ? out : amount;
    }

    /** Keep what {@code step}, at {@code link} in the chain, did as it made {@code out} of {@code in}. */
    private static void tell(@Nonnull GainStep step, @Nonnull String id, int link, @Nonnull GainCall call, double in,
            double out) {
        call.place(settled(call.takeSaid(), id, in, Math.max(0.0, out)), link);
        if (out <= 0.0) {
            call.stopAt(id);
        }
        if (!step.explainsItself()) {
            call.explain(id, out / in);
        }
    }

    /**
     * {@code said}, what the step {@code id} wrote as it made {@code out} of {@code in}, when it folds to that; else its
     * multiplier written for it, or nothing when it changed nothing. Terms that do not fold are a fault in the step,
     * logged once whether or not it has a name: a page would otherwise show the multiplier and nobody would know why.
     */
    @Nonnull
    static List<GainTerm> settled(@Nonnull List<GainTerm> said, @Nonnull String id, double in, double out) {
        if (GainTerm.foldsTo(said, in, out)) {
            List<GainTerm> signed = new ArrayList<>(said.size());
            for (GainTerm term : said) {
                signed.add(term.writtenBy(id));
            }
            return signed;
        }
        if (!said.isEmpty()) {
            GainFactors.sayMisfit(id);
        }
        if (GainTerm.foldsTo(List.of(), in, out)) {
            return List.of();
        }
        if (said.isEmpty()) {
            GainFactors.sayUnnamed(id);
        }
        return List.of(GainTerm.ofStep(id, out / in).writtenBy(id));
    }
}
