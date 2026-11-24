package com.ziggfreed.common.track;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.track.asset.DerivedReading;
import com.ziggfreed.common.track.asset.TrackAsset;

/**
 * A derived track's {@code Derived} group decodes as written (its sources in authored order, its reading a closed
 * word that reads Highest when unwritten or unknown), and the one rule every reader shares picks the first source at
 * the highest level, so a tie lands a write on the source listed first.
 */
class TrackDerivedCodecTest {

    @Test
    void theDerivedGroupDecodesItsSourcesInOrder() throws IOException {
        TrackAsset track = decode("{ \"Curve\": \"Skill_Hybrid\", \"Derived\": { \"From\": { \"Tracks\": [ \"B\", \" \","
                + " \"A\" ], \"Categories\": [ \"Schools\" ] } } }");
        assertTrue(track.isDerived());
        assertEquals(List.of("B", "A"), track.derived().tracks(), "authored order, blanks left out");
        assertEquals(List.of("Schools"), track.derived().categories());
        assertEquals(DerivedReading.HIGHEST, track.derived().reading(), "Highest when unwritten");
    }

    @Test
    void theReadingIsAClosedWord() throws IOException {
        assertEquals(DerivedReading.SUM, decode("{ \"Derived\": { \"Reading\": \"sum\" } }").derived().reading());
        assertEquals(DerivedReading.HIGHEST, decode("{ \"Derived\": { \"Reading\": \"Most\" } }").derived().reading(),
                "an unknown word reads as unwritten");
    }

    @Test
    void anOrdinaryTrackIsNotDerived() throws IOException {
        TrackAsset track = decode("{ \"Curve\": \"Skill_Hybrid\" }");
        assertFalse(track.isDerived());
        assertNull(track.derived());
    }

    @Test
    void theNewLeavesDecodeAsWritten() throws IOException {
        TrackAsset track = decode("{ \"Derived\": { \"Reading\": \"Sum\", \"MinLevel\": 2, \"From\": { \"Tags\": "
                + "[ \"Yours_Counts\", \" \" ], \"Except\": [ \"Fishing\" ] } } }");
        assertEquals(List.of("Yours_Counts"), track.derived().tags());
        assertEquals(List.of("Fishing"), track.derived().except());
        assertEquals(2, track.derived().minLevel());
        assertTrue(track.derived().namesAnySource(), "a tag alone names a source");
        assertEquals(1, decode("{ \"Derived\": { \"MinLevel\": -4 } }").derived().minLevel(), "held at 1");
        assertEquals(1, decode("{ \"Derived\": {} }").derived().minLevel(), "1 when unwritten");
        assertFalse(decode("{ \"Derived\": {} }").derived().namesAnySource());
    }

    @Test
    void anUnlockRowsAutoRewardsDecodeBesideItsClaim() throws IOException {
        TrackAsset track = decode("{ \"Unlocks\": [ { \"Id\": \"Title_Row\", \"At\": [ 500 ], \"Auto\": [ { \"Kind\": "
                + "\"Title\", \"Params\": { \"Title\": \"Yours_Title\" } } ] } ] }");
        TrackAsset.Unlock row = track.unlocks().get(0);
        assertEquals("title_row", row.key());
        assertTrue(row.rewards().isEmpty(), "nothing to collect");
        assertEquals(1, row.autoRewards().size());
        assertEquals("Title", row.autoRewards().get(0).kind());
    }

    @Test
    void aSourceUnderTheFloorCountsForNothing() {
        Map<String, Integer> levels = Map.of("mining", 1, "fishing", 40, "void", 1, "life", 2);
        List<String> sources = List.of("mining", "fishing", "void", "life");
        assertEquals(44, TrackDerivation.combine(DerivedReading.SUM, sources, levels::get), "every level counts");
        assertEquals(42, TrackDerivation.combine(DerivedReading.SUM, 2, sources, levels::get),
                "a skill still at its first level adds nothing");
        assertEquals(0, TrackDerivation.combine(DerivedReading.HIGHEST, 50, sources, levels::get),
                "none reaches the floor");
    }

    @Test
    void aTieGoesToTheFirstSourceListed() {
        Map<String, Integer> levels = Map.of("arcane", 30, "fire", 30, "ice", 12);
        List<String> sources = List.of("arcane", "fire", "ice");
        assertEquals("arcane", TrackDerivation.highest(sources, levels::get));
        assertEquals("fire", TrackDerivation.highest(List.of("ice", "fire", "arcane"), levels::get),
                "the higher one wins whatever its place");
        assertEquals(30, TrackDerivation.combine(DerivedReading.HIGHEST, sources, levels::get));
        assertEquals(72, TrackDerivation.combine(DerivedReading.SUM, sources, levels::get));
    }

    private static TrackAsset decode(String json) throws IOException {
        TrackAsset noParent = null;
        return TrackAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), noParent,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(TrackAsset.class, "Your_Derived", null)));
    }
}
