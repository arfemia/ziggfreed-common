package com.ziggfreed.common.proc;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nullable;

import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.track.TrackReading;
import com.ziggfreed.common.track.TrackService;
import com.ziggfreed.common.track.pick.PickService;
import com.ziggfreed.common.track.pick.TrackPicks;
import com.ziggfreed.common.track.stance.Stances;
import com.ziggfreed.common.world.near.RoomBuilders;

/**
 * The {@code Pick} kind of {@link RoomBuilders}: does the player who placed a block hold the talent {@code Track/Pick}?
 * A player who is live is read as {@code ziggfreedcommon:track_pick} reads. One who is offline is read from their saved
 * climb ({@link TrackService#load}, off the world thread) and the answer kept for {@link #KEEP_NANOS}; the first ask
 * answers no and starts that load, so {@link #warm} is run when a player lies down and the answer is there by the time
 * they wake. An offline builder's talent is so counted once their file has been read.
 */
final class RoomBuilderPicks {

    /** How long an offline builder's answer is kept (ten minutes). */
    static final long KEEP_NANOS = 600_000_000_000L;

    private static final Map<String, long[]> KNOWN = new ConcurrentHashMap<>();
    private static final Set<String> LOADING = ConcurrentHashMap.newKeySet();

    private RoomBuilderPicks() {
    }

    static void register() {
        RoomBuilders.register("Pick", RoomBuilderPicks::holds);
    }

    static boolean holds(UUID placer, @Nullable String param) {
        int slash = param == null ? -1 : param.indexOf('/');
        if (slash <= 0) {
            return false;
        }
        String track = param.substring(0, slash).trim();
        String pick = param.substring(slash + 1).trim();
        try {
            TrackKey key = TrackKey.player(placer, track);
            if (TrackService.read(key) != null) {
                return PickService.liveCount(placer, track, pick) > 0;
            }
            String memo = placer + "|" + track + "/" + pick;
            long now = System.nanoTime();
            long[] known = KNOWN.get(memo);
            if (known != null && now - known[1] < KEEP_NANOS) {
                return known[0] == 1L;
            }
            if (LOADING.add(memo)) {
                TrackService.load(key).whenComplete((TrackReading reading, Throwable failed) -> {
                    boolean held = failed == null && reading != null && TrackPicks.liveCount(TrackPicks.onTrack(reading.def().id()), reading.record().picks(), pick,
                            Stances.counts(placer)) > 0;
                    KNOWN.put(memo, new long[] {held ? 1L : 0L, System.nanoTime()});
                    LOADING.remove(memo);
                });
            }
            return known != null && known[0] == 1L;
        } catch (Throwable t) {
            return false;
        }
    }
}
