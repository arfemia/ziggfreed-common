package com.ziggfreed.common.track;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * A pick line's {@code @proc:<Proc id>.<Leaf>} word: the number a proc holds at a dotted path, its own top level first,
 * else the first of its actions writing it, a formula read at its Base, so a line quoting a reach or a length follows the
 * proc as an owner retunes it.
 */
class TrackTextProcLeafTest {

    private static final JsonObject PROC = JsonParser.parseString("""
            { "Cooldown": { "Seconds": { "Base": 10 } },
              "Actions": [
                { "Counter": { "Of": "X", "Add": { "Base": 1 } } },
                { "Lead": { "Radius": { "Base": 12, "Factors": [ { "Factor": "f", "Weight": 4 } ] }, "Max": 16 } },
                { "ApplyEffect": { "Effect": "Mark", "Duration": { "Base": 6.5 } } }
              ] }
            """).getAsJsonObject();

    @Test
    void readsTheFirstActionWritingTheLeafAtItsBase() {
        assertEquals(12.0, TrackText.leafNumber(PROC, "Lead.Radius"));
        assertEquals(16.0, TrackText.leafNumber(PROC, "Lead.Max"));
        assertEquals(6.5, TrackText.leafNumber(PROC, "ApplyEffect.Duration"));
    }

    @Test
    void readsTheProcsOwnTopLevelFirst() {
        assertEquals(10.0, TrackText.leafNumber(PROC, "Cooldown.Seconds"));
    }

    @Test
    void answersNothingForALeafNoActionWritesOrThatHoldsNoNumber() {
        assertNull(TrackText.leafNumber(PROC, "Lead.Reach"));
        assertNull(TrackText.leafNumber(PROC, "ApplyEffect.Effect"));
        assertNull(TrackText.leafNumber(null, "Lead.Radius"));
    }
}
