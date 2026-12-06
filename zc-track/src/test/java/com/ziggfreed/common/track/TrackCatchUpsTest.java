package com.ziggfreed.common.track;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.event.IEvent;
import com.ziggfreed.common.event.NativeEventSeam;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.asset.TrackConfig;
import com.ziggfreed.common.track.asset.TrackCurveAsset;
import com.ziggfreed.common.track.asset.TrackCurveConfig;
import com.ziggfreed.common.track.event.TrackEvents;
import com.ziggfreed.common.track.event.ZigTrackChangedEvent;

/**
 * The write seam's ordering (B373): a write onto a player's climb reads its track and the fold epoch in one snapshot
 * ({@link TrackEpoch#read}), every consumer's catch-up runs at that epoch before the write lands
 * ({@link TrackCatchUps}), and the write's event carries the epoch the catch-up ran at, so a consumer can tell a move
 * made on a climb it caught up from one it did not. Proved four ways: a reader racing a few thousand folds that switch
 * a track on and off never sees one settled epoch name two states (the snapshot is exact, the clamp table's racing
 * shape); a fold landing between a write's read and its write makes the write catch up again at the new epoch before
 * it lands (deterministic); a write made while a fold is still landing on another thread waits it out and lands at the
 * settled epoch its catch-up ran at (two threads); and a catch-up's own writes never start another, while nothing
 * registered leaves a write exactly as before (M513). Every track, curve and player is the test's own, provided under
 * test owners and withdrawn afterwards.
 */
class TrackCatchUpsTest {

    private static final String TRACK = "Zig_Test_Epoch_Track";
    private static final String OTHER = "Zig_Test_Epoch_Other";
    private static final String CURVE = "Zig_Test_Epoch_Curve";
    private static final String TRACK_OWNER = "zc-test-epoch-tracks";
    private static final String LATE_OWNER = "zc-test-epoch-late";
    private static final String CURVE_OWNER = "zc-test-epoch-curve";
    private static final String CATCH_UP_OWNER = "zc-test-epoch";
    private static final UUID PLAYER = UUID.fromString("0b6c5e1a-4f3d-4c2b-9a8e-7d6f5e4c3b2a");

    /** How many of a racing reader's reads must each find a fold round completed since its previous read. */
    private static final int MIN_ROUNDS_SEEN = 100;

    /** How long the writer keeps folding for a reader the machine has not scheduled yet. */
    private static final long OVERLAP_DEADLINE_NANOS = TimeUnit.SECONDS.toNanos(30);

    /** The one live player's climbs, in memory; anyone else is not live here. */
    private static final class MemoryStore implements TrackStore {

        private final Map<TrackKey, TrackRecord> records = new ConcurrentHashMap<>();

        @Override
        public TrackRecord get(@Nonnull TrackKey key) {
            return PLAYER.equals(key.playerId()) ? records.getOrDefault(key, TrackRecord.EMPTY) : null;
        }

        @Override
        public boolean put(@Nonnull TrackKey key, @Nonnull TrackRecord record) {
            if (!PLAYER.equals(key.playerId())) {
                return false;
            }
            records.put(key, record);
            return true;
        }

        @Nonnull
        @Override
        public CompletableFuture<TrackRecord> load(@Nonnull TrackKey key) {
            TrackRecord record = get(key);
            return CompletableFuture.completedFuture(record == null ? TrackRecord.EMPTY : record);
        }
    }

    private final List<ZigTrackChangedEvent> events = new CopyOnWriteArrayList<>();

    @BeforeEach
    void provideTheTracksAndSeatThePlayer() {
        TrackCurveConfig.getInstance().provide(CURVE_OWNER, Map.of(CURVE, TrackCurveAsset.of(CURVE,
                new TrackCurveAsset.Piece[] {TrackCurveAsset.Piece.hybrid(300, 200, 200)}, null, null)));
        TrackConfig.getInstance().provide(TRACK_OWNER, Map.of(TRACK, track(TRACK)));
        TrackStores.register(TrackKey.Subject.PLAYER, new MemoryStore());
        TrackEvents.SEAM.publishTo(new NativeEventSeam.Publisher() {
            @Override
            public <E extends IEvent<Void>> void publish(@Nonnull Class<E> type, @Nonnull Supplier<E> build) {
                if (type == ZigTrackChangedEvent.class) {
                    events.add((ZigTrackChangedEvent) build.get());
                }
            }
        });
    }

    @AfterEach
    void withdrawEverything() {
        TrackCatchUps.register(CATCH_UP_OWNER, null);
        TrackEvents.SEAM.publishTo(null);
        TrackStores.register(TrackKey.Subject.PLAYER, PlayerTrackStore.INSTANCE);
        TrackConfig.getInstance().provide(LATE_OWNER, Map.of());
        TrackConfig.getInstance().provide(TRACK_OWNER, Map.of());
        TrackCurveConfig.getInstance().provide(CURVE_OWNER, Map.of());
    }

    @Test
    void aReaderRacingFoldsNeverSeesOneSettledEpochNameTwoStates() throws InterruptedException {
        TrackConfig tracks = TrackConfig.getInstance();
        Map<Long, Boolean> seen = new ConcurrentHashMap<>();
        AtomicInteger settledLive = new AtomicInteger();
        AtomicInteger settledAbsent = new AtomicInteger();
        Race race = raceReaderAgainstFolds(2_000,
                round -> tracks.provide(LATE_OWNER,
                        round % 2 == 0 ? Map.of(OTHER, track(OTHER)) : Map.<String, TrackAsset>of()),
                () -> {
                    TrackEpoch.Read<Boolean> read = TrackEpoch.read(() -> tracks.live(OTHER) != null);
                    if (!read.settled()) {
                        return false;
                    }
                    boolean live = Boolean.TRUE.equals(read.state());
                    (live ? settledLive : settledAbsent).incrementAndGet();
                    Boolean before = seen.putIfAbsent(read.epoch(), live);
                    return before != null && before != live;
                });

        assertTrue(race.reads() > 0, "the reader ran alongside the folds");
        assertTrue(race.roundsSeen() >= MIN_ROUNDS_SEEN, race::overlapMessage);
        assertTrue(settledLive.get() > 0 && settledAbsent.get() > 0,
                "the reader pinned the track both live and absent: " + settledLive + " and " + settledAbsent);
        assertEquals(0, race.wrongReads(), () -> race.wrongReads() + " read(s) out of " + race.reads()
                + " pinned one settled epoch to both states of the track");
    }

    @Test
    void aFoldLandingBetweenAWritesReadAndItsWriteMakesItCatchUpAgainFirst() {
        List<Long> caughtUpAt = new CopyOnWriteArrayList<>();
        AtomicBoolean folded = new AtomicBoolean();
        TrackCatchUps.register(CATCH_UP_OWNER, (player, trackId, epoch) -> {
            caughtUpAt.add(epoch);
            // The race, made to happen: another track goes live between this write's read and its write.
            if (folded.compareAndSet(false, true)) {
                TrackConfig.getInstance().provide(LATE_OWNER, Map.of(OTHER, track(OTHER)));
            }
        });
        long before = TrackEpoch.now();

        TrackService.Result result = TrackService.set(TrackKey.player(PLAYER, TRACK), 500L, 0.0, "test");

        assertTrue(result.moved(), "the write lands");
        assertEquals(2, caughtUpAt.size(), "the catch-up ran again once the fold moved the epoch: " + caughtUpAt);
        assertEquals(before, caughtUpAt.get(0), "first at the epoch the write read");
        assertNotEquals(caughtUpAt.get(0), caughtUpAt.get(1), "then at the fold's");
        assertEquals(TrackEpoch.now(), caughtUpAt.get(1), "the epoch the fold settled at");
        assertEquals(1, events.size(), "one move");
        assertEquals(caughtUpAt.get(1), events.get(0).epoch(),
                "and it carries the epoch its last catch-up ran at, never the one the fold moved past");
    }

    @Test
    void aWriteMadeWhileAFoldLandsWaitsItOutAndLandsAtTheEpochItsCatchUpRanAt() throws InterruptedException {
        List<Long> caughtUpAt = new CopyOnWriteArrayList<>();
        TrackCatchUps.register(CATCH_UP_OWNER, (player, trackId, epoch) -> caughtUpAt.add(epoch));
        CountDownLatch landing = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread fold = new Thread(() -> TrackEpoch.fold(() -> {
            landing.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }), "epoch-fold");
        fold.start();
        assertTrue(landing.await(5, TimeUnit.SECONDS), "the fold is landing");
        assertEquals(TrackEpoch.UNSETTLED, TrackEpoch.now(), "and no settled epoch can be read while it does");
        Thread releaser = new Thread(() -> {
            try {
                Thread.sleep(10L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            release.countDown();
        }, "epoch-release");
        releaser.start();

        TrackService.Result result = TrackService.set(TrackKey.player(PLAYER, TRACK), 700L, 0.0, "test");
        fold.join(5_000L);
        releaser.join(5_000L);

        assertTrue(result.moved(), "the write lands");
        assertTrue(!caughtUpAt.isEmpty(), "the catch-up ran");
        long last = caughtUpAt.get(caughtUpAt.size() - 1);
        assertNotEquals(TrackEpoch.UNSETTLED, last, "its last run at a settled epoch: " + caughtUpAt);
        assertEquals(TrackEpoch.now(), last, "the one the fold left, so the write read the track after it landed");
        for (long earlier : caughtUpAt.subList(0, caughtUpAt.size() - 1)) {
            assertEquals(TrackEpoch.UNSETTLED, earlier, "a run before it only while the fold was still landing");
        }
        assertEquals(1, events.size());
        assertEquals(last, events.get(0).epoch(), "and the move carries the epoch the catch-up ran at");
    }

    @Test
    void aCatchUpsOwnWritesSkipTheSeamAndNothingRegisteredWritesAsBefore() {
        TrackConfig.getInstance().provide(LATE_OWNER, Map.of(OTHER, track(OTHER)));
        AtomicInteger asked = new AtomicInteger();
        TrackCatchUps.register(CATCH_UP_OWNER, (player, trackId, epoch) -> {
            asked.incrementAndGet();
            // A catch-up moving a climb of its own: that write lands without asking the seam again.
            TrackService.set(TrackKey.player(player, OTHER), 40L, 0.0, "catch-up");
        });
        assertTrue(TrackService.set(TrackKey.player(PLAYER, TRACK), 300L, 0.0, "test").moved());
        assertEquals(1, asked.get(), "one catch-up for one write, its own write never starting another");
        assertEquals(2, events.size(), "the catch-up's move and the write's");
        assertEquals(events.get(0).epoch(), events.get(1).epoch(), "both at the one settled epoch");

        TrackCatchUps.register(CATCH_UP_OWNER, null);
        events.clear();
        assertTrue(TrackService.set(TrackKey.player(PLAYER, TRACK), 900L, 0.0, "test").moved(),
                "with nothing registered a write lands as before");
        assertEquals(1, asked.get(), "and asks nobody");
        assertEquals(TrackEpoch.now(), events.get(0).epoch(), "its move still says the epoch it read");
        assertNotNull(TrackService.read(TrackKey.player(PLAYER, TRACK)));
    }

    // ==================== helpers ====================

    @Nonnull
    private static TrackAsset track(@Nonnull String id) {
        TrackAsset noParent = null;
        try {
            return TrackAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(
                            "{ \"Curve\": \"" + CURVE + "\" }"), noParent,
                    new AssetExtraInfo<>(new AssetExtraInfo.Data(TrackAsset.class, id, null)));
        } catch (Exception e) {
            throw new IllegalStateException("the test's track " + id + " does not decode", e);
        }
    }

    /**
     * What one race saw: the reader's reads, how many of them read wrong, and how many of them found a fold round
     * completed since the reader's previous read.
     */
    private record Race(long reads, int wrongReads, int roundsSeen) {

        String overlapMessage() {
            return "only " + roundsSeen + " of the reader's reads found a fold round completed since its previous read,"
                    + " fewer than " + MIN_ROUNDS_SEEN + ", so the reader did not race the folds";
        }
    }

    /**
     * Races a reader thread, counting each read for which {@code wrongRead} answers true, against {@code round} run on
     * this thread, until at least {@code minRounds} rounds ran and {@link #MIN_ROUNDS_SEEN} of the reader's reads each
     * found a round completed since its previous read (the clamp table's racing shape: starting a thread does not run
     * it, so the writer keeps folding for a reader a loaded machine schedules late, up to
     * {@link #OVERLAP_DEADLINE_NANOS}).
     */
    @Nonnull
    private static Race raceReaderAgainstFolds(int minRounds, @Nonnull IntConsumer round,
            @Nonnull BooleanSupplier wrongRead) throws InterruptedException {
        AtomicBoolean stop = new AtomicBoolean();
        AtomicInteger roundsDone = new AtomicInteger();
        AtomicInteger roundsSeen = new AtomicInteger();
        AtomicInteger wrongReads = new AtomicInteger();
        AtomicLong reads = new AtomicLong();
        List<Throwable> failures = new ArrayList<>();
        Thread reader = new Thread(() -> {
            int lastDone = roundsDone.get();
            try {
                while (!stop.get()) {
                    if (wrongRead.getAsBoolean()) {
                        wrongReads.incrementAndGet();
                    }
                    reads.incrementAndGet();
                    int done = roundsDone.get();
                    if (done != lastDone) {
                        lastDone = done;
                        roundsSeen.incrementAndGet();
                    }
                }
            } catch (Throwable t) {
                synchronized (failures) {
                    failures.add(t);
                }
            }
        }, "epoch-reader");
        reader.start();

        long deadline = System.nanoTime() + OVERLAP_DEADLINE_NANOS;
        for (int i = 0; i < minRounds
                || (roundsSeen.get() < MIN_ROUNDS_SEEN && System.nanoTime() - deadline < 0); i++) {
            round.accept(i);
            roundsDone.incrementAndGet();
        }
        stop.set(true);
        reader.join(5_000L);
        synchronized (failures) {
            assertTrue(failures.isEmpty(), "the reader threw: " + failures);
        }
        return new Race(reads.get(), wrongReads.get(), roundsSeen.get());
    }
}
