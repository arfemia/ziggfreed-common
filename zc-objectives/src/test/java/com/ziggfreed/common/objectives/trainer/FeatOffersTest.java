package com.ziggfreed.common.objectives.trainer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.ziggfreed.common.achievement.Achievement;
import com.ziggfreed.common.achievement.AchievementEngine;
import com.ziggfreed.common.achievement.AchievementStatus;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.objectives.book.ObjectiveBookDeps;
import com.ziggfreed.common.objectives.book.SeenMarks;
import com.ziggfreed.common.objectives.book.achievement.AchievementReader;
import com.ziggfreed.common.occurrence.OccurrenceSource;
import com.ziggfreed.common.progress.ObjectiveDef;
import com.ziggfreed.common.progress.runtime.ProgressionRuntime;
import com.ziggfreed.common.subject.Subject;

/**
 * Which achievements a trainer's tiles list ({@code FeatOffers.entries}): the ones whose {@code track:} tag names a
 * taught track, on that track's tile, with Collect only while the engine says rewards wait, and none switched off.
 */
class FeatOffersTest {

    private static final long NOW = 1_790_000_000_000L;

    private static final Subject ALICE = new Subject(new UUID(0, 9), "Alice", null);

    private final AchievementEngine engine = AchievementEngine.builder().nativeEvents(false).clock(() -> NOW).build();

    @BeforeEach
    @AfterEach
    void reset() {
        ProgressionRuntime.resetForTests();
    }

    @Test
    void anAchievementNamingATaughtTrackIsFiledOnItsTile() {
        engine.setAchievements(List.of(
                feat("blade", "track:swords").build(),
                feat("both", "TRACK:Mining", "track:Swords").build(),
                feat("elsewhere", "track:Bows").build(),
                feat("untagged", "swords").build(),
                feat("secret", "track:Swords").hidden(true).build()));

        assertEquals(List.of("Swords/blade", "Swords/both", "Mining/both"), filed(entries("Swords", "Mining")),
                "one card a track it names, in any case; never an untaught track's, an untagged or a hidden one");
        assertEquals(List.of(), entries("Building"), "a track no achievement names has none");
    }

    @Test
    void collectStandsOnlyWhileRewardsWait() {
        engine.setAchievements(List.of(feat("blade", "track:Swords").build()));
        TrainerEntry undone = entries("Swords").get(0);
        assertFalse(undone.collects());
        assertNull(undone.action());

        engine.store().setStatus(ALICE, "blade", AchievementStatus.UNLOCKED);
        TrainerEntry waiting = entries("Swords").get(0);
        assertTrue(waiting.collects(), "done and unpaid");
        assertTrue(waiting.fromAnywhere(), "collected wherever the player stands, as in the book");

        engine.store().setStatus(ALICE, "blade", AchievementStatus.CLAIMED);
        TrainerEntry paid = entries("Swords").get(0);
        assertFalse(paid.collects());
        assertNull(paid.action());
    }

    @Test
    void oneSwitchedOffLeavesTheTileEvenWhenEarned() {
        engine.setAchievements(List.of(feat("blade", "track:Swords").available(false).build(),
                feat("edge", "track:Swords").build()));
        engine.store().setStatus(ALICE, "blade", AchievementStatus.UNLOCKED);

        assertEquals(List.of("Swords/edge"), filed(entries("Swords")));
    }

    @Nonnull
    private static Achievement.Builder feat(@Nonnull String id, @Nonnull String... tags) {
        return Achievement.builder(id).tags(List.of(tags))
                .criterion(ObjectiveDef.builder("0", "BREAK_BLOCK").amount(1).build())
                .claimReward(RewardSpec.of("item", "Item", "Weapon_Sword"));
    }

    @Nonnull
    private List<TrainerEntry> entries(@Nonnull String... tracks) {
        return FeatOffers.entries(AchievementReader.of(engine, ALICE, ObjectiveBookDeps.builder().build(),
                ALICE.id(), OccurrenceSource.NONE, SeenMarks.NONE, NOW), List.of(tracks));
    }

    @Nonnull
    private static List<String> filed(@Nonnull List<TrainerEntry> entries) {
        return entries.stream().map(e -> e.track() + "/" + e.id()).toList();
    }
}
