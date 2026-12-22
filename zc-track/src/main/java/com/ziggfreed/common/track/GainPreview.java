package com.ziggfreed.common.track;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * What a gain would pay a player now, and why ({@link TrackService#preview}): the paying chain's own answer, asked
 * without paying. True as it is read; a boost may end before the next gain.
 *
 * @param key       whose climb, on which track: the one asked, or for a derived track the source a gain on it lands on;
 *                  a reader names and reads the climb by this key, never by the one it asked
 * @param asked     what was asked
 * @param landed    what the chain makes of it; 0 unless {@link Status#PAYS}. It ignores a cap that cuts the gain
 *                  partway, so a page shows {@link #paid} as what the player gets
 * @param room      what the climb can still take before it stands at the most the track, or a step's lower level cap
 *                  for this player, allows; 0 unless {@link Status#PAYS} or {@link Status#STOPPED}
 * @param status   whether it pays, or what keeps it from paying
 * @param stoppedBy for {@link Status#STOPPED}, the id of the gain factor that stopped it, as the track names it, where
 *                  one can be named; else null
 * @param terms     what made it so, in the chain's order, folding {@code asked} to {@code landed}
 *                  ({@link GainTerm#fold}); empty unless the status is {@link Status#PAYS} or {@link Status#STOPPED}
 */
public record GainPreview(@Nonnull TrackKey key, double asked, double landed, long room, @Nonnull Status status,
        @Nullable String stoppedBy, @Nonnull List<GainTerm> terms) {

    /** The {@link GainCall#source()} of the call a preview runs, by which a step may know that nobody asked for real. */
    public static final String SOURCE = "preview";

    /** What a gain would meet. More may be added: a {@code switch} over this keeps a default. */
    public enum Status {
        /** It pays. */
        PAYS,
        /** The player does not meet the track's {@code Requires}. */
        LOCKED,
        /** A step of the chain lets nothing through ({@link GainPreview#stoppedBy}). */
        STOPPED,
        /** The climb stands at the most the track, or a step's lower level cap for this player, allows. */
        AT_TOP,
        /**
         * There is nothing to ask: no such track on this server, no climb read here (offline, between worlds), a derived
         * track that sums its sources, or an amount that is not above 0.
         */
        UNAVAILABLE
    }

    public GainPreview {
        terms = List.copyOf(terms);
    }

    /** One that pays nothing for {@code status}, with nothing more to say. */
    @Nonnull
    static GainPreview none(@Nonnull TrackKey key, double asked, @Nonnull Status status) {
        return new GainPreview(key, asked, 0.0, 0L, status, null, List.of());
    }

    /** Would it pay? */
    public boolean pays() {
        return status == Status.PAYS;
    }

    /** What the climb would really take of {@link #landed}: no more than the {@link #room} left under its cap. */
    public double paid() {
        return Math.min(landed, (double) room);
    }

    /**
     * The full lang key of what a player reads for a stopped gain, as the step that stopped it ({@link #stoppedBy}) said
     * it ({@link GainTerm#because}), {@code {0}} the track's name. Null for one that pays, and where that step gave no
     * reason or cannot be named: another step's reason is never given for it.
     */
    @Nullable
    public String whyStopped() {
        if (status != Status.STOPPED) {
            return null;
        }
        for (GainTerm term : terms) {
            if (term.counts() && term.stops() != null && term.step().equalsIgnoreCase(stoppedBy)) {
                return term.stops();
            }
        }
        return null;
    }
}
