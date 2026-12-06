package com.ziggfreed.common.track.asset;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.bson.BsonArray;
import org.junit.jupiter.api.Test;

import com.google.gson.Gson;
import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;

/**
 * The Unlock Levels form's words (a structural gate: a wrong write would pay a row twice, lose its rewards, or freeze
 * rows an update should reach): a row reads as {@code key=levels}, the words parse back by key, a Save writes only the
 * rows a word changed and only their levels, each with its key as its Id (so a keyless row whose lowest level moves
 * keeps its record instead of becoming a new row that pays again), levels put back take out only the owner's levels,
 * and an operator's command change writes that row's rewards alone.
 */
class TrackUnlockFormTest {

    private static final String TRACK = "{ \"Curve\": \"Yours_Curve\", \"Unlocks\": ["
            + " { \"At\": [ 25, 50 ], \"Rewards\": [ { \"Kind\": \"Item\", \"Params\": { \"Item\": \"Yours_Bar\","
            + " \"Count\": \"3\" } } ] },"
            + " { \"Id\": \"Points\", \"Every\": 15, \"Rewards\": [ { \"Kind\": \"Item\", \"Params\": { \"Item\":"
            + " \"Yours_Point\" } } ] },"
            + " { \"Id\": \"Title_500\", \"At\": [ 500 ], \"Auto\": [ { \"Kind\": \"Title\", \"Params\": { \"Title\":"
            + " \"Yours_Title\" } } ] } ] }";

    @Test
    void aRowReadsAsItsKeyAndLevels() throws IOException {
        TrackAsset track = decode(TRACK);
        assertEquals(List.of("at_25=25 50", "points=every 15", "title_500=500"),
                TrackUnlockForm.rowWords(track.unlocks()));
        assertEquals("mix=2 5 every 4", TrackUnlockForm.rowWord("mix", new int[] {5, 2}, 4));
    }

    @Test
    void theWordsParseBackByKey() {
        Map<String, TrackUnlockForm.Levels> parsed = TrackUnlockForm.parse(List.of(" At_25 = 30 60 ",
                "points=every 20", "title_500=", "broken=ten", "=5", "mix=2 every"));
        assertEquals(3, parsed.size(), "a word that does not read is passed over: " + parsed.keySet());
        assertArrayEquals(new int[] {30, 60}, parsed.get("at_25").at(), "the key is matched as a row key is spelt");
        assertEquals(20, parsed.get("points").every());
        assertEquals(0, parsed.get("title_500").at().length, "nothing after the equals sign pays at no level");
    }

    @Test
    void aSaveWritesOnlyTheRowsWhoseLevelsChangedAndOnlyTheirLevels() throws IOException {
        TrackAsset track = decode(TRACK);
        Map<String, TrackUnlockForm.Levels> below = TrackUnlockForm.levelsByKey(track);
        List<Map<String, Object>> written = TrackUnlockForm.levelsWritten(List.of(),
                TrackUnlockForm.parse(TrackUnlockForm.rowWords(track.unlocks())), below, below.keySet());
        assertTrue(written.isEmpty(), "a Save that changes nothing writes nothing: " + written);

        List<String> words = new ArrayList<>(TrackUnlockForm.rowWords(track.unlocks()));
        words.set(0, "at_25=30 60");
        written = TrackUnlockForm.levelsWritten(List.of(), TrackUnlockForm.parse(words), below, below.keySet());
        assertEquals(1, written.size(), "only the row a word changed: " + written);
        Map<String, Object> moved = written.get(0);
        assertEquals("at_25", moved.get("Id"), "the keyless row keeps its key as its Id, so its record stands");
        assertEquals(List.of(30, 60), moved.get("At"));
        assertFalse(moved.containsKey("Rewards"), "what it pays is not copied in: the packs' rewards still reach it");

        TrackAsset reread = decodeOver(new Gson().toJson(Map.of("Unlocks", written)), track);
        assertEquals("at_25", reread.unlocks().get(0).key(), "the moved row reads under its old key");
        assertTrue(reread.unlocks().get(0).paysAt(30));
        assertFalse(reread.unlocks().get(0).paysAt(25));
        assertTrue(String.valueOf(reread.unlocks().get(0).rewards().get(0).paramOr("item", "")).contains("Yours_Bar"),
                "and pays what the packs say");
        assertTrue(TrackUnlockForm.levelsWritten(List.of(), TrackUnlockForm.parse(List.of("nothing_here=5")), below,
                below.keySet()).isEmpty(), "a word naming no row of the track adds none");
    }

    @Test
    void levelsPutBackTakeOutOnlyTheOwnersLevels() {
        Map<String, Object> ownRow = new LinkedHashMap<>();
        ownRow.put("Id", "points");
        ownRow.put("Every", 10);
        ownRow.put("Enabled", false);
        Map<String, Object> bareRow = new LinkedHashMap<>();
        bareRow.put("Id", "title_500");
        bareRow.put("At", List.of(600));
        Map<String, TrackUnlockForm.Levels> below = Map.of(
                "points", new TrackUnlockForm.Levels(new int[0], 15),
                "title_500", new TrackUnlockForm.Levels(new int[] {500}, 0));
        List<Map<String, Object>> written = TrackUnlockForm.levelsWritten(List.of(ownRow, bareRow),
                TrackUnlockForm.parse(List.of("points=every 15", "title_500=500")), below, below.keySet());
        assertEquals(1, written.size(), "a row left with nothing but its key leaves the file: " + written);
        assertEquals(Map.of("Id", "points", "Enabled", false), written.get(0),
                "levels put back come out, the owner's switch stays");
        assertEquals(10, ownRow.get("Every"), "the owner's rows handed in are not changed");
    }

    @Test
    void anOperatorsCommandChangeWritesThatRowsRewardsAndNoOther() throws IOException {
        TrackAsset track = decode(COMMAND_TRACK);
        BsonArray rows = TrackUnlockForm.encodedRows(track);
        List<String> words = TrackUnlockForm.commandWords(rows);
        assertEquals(List.of("level_500=/say {player} 500"), words);
        assertTrue(TrackUnlockForm.commandsWritten(List.of(), rows, rows, TrackUnlockForm.commandsByKey(words))
                .isEmpty(), "the commands as they are write nothing");

        List<Map<String, Object>> written = TrackUnlockForm.commandsWritten(List.of(), rows, rows,
                TrackUnlockForm.commandsByKey(List.of("level_500=/say {player} five hundred", "level_50=/say hi")));
        assertEquals(2, written.size(), "each row whose commands changed: " + written);
        Map<String, Object> five = written.get(written.get(0).get("Id").equals("level_500") ? 0 : 1);
        List<?> rewards = (List<?>) five.get("Rewards");
        assertEquals(2, rewards.size(), "the row keeps what else it pays beside its new command: " + rewards);
        assertTrue(String.valueOf(rewards).contains("Yours_Bar"));
        assertTrue(String.valueOf(rewards).contains("five hundred"));
        assertFalse(five.containsKey("At"), "its levels are not written");

        BsonArray inForce = TrackUnlockForm.encodedRows(decodeOver(new Gson().toJson(Map.of("Unlocks", written)),
                track));
        List<Map<String, Object>> cleared = TrackUnlockForm.commandsWritten(written, inForce, rows,
                TrackUnlockForm.commandsByKey(TrackUnlockForm.commandWords(rows)));
        assertTrue(cleared.isEmpty(), "commands put back take the owner's rewards out again: " + cleared);
    }

    private static final String COMMAND_TRACK = "{ \"Curve\": \"Yours_Curve\", \"Unlocks\": ["
            + " { \"Id\": \"level_50\", \"At\": [ 50 ], \"Rewards\": [ { \"Kind\": \"Item\", \"Params\": { \"Item\":"
            + " \"Yours_Gem\" } } ] },"
            + " { \"Id\": \"level_500\", \"At\": [ 500 ], \"Rewards\": [ { \"Kind\": \"Item\", \"Params\": { \"Item\":"
            + " \"Yours_Bar\", \"Count\": \"3\" } }, { \"Kind\": \"Command\", \"Params\": { \"Command\":"
            + " \"/say {player} 500\" } } ] } ] }";

    private static TrackAsset decodeOver(String json, TrackAsset base) throws IOException {
        return TrackAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), base,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(TrackAsset.class, "Yours_Track", "Yours_Track")));
    }

    private static TrackAsset decode(String json) throws IOException {
        TrackAsset noParent = null;
        return TrackAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), noParent,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(TrackAsset.class, "Yours_Track", null)));
    }
}
