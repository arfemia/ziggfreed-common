package com.ziggfreed.common.achievement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.achievement.asset.AchievementAsset;
import com.ziggfreed.common.loot.reward.RewardGrants;
import com.ziggfreed.common.loot.reward.RewardHandler;
import com.ziggfreed.common.progress.ClaimAttempt;
import com.ziggfreed.common.loot.reward.RewardKindRegistry;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.progress.MatchMode;
import com.ziggfreed.common.progress.ObjectiveDef;
import com.ziggfreed.common.progress.ObjectiveKind;
import com.ziggfreed.common.progress.ObjectiveKindRegistry;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.subject.Subject;

/**
 * The always-on lifecycle end to end: criteria matching in the lenient dialect, the earn/collect
 * state machine, points and milestones, meta cascade, and pins.
 *
 * <p>Native events are OFF throughout - there is no event bus in a unit JVM, and what is under test
 * is the mechanics rather than the outbound courtesy.
 */
class AchievementEngineTest {

    private static final Subject ALICE = new Subject(new UUID(0, 1), "Alice", null);

    private final AtomicLong clock = new AtomicLong(1_000L);
    private final List<String> paid = new ArrayList<>();

    private ObjectiveKindRegistry kinds() {
        ObjectiveKindRegistry kinds = new ObjectiveKindRegistry();
        kinds.register(null, ObjectiveKind.of("BREAK_BLOCK"));
        kinds.register(null, ObjectiveKind.valueBased("REACH_DEPTH"));
        return kinds;
    }

    private RewardKindRegistry rewards() {
        RewardKindRegistry rewards = new RewardKindRegistry();
        rewards.register("test:pay", (spec, subject) -> paid.add(spec.paramOr("Id", "?")));
        return rewards;
    }

    private AchievementEngine.Builder engine() {
        return AchievementEngine.builder()
                .objectiveKinds(kinds())
                .rewardKinds(rewards())
                .clock(clock::get)
                .nativeEvents(false);
    }

    private static ObjectiveDef criterion(int index, String kind, String target, long amount) {
        return ObjectiveDef.builder(String.valueOf(index), kind)
                .target(target)
                .matchMode(MatchMode.EXACT)
                .amount(amount)
                .build();
    }

    // ==================== Matching ====================

    @Test
    void criteriaMatchInTheLenientDialect() {
        AchievementEngine engine = engine().build();
        Achievement achievement = Achievement.builder("prospector")
                .criterion(criterion(0, "BREAK_BLOCK", "Copper_Ore", 3))
                .build();
        engine.setAchievements(List.of(achievement));

        engine.dispatch(ALICE, "BREAK_BLOCK", "copper_ore", null, 1L);
        assertEquals(1, engine.progressOf(ALICE, achievement, 0).current(),
                "matching compares targets without regard to case");

        engine.dispatch(ALICE, "BREAK_BLOCK", "Iron_Ore", null, 1L);
        assertEquals(1, engine.progressOf(ALICE, achievement, 0).current(),
                "a different target never counts");
    }

    /**
     * A criterion authored with {@code Qualifiers} counts every listed kind of moment through the
     * dispatch itself, decoded from the file a content author writes, not only through
     * {@link ObjectiveDef#matches}: the case of a "repeatable quests" tier that also counts the
     * once-a-run quests whose qualifier reads SEASONAL.
     */
    @Test
    void aCriterionWithSeveralQualifiersCountsEachOfThemThroughTheDispatch() throws Exception {
        AssetExtraInfo.Data data = new AssetExtraInfo.Data(AchievementAsset.class, "quest_repeatable_t1", null);
        AchievementAsset asset = AchievementAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString("""
                { "Criteria": { "tiers": { "Kind": "COMPLETE_QUEST", "Qualifiers": ["REPEATABLE", "SEASONAL"],
                                           "Amount": 10 } } }
                """), null, new AssetExtraInfo<>(data));
        Achievement achievement = asset.toDefinition().achievement();
        AchievementEngine engine = engine().build();
        engine.setAchievements(List.of(achievement));

        engine.dispatch(ALICE, "COMPLETE_QUEST", "Harvest_Feast_Pies", "SEASONAL", 1L);
        engine.dispatch(ALICE, "COMPLETE_QUEST", "Gather_Copper", "REPEATABLE", 1L);
        assertEquals(2, engine.progressOf(ALICE, achievement, 0).current(),
                "a seasonal completion and a repeatable one both count");

        engine.dispatch(ALICE, "COMPLETE_QUEST", "Herb_Run", "DAILY", 1L);
        engine.dispatch(ALICE, "COMPLETE_QUEST", "First_Steps", "NORMAL", 1L);
        engine.dispatch(ALICE, "COMPLETE_QUEST", "Untold", null, 1L);
        assertEquals(2, engine.progressOf(ALICE, achievement, 0).current(),
                "a kind the criterion does not list never counts");
    }

    @Test
    void anEmptyTargetMatchesEverything() {
        AchievementEngine engine = engine().build();
        Achievement achievement = Achievement.builder("industrious")
                .criterion(ObjectiveDef.builder("0", "BREAK_BLOCK").amount(3).build())
                .build();
        engine.setAchievements(List.of(achievement));

        engine.dispatch(ALICE, "BREAK_BLOCK", "Copper_Ore", null, 1L);
        engine.dispatch(ALICE, "BREAK_BLOCK", "Stone", null, 1L);
        assertEquals(2, engine.progressOf(ALICE, achievement, 0).current(),
                "an unstated target counts anything in the lenient dialect");
    }

    @Test
    void aValueBasedKindRaisesAHighWaterMarkRatherThanAccumulating() {
        AchievementEngine engine = engine().build();
        Achievement achievement = Achievement.builder("deep")
                .criterion(criterion(0, "REACH_DEPTH", "", 100))
                .build();
        engine.setAchievements(List.of(achievement));

        engine.dispatch(ALICE, "REACH_DEPTH", "", null, 60L);
        engine.dispatch(ALICE, "REACH_DEPTH", "", null, 40L);
        assertEquals(60, engine.progressOf(ALICE, achievement, 0).current(),
                "a run of 60 then 40 leaves a best at 60, not 100");
    }

    // ==================== Earning and collecting ====================

    @Test
    void everyCriterionMustBeMetBeforeItIsEarned() {
        AchievementEngine engine = engine().build();
        Achievement achievement = Achievement.builder("prospector")
                .criterion(criterion(0, "BREAK_BLOCK", "Copper_Ore", 2))
                .criterion(criterion(1, "BREAK_BLOCK", "Iron_Ore", 1))
                .build();
        engine.setAchievements(List.of(achievement));

        engine.dispatch(ALICE, "BREAK_BLOCK", "Copper_Ore", null, 2L);
        assertFalse(engine.isUnlocked(ALICE, "prospector"), "one criterion met is not the whole thing");
        assertEquals(new AchievementEngine.CriterionTally(1, 2), engine.tally(ALICE, achievement));

        engine.dispatch(ALICE, "BREAK_BLOCK", "Iron_Ore", null, 1L);
        assertTrue(engine.isUnlocked(ALICE, "prospector"));
    }

    @Test
    void withNothingToCollectItSettlesInOneStep() {
        AchievementEngine engine = engine().build();
        Achievement achievement = Achievement.builder("prospector")
                .criterion(criterion(0, "BREAK_BLOCK", "Copper_Ore", 1))
                .autoReward(RewardSpec.of("test:pay", "Id", "coin"))
                .build();
        engine.setAchievements(List.of(achievement));

        clock.set(4242L);
        engine.dispatch(ALICE, "BREAK_BLOCK", "Copper_Ore", null, 1L);

        assertEquals(AchievementStatus.CLAIMED, engine.status(ALICE, "prospector"),
                "nothing waiting means nothing to come back for");
        assertEquals(List.of("coin"), paid);
        assertEquals(4242L, engine.unlockedAt(ALICE, "prospector"));
    }

    @Test
    void somethingToCollectWaitsUntilItIsCollected() {
        AchievementEngine engine = engine().build();
        Achievement achievement = Achievement.builder("prospector")
                .criterion(criterion(0, "BREAK_BLOCK", "Copper_Ore", 1))
                .autoReward(RewardSpec.of("test:pay", "Id", "instant"))
                .claimReward(RewardSpec.of("test:pay", "Id", "later"))
                .build();
        engine.setAchievements(List.of(achievement));

        engine.dispatch(ALICE, "BREAK_BLOCK", "Copper_Ore", null, 1L);
        assertEquals(AchievementStatus.UNLOCKED, engine.status(ALICE, "prospector"));
        assertEquals(List.of("instant"), paid, "only the immediate reward has landed");

        assertTrue(engine.claim(ALICE, achievement));
        assertEquals(AchievementStatus.CLAIMED, engine.status(ALICE, "prospector"));
        assertEquals(List.of("instant", "later"), paid);

        assertFalse(engine.claim(ALICE, achievement), "collecting twice pays nothing twice");
        assertEquals(2, paid.size());
    }

    /**
     * The earn moment carries what the earn is worth under {@code rewards}: what its immediate
     * grant handed over, and after it what still waits to be collected; the collect moment carries
     * what the collect paid - so an authored toast at the earn lists everything the achievement
     * earned, and the one at the collect lists what arrived.
     */
    @Test
    void theUnlockMomentCarriesWhatWasPaidAndWhatWaitsAndTheClaimMomentWhatItPays() {
        Map<String, Map<String, Object>> byMoment = new LinkedHashMap<>();
        AchievementEngine engine = engine()
                .feedbackHook((momentId, subject, args) -> byMoment.put(momentId, args))
                .build();
        Achievement achievement = Achievement.builder("prospector")
                .criterion(criterion(0, "BREAK_BLOCK", "Copper_Ore", 1))
                .autoReward(RewardSpec.of("test:pay", "Id", "instant"))
                .claimReward(RewardSpec.of("test:pay", "Id", "later"))
                .build();
        engine.setAchievements(List.of(achievement));

        engine.dispatch(ALICE, "BREAK_BLOCK", "Copper_Ore", null, 1L);
        List<RewardSpec> earned = new ArrayList<>(achievement.autoRewards());
        earned.addAll(achievement.claimRewards());
        assertEquals(earned, byMoment.get("Achievement_Unlocked").get("rewards"),
                "the unlock moment carries what the earn paid on the spot, then what waits");

        engine.claim(ALICE, achievement);
        assertEquals(achievement.claimRewards(),
                byMoment.get("Achievement_Claimed").get("rewards"),
                "the collect moment carries what the collect pays");
    }

    /**
     * An achievement whose whole payout WAITS is the shape a catalogue of collect-later content
     * ships, and the earn notice is the one place its subject is told what they have earned: the
     * unlock moment carries the waiting rewards even though nothing has been handed over yet,
     * exactly as a parked quest announces what it will pay. One that settles on the spot carries
     * its receipt and nothing else.
     */
    @Test
    void anEarnWhoseRewardsWaitAnnouncesThemAndOneThatSettlesAnnouncesItsReceipt() {
        Map<String, Map<String, Object>> byMoment = new LinkedHashMap<>();
        AchievementEngine engine = engine()
                .feedbackHook((momentId, subject, args) -> byMoment.put(momentId, args))
                .build();
        Achievement waiting = Achievement.builder("patient")
                .criterion(criterion(0, "BREAK_BLOCK", "Copper_Ore", 1))
                .claimReward(RewardSpec.of("test:pay", "Id", "later"))
                .build();
        Achievement settling = Achievement.builder("instant")
                .criterion(criterion(0, "BREAK_BLOCK", "Iron_Ore", 1))
                .autoReward(RewardSpec.of("test:pay", "Id", "now"))
                .build();
        engine.setAchievements(List.of(waiting, settling));

        engine.dispatch(ALICE, "BREAK_BLOCK", "Copper_Ore", null, 1L);
        assertEquals(waiting.claimRewards(), byMoment.get("Achievement_Unlocked").get("rewards"),
                "an earn with nothing paid yet still announces what is waiting");
        assertTrue(paid.isEmpty(), "and nothing has actually been handed over");

        engine.dispatch(ALICE, "BREAK_BLOCK", "Iron_Ore", null, 1L);
        assertEquals(settling.autoRewards(), byMoment.get("Achievement_Unlocked").get("rewards"),
                "an earn that settles carries its receipt alone");
        assertEquals(List.of("now"), paid);
    }

    @Test
    void aGateThatRefusesTheEarnLeavesTheCriteriaMet() {
        List<String> refused = new ArrayList<>(List.of("prospector"));
        AchievementEngine engine = engine()
                .gates(new AchievementGates() {
                    @Override
                    public boolean canUnlock(Subject subject, Achievement achievement,
                            UnlockOccasion occasion) {
                        return !refused.contains(achievement.id());
                    }
                })
                .build();
        Achievement achievement = Achievement.builder("prospector")
                .criterion(criterion(0, "BREAK_BLOCK", "Copper_Ore", 1))
                .build();
        engine.setAchievements(List.of(achievement));

        engine.dispatch(ALICE, "BREAK_BLOCK", "Copper_Ore", null, 1L);
        assertFalse(engine.isUnlocked(ALICE, "prospector"));
        assertTrue(engine.allCriteriaComplete(ALICE, achievement),
                "a refusal must lose nothing: the criteria stay met so the decision can be revisited");

        refused.clear();
        assertEquals(1, engine.selfHeal(ALICE), "and self-heal is what revisits it");
        assertTrue(engine.isUnlocked(ALICE, "prospector"));
    }

    @Test
    void aGateThatFreezesProgressLeavesWhatIsAlreadyRecorded() {
        List<String> frozen = new ArrayList<>();
        AchievementEngine engine = engine()
                .gates(new AchievementGates() {
                    @Override
                    public boolean canProgress(Subject subject, Achievement achievement) {
                        return !frozen.contains(achievement.id());
                    }
                })
                .build();
        Achievement achievement = Achievement.builder("prospector")
                .criterion(criterion(0, "BREAK_BLOCK", "Copper_Ore", 5))
                .build();
        engine.setAchievements(List.of(achievement));

        engine.dispatch(ALICE, "BREAK_BLOCK", "Copper_Ore", null, 2L);
        frozen.add("prospector");
        engine.dispatch(ALICE, "BREAK_BLOCK", "Copper_Ore", null, 2L);

        assertEquals(2, engine.progressOf(ALICE, achievement, 0).current(),
                "freezing stops the counter without touching what is already there");
    }

    @Test
    void anAchievementOutOfCirculationNeitherProgressesNorIsEarned() {
        AchievementEngine engine = engine().build();
        Achievement achievement = Achievement.builder("retired")
                .criterion(criterion(0, "BREAK_BLOCK", "Copper_Ore", 1))
                .available(false)
                .build();
        engine.setAchievements(List.of(achievement));

        engine.dispatch(ALICE, "BREAK_BLOCK", "Copper_Ore", null, 1L);
        assertFalse(engine.isUnlocked(ALICE, "retired"));
        assertEquals(0, engine.progressOf(ALICE, achievement, 0).current());
    }

    /**
     * A retired achievement naming its proof ({@link Achievement#grantedBy()}) is handed over by the self-heal, and
     * by nothing else: once, whatever day the proof is first seen, paying once, its steps then reading done. No proof
     * named, a gate that says no, a gate that throws and a {@code Requires} not met all leave it alone.
     */
    @Test
    void aRetiredAchievementIsGivenOnceWhenItsProofIsSeen() {
        GateSpec proof = GateSpec.of(null, null, new String[] {"old_quest"}, null, null, null, null);
        List<String> proven = new ArrayList<>();
        List<String> closed = new ArrayList<>(List.of("locked"));
        AchievementEngine engine = engine()
                .warn(message -> { })
                .gates(new AchievementGates() {
                    @Override
                    public boolean canProgress(Subject subject, Achievement achievement) {
                        return !closed.contains(achievement.id());
                    }

                    @Override
                    public boolean grantsRetired(Subject subject, Achievement achievement) {
                        if (achievement.id().equals("broken")) {
                            throw new IllegalStateException("a reading that fails");
                        }
                        return proven.contains(subject.name());
                    }
                })
                .build();
        List<Achievement> retired = new ArrayList<>();
        for (String id : List.of("proven", "locked", "broken")) {
            retired.add(Achievement.builder(id).available(false).grantedBy(proof)
                    .criterion(criterion(0, "BREAK_BLOCK", "Copper_Ore", 3))
                    .autoReward(RewardSpec.of("test:pay", "Id", id)).build());
        }
        retired.add(Achievement.builder("kept_only").available(false).build());
        engine.setAchievements(retired);

        assertEquals(0, engine.selfHeal(ALICE), "no proof on the save, so nothing is given");
        proven.add("Alice");
        assertEquals(1, engine.selfHeal(ALICE), "the first look after the proof is there gives it");
        assertEquals(AchievementStatus.CLAIMED, engine.status(ALICE, "proven"));
        assertEquals(3, engine.progressOf(ALICE, retired.get(0), 0).current(), "a feat held never reads 0 of 3");
        assertEquals(0, engine.selfHeal(ALICE), "and it is given once");
        assertEquals(List.of("proven"), paid);
        for (String id : List.of("locked", "broken", "kept_only")) {
            assertFalse(engine.isUnlocked(ALICE, id), id);
        }

        closed.clear();
        assertEquals(1, engine.selfHeal(ALICE), "a Requires that opens later is asked again");
    }

    @Test
    void revokingTakesItBackAndTakesTheCapstoneWithIt() {
        AchievementEngine engine = engine().build();
        Achievement child = Achievement.builder("first")
                .criterion(criterion(0, "BREAK_BLOCK", "Copper_Ore", 1))
                .build();
        Achievement capstone = Achievement.builder("capstone").metaChildren(List.of("first")).build();
        engine.setAchievements(List.of(child, capstone));

        engine.dispatch(ALICE, "BREAK_BLOCK", "Copper_Ore", null, 1L);
        assertTrue(engine.isUnlocked(ALICE, "capstone"));

        assertTrue(engine.revoke(ALICE, "first"));
        assertFalse(engine.isUnlocked(ALICE, "first"));
        assertFalse(engine.isUnlocked(ALICE, "capstone"),
                "a capstone standing on a revoked achievement cannot keep standing");
    }

    @Test
    void resetAllWipesEveryRecordAndEveryMilestoneAndReportsHowMany() {
        AchievementEngine engine = engine()
                .milestone(AchievementMilestone.auto(25, List.of(RewardSpec.of("test:pay", "Id", "bronze"))))
                .build();
        Achievement earned = Achievement.builder("earned").points(30)
                .criterion(criterion(0, "BREAK_BLOCK", "A", 1)).build();
        Achievement halfway = Achievement.builder("halfway")
                .criterion(criterion(0, "BREAK_BLOCK", "B", 2)).build();
        engine.setAchievements(List.of(earned, halfway));
        engine.dispatch(ALICE, "BREAK_BLOCK", "A", null, 1L);
        engine.dispatch(ALICE, "BREAK_BLOCK", "B", null, 1L);
        assertTrue(engine.pin(ALICE, "halfway"));
        assertTrue(engine.isUnlocked(ALICE, "earned"));
        assertEquals(AchievementStatus.CLAIMED, engine.milestoneStatus(ALICE, 25));

        assertEquals(3, engine.resetAll(ALICE), "two achievement ids and one milestone had a record");

        assertFalse(engine.isUnlocked(ALICE, "earned"), "the earn is gone");
        assertEquals(0L, engine.unlockedAt(ALICE, "earned"), "and so is the instant it was earned");
        assertEquals(0, engine.progressOf(ALICE, halfway, 0).current(), "partial progress is gone");
        assertTrue(engine.pinned(ALICE).isEmpty(), "and so is the pin");
        assertEquals(AchievementStatus.LOCKED, engine.milestoneStatus(ALICE, 25),
                "the milestone reads as never reached");
        assertEquals(0, engine.resetAll(ALICE), "a second wipe finds nothing left to wipe");
    }

    // ==================== Meta cascade ====================

    @Test
    void aCapstoneEarnsItselfWhenItsChildrenAreDoneAndCascadesUpwards() {
        AchievementEngine engine = engine().build();
        Achievement one = Achievement.builder("one").criterion(criterion(0, "BREAK_BLOCK", "A", 1)).build();
        Achievement two = Achievement.builder("two").criterion(criterion(0, "BREAK_BLOCK", "B", 1)).build();
        Achievement capstone = Achievement.builder("capstone").metaChildren(List.of("one", "two")).build();
        Achievement grand = Achievement.builder("grand").metaChildren(List.of("capstone")).build();
        engine.setAchievements(List.of(one, two, capstone, grand));

        engine.dispatch(ALICE, "BREAK_BLOCK", "A", null, 1L);
        assertFalse(engine.isUnlocked(ALICE, "capstone"), "one child of two is not the set");

        engine.dispatch(ALICE, "BREAK_BLOCK", "B", null, 1L);
        assertTrue(engine.isUnlocked(ALICE, "capstone"));
        assertTrue(engine.isUnlocked(ALICE, "grand"), "a capstone over a capstone earns itself too");
        assertEquals(new AchievementEngine.CriterionTally(2, 2), engine.tally(ALICE, capstone));
    }

    // ==================== Points and milestones ====================

    @Test
    void onlyEarnedAchievementsWhosePointsCountAddToATotal() {
        AchievementEngine engine = engine().build();
        Achievement worth20 = Achievement.builder("a").points(20)
                .criterion(criterion(0, "BREAK_BLOCK", "A", 1)).build();
        Achievement worth5 = Achievement.builder("b").points(5)
                .criterion(criterion(0, "BREAK_BLOCK", "B", 1)).build();
        Achievement retired = Achievement.builder("c").points(50).countsTowardTotal(false)
                .criterion(criterion(0, "BREAK_BLOCK", "C", 1)).build();
        engine.setAchievements(List.of(worth20, worth5, retired));

        assertEquals(0, engine.points(ALICE));
        assertEquals(25, engine.pointsAvailable(ALICE), "what does not count is not on offer either");

        engine.dispatch(ALICE, "BREAK_BLOCK", "A", null, 1L);
        engine.dispatch(ALICE, "BREAK_BLOCK", "C", null, 1L);
        assertEquals(20, engine.points(ALICE), "the retired one is earned but adds nothing");
        assertEquals(5, engine.pointsAvailable(ALICE));
    }

    @Test
    void aMilestoneIsReachedOnceAndOnlyOnce() {
        AchievementEngine engine = engine()
                .milestone(AchievementMilestone.auto(25, List.of(RewardSpec.of("test:pay", "Id", "bronze"))))
                .milestone(AchievementMilestone.claimable(50,
                        List.of(RewardSpec.of("test:pay", "Id", "silver"))))
                .build();
        Achievement worth30 = Achievement.builder("a").points(30)
                .criterion(criterion(0, "BREAK_BLOCK", "A", 1)).build();
        Achievement worth30b = Achievement.builder("b").points(30)
                .criterion(criterion(0, "BREAK_BLOCK", "B", 1)).build();
        engine.setAchievements(List.of(worth30, worth30b));

        engine.dispatch(ALICE, "BREAK_BLOCK", "A", null, 1L);
        assertEquals(AchievementStatus.CLAIMED, engine.milestoneStatus(ALICE, 25),
                "a milestone with nothing to collect settles at once");
        assertEquals(AchievementStatus.LOCKED, engine.milestoneStatus(ALICE, 50));
        assertEquals(List.of("bronze"), paid);

        engine.dispatch(ALICE, "BREAK_BLOCK", "B", null, 1L);
        assertEquals(AchievementStatus.UNLOCKED, engine.milestoneStatus(ALICE, 50),
                "a milestone with something to collect waits");
        assertEquals(List.of("bronze"), paid, "and pays nothing until it is collected");

        assertTrue(engine.claimMilestone(ALICE, 50));
        assertEquals(List.of("bronze", "silver"), paid);
        assertFalse(engine.claimMilestone(ALICE, 50), "collecting twice pays nothing twice");

        assertEquals(0, engine.checkMilestones(ALICE), "re-checking reaches nothing again");
    }

    // ==================== Pins ====================

    @Test
    void pinsAreCappedOldestFirstAndReclaimedWhenTheyAreEarned() {
        AchievementEngine engine = engine().maxPinned(2).build();
        Achievement one = Achievement.builder("one").criterion(criterion(0, "BREAK_BLOCK", "A", 1)).build();
        Achievement two = Achievement.builder("two").criterion(criterion(0, "BREAK_BLOCK", "B", 1)).build();
        Achievement three = Achievement.builder("three").criterion(criterion(0, "BREAK_BLOCK", "C", 1)).build();
        engine.setAchievements(List.of(one, two, three));

        clock.set(10L);
        assertTrue(engine.pin(ALICE, "one"));
        clock.set(20L);
        assertTrue(engine.pin(ALICE, "two"));
        assertFalse(engine.pin(ALICE, "three"), "the cap holds");
        assertEquals(List.of("one", "two"), engine.pinned(ALICE), "oldest pin first");

        assertFalse(engine.pin(ALICE, "nothing_like_it"), "an unknown id cannot be pinned");

        engine.dispatch(ALICE, "BREAK_BLOCK", "A", null, 1L);
        assertEquals(List.of("two"), engine.pinned(ALICE), "earning it gives its slot back");
        clock.set(30L);
        assertTrue(engine.pin(ALICE, "three"));

        assertFalse(engine.pin(ALICE, "one"), "something already earned is nothing to work toward");
    }

    @Test
    void pinnableIsFalseExactlyWherePinRefusesForAReasonOtherThanTheCap() {
        AtomicBoolean open = new AtomicBoolean(true);
        AchievementEngine engine = engine().build();
        Achievement retiring = Achievement.builder("retiring").available(open::get)
                .criterion(criterion(0, "BREAK_BLOCK", "A", 5)).build();
        Achievement earned = Achievement.builder("earned").criterion(criterion(0, "BREAK_BLOCK", "B", 1)).build();
        Achievement working = Achievement.builder("working").criterion(criterion(0, "BREAK_BLOCK", "C", 5)).build();
        engine.setAchievements(List.of(retiring, earned, working));

        assertFalse(engine.pinnable(ALICE, "nothing_like_it"), "an unknown id");
        assertFalse(engine.pin(ALICE, "nothing_like_it"));

        assertTrue(engine.pin(ALICE, "retiring"));
        open.set(false);
        assertFalse(engine.pinnable(ALICE, "retiring"), "out of circulation");
        assertTrue(engine.store().pins(ALICE).containsKey("retiring"),
                "asking reclaims nothing: the read writes no pin state");
        assertFalse(engine.pin(ALICE, "retiring"));

        engine.dispatch(ALICE, "BREAK_BLOCK", "B", null, 1L);
        assertFalse(engine.pinnable(ALICE, "earned"), "already earned");
        assertFalse(engine.pin(ALICE, "earned"));

        assertTrue(engine.pinnable(ALICE, "working"), "known, in circulation and not earned");
        assertTrue(engine.pin(ALICE, "working"));
    }

    @Test
    void pinnableIgnoresTheCapWhichPinStillHolds() {
        AchievementEngine engine = engine().maxPinned(1).build();
        Achievement one = Achievement.builder("one").criterion(criterion(0, "BREAK_BLOCK", "A", 1)).build();
        Achievement two = Achievement.builder("two").criterion(criterion(0, "BREAK_BLOCK", "B", 1)).build();
        engine.setAchievements(List.of(one, two));
        assertTrue(engine.pin(ALICE, "one"));

        assertTrue(engine.pinnable(ALICE, "two"), "the cap is not its question");
        assertFalse(engine.pin(ALICE, "two"), "the cap holds");
    }

    // ==================== Keyed criteria ====================

    @Test
    void criterionProgressIsKeyedByIdSoReorderingNeverMovesIt() {
        AchievementEngine engine = engine().build();
        Achievement authored = Achievement.builder("prospector")
                .criterion(criterion(0, "BREAK_BLOCK", "Copper_Ore", 5))
                .criterion(criterion(1, "BREAK_BLOCK", "Iron_Ore", 5))
                .build();
        engine.setAchievements(List.of(authored));

        engine.dispatch(ALICE, "BREAK_BLOCK", "Copper_Ore", null, 3L);
        assertEquals(3, engine.progressOf(ALICE, authored, 0).current());
        assertEquals(0, engine.progressOf(ALICE, authored, 1).current());

        // Re-authored with the same two criteria SWAPPED. Progress is stored under each
        // criterion's ID, so the copper tally follows the copper criterion to its new position
        // rather than landing on whatever now sits first - the whole point of keyed criteria.
        Achievement reordered = Achievement.builder("prospector")
                .criterion(criterion(1, "BREAK_BLOCK", "Iron_Ore", 5))
                .criterion(criterion(0, "BREAK_BLOCK", "Copper_Ore", 5))
                .build();
        engine.setAchievements(List.of(reordered));

        assertEquals(0, engine.progressOf(ALICE, reordered, 0).current(),
                "the iron criterion keeps its own (empty) tally wherever it sits");
        assertEquals(3, engine.progressOf(ALICE, reordered, 1).current(),
                "the copper criterion carries its progress with it");
    }

    // ==================== Maintenance ====================

    @Test
    void selfHealIsIdempotentAndNonDestructive() {
        AchievementEngine engine = engine().build();
        Achievement achievement = Achievement.builder("prospector")
                .criterion(criterion(0, "BREAK_BLOCK", "Copper_Ore", 1))
                .build();
        engine.setAchievements(List.of(achievement));

        engine.dispatch(ALICE, "BREAK_BLOCK", "Copper_Ore", null, 1L);
        assertEquals(0, engine.selfHeal(ALICE), "nothing to heal when everything is settled");
        assertTrue(engine.isUnlocked(ALICE, "prospector"), "and nothing already earned is disturbed");
    }

    // ==================== What a moment lists: the receipt after the grant ====================

    /** A kind that only learns what it pays while paying it, standing in for a rolled table. */
    private void registerRollingKind(@Nonnull RewardKindRegistry into, @Nonnull List<String> order,
            @Nonnull List<RewardSpec> rolled) {
        into.register("test:roll", new RewardHandler() {
            @Override
            public void grant(@Nonnull RewardSpec spec, @Nonnull Subject subject) {
                order.add("grant");
            }

            @Override
            public void grant(@Nonnull RewardSpec spec, @Nonnull Subject subject,
                    @Nonnull String sourceId, @Nonnull Consumer<RewardSpec> receipt) {
                grant(spec, subject);
                rolled.forEach(receipt);
            }
        });
    }

    /**
     * The earn moment fires AFTER the immediate rewards are paid and carries what they actually
     * handed over (a rolled table as what it rolled), then what still waits as authored; the
     * collect answers its own receipt and the claim moment carries the same.
     */
    @Test
    void theUnlockMomentFiresAfterTheAutoGrantAndBothMomentsCarryTheReceipt() {
        List<String> order = new ArrayList<>();
        List<RewardSpec> rolled = List.of(
                RewardSpec.of("Item", Map.of("Item", "Coin_Gold", "Count", "3")),
                RewardSpec.of("Item", Map.of("Item", "Gem_Ruby", "Count", "1")));
        RewardKindRegistry kinds = rewards();
        registerRollingKind(kinds, order, rolled);
        Map<String, Map<String, Object>> byMoment = new LinkedHashMap<>();
        AchievementEngine engine = engine()
                .rewardKinds(kinds)
                .feedbackHook((momentId, subject, args) -> {
                    order.add(momentId);
                    byMoment.put(momentId, args);
                })
                .build();
        Achievement achievement = Achievement.builder("prospector")
                .criterion(criterion(0, "BREAK_BLOCK", "Copper_Ore", 1))
                .autoReward(RewardSpec.of("test:roll", "Id", "instant"))
                .claimReward(RewardSpec.of("test:roll", "Id", "later"))
                .build();
        engine.setAchievements(List.of(achievement));

        engine.dispatch(ALICE, "BREAK_BLOCK", "Copper_Ore", null, 1L);

        assertEquals(List.of("grant", "Achievement_Unlocked"), order,
                "the earn is announced after the immediate rewards are paid");
        List<RewardSpec> earned = new ArrayList<>(rolled);
        earned.addAll(achievement.claimRewards());
        assertEquals(earned, byMoment.get("Achievement_Unlocked").get("rewards"),
                "and it carries what the roll produced, not the authored spec, then what waits");

        RewardGrants.GrantOutcome paid = engine.tryClaim(ALICE, achievement);

        assertTrue(paid != null, "the collect answers what it paid");
        assertEquals(rolled, paid.receipt());
        assertEquals(rolled, byMoment.get("Achievement_Claimed").get("rewards"));
        assertEquals(null, engine.tryClaim(ALICE, achievement), "collecting twice answers nothing");
    }

    /** Collecting a points milestone answers what it paid, the same way an achievement's collect does. */
    @Test
    void collectingAMilestoneAnswersTheReceipt() {
        List<RewardSpec> rolled = List.of(
                RewardSpec.of("Item", Map.of("Item", "Coin_Gold", "Count", "3")));
        RewardKindRegistry kinds = rewards();
        registerRollingKind(kinds, new ArrayList<>(), rolled);
        AchievementEngine engine = engine()
                .rewardKinds(kinds)
                .milestone(AchievementMilestone.claimable(25,
                        List.of(RewardSpec.of("test:roll", "Id", "silver"))))
                .build();
        Achievement worth30 = Achievement.builder("a").points(30)
                .criterion(criterion(0, "BREAK_BLOCK", "A", 1)).build();
        engine.setAchievements(List.of(worth30));
        engine.dispatch(ALICE, "BREAK_BLOCK", "A", null, 1L);
        assertEquals(AchievementStatus.UNLOCKED, engine.milestoneStatus(ALICE, 25));

        RewardGrants.GrantOutcome paid = engine.tryClaimMilestone(ALICE, 25);

        assertTrue(paid != null, "the collect answers what it paid");
        assertEquals(rolled, paid.receipt(), "what the roll produced, never the rung's own spec");
        assertEquals(AchievementStatus.CLAIMED, engine.milestoneStatus(ALICE, 25));
        assertEquals(null, engine.tryClaimMilestone(ALICE, 25), "collecting twice answers nothing");
        assertEquals(null, engine.tryClaimMilestone(ALICE, 999), "an unknown rung answers nothing");
    }

    /** A rung whose rewards will not fit refuses NO_ROOM through the gate and keeps waiting, paying nothing. */
    @Test
    void aMilestoneThatWillNotFitRefusesNoRoomAndKeepsWaiting() {
        AtomicBoolean full = new AtomicBoolean(true);
        AchievementEngine engine = engine()
                .gates(new AchievementGates() {
                    @Override
                    public boolean canReceiveMilestoneRewards(Subject subject, AchievementMilestone milestone) {
                        return !full.get();
                    }
                })
                .milestone(AchievementMilestone.claimable(25, List.of(RewardSpec.of("test:pay", "Id", "silver"))))
                .build();
        engine.setAchievements(List.of(Achievement.builder("a").points(30)
                .criterion(criterion(0, "BREAK_BLOCK", "A", 1)).build()));
        engine.dispatch(ALICE, "BREAK_BLOCK", "A", null, 1L);

        ClaimAttempt refused = engine.attemptClaimMilestone(ALICE, 25);
        assertEquals(ClaimAttempt.Refusal.NO_ROOM, ClaimAttempt.refusalOf(refused));
        assertEquals(null, refused.paid());
        assertEquals(AchievementStatus.UNLOCKED, engine.milestoneStatus(ALICE, 25), "a refused collect changes nothing");
        assertEquals(ClaimAttempt.Refusal.NOT_WAITING, ClaimAttempt.refusalOf(engine.attemptClaimMilestone(ALICE, 999)));

        full.set(false);
        assertTrue(engine.attemptClaimMilestone(ALICE, 25).paid() != null, "with room it collects");
        assertEquals(AchievementStatus.CLAIMED, engine.milestoneStatus(ALICE, 25));
    }
}
