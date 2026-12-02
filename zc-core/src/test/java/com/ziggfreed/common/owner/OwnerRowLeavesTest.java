package com.ziggfreed.common.owner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** {@link OwnerRowLeaves}: words out of a list of rows, and a write that changes only the words' numbers. */
class OwnerRowLeavesTest {

    private static final OwnerRowLeaves.Rows ROLLS = new OwnerRowLeaves.Rows() {
        @Override
        public String label(JsonObject row) {
            return "Gem, Ruby";
        }

        @Override
        public List<OwnerRowLeaves.Leaf> leaves(JsonObject row) {
            Double base = row.has("Chance") ? 0.0 : 100.0;
            return List.of(new OwnerRowLeaves.Leaf("Chance", "Chance.Base", OwnerRowLeaves.Kind.NUMBER, base),
                    new OwnerRowLeaves.Leaf("Enabled", "Enabled", OwnerRowLeaves.Kind.SWITCH, Boolean.TRUE),
                    new OwnerRowLeaves.Leaf("First", "Mods.A.0.Amount", OwnerRowLeaves.Kind.NUMBER, null));
        }
    };

    private static JsonObject entry() {
        return JsonParser.parseString("""
                {"Rolls":[{"Chance":{"Base":25,"Factors":[{"Factor":"x"}]},"Grants":{"Items":[{"Item":"A"}]}},
                          {"Grants":{"Items":[{"Item":"B"}]},"Mods":{"A":[{"Amount":0.10000000149011612}]}}]}
                """).getAsJsonObject();
    }

    private static OwnerLift.Entry written(JsonObject below) {
        return new OwnerLift.Entry(new JsonObject(), below, below);
    }

    @Test
    void readsOneWordForEachLeafAWordCanCarry() {
        List<String> words = OwnerRowLeaves.read(entry(), "Rolls", ROLLS);
        assertEquals(List.of("1 Gem Ruby:Chance=25", "1 Gem Ruby:Enabled=on", "2 Gem Ruby:Chance=100",
                "2 Gem Ruby:Enabled=on", "2 Gem Ruby:First=0.1"), words);
    }

    @Test
    void aChangedWordWritesTheWholeListWithOnlyThatLeafChanged() {
        JsonObject below = entry();
        Map<String, Object> out = OwnerRowLeaves.lower(List.of("1:Chance=40", "2:Enabled=off"), "Rolls", ROLLS,
                written(below));
        List<?> rows = (List<?>) out.get("Rolls");
        assertEquals(2, rows.size());
        Map<?, ?> first = (Map<?, ?>) rows.get(0);
        assertEquals(40, ((Number) ((Map<?, ?>) first.get("Chance")).get("Base")).intValue());
        assertTrue(((Map<?, ?>) first.get("Chance")).containsKey("Factors"), "the roll's other leaves stay");
        assertEquals(Boolean.FALSE, ((Map<?, ?>) rows.get(1)).get("Enabled"));
    }

    @Test
    void wordsThatReadAsThePacksTakeTheOwnersListOut() {
        List<String> words = OwnerRowLeaves.read(entry(), "Rolls", ROLLS);
        assertNull(OwnerRowLeaves.lower(words, "Rolls", ROLLS, written(entry())).get("Rolls"));
        assertNull(OwnerRowLeaves.lower(null, "Rolls", ROLLS, written(entry())).get("Rolls"));
    }

    @Test
    void aWholeLeafStaysWholeAndABadWordWritesNothing() {
        assertThrows(IllegalArgumentException.class,
                () -> OwnerRowLeaves.lower(List.of("1:Chance=oops"), "Rolls", ROLLS, written(entry())));
        assertThrows(IllegalArgumentException.class,
                () -> OwnerRowLeaves.lower(List.of("3:Chance=5"), "Rolls", ROLLS, written(entry())));
        assertThrows(IllegalArgumentException.class,
                () -> OwnerRowLeaves.lower(List.of("1:Nope=5"), "Rolls", ROLLS, written(entry())));
        assertThrows(IllegalArgumentException.class,
                () -> OwnerRowLeaves.lower(List.of("1:Enabled=maybe"), "Rolls", ROLLS, written(entry())));
        Map<String, Object> whole = OwnerRowLeaves.lower(List.of("1:Chance=30"), "Rolls", ROLLS, written(entry()));
        Object base = ((Map<?, ?>) ((Map<?, ?>) ((List<?>) whole.get("Rolls")).get(0)).get("Chance")).get("Base");
        assertTrue(base instanceof Integer, "a whole number stays whole: " + base);
        assertThrows(IllegalArgumentException.class,
                () -> OwnerRowLeaves.lower(List.of("1:Chance=30.5"), "Rolls", ROLLS, written(entry())));
    }
}
