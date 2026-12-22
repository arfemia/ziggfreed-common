package com.ziggfreed.common.track.gain;

import javax.annotation.Nonnull;

import com.ziggfreed.common.track.GainTerm;
import com.ziggfreed.common.track.TrackText;
import com.ziggfreed.common.track.world.TrackRules;
import com.ziggfreed.common.track.world.TrackWorldRules;

/**
 * The {@value GainFactors#WORLD} factor: the world's track rules ({@link TrackWorldRules}) for the track, as a fixed
 * multiplier the plan keeps until the player changes world or the rules load again: 0 where the world turns the
 * track off, the most specific {@code Multiplier} written for it otherwise (an every-track or category one only as a
 * cut on a track that keeps to its own pool, R1248), nothing at all in a world no rules name.
 */
final class WorldGainFactor implements GainFactor {

    public static final WorldGainFactor INSTANCE = new WorldGainFactor();

    /** What a player reads where the world turns the track off. */
    private static final String STOPS = TrackText.PREFIX + "gain.stopped.world";

    private WorldGainFactor() {
    }

    @Nonnull
    @Override
    public GainStep compile(@Nonnull GainScope scope) {
        TrackRules rules = TrackWorldRules.forWorld(scope.world());
        return rules == null ? GainStep.NONE : GainStep.times(GainTerm.WORLD, rules.gainMultiplier(scope.trackId(),
                scope.categoryId(), scope.def().asset().pooled()), STOPS);
    }
}
