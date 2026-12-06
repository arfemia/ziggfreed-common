package com.ziggfreed.common.track;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.curve.CurveTable;

/**
 * What a prestige rank pays ({@code Prestige.Rewards}) is owed once a rank: the climb's mark under the reserved
 * {@code @prestige} key rises to the ranks reached, a second pass over the same record moves nothing, a further rank
 * moves it by one, and a track that never prestiges or pays nothing for it keeps its record as it is. The mark sits in
 * the record's paid map, under a key no unlock row can take, so no unlock row's mark is touched.
 */
class TrackPrestigeRewardsTest {

    private static final CurveTable CURVE = CurveTable.build(List.of(CurveTable.Piece.hybrid(300, 200, 200)), 0L,
            List.of());

    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-00000000c0de");

    private static final String PAYS = "\"Prestige\": { \"Ranks\": 10, \"Rewards\": [ { \"Kind\": \"Currency\", "
            + "\"Params\": { \"Currency\": \"Your_Coin\", \"Amount\": \"3\" } } ] }";

    @Test
    void eachRankReachedIsMarkedOnceAndAPassAgainMovesNothing() throws IOException {
        TrackDef def = def("{ \"Curve\": \"Skill_Hybrid\", \"Cap\": 200, " + PAYS + " }");
        assertTrue(def.asset().paysClaims(), "a track paying for its ranks runs the Claims pass");
        TrackRecord twice = new TrackRecord(10L, 0.0, 120, 2, Map.of("at_25", 25));
        TrackUnlocks.Plan first = TrackUnlocks.plan(PLAYER, null, def, twice, 120);
        assertEquals(2, first.record().paidThrough(TrackUnlocks.PRESTIGE_ROW), "both ranks are owed and marked");
        assertEquals(25, first.record().paidThrough("at_25"), "an unlock row's own mark is left as it was");
        for (TrackUnlocks.Owed owed : first.owed()) {
            assertEquals(TrackUnlocks.PRESTIGE_ROW, owed.row());
            assertTrue(owed.level() == 1 || owed.level() == 2, "a Claim per rank reached: " + owed.level());
        }

        TrackUnlocks.Plan again = TrackUnlocks.plan(PLAYER, null, def, first.record(), 120);
        assertEquals(first.record(), again.record(), "a pass over a record already paid moves nothing");
        assertTrue(again.owed().isEmpty(), "and owes nothing");

        TrackUnlocks.Plan third = TrackUnlocks.plan(PLAYER, null, def, first.record().withPrestige(3), 120);
        assertEquals(3, third.record().paidThrough(TrackUnlocks.PRESTIGE_ROW), "the next rank moves the mark by one");
        for (TrackUnlocks.Owed owed : third.owed()) {
            assertEquals(3, owed.level(), "only the new rank is owed");
        }
    }

    @Test
    void aTrackPayingNothingForItsRanksKeepsItsRecord() throws IOException {
        TrackRecord twice = new TrackRecord(10L, 0.0, 120, 2, Map.of());
        TrackDef silent = def("{ \"Curve\": \"Skill_Hybrid\", \"Cap\": 200, \"Prestige\": { \"Ranks\": 10 } }");
        assertFalse(silent.asset().paysClaims(), "no rows and nothing paid for a rank: no Claims pass");
        assertSame(twice, TrackUnlocks.plan(PLAYER, null, silent, twice, 120).record());

        TrackDef off = def("{ \"Curve\": \"Skill_Hybrid\", \"Cap\": 200, \"Prestige\": { \"Ranks\": 0, \"Rewards\": "
                + "[ { \"Kind\": \"Currency\", \"Params\": { \"Currency\": \"Your_Coin\", \"Amount\": \"3\" } } ] } }");
        assertFalse(off.asset().paysClaims(), "a track that never prestiges pays nothing for a rank");
        assertSame(twice, TrackUnlocks.plan(PLAYER, null, off, twice, 120).record());
    }

    @Test
    void theReservedMarkIsAKeyNoUnlockRowCanTake() throws IOException {
        TrackDef def = def("{ \"Curve\": \"Skill_Hybrid\", \"Cap\": 200, \"Unlocks\": [ { \"Id\": \""
                + TrackUnlocks.PRESTIGE_ROW + "\", \"At\": [5] } ] }");
        assertEquals("_prestige", def.asset().unlocks().get(0).key(),
                "a row written with that Id is known by another key");
    }

    private static TrackDef def(String json) throws IOException {
        TrackAsset noParent = null;
        TrackAsset asset = TrackAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), noParent,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(TrackAsset.class, "Your_Skill", null)));
        return new TrackDef(asset, CURVE);
    }
}
