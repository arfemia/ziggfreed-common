package com.ziggfreed.common.effect.ground;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The flat cone a ground zone's blast keeps: ahead is in, behind and wide of it are out. */
class ConeArcTest {

    @Test
    void aPointAheadIsInAndOneBehindIsOut() {
        assertTrue(ConeArc.contains(0, 0, 0, 2, 0, 3, 90));
        assertFalse(ConeArc.contains(0, 0, 0, 2, 0, -3, 90));
    }

    @Test
    void theEdgeOfTheConeIsHalfTheArcOffTheAim() {
        assertTrue(ConeArc.contains(0, 0, 0, 2, 2, 2, 90));
        assertFalse(ConeArc.contains(0, 0, 0, 2, 3, 2, 90));
    }

    @Test
    void aFullTurnOrNoAimKeepsEveryPoint() {
        assertTrue(ConeArc.contains(0, 0, 0, 2, 0, -3, 360));
        assertTrue(ConeArc.contains(0, 0, 0, 0, 5, 5, 60));
    }
}
