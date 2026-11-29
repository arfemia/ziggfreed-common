package com.ziggfreed.common.commerce.fold;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.board.asset.BoardAssetStore;
import com.ziggfreed.common.board.asset.BountyAsset;
import com.ziggfreed.common.board.asset.BountyOwnerLayer;
import com.ziggfreed.common.commerce.asset.CommerceRowLifts;
import com.ziggfreed.common.owner.OwnerLift;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The contracts' owner layer and the row lifts its form reads through: an entry overrides only the leaves it writes
 * (the pack's other leaves stay), a skeleton is never retuned, an entry the file drops follows the packs again, and
 * the slot, board and reward words write back the list the file takes.
 */
class BountyOwnerLayerTest {

    private static final String PACK = "{ \"Boards\": [ { \"Board\": \"Daily\", \"Difficulty\": \"Hard\", \"Weight\": 1 } ],"
            + " \"Objectives\": { \"main\": { \"Kind\": \"KILL_ENTITY\", \"Target\": \"Trork\", \"Amount\": 8 } },"
            + " \"Rewards\": { \"Claim\": [ { \"Kind\": \"Currency\", \"Params\": { \"Currency\": \"Bounty_Token\","
            + " \"Amount\": \"300\" } }, { \"Kind\": \"Item\", \"Params\": { \"Item\": \"Ore_Iron\" } } ] } }";

    @TempDir
    Path dir;

    @BeforeEach
    void seed() throws IOException {
        BountyOwnerLayer.setDirectory(dir);
        BoardAssetStore.getInstance().merge(Map.of(
                "hunt", decode("hunt", PACK),
                "skeleton", decode("skeleton", "{ \"Abstract\": true, \"Objectives\": { \"main\": { \"Kind\": "
                        + "\"KILL_ENTITY\", \"Amount\": 3 } } }")));
    }

    @AfterEach
    void clear() {
        BountyOwnerLayer.setDirectory(OwnerFiles.DIRECTORY);
        BoardAssetStore.getInstance().merge(Map.of());
    }

    private static BountyAsset decode(String id, String json) throws IOException {
        return BountyAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), null,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(BountyAsset.class, id, null)));
    }

    private void owner(String json) throws IOException {
        Files.writeString(dir.resolve(BountyOwnerLayer.FILE), json, StandardCharsets.UTF_8);
        BountyOwnerLayer.reload();
    }

    @Test
    void anEntryOverridesOnlyTheLeavesItWritesAndAReReadNeverCompounds() throws IOException {
        owner("{ \"hunt\": { \"Objectives\": { \"main\": { \"Amount\": 12 } } } }");
        BountyAsset hunt = BoardAssetStore.getInstance().assets().get("hunt");
        assertEquals(12L, hunt.objectivesOrEmpty().get("main").getAmount());
        assertEquals("hard", hunt.boardMemberships().get(0).getDifficulty(), "the pack's boards stay");
        assertTrue(hunt.isEnabled());

        owner("{ \"hunt\": { \"Enabled\": false } }");
        hunt = BoardAssetStore.getInstance().assets().get("hunt");
        assertEquals(8L, hunt.objectivesOrEmpty().get("main").getAmount(), "the last read's Amount is gone");
        assertFalse(hunt.isEnabled());

        Files.delete(dir.resolve(BountyOwnerLayer.FILE));
        BountyOwnerLayer.reload();
        assertTrue(BoardAssetStore.getInstance().assets().get("hunt").isEnabled(), "no file, the packs' word");
    }

    @Test
    void aSkeletonIsNotRetunedAndIsNotListed() throws IOException {
        owner("{ \"skeleton\": { \"Enabled\": true } }");
        assertTrue(BoardAssetStore.getInstance().assets().get("skeleton").isAbstract());
        assertNull(BountyOwnerLayer.getInstance().resolve("skeleton"));
        assertNotNull(BountyOwnerLayer.getInstance().resolve("hunt"));
        assertEquals(List.of("hunt"), List.copyOf(BountyOwnerLayer.getInstance().all().keySet()));
    }

    private static OwnerLift.Entry entry(String below) {
        JsonObject b = JsonParser.parseString(below).getAsJsonObject();
        return new OwnerLift.Entry(new JsonObject(), b, b);
    }

    private static OwnerLift lift(List<OwnerLift> lifts, String path) {
        return lifts.stream().filter(l -> l.owns(path)).findFirst().orElseThrow();
    }

    @Test
    void theRowWordsWriteBackTheListTheFileTakes() {
        List<OwnerLift> lifts = CommerceRowLifts.bountyLifts();
        JsonObject below = JsonParser.parseString(PACK).getAsJsonObject();

        JsonObject read = below.deepCopy();
        lifts.forEach(l -> l.lift(read));
        assertEquals("[\"Daily:Hard=1\"]", read.get("BoardList").toString());
        assertEquals("[\"Currency=300\"]", read.get("ClaimAmounts").toString());

        Map<String, Object> boards = lift(lifts, "BoardList").lower("BoardList", List.of("Daily:Hard=3", "Weekly=1"),
                entry(PACK));
        assertEquals(List.of(Map.of("Board", "Daily", "Difficulty", "Hard", "Weight", 3.0),
                Map.of("Board", "Weekly", "Weight", 1.0)), boards.get("Boards"));
        assertNull(lift(lifts, "BoardList").lower("BoardList", List.of("Daily:Hard=1"), entry(PACK)).get("Boards"),
                "words that read as the packs' list take the owner's list out");

        Map<String, Object> pay = lift(lifts, "ClaimAmounts").lower("ClaimAmounts", List.of("Currency=450"),
                entry(PACK));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) pay.get("Rewards.Claim");
        assertEquals(2, rows.size(), "the row that carries no amount stays");
        assertEquals("450", ((Map<?, ?>) rows.get(0).get("Params")).get("Amount"));
        assertEquals("Bounty_Token", ((Map<?, ?>) rows.get(0).get("Params")).get("Currency"));

        assertThrows(IllegalArgumentException.class,
                () -> lift(lifts, "ClaimAmounts").lower("ClaimAmounts", List.of("Item=1"), entry(PACK)));
        assertThrows(IllegalArgumentException.class,
                () -> lift(lifts, "ClaimAmounts").lower("ClaimAmounts", List.of(), entry(PACK)));
    }

    @Test
    void slotWordsKeepARowsRequiresWhileItsBandStays() {
        OwnerLift slots = CommerceRowLifts.slots("Slots", "SlotList", "Difficulty");
        String board = "{ \"Slots\": [ { \"Difficulty\": \"Easy\", \"Count\": 2 },"
                + " { \"Difficulty\": \"Hard\", \"Optional\": true, \"Requires\": { \"Factors\": [] } } ] }";
        JsonObject read = JsonParser.parseString(board).getAsJsonObject();
        slots.lift(read);
        assertEquals("[\"Easy=2\",\"Hard?\"]", read.get("SlotList").toString());

        Map<String, Object> out = slots.lower("SlotList", List.of("Easy=3", "Hard?"), entry(board));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) out.get("Slots");
        assertEquals(3, rows.get(0).get("Count"));
        assertTrue(rows.get(1).containsKey("Requires"), "its requirement stays in the file");
        assertThrows(IllegalArgumentException.class, () -> slots.lower("SlotList", List.of("Easy=0"), entry(board)));
    }

    @Test
    void aDateWindowIsWrittenWholeAndNoneClearsAPackWindow() {
        OwnerLift dates = CommerceRowLifts.dateWindow("Dates", "DatesWindow");
        String packDated = "{ \"Dates\": { \"Start\": \"11-20\", \"End\": \"01-06\" } }";
        JsonObject read = JsonParser.parseString(packDated).getAsJsonObject();
        dates.lift(read);
        assertEquals("[\"11-20:01-06\"]", read.get("DatesWindow").toString());

        Map<String, Object> moved = dates.lower("DatesWindow", "11-25:01-06", entry(packDated));
        assertEquals(Map.of("Start", "11-25", "End", "01-06"), moved.get("Dates"), "both days, never one");
        assertEquals(Map.of(), dates.lower("DatesWindow", "none", entry(packDated)).get("Dates"));
        assertNull(dates.lower("DatesWindow", "11-20:01-06", entry(packDated)).get("Dates"));
        assertThrows(IllegalArgumentException.class, () -> dates.lower("DatesWindow", "11-25", entry(packDated)));
        assertThrows(IllegalArgumentException.class, () -> dates.lower("DatesWindow", "13-01:01-06", entry(packDated)));
    }

    @Test
    void aSpanPutsTheCalendarTurnoverAsideAndTheOtherWayRound() {
        OwnerLift cadence = CommerceRowLifts.cadence("Rotation");
        String daily = "{ \"Rotation\": { \"Period\": \"Daily\" } }";
        Map<String, Object> span = cadence.lower("Rotation.Every.Hours", 6, entry(daily));
        assertEquals(6, span.get("Rotation.Every.Hours"));
        assertEquals("", span.get("Rotation.Period"), "the pack's turnover would win over the span, so it is cleared");

        String spanned = "{ \"Rotation\": { \"Every\": { \"Hours\": 2 } } }";
        Map<String, Object> picked = cadence.lower("Rotation.Period", "Weekly", entry(spanned));
        assertEquals(0, picked.get("Rotation.Every.Hours"), "the span is zeroed");
        assertEquals(1, cadence.lower("Rotation.Every.Hours", null, entry(daily)).size(), "a Reset only resets");
    }
}
