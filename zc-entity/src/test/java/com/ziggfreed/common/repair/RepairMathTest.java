package com.ziggfreed.common.repair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RepairMathTest {

    @Test
    void keepCutsTheTollAndNeverRaisesIt() {
        assertEquals(0.1, RepairMath.penaltyFor(0.1, 0.0), 1e-9);
        assertEquals(0.05, RepairMath.penaltyFor(0.1, 50.0), 1e-9);
        assertEquals(0.0, RepairMath.penaltyFor(0.1, 250.0), 1e-9);
        assertEquals(0.1, RepairMath.penaltyFor(0.1, -40.0), 1e-9);
        assertEquals(0.0, RepairMath.penaltyFor(-1.0, 10.0), 1e-9);
    }

    @Test
    void spareIsAChanceHeldBetweenNeverAndAlways() {
        assertFalse(RepairMath.spared(0.0, 0.0));
        assertFalse(RepairMath.spared(-5.0, 0.0));
        assertTrue(RepairMath.spared(10.0, 0.099));
        assertFalse(RepairMath.spared(10.0, 0.1));
        assertTrue(RepairMath.spared(500.0, 0.999));
    }
}
