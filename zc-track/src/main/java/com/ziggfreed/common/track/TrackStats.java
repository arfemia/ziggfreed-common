package com.ziggfreed.common.track;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.grant.Grant;
import com.ziggfreed.common.grant.StatGrant;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.asset.TrackConfig;
import com.ziggfreed.common.track.pick.TrackPicks;
import com.ziggfreed.common.track.stance.TrackStanceAsset;
import com.ziggfreed.common.track.stance.TrackStanceConfig;

/**
 * Which stats a track may give a player, read off its files as the server loaded them: what a page that belongs to one
 * track opens Your Stats on ({@code StatPages.open}). Nothing here is a list to keep: a pick, an option or a pack's
 * track is in it by its own file.
 */
public final class TrackStats {

    private TrackStats() {
    }

    /**
     * Every stat id {@code trackId} (any case) may give, each once, as its files spell it: what its points spent pay
     * first, then its picks in the order its tree lists them, each with what its options grant and, for one that is a
     * face of a stance, what holding that stance grants. Empty for no such track. It says nothing of what a player has.
     */
    @Nonnull
    public static List<String> of(@Nonnull String trackId) {
        Set<String> stats = new LinkedHashSet<>();
        TrackAsset track = TrackConfig.getInstance().live(trackId);
        if (track != null) {
            addGranted(stats, track.pointsGrants());
        }
        for (TrackPicks.PickDef pick : TrackPicks.onTrack(trackId)) {
            addGranted(stats, pick.asset().grants());
            for (TrackPicks.GroupDef group : pick.groups()) {
                for (TrackPicks.OptionDef option : group.options().values()) {
                    addGranted(stats, option.grants());
                }
            }
            TrackStanceAsset.Kind stance = stanceKind(pick);
            if (stance != null) {
                addGranted(stats, stance.whileHeld());
            }
        }
        return List.copyOf(stats);
    }

    private static void addGranted(@Nonnull Set<String> stats, @Nonnull List<Grant> grants) {
        for (Grant grant : grants) {
            if (grant instanceof StatGrant stat && stat.stat() != null) {
                stats.add(stat.stat());
            }
        }
    }

    /** The kind of stance {@code pick} is a face of, whose own grants a holder has with it; null for none. */
    @Nullable
    private static TrackStanceAsset.Kind stanceKind(@Nonnull TrackPicks.PickDef pick) {
        TrackStanceAsset stance = TrackStanceConfig.getInstance().live(pick.asset().stanceId());
        return stance == null ? null : stance.kind(pick.asset().stanceKind());
    }
}
