package com.ziggfreed.common.reputation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** The Reputations form's kill-amount lift: a write puts every row back whole, only its amount changed. */
class ReputationOwnerFormTest {

    private static final JsonObject ENTRY = JsonParser.parseString("""
            { "Kills": [ { "NPCGroups": ["Wolves", "Bears"], "Amount": 5 },
                         { "NPCGroups": ["Bandits"], "Amount": -3, "Season": "Hallows_Eve" } ] }
            """).getAsJsonObject();

    @Test
    void theRowsReadAsGroupsAndAmount() {
        assertEquals(List.of("Wolves+Bears=5", "Bandits=-3"), ReputationOwnerForm.amountWords(ENTRY));
    }

    @Test
    void aWriteKeepsEveryOtherLeafOfEachRow() {
        Map<String, Object> out = ReputationOwnerForm.lowerAmounts(List.of("Wolves+Bears=8", "Bandits=-3"), ENTRY);
        List<?> rows = (List<?>) out.get("Kills");
        Map<?, ?> second = (Map<?, ?>) rows.get(1);
        assertEquals(8, ((Map<?, ?>) rows.get(0)).get("Amount"));
        assertEquals("Hallows_Eve", second.get("Season"));
        assertEquals(List.of("Bandits"), second.get("NPCGroups"));
    }

    @Test
    void aResetTakesTheOwnersListOut() {
        Map<String, Object> out = ReputationOwnerForm.lowerAmounts(null, ENTRY);
        assertEquals(List.of("Kills"), List.copyOf(out.keySet()));
        assertEquals(null, out.get("Kills"));
    }

    @Test
    void aListOfAnotherLengthOrANonNumberIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> ReputationOwnerForm.lowerAmounts(List.of("Wolves=1"), ENTRY));
        assertThrows(IllegalArgumentException.class,
                () -> ReputationOwnerForm.lowerAmounts(List.of("Wolves=x", "Bandits=1"), ENTRY));
    }
}
