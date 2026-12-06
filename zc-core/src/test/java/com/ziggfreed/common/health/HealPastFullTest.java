package com.ziggfreed.common.health;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * The part of a heal past full (the HealPastFull moment's amount) is what the heal carried less the room it found, so
 * the two halves always add up to the heal. It guards the bug a talent answering "a heal at full health" had: a heal
 * that fits is no moment, one at full health is all past full, one that half fits is half past full.
 */
class HealPastFullTest {

    private static final float EPSILON = 1.0e-4f;

    @Test
    void theRoomAndThePartPastFullAddUpToTheHeal() {
        assertEquals(0f, HealthUtil.pastFullOf(50f, 100f, 30f), EPSILON, "a heal that fits goes nowhere past full");
        assertEquals(30f, HealthUtil.pastFullOf(100f, 100f, 30f), EPSILON, "at full health all of it is past full");
        assertEquals(20f, HealthUtil.pastFullOf(90f, 100f, 30f), EPSILON, "the room first, the rest past full");
        assertEquals(30f, HealthUtil.roomFor(70f, 100f, 30f) + HealthUtil.pastFullOf(70f, 100f, 30f), EPSILON);
        assertEquals(30f, HealthUtil.roomFor(85f, 100f, 30f) + HealthUtil.pastFullOf(85f, 100f, 30f), EPSILON);
    }

    @Test
    void noHealOrAnUnreadableTargetIsNothingPastFull() {
        assertEquals(0f, HealthUtil.pastFullOf(100f, 100f, 0f), EPSILON);
        assertEquals(0f, HealthUtil.pastFullOf(100f, 100f, -5f), EPSILON);
        assertEquals(0f, HealthUtil.pastFullOf(Float.NaN, 100f, 30f), EPSILON);
        assertEquals(0f, HealthUtil.pastFullOf(100f, Float.NaN, 30f), EPSILON);
    }
}
