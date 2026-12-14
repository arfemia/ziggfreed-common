package com.ziggfreed.common.objectives.producer;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * Pins {@link CraftUnits}' rule: how many units one craft event stands for. A recipe with a craft time finished at
 * a bench fires one event per unit, each carrying the whole queued quantity, so it is one unit; every other event is
 * its own quantity, and a quantity of zero or less is still one thing crafted.
 *
 * <p>Mechanics only: no store, no engine, just the rule against fixture inputs.
 */
class CraftUnitsTest {

    @Test
    void aTimedCraftAtABenchIsOneUnitWhateverItsQueuedQuantity() {
        assertEquals(1L, CraftUnits.of(5, 3.0f, true));
        assertEquals(1L, CraftUnits.of(1, 0.5f, true));
        assertEquals(1L, CraftUnits.of(0, 3.0f, true));
    }

    @Test
    void anInstantCraftIsItsWholeBatch() {
        assertEquals(1L, CraftUnits.of(1, 0f, true));
        assertEquals(10L, CraftUnits.of(10, 0f, true));
        assertEquals(10L, CraftUnits.of(10, 0f, false));
    }

    @Test
    void aTimedRecipeCraftedWithNoBenchOpenIsItsWholeBatch() {
        assertEquals(5L, CraftUnits.of(5, 3.0f, false));
    }

    @Test
    void zeroOrNegativeQuantityIsStillOneCrafted() {
        assertEquals(1L, CraftUnits.of(0, 0f, false));
        assertEquals(1L, CraftUnits.of(-1, 0f, true));
        assertEquals(1L, CraftUnits.of(-100, 0f, false));
    }
}
