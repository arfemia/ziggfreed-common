package com.ziggfreed.common.track.fusion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * A key bound to a fusion slot names the slot, never the fusion it holds (R1253), so nothing a player or an admin does
 * to the slot's contents unbinds it: fusing another pair there, clearing it, an admin's clear of every slot. Only the
 * key's own unbind lets it go, and a record holding nothing at all is the empty one, saved as nothing.
 */
class HeldFusionsTest {

    private static final String KEY = "your_mod:key_1";

    @Test
    void aKeyNamesTheSlotThroughEveryChangeToWhatTheSlotHolds() {
        HeldFusions bound = HeldFusions.EMPTY.with("your_track/1", "your_leap", "your_strike")
                .withKey(KEY, "Your_Track/1");
        assertEquals("your_track/1", bound.keyed("YOUR_MOD:KEY_1"), "bound, any case");

        HeldFusions refused = bound.with("your_track/1", "your_bolt", "your_ball");
        assertEquals("your_track/1", refused.keyed(KEY), "fusing another pair into the slot keeps the key on it");
        assertEquals(new HeldFusions.Held("your_track/1", "your_bolt", "your_ball"), refused.in("your_track/1"));

        HeldFusions cleared = bound.without("your_track/1");
        assertNull(cleared.in("your_track/1"), "the slot is empty");
        assertEquals("your_track/1", cleared.keyed(KEY), "and its key still names it, casting nothing until refilled");

        HeldFusions wiped = bound.with("your_track/2", "your_a", "your_b").withoutRows();
        assertTrue(wiped.rows().isEmpty(), "an admin's clear empties every slot");
        assertEquals(Map.of(KEY, "your_track/1"), wiped.keys(), "and keeps every key");

        HeldFusions unbound = wiped.withoutKey("Your_Mod:Key_1");
        assertSame(HeldFusions.EMPTY, unbound, "only the key's own unbind lets it go; nothing left is the empty record");
        assertSame(unbound, unbound.withoutKey(KEY), "an unbind of a key naming nothing changes nothing");
    }

    @Test
    void rebindingAKeyMovesItAndBlankKeysOrSlotsAreLeftOut() {
        HeldFusions moved = HeldFusions.EMPTY.withKey(KEY, "your_track/1").withKey(KEY, "your_other/2");
        assertEquals(Map.of(KEY, "your_other/2"), moved.keys(), "a key names one slot, the last bound");

        HeldFusions read = new HeldFusions(List.of(), Map.of(" ", "your_track/1", "your_mod:key_2", " "));
        assertTrue(read.isEmpty(), "a blank key or a blank slot is no binding");
        assertEquals(new HeldFusions(List.of(), Map.of("YOUR_MOD:KEY_1", "Your_Track/1")),
                HeldFusions.EMPTY.withKey(KEY, "your_track/1"), "equal in any case");
    }
}
