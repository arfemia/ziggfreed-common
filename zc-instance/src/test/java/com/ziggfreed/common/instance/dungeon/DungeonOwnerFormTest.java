package com.ziggfreed.common.instance.dungeon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** The Dungeons form's entry-cost lift: the items stand whole, a word at a time, and a bad word writes nothing. */
class DungeonOwnerFormTest {

    @Test
    void theItemsReadAsWordsAndWriteBackWhole() {
        JsonObject entry = JsonParser.parseString(
                "{ \"EntryCost\": { \"Items\": [ { \"Item\": \"Ingredient_Bar_Gold\", \"Count\": 2 } ] } }")
                .getAsJsonObject();
        assertEquals(List.of("Ingredient_Bar_Gold=2"), DungeonOwnerForm.itemWords(entry));
        Map<String, Object> out = DungeonOwnerForm.lowerItems(List.of("Ingredient_Bar_Gold=3", "Rock_Gem_Ruby"));
        List<?> rows = (List<?>) out.get("EntryCost.Items");
        assertEquals(2, rows.size());
        assertEquals(3, ((Map<?, ?>) rows.get(0)).get("Count"));
        assertEquals(1, ((Map<?, ?>) rows.get(1)).get("Count"));
    }

    @Test
    void aResetTakesTheOwnersListOut() {
        assertEquals(List.of("EntryCost.Items"), List.copyOf(DungeonOwnerForm.lowerItems(null).keySet()));
    }

    @Test
    void aWordThatDoesNotReadIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> DungeonOwnerForm.lowerItems(List.of("Gold=0")));
        assertThrows(IllegalArgumentException.class, () -> DungeonOwnerForm.lowerItems(List.of("Gold=two")));
        assertThrows(IllegalArgumentException.class, () -> DungeonOwnerForm.lowerItems(List.of("=2")));
    }
}
