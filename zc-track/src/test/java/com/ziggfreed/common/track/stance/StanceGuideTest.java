package com.ziggfreed.common.track.stance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.ziggfreed.common.ui.kit.Tick;

/**
 * The how-to-start steps follow where the player stands: from owning nothing (get a face first), through owning one
 * (hold it), to every open slot holding something (no steps at all); owning only faces of a full kind asks for
 * another kind.
 */
class StanceGuideTest {

    @Test
    void owningNothingStartsAtGettingAFace() {
        StanceGuide guide = StanceGuide.of(0, 0, 0, 1);
        assertTrue(guide.shown());
        assertFalse(guide.started());
        assertFalse(guide.otherKind());
        assertEquals(Tick.CURRENT, guide.learn());
        assertEquals(Tick.AHEAD, guide.hold());
        assertTrue(guide.learning(), "the way on is offered while a face is still to get");
    }

    @Test
    void owningAFaceMovesOnToHoldingIt() {
        StanceGuide guide = StanceGuide.of(1, 0, 0, 1);
        assertTrue(guide.shown());
        assertFalse(guide.started());
        assertEquals(Tick.DONE, guide.learn());
        assertEquals(Tick.CURRENT, guide.hold());
        assertFalse(guide.learning());
    }

    @Test
    void holdingOneWithNoOtherSlotOpenShowsNoSteps() {
        StanceGuide guide = StanceGuide.of(0, 0, 1, 0);
        assertFalse(guide.shown());
        assertFalse(guide.learning());
    }

    @Test
    void everySlotHeldShowsNoSteps() {
        assertFalse(StanceGuide.of(2, 0, 2, 0).shown());
    }

    @Test
    void aSecondSlotOpenWithNothingElseToHoldReadsAsFillingIt() {
        StanceGuide guide = StanceGuide.of(0, 0, 1, 1);
        assertTrue(guide.shown());
        assertTrue(guide.started());
        assertFalse(guide.otherKind());
        assertEquals(Tick.CURRENT, guide.learn());
        assertEquals(Tick.AHEAD, guide.hold());
    }

    @Test
    void owningOnlyFacesOfAFullKindAsksForAnotherKind() {
        StanceGuide guide = StanceGuide.of(0, 1, 1, 1);
        assertTrue(guide.shown());
        assertTrue(guide.otherKind(), "a face of a full kind cannot fill the open slot");
        assertEquals(Tick.CURRENT, guide.learn());
        assertTrue(guide.learning());
    }

    @Test
    void aFaceReadyToHoldNeverAsksForAnotherKind() {
        StanceGuide guide = StanceGuide.of(1, 1, 1, 1);
        assertFalse(guide.otherKind());
        assertEquals(Tick.DONE, guide.learn());
    }
}
