package com.ziggfreed.common.ui.hud.statbar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.ziggfreed.common.owner.OwnerLift;

/**
 * A bar's {@code ShowWhen} gate stays the pack's: the one number an owner tunes is the percent in its stat condition,
 * found wherever the gate nests it, and a write puts the gate back with that number changed and nothing else; a bar
 * with no such condition refuses a write, and a value equal to the pack's takes the owner's gate out.
 */
class ShowWhenLiftTest {

    private static final String GATE = "{ \"ShowWhen\": { \"AnyOf\": [ { \"Factors\": [ { \"Factor\": \"a:b\", \"Min\": 1 } ] },"
            + " { \"Factors\": [ { \"Factor\": \"hytale:stat_percent\", \"Param\": \"Energy\", \"Max\": 99.5 } ] } ] } }";

    private static OwnerLift.Entry entry(String inForce, String below) {
        return new OwnerLift.Entry(new JsonObject(), JsonParser.parseString(inForce).getAsJsonObject(),
                JsonParser.parseString(below).getAsJsonObject());
    }

    @Test
    void theNestedPercentIsReadAsAPlainPath() {
        JsonObject bar = JsonParser.parseString(GATE).getAsJsonObject();
        new ShowWhenLift().lift(bar);
        assertEquals(99.5, bar.get(ShowWhenLift.PATH).getAsDouble());
    }

    @Test
    void aGateWithNoStatPercentShowsNothingAndRefusesAWrite() {
        JsonObject bar = JsonParser.parseString("{ \"ShowWhen\": { \"Factors\": [ { \"Factor\": \"a:b\", \"Min\": 1 } ] } }")
                .getAsJsonObject();
        new ShowWhenLift().lift(bar);
        assertNull(bar.get(ShowWhenLift.PATH));
        OwnerLift.Entry same = entry(bar.toString(), "{}");
        assertThrows(IllegalArgumentException.class, () -> new ShowWhenLift().lower(ShowWhenLift.PATH, "50", same));
    }

    @Test
    @SuppressWarnings("unchecked")
    void aWriteChangesOnlyThatNumber() {
        OwnerLift.Entry entry = entry(GATE, "{}");
        Map<String, Object> out = new ShowWhenLift().lower(ShowWhenLift.PATH, "80", entry);
        Map<String, Object> gate = (Map<String, Object>) out.get("ShowWhen");
        List<Object> rows = (List<Object>) gate.get("AnyOf");
        assertEquals(2, rows.size());
        Map<String, Object> second = (Map<String, Object>) ((List<Object>) ((Map<String, Object>) rows.get(1)).get("Factors"))
                .get(0);
        assertEquals(80.0, ((Number) second.get("Max")).doubleValue());
        assertEquals("Energy", second.get("Param"));
    }

    @Test
    void theValueTheBelowGateHasAndABlankTakeTheOwnersGateOut() {
        OwnerLift.Entry entry = entry(GATE, GATE);
        assertTrue(new ShowWhenLift().lower(ShowWhenLift.PATH, "99.5", entry).containsKey("ShowWhen"));
        assertNull(new ShowWhenLift().lower(ShowWhenLift.PATH, "99.5", entry).get("ShowWhen"));
        assertNull(new ShowWhenLift().lower(ShowWhenLift.PATH, "", entry).get("ShowWhen"));
        assertThrows(IllegalArgumentException.class, () -> new ShowWhenLift().lower(ShowWhenLift.PATH, "120", entry));
    }
}
