package com.ziggfreed.common.track.source;

import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.track.curve.PaceTable;

import com.ziggfreed.common.util.SafeLog;

/**
 * Climbs a consumer keeps itself, beside the tracks: a source may name one as its {@code Track} (or a route answer
 * it), and the source's matched row is paid through the consumer, after every knob, as a track's would be. For a
 * consumer whose older climbs have no track yet (a skill no track file names), so its sources still pay in the one
 * table they share with the tracks, never through a matcher of its own. The library keeps none (M513): with nothing
 * registered a source naming no track pays nothing, as always.
 *
 * <p>One consumer registers at setup; a second registration replaces the first. A change to which ids it keeps is
 * followed by {@link TrackSources#invalidate()}, so the next moment folds the sources again.
 */
public final class OwnClimbs {

    /** A consumer's own climbs. */
    public interface Keeper {

        /** Does this consumer keep a climb under {@code trackId} (any case) that no track holds? */
        boolean keeps(@Nonnull String trackId);

        /** {@code player}'s current level on that climb, 1 when it cannot be read. World thread. */
        int level(@Nonnull UUID player, @Nonnull String trackId);

        /**
         * Pay {@code amount} onto {@code player}'s climb {@code trackId}, labelled {@code label} (the source's, as a
         * track gain is), at once. World thread.
         */
        void pay(@Nonnull UUID player, @Nonnull String trackId, double amount, @Nonnull String label);

        /**
         * The Pace (minutes of play at a level) of the climb {@code trackId}, which a source row priced in minutes
         * is worth by; {@link PaceTable#NONE} (the default) when the climb has none, so such a row pays nothing and
         * the track audit says so.
         */
        @Nonnull
        default PaceTable pace(@Nonnull String trackId) {
            return PaceTable.NONE;
        }
    }

    @Nullable
    private static volatile Keeper keeper;

    private OwnClimbs() {
    }

    /** Register the consumer's own climbs, replacing any registered before. Setup. */
    public static void register(@Nonnull Keeper climbs) {
        keeper = climbs;
        TrackSources.invalidate();
    }

    /** Take the registration out (a test). */
    public static void clear() {
        keeper = null;
        TrackSources.invalidate();
    }

    /** Does a consumer keep {@code trackId} as a climb of its own? */
    static boolean keeps(@Nullable String trackId) {
        Keeper held = keeper;
        if (held == null || trackId == null || trackId.isBlank()) {
            return false;
        }
        try {
            return held.keeps(trackId.trim());
        } catch (Throwable t) {
            SafeLog.fine("[track] a consumer's own climbs could not say whether they keep '" + trackId + "': "
                    + t.getMessage());
            return false;
        }
    }

    /** The Pace of the own climb {@code trackId}, {@link PaceTable#NONE} when no consumer keeps it or it has none. */
    @Nonnull
    public static PaceTable pace(@Nullable String trackId) {
        Keeper held = keeper;
        if (held == null || !keeps(trackId)) {
            return PaceTable.NONE;
        }
        try {
            return held.pace(trackId.trim());
        } catch (Throwable t) {
            return PaceTable.NONE;
        }
    }

    /** Does a consumer keep {@code trackId} as a climb of its own? For the track audit. */
    public static boolean owns(@Nullable String trackId) {
        return keeps(trackId);
    }

    /** {@code player}'s level on the own climb {@code trackId}, 1 when it cannot be read. */
    static int level(@Nonnull UUID player, @Nonnull String trackId) {
        Keeper held = keeper;
        if (held == null) {
            return 1;
        }
        try {
            return Math.max(1, held.level(player, trackId));
        } catch (Throwable t) {
            return 1;
        }
    }

    /** Pay onto the own climb {@code trackId}; nothing when no consumer keeps it. */
    static void pay(@Nonnull UUID player, @Nonnull String trackId, double amount, @Nonnull String label) {
        Keeper held = keeper;
        if (held == null || !(amount > 0.0)) {
            return;
        }
        try {
            held.pay(player, trackId, amount, label);
        } catch (Throwable t) {
            SafeLog.warn("[track] a consumer's own climb '" + trackId + "' could not be paid: " + t.getMessage());
        }
    }
}
