package com.ziggfreed.common.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;

/**
 * The drop probe's walk over a fake strip of ground (each column x a stack of solid cells up to its top, the same for
 * every z), the player standing on column 0 facing +x: a cliff deep enough is found at its rim with its true depth,
 * a slope or a shallow step is followed and never read as a fall, a wall ahead ends the walk, and the reach bounds it.
 */
class DropAheadTest {

    private static final int SOLID = 1;
    private static final int BOTTOM = 30;

    /** Ground whose column x is solid from {@link #BOTTOM} up to {@code tops[x]}; columns past the array are flat. */
    private static final class Strip {
        final Map<Integer, Integer> tops = new HashMap<>();
        final Set<Long> extra = new HashSet<>();

        Strip top(int x, int y) {
            tops.put(x, y);
            return this;
        }

        Strip block(int x, int y) {
            extra.add(((long) x << 32) | (y & 0xFFFFFFFFL));
            return this;
        }

        int at(int x, int y, int z) {
            int top = tops.getOrDefault(x, 63);
            if ((y >= BOTTOM && y <= top) || extra.contains(((long) x << 32) | (y & 0xFFFFFFFFL))) {
                return SOLID;
            }
            return BlockType.EMPTY_ID;
        }
    }

    private static DropAhead.Drop probe(@Nonnull Strip strip, double reach, int min) {
        return DropAhead.find(strip::at, id -> id == SOLID, 0.5, 64.0, 0.5, 1.0, 0.0, reach, min);
    }

    @Test
    void aCliffDeepEnoughIsFoundAtItsRim_withItsTrueDepth() {
        Strip strip = new Strip().top(3, 55).top(4, 55).top(5, 55);
        DropAhead.Drop drop = probe(strip, 4.0, 5);
        assertNotNull(drop);
        assertEquals(3, drop.x(), "the first column past the edge");
        assertEquals(64, drop.y(), "the rim sits at the walker's level");
        assertEquals(8, drop.depth(), "cells 63 down to 56 are open");
        assertNull(probe(strip, 2.0, 5), "a cliff past the reach is not ahead");
        assertNull(probe(strip, 4.0, 9), "a fall shallower than asked does not count");
    }

    @Test
    void aSlopeOrAShallowStepIsFollowed_neverReadAsAFall() {
        Strip slope = new Strip();
        for (int x = 1; x <= 9; x++) {
            slope.top(x, 63 - x);
        }
        assertNull(probe(slope, 10.0, 2), "one block down at a time is walking, not falling");

        Strip stepThenCliff = new Strip().top(2, 61).top(3, 61).top(4, 55).top(5, 55);
        DropAhead.Drop drop = probe(stepThenCliff, 6.0, 5);
        assertNotNull(drop);
        assertEquals(4, drop.x());
        assertEquals(62, drop.y(), "measured from the level the walker stepped down to");
        assertEquals(6, drop.depth());
    }

    @Test
    void aStepUpRaisesTheWalker_andAWallEndsTheWalk() {
        Strip stepUp = new Strip().top(2, 64).top(3, 64).top(4, 56);
        DropAhead.Drop drop = probe(stepUp, 6.0, 5);
        assertNotNull(drop);
        assertEquals(65, drop.y(), "one block up, then the fall is measured from there");

        Strip wall = new Strip().block(2, 64).block(2, 65).top(3, 50);
        assertNull(probe(wall, 6.0, 5), "the ground past a wall is not ahead of anyone");
    }

    @Test
    void noFacingOrNoReachFindsNothing() {
        Strip strip = new Strip().top(1, 40);
        assertNull(DropAhead.find(strip::at, id -> id == SOLID, 0.5, 64.0, 0.5, 0.0, 0.0, 4.0, 5));
        assertNull(probe(strip, 0.0, 5));
    }
}
