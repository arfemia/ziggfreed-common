package com.ziggfreed.common.stats.page;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.ziggfreed.common.stats.StatHolds;
import com.ziggfreed.common.stats.sources.StatContribution;
import com.ziggfreed.common.stats.sources.StatContribution.How;
import com.ziggfreed.common.stats.sources.StatContribution.State;

/** The rows the Your Stats page draws add up to the game's own total, and what waits is in none of it. */
class StatPointsTest {

    @Test
    void theRowsAndTheRemainderAddUpToTheGamesTotal() {
        // The game's fold: (100 + 20 + 5) * (1.1 + 0.9 + 0.5) + 7, the last row the sheet's own remainder.
        double total = (100 + 20 + 5) * (1.1 + 0.9 + 0.5) + 7;
        StatPoints points = StatPoints.of(100, List.of(
                StatContribution.of("mod:a", 20, How.ADDS),
                StatContribution.of("mod:b", 1.1, How.MULTIPLIES),
                StatContribution.of("mod:c", 5, How.ADDS),
                StatContribution.of("mod:d", 0.9, How.MULTIPLIES),
                StatContribution.of("mod:e", 0.5, How.MULTIPLIES),
                StatContribution.of(StatContribution.REST, 7, How.ADDS_LAST)), List.of());

        double rows = points.counting().stream().mapToDouble(StatPoints.Row::points).sum();
        assertEquals(total, 100 + rows, 1e-9);
        assertEquals(total, points.have(), 1e-9);
        for (int i = 1; i < points.counting().size(); i++) {
            assertTrue(points.counting().get(i - 1).points() >= points.counting().get(i).points(),
                    "the largest first");
        }
    }

    @Test
    void whatWaitsIsOutsideTheSumAndAStatReadBesideIsInIt() {
        StatContribution conditional = StatContribution.of("mod:b", 50, How.ADDS).standing(State.WAITING, true);
        StatContribution onAct = StatContribution.of("mod:c", 30, How.ADDS).standing(State.ON_ACT, false);
        StatContribution offMultiplier = StatContribution.of("mod:d", 2, How.MULTIPLIES).standing(State.OFF_HERE, true);
        StatPoints points = StatPoints.of(0, List.of(StatContribution.of("mod:a", 12, How.ADDS), conditional, onAct,
                offMultiplier), List.of(new StatHolds.Share("Other", 3)));

        assertEquals(15, points.have(), 1e-9);
        assertEquals(1, points.counting().size());
        assertEquals(List.of(conditional, onAct, offMultiplier), points.waiting());
    }
}
