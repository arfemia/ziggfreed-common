package com.ziggfreed.common.cast;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.builtin.beam.AttachedBeam;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * Where a player's own line hangs, as the game's beam record holds it. Started at a fixed point under the eye it
 * filled the screen in first person (seen on a client, Dec 22), so its near end is the hand and is thin.
 */
class DrawnLinesTest {

    @Test
    void aPlayersLineHangsOnTheHandAndIsThinThere() {
        Ref<EntityStore> shooter = new Ref<>((Store<EntityStore>) null, 0);
        AttachedBeam beam = DrawnLines.toHand(3, 0.4f, shooter);

        assertEquals(3, beam.beamIndex());
        assertSame(shooter, beam.targetEntity(), "the near end follows the shooter");
        assertEquals("R-Attachment", beam.targetNode(), "and sits on the hand, never at the eye or the feet");
        assertNull(beam.targetPosition(), "a beam takes one of the two targets");
        assertNull(beam.sourceNode(), "the far end is the spawned entity's own place");
        assertEquals(0.4f, beam.sourceScale(), "the far end has the authored width");
        assertTrue(beam.targetScale() > 0.0f && beam.targetScale() < beam.sourceScale(), "the hand end is thinner");
    }

    /** The far end is the wide one, so a player's line that ends in their face is the same fault again. */
    @Test
    void aPlayersLineTooShortForItsWidthIsNotDrawn() {
        double least = DrawnLines.leastFromPlayer(0.4f);
        Vector3d chest = new Vector3d(0.0, 1.2, 0.0);

        assertNull(DrawnLines.nearestHeld(new Vector3d(0.0, 1.6, 0.0), chest, least, p -> true), "at the eye");
        assertNull(DrawnLines.nearestHeld(new Vector3d(0.0, 1.2, least - 0.1), chest, least, p -> true));
        Vector3d far = new Vector3d(0.0, 1.2, least + 0.1);
        assertEquals(far, DrawnLines.nearestHeld(far, chest, least, p -> true));
        assertTrue(DrawnLines.leastFromPlayer(1.5f) > least, "a wider line needs more room");
        assertTrue(DrawnLines.leastFromPlayer(0.01f) > 0.5, "a thin one still has to end past the hand");
    }

    /** An entity where no section is loaded makes the engine warn and load one, so the line is cut back instead. */
    @Test
    void aLineIsCutBackToTheNearestPointTheWorldHolds() {
        Vector3d chest = new Vector3d(0.0, 1.2, 0.0);
        Vector3d far = new Vector3d(30.0, 1.2, 0.0);

        Vector3d cut = DrawnLines.nearestHeld(far, chest, 1.5, p -> p.x < 20.0);
        assertNotNull(cut);
        assertTrue(cut.x < 20.0 && cut.x >= 18.9, "the last point that holds, within a block: " + cut);
        assertEquals(1.2, cut.y, 1.0e-9, "still on the line");
        assertNull(DrawnLines.nearestHeld(far, chest, 1.5, p -> p.x < 1.0), "too little of it left");
        assertNull(DrawnLines.nearestHeld(far, chest, 1.5, p -> false));
        assertNull(DrawnLines.nearestHeld(chest, chest, 0.0, p -> false), "nowhere to cut back to");
        assertEquals(chest, DrawnLines.nearestHeld(chest, chest, 0.0, p -> true));
    }
}
