package com.ziggfreed.common.track.pick;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.asset.ModGateFold;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorContributions;
import com.ziggfreed.common.factor.FactorProvider;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.track.PickState;
import com.ziggfreed.common.track.TrackFactors;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.asset.TrackConfig;

/**
 * A pick generator's {@code Lock}: one row lays one gate on a pick the generator does not write, its ids spelled from
 * the row and never from the row's place in the walk, and a pick it gates is refused until the gate is met, then taken
 * like any other. A seam that has bitten before (a generated id that moved with its row's order would strand every
 * player's progress), so its contract is held here.
 */
class PickLockTest {

    /** A test-only server reading the lock below asks: 1 once the task is done. */
    private static final String DONE_FACTOR = "zctracktest:task_done";
    private static final AtomicReference<Double> DONE = new AtomicReference<>(0.0);

    static {
        FactorContributions.register(DONE_FACTOR, "zctracktest", ctx -> DONE.get());
    }

    private static final String ROWS = "[ { \"Skill\": \"Swords\", \"Face\": \"Edge\", \"Giver\": \"Thessa\" },"
            + " { \"Skill\": \"Axes\", \"Face\": \"Chop\", \"Giver\": \"Bram\" } ]";
    private static final String ROWS_REVERSED = "[ { \"Skill\": \"Axes\", \"Face\": \"Chop\", \"Giver\": \"Bram\" },"
            + " { \"Skill\": \"Swords\", \"Face\": \"Edge\", \"Giver\": \"Thessa\" } ]";

    private static String lockOnly(String rows, String requires) {
        return "{ \"IdPattern\": \"Your_{Skill}_{Face}\", \"ForEach\": [ { \"Values\": " + rows + " } ],"
                + " \"Lock\": { \"Requires\": " + requires + ", \"TextKey\": \"yourmod.lock.ask\","
                + " \"TextArgs\": [ \"@key:yourmod.npc.{Giver}\" ] } }";
    }

    private static final String QUEST_GATE = "{ \"Quests\": [ \"Your_Task_{Skill}_{Face}\" ] }";

    @Test
    void aLockOnlyGeneratorLaysOneLockPerRowOnPicksItDoesNotWrite() throws IOException {
        TrackPickGeneratorAsset generator = generator("Your_Task_Locks", lockOnly(ROWS, QUEST_GATE));
        TrackPickGenerators.Expansion picks = TrackPickGenerators.expand(Map.of(), Set.of(), List.of(generator), null);
        assertTrue(picks.picks().isEmpty() && picks.issues().isEmpty(),
                "a generator that only locks writes no pick and reports no missing Child or Base");

        TrackPickGenerators.Locks locks = TrackPickGenerators.locks(List.of(generator), null);
        assertEquals(List.of(), locks.issues(), "every row's lock reads");
        assertEquals(Set.of("your_swords_edge", "your_axes_chop"), locks.byPick().keySet(),
                "one lock a row, on the pick IdPattern spells, lower-cased");
        PickLock edge = locks.byPick().get("your_swords_edge").get(0);
        assertNotNull(edge.requires(), "the lock's Requires is read");
        assertEquals(List.of("Your_Task_Swords_Edge"), Arrays.asList(edge.requires().getQuests()),
                "its tokens are filled from its own row");
        assertEquals("yourmod.lock.ask", edge.textKey());
        assertEquals(List.of("@key:yourmod.npc.Thessa"), edge.textArgs(), "its line names the row's own giver");

        TrackPickGenerators.Locks reversed = TrackPickGenerators.locks(
                List.of(generator("Your_Task_Locks", lockOnly(ROWS_REVERSED, QUEST_GATE))), null);
        assertEquals(locks.byPick().keySet(), reversed.byPick().keySet(), "the ids never depend on the rows' order");
        assertEquals(Arrays.asList(edge.requires().getQuests()),
                Arrays.asList(reversed.byPick().get("your_swords_edge").get(0).requires().getQuests()),
                "and neither does what each lock asks");
    }

    @Test
    void aLockedPickIsRefusedUntilItsLockIsMetThenTakenLikeAnyOther() throws IOException {
        TrackPickConfig config = TrackPickConfig.getInstance();
        TrackPickConfig.Snapshot before = config.snapshot();
        try {
            Map<String, TrackPickAsset> authored = new LinkedHashMap<>();
            authored.put("your_swords_edge", decode("Your_Swords_Edge",
                    "{ \"Track\": \"Your_Swords\", \"Cost\": { \"Points\": 1 } }"));
            config.mergePackLayer(new ModGateFold<>(TrackPickConfig.MOD_GATE_STORE, authored, Map.of()));
            String door = "{ \"Factors\": [ { \"Factor\": \"" + DONE_FACTOR + "\", \"Min\": 1 } ] }";
            config.mergeGenerators(Map.of("your_task_locks", generator("Your_Task_Locks", lockOnly(ROWS, door))));
            assertEquals(1, config.locksOf("Your_Swords_Edge").size(), "the config hands out the pick's lock");
            assertTrue(config.generatorIssues().stream().anyMatch(f -> f.code().equals(
                    TrackPickConfig.LOCK_ON_NO_PICK) && f.sourceId().equals("your_axes_chop")),
                    "a lock on a pick nobody ships is named");

            TrackPicks.Folded folded = TrackPicks.fold(config.all(), id -> null, PickLockTest::track);
            TrackPicks.lockAll(folded, config::locksOf);
            TrackPicks.PickDef edge = folded.byId().get("your_swords_edge");
            assertNotNull(edge);
            assertEquals(1, edge.locks().size(), "the fold hands the pick its lock");

            DONE.set(0.0);
            assertEquals(PickService.Status.LOCKED, PickService.open(edge, PickState.EMPTY, 10, GateQuery.NOBODY,
                    track -> null), "the pick is refused while its lock holds");
            assertTrue(edge.locks().get(0).holds(GateQuery.NOBODY));
            DONE.set(1.0);
            assertEquals(PickService.Status.DONE, PickService.open(edge, PickState.EMPTY, 10, GateQuery.NOBODY,
                    track -> null), "and open, like any pick, once the lock is met");
            assertEquals(PickService.Status.DONE, PickService.open(edge, PickState.EMPTY, 10, null, track -> null),
                    "never asked without a player, as a pick's own Requires is not");
        } finally {
            DONE.set(0.0);
            config.restore(before);
        }
    }

    /**
     * {@code ziggfreedcommon:track_pick_live} follows the pick's own switch with no player asked: what keeps content
     * tied to one pick (a task that opens it) off while the pick is off, and on the moment it is switched on.
     */
    @Test
    void theLiveReadingFollowsThePicksOwnSwitch() throws IOException {
        TrackPickConfig config = TrackPickConfig.getInstance();
        TrackPickConfig.Snapshot before = config.snapshot();
        Map<String, TrackAsset> tracksBefore = TrackConfig.getInstance().packLayer();
        try {
            TrackConfig.getInstance().mergePackLayer(Map.of("your_swords", track("Your_Swords")));
            TrackFactors.contribute();
            FactorProvider live = FactorContributions.provider(TrackFactors.PICK_LIVE);
            assertNotNull(live, "the reading is contributed process-wide");
            FactorContext ask = FactorContext.builder().param("Your_Swords/Your_Swords_Edge").build();

            config.mergePackLayer(new ModGateFold<>(TrackPickConfig.MOD_GATE_STORE, Map.of("your_swords_edge",
                    decode("Your_Swords_Edge", "{ \"Track\": \"Your_Swords\", \"Enabled\": false }")), Map.of()));
            assertEquals(0.0, live.resolve(ask), "a pick switched off in its file reads 0");

            config.mergePackLayer(new ModGateFold<>(TrackPickConfig.MOD_GATE_STORE, Map.of("your_swords_edge",
                    decode("Your_Swords_Edge", "{ \"Track\": \"Your_Swords\" }")), Map.of()));
            assertEquals(1.0, live.resolve(ask), "the same pick switched on reads 1, with nothing else edited");
            assertEquals(0.0, live.resolve(ask.withParam("Your_Axes/Your_Swords_Edge")),
                    "a pick read on another track reads 0");
            assertNull(live.resolve(ask.withParam("Your_Swords_Edge")), "a Param of another shape answers nothing");
        } finally {
            config.restore(before);
            TrackConfig.getInstance().mergePackLayer(tracksBefore);
        }
    }

    private static TrackAsset track(String id) {
        if (!TrackKey.normalize(id).equals("your_swords")) {
            return null;
        }
        try {
            return TrackAsset.CODEC.decodeJsonAsset(RawJsonReader.fromJsonString("{ \"Points\": { \"PerLevel\": 1 } }"),
                    new AssetExtraInfo<>(new AssetExtraInfo.Data(TrackAsset.class, id, null)));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static TrackPickAsset decode(String id, String json) throws IOException {
        return TrackPickAsset.CODEC.decodeJsonAsset(RawJsonReader.fromJsonString(json),
                new AssetExtraInfo<>(new AssetExtraInfo.Data(TrackPickAsset.class, id, null)));
    }

    private static TrackPickGeneratorAsset generator(String id, String json) throws IOException {
        return TrackPickGeneratorAsset.CODEC.decodeJsonAsset(RawJsonReader.fromJsonString(json),
                new AssetExtraInfo<>(new AssetExtraInfo.Data(TrackPickGeneratorAsset.class, id, null)));
    }
}
