package com.ziggfreed.common.track.gain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.stats.sources.StatContribution.How;
import com.ziggfreed.common.stats.sources.StatContribution.State;
import com.ziggfreed.common.track.GainCall;
import com.ziggfreed.common.track.GainTerm;
import com.ziggfreed.common.track.TrackDef;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.track.TrackRecord;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.boost.BoostAsset;
import com.ziggfreed.common.track.boost.BoostConfig;
import com.ziggfreed.common.track.boost.BoostFactor;
import com.ziggfreed.common.track.boost.BoostSettingsAsset;
import com.ziggfreed.common.track.boost.BoostSettingsConfig;

/**
 * What an explained gain says it did is what it pays: the terms its steps write fold to the amount the chain lands, and
 * the chain lands the same amount whether anyone asked or not. Held over the library's own Boost, Prestige and Rested
 * steps, a step that adds, one that says nothing, one that lies, one that fails and one that stops the gain.
 */
class GainTermsFoldTest {

    private static final double ASKED = 100.0;

    /** Says two things that add: a stand-in for the Bonus step, which needs a live player. */
    private static final String ADDS = "Test_Adds";
    /** Multiplies and says nothing. */
    private static final String QUIET = "Test_Quiet";
    /** Says one thing and does another. */
    private static final String LIES = "Test_Lies";
    /** Speaks, then throws. */
    private static final String FAILS = "Test_Fails";
    /** Takes away most of the gain. */
    private static final String TAKES = "Test_Takes";
    private static final String STOPS = "Test_Stops";
    /** Adds, then multiplies what it added to. */
    private static final String MIXES = "Test_Mixes";

    /** The steps here that mean to leave the chain to write their term; any other one's terms must fold themselves. */
    private static final Set<String> SPOKEN_FOR = Set.of("step:test_quiet", "step:test_lies");

    private GainFactor boostBefore;

    @BeforeEach
    void register() {
        boostBefore = GainFactors.factor(GainFactors.BOOST);
        GainFactors.register(GainFactors.BOOST, BoostFactor.INSTANCE);
        GainFactors.register(ADDS, scope -> (call, amount) -> {
            if (call.explaining()) {
                call.say(GainTerm.adds("stat:One", 20.0));
                call.say(GainTerm.adds("stat:Other", 5.0));
            }
            return amount * 1.25;
        });
        GainFactors.register(QUIET, scope -> GainStep.times(1.3));
        GainFactors.register(LIES, scope -> (call, amount) -> {
            call.say(GainTerm.adds("stat:Wrong", 70.0));
            return amount * 1.1;
        });
        GainFactors.register(FAILS, scope -> (call, amount) -> {
            call.say(GainTerm.adds("stat:Lost", 70.0));
            throw new IllegalStateException("a step that fails after it spoke");
        });
        GainFactors.register(TAKES, scope -> GainStep.times("stat:Taken", 0.3));
        GainFactors.register(STOPS, scope -> GainStep.times(0.0));
        GainFactors.register(MIXES, scope -> (call, amount) -> {
            call.say(GainTerm.adds("stat:First", 20.0));
            call.say(GainTerm.multiplies("stat:Then", 1.5));
            return amount * 1.2 * 1.5;
        });
    }

    @AfterEach
    void restore() {
        GainFactors.register(GainFactors.BOOST, boostBefore);
        for (String id : List.of(ADDS, QUIET, LIES, FAILS, TAKES, STOPS, MIXES)) {
            GainFactors.register(id, GainFactor.NEUTRAL);
        }
        BoostConfig.getInstance().mergePackLayer(Map.of());
        BoostSettingsConfig.getInstance().mergePackLayer(Map.of());
    }

    @Test
    void aCappedChainFoldsToWhatItLands() throws IOException {
        boosts("{ \"Cap\": 200 }", 150, 100);
        List<GainTerm> terms = agreeing("\"" + ADDS + "\", \"Boost\", \"" + QUIET + "\", \"Prestige\", \"Rested\"",
                "\"" + ADDS + "\", \"Boost\"", false);

        assertTrue(giver(terms, "held:boost").by().amount() < 0.0, "the cap bit, and says what it took back");
        assertEquals(giver(terms, "stat:One").link(), giver(terms, "boost:Boost_0").link(),
                "what adds together sits in one link");
        assertEquals(QUIET, giver(terms, "step:test_quiet").step(), "the step that said nothing is accounted for");
        assertEquals(30L, giver(terms, GainTerm.RESTED).pool(), "the pool as the gain came");
        said(terms, GainTerm.PRESTIGE, How.MULTIPLIES, 1.1, GainFactors.PRESTIGE);
    }

    @Test
    void multipliersAddedTogetherBecomeTheirTrueShares() throws IOException {
        boosts("{ \"Cap\": 200 }", 150);
        List<GainTerm> terms = agreeing("\"" + QUIET + "\", \"" + ADDS + "\", \"Rested\", \"Boost\", \"Prestige\"",
                "\"" + QUIET + "\", \"" + ADDS + "\", \"Rested\", \"Boost\", \"Prestige\"", false);

        assertEquals(6, terms.size(), "each member's terms and no other: " + terms);
        assertTrue(terms.stream().allMatch(term -> term.link() == 0), "all in one link: " + terms);
        said(terms, "step:test_quiet", How.ADDS, 30.0, QUIET);
        said(terms, "stat:One", How.ADDS, 20.0, ADDS);
        said(terms, "stat:Other", How.ADDS, 5.0, ADDS);
        said(terms, GainTerm.RESTED, How.ADDS_LAST, 30.0, GainFactors.RESTED);
        said(terms, "boost:Boost_0", How.ADDS, 150.0, GainFactors.BOOST);
        said(terms, GainTerm.PRESTIGE, How.ADDS, 10.0, GainFactors.PRESTIGE);

        // A multiplier that runs after what its own member added is worth more than its face: 1.2 * 1.5 = 1.8.
        String mixed = "\"" + MIXES + "\", \"" + ADDS + "\"";
        terms = agreeing(mixed, mixed, false);
        said(terms, "stat:First", How.ADDS, 20.0, MIXES);
        said(terms, "stat:Then", How.ADDS, 60.0, MIXES);
    }

    @Test
    void underHighestOnlyTheOutdoneAreToldAndDoNotCount() throws IOException {
        boosts("{ \"Cap\": 200, \"HighestOnly\": true }", 50, 80);
        List<GainTerm> terms = agreeing("\"" + ADDS + "\", \"Boost\", \"Prestige\"", "\"" + ADDS + "\", \"Boost\"",
                true);

        assertEquals(State.OUTDONE, giver(terms, "boost:Boost_0").by().state());
        assertTrue(giver(terms, "boost:Boost_1").counts());
        assertEquals(GainFactors.BOOST, giver(terms, GainTerm.PRESTIGE).step(), "counted among the boosts");
    }

    @Test
    void aStepThatLiesOrFailsNeverBreaksTheSum() throws IOException {
        List<GainTerm> terms = agreeing("\"" + LIES + "\", \"" + FAILS + "\", \"Prestige\"", "", false);

        assertNull(find(terms, "stat:Wrong"), "terms that do not add up are thrown away");
        assertNull(find(terms, "stat:Lost"), "and so are a failed step's");
        assertEquals(LIES, giver(terms, "step:test_lies").step());
    }

    @Test
    void aStoppedGainFoldsToNothingAndNamesWhatStoppedIt() throws IOException {
        TrackDef stopped = track("\"" + ADDS + "\", \"" + STOPS + "\", \"Prestige\"", "", false);
        GainCall call = run(stopped, true);
        assertEquals(0.0, GainTerm.fold(call.terms(), ASKED), 1e-9);
        assertEquals(STOPS, call.stoppedAt());
        assertNull(find(call.terms(), GainTerm.PRESTIGE), "nothing after it ran");
        assertNull(run(stopped, false).stoppedAt(), "nobody asked, nothing is kept");

        boosts("{ \"Cap\": 200 }", -90);
        String together = "\"" + ADDS + "\", \"" + TAKES + "\", \"Boost\"";
        List<GainTerm> terms = agreeing(together, together, false);
        assertEquals(0.0, GainTerm.fold(terms, ASKED), 1e-9, "a group that takes more than all of it pays nothing");
        said(terms, "stat:Taken", How.ADDS, -70.0, TAKES);
        // 20 + 5 - 70 - 90 is 135 below the whole of it, so 35 of what they took is given back.
        said(terms, "held:boost", How.ADDS, 35.0, GainFactors.BOOST);
        assertEquals(GainFactors.BOOST, run(track(together, together, false), true).stoppedAt(),
                "and the member that took the most is named");
    }

    /** The terms of a gain through {@code factors}, once an explained gain and an ordinary one agree on what lands. */
    private static List<GainTerm> agreeing(String factors, String additive, boolean inBoostCap) throws IOException {
        TrackDef def = track(factors, additive, inBoostCap);
        GainCall plain = call(def, false);
        GainCall told = call(def, true);
        double landed = GainPipeline.INSTANCE.apply(plain);
        assertEquals(landed, GainPipeline.INSTANCE.apply(told), "explaining moves nothing");
        assertEquals(plain.record(), told.record(), "and spends the same");
        assertTrue(plain.terms().isEmpty(), "an ordinary gain keeps no term");
        assertEquals(landed, GainTerm.fold(told.terms(), ASKED), 1e-6, "the terms fold to what lands");
        // The chain writes a multiplier for terms that do not fold, so the sum above holds over a wrong one too.
        for (GainTerm term : told.terms()) {
            String giver = term.by().giver();
            assertTrue(!giver.startsWith(GainTerm.STEP) || SPOKEN_FOR.contains(giver),
                    giver + " had its terms written for it: " + told.terms());
        }
        return told.terms();
    }

    /** {@code giver} is among {@code terms}, worth {@code amount} read as {@code how}, written by {@code step}. */
    private static void said(List<GainTerm> terms, String giver, How how, double amount, String step) {
        GainTerm term = giver(terms, giver);
        assertEquals(how, term.by().how(), giver);
        assertEquals(amount, term.by().amount(), 1e-9, giver);
        assertEquals(step, term.step(), giver);
    }

    private static GainCall run(TrackDef def, boolean explain) {
        GainCall call = call(def, explain);
        GainPipeline.INSTANCE.apply(call);
        return call;
    }

    /** A gain onto a prestiged climb with a small rested pool, by a subject that is no player. */
    private static GainCall call(TrackDef def, boolean explain) {
        TrackKey key = new TrackKey(new TrackKey.Subject("test", "gain-terms"), "", def.id(), "");
        return GainCall.of(key, def, new TrackRecord(0L, 0.0, 0, 1, Map.of(), 30L), null, ASKED, "test", explain);
    }

    private static TrackDef track(String factors, String additive, boolean inBoostCap) throws IOException {
        String json = "{ \"Gain\": { \"Factors\": [" + factors + "], \"Additive\": [" + additive
                + "], \"Rested\": { \"Multiplier\": 2 } }, \"Prestige\": { \"Ranks\": 10, \"GainPercent\": 10, "
                + "\"InBoostCap\": " + inBoostCap + " } }";
        TrackAsset noParent = null;
        // Every plan is kept by track id, and each case here is another track of the same name.
        GainPlans.invalidateAll();
        return new TrackDef(TrackAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), noParent,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(TrackAsset.class, "Your_Track", null))), null);
    }

    /** The server's boost settings and one standing boost on every track per percent, {@code Boost_0} the first. */
    private static void boosts(String settings, double... percents) throws IOException {
        BoostSettingsAsset noSettings = null;
        BoostSettingsConfig.getInstance().mergePackLayer(Map.of(BoostSettingsAsset.SHARED_ID,
                BoostSettingsAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(settings), noSettings,
                        new AssetExtraInfo<>(new AssetExtraInfo.Data(BoostSettingsAsset.class,
                                BoostSettingsAsset.SHARED_ID, null)))));
        Map<String, BoostAsset> standing = new HashMap<>();
        for (int i = 0; i < percents.length; i++) {
            String id = "Boost_" + i;
            BoostAsset noBoost = null;
            standing.put(id, BoostAsset.CODEC.decodeAndInheritJsonAsset(
                    RawJsonReader.fromJsonString("{ \"Standing\": true, \"Percent\": " + percents[i]
                            + ", \"Tracks\": { \"All\": true } }"), noBoost,
                    new AssetExtraInfo<>(new AssetExtraInfo.Data(BoostAsset.class, id, null))));
        }
        BoostConfig.getInstance().mergePackLayer(standing);
    }

    private static GainTerm giver(List<GainTerm> terms, String giver) {
        GainTerm found = find(terms, giver);
        assertTrue(found != null, giver + " is among " + terms);
        return found;
    }

    private static GainTerm find(List<GainTerm> terms, String giver) {
        return terms.stream().filter(term -> term.by().giver().equals(giver)).findFirst().orElse(null);
    }
}
