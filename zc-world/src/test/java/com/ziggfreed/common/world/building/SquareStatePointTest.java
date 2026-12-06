package com.ziggfreed.common.world.building;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.joml.Vector3i;
import org.junit.jupiter.api.Test;

/** The point mirror's pure layout: eight-way symmetry round a point, level, within reach, never the block itself. */
class SquareStatePointTest {

    private static final Vector3i CENTRE = new Vector3i(10, 64, 20);

    @Test
    void aBlockOffTheAxesGetsSevenCopiesAndAllEightPlacesAreDistinct() {
        Vector3i cell = new Vector3i(13, 65, 21);
        List<Vector3i> copies = SquareState.pointMirrored(cell, CENTRE, 16);
        assertEquals(7, copies.size());
        Set<Vector3i> all = new HashSet<>(copies);
        all.add(cell);
        assertEquals(8, all.size());
        for (Vector3i copy : copies) {
            assertEquals(65, copy.y, "a copy is level with the block placed");
        }
        assertTrue(all.contains(new Vector3i(7, 65, 19)), "the opposite side");
        assertTrue(all.contains(new Vector3i(11, 65, 23)), "the diagonal flip");
    }

    @Test
    void aBlockOnAnAxisOrDiagonalSharesPlacesAndListsEachOnce() {
        assertEquals(3, SquareState.pointMirrored(new Vector3i(13, 64, 20), CENTRE, 16).size());
        assertEquals(3, SquareState.pointMirrored(new Vector3i(13, 64, 23), CENTRE, 16).size());
    }

    @Test
    void theCentreItselfAndAnythingPastReachGetNothing() {
        assertTrue(SquareState.pointMirrored(CENTRE, CENTRE, 16).isEmpty());
        assertTrue(SquareState.pointMirrored(new Vector3i(27, 64, 20), CENTRE, 16).isEmpty());
        assertFalse(SquareState.pointMirrored(new Vector3i(26, 64, 20), CENTRE, 16).isEmpty());
    }
}
