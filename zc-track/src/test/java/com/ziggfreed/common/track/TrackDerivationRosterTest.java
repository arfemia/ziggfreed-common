package com.ziggfreed.common.track;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nullable;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.track.asset.DerivedReading;
import com.ziggfreed.common.track.asset.TrackAsset;

/**
 * A derived track's roster is data: the tracks carrying a tag (their own or their Parent's) join it with no edit to
 * the derived track, a track switched off is never read, an owner's {@code Except} leaves one out, a consumer's rule
 * ({@link DerivedSources}) takes out one it switched off in its own files, and {@code MinLevel} keeps a source still at
 * its first level from moving the reading, so a source added later moves nobody's reading until it is climbed.
 */
class TrackDerivationRosterTest {

    private static final String BASE = "{ \"Enabled\": false, \"Curve\": \"Yours_Curve\", "
            + "\"Tags\": { \"Yours_Counts\": [] } }";
    private static final String TOTAL = "{ \"Curve\": \"Yours_Curve\", \"Derived\": { \"Reading\": \"Sum\", "
            + "\"MinLevel\": 2, \"From\": { \"Tags\": [ \"Yours_Counts\" ] } } }";

    @AfterEach
    void forgetRules() {
        DerivedSources.register("test", null);
    }

    @Test
    void everyTrackCarryingTheTagIsReadAndASwitchedOffOneIsNot() throws IOException {
        TrackAsset base = decode("Yours_Base", null, BASE);
        List<TrackAsset> live = live(
                decode("Mining", base, "{ \"Enabled\": true, \"Order\": 0 }"),
                decode("Fishing", base, "{ \"Enabled\": true, \"Order\": 5 }"),
                decode("Retired", base, "{ \"Enabled\": false, \"Order\": 1 }"),
                decode("Unrelated", null, "{ \"Curve\": \"Yours_Curve\" }"),
                decode("Yours_Custom", base, "{ \"Enabled\": true, \"Order\": 200 }"));
        TrackAsset total = decode("Yours_Total", null, TOTAL);

        assertEquals(List.of("mining", "fishing", "yours_custom"), ids(TrackDerivation.sourcesOf(total, live,
                track -> true)), "the tagged tracks, by Order: never the retired one or an untagged one");
    }

    @Test
    void aNewSchoolCountsTheMomentItShipsAndMovesNobodyUntilClimbed() throws IOException {
        TrackAsset base = decode("Yours_Base", null, BASE);
        TrackAsset total = decode("Yours_Total", null, TOTAL);
        List<TrackAsset> before = live(decode("Mining", base, "{ \"Enabled\": true }"),
                decode("Fire", base, "{ \"Enabled\": true }"));
        List<TrackAsset> after = live(decode("Mining", base, "{ \"Enabled\": true }"),
                decode("Fire", base, "{ \"Enabled\": true }"), decode("Void", base, "{ \"Enabled\": true }"),
                decode("Life", base, "{ \"Enabled\": true }"));
        Map<String, Integer> levels = Map.of("mining", 50, "fire", 100, "void", 1, "life", 1);

        int was = TrackDerivation.combine(DerivedReading.SUM, total.derived().minLevel(),
                TrackDerivation.sourcesOf(total, before, track -> true), track -> levels.get(id(track)));
        int is = TrackDerivation.combine(DerivedReading.SUM, total.derived().minLevel(),
                TrackDerivation.sourcesOf(total, after, track -> true), track -> levels.get(id(track)));
        assertEquals(4, TrackDerivation.sourcesOf(total, after, track -> true).size(), "the two schools count");
        assertEquals(was, is, "at their first level they move nobody's total");
        assertEquals(150, is);
    }

    @Test
    void anOwnersExceptAndAConsumersRuleEachLeaveATrackOut() throws IOException {
        TrackAsset base = decode("Yours_Base", null, BASE);
        List<TrackAsset> live = live(decode("Mining", base, "{ \"Enabled\": true }"),
                decode("Fishing", base, "{ \"Enabled\": true }"), decode("Taming", base, "{ \"Enabled\": true }"));
        TrackAsset excepting = decode("Yours_Total", null, "{ \"Curve\": \"Yours_Curve\", \"Derived\": { \"Reading\": "
                + "\"Sum\", \"From\": { \"Tags\": [ \"Yours_Counts\" ], \"Except\": [ \"FISHING\" ] } } }");
        assertEquals(List.of("mining", "taming"), ids(TrackDerivation.sourcesOf(excepting, live, track -> true)),
                "Except is matched without regard to case");

        DerivedSources.register("test", track -> !"taming".equalsIgnoreCase(track.getId()));
        assertFalse(DerivedSources.counts(live.get(2)), "a skill its own mod switched off");
        assertTrue(DerivedSources.counts(live.get(0)));
        DerivedSources.register("test", track -> {
            throw new IllegalStateException("broken");
        });
        assertTrue(DerivedSources.counts(live.get(2)), "a rule that throws keeps the source");
    }

    @Test
    void aTrackWhoseCurveIsNotLoadedIsNotASource() throws IOException {
        TrackAsset base = decode("Yours_Base", null, BASE);
        List<TrackAsset> live = live(decode("Mining", base, "{ \"Enabled\": true }"),
                decode("Fishing", base, "{ \"Enabled\": true, \"Curve\": \"Missing\" }"));
        TrackAsset total = decode("Yours_Total", null, TOTAL);
        assertEquals(List.of("mining"), ids(TrackDerivation.sourcesOf(total, live,
                track -> !"Missing".equals(track.curveId()))));
    }

    private static List<TrackAsset> live(TrackAsset... tracks) {
        List<TrackAsset> out = new ArrayList<>();
        for (TrackAsset track : tracks) {
            if (track.isEnabled()) {
                out.add(track);
            }
        }
        return out;
    }

    private static List<String> ids(List<TrackAsset> tracks) {
        return tracks.stream().map(TrackDerivationRosterTest::id).toList();
    }

    private static String id(TrackAsset track) {
        return track.getId().toLowerCase(Locale.ROOT);
    }

    private static TrackAsset decode(String id, @Nullable TrackAsset parent, String json) throws IOException {
        return TrackAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), parent,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(TrackAsset.class, id,
                        parent == null ? null : parent.getId())));
    }
}
