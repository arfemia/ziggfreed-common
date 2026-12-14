package com.ziggfreed.common.track;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.command.MissingCommandException;
import com.ziggfreed.common.loot.claim.ClaimStore;
import com.ziggfreed.common.loot.reward.RewardGrants;
import com.ziggfreed.common.loot.reward.RewardHandler;
import com.ziggfreed.common.loot.reward.RewardKinds;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.curve.CurveTable;

/**
 * A level whose {@code Auto} rewards land only in part pays nothing twice: the ones that landed are remembered in the
 * record's paid map while the level waits, a later pass grants only the one still owed, and the level forgets them once
 * it settles. One whose kind can replay it waits as a Claim instead, so its level settles at once. The memory rides
 * the record's saved {@code PaidThrough} map through a restart.
 */
class TrackAutoLandedTest {

    private static final CurveTable CURVE = CurveTable.build(List.of(CurveTable.Piece.hybrid(300, 200, 200)), 0L,
            List.of());

    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-00000000a070");

    private static final String LANDS = "Test_Auto_Lands";
    private static final String FLAKY = "Test_Auto_Flaky";
    private static final String REPLAYS = "Test_Auto_Replays";

    @AfterEach
    void tearDown() {
        RewardKinds.clear();
    }

    @Test
    void aLevelWhoseAutoLandsInPartPaysTheLandedOnesOnceAndTheRestWhenTheyLand() throws IOException {
        AtomicInteger landed = new AtomicInteger();
        AtomicInteger flakyPaid = new AtomicInteger();
        AtomicBoolean broken = new AtomicBoolean(true);
        RewardKinds.shared().register(LANDS, "test", (spec, subject) -> landed.incrementAndGet());
        RewardKinds.shared().register(FLAKY, "test", (spec, subject) -> {
            if (broken.get()) {
                throw new IllegalStateException("not on this server");
            }
            flakyPaid.incrementAndGet();
        });
        TrackDef def = def("{ \"Curve\": \"Skill_Hybrid\", \"Cap\": 200, \"Unlocks\": [ { \"Id\": \"rank\","
                + " \"At\": [ 5, 10 ], \"Auto\": [ { \"Kind\": \"" + LANDS + "\", \"Params\": { \"Id\": \"a\" } },"
                + " { \"Kind\": \"" + FLAKY + "\", \"Params\": { \"Id\": \"b\" } } ] } ] }");
        RewardSpec landsSpec = def.asset().unlocks().get(0).autoRewards().get(0);
        String landsHash = TrackUnlocks.fingerprint(landsSpec, def.asset().getId());
        Subject subject = Subject.of(PLAYER, "tester");

        TrackRecord first = pass(def, new TrackRecord(10L, 0.0, 10, 0, Map.of()), subject);
        assertEquals(1, landed.get(), "the reward that lands is paid");
        assertEquals(0, first.paidThrough("rank"), "the level waits, and the row's later level with it");
        assertEquals(1, first.paidThrough(TrackUnlocks.landedKey("rank", 5, landsHash)),
                "the waiting level remembers what landed");

        TrackRecord second = pass(def, first, subject);
        assertEquals(1, landed.get(), "a pass while the other still fails never pays the landed one again");
        assertEquals(first, second, "and moves nothing");

        broken.set(false);
        TrackRecord third = pass(def, second, subject);
        assertEquals(2, flakyPaid.get(), "the owed one at level 5, then both at level 10");
        assertEquals(2, landed.get(), "the landed one once a level: level 5's never again, level 10's once");
        assertEquals(10, third.paidThrough("rank"), "both levels settle");
        assertFalse(third.paid().keySet().stream().anyMatch(key -> key.startsWith(TrackUnlocks.LANDED_PREFIX)),
                "a settled level forgets what it remembered: " + third.paid());
    }

    @Test
    void anAutoRewardItsKindCanReplayWaitsAsAClaimAndItsLevelSettles() throws IOException {
        AtomicInteger landed = new AtomicInteger();
        RewardKinds.shared().register(LANDS, "test", (spec, subject) -> landed.incrementAndGet());
        RewardKinds.shared().register(REPLAYS, "test", new RewardHandler() {
            @Override
            public void grant(@Nonnull RewardSpec spec, @Nonnull Subject subject) {
                throw new MissingCommandException("nosuch", "no command answers to 'nosuch'");
            }

            @Override
            public String retryCommand(@Nonnull RewardSpec spec, @Nonnull Subject subject, @Nonnull String sourceId) {
                return "nosuch " + subject.name();
            }
        });
        TrackDef def = def("{ \"Curve\": \"Skill_Hybrid\", \"Cap\": 200, \"Unlocks\": [ { \"Id\": \"rank\","
                + " \"At\": [ 5 ], \"Auto\": [ { \"Kind\": \"" + LANDS + "\", \"Params\": { \"Id\": \"a\" } },"
                + " { \"Kind\": \"" + REPLAYS + "\", \"Params\": { \"Id\": \"b\" } } ] } ] }");
        UUID player = UUID.randomUUID();

        TrackUnlocks.Plan plan = TrackUnlocks.plan(player, null, def, new TrackRecord(10L, 0.0, 5, 0, Map.of()), 5);
        TrackRecord after = TrackUnlocks.pay(player, def, plan, 1L, Subject.of(player, "tester")).record();

        assertEquals(1, landed.get());
        assertEquals(5, after.paidThrough("rank"), "the level settles: nothing it owes is lost");
        assertFalse(after.paid().keySet().stream().anyMatch(key -> key.startsWith(TrackUnlocks.LANDED_PREFIX)));
        String kept = RewardGrants.KEPT_PREFIX + TrackUnlocks.SOURCE_PREFIX + def.id() + ":rank:5";
        assertTrue(ClaimStore.shared().holds(player, kept), "the reward that did not land waits as a Claim");
        ClaimStore.shared().take(player, kept);
    }

    @Test
    void whatAWaitingLevelRemembersSurvivesARestart() {
        RewardSpec spec = RewardSpec.of("Title", Map.of("Title", "Your_Title"));
        TrackUnlocks.AutoReward reward = new TrackUnlocks.AutoReward(spec, TrackUnlocks.fingerprint(spec, "Your_Skill"));
        TrackRecord waiting = TrackUnlocks.rememberLanded(new TrackRecord(10L, 0.0, 10, 0, Map.of("rank", 0)),
                "rank", 5, List.of(reward, reward));
        TrackKey key = TrackKey.player(PLAYER, "Your_Skill");
        TrackComponent record = new TrackComponent();
        record.put(key, waiting);

        ExtraInfo info = new ExtraInfo();
        TrackComponent restarted = TrackComponent.CODEC.decode(TrackComponent.CODEC.encode(record, info), info);

        assertEquals(waiting, restarted.get(key));
        assertEquals(2, restarted.get(key).paidThrough(TrackUnlocks.landedKey("rank", 5, reward.hash())),
                "the count of a reward written twice that landed twice");
        assertEquals(List.of(), TrackUnlocks.stillOwed(restarted.get(key), "rank", 5, List.of(reward, reward)));
        assertEquals(List.of(reward),
                TrackUnlocks.stillOwed(restarted.get(key), "rank", 5, List.of(reward, reward, reward)),
                "a third written is still owed");
    }

    /**
     * A landed reward is known by what the file writes, so a {@code {TrackName}} read differently while its level waits
     * is still the same reward; a plan forgets what a level remembered once the row's mark stands at or past it.
     */
    @Test
    void aLandedRewardIsKnownAsWrittenAndForgottenOnceItsLevelStandsSettled() {
        RewardSpec named = RewardSpec.of("Title", Map.of("Title", "{TrackName} Master"));
        assertEquals(TrackUnlocks.fingerprint(named, "Your_Skill"), TrackUnlocks.fingerprint(named, "your_skill"));
        assertNotEquals(TrackUnlocks.fingerprint(named, "Your_Skill"), TrackUnlocks.fingerprint(named, "Other_Skill"),
                "one row on a parent track is a reward of its own on each track under it");

        TrackUnlocks.AutoReward reward = new TrackUnlocks.AutoReward(named, TrackUnlocks.fingerprint(named, "Your_Skill"));
        TrackRecord waiting = TrackUnlocks.rememberLanded(
                TrackUnlocks.rememberLanded(new TrackRecord(10L, 0.0, 10, 0, Map.of("rank", 5)), "rank", 5,
                        List.of(reward)),
                "rank", 10, List.of(reward));

        TrackRecord pruned = TrackUnlocks.forgetSettled(waiting);

        assertEquals(0, pruned.paidThrough(TrackUnlocks.landedKey("rank", 5, reward.hash())),
                "level 5 stands settled by its mark");
        assertEquals(1, pruned.paidThrough(TrackUnlocks.landedKey("rank", 10, reward.hash())),
                "level 10 still waits, so what landed of it is remembered");
        assertSame(pruned, TrackUnlocks.forgetSettled(pruned), "nothing to forget moves nothing");
    }

    /** One pass, plan then pay, as {@code TrackService.keepPaying} runs it: the record it leaves. */
    @Nonnull
    private static TrackRecord pass(@Nonnull TrackDef def, @Nonnull TrackRecord record, @Nonnull Subject subject) {
        TrackUnlocks.Plan plan = TrackUnlocks.plan(PLAYER, null, def, record, record.best());
        return TrackUnlocks.pay(PLAYER, def, plan, 1L, subject).record();
    }

    @Nonnull
    private static TrackDef def(@Nonnull String json) throws IOException {
        TrackAsset noParent = null;
        TrackAsset asset = TrackAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), noParent,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(TrackAsset.class, "Your_Skill", null)));
        return new TrackDef(asset, CURVE);
    }
}
