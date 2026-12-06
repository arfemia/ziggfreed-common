package com.ziggfreed.common.health;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** The pure halves of {@link RegenPauses}: which stats a tag names, and a refill step as an amount a second. */
class RegenPausesTest {

    @Test
    void theTagNamesItsStatsLowerCasedAnyCasing() {
        Map<String, String[]> tags = Map.of("zigregenpause", new String[] {"Mana", " HEALTH ", ""});
        assertEquals(Set.of("mana", "health"), RegenPauses.statsOf(tags));
    }

    @Test
    void otherTagsAndNoTagsPauseNothing() {
        assertTrue(RegenPauses.statsOf(null).isEmpty());
        assertTrue(RegenPauses.statsOf(Map.of("ZigCrit", new String[] {"Mana"})).isEmpty());
    }

    @Test
    void aRefillStepIsItsAmountOverItsInterval() {
        assertEquals(2.0, RegenPauses.perSecond(1.0, 0.5), 1e-9);
        assertEquals(0.0, RegenPauses.perSecond(-1.0, 0.5), 1e-9);
        assertEquals(0.0, RegenPauses.perSecond(1.0, 0.0), 1e-9);
    }
}
