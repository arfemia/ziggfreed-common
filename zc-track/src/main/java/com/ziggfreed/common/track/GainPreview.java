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
 *                  partway, so a page shows the smaller of this and the room left below the cap
 * @param status    whether it pays, or what keeps it from paying
 * @param stoppedBy for {@link Status#STOPPED}, the id of the gain factor that stopped it, as the track names it, where
 *                  one can be named; else null
 * @param terms     what made it so, in the chain's order, folding {@code asked} to {@code landed}
 *                  ({@link GainTerm#fold}); empty unless the status is {@link Status#PAYS} or {@link Status#STOPPED}
 */
public record GainPreview(@Nonnull TrackKey key, double asked, double landed, @Nonnull Status status,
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
        return new GainPreview(key, asked, 0.0, status, null, List.of());
    }

    /** Would it pay? */
    public boolean pays() {
        return status == Status.PAYS;
    }
}
