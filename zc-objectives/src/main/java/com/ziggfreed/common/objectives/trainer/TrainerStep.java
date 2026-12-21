package com.ziggfreed.common.objectives.trainer;

import javax.annotation.Nonnull;

/**
 * Where one lesson stands for the player, as the trainer's page draws it among its skill's steps: its {@link State};
 * how many ranks of it the player holds when it is learned again and again ({@code ranks}, 0 for a lesson learned once,
 * so a held rank never reads as never learned); the level it opens at; and the player's level on its track (0 when
 * unknown), which the skill's tile shows. An entry with no step is a card only (a quest, a service).
 */
public record TrainerStep(@Nonnull State state, int ranks, int opensAt, int level) {

    /** What a step reads as at a glance. */
    public enum State {
        /** Learned, as often as it may be. */
        LEARNED,
        /** Ready to learn now. */
        READY,
        /** Not yet: a level, points or a price still to reach. */
        LATER,
        /** Held back by something else first: another lesson, a path already chosen, a rule. */
        LOCKED
    }

    public TrainerStep {
        state = state == null ? State.LOCKED : state;
        ranks = Math.max(0, ranks);
        opensAt = Math.max(0, opensAt);
        level = Math.max(0, level);
    }

    /** Ready to learn now. */
    public boolean ready() {
        return state == State.READY;
    }

    /** Learned as often as it may be. */
    public boolean learned() {
        return state == State.LEARNED;
    }
}
