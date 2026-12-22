package com.ziggfreed.common.achievement;

import javax.annotation.Nonnull;

import com.ziggfreed.common.subject.Subject;

/**
 * The consumer's say over an achievement: whether a subject may make progress on it, may earn it,
 * may be paid for it, and may see it before earning it.
 *
 * <p>The engine owns MECHANICS - matching, counting, earning, paying, points. Everything that needs
 * to know about the game around it is a question asked here, so the engine never grows a switch on a
 * feature being installed, a class being chosen, or a race being won.
 *
 * <p>All of them default to yes, so a consumer overrides only what it actually gates, except
 * {@link #grantsRetired}, which GIVES something out and so defaults to no. Each is called on the
 * dispatch path, so keep them cheap; a gate that throws is reported and treated as a refusal.
 */
public interface AchievementGates {

    /** No gates at all - everything is progressable, earnable, payable, and visible. */
    AchievementGates OPEN = new AchievementGates() {
    };

    /**
     * May this subject make progress on this right now? Refusing freezes the counters without
     * touching what is already recorded, which is what a feature being switched off should do.
     */
    default boolean canProgress(@Nonnull Subject subject, @Nonnull Achievement achievement) {
        return true;
    }

    /**
     * May this subject EARN it, now that everything is met? This is where a claim that only one
     * subject can win is arbitrated: refuse for whoever lost, and the criteria stay met so the
     * decision can be revisited without anything being lost.
     *
     * <p>The {@code occasion} says whether the criteria were met in this very moment or whether a
     * standing state is being re-tested. It never changes the DECISION - a gate that answers
     * differently on the two would hand an achievement out on a login it refused on the day - and it
     * is there for what a refusal is worth SAYING: a race lost once is re-discovered by every later
     * sweep, and only the first of those is news.
     */
    default boolean canUnlock(@Nonnull Subject subject, @Nonnull Achievement achievement,
            @Nonnull UnlockOccasion occasion) {
        return true;
    }

    /**
     * May the rewards reach this subject right now? Refusing parks the payout instead of dropping
     * it - the achievement stays waiting to be collected.
     */
    default boolean canReceiveRewards(@Nonnull Subject subject, @Nonnull Achievement achievement) {
        return true;
    }

    /**
     * May a points milestone's waiting rewards reach this subject right now? The same question as
     * {@link #canReceiveRewards(Subject, Achievement)}, asked of a rung's {@code claimRewards}: refusing
     * keeps the rung waiting to be collected rather than paying it out into nowhere.
     */
    default boolean canReceiveMilestoneRewards(@Nonnull Subject subject, @Nonnull AchievementMilestone milestone) {
        return true;
    }

    /**
     * May this subject SEE it before earning it? Asked on top of the achievement's own
     * {@code hidden} switch, for a listing that depends on the game around it. An achievement
     * already earned is always visible - somebody must be able to see what they have.
     */
    default boolean visible(@Nonnull Subject subject, @Nonnull Achievement achievement) {
        return true;
    }

    /**
     * Do this subject's saved records hold what a RETIRED achievement names as proof of it
     * ({@link Achievement#grantedBy()})? The engine asks it at every self-heal of an achievement that
     * is out of circulation and not yet the subject's, and hands it over on a yes. No by default, and
     * where several gates are registered any one yes is enough: a gate that does not read the proof
     * has nothing to say about it, which must neither grant nor block.
     */
    default boolean grantsRetired(@Nonnull Subject subject, @Nonnull Achievement achievement) {
        return false;
    }
}
