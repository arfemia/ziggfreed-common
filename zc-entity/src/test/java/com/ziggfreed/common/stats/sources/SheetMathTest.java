package com.ziggfreed.common.stats.sources;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.server.core.modules.entitystats.modifier.StaticModifier.CalculationType;
import com.ziggfreed.common.stats.StatHolds.Hold;
import com.ziggfreed.common.stats.StatHolds.Share;
import com.ziggfreed.common.stats.condition.ConditionalStats.Standing;
import com.ziggfreed.common.stats.sources.SheetMath.Counted;
import com.ziggfreed.common.stats.sources.SheetMath.Part;
import com.ziggfreed.common.stats.sources.StatContribution.How;
import com.ziggfreed.common.stats.sources.StatContribution.State;

/**
 * The stat sheet's arithmetic on plain values: the givers fold by the game's own rule to the total it shows, whatever
 * they do not reach is a remainder, and what counts is what the stat's reader uses (the stat and what it adds to it as
 * one sum between its floor and its ceiling, nothing while its conditions do not hold). The expected totals are made
 * with the game's own {@code CalculationType.compute}, so no amount here is a balance number.
 */
class SheetMathTest {

    private static final double CLOSE = 1.0e-3;
    private static final float BASE = 100f;
    private static final double NO_FLOOR = Double.NEGATIVE_INFINITY;

    @Test
    void addsAndMultipliersFoldAsTheGameFoldsThem() {
        List<StatContribution> rows = new ArrayList<>();
        // One key for all armour: two pieces answer, and a third the pieces do not answer is left over.
        rows.addAll(SheetMath.split(30.0, List.of(new Part("zigworn:0", "Helm", 10.0),
                new Part("zigworn:1", "Chest", 15.0), new Part("zigworn:2", "Gloves", 0.0)), How.ADDS,
                StatContribution.WORN_REST));
        assertEquals(List.of("zigworn:0", "zigworn:1", StatContribution.WORN_REST),
                rows.stream().map(StatContribution::giver).toList(), "a piece adding nothing is no giver");
        rows.add(StatContribution.of("a:grant", 20.0, How.ADDS));
        rows.add(StatContribution.of("b:first", 1.5, How.MULTIPLIES));
        rows.add(StatContribution.of("c:second", 0.25, How.MULTIPLIES));
        // Waiting on its condition: on the sheet, never in the total.
        rows.add(StatContribution.of("d:waiting", 500.0, How.ADDS).standing(State.WAITING, false));

        double game = CalculationType.MULTIPLICATIVE.compute(CalculationType.ADDITIVE.compute(BASE, 30f + 20f),
                1.5f + 0.25f);
        assertEquals(game, SheetMath.fold(BASE, rows), CLOSE, "the multipliers are summed, not multiplied in turn");
        assertNull(SheetMath.rest(BASE, game, rows), "the givers reach the whole total");
    }

    @Test
    void whatNoGiverReachesIsARowOfItsOwn() {
        List<StatContribution> rows = new ArrayList<>(List.of(
                StatContribution.of("a:grant", 20.0, How.ADDS), StatContribution.of("b:times", 2.0, How.MULTIPLIES)));
        double game = SheetMath.fold(BASE, rows) + 7.0;

        StatContribution rest = SheetMath.rest(BASE, game, rows);
        assertEquals(StatContribution.REST, rest.giver());
        rows.add(rest);
        assertEquals(game, SheetMath.fold(BASE, rows), CLOSE, "with the remainder the rows add up to the total");
    }

    @Test
    void theCeilingIsReadAgainstTheStatsOwnAmount() {
        // An effect's damage stands outside the ceiling: together past it, the stat itself still has room.
        Counted beside = SheetMath.counted(alone(35.0, 40.0), 0.0, 25.0, true);
        assertEquals(60.0, beside.counts(), CLOSE);
        assertFalse(beside.capped(), "more of the stat would still count");

        Counted filled = SheetMath.counted(alone(60.0, 40.0), 0.0, 25.0, true);
        assertEquals(65.0, filled.counts(), CLOSE, "the effect's share adds past the ceiling");
        assertTrue(filled.capped());

        // A resistance's native share takes its room under the ceiling first.
        Counted worn = SheetMath.counted(alone(35.0, 40.0), 25.0, 25.0, true);
        assertEquals(40.0, worn.counts(), CLOSE);
        assertTrue(worn.capped(), "what the armour takes leaves the stat no more room");
        assertEquals(50.0, SheetMath.counted(alone(35.0, 40.0), 50.0, 50.0, true).counts(), CLOSE,
                "a native share past the ceiling is the game's own and stays");

        assertFalse(SheetMath.counted(alone(40.0, 40.0), 0.0, 0.0, false).capped(), "a base alone is never capped");
        assertEquals(-30.0, SheetMath.counted(Hold.of(-60.0, true).within(-30.0, 40.0), 0.0, 0.0, true).counts(),
                CLOSE, "no lower than the reader's floor");
        assertEquals(25.0, SheetMath.counted(Hold.of(35.0, false).within(NO_FLOOR, 40.0), 0.0, 25.0, true)
                .counts(), CLOSE, "a world that switches the stat off leaves the game's own share");
    }

    @Test
    void whatAppliesIsOneNumberWithWhatTheReaderAdds() {
        List<Share> everyType = List.of(new Share("EveryType", 30.0));
        Counted room = SheetMath.counted(alone(5.0, 40.0).beside(everyType), 0.0, 0.0, true);
        assertEquals(35.0, room.counts(), CLOSE);
        assertFalse(room.capped());

        Counted full = SheetMath.counted(alone(25.0, 40.0).beside(everyType), 0.0, 10.0, true);
        assertEquals(50.0, full.counts(), CLOSE, "the two held to the ceiling, the game's own share past it");
        assertTrue(full.capped(), "together they fill it");

        // The reader floors the sum, never one stat of it: a type's own loss comes off the every-type bonus.
        Hold loss = Hold.of(-10.0, true).within(0.0, 40.0);
        assertEquals(20.0, SheetMath.counted(loss.beside(everyType), 0.0, 0.0, true).counts(), CLOSE);
        assertEquals(0.0, SheetMath.counted(loss, 0.0, 0.0, true).counts(), CLOSE, "alone it is floored");
        // And caps the sum: what is past the ceiling alone still counts against a loss beside it.
        assertEquals(35.0, SheetMath.counted(alone(45.0, 40.0).beside(List.of(new Share("EveryType", -10.0))), 0.0, 0.0,
                true).counts(), CLOSE);

        // A ceiling of the stat's own holds the stat, and never what is added to it.
        Counted own = SheetMath.counted(alone(15.0, 100.0).aloneAtMost(10.0).beside(everyType), 0.0, 0.0, true);
        assertEquals(40.0, own.counts(), CLOSE);
        assertTrue(own.capped(), "more of the stat adds nothing");

        assertEquals(25.0, SheetMath.counted(Hold.of(5.0, false).within(NO_FLOOR, 40.0).beside(everyType), 0.0, 25.0,
                true).counts(), CLOSE, "a switch that is off keeps what is beside it off too");
    }
    @Test
    void aConditionalStatThatDoesNotHoldWaitsAndCountsNothing() {
        List<StatContribution> rows = List.of(StatContribution.of("a:grant", 20.0, How.ADDS),
                StatContribution.of("b:effect", 10.0, How.ADDS).lasting(4.0),
                StatContribution.of("c:act", 5.0, How.ADDS).standing(State.ON_ACT, false));
        assertEquals(rows, SheetMath.standing(rows, null), "no conditional stat");
        assertEquals(rows, SheetMath.standing(rows, new Standing(1.0, List.of(), 0.0)), "one that holds");

        List<StatContribution> waiting = SheetMath.standing(rows, new Standing(0.0, List.of(), 3.0));
        assertEquals(List.of(State.WAITING, State.WAITING, State.ON_ACT),
                waiting.stream().map(StatContribution::state).toList());
        assertEquals(3.0, waiting.get(0).holdSeconds(), CLOSE);
        assertEquals(4.0, waiting.get(1).secondsLeft(), CLOSE);
        double total = SheetMath.fold(0.0, rows);
        assertEquals(total, SheetMath.fold(0.0, waiting), CLOSE, "the game keeps it on the stat, so the rows still add up");

        // Its reader takes its value times its standing: nothing.
        Counted counted = SheetMath.counted(alone(total * 0.0, 40.0), 0.0, 0.0, false);
        assertEquals(0.0, counted.counts(), CLOSE);
        assertFalse(counted.capped());
    }

    private static Hold alone(double points, @Nullable Double ceiling) {
        return Hold.of(points, true).within(NO_FLOOR, ceiling);
    }
}
