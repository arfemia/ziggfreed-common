package com.ziggfreed.common.track.tree;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import java.util.Set;

import org.bson.BsonDocument;
import org.junit.jupiter.api.Test;

/** Which pick an effect or a counter belongs to, off the gates in the files that name it ({@link PutOnBy}). */
class PutOnByTest {

    /** {@code Upgrade} stands on {@code Base}; {@code Stranger} on nobody. */
    private static final Map<String, Set<String>> STANDS_ON = Map.of("upgrade", Set.of("base"));

    private static String asks(String... picks) {
        StringBuilder out = new StringBuilder("\"Factors\": [");
        for (int i = 0; i < picks.length; i++) {
            out.append(i == 0 ? "" : ", ").append("{\"Factor\": \"ziggfreedcommon:track_pick\", \"Param\": \"Swords/")
                    .append(picks[i]).append("\", \"Min\": 1}");
        }
        return out.append(']').toString();
    }

    private static String putsOn(String gate) {
        return "{\"Requires\": {" + gate + "}, \"Actions\": [{\"ApplyEffect\": {\"Effect\": \"Test_Glow\"}}]}";
    }

    private static PutOnBy.Found read(String... files) {
        PutOnBy puts = new PutOnBy();
        for (String file : files) {
            puts.read(BsonDocument.parse(file), null);
        }
        return puts.settle(pick -> STANDS_ON.getOrDefault(pick, Set.of()));
    }

    @Test
    void anEffectIsThePicksWhoseGatesPutItOn() {
        assertEquals(Map.of("test_glow", "base"), read(putsOn(asks("Base"))).effects());
        assertEquals(Map.of("test_glow", "upgrade"), read(putsOn(asks("Base", "Upgrade"))).effects(),
                "of the picks one file asks for, the one that stands on the others brings it");
        assertEquals(Map.of("test_glow", "base"), read(putsOn(asks("Base")), putsOn(asks("Base", "Upgrade"))).effects(),
                "a file that asks for more than another says nothing new");
        assertEquals(Map.of("test_glow", "base"),
                read(putsOn("\"AnyOf\": [{" + asks("Upgrade") + "}, {" + asks("Base") + "}]")).effects(),
                "of several that each bring it, the one the others stand on");
    }

    @Test
    void anEffectNoOnePickIsBehindIsNobodys() {
        assertEquals(Map.of(), read(putsOn(asks("Base")), putsOn(asks("Stranger"))).effects(), "two strangers bring it");
        assertEquals(Map.of(), read(putsOn(asks("Base", "Stranger"))).effects(), "neither stands on the other");
        assertEquals(Map.of(), read(putsOn(asks("Base")), "{\"Effect\": \"Test_Glow\"}").effects(),
                "it is also put on with no pick asked");
    }

    /** Through the index's own step, which once passed over a file naming no pick. */
    @Test
    void theIndexReadsAFileThatNamesNoPickToo() {
        PutOnBy puts = new PutOnBy();
        assertEquals(Set.of("base"), PickNumbers.readFile("test_store", "Test_Gated",
                BsonDocument.parse(putsOn(asks("Base"))), puts));
        assertEquals(Set.of(), PickNumbers.readFile("test_store", "Test_Free",
                BsonDocument.parse("{\"Actions\": [{\"ApplyEffect\": {\"Effect\": \"Test_Glow\"}}]}"), puts));

        assertEquals(Map.of(), puts.settle(pick -> Set.of()).effects(), "the file with no pick puts it on for anybody");
    }

    @Test
    void aCounterIsItsOwnFilesPickBeforeWhoeverAddsToIt() {
        PutOnBy puts = new PutOnBy();
        puts.read(BsonDocument.parse("{\"Requires\": {" + asks("Base") + "}, \"Size\": 5}"), "Test_Tally");
        String adds = "{\"Requires\": {" + asks("Stranger")
                + "}, \"Actions\": [{\"Counter\": {\"Of\": \"%s\", \"Add\": 1}}]}";
        puts.read(BsonDocument.parse(adds.formatted("Test_Tally")), null);
        puts.read(BsonDocument.parse(adds.formatted("Test_Loose")), null);

        assertEquals(Map.of("test_tally", "base", "test_loose", "stranger"),
                puts.settle(pick -> Set.of()).counters());
    }
}
