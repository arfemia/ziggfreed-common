package com.ziggfreed.common.track.gain;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nonnull;

import com.ziggfreed.common.stats.sources.StatContribution.How;
import com.ziggfreed.common.track.GainCall;
import com.ziggfreed.common.track.GainTerm;

/**
 * The factors a track adds together ({@code Gain.Additive}, the MMO's Bonus and Boost unless a track says
 * otherwise), as one step at the place the first of them stands: each member runs on the same amount, and their
 * gains add, so a Bonus of 1.2 beside a Boost of 1.5 pays {@code 1 + 0.2 + 0.5 = 1.7} times, never
 * {@code 1.2 * 1.5 = 1.8}. That is the MMO's {@code bonusMultiplier + (boostMultiplier - 1)} to the bit, for any
 * number of members.
 *
 * <p>It says each member's part itself ({@link #explainsItself}): every member but the last as its own multiplier,
 * the last as whatever makes the product the group's whole, so a breakdown still multiplies out to what landed
 * (the MMO's split: the bonus as it is, the boost absorbing the rest). A member that throws, or answers no number,
 * changes nothing, warned once.
 *
 * <p>That product is no row for a player, so the terms each member wrote ({@link GainTerm}) are passed on beside it as
 * what they truly add: a member's percent points and pool as they are, its multiplier as the points it comes to here.
 */
final class AdditiveStep implements GainStep {

    @Nonnull private final String[] ids;
    @Nonnull private final GainStep[] members;

    AdditiveStep(@Nonnull String[] ids, @Nonnull GainStep[] members) {
        this.ids = ids;
        this.members = members;
    }

    @Override
    public double apply(@Nonnull GainCall call, double amount) {
        double[] parts = call.explaining() ? new double[members.length] : null;
        List<GainTerm> terms = parts == null ? null : new ArrayList<>();
        double sum = amount;
        for (int i = 0; i < members.length; i++) {
            double out = GainPipeline.run(members[i], ids[i], call, amount);
            sum += out - amount;
            if (parts != null) {
                parts[i] = amount == 0.0 ? 1.0 : out / amount;
                addShares(terms, GainPipeline.settled(call.takeSaid(), ids[i], amount, out));
            }
        }
        double total = Math.max(0.0, sum);
        if (parts != null) {
            explain(call, parts, amount == 0.0 ? 1.0 : total / amount);
            say(call, terms, parts, amount, sum);
        }
        return total;
    }

    @Override
    public boolean explainsItself() {
        return true;
    }

    /** Each member's own multiplier, the last carrying what makes their product {@code whole}. */
    private void explain(@Nonnull GainCall call, @Nonnull double[] parts, double whole) {
        int last = parts.length - 1;
        double before = 1.0;
        for (int i = 0; i < last; i++) {
            call.explain(ids[i], parts[i]);
            before *= parts[i];
        }
        call.explain(ids[last], before == 0.0 ? whole : whole / before);
    }

    /**
     * One member's {@code terms} as they add beside the others': each multiplier becomes the percent points it is worth
     * after what the member added before it.
     */
    private static void addShares(@Nonnull List<GainTerm> into, @Nonnull List<GainTerm> terms) {
        double points = 0.0;
        for (GainTerm term : terms) {
            points += term.counts() && term.by().how() == How.ADDS ? term.by().amount() : 0.0;
        }
        double running = 1.0 + points / 100.0;
        for (GainTerm term : terms) {
            if (term.by().how() != How.MULTIPLIES) {
                into.add(term);
                continue;
            }
            double worth = running * (term.by().amount() - 1.0);
            into.add(term.asPoints(100.0 * worth));
            running += term.counts() ? worth : 0.0;
        }
    }

    /**
     * Say the group's terms. A group whose members take away more than the whole gain pays nothing, never less, so what
     * they took past that is given back as a limit, and the member that took the most is the one that stopped it.
     */
    private void say(@Nonnull GainCall call, @Nonnull List<GainTerm> terms, @Nonnull double[] parts, double amount,
            double sum) {
        for (GainTerm term : terms) {
            call.say(term);
        }
        if (sum > 0.0) {
            return;
        }
        int most = 0;
        for (int i = 1; i < parts.length; i++) {
            most = parts[i] < parts[most] ? i : most;
        }
        if (sum < 0.0) {
            call.say(GainTerm.held(ids[most], -100.0 * sum / amount).writtenBy(ids[most]));
        }
        call.stopAt(ids[most]);
    }
}
