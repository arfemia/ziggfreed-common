package com.ziggfreed.common.track.tree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bson.BsonDocument;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.i18n.LangCatalog;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.proc.CounterAsset;

/**
 * The reading of a data file into a pick's numbers ({@link PickNumbers#leaves}) and a number into its line
 * ({@link PickNumbers#label}): a number shows only where the gates over it make it this pick's at the rank, and only
 * through a label its store writes. Mechanics only, never a balance number of shipped content.
 */
class PickNumbersTest {

    private static final String PICK = "{\"Factor\": \"ziggfreedcommon:track_pick\", \"Param\": \"Swords/Test_Pick\"";

    private static final String OTHER = "{\"Factor\": \"ziggfreedcommon:track_pick\", \"Param\": \"Swords/Other_Pick\"";

    private static final String GATED = "\"Requires\": {\"Factors\": [" + PICK + ", \"Min\": 1}]}";

    /** Picks and {@code test:level} are a player's own, {@code test:held} of the moment, {@code test:mod} reads 1. */
    private static final PickNumbers.Vocabulary VOCABULARY = new PickNumbers.Vocabulary() {

        @Nonnull
        @Override
        public PickNumbers.Scope scope(@Nonnull String factorId) {
            return switch (factorId) {
                case "test:held" -> PickNumbers.Scope.MOMENT;
                case "test:mod" -> PickNumbers.Scope.SERVER;
                default -> PickNumbers.Scope.PLAYER;
            };
        }

        @Nullable
        @Override
        public Double server(@Nonnull String factorId, @Nullable String param) {
            return 1.0;
        }
    };

    /** {@code Bare_Mark} shows and does nothing, a stack of {@code Test_Tally} gives nothing, the pick puts Own_ on. */
    private static final PickNumbers.Felt FELT = new PickNumbers.Felt() {

        @Override
        public boolean effect(@Nonnull String effectId) {
            return !effectId.equals("Bare_Mark");
        }

        @Override
        public boolean stack(@Nonnull String counterId) {
            return !counterId.equals("Test_Tally");
        }

        @Override
        public boolean own(@Nonnull String effectId) {
            return effectId.startsWith("Own_");
        }
    };

    private static List<PickNumbers.Leaf> leaves(String json, int rank) {
        return PickNumbers.leaves(BsonDocument.parse(json), "Test_Pick", rank, VOCABULARY, FELT, false);
    }

    @AfterEach
    void releaseCatalogue() {
        LangCatalog.overrideForTests(null);
    }

    private static Map<String, Double> read(String json, int rank) {
        Map<String, Double> out = new TreeMap<>();
        for (PickNumbers.Leaf leaf : leaves(json, rank)) {
            out.put(leaf.path(), leaf.value());
        }
        return out;
    }

    private static String gated(String clauses, String body) {
        return "{\"Requires\": {" + clauses + "}, " + body + "}";
    }

    // ==================== what is the pick's ====================

    @Test
    void aRankedFormulaReadsItsTotalNowAndAtTheNextRank() {
        String proc = "{" + GATED + ", \"Cooldown\": {\"Seconds\": {\"Base\": 11, \"Factors\": [" + PICK
                + ", \"Weight\": -3}]}}}";
        assertEquals(Map.of("cooldown.seconds", 8.0), read(proc, 1));
        assertEquals(Map.of("cooldown.seconds", 5.0), read(proc, 2));
    }

    @Test
    void aFileOnlyThePickOpensShowsItsNumbersUnderTheirPaths() {
        String proc = "{" + GATED + ", \"Chance\": {\"Base\": 25}, \"Actions\": [{\"ApplyEffect\": "
                + "{\"Effect\": \"Slow\", \"Duration\": {\"Base\": 3}}}, {\"RemoveEffect\": {\"Count\": 1}}, "
                + "{\"ChangeStat\": {\"Stat\": \"Health\", \"Amount\": {\"Base\": 5}}}]}";
        Map<String, Double> now = read(proc, 1);
        assertEquals(25.0, now.get("chance"));
        assertEquals(3.0, now.get("actions.applyeffect.duration"));
        assertEquals(1.0, now.get("actions.removeeffect.count"));
        PickNumbers.Leaf amount = leaves(proc, 1).stream()
                .filter(leaf -> leaf.path().equals("actions.changestat.amount")).findFirst().orElseThrow();
        assertEquals("Health", amount.stat(), "a number's own object names the stat it moves");
    }

    @Test
    void anUngatedFormulaOnThePickReadsAndItsClampHoldsTheTotal() {
        String soak = "{\"Actions\": [{\"Soak\": {\"Share\": {\"Base\": 0.1, \"Factors\": [" + PICK
                + ", \"Weight\": 0.15}], \"Clamp\": {\"Max\": 0.3}}}}]}";
        assertEquals(Map.of("actions.soak.share", 0.25), read(soak, 1));
        assertEquals(Map.of("actions.soak.share", 0.3), read(soak, 2), "the clamp holds the total");
    }

    @Test
    void aFileOpeningAtALaterRankGivesNothingUntilThen() {
        String opens = gated("\"AllOf\": [{\"Factors\": [" + PICK + ", \"Min\": 2}]}]", "\"Radius\": 4");
        assertTrue(read(opens, 1).isEmpty());
        assertEquals(Map.of("radius", 4.0), read(opens, 2));
    }

    @Test
    void aFileThatRunsOnlyWhileThePickIsUntakenNeverShows() {
        assertTrue(read(gated("\"Factors\": [" + PICK + ", \"Max\": 0}]", "\"Radius\": 4"), 1).isEmpty());
        assertTrue(read(gated("\"Not\": [{\"Factors\": [" + PICK + ", \"Min\": 1}]}]", "\"Radius\": 4"), 1)
                .isEmpty());
    }

    @Test
    void aFileAnotherPickAlsoAsksForOrAlsoOpensNeverShows() {
        assertTrue(read(gated("\"Factors\": [" + PICK + ", \"Min\": 1}, " + OTHER + ", \"Min\": 1}]",
                "\"Radius\": 4"), 1).isEmpty(), "both picks asked: not this pick's alone");
        assertTrue(read(gated("\"AnyOf\": [{\"Factors\": [" + PICK + ", \"Min\": 1}]}, {\"Factors\": [" + OTHER
                + ", \"Min\": 1}]}]", "\"Radius\": 4"), 1).isEmpty(), "either pick opens it: not this pick's");
        assertTrue(read(gated("\"Factors\": [" + PICK + ", \"Min\": 1}, {\"Factor\": \"test:level\", \"Min\": 10}]",
                "\"Radius\": 4"), 1).isEmpty(), "a player's own reading besides the rank: not shown");
        String other = gated("\"Factors\": [" + OTHER + ", \"Min\": 1}]", "\"Radius\": 4, \"Size\": {\"Base\": 2, "
                + "\"Factors\": [" + PICK + ", \"Weight\": 1}]}");
        assertTrue(read(other, 1).isEmpty(), "a formula on this pick under another pick's gate is not shown");
    }

    @Test
    void aMomentOrAServerReadingBesidesTheRankLeavesTheNumberThePicks() {
        assertEquals(Map.of("radius", 4.0), read(gated("\"Factors\": [" + PICK + ", \"Min\": 1}, "
                + "{\"Factor\": \"test:held\", \"Min\": 3}]", "\"Radius\": 4"), 1), "some moment opens it");
        assertEquals(Map.of("radius", 4.0), read(gated("\"Factors\": [" + PICK + ", \"Min\": 1}, "
                + "{\"Factor\": \"test:mod\", \"Min\": 1}]", "\"Radius\": 4"), 1), "the server reading holds");
        assertTrue(read(gated("\"Factors\": [" + PICK + ", \"Min\": 1}, {\"Factor\": \"test:mod\", \"Min\": 2}]",
                "\"Radius\": 4"), 1).isEmpty(), "the server reading shuts it for everyone");
    }

    @Test
    void aNestedRequiresGatesOnlyTheNumbersBelowIt() {
        String proc = "{" + GATED + ", \"Chance\": {\"Base\": 25}, \"Actions\": [{\"Requires\": {\"Factors\": ["
                + OTHER + ", \"Min\": 1}]}, \"Push\": {\"Force\": 6}}, {\"Push\": {\"Up\": 2}}]}";
        assertEquals(Map.of("chance", 25.0, "actions.push.up", 2.0), read(proc, 1));
    }

    @Test
    void aRollsConditionsGateItsNumbersAsARequiresDoes() {
        String chance = "\"Chance\": {\"Factors\": [" + PICK + ", \"Weight\": 0.5}]}";
        String late = "{" + GATED + ", \"Rolls\": [{" + chance + "}, {\"Conditions\": [" + PICK + ", \"Min\": 3}], "
                + "\"Late\": {" + chance + "}}]}";
        assertEquals(Map.of("rolls.chance", 1.0), read(late, 2), "shut below its rank, its bound never a number");
        assertEquals(Map.of("rolls.chance", 1.5, "rolls.late.chance", 1.5), read(late, 3));
        assertTrue(read("{" + GATED + ", \"Rolls\": [{\"Conditions\": [" + OTHER + ", \"Max\": 0}], " + chance + "}]}", 1)
                .isEmpty(), "a roll only some of the pick's holders have is not known to be theirs");
    }

    @Test
    void theEnginesOwnConditionsAreNoGateOnTheRank() {
        String held = "{" + GATED + ", \"Radius\": 4, \"Conditions\": [{\"Id\": \"Test_Near\", \"Factor\": \"x\"}]}";
        assertEquals(Map.of("radius", 4.0), read(held, 1));
    }

    @Test
    void aFormulaWithAnyOtherTermNothingCountableOrASwitchedOffFileGivesNoNumber() {
        assertTrue(read("{" + GATED + ", \"Trigger\": \"Kill\", \"Holder\": []}", 1).isEmpty());
        assertTrue(read("{" + GATED + ", \"Chance\": {\"Base\": 5, \"Factors\": [{\"Factor\": \"hytale:stat\", "
                + "\"Param\": \"Level_Swords\", \"Weight\": 0.1}]}}", 1).isEmpty(),
                "a number the page cannot read for the player is left out");
        assertTrue(read("{" + GATED + ", \"Chance\": {\"Base\": 5, \"Factors\": [" + PICK + ", \"Weight\": 1}, "
                + "{\"Factor\": \"hytale:stat\", \"Param\": \"Level_Swords\", \"Weight\": 0.1}]}}", 1).isEmpty(),
                "one other term is enough to leave it out");
        assertTrue(read("{" + GATED + ", \"Enabled\": false, \"Radius\": 4}", 1).isEmpty());
        assertTrue(read("{" + GATED + ", \"Radius\": 4}", 0).isEmpty(), "no rank, no number");
    }

    @Test
    void aSwitchItsObjectWritesTrueJoinsThePath() {
        String proc = "{" + GATED + ", \"Actions\": [{\"Counter\": {\"Add\": 2, \"ByAmount\": true}}, "
                + "{\"Push\": {\"Force\": 6, \"OnSelf\": true, \"Aim\": true}}]}";
        assertEquals(Map.of("actions.counter.add.byamount", 2.0, "actions.push.force.aim.onself", 6.0),
                read(proc, 1));
    }

    // ==================== the line ====================

    @Test
    void aNumberReadsOnlyThroughItsStoresLabelAndItsForm() {
        String label = PickNumbers.LABEL + "test_store.";
        LangCatalog.overrideForTests(Map.of(
                label + "radius", "Radius: {0, number}",
                label + "count", "Count: {0, number}",
                label + "count.zero", "Every one",
                label + "share.percent", "Share: {0, number}%",
                label + "push.negative", "Pull: {0, number}"));
        assertEquals(label + "radius", id(PickNumbers.label("test_store", new PickNumbers.Leaf("radius", 4, null))));
        assertEquals(label + "count", id(PickNumbers.label("test_store", new PickNumbers.Leaf("count", 1, null))));
        assertEquals(label + "count.zero",
                id(PickNumbers.label("test_store", new PickNumbers.Leaf("count", 0, null))));
        assertNull(PickNumbers.label("test_store", new PickNumbers.Leaf("radius", 0, null)),
                "a 0 reads only through a zero label");
        assertEquals(label + "share.percent",
                id(PickNumbers.label("test_store", new PickNumbers.Leaf("share", 0.25, null))));
        assertEquals(label + "push.negative",
                id(PickNumbers.label("test_store", new PickNumbers.Leaf("push", -3, null))));
        assertNull(PickNumbers.label("test_store", new PickNumbers.Leaf("radius.byamount", 4, null)),
                "a form nobody labels reads nothing");
        assertNull(PickNumbers.label("other_store", new PickNumbers.Leaf("radius", 4, null)),
                "a label belongs to its store");
    }

    @Nullable
    private static String id(@Nullable Message message) {
        return message == null ? null : message.getFormattedMessage().messageId;
    }

    @Test
    void aNumberIsZeroNegativeOrTooSmallAsItIsPrinted() {
        String label = PickNumbers.LABEL + "test_store.";
        LangCatalog.overrideForTests(Map.of(
                label + "wait", "Wait: {0, number}",
                label + "count", "Count: {0, number}",
                label + "count.zero", "Every one"));
        assertNull(PickNumbers.label("test_store", new PickNumbers.Leaf("wait", 3 * 0.6 - 1.8 + 2.3e-16, null)),
                "a sum that misses 0 by a hair is a 0");
        assertEquals(label + "count.zero",
                id(PickNumbers.label("test_store", new PickNumbers.Leaf("count", -1e-9, null))));
        assertNull(PickNumbers.label("test_store", new PickNumbers.Leaf("wait", 0.1, null)),
                "a file's inner beat is nothing a player can feel");
        assertNull(PickNumbers.label("test_store", new PickNumbers.Leaf("wait", PickNumbers.LEAST_FELT, null)),
                "the floor itself is a beat");
        assertEquals(label + "wait", id(PickNumbers.label("test_store", new PickNumbers.Leaf("wait", 0.1, "Mana"))),
                "a stat's amount has no floor");
    }

    @Test
    void aOneInLabelReadsAPercentAsAWholeNumberHoweverSmall() {
        LangCatalog.overrideForTests(Map.of("test.find.one_in", "Find: 1 in {0, number}", "test.find.zero", "None"));
        assertEquals(Msg.key("test.find.one_in", 800L).getFormattedMessage(), PickNumbers.label("test_store",
                new PickNumbers.Leaf("chance", 0.125, null, "test.find", true)).getFormattedMessage());
        assertEquals(Msg.key("test.find.one_in", 1L).getFormattedMessage(), PickNumbers.label("test_store",
                new PickNumbers.Leaf("chance", 250, null, "test.find", true)).getFormattedMessage(),
                "never less than 1 in 1");
        assertEquals("test.find.zero", id(PickNumbers.label("test_store",
                new PickNumbers.Leaf("chance", 0, null, "test.find", true))), "no chance is no 1 in N");
    }

    @Test
    void twoNumbersUnderTheSameWordsShowNeitherAndTheSameNumberOnce() {
        LangCatalog.overrideForTests(Map.of("test.wait", "Wait: {0, number}", "test.pause", "Wait: {0, number}",
                "test.reach", "Reach: {0, number}", "test.of", "{0}: {1}", "test.one", "One", "test.two", "Two"));
        Message reach = Msg.key("test.reach", 4L);
        assertEquals(List.of(reach), apart(Msg.key("test.wait", 180L), reach, Msg.key("test.pause", 2.5),
                Msg.key("test.wait", 180L)), "worded alike, whichever key");
        assertEquals(1, apart(Msg.key("test.wait", 3L), Msg.key("test.wait", 3L)).size());
        assertEquals(2, apart(Msg.key("test.of", Msg.key("test.one"), 3L),
                Msg.key("test.of", Msg.key("test.two"), 4L)).size(), "a name inside the line tells them apart");
    }

    /** What stays of {@code lines}, none of them moved by the rank. */
    private static List<Message> apart(Message... lines) {
        return PickNumbers.apart(Stream.of(lines).map(line -> new PickNumbers.Line(line, false)).toList());
    }

    @Test
    void ofTwoNumbersUnderTheSameWordsTheOneTheRankMovesShows() {
        LangCatalog.overrideForTests(Map.of("test.wait", "Wait: {0, number}"));
        PickNumbers.Line steady = new PickNumbers.Line(Msg.key("test.wait", 6L), false);
        PickNumbers.Line moved = new PickNumbers.Line(Msg.key("test.wait", 3L), true);
        assertEquals(List.of(moved.message()), PickNumbers.apart(List.of(steady, moved)));
        assertTrue(PickNumbers.apart(List.of(moved, steady, new PickNumbers.Line(Msg.key("test.wait", 2L), true)))
                .isEmpty(), "two the rank moves to different numbers are as unclear as two it does not");
    }

    @Test
    void theRankMovesAFormulaThatReadsItButNotOneInAFileThatOpensLater() {
        String wait = "\"Seconds\": {\"Base\": 9, \"Factors\": [" + PICK + ", \"Weight\": -1}]}";
        assertTrue(leaves("{" + GATED + ", " + wait + "}", 2).get(0).moves());
        assertFalse(leaves("{" + GATED + ", \"Seconds\": {\"Base\": 9}}", 2).get(0).moves());
        assertFalse(leaves(gated("\"Factors\": [" + PICK + ", \"Min\": 2}]", wait), 2).get(0).moves());
    }

    // ==================== what a player feels ====================

    @Test
    void aHiddenMarksTimeReadsOnlyUnderItsOwnWords() {
        String apply = "{" + GATED + ", \"Actions\": [{\"ApplyEffect\": {\"Effect\": \"%s\", \"Duration\": "
                + "{\"Base\": 3}%s}}]}";
        assertEquals(1, leaves(apply.formatted("Slow", ""), 1).size());
        assertTrue(leaves(apply.formatted("Bare_Mark", ""), 1).isEmpty());
        PickNumbers.Leaf worded = leaves(apply.formatted("Bare_Mark", ", \"DurationKey\": \"test.use\""), 1).get(0);
        LangCatalog.overrideForTests(Map.of("test.use", "{0, number} to use it"));
        assertEquals("test.use", id(PickNumbers.label("test_store", worded)));
    }

    @Test
    void aBonusWithNoLookCountsWhileHeldButNotWhenPutOnForAMoment() {
        PickNumbers.Felt carrier = new PickNumbers.Felt() {

            @Override
            public boolean effect(@Nonnull String effectId) {
                return false;
            }

            @Override
            public boolean held(@Nonnull String effectId) {
                return true;
            }

            @Override
            public boolean stack(@Nonnull String counterId) {
                return true;
            }

            @Override
            public boolean own(@Nonnull String effectId) {
                return false;
            }
        };
        BsonDocument held = BsonDocument.parse("{" + GATED + ", \"Effect\": \"Bonus\", \"Linger\": {\"Base\": 3}}");
        BsonDocument put = BsonDocument.parse("{" + GATED + ", \"Actions\": [{\"ApplyEffect\": {\"Effect\": \"Bonus\", "
                + "\"Duration\": {\"Base\": 3}}}]}");
        assertEquals(1, PickNumbers.leaves(held, "Test_Pick", 1, VOCABULARY, carrier, false).size());
        assertTrue(PickNumbers.leaves(put, "Test_Pick", 1, VOCABULARY, carrier, false).isEmpty());
    }

    @Test
    void takingOffThePicksOwnEffectAndTheReachOverItGiveNothing() {
        String remove = "{" + GATED + ", \"Actions\": [{\"Area\": {\"Radius\": 9}, \"ByTalent\": false, "
                + "\"RemoveEffect\": {\"Effects\": [%s], \"Count\": 0}%s}]}";
        assertTrue(leaves(remove.formatted("\"Own_Shield\"", ""), 1).isEmpty());
        assertEquals(2, leaves(remove.formatted("\"Own_Shield\", \"Frozen\"", ""), 1).size(),
                "taking off anything else is felt");
        assertEquals(Map.of("actions.area.radius", 9.0, "actions.push.up", 2.0),
                read(remove.formatted("\"Own_Shield\"", ", \"Push\": {\"Up\": 2}"), 1), "the reach is the push's too");
    }

    @Test
    void aTallysNumbersReadOnlyUnderTheirOwnWords() {
        String proc = "{" + GATED + ", \"Actions\": [{\"Counter\": {\"Of\": \"%s\", \"Add\": 2}}]}";
        assertTrue(leaves(proc.formatted("Test_Tally"), 1).isEmpty());
        assertEquals(1, leaves(proc.formatted("Test_Flow"), 1).size());
        BsonDocument tally = BsonDocument.parse("{" + GATED + ", \"Size\": 4, \"Decay\": {\"After\": 5, "
                + "\"AfterKey\": \"test.use\"}}");
        List<PickNumbers.Leaf> read = PickNumbers.leaves(tally, "Test_Pick", 1, VOCABULARY, FELT, true);
        assertEquals(List.of("decay.after"), read.stream().map(PickNumbers.Leaf::path).toList());
    }

    @Test
    void onlyACounterThatGivesSomethingAStackCounts() throws IOException {
        assertTrue(counter("{\"PerStack\": [{\"Stat\": \"Test_Stat\", \"Amount\": 2}]}").givesPerStack());
        assertFalse(counter("{\"Size\": {\"Base\": 500}}").givesPerStack(), "a tally only its files read");
        assertFalse(counter("{\"PerTarget\": true, \"PerStack\": [{\"Stat\": \"Test_Stat\", \"Amount\": 2}]}")
                .givesPerStack(), "a per-foe count never gives its rows");
        assertTrue(counter("{\"PerTarget\": true, \"OnFoe\": {\"Weakness\": {\"Causes\": [\"Physical\"], "
                + "\"PerStack\": {\"Base\": 3}}}}").givesPerStack());
    }

    private static CounterAsset counter(String json) throws IOException {
        CounterAsset noParent = null;
        return CounterAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), noParent,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(CounterAsset.class, "Test_Counter", null)));
    }

    @Test
    void aStoresSegmentIsItsBindingIdFolded() {
        assertEquals("ziggfreedcommon_procs", PickNumbers.store("ziggfreedcommon/procs.json"));
        assertEquals("ziggfreedcommon_held_effects", PickNumbers.store("ziggfreedcommon/held-effects.json"));
    }

    @Test
    void aBoundNumberIsWholeWhenWholeAndKeepsOnlyTheDigitsItNeeds() {
        assertEquals(8L, PickNumbers.bound(8.0));
        assertEquals(15L, PickNumbers.bound(0.15 * 100.0));
        assertEquals(2.5, PickNumbers.bound(2.5));
        assertEquals(List.of(true, false), List.of(PickNumbers.namesPick("Swords/Test_Pick", "test_pick"),
                PickNumbers.namesPick("Swords/Test_Pick_II", "Test_Pick")));
    }
}
