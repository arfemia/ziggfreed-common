package com.ziggfreed.common.track;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The tracks' fold epoch: one number that moves with every fold able to change which tracks are usable or what one
 * is (the track layers, {@code asset.TrackConfig}, and the curve layers, {@code asset.TrackCurveConfig}), read in the
 * same snapshot as a track's live state ({@link #read}), so a write can tell "this track became live or changed since
 * I last caught this subject up" with no window between the two.
 *
 * <p>A fold runs its layer change inside {@link #fold}: the epoch moves once before the change can be seen and once
 * after, and a counter of folds landing is held up while it runs. A snapshot reads the epoch, the landing count, the
 * state and the epoch again; it is settled only when both epochs agree and nothing was landing, and then its epoch
 * names exactly the folds whose changes the state shows: a change visible to the state read was preceded by its
 * fold's first move, which the second epoch read would see. Anything else reads {@link #UNSETTLED}, which no settled
 * epoch equals. Two settled snapshots with one epoch saw the same layers. Lock-free: a reader never waits on a fold,
 * and a fold never waits on a reader.
 *
 * <p>The write seam that uses it is {@link TrackCatchUps}: {@code TrackService}'s writes read the track and the epoch
 * together, let a consumer catch the subject up at that epoch first, and carry the epoch the write landed under on
 * {@code ZigTrackChangedEvent.epoch()}. Any thread.
 */
public final class TrackEpoch {

    /** No settled epoch: a fold was landing while the snapshot was read, or the firer did not say. Never settled. */
    public static final long UNSETTLED = -1L;

    /** Moves twice per fold (before and after its change); only ever grows. */
    private static final AtomicLong EPOCH = new AtomicLong();

    /** How many folds are changing their layers right now. */
    private static final AtomicInteger LANDING = new AtomicInteger();

    private TrackEpoch() {
    }

    /** A state read in one snapshot with the epoch it stood at ({@link #UNSETTLED} when it could not be pinned). */
    public record Read<T>(@Nullable T state, long epoch) {

        /** Was the state read with no fold landing, so {@link #epoch} names it? */
        public boolean settled() {
            return epoch != UNSETTLED;
        }
    }

    /**
     * Run {@code change}, a fold's change to the layers a track's live state is read from, as one fold: the epoch
     * moves before it and after it, and the fold counts as landing while it runs, so no snapshot taken across it
     * settles. Run it inside the fold's own lock; it never blocks. Any thread.
     */
    public static void fold(@Nonnull Runnable change) {
        LANDING.incrementAndGet();
        EPOCH.incrementAndGet();
        try {
            change.run();
        } finally {
            EPOCH.incrementAndGet();
            LANDING.decrementAndGet();
        }
    }

    /**
     * The epoch now, or {@link #UNSETTLED} while a fold is landing: what a consumer's catch-up reads before it reads
     * the tracks, so a fold landing after this read moves the epoch past the value it keeps. Any thread.
     */
    public static long now() {
        long epoch = EPOCH.get();
        return LANDING.get() == 0 ? epoch : UNSETTLED;
    }

    /**
     * {@code state} read in one snapshot with the epoch: settled, its epoch names exactly the folds whose changes
     * {@code state} saw; else {@link #UNSETTLED}. Any thread; {@code state} runs once.
     */
    @Nonnull
    public static <T> Read<T> read(@Nonnull Supplier<T> state) {
        long before = EPOCH.get();
        boolean landing = LANDING.get() != 0;
        T value = state.get();
        long after = EPOCH.get();
        return new Read<>(value, landing || before != after ? UNSETTLED : before);
    }

    /** Is a fold changing its layers right now? Any thread. */
    public static boolean landing() {
        return LANDING.get() != 0;
    }
}
