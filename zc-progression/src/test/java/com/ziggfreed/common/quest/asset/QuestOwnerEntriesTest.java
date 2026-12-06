package com.ziggfreed.common.quest.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.ziggfreed.common.progress.asset.RewardAmountLift;

/**
 * The owner form's reads and writes over a quest that its own paths cannot address (R23: logic that would bite a
 * pack's quest silently): the rolling wait is one number of minutes that replaces every unit the pack wrote, a typed
 * wait the codec would not read writes nothing, a reward amount is written as the whole list with every other leaf of
 * each row kept and a renamed row refused, and a quest is written into its own file whatever casing the file has.
 */
class QuestOwnerEntriesTest {

    @Test
    void aWaitIsWrittenAsMinutesOverEveryUnit() {
        Map<String, Object> leaves = QuestOwnerEntries.lowerCooldown("90");
        assertEquals(90, leaves.get("Repeat.Cooldown.Minutes"));
        assertEquals(0, leaves.get("Repeat.Cooldown.Days"));
        assertEquals(0, leaves.get("Repeat.Cooldown.Hours"));
        assertEquals(5, leaves.size());
    }

    @Test
    void aBlankWaitTakesEveryUnitOut() {
        Map<String, Object> leaves = QuestOwnerEntries.lowerCooldown("");
        assertEquals(5, leaves.size());
        assertTrue(leaves.values().stream().allMatch(v -> v == null));
    }

    @Test
    void aWaitThatIsNotWholeMinutesWritesNothing() {
        assertThrows(IllegalArgumentException.class, () -> QuestOwnerEntries.lowerCooldown("1.5"));
        assertThrows(IllegalArgumentException.class, () -> QuestOwnerEntries.lowerCooldown("-3"));
        assertThrows(IllegalArgumentException.class, () -> QuestOwnerEntries.lowerCooldown("soon"));
    }

    @Test
    void aGroupReadsAsItsSummedMinutes() {
        JsonObject group = JsonParser.parseString("{ \"Days\": 1, \"Hours\": 2, \"Minutes\": 5, \"Seconds\": 30 }")
                .getAsJsonObject();
        assertEquals(24 * 60 + 2 * 60 + 5, QuestOwnerEntries.minutesOf(group));
    }

    @Test
    void rewardAmountsReadAsWordsAndWriteBackTheWholeListKeepingEachRow() {
        JsonArray rows = JsonParser.parseString("[ { \"Kind\": \"Item\", \"Params\": { \"Item\": \"Ingredient_Bar_Iron\","
                + " \"Count\": \"5\" } }, { \"Kind\": \"Command\", \"Params\": { \"Line\": \"say hi\" } },"
                + " { \"Kind\": \"Coin\", \"Params\": { \"Id\": \"gold\", \"Amount\": 50 }, \"Requires\": {} } ]")
                .getAsJsonArray();
        List<String> words = RewardAmountLift.words(rows);
        assertEquals(List.of("Item:Ingredient_Bar_Iron=5", "Coin:gold=50"), words);

        JsonArray written = RewardAmountLift.lower(rows, List.of("Item:Ingredient_Bar_Iron=8", "Coin:gold=75"));
        assertEquals(3, written.size());
        assertEquals("8", written.get(0).getAsJsonObject().getAsJsonObject("Params").get("Count").getAsString());
        assertEquals("say hi", written.get(1).getAsJsonObject().getAsJsonObject("Params").get("Line").getAsString());
        assertEquals(75, written.get(2).getAsJsonObject().getAsJsonObject("Params").get("Amount").getAsInt());
        assertTrue(written.get(2).getAsJsonObject().has("Requires"));
        assertEquals("5", rows.get(0).getAsJsonObject().getAsJsonObject("Params").get("Count").getAsString());
    }

    @Test
    void aRenamedOrShortRewardListWritesNothing() {
        JsonArray rows = JsonParser.parseString("[ { \"Kind\": \"Item\", \"Params\": { \"Item\": \"A\", \"Count\": 1 } } ]")
                .getAsJsonArray();
        assertThrows(IllegalArgumentException.class, () -> RewardAmountLift.lower(rows, List.of("Item:B=2")));
        assertThrows(IllegalArgumentException.class, () -> RewardAmountLift.lower(rows, List.of()));
        assertThrows(IllegalArgumentException.class, () -> RewardAmountLift.lower(rows, List.of("Item:A=1.5")));
        assertThrows(IllegalArgumentException.class, () -> RewardAmountLift.lower(rows, List.of("Item:A=-1")));
    }

    @Test
    void aQuestIsWrittenIntoItsOwnFileWhateverTheCasing(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("Gather_Copper.json"), "{ \"Enabled\": true }");
        QuestOwnerEntries entries = QuestOwnerEntries.getInstance();
        assertTrue(entries.putOwnerLeaves(dir, "gather_copper", Map.of("Repeat.MaxCompletions", 3)));
        assertTrue(Files.exists(dir.resolve("Gather_Copper.json")));
        try (var listed = Files.list(dir)) {
            assertEquals(1L, listed.count());
        }
        JsonObject body = JsonParser.parseString(Files.readString(dir.resolve("Gather_Copper.json"))).getAsJsonObject();
        assertTrue(body.get("Enabled").getAsBoolean());
        assertEquals(3, body.getAsJsonObject("Repeat").get("MaxCompletions").getAsInt());

        assertTrue(entries.putOwnerLeaves(dir, "Town_Errand", Map.of("Enabled", false)));
        assertTrue(Files.exists(dir.resolve("town_errand.json")));
    }

    /** A Reset that empties the repeat rule takes the emptied groups out, Repeat itself last: a bare one reads as written. */
    @Test
    void aResetThatEmptiesTheRepeatRuleLeavesNoEmptyGroupBehind(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("Daily_Copper.json");
        Files.writeString(file, "{ \"Enabled\": true, \"Repeat\": { \"Reset\": { \"Times\": 2 },"
                + " \"Cooldown\": { \"Hours\": 4 } } }");
        QuestOwnerEntries entries = QuestOwnerEntries.getInstance();
        Map<String, Object> reset = new LinkedHashMap<>();
        reset.put("Repeat.Reset.Times", null);
        assertTrue(entries.putOwnerLeaves(dir, "Daily_Copper", reset));
        JsonObject body = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        assertFalse(body.getAsJsonObject("Repeat").has("Reset"), "the emptied Reset goes: " + body);
        assertEquals(4, body.getAsJsonObject("Repeat").getAsJsonObject("Cooldown").get("Hours").getAsInt());

        assertTrue(entries.putOwnerLeaves(dir, "Daily_Copper", QuestOwnerEntries.lowerCooldown("")));
        body = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        assertFalse(body.has("Repeat"), "with nothing left in it, Repeat goes too: " + body);
        assertTrue(body.get("Enabled").getAsBoolean(), "and every other leaf stays");
    }
}
