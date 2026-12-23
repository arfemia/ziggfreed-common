package com.ziggfreed.common.track;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.grant.Grant;
import com.ziggfreed.common.grant.StatGrant;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.asset.TrackConfig;
import com.ziggfreed.common.track.pick.TrackPickAsset;
import com.ziggfreed.common.track.pick.TrackPicks;
import com.ziggfreed.common.util.Internal;

/**
 * The most a track's talent tree can grant a stat, and which tracks grant one by their own points: the one reading
 * {@link TrackTreeAudit} holds each {@code Tree.Ceilings} entry to, and the one a mod of this library's own family asks
 * when it fits its numbers to what talents give.
 *
 * <p><b>An upper bound, not a build.</b> {@link #peak} spends the track's whole pool ({@link TrackAsset#pointsCap})
 * on the one stat and asks nothing else of the build: prerequisites, levels, branch gates and either-or groups past a
 * pick's first {@code Node} are ignored, and a grant with a {@code While} counts as always on. A grant's {@code Add}
 * and {@code Percent} are summed as written, so a percent of a stat's base is read as that many points.
 *
 * <p><b>When to ask.</b> At {@code BootEvent} or later (registered late, to see a track a module folds at its own
 * {@code BootEvent}), on any thread. The reads here that take no track asset answer from the tracks and picks folded so
 * far, and tracks, picks and pick generators each fold at their own {@code LoadedAssetsEvent}: with the track in and the
 * picks or their generators still to come, {@link #peak} counts only the part of the tree that is there, a believable
 * figure that is too low, not 0. A reload empties a layer before it fills it, so a read during one may come back short
 * too. Nothing is kept here, so a caller that keeps an answer asks again after a track, pick or generator fold (an
 * asset reload, an owner's edit).
 */
@Internal
public final class TrackPeaks {

    /** One way to spend points on a stat: what a rank costs, how many there are, and what each is worth. */
    private record Face(int cost, int ranks, double each) {
    }

    private TrackPeaks() {
    }

    /**
     * The most one build of the switched-on track {@code trackId} (any case) grants {@code stat} (any case), over the
     * picks players can take now ({@link TrackPicks#onTrack}: a pick switched off counts for nothing); 0 when no
     * switched-on track has that id. May be {@link Double#POSITIVE_INFINITY}, as
     * {@link #peak(TrackAsset, Collection, String)} says.
     */
    public static double peak(@Nullable String trackId, @Nonnull String stat) {
        TrackAsset track = TrackConfig.getInstance().live(trackId);
        return track == null ? 0.0 : peak(track, TrackPicks.onTrack(track.getId()), stat);
    }

    /**
     * The most one build of {@code track}'s tree grants {@code stat} (any case) with every point of its pool (pure):
     * the points' own grants once a point, every rank of each pick that costs this track no points, and the best the
     * pool buys among the rest, one face of a {@code Node} at most, each pick to its ranks. Only the tree's own nodes
     * count ({@link #nodes}).
     *
     * <p>{@link Double#POSITIVE_INFINITY}, never clamped here, when a pick that costs this track no points grants the
     * stat with no rank limit, or when the pool itself has no end (no {@code Points.To} and no {@code Cap}) and
     * anything on the tree grants the stat. A caller doing arithmetic with the answer checks for it.
     *
     * @param onTrack the picks on {@code track}, and on no other
     */
    public static double peak(@Nonnull TrackAsset track, @Nonnull Collection<TrackPicks.PickDef> onTrack,
            @Nonnull String stat) {
        String trackId = TrackKey.normalize(track.getId());
        int pool = track.pointsCap();
        double perPoint = amountOn(track.pointsGrants(), stat);
        boolean endless = pool < 0 && perPoint > 0.0;
        double free = 0.0;
        Map<String, List<Face>> choices = new LinkedHashMap<>();
        for (TrackPicks.PickDef pick : nodes(onTrack)) {
            TrackPickAsset asset = pick.asset();
            double each = amountOn(asset.grants(), stat);
            if (each == 0.0) {
                continue;
            }
            endless |= pool < 0 && each > 0.0;
            int ranks = asset.repeatMax();
            boolean priced = asset.costPoints() > 0 && trackId.equals(pick.costPool());
            if (!priced) {
                free += ranks == Integer.MAX_VALUE ? Double.POSITIVE_INFINITY : Math.max(0.0, each * ranks);
                continue;
            }
            String choice = asset.node() != null ? "node:" + asset.node() : "pick:" + pick.id();
            choices.computeIfAbsent(choice, k -> new ArrayList<>()).add(new Face(asset.costPoints(), ranks, each));
        }
        if (pool < 0) {
            return endless ? Double.POSITIVE_INFINITY : 0.0;
        }
        return pool * perPoint + free + bestWithin(pool, choices.values());
    }

    /**
     * The switched-on tracks whose own points grant {@code stat} (any case; their {@code Points.Grants} add more than
     * 0 of it), by id as filed, in {@link TrackConfig#liveTracks}' order; empty when none. A caller picks "every track
     * that deals" by the stat, never by a track's name, so a new track joins from its own file.
     */
    @Nonnull
    public static List<String> grantedByPoints(@Nonnull String stat) {
        List<String> out = new ArrayList<>();
        for (TrackAsset track : TrackConfig.getInstance().liveTracks()) {
            if (amountOn(track.pointsGrants(), stat) > 0.0) {
                out.add(track.getId());
            }
        }
        return List.copyOf(out);
    }

    /**
     * The picks of {@code onTrack} a build spends the tree's points on: bought outright (no choice pick), in no stance
     * (those count only while their face is held) and no trainer's ({@link TrackTreeAudit#trainers}).
     */
    @Nonnull
    static List<TrackPicks.PickDef> nodes(@Nonnull Collection<TrackPicks.PickDef> onTrack) {
        List<TrackPicks.PickDef> out = new ArrayList<>();
        for (TrackPicks.PickDef pick : onTrack) {
            if (!pick.isChoice() && pick.asset().stanceId() == null && !TrackTreeAudit.trainers(pick)) {
                out.add(pick);
            }
        }
        return out;
    }

    /** What one hold of {@code grants} adds to {@code stat}: each Stat grant naming it, Add and Percent as written. */
    static double amountOn(@Nonnull List<Grant> grants, @Nonnull String stat) {
        double total = 0.0;
        for (Grant grant : grants) {
            if (grant instanceof StatGrant granted && granted.stat() != null && granted.stat().equalsIgnoreCase(stat)) {
                total += granted.add() + granted.percent();
            }
        }
        return total;
    }

    /**
     * The most {@code pool} points buy (a knapsack): of each choice (one pick, or a node's faces, one of which may be
     * taken) 0 to its ranks, each rank its cost, worth its value.
     */
    private static double bestWithin(int pool, @Nonnull Collection<List<Face>> choices) {
        double[] best = new double[pool + 1];
        for (List<Face> faces : choices) {
            double[] next = best.clone();
            for (Face face : faces) {
                for (int k = 1; k <= face.ranks() && (long) k * face.cost() <= pool; k++) {
                    int price = k * face.cost();
                    for (int p = pool; p >= price; p--) {
                        next[p] = Math.max(next[p], best[p - price] + k * face.each());
                    }
                }
            }
            best = next;
        }
        double top = 0.0;
        for (double value : best) {
            top = Math.max(top, value);
        }
        return top;
    }
}
