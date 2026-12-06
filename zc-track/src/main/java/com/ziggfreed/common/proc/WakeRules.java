package com.ziggfreed.common.proc;

import java.time.LocalDateTime;

import javax.annotation.Nonnull;

/** The two sums {@link WokeSystem} makes about a night in a bed, pure so a test needs no engine. */
final class WakeRules {

    /** What a night the world slept through counts as, in seconds in bed. */
    static final double SLEPT_NIGHT_SECONDS = 3600.0;

    private WakeRules() {
    }

    /** The night a game time belongs to: its day with twelve hours taken back, so a range across midnight is one. */
    static long nightOf(@Nonnull LocalDateTime time) {
        return time.minusHours(12).toLocalDate().toEpochDay();
    }

    /**
     * The amount a lie in a bed that has ended carries, or -1 when it does not count: a night the world slept through
     * counts as at least {@link #SLEPT_NIGHT_SECONDS}; any other counts only when it began in the sleeping hours and
     * lasted at least {@code floor} seconds.
     */
    static double countedSeconds(boolean slumbered, boolean night, double seconds, double floor) {
        if (slumbered) {
            return Math.max(seconds, SLEPT_NIGHT_SECONDS);
        }
        return night && seconds >= floor ? seconds : -1.0;
    }
}
