package com.ziggfreed.common.track.pick;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.bson.BsonDocument;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.codec.ExtraInfo;

/**
 * A pick's {@code Text.Ranks}: each sentence from the rank it names, one of the same words giving way to the next,
 * its {@code @rank} args worked out at the rank.
 */
class PickRankLinesTest {

    @Test
    void aLineShowsFromItsRankOnAndALaterOneOfTheSameKeyTakesItsPlace() {
        PickTextAsset text = PickTextAsset.CODEC.decode(BsonDocument.parse("{\"Ranks\": ["
                + "{\"Key\": \"test.reach\", \"Args\": [\"@rank:0.5\"]}, {\"From\": 2, \"Key\": \"test.stun\"}, "
                + "{\"From\": 3, \"Key\": \"test.reach\", \"Args\": [\"@num:4\"]}]}"), new ExtraInfo());
        assertEquals(List.of(), read(text, 0));
        assertEquals(List.of("test.reach[@num:0.5]"), read(text, 1));
        assertEquals(List.of("test.reach[@num:1]", "test.stun[]"), read(text, 2));
        assertEquals(List.of("test.reach[@num:4]", "test.stun[]"), read(text, 3));
    }

    @Test
    void aWordReadsTheRankAndAFilesNumberTimesIt() {
        PickTextAsset text = PickTextAsset.CODEC.decode(BsonDocument.parse("{\"Ranks\": [{\"Key\": \"test.pull\", "
                + "\"Args\": [\"@file:Test/Pull_{rank}.Force\", \"@file:Test/Pull_{rank+1}.Force\", "
                + "\"@rank:@file:Test/Pull.Force + 1\", \"plain {rank}\"]}]}"), new ExtraInfo());
        assertEquals(List.of("test.pull[@file:Test/Pull_2.Force, @file:Test/Pull_3.Force, "
                + "@file:( Test/Pull.Force + 1 ) * 2, plain {rank}]"), read(text, 2));
    }

    private static List<String> read(PickTextAsset text, int rank) {
        return text.ranksAt(rank).stream().map(line -> line.key() + line.args(rank)).toList();
    }
}
