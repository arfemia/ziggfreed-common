package com.ziggfreed.common.track;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.event.IEvent;
import com.ziggfreed.common.event.NativeEventSeam;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.progress.gate.GateEpochs;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.asset.TrackConfig;
import com.ziggfreed.common.track.asset.TrackCurveAsset;
import com.ziggfreed.common.track.asset.TrackCurveConfig;
import com.ziggfreed.common.track.event.TrackEvents;

/**
 * Slice E of the performance round (perf.md): what one track reading and one gain cost in the library's track engine,
 * timed over the real {@link TrackService} with an in-memory store, no client and no boot. Off unless
 * {@code -DexportPerfEvents=true}; asserts nothing; writes its table to {@code build/perf/PerfEventHarness.txt} and to
 * standard out.
 *
 * <p>A reading is what every {@code ziggfreedcommon:track_*} factor asks (a proc's {@code Requires} on a talent reads
 * one per {@code track_pick} it names; the MMO ships 499 such references on its 356 Hit procs, counted), so its cost
 * times that count is what a hit's proc gates pay in track reads alone. The gain is one {@link TrackService#add} on a
 * track with the shape of the MMO's {@code Mmo_Skill} unlock ladder (six rows), the move committed, its unlock plan
 * worked out and its event fired; no live entity, so the gain factors that read one (and the HUD, and the MMO's
 * write-back) are not in it. The test JVM is C1-only, so compare before with after, not with a tick.
 */
@EnabledIfSystemProperty(named = "exportPerfEvents", matches = "true")
class PerfEventHarness {

    private static final String TRACK = "Zig_Perf_Event_Track";
    private static final String CURVE = "Zig_Perf_Event_Curve";
    private static final String TRACK_OWNER = "zc-perf-event-tracks";
    private static final String CURVE_OWNER = "zc-perf-event-curve";
    private static final UUID PLAYER = new UUID(11L, 11L);

    private static final int WARM = 30_000;
    private static final int OPS = 60_000;
    private static final int ROUNDS = 7;

    /** The one player's climbs, in memory. */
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

    @AfterEach
    void withdraw() {
        TrackEvents.SEAM.publishTo(null);
        TrackStores.register(TrackKey.Subject.PLAYER, PlayerTrackStore.INSTANCE);
        TrackConfig.getInstance().provide(TRACK_OWNER, Map.of());
        TrackCurveConfig.getInstance().provide(CURVE_OWNER, Map.of());
    }

    @Test
    void measure() throws Exception {
        TrackCurveConfig.getInstance().provide(CURVE_OWNER, Map.of(CURVE, TrackCurveAsset.of(CURVE,
                new TrackCurveAsset.Piece[] {TrackCurveAsset.Piece.hybrid(300, 200, 200)}, null, null)));
        TrackConfig.getInstance().provide(TRACK_OWNER, Map.of(TRACK, track()));
        MemoryStore store = new MemoryStore();
        TrackStores.register(TrackKey.Subject.PLAYER, store);
        // A live server with nobody listening for ZigTrackChanged: the bus is asked and nothing is built. A unit JVM
        // has no bus at all, and the default publisher's failure (caught and logged) would be timed instead.
        TrackEvents.SEAM.publishTo(new NativeEventSeam.Publisher() {
            @Override
            public <E extends IEvent<Void>> void publish(@Nonnull Class<E> type, @Nonnull Supplier<E> build) {
            }

            @Override
            public <E extends IEvent<Void>> boolean listening(@Nonnull Class<E> type) {
                return false;
            }
        });
        TrackKey key = TrackKey.player(PLAYER, TRACK);
        // Into the ladder's middle, past the first rows.
        TrackService.add(key, 50_000.0, "perf");
        // Every row paid through the best level, as a played climb between two unlock levels stands (this JVM loads
        // no item, so an unpaid row would wait and be asked again on every gain, which play never does).
        TrackDef def = TrackService.def(TRACK);
        TrackRecord paid = store.get(key);
        for (TrackAsset.Unlock unlock : def.asset().unlocks()) {
            paid = paid.withPaid(unlock.key(), def.best(paid));
        }
        store.put(key, paid);

        List<String> out = new ArrayList<>();
        out.add("PerfEventHarness (zc-track), ns per op, median of " + ROUNDS + " rounds of " + OPS + " ops after "
                + WARM + " warm-up; C1-only test JVM");
        out.add(time("TrackService.read, one track reading (each track_pick a gate asks)", () -> {
            TrackReading reading = TrackService.read(key);
            sink += reading == null ? 0 : reading.level();
        }));
        out.add(time("TrackService.def, the track resolved (inside every read and write)", () -> {
            TrackDef resolved = TrackService.def(TRACK);
            sink += resolved == null ? 0 : 1;
        }));
        out.add(time("TrackCatchUps.caughtUp, the write's track snapshot", () -> {
            sink += TrackCatchUps.caughtUp(key).state() == null ? 0 : 1;
        }));
        out.add(time("the gain seam, every factor over one gain (no live entity)", () -> {
            GainCall call = new GainCall(key, def, store.get(key), null, 1.0, "perf", false);
            sink += (long) TrackService.gain().apply(call);
        }));
        out.add(time("TrackUnlocks.plan, the unlock pass after a move (six rows, none owed)", () -> {
            TrackRecord record = store.get(key);
            sink += TrackUnlocks.plan(PLAYER, null, def, record, def.best(record)).owed().size();
        }));
        TrackRecord standing = store.get(key);
        out.add("the climb: value " + standing.value() + ", level " + def.level(standing) + ", +1 reads level "
                + def.level(TrackService.moved(def, standing, 1.0)) + ", -1 reads level "
                + def.level(TrackService.moved(def, standing, -1.0)));
        out.add(time("TrackDerivations.over, the derived tracks a move may move", () -> {
            sink += TrackDerivations.over(TRACK).size();
        }));
        out.add(time("GateEpochs.bumpPlayer, a reading moved", () -> GateEpochs.bumpPlayer(PLAYER)));
        out.add(time("TrackService.moved and reachedOn, the move itself", () -> {
            TrackRecord record = store.get(key);
            TrackRecord after = TrackService.moved(def, record, 1.0, 0);
            sink += TrackService.reachedOn(def, record, after, 1L).value();
        }));
        out.add(time("PlayerAccess.liveRef, the live entity a write looks up (none in this JVM)", () -> {
            sink += PlayerAccess.liveRef(PLAYER) == null ? 0 : 1;
        }));
        out.add(time("MemoryStore.put, the harness's own store", () -> {
            sink += store.put(key, store.get(key)) ? 1 : 0;
        }));
        // What Procs built for every Hit proc on one hit before this round (a context and a gate question each, the
        // shapes Procs.context and gatePasses build, with no store), against the one of each it builds now.
        out.add(time("a proc's context and gate question, built for each of 356 Hit procs (before)", () -> {
            for (int i = 0; i < 356; i++) {
                FactorContext context = FactorContext.builder().store(null).subject(null).world(null).target(null)
                        .blockId(null).blockPos(null).build();
                sink += GateQuery.builder().context(context).local(null).build().context() == null ? 0 : 1;
            }
        }));
        out.add(time("the same, built once and shared by the 356 (after)", () -> {
            FactorContext context = FactorContext.builder().store(null).subject(null).world(null).target(null)
                    .blockId(null).blockPos(null).build();
            GateQuery query = GateQuery.builder().context(context).local(null).build();
            for (int i = 0; i < 356; i++) {
                sink += query.context() == null ? 0 : 1;
            }
        }));
        boolean[] up = {true};
        out.add(time("TrackService.add, one committed move (a +1 and a -1 in turn)", () -> {
            TrackService.Result result = TrackService.add(key, up[0] ? 1.0 : -1.0, "perf");
            up[0] = !up[0];
            sink += result.moved() ? 1 : 0;
        }));
        report(out);
    }

    @Nonnull
    private static TrackAsset track() throws Exception {
        String json = "{ \"Curve\": \"" + CURVE + "\", \"Unlocks\": ["
                + row("cache_25", "25") + "," + row("cache_50", "50") + "," + row("cache_75", "75") + ","
                + row("cache_small", "80, 90, 91, 92, 93, 94, 95, 96, 97, 98, 99") + "," + row("cache_100", "100")
                + "," + row("cape", "100") + "] }";
        TrackAsset noParent = null;
        return TrackAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), noParent,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(TrackAsset.class, TRACK, null)));
    }

    @Nonnull
    private static String row(@Nonnull String id, @Nonnull String at) {
        return "{ \"Id\": \"" + id + "\", \"At\": [ " + at + " ], \"Rewards\": [ { \"Kind\": \"Item\","
                + " \"Params\": { \"Item\": \"Perf_Cache_{Track}\", \"Count\": \"1\" } } ] }";
    }

    // ==================== the clock ====================

    private static long sink;

    @Nonnull
    private static String time(@Nonnull String what, @Nonnull Runnable op) {
        for (int i = 0; i < WARM; i++) {
            op.run();
        }
        double[] rounds = new double[ROUNDS];
        for (int r = 0; r < ROUNDS; r++) {
            long start = System.nanoTime();
            for (int i = 0; i < OPS; i++) {
                op.run();
            }
            rounds[r] = (System.nanoTime() - start) / (double) OPS;
        }
        Arrays.sort(rounds);
        return String.format(Locale.ROOT, "%10.1f ns  %s (min %.1f, max %.1f)", rounds[ROUNDS / 2], what,
                rounds[0], rounds[ROUNDS - 1]);
    }

    private static void report(@Nonnull List<String> lines) throws IOException {
        lines.add("sink " + sink);
        for (String line : lines) {
            System.out.println(line);
        }
        Path file = Path.of("build", "perf", "PerfEventHarness.txt");
        Files.createDirectories(file.getParent());
        Files.write(file, lines, StandardCharsets.UTF_8);
    }
}
