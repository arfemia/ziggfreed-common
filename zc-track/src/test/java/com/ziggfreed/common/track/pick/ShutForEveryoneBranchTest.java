package com.ziggfreed.common.track.pick;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.JsonAsset;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.track.PickState;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.track.asset.TrackAsset;

/**
 * A branch counts a node no player on the server can take as taken whole for the rows above it, so a row of such
 * nodes never walls off the rows past it: lowest row first, each only once its own row is open, a choice only when
 * every face of it is shut, a node already paid never twice. With nothing shut the count is the points paid, exactly.
 */
class ShutForEveryoneBranchTest {

    private static final String GATE = "\"Requires\": { \"Factors\": [ { \"Factor\": "
            + "\"ziggfreedcommon:track_branch_spent\", \"Param\": \"Your_Sample:Breed\", \"Min\": %d } ] }";

    private static final Map<String, String> PICKS = Map.of(
            "Your_Shut_A", pick(0, "\"Cost\": { \"Points\": 1 }, \"Repeat\": { \"Max\": 3 }"),
            "Your_Shut_B", pick(0, "\"Cost\": { \"Points\": 1 }, \"Repeat\": { \"Max\": 2 }"),
            "Your_Open_C", pick(5, "\"Cost\": { \"Points\": 1 }, \"Repeat\": { \"Max\": 3 }"),
            "Your_Shut_Face_X", pick(5, "\"Cost\": { \"Points\": 2 }, \"Node\": [ \"Your_Pair\" ]"),
            "Your_Shut_Face_Y", pick(5, "\"Cost\": { \"Points\": 2 }, \"Node\": [ \"Your_Pair\" ]"),
            "Your_Shut_Face_P", pick(10, "\"Cost\": { \"Points\": 3 }, \"Node\": [ \"Your_Trade\" ]"),
            "Your_Open_Face_Q", pick(10, "\"Cost\": { \"Points\": 3 }, \"Node\": [ \"Your_Trade\" ]"),
            "Your_Shut_Top", pick(12, "\"Cost\": { \"Points\": 1 }, \"Repeat\": { \"Max\": 5 }"));

    private static final Predicate<TrackPicks.PickDef> SHUT = pick -> pick.id().startsWith("your_shut");

    /** A player who has earned more points than every shut node is worth: the credit counts in full. */
    private static final int TOP = Integer.MAX_VALUE;

    @Test
    void aShutNodeCountsAsTakenForTheRowsAboveIt() throws IOException {
        TrackPicks.Folded folded = fold();
        List<TrackPicks.PickDef> onTrack = folded.byTrack().get("your_sample");
        assertEquals(0, TrackPicks.branchSpent(onTrack, PickState.EMPTY, "Breed"), "nothing shut, nothing paid");
        assertEquals(0, TrackPicks.branchSpent(onTrack, PickState.EMPTY, "Breed", pick -> false, TOP),
                "a server that shuts nothing counts only what was paid");
        // Row 0 (3 + 2) opens row 5, where the pair (both faces shut, the dearest 2) adds; row 10's trade has an
        // open face, so it is the player's to take; row 12 waits on points the player has not spent.
        assertEquals(7, TrackPicks.branchSpent(onTrack, PickState.EMPTY, "Breed", SHUT, TOP),
                "the first row and the shut choice above it count; nothing reaches row 12 yet");
        PickState taken = PickState.EMPTY.withTakes("Your_Open_C", 3).withTakes("Your_Open_Face_Q", 1);
        assertEquals(6 + 7 + 5, TrackPicks.branchSpent(onTrack, taken, "Breed", SHUT, TOP),
                "the player's own points open row 12, and its shut node counts whole");
        PickState held = PickState.EMPTY.withTakes("Your_Shut_A", 2);
        assertEquals(7, TrackPicks.branchSpent(onTrack, held, "Breed", SHUT, TOP),
                "a shut node held from before counts once, at its full rank");
        assertEquals(2, TrackPicks.branchSpent(onTrack, held, "Breed"), "the plain reading is the points paid");
        Map<String, TrackPicks.PickDef> byId = folded.byId();
        assertTrue(TrackPicks.countsAsTaken(byId.get("your_shut_face_x"), onTrack, SHUT),
                "a face of a choice whose every face is shut counts, as the panel says");
        assertFalse(TrackPicks.countsAsTaken(byId.get("your_shut_face_p"), onTrack, SHUT),
                "a shut face beside an open one does not: the choice is the player's");
    }

    @Test
    void aShutNodeNeverOpensItsOwnRow() throws IOException {
        List<TrackPicks.PickDef> onTrack = fold().byTrack().get("your_sample");
        Set<String> onlyTop = Set.of("your_shut_top");
        assertEquals(0, TrackPicks.branchSpent(onTrack, PickState.EMPTY, "Breed",
                pick -> onlyTop.contains(pick.id()), TOP), "a shut node above an unopened row adds nothing");
    }

    /**
     * The shut nodes never count for more than the points the player has earned and not paid in the branch (R1290),
     * so the branch never counts more than was earned and a row opens at the same level as where a player spends every
     * point he has there.
     */
    @Test
    void theShutNodesCountForNoMoreThanThePointsEarned() throws IOException {
        List<TrackPicks.PickDef> onTrack = fold().byTrack().get("your_sample");
        assertEquals(0, TrackPicks.branchSpent(onTrack, PickState.EMPTY, "Breed", SHUT, 0),
                "nothing earned, nothing counted: a new player opens no row on the locked ones");
        assertEquals(4, TrackPicks.branchSpent(onTrack, PickState.EMPTY, "Breed", SHUT, 4),
                "four points earned count four of row 0's five, so row 5 stays shut");
        assertEquals(5, TrackPicks.branchSpent(onTrack, PickState.EMPTY, "Breed", SHUT, 5),
                "five earned open row 5 at the level a player spending his own five would");
        assertEquals(7, TrackPicks.branchSpent(onTrack, PickState.EMPTY, "Breed", SHUT, 6 + 7),
                "past what the shut nodes are worth, the credit is theirs in full");
        PickState taken = PickState.EMPTY.withTakes("Your_Open_C", 3).withTakes("Your_Open_Face_Q", 1);
        assertEquals(7, TrackPicks.branchSpent(onTrack, taken, "Breed", SHUT, 7),
                "six paid of seven earned: the shut nodes add the one point earned and not paid here");
        assertEquals(6 + 7, TrackPicks.branchSpent(onTrack, taken, "Breed", SHUT, 13),
                "with every point earned spent here or counted, the branch reads what was earned");
        assertEquals(6, TrackPicks.branchSpent(onTrack, taken, "Breed", SHUT, 4),
                "what was paid counts whole even past what is earned (a pick held from before)");
    }

    private static String pick(int gate, String body) {
        String requires = gate > 0 ? ", " + String.format(Locale.ROOT, GATE, gate) : "";
        return "{ \"Track\": \"Your_Sample\", \"Branch\": \"Breed\", " + body + requires + " }";
    }

    private static TrackPicks.Folded fold() throws IOException {
        Map<String, TrackPickAsset> picks = new LinkedHashMap<>();
        for (Map.Entry<String, String> pick : PICKS.entrySet()) {
            picks.put(pick.getKey(), decode(TrackPickAsset.CODEC, TrackPickAsset.class, pick.getKey(),
                    pick.getValue()));
        }
        TrackAsset track = decode(TrackAsset.CODEC, TrackAsset.class, "Your_Sample",
                "{ \"Points\": { \"PerLevel\": 1 } }");
        return TrackPicks.fold(picks, id -> null,
                id -> "your_sample".equals(TrackKey.normalize(id)) ? track : null);
    }

    private static <T extends JsonAsset<String>> T decode(AssetBuilderCodec<String, T> codec, Class<T> type,
            String id, String json) throws IOException {
        AssetExtraInfo.Data data = new AssetExtraInfo.Data(type, id, null);
        return codec.decodeJsonAsset(RawJsonReader.fromJsonString(json), new AssetExtraInfo<>(data));
    }
}
