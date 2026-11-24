package com.ziggfreed.common.track.asset;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.bson.BsonArray;
import org.bson.BsonValue;
import org.junit.jupiter.api.Test;

import com.google.gson.Gson;
import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;

/**
 * The Unlock Levels form's words (a structural gate: a wrong write would pay a row twice or lose its rewards): a row
 * reads as {@code key=levels}, the words parse back by key, and the list written keeps every row's rewards, moves only
 * the rows a word names, and writes each row's key as its Id, so a keyless row whose lowest level moves keeps its
 * record instead of becoming a new row that pays again.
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
    void theListWrittenMovesOnlyTheNamedRowsAndKeepsEveryReward() throws IOException {
        TrackAsset track = decode(TRACK);
        BsonValue encoded = TrackAsset.CODEC.encode(track, new ExtraInfo());
        BsonArray rows = encoded.asDocument().getArray("Unlocks");
        List<Object> written = TrackUnlockForm.rowsWritten(rows, TrackUnlockForm.parse(List.of("at_25=30 60")));

        assertEquals(3, written.size(), "no row is lost");
        Map<?, ?> moved = (Map<?, ?>) written.get(0);
        assertEquals("at_25", moved.get("Id"), "the keyless row keeps its key as its Id, so its record stands");
        assertEquals(List.of(30, 60), moved.get("At"));
        assertTrue(String.valueOf(moved.get("Rewards")).contains("Yours_Bar"), "its rewards are kept");
        Map<?, ?> kept = (Map<?, ?>) written.get(1);
        assertEquals(15, kept.get("Every"), "a row no word names keeps its levels");
        assertTrue(String.valueOf(((Map<?, ?>) written.get(2)).get("Auto")).contains("Yours_Title"),
                "what lands at once is kept too");

        TrackAsset reread = decode(new Gson().toJson(Map.of("Unlocks", written)));
        assertEquals("at_25", reread.unlocks().get(0).key(), "the moved row reads under its old key");
        assertTrue(reread.unlocks().get(0).paysAt(30));
        assertFalse(reread.unlocks().get(0).paysAt(25));
    }

    @Test
    void levelsPutBackReadAsTheRowsWithoutTheOwner() throws IOException {
        TrackAsset track = decode(TRACK);
        BsonArray rows = TrackAsset.CODEC.encode(track, new ExtraInfo()).asDocument().getArray("Unlocks");
        assertTrue(TrackUnlockForm.sameLevels(TrackUnlockForm.rowsWritten(rows, TrackUnlockForm.parse(
                List.of("at_25=50 25"))), track.unlocks()), "the same levels in another order");
        assertFalse(TrackUnlockForm.sameLevels(TrackUnlockForm.rowsWritten(rows, TrackUnlockForm.parse(
                List.of("points=every 10"))), track.unlocks()));
    }

    private static TrackAsset decode(String json) throws IOException {
        TrackAsset noParent = null;
        return TrackAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), noParent,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(TrackAsset.class, "Yours_Track", null)));
    }
}
