package com.ziggfreed.common.track.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * A consumer's owner word on a curve ({@link TrackCurveConfig#ownerWord}) sets the levels and keeps the bands minutes
 * are priced on: a word that writes no {@code Pace} or {@code Tiers} reads them off the curve below the owner layer,
 * again whenever that curve moves, as an entry of {@code track-curves.json} does. It bit: a server owner's own level
 * formula, written as a word with only its {@code Pieces}, replaced the shipped curve whole and every reward priced
 * in minutes on it paid nothing.
 */
class TrackCurveOwnerWordTest {

    private static final String ID = "Zig_Test_Owner_Word_Curve";
    private static final String BELOW_OWNER = "zc-test-below";
    private static final String WORD_OWNER = "zc-test-word";

    @Test
    void aWordWithNoPaceOrTiersReadsThemOffTheCurveBelowAndKeepsItsOwnLevels() {
        TrackCurveAsset below = curve(300, 200, Map.of("1", 16000.0, "10", 22000.0));
        below.tiers = Map.of("Novice", new TrackCurveAsset.Tier());
        TrackCurveAsset word = curve(500, 350, null);

        TrackCurveAsset read = word.over(below);
        assertEquals(Map.of("1", 16000.0, "10", 22000.0), read.paceWritten(), "the bands come from the curve below");
        assertEquals(below.tiers, read.tiers, "so do the tiers");
        assertSame(word.pieces, read.pieces, "the levels stay the word's own");

        TrackCurveAsset ownPace = curve(500, 350, Map.of("1", 9000.0));
        ownPace.tiers = Map.of();
        assertSame(ownPace, ownPace.over(below), "a word writing both keeps them");
        assertSame(word, word.over(null), "with nothing below, the word reads as written");
    }

    @Test
    void theOwnerLayerHoldsTheWordOverTheCurveBelowAndFollowsItWhenItMoves() {
        TrackCurveConfig config = TrackCurveConfig.getInstance();
        try {
            config.provide(BELOW_OWNER, Map.of(ID, curve(300, 200, Map.of("1", 16000.0))));
            config.ownerWord(WORD_OWNER, Map.of(ID, curve(500, 350, null)));

            TrackCurveAsset resolved = config.resolve(ID);
            assertNotNull(resolved, "the word stands in the owner layer");
            assertEquals(Map.of("1", 16000.0), resolved.paceWritten(), "priced on the curve below's bands");
            assertEquals(500.0, resolved.pieces().get(0).hybrid.base, "on the word's own levels");
            assertEquals(Map.of("1", 16000.0), config.resolveBelowFile(ID).paceWritten(),
                    "and the Level Curves screen's value without the file reads the same");

            config.provide(BELOW_OWNER, Map.of(ID, curve(300, 200, Map.of("1", 20000.0))));
            assertEquals(Map.of("1", 20000.0), config.resolve(ID).paceWritten(),
                    "a curve below that moves is read again under the word");
        } finally {
            config.ownerWord(WORD_OWNER, Map.of());
            config.provide(BELOW_OWNER, Map.of());
        }
    }

    /** One Hybrid piece to level 200 over {@code base} and {@code scale}, with {@code pace} as its bands (or none). */
    private static TrackCurveAsset curve(double base, double scale, Map<String, Double> pace) {
        TrackCurveAsset curve = TrackCurveAsset.of(ID,
                new TrackCurveAsset.Piece[] {TrackCurveAsset.Piece.hybrid(base, scale, 200)}, null, null);
        curve.pace = pace;
        return curve;
    }
}
