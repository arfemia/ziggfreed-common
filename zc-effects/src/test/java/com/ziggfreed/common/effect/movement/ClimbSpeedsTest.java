package com.ziggfreed.common.effect.movement;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.protocol.MovementSettings;

/**
 * The climb speed's one rule: a bucket held to the floor and the cap, and a base read from the engine's own values,
 * never from what this pass wrote, so a percent applied again (a tick, a copy of the settings) never compounds.
 */
class ClimbSpeedsTest {

    @Test
    void aBucketIsHeldBetweenTheFloorAndTheCap() {
        assertEquals(30, ClimbSpeeds.bucket(30.0, 100.0));
        assertEquals(100, ClimbSpeeds.bucket(250.0, 100.0));
        assertEquals(ClimbSpeeds.FLOOR, ClimbSpeeds.bucket(-400.0, 100.0));
        assertEquals(1.3F, ClimbSpeeds.factor(30), 1e-6F);
    }

    @Test
    void theBaseIsTheEnginesOwnValuesAndNeverWhatThisPassWrote() {
        MovementSettings fresh = settings(0.035F, 0.035F, 0.045F, 0.055F);
        assertArrayEquals(new float[] {0.035F, 0.035F, 0.045F, 0.055F}, ClimbSpeeds.engineValues(fresh, null),
                "nothing written yet: the settings' own values are the base");

        ClimbSpeeds.Applied wrote = new ClimbSpeeds.Applied(fresh, 0.035F, 0.035F, 0.045F, 0.055F, 30);
        float factor = ClimbSpeeds.factor(30);
        fresh.climbSpeed = 0.035F * factor;
        fresh.climbSpeedLateral = 0.035F * factor;
        fresh.climbUpSprintSpeed = 0.045F * factor;
        fresh.climbDownSprintSpeed = 0.055F * factor;
        assertArrayEquals(new float[] {0.035F, 0.035F, 0.045F, 0.055F}, ClimbSpeeds.engineValues(fresh, wrote),
                "the same settings object: the base it scaled from, never the scaled values");

        MovementSettings copy = new MovementSettings(fresh);
        assertArrayEquals(new float[] {0.035F, 0.035F, 0.045F, 0.055F}, ClimbSpeeds.engineValues(copy, wrote),
                "a copy still carrying exactly what was written reads the old base");

        MovementSettings reset = settings(0.05F, 0.04F, 0.06F, 0.07F);
        assertArrayEquals(new float[] {0.05F, 0.04F, 0.06F, 0.07F}, ClimbSpeeds.engineValues(reset, wrote),
                "fresh settings the engine handed over (a new movement config) are the new base");
    }

    private static MovementSettings settings(float climb, float lateral, float up, float down) {
        MovementSettings settings = new MovementSettings();
        settings.climbSpeed = climb;
        settings.climbSpeedLateral = lateral;
        settings.climbUpSprintSpeed = up;
        settings.climbDownSprintSpeed = down;
        return settings;
    }
}
