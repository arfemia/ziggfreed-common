package com.ziggfreed.common.owner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.codec.Codec;
import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.OwnerEntryStore;
import com.ziggfreed.common.util.JsonOverrideWriter;

/**
 * The two lifts every owner form over a pack's keys reads through: a map keyed by ids with underscores (a price's
 * currencies) read under keys of letters and digits and written back under the file's own key, which a form's own
 * path could never spell (a Life Essence price on a form once saved nothing, its path refused at the writer); and a
 * map of a pack's own keys read as words, a word equal to the packs' writing nothing.
 */
class OwnerLiftsTest {

    @Test
    void aCurrencyReadsWithoutItsUnderscoresAndIsWrittenUnderItsOwnId() {
        OwnerLift lift = OwnerLifts.respelled("Cost.Currencies", () -> List.of("Your_Second_Coin"));
        JsonObject entry = json("{ \"Cost\": { \"Currencies\": { \"Your_Coin\": 250 } } }");
        lift.lift(entry);
        assertEquals(250, entry.getAsJsonObject("Cost").getAsJsonObject("Currencies").get("YourCoin").getAsInt(),
                "the form's path names the currency without its underscores");

        OwnerLift.Entry write = new OwnerLift.Entry(new JsonObject(),
                json("{ \"Cost\": { \"Currencies\": { \"Your_Coin\": 250 } } }"),
                json("{ \"Cost\": { \"Currencies\": { \"Your_Coin\": 250 } } }"));
        assertTrue(lift.owns("Cost.Currencies.YourCoin"));
        assertFalse(lift.owns("Cost.Items"));
        assertEquals(Map.of("Cost.Currencies.Your_Coin", 300), lift.lower("Cost.Currencies.YourCoin", 300, write),
                "written under the key the entry spells");
        assertEquals(Map.of("Cost.Currencies.Your_Second_Coin", 5),
                lift.lower("Cost.Currencies.yoursecondcoin", 5, write),
                "a currency the entry never names is found among the loaded ones, any case");
        assertTrue(AbstractKeyedAssetConfig.isOwnerFileLeafPath("Cost.Currencies.Your_Coin")
                && !AbstractKeyedAssetConfig.isOwnerLeafPath("Cost.Currencies.Your_Coin"),
                "the entry writer takes the file's spelling while a form's own path stays letters and digits");
        assertFalse(AbstractKeyedAssetConfig.isOwnerFileLeafPath("$Comment.Your_Coin"), "never a reserved key");
    }

    @Test
    void aMapOfAPacksKeysReadsAsWordsAndWritesOnlyWhatDiffers() {
        OwnerLift lift = OwnerLifts.mapWords("KindList", "Kinds", "Max");
        JsonObject below = json("{ \"Kinds\": { \"Weapon\": { \"Max\": 1 }, \"Element\": { \"Max\": 2 } } }");
        JsonObject read = below.deepCopy();
        lift.lift(read);
        assertEquals("[\"Weapon=1\",\"Element=2\"]", read.get("KindList").toString());

        OwnerLift.Entry write = new OwnerLift.Entry(json("{ \"Kinds\": { \"Element\": { \"Max\": 3 } } }"),
                below, below);
        Map<String, Object> leaves = lift.lower("KindList", Arrays.asList("weapon=2", "Element=2"), write);
        assertEquals(2, leaves.get("Kinds.Weapon.Max"), "a changed word lands under the file's own key, a whole number");
        assertTrue(leaves.containsKey("Kinds.Element.Max") && leaves.get("Kinds.Element.Max") == null,
                "a word equal to the packs' takes the owner's word out");
        assertThrows(IllegalArgumentException.class, () -> lift.lower("KindList", List.of("Weapon=1.5"), write),
                "a decimal over a whole-number value refuses the write");
        assertThrows(IllegalArgumentException.class, () -> lift.lower("KindList", List.of("Weapon"), write),
                "a word that is not a key and a value refuses the write");
        Map<String, Object> reset = lift.lower("KindList", null, write);
        assertTrue(reset.containsKey("Kinds.Element.Max"), "a Reset takes out what the owner wrote");
        assertNull(reset.get("Kinds.Element.Max"));
    }

    /**
     * A key the file spells with hyphens (an achievement's criterion, {@code kill-entity}) is read as a word and written
     * back under its own spelling, which the entry writer takes; a {@code $} note inside the map is never a word, so a
     * hand-written file carrying one still saves.
     */
    @Test
    void aHyphenatedKeyIsWrittenUnderItsOwnSpellingAndANoteInsideTheMapIsNoWord() {
        OwnerLift lift = OwnerLifts.mapWords("CriteriaList", "Criteria", "Amount");
        JsonObject below = json("{ \"Criteria\": { \"kill-entity\": { \"Amount\": 10 } } }");
        OwnerLift.Entry write = new OwnerLift.Entry(
                json("{ \"Criteria\": { \"$Comment\": \"why\", \"kill-entity\": { \"Amount\": 20 } } }"), below, below);
        JsonObject read = write.owner().deepCopy();
        lift.lift(read);
        assertEquals("[\"kill-entity=20\"]", read.get("CriteriaList").toString(), "the note is no word");
        Map<String, Object> leaves = lift.lower("CriteriaList", List.of("kill-entity=25"), write);
        assertEquals(Map.of("Criteria.kill-entity.Amount", 25), leaves,
                "written under the file's own key, and the note is never touched");
        assertTrue(leaves.keySet().stream().allMatch(AbstractKeyedAssetConfig::isOwnerFileLeafPath),
                "every leaf is one the entry writer takes");
        assertEquals("killentity", OwnerLifts.spelling("kill-entity"),
                "a form names a hyphenated key without its hyphens");
    }

    /** An owner FOLDER (one file per entry): a Reset of a word list takes the owner's keys out of that entry's file. */
    @Test
    void aResetOverAnOwnerFolderTakesTheOwnersKeysOutOfTheEntrysFile(@TempDir Path dir)
            throws IOException {
        Files.writeString(dir.resolve("Q1.json"),
                "{ \"Enabled\": false, \"Objectives\": { \"kill\": { \"Amount\": 10 } } }");
        OwnerEntryStore<String> store = new OwnerEntryStore<>() {
            @Override
            public Map<String, String> all() {
                return Map.of("q1", "x");
            }

            @Override
            public String resolve(String id) {
                return "x";
            }

            @Override
            public String resolveBelowOwner(String id) {
                return "x";
            }

            @Override
            public boolean acceptsOwnerEntryId(String id) {
                return true;
            }

            @Override
            public boolean putOwnerLeaves(Path folder, String id, Map<String, Object> leaves) {
                return JsonOverrideWriter.setLeaves(folder.resolve("Q1.json"), leaves);
            }

            @Override
            public boolean removeOwnerEntry(Path folder, String id) {
                return false;
            }
        };
        OwnerFileBinding binding = OwnerLifts.keyedStore("test/folder", () -> dir, store,
                Codec.STRING, () -> { },
                List.of(OwnerLifts.mapWords("ObjectiveAmounts", "Objectives", "Amount")));
        Map<String, Object> reset = new LinkedHashMap<>();
        reset.put("ObjectiveAmounts", null);
        assertTrue(binding.putEntry("q1", reset));
        JsonObject body = json(Files.readString(dir.resolve("Q1.json")));
        assertFalse(body.getAsJsonObject("Objectives").getAsJsonObject("kill").has("Amount"),
                "the owner's amount is taken out");
        assertFalse(body.get("Enabled").getAsBoolean(), "every other leaf of the file stays");
    }

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }
}
