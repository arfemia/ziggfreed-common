package com.ziggfreed.common.proc;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Where a standing block goes and how long it stays: the pure parts of the {@code StandBlock} action. */
class StandBlockStepTest {

    @Test
    void theBlockStandsAheadAlongTheFlatHeadingAtTheFeetsLevel() {
        assertArrayEquals(new int[] {10, 64, 6}, StandBlockStep.cellAhead(10.5, 64.0, 5.5, 0.0, 1.0, 1.0));
        assertArrayEquals(new int[] {11, 64, 5}, StandBlockStep.cellAhead(10.5, 64.0, 5.5, 1.0, 0.0, 1.0));
        assertArrayEquals(new int[] {10, 64, 5}, StandBlockStep.cellAhead(10.5, 64.0, 5.5, 0.0, 1.0, 0.0));
    }

    @Test
    void aLookStraightUpOrDownFacesTheDefaultHeading() {
        assertArrayEquals(new int[] {10, 64, 6}, StandBlockStep.cellAhead(10.5, 64.0, 5.5, 0.0, 0.0, 1.0));
    }

    @Test
    void theTimeIsHeldToTheCap() {
        assertEquals(60_000L, StandBlockStep.lifeMs(60.0));
        assertEquals(600_000L, StandBlockStep.lifeMs(99999.0));
        assertEquals(0L, StandBlockStep.lifeMs(-5.0));
    }

    @Test
    void aWallBlockTriesTheCellAheadFirstThenTheOthersAroundTheBearer() {
        java.util.List<int[]> cells = StandBlockStep.candidates(10.5, 64.0, 5.5, 0.0, 1.0, 1.0);
        assertArrayEquals(new int[] {10, 64, 6}, cells.get(0));
        assertEquals(8, cells.size());
    }
}
