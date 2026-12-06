package com.ziggfreed.common.proc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * The Counters form's stack-amount words: only an amount changes, the row's conditions are kept, a stat or a count that
 * does not match the pack's rows is refused, and words that read as the pack's own take the owner's list out.
 */
class CounterOwnerFormTest {

    private static JsonObject entry(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    private static final String PACK = "{\"PerStack\":[{\"Stat\":\"DamageDealt\",\"Amount\":2.0,"
            + "\"While\":[{\"Id\":\"ZigHolding\"}]},{\"Stat\":\"Speed\",\"Amount\":1.0}]}";

    @Test
    void anAmountChangesAndTheConditionsStay() {
        Map<String, Object> out = CounterOwnerForm.lower(List.of("DamageDealt=3", "Speed=1"), entry(PACK), entry(PACK));
        List<?> rows = (List<?>) out.get("PerStack");
        Map<?, ?> first = (Map<?, ?>) rows.get(0);
        assertEquals(3.0, first.get("Amount"));
        assertTrue(first.containsKey("While"));
    }

    @Test
    void wordsLikeThePacksTakeTheOwnersListOut() {
        Map<String, Object> out = CounterOwnerForm.lower(List.of("DamageDealt=2", "Speed=1"), entry(PACK), entry(PACK));
        assertTrue(out.containsKey("PerStack"));
        assertNull(out.get("PerStack"));
    }

    @Test
    void anotherStatOrALengthIsRefused() {
        assertThrows(IllegalArgumentException.class,
                () -> CounterOwnerForm.lower(List.of("Armor=3", "Speed=1"), entry(PACK), entry(PACK)));
        assertThrows(IllegalArgumentException.class,
                () -> CounterOwnerForm.lower(List.of("DamageDealt=3"), entry(PACK), entry(PACK)));
    }
}
