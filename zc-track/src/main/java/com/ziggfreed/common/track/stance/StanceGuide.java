package com.ziggfreed.common.track.stance;

import javax.annotation.Nonnull;

import com.ziggfreed.common.ui.kit.Tick;

/**
 * The how-to-start steps a stance's page shows in an open slot holding nothing, read from where the player stands:
 * first get a face (learn one from the trainer who teaches the stance's faces), then hold it. Shown only while an
 * open slot is empty; the first step done once the player owns a face they could hold now, the second the one to do
 * then. A player whose only faces not held are of a kind already held as often as its cap allows is asked for a face
 * of another kind. With every open slot holding a face there is nothing to teach and no steps show. Pure: the page
 * counts, this decides.
 *
 * @param shown     whether the steps show at all (an open slot holds nothing)
 * @param started   whether the player already holds a face (the steps then read as filling another slot)
 * @param otherKind whether the face to get must be of another kind (every owned face not held is of a full kind)
 * @param learn     the first step's tick: getting a face to hold
 * @param hold      the second step's tick: holding it here
 */
record StanceGuide(boolean shown, boolean started, boolean otherKind, @Nonnull Tick learn, @Nonnull Tick hold) {

    /** No steps: every open slot holds a face, or none is open. */
    static final StanceGuide HIDDEN = new StanceGuide(false, false, false, Tick.NONE, Tick.NONE);

    /**
     * The steps for a player owning {@code holdable} faces they could hold now (owned, not held, no rule of the
     * stance against it: only the place or the price may still stand in the way) and {@code kindFull} more kept only
     * by their kind's cap, holding {@code held} faces, with {@code openEmpty} open slots holding nothing.
     */
    @Nonnull
    static StanceGuide of(int holdable, int kindFull, int held, int openEmpty) {
        if (openEmpty <= 0) {
            return HIDDEN;
        }
        boolean ready = holdable > 0;
        return new StanceGuide(true, held > 0, !ready && kindFull > 0, ready ? Tick.DONE : Tick.CURRENT,
                ready ? Tick.CURRENT : Tick.AHEAD);
    }

    /** Is getting a face the step to do now (so the page offers the way to the trainer who teaches them)? */
    boolean learning() {
        return shown && learn == Tick.CURRENT;
    }
}
