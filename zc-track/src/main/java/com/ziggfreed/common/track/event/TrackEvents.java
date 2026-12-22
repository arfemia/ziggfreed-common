package com.ziggfreed.common.track.event;

import java.util.List;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.event.NativeEventSeam;
import com.ziggfreed.common.track.TrackChange;
import com.ziggfreed.common.track.TrackEpoch;
import com.ziggfreed.common.track.boost.BoostRun;
import com.ziggfreed.common.util.Internal;

/**
 * Where the track module's native events go: the shared engine bus, through one {@link NativeEventSeam} (built
 * only when something listens, never throwing). A test observes them with {@code publishTo}.
 */
@Internal
public final class TrackEvents {

    /** The module's event family; a test routes it with {@code publishTo}. */
    public static final NativeEventSeam SEAM = new NativeEventSeam("[track]");

    private TrackEvents() {
    }

    public static void fireChanged(@Nonnull TrackChange change) {
        fireChanged(change, Double.NaN);
    }

    /** {@link #fireChanged(TrackChange)}, saying what the write asked for ({@code ZigTrackChangedEvent.asked}). */
    public static void fireChanged(@Nonnull TrackChange change, double asked) {
        fireChanged(change, asked, TrackEpoch.UNSETTLED);
    }

    /**
     * {@link #fireChanged(TrackChange, double)}, saying the fold epoch the write read its track under
     * ({@code ZigTrackChangedEvent.epoch}, {@link TrackEpoch}).
     */
    public static void fireChanged(@Nonnull TrackChange change, double asked, long epoch) {
        SEAM.fire("ZigTrackChanged", ZigTrackChangedEvent.class, () -> ZigTrackChangedEvent.of(change, asked, epoch));
    }

    /** The picks on {@code trackId} changed for {@code playerId}; built only when something listens. */
    public static void firePicksChanged(@Nonnull UUID playerId, @Nonnull String trackId,
            @Nonnull ZigTrackPicksChangedEvent.Change change, @Nullable String pickId, @Nullable String slot,
            @Nonnull List<String> options) {
        SEAM.fire("ZigTrackPicksChanged", ZigTrackPicksChangedEvent.class,
                () -> new ZigTrackPicksChangedEvent(playerId, trackId, change, pickId, slot, options));
    }

    /** A face {@code playerId} holds in {@code stanceId} changed; built only when something listens. */
    public static void fireStanceChanged(@Nonnull UUID playerId, @Nonnull String stanceId, @Nonnull String slotId,
            @Nonnull String faceId, @Nonnull ZigStanceChangedEvent.Change change) {
        SEAM.fire("ZigStanceChanged", ZigStanceChangedEvent.class,
                () -> new ZigStanceChangedEvent(playerId, stanceId, slotId, faceId, change));
    }

    /** A boost started: {@code boostId}, of {@code scope}'s word, by the player {@code playerId} (null for nobody). */
    public static void fireBoostStarted(@Nonnull String boostId, @Nonnull String scope, @Nullable UUID playerId,
            @Nonnull BoostRun run) {
        SEAM.fire("ZigBoostStarted", ZigBoostStartedEvent.class, () -> new ZigBoostStartedEvent(boostId, scope,
                playerId, run.percent(), run.startedAt(), run.endsAt(), run.by()));
    }
}
