package com.ziggfreed.common.proc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The pure parts of two proc fields a gathering talent rides: a wait on a world's game clock (kept per world, cut as a
 * real-time wait is) and a proc's {@code Match} over a moment's subject by name pattern. No balance number is pinned:
 * every figure here is the test's own.
 */
class ProcMomentEdgesTest {

    private static final long HOUR = ProcCooldowns.GAME_HOUR_MILLIS;

    @AfterEach
    void clear() {
        ProcCooldowns.clear();
    }

    @Test
    void aGameClockWaitIsCutAsARealOneIs_andNoWaitIsNoWait() {
        assertEquals(24 * HOUR, ProcCooldowns.gameReadyAt(0L, 24.0, 0.0, 50.0));
        assertEquals(12 * HOUR, ProcCooldowns.gameReadyAt(0L, 24.0, 90.0, 50.0), "held to the cut's ceiling");
        assertEquals(5L, ProcCooldowns.gameReadyAt(5L, 0.0, 0.0, 50.0));
        assertEquals(5L, ProcCooldowns.gameReadyAt(5L, Double.NaN, 0.0, 50.0));
    }

    @Test
    void aGameClockWaitIsKeptPerWorld_andAnUnreadableClockNeverHoldsAProcBack() {
        UUID holder = UUID.randomUUID();
        ProcCooldowns.stampGame(holder, "dawn", null, "overworld", 0L, 1.0, 0.0, 50.0);
        assertFalse(ProcCooldowns.gameReady(holder, "dawn", null, "overworld", HOUR - 1));
        assertTrue(ProcCooldowns.gameReady(holder, "dawn", null, "overworld", HOUR));
        assertTrue(ProcCooldowns.gameReady(holder, "dawn", null, "instance", 0L), "another world keeps its own clock");
        assertTrue(ProcCooldowns.gameReady(holder, "dawn", null, null, null), "no clock to read: ready");
        ProcCooldowns.stampGame(holder, "dusk", null, null, null, 1.0, 0.0, 50.0);
        assertTrue(ProcCooldowns.gameReady(holder, "dusk", null, "overworld", 0L), "a wait never stamped is no wait");
    }

    @Test
    void aMatchCoversItsSubjectByNamePattern_andAMomentNamingNothingNeverPasses() {
        ProcAsset proc = new ProcAsset();
        proc.match = new String[] {"Ore_Iron_*", "Rock_Gem_Ruby"};
        assertTrue(proc.matchesSubject("Ore_Iron_Stone"));
        assertTrue(proc.matchesSubject("rock_gem_ruby"), "any case");
        assertFalse(proc.matchesSubject("Ore_Copper_Stone"));
        assertFalse(proc.matchesSubject(null), "a moment naming nothing never runs a proc that asks");
        assertTrue(new ProcAsset().matchesSubject(null), "no Match asks nothing");
    }
}
