package com.ziggfreed.common.track;

import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.util.SafeLog;

/**
 * Before a write lands on a player's default climb, each consumer that keeps a copy of climbs elsewhere (its own
 * older save, a value it moves onto a track the first time the track is live) catches that player up at the epoch
 * the write read the track under ({@link TrackEpoch}): the seam that keeps a gain from landing on a climb that became
 * live, or changed, since the consumer last moved its copy across. {@code TrackService}'s writes ({@code add},
 * {@code explain}, {@code addExact}, both {@code set}s and {@code prestige}) read the track and the epoch in one
 * snapshot, call {@link #before} with them, read them again, and go on only once the epoch held across the catch-up
 * (a few rounds at most, each waiting out a fold still landing); the event the write fires carries that epoch
 * ({@code ZigTrackChangedEvent.epoch()}), so a consumer's write-back can tell a move caught up at its epoch.
 *
 * <p>A catch-up runs on the writer's thread (the live subject's own) and may write tracks itself: those writes, and
 * any other write for the same player made while one of its catch-ups runs on this thread, skip the seam, so a
 * catch-up never starts another. A catch-up that throws is said once and the write goes on. Nothing registered (a
 * server running the library alone, M513), a write is exactly as before: one snapshot, no round.
 */
public final class TrackCatchUps {

    /**
     * One consumer's catch-up: {@code player}'s climbs brought up to date with {@code epoch} (the epoch the write read
     * {@code trackId}, lower-cased, under; {@link TrackEpoch#UNSETTLED} when a fold was landing) before the write
     * lands. Quick when nothing moved since its last catch-up at that epoch; on the player's own thread.
     */
    @FunctionalInterface
    public interface CatchUp {
        void before(@Nonnull UUID player, @Nonnull String trackId, long epoch);
    }

    /** How many rounds a write gives the epoch to hold across the catch-ups before it lands anyway. */
    static final int ROUNDS = 4;

    /** How long a round waits for a fold still landing, at most, before it reads again. */
    static final long LANDING_WAIT_NANOS = 50_000_000L;

    /** Each consumer's catch-up by its owner id (lower-cased), asked in owner id order. */
    private static final Map<String, CatchUp> BY_OWNER = new ConcurrentHashMap<>();

    /** The players whose catch-ups run on this thread now, whose writes skip the seam. */
    private static final ThreadLocal<Set<UUID>> CATCHING_UP = ThreadLocal.withInitial(HashSet::new);

    /** Owners whose catch-up threw, said once each until they register again. */
    private static final Set<String> SAID = ConcurrentHashMap.newKeySet();

    private TrackCatchUps() {
    }

    /** Register {@code owner}'s catch-up, replacing what it registered before; null withdraws it. Any thread. */
    public static void register(@Nonnull String owner, @Nullable CatchUp catchUp) {
        String key = owner.trim().toLowerCase(Locale.ROOT);
        SAID.remove(key);
        if (catchUp == null) {
            BY_OWNER.remove(key);
        } else {
            BY_OWNER.put(key, catchUp);
        }
    }

    /** Does any consumer catch players up before a write? */
    public static boolean any() {
        return !BY_OWNER.isEmpty();
    }

    /**
     * The track a write on {@code key} lands on, read in one snapshot with the epoch, every consumer having caught the
     * player up at that epoch first ({@link TrackService}'s writes call this in place of a plain {@code def} read). A
     * key that is not a player's default climb, a write a catch-up makes, and a server where nothing registered take
     * the first snapshot as it is. Otherwise each round runs the catch-ups at the snapshot's epoch and reads again,
     * until the epoch holds across them; while a fold is landing a round waits it out first, never past
     * {@link #LANDING_WAIT_NANOS}. After {@link #ROUNDS} rounds with no round holding, the last snapshot's track stands
     * and its epoch reads {@link TrackEpoch#UNSETTLED}, since no catch-up ran at it. The live subject's thread.
     */
    @Nonnull
    static TrackEpoch.Read<TrackDef> caughtUp(@Nonnull TrackKey key) {
        TrackEpoch.Read<TrackDef> read = TrackEpoch.read(() -> TrackService.def(key.track()));
        UUID player = key.playerId();
        if (read.state() == null || player == null || !key.isDefault() || BY_OWNER.isEmpty()
                || CATCHING_UP.get().contains(player)) {
            return read;
        }
        for (int round = 0; round < ROUNDS; round++) {
            if (!read.settled()) {
                read = afterLanding(key);
            }
            TrackDef def = read.state();
            if (def == null) {
                return read;
            }
            runCatchUps(player, def.id().toLowerCase(Locale.ROOT), read.epoch());
            // Nothing folded since the read (the epoch still settled where it stood): its state is the state now.
            if (read.settled() && TrackEpoch.now() == read.epoch()) {
                return read;
            }
            TrackEpoch.Read<TrackDef> again = TrackEpoch.read(() -> TrackService.def(key.track()));
            if (again.settled() && again.epoch() == read.epoch()) {
                return again;
            }
            read = again;
        }
        // No round held: the last read's epoch is one no catch-up ran at, so the write says none.
        return new TrackEpoch.Read<>(read.state(), TrackEpoch.UNSETTLED);
    }

    /** A snapshot of {@code key}'s track taken once no fold is landing, or after the wait runs out. */
    @Nonnull
    private static TrackEpoch.Read<TrackDef> afterLanding(@Nonnull TrackKey key) {
        long deadline = System.nanoTime() + LANDING_WAIT_NANOS;
        while (TrackEpoch.landing() && System.nanoTime() - deadline < 0) {
            Thread.onSpinWait();
        }
        return TrackEpoch.read(() -> TrackService.def(key.track()));
    }

    /** Every consumer's catch-up for {@code player} at {@code epoch}, in owner id order, this thread marked inside. */
    private static void runCatchUps(@Nonnull UUID player, @Nonnull String trackId, long epoch) {
        Set<UUID> inside = CATCHING_UP.get();
        inside.add(player);
        try {
            for (Map.Entry<String, CatchUp> entry : new TreeMap<>(BY_OWNER).entrySet()) {
                try {
                    entry.getValue().before(player, trackId, epoch);
                } catch (Throwable t) {
                    if (SAID.add(entry.getKey())) {
                        SafeLog.warn("[track] the catch-up '" + entry.getKey() + "' failed before a write on '"
                                + trackId + "', so the write goes on: " + t.getMessage());
                    }
                }
            }
        } finally {
            inside.remove(player);
        }
    }
}
