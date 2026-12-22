package com.ziggfreed.common.stats.page;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import javax.annotation.Nonnull;

import com.ziggfreed.common.stats.StatHolds;
import com.ziggfreed.common.stats.sources.StatContribution;
import com.ziggfreed.common.stats.sources.StatContribution.How;
import com.ziggfreed.common.stats.sources.StatContribution.State;

/**
 * What each giver of a stat is worth in the stat's own points, so a column of them adds up to what the player has. The
 * game sums the multipliers and applies that sum to the base and everything added before them; here each multiplier's
 * row takes its own share of what they do together. Pure.
 *
 * @param have     what the player has: the base, every counting row, and the stats read beside this one
 * @param counting what counts now, the largest first
 * @param waiting  the rest, in the order given: outside {@code have}, even where the game's own total holds one
 */
record StatPoints(double have, @Nonnull List<Row> counting, @Nonnull List<StatContribution> waiting) {

    /** One counting giver and its points. */
    record Row(@Nonnull StatContribution from, double points) {
    }

    @Nonnull
    static StatPoints of(double base, @Nonnull List<StatContribution> all, @Nonnull List<StatHolds.Share> beside) {
        List<StatContribution> on = new ArrayList<>();
        List<StatContribution> waiting = new ArrayList<>();
        for (StatContribution one : all) {
            (one.state() == State.COUNTING && one.inTotal() ? on : waiting).add(one);
        }
        double before = base;
        int multipliers = 0;
        for (StatContribution one : on) {
            if (one.how() == How.ADDS) {
                before += one.amount();
            } else if (one.how() == How.MULTIPLIES) {
                multipliers++;
            }
        }
        double have = base;
        List<Row> counting = new ArrayList<>();
        for (StatContribution one : on) {
            double points = one.how() == How.MULTIPLIES ? before * (one.amount() - 1.0 / multipliers) : one.amount();
            counting.add(new Row(one, points));
            have += points;
        }
        for (StatHolds.Share share : beside) {
            have += share.points();
        }
        counting.sort(Comparator.comparingDouble(Row::points).reversed());
        return new StatPoints(have, List.copyOf(counting), List.copyOf(waiting));
    }
}
