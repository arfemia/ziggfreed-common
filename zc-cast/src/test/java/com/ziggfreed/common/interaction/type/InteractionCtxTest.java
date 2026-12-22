package com.ziggfreed.common.interaction.type;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/**
 * Every {@link InteractionCtx} accessor must degrade to {@code null} on a null context (and, for
 * the position-family accessors, a null ref) rather than throw - no test here may construct a
 * live {@code InteractionContext} (unreachable from a unit JVM).
 */
class InteractionCtxTest {

    @Test
    void everyAccessorDegradesToNullOnNullContext() {
        assertNull(InteractionCtx.buffer(null));
        assertNull(InteractionCtx.firingEntity(null));
        assertNull(InteractionCtx.owner(null));
        assertNull(InteractionCtx.target(null));
        assertNull(InteractionCtx.heldItem(null));
        assertNull(InteractionCtx.world(null));
        assertNull(InteractionCtx.player(null, null));
        assertNull(InteractionCtx.entityId(null, null));
        assertNull(InteractionCtx.position(null, null));
        assertNull(InteractionCtx.eyePosition(null, null, InteractionCtx.DEFAULT_EYE_HEIGHT));
        assertNull(InteractionCtx.lookDirection(null, null));
    }

    @Test
    void positionFamilyDegradesToNullOnNullRefEvenWithoutContext() {
        assertNull(InteractionCtx.position(null, null));
        assertNull(InteractionCtx.eyePosition(null, null, 1.0));
        assertNull(InteractionCtx.eyePosition(null, null));
        assertNull(InteractionCtx.eyeOf(null, null));
        assertNull(InteractionCtx.lookDirection(null, null));
    }

    @Test
    void defaultEyeHeightIsPinned() {
        assertEquals(1.6, InteractionCtx.DEFAULT_EYE_HEIGHT);
    }

    /** Many models give no eye height, and the engine answers 0 for them: a ray must not start at the feet. */
    @Test
    void theEyeFollowsThePoseAndAModelWithoutOneCountsAsStanding() {
        assertEquals(1.2, InteractionCtx.eyeHeight(1.6, 1.2, -0.4, false), "a crouched player looks from the crouch");
        assertEquals(0.5, InteractionCtx.eyeHeight(0.5, 0.5, 0.0, false), "a small creature from its own height");
        assertEquals(InteractionCtx.DEFAULT_EYE_HEIGHT, InteractionCtx.eyeHeight(0.0, 0.0, 0.0, false),
                "no height given");
        assertEquals(InteractionCtx.DEFAULT_EYE_HEIGHT, InteractionCtx.eyeHeight(0.0, -0.4, -0.4, true),
                "none given, in a crouch");
        assertEquals(0.0, InteractionCtx.eyeHeight(0.3, -0.2, -0.5, false), "a pose never goes under the feet");
    }

    /** The engine's own eye height misses a crouch a low ceiling forces, so the ray would start in the ceiling. */
    @Test
    void aForcedCrouchCountsAsACrouchAndIsNeverTakenTwice() {
        assertEquals(1.2, InteractionCtx.eyeHeight(1.6, 1.6, -0.4, true), 1.0e-9, "held down with crouch let go");
        assertEquals(1.2, InteractionCtx.eyeHeight(1.6, 1.2, -0.4, true), 1.0e-9, "held down with crouch pressed");
        assertEquals(0.0, InteractionCtx.eyeHeight(0.3, 0.3, -0.5, true), "never under the feet");
    }
}
