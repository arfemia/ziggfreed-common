package com.ziggfreed.common.reputation.page;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.factor.FactorCondition;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.progress.gate.GateClause;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.GatedContent;
import com.ziggfreed.common.reputation.FakeReputationNative;
import com.ziggfreed.common.reputation.ReputationDef;
import com.ziggfreed.common.reputation.ReputationFactors;
import com.ziggfreed.common.reputation.ReputationFanOut;
import com.ziggfreed.common.reputation.ReputationFixtures;
import com.ziggfreed.common.reputation.ReputationLadder;
import com.ziggfreed.common.reputation.ReputationService;
import com.ziggfreed.common.ui.kit.DetailLine;
import com.ziggfreed.common.ui.kit.LedgerModel;
import com.ziggfreed.common.ui.kit.LedgerRow;
import com.ziggfreed.common.ui.kit.Progress;
import com.ziggfreed.common.ui.kit.RoadEntry;
import com.ziggfreed.common.ui.kit.RoadModel;
import com.ziggfreed.common.ui.kit.Tone;

/**
 * What the page shows, decided where a test can reach it: one row per met reputation with the rank above it
 * or, past the top, the next Beyond reward; the pick; a row's meta, bar and colour; the reading page's road;
 * how to earn it; what each rank opens; and which gated content a rank opens.
 */
class ReputationViewTest {

    private static final String PREFIX = "ziggfreedcommon.reputation.";

    private FakeReputationNative engine;
    private ReputationService service;

    @BeforeEach
    void seed() {
        ReputationFixtures.reset();
        engine = ReputationFixtures.engine().group("Test_Hallowed", 0);
        service = new ReputationService(engine, ReputationFanOut.NONE);
        ReputationFixtures.loadCompanions(Map.of(
                "test_old_jack", ReputationFixtures.companion(ReputationFixtures.OLD_JACK, """
                        { "Text": { "TitleKey": "test.jack.name", "FlavorKey": "test.jack.desc" },
                          "Cap": 21000, "Order": 1,
                          "Earn": { "Lines": [ "test.jack.earn.quests", " ", "test.jack.earn.board" ] } }
                        """),
                "test_hallowed", ReputationFixtures.companion("Test_Hallowed", """
                        { "Order": 2,
                          "Beyond": { "Every": 5000, "Rewards": [ { "Kind": "Test_Kind", "Params": { "X": "Y" } } ] },
                          "Kills": [ { "NPCGroups": [ "Test_Mobs" ], "Amount": 2 } ] }
                        """)));
    }

    @AfterEach
    void clear() {
        ReputationFixtures.reset();
    }

    private List<ReputationView.Row> rows() {
        return ReputationView.rows(service.met(null, null), service::ladderFor);
    }

    private ReputationLadder ladder() {
        return service.ladder();
    }

    /** A line's words as a test reads them: its key, or the plain text a raw message carries. */
    private static String word(DetailLine line) {
        Message text = line.text();
        return text.getMessageId() != null ? text.getMessageId() : String.valueOf(text.getRawText());
    }

    private static List<String> words(List<DetailLine> lines) {
        return lines.stream().map(ReputationViewTest::word).toList();
    }

    private static GatedContent.Entry gated(String name, GateSpec requires) {
        return new GatedContent.Entry(requires, "Test_Item", true, Msg.raw(name), Msg.raw("Test Stall"));
    }

    private static GateSpec spec(FactorCondition factor) {
        return GateSpec.of(new FactorCondition[] {factor}, null, null, null, null, null, null);
    }

    private static GateClause clause(FactorCondition factor) {
        return GateClause.of(new FactorCondition[] {factor}, null, null, null);
    }

    @Test
    void eachMetReputationIsARowWithItsNextRankOrItsNextReward() {
        engine.stored.put("Test_Old_Jack", 1_500);
        engine.stored.put("Test_Hallowed", 25_000);
        List<ReputationView.Row> rows = rows();
        assertEquals(List.of("Test_Old_Jack", "Test_Hallowed"), rows.stream().map(ReputationView.Row::id).toList());
        assertEquals("Honored", rows.get(0).next().id());
        assertNull(rows.get(0).nextReward());
        assertNull(rows.get(1).next(), "nothing above the top");
        assertEquals(Long.valueOf(26_000), rows.get(1).nextReward());
    }

    @Test
    void aPickMatchesWithoutRegardToCaseElseTakesTheFirst() {
        engine.stored.put("Test_Old_Jack", 10);
        engine.stored.put("Test_Hallowed", 10);
        List<ReputationView.Row> rows = rows();
        assertEquals("Test_Hallowed", ReputationView.pick(rows, "test_hallowed").id());
        assertEquals("Test_Old_Jack", ReputationView.pick(rows, "Nobody").id());
        assertEquals("Test_Old_Jack", ReputationView.pick(rows, null).id());
        assertNull(ReputationView.pick(List.of(), "Test_Old_Jack"), "nothing met, nothing to show");
    }

    @Test
    void aRowsMetaSaysWhatComesNext() {
        engine.stored.put("Test_Old_Jack", 1_500);
        assertEquals(PREFIX + "row.next", ReputationView.rowMeta(rows().get(0)).getMessageId());
        engine.stored.put("Test_Hallowed", 25_000);
        assertEquals(PREFIX + "row.reward", ReputationView.rowMeta(rows().get(1)).getMessageId());
        engine.stored.put("Test_Old_Jack", 30_000);
        assertEquals(PREFIX + "row.top", ReputationView.rowMeta(rows().get(0)).getMessageId(),
                "at the top with no Beyond, the line says so rather than leaving a number unexplained");
    }

    @Test
    void theBarCountsThroughTheRankTowardTheNextOrTowardTheNextRewardAndIsFullWhereNothingIsLeft() {
        engine.stored.put("Test_Old_Jack", 1_500);
        engine.stored.put("Test_Hallowed", 25_000);
        List<ReputationView.Row> rows = rows();
        ReputationLadder.Rank friendly = ladder().byId("Friendly");
        ReputationLadder.Rank honored = ladder().byId("Honored");
        assertEquals(new Progress(1_500 - friendly.min(), honored.min() - friendly.min()),
                ReputationView.bar(rows.get(0)), "the way through the rank held, toward the next one");
        assertEquals(new Progress(25_000 - ladder().top().min(), 5_000), ReputationView.bar(rows.get(1)),
                "past the top, the way toward the next reward");
        engine.stored.put("Test_Old_Jack", 30_000);
        assertTrue(ReputationView.bar(rows().get(0)).complete(), "the top with no Beyond is a full bar");
    }

    @Test
    void aRankReadsInItsStandingsColour() {
        ReputationDef jack = service.known(ReputationFixtures.OLD_JACK);
        ReputationLadder ladder = ladder();
        assertEquals(Tone.DANGER, ReputationView.tone(ladder, jack, ladder.byId("Unfriendly")), "below the start");
        assertEquals(Tone.AVAILABLE, ReputationView.tone(ladder, jack, ladder.byId("Neutral")), "where it starts");
        assertEquals(Tone.DONE, ReputationView.tone(ladder, jack, ladder.byId("Honored")), "above the start");
        assertEquals(Tone.ACTIVE, ReputationView.tone(ladder, jack, ladder.top()), "the top");
        assertEquals(Tone.NEUTRAL, ReputationView.tone(ladder, jack, null), "no rank, no colour");
    }

    @Test
    void theListIsOneSectionWithARowPerReputationCarryingItsRankWordAndItsBar() {
        engine.stored.put("Test_Old_Jack", 1_500);
        engine.stored.put("Test_Hallowed", 10);
        LedgerModel model = ReputationView.ledger(rows(), service::ladderFor);
        assertEquals(1, model.sections().size());
        List<LedgerRow> rows = model.sections().get(0).rows();
        assertEquals(List.of("Test_Old_Jack", "Test_Hallowed"), rows.stream().map(LedgerRow::id).toList());
        assertEquals("Test_Old_Jack", model.firstSelectable());
        LedgerRow jack = rows.get(0);
        assertEquals(PREFIX + "rank.friendly", jack.state().getMessageId(), "the rank is the row's state word");
        assertEquals(Tone.DONE, jack.tone());
        assertNotNull(jack.progress(), "every row has a bar");
        assertNull(jack.value(), "no number stands alone at the row's end");
    }

    @Test
    void theRoadRunsFromTheTopRankDownToWhereItStartsWithNoNumberColumnAndTheHeldRankMarked() {
        engine.stored.put("Test_Old_Jack", 1_500);
        ReputationLadder ladder = ladder();
        GatedContent.Entry lantern = gated("Lantern", GateSpec.OPEN);
        RoadModel road = ReputationView.road(rows().get(0), ladder, List.of(lantern), 0L);
        List<RoadEntry.Level> levels = levels(road);
        assertEquals(List.of("Exalted", "Revered", "Honored", "Friendly", "Neutral"),
                levels.stream().map(RoadEntry.Level::id).toList(),
                "top rank first, down to where it starts (the ranks below that are left off)");
        assertTrue(levels.stream().allMatch(l -> l.number() == null), "a rank road has no number column");
        RoadEntry.Level held = levels.get(3);
        assertEquals(RoadEntry.Marker.HERE, held.marker());
        assertTrue(held.here());
        assertEquals(RoadEntry.Marker.TAKEN, levels.get(4).marker());
        assertEquals(PREFIX + "road.start", levels.get(4).meta().getMessageId(), "where everyone starts");
        RoadEntry.Level ahead = levels.get(2);
        assertEquals(RoadEntry.Marker.AHEAD, ahead.marker());
        assertTrue(ahead.faint(), "a rank ahead reads faint");
        assertEquals(PREFIX + "road.to_go", ahead.meta().getMessageId());
        assertTrue(levels.stream().noneMatch(l -> l.action() != null), "a rank row has no button");
        RoadModel withOpening = ReputationView.road(rows().get(0), ladder, List.of(new GatedContent.Entry(
                spec(FactorCondition.of(ReputationFactors.RANK, "Test_Old_Jack/Revered", 1.0, null)), "Test_Item", true,
                Msg.raw("Helm"), Msg.raw("Test Stall"))), 0L);
        RoadEntry.Level revered = levels(withOpening).get(1);
        assertEquals(1, revered.pays().size(), "what a rank opens shows as an item slot");
        assertEquals("ziggfreedcommon.fmt.cat", revered.meta().getMessageId(), "and in its words, after where it stands");
    }

    @Test
    void pastTheTopTheRoadHasABeyondRowWithCollectOnlyWhilePayoutsWait() {
        engine.stored.put("Test_Hallowed", 25_000);
        ReputationView.Row row = ReputationView.pick(rows(), "Test_Hallowed");
        RoadEntry.Level none = levels(ReputationView.road(row, ladder(), List.of(), 0L)).get(0);
        assertEquals(ReputationView.BEYOND_ID, none.id(), "what it pays past the top sits above the top rank");
        assertEquals(RoadEntry.Marker.CACHE_AHEAD, none.marker());
        assertNull(none.action());
        RoadEntry.Level waiting = levels(ReputationView.road(row, ladder(), List.of(), 2L)).get(0);
        assertEquals(RoadEntry.Marker.CACHE, waiting.marker());
        assertNotNull(waiting.action(), "Collect shows while a payout waits");
        assertEquals(ReputationView.ACTION_COLLECT, waiting.action().actionId());
        assertEquals(PREFIX + "detail.standing.reward", ReputationView.progressLabel(row).getMessageId(),
                "the bar counts toward the next payout");
        engine.stored.put("Test_Old_Jack", 10);
        assertTrue(levels(ReputationView.road(rows().get(0), ladder(), List.of(), 0L)).stream()
                .noneMatch(l -> l.id().equals(ReputationView.BEYOND_ID)), "no row without a Beyond reward");
    }

    @Test
    void aTierHeldAboveTheSharedTopReadsOnItsReputationsOwnLadder() {
        engine.group("Test_Festival", 0);
        ReputationFixtures.loadCompanions(Map.of("test_festival", ReputationFixtures.companion("Test_Festival", """
                { "Order": 3,
                  "Ranks": { "Test_Wayfarer": { "Name": "test.festival.rank.wayfarer", "From": 60000 },
                             "Test_Luminary": { "Name": "test.festival.rank.luminary", "From": 150000 } },
                  "Beyond": { "Every": 30000, "Rewards": [ { "Kind": "Test_Kind", "Params": { "X": "Y" } } ] } }
                """)));
        engine.stored.put("Test_Festival", 200_000);
        ReputationView.Row row = ReputationView.pick(rows(), "Test_Festival");
        assertEquals("Test_Luminary", row.standing().rank().id());
        ReputationLadder own = service.ladderFor(row.reputation());

        List<RoadEntry.Level> levels = levels(ReputationView.road(row, own, List.of(), 0L));

        assertEquals(List.of(ReputationView.BEYOND_ID, "Test_Luminary", "Test_Wayfarer", "Exalted"),
                levels.stream().map(RoadEntry.Level::id).toList().subList(0, 4), "its own tiers stand above Exalted");
        assertEquals(RoadEntry.Marker.HERE, levels.get(1).marker(), "the held tier is the one marked");
        assertEquals(Tone.ACTIVE, ReputationView.tone(own, row.reputation(), row.standing().rank()),
                "its own top reads as the top");
        assertEquals("test.festival.rank.luminary",
                levels.get(0).title().getFormattedMessage().messageParams.get("0").messageId,
                "Beyond is titled from its own top tier, never the shared top");
        LedgerRow listed = ReputationView.ledger(rows(), service::ladderFor).sections().get(0).rows().stream()
                .filter(r -> r.id().equals("Test_Festival")).findFirst().orElseThrow();
        assertEquals(Tone.ACTIVE, listed.tone(), "the list colours the row on the same ladder");
    }

    private static List<RoadEntry.Level> levels(RoadModel road) {
        return road.entries().stream().filter(RoadEntry.Level.class::isInstance).map(RoadEntry.Level.class::cast)
                .toList();
    }

    @Test
    void theStandingBlockSaysEarnedAndTheCap() {
        engine.stored.put("Test_Old_Jack", 1_500);
        assertEquals(List.of(PREFIX + "standing.earned", PREFIX + "standing.cap"),
                words(ReputationView.standingLines(rows().get(0).standing())));
        engine.stored.put("Test_Hallowed", 10);
        assertEquals(List.of(PREFIX + "standing.earned"), words(ReputationView.standingLines(rows().get(1).standing())),
                "no cap, only what was earned");
    }

    @Test
    void howToEarnIsTheAuthorsOwnLinesElseWhatTheLibraryCanSee() {
        engine.stored.put("Test_Old_Jack", 10);
        engine.stored.put("Test_Hallowed", 10);
        List<ReputationView.Row> rows = rows();
        assertEquals(List.of("test.jack.earn.quests", "test.jack.earn.board"),
                words(ReputationView.earnLines(rows.get(0).reputation())), "authored lines, blanks dropped, in order");
        assertEquals(List.of(PREFIX + "earn.kills"), words(ReputationView.earnLines(rows.get(1).reputation())),
                "with no lines of its own, the kills that count");
        ReputationFixtures.loadCompanions(Map.of());
        assertEquals(List.of(PREFIX + "earn.default"),
                words(ReputationView.earnLines(service.known("Test_Hallowed"))), "with nothing at all, the plain fact");
    }

    @Test
    void aRankOpensWhatAsksForItOrForAStandingInItAtTheLowestRankAsked() {
        ReputationDef jack = service.known(ReputationFixtures.OLD_JACK);
        ReputationLadder ladder = ladder();
        GateSpec either = GateSpec.of(null, null, null, null, null, new GateClause[] {
                clause(FactorCondition.of(ReputationFactors.RANK, "test_old_jack/Exalted", 1.0, null)),
                clause(FactorCondition.of(ReputationFactors.RANK, "Test_Old_Jack/revered", 1.0, null))}, null);
        GateSpec standing = spec(FactorCondition.of(ReputationFactors.STANDING, "Test_Old_Jack", 4_000.0, null));
        GateSpec other = spec(FactorCondition.of(ReputationFactors.RANK, "Test_Hallowed/Friendly", 1.0, null));
        GateSpec below = spec(FactorCondition.of(ReputationFactors.RANK, "Test_Old_Jack/Friendly", null, 0.0));
        GateSpec negated = GateSpec.of(null, null, null, null, null, null, new GateClause[] {
                clause(FactorCondition.of(ReputationFactors.RANK, "Test_Old_Jack/Friendly", 1.0, null))});
        GateSpec plain = spec(FactorCondition.of(ReputationFactors.RANK, "Test_Old_Jack/Honored", 1.0, null));
        List<ReputationView.Unlock> unlocks = ReputationView.unlocks(jack, ladder, List.of(gated("either", either),
                gated("standing", standing), gated("other", other), gated("below", below), gated("negated", negated),
                gated("plain", plain)));
        assertEquals(List.of("either", "standing", "plain"),
                unlocks.stream().map(u -> u.entry().name().getRawText()).toList(),
                "another reputation's gate, a gate on staying below a rank and a Not group open nothing here");
        assertEquals("Revered", unlocks.get(0).rank().id(), "either route opens it, so it sits at the lower rank");
        assertEquals("Honored", unlocks.get(1).rank().id(), "a standing sits in the rank it falls in");
        assertTrue(ReputationView.unlocks(jack, ReputationLadder.EMPTY, List.of(gated("x", plain))).isEmpty(),
                "no ladder, no ranks to open anything");
    }
}
