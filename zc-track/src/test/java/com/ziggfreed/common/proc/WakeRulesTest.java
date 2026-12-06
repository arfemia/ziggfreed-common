package com.ziggfreed.common.proc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

class WakeRulesTest {

    @Test
    void aNightAcrossMidnightIsOneNight() {
        assertEquals(WakeRules.nightOf(LocalDateTime.of(2026, 3, 1, 22, 0)),
                WakeRules.nightOf(LocalDateTime.of(2026, 3, 2, 4, 30)));
        assertTrue(WakeRules.nightOf(LocalDateTime.of(2026, 3, 2, 22, 0))
                != WakeRules.nightOf(LocalDateTime.of(2026, 3, 1, 22, 0)));
    }

    @Test
    void aQuickLieDownAndADaytimeLieDoNotCountButASleptNightAlwaysDoes() {
        assertEquals(-1.0, WakeRules.countedSeconds(false, true, 5.0, 60.0));
        assertEquals(-1.0, WakeRules.countedSeconds(false, false, 600.0, 60.0));
        assertEquals(75.0, WakeRules.countedSeconds(false, true, 75.0, 60.0));
        assertEquals(WakeRules.SLEPT_NIGHT_SECONDS, WakeRules.countedSeconds(true, true, 8.0, 60.0));
    }
}
