package com.ziggfreed.common.track.pick;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.JsonAsset;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.track.PickState;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.track.TrackRecord;
import com.ziggfreed.common.track.asset.TrackAsset;

/**
 * The pick-pool cost harness (PAGELAG): what reading a pool's spend costs when a page asks it once per node it shows.
 * A tree of the MMO's shape (27 skill tracks with the shipped per-skill pick counts, four in five picks priced at a
 * point, and 32 free picks on a track of their own: 1447 picks) and a player with twenty picks taken on each track.
 * It times, per click, the pool reads the Skills rail line ({@code PickService.waiting} per skill) and the Skills menu's
 * tiles ({@code TrackTree.read} per skill) make, read over every pick of every track (before) and over the pool's own
 * picks from {@link TrackPicks#pricedIndex} (after), at the bound where every priced pick is open; the same report goes
 * to {@code build/page-cost/picks.txt}.
 *
 * <p>It asserts no timing (the machine's, in a C1-only test JVM). It does assert that the indexed read answers what the
 * full walk answers on every pool, the one thing the index must never change.
 */
class PickPoolCostHarnessTest {

    /** The shipped MMO skill tracks' pick counts (Server/ZiggfreedCommon/TrackPicks/MMOSkillTree/<Skill>/). */
    private static final int[] PER_TRACK = {73, 73, 73, 73, 68, 67, 66, 65, 65, 64, 64, 63, 63, 62, 62, 62, 61, 61, 60,
            52, 52, 17, 11, 11, 9, 9, 9};
    private static final int FREE_PICKS = 32;
    private static final int TAKEN_PER_TRACK = 20;
    private static final int WARM = 3;
    private static final int RUNS = 8;

    @Test
    void measure() throws IOException {
        TrackPicks.Folded folded = fold();
        Map<String, TrackPicks.PickDef> all = folded.byId();
        Map<String, List<TrackPicks.PickDef>> index = TrackPicks.pricedIndex(all.values());
        Map<String, TrackRecord> records = records(folded);
        Function<String, TrackRecord> recordOf = records::get;
        List<String> pools = new ArrayList<>(folded.byTrack().keySet());
        pools.add("mmo_tree_nowhere");

        int pricedTotal = 0;
        for (String pool : pools) {
            List<TrackPicks.PickDef> priced = index.getOrDefault(pool, List.of());
            pricedTotal += priced.size();
            int walked = spentOnAsBefore(pool, all.values(), recordOf);
            assertEquals(walked, TrackPicks.spentOn(pool, priced, recordOf),
                    "the pool's own picks spend what every pick spends, on " + pool);
            assertEquals(walked, TrackPicks.spentOn(pool, all.values(), recordOf),
                    "the fold's lower-cased pool reads as the file's cost track lower-cased on each ask, on " + pool);
            assertEquals(pricedHereByWalk(pool, all.values()), !priced.isEmpty(), "priced here, on " + pool);
        }

        // The bound: every priced pick open, so each asks its pool once, and each track reads its own pool once more.
        int reads = 0;
        for (String pool : folded.byTrack().keySet()) {
            reads += index.getOrDefault(pool, List.of()).size() + 1;
        }
        int poolReads = reads;
        Runnable before = () -> {
            for (String pool : folded.byTrack().keySet()) {
                pricedHereByWalk(pool, all.values());
                int asks = index.getOrDefault(pool, List.of()).size() + 1;
                for (int i = 0; i < asks; i++) {
                    spentOnAsBefore(pool, all.values(), recordOf);
                }
            }
        };
        Runnable after = () -> {
            for (String pool : folded.byTrack().keySet()) {
                List<TrackPicks.PickDef> priced = index.getOrDefault(pool, List.of());
                priced.isEmpty();
                int asks = priced.size() + 1;
                for (int i = 0; i < asks; i++) {
                    TrackPicks.spentOn(pool, priced, recordOf);
                }
            }
        };
        String one = TrackKey.normalize("Mmo_Tree_T00");
        List<TrackPicks.PickDef> onePool = index.getOrDefault(one, List.of());
        Runnable oneBefore = () -> spentOnAsBefore(one, all.values(), recordOf);
        Runnable oneAfter = () -> TrackPicks.spentOn(one, onePool, recordOf);
        long indexStart = System.nanoTime();
        TrackPicks.pricedIndex(all.values());
        double indexMicros = (System.nanoTime() - indexStart) / 1000.0;

        List<String> lines = new ArrayList<>();
        lines.add(String.format(Locale.ROOT, "tree: %d picks on %d tracks, %d priced; %d pool reads per pass (bound)",
                all.size(), folded.byTrack().size(), pricedTotal, poolReads));
        lines.add(String.format(Locale.ROOT, "%-46s %12s %12s", "read", "before_us", "after_us"));
        lines.add(row("one pool's spend (spentOn)", median(oneBefore, 200, 2000), median(oneAfter, 200, 2000)));
        double passBefore = median(before, WARM, RUNS);
        double passAfter = median(after, WARM, RUNS);
        lines.add(row("Skills rail line, every skill (waiting)", passBefore, passAfter));
        lines.add(row("Skills menu tiles, every skill (tree read)", passBefore, passAfter));
        lines.add(row("Skills menu open or filter click (both)", 2 * passBefore, 2 * passAfter));
        lines.add(String.format(Locale.ROOT, "%-46s %12s %12.1f", "the pool index, built once per fold", "-",
                indexMicros));
        String report = String.join(System.lineSeparator(), lines);
        System.out.println(report);
        Path out = Path.of("build", "page-cost", "picks.txt");
        Files.createDirectories(out.getParent());
        Files.writeString(out, report + System.lineSeparator(), StandardCharsets.UTF_8);
    }

    /**
     * {@link TrackPicks#spentOn} as it read before PAGELAG: every pick given, its cost track lower-cased on each ask.
     */
    private static int spentOnAsBefore(String costTrackId, Collection<TrackPicks.PickDef> picks,
            Function<String, TrackRecord> records) {
        String pool = TrackKey.normalize(costTrackId);
        long spent = 0L;
        for (TrackPicks.PickDef pick : picks) {
            int cost = pick.asset().costPoints();
            if (cost <= 0 || !pool.equals(TrackKey.normalize(pick.asset().costTrack()))) {
                continue;
            }
            TrackRecord record = records.apply(pick.trackId());
            if (record != null) {
                spent += (long) cost * pick.paidTimes(record.picks());
            }
        }
        return (int) Math.min(Integer.MAX_VALUE, spent);
    }

    /** {@code PickService.pricedHere} as it read before the index: the first priced pick naming the pool. */
    private static boolean pricedHereByWalk(String pool, Collection<TrackPicks.PickDef> picks) {
        for (TrackPicks.PickDef pick : picks) {
            if (pick.asset().costPoints() > 0 && pool.equals(TrackKey.normalize(pick.asset().costTrack()))) {
                return true;
            }
        }
        return false;
    }

    private static double median(Runnable run, int warm, int runs) {
        long[] times = new long[runs];
        for (int i = 0; i < warm + runs; i++) {
            long start = System.nanoTime();
            run.run();
            long took = System.nanoTime() - start;
            if (i >= warm) {
                times[i - warm] = took;
            }
        }
        Arrays.sort(times);
        return times[runs / 2] / 1000.0;
    }

    private static String row(String name, double before, double after) {
        return String.format(Locale.ROOT, "%-46s %12.1f %12.1f", name, before, after);
    }

    /** Each track's record: its first {@link #TAKEN_PER_TRACK} picks taken once. */
    private static Map<String, TrackRecord> records(TrackPicks.Folded folded) {
        Map<String, TrackRecord> out = new HashMap<>();
        for (Map.Entry<String, List<TrackPicks.PickDef>> track : folded.byTrack().entrySet()) {
            PickState state = PickState.EMPTY;
            List<TrackPicks.PickDef> picks = track.getValue();
            for (int i = 0; i < Math.min(TAKEN_PER_TRACK, picks.size()); i++) {
                state = state.withTakes(picks.get(i).id(), 1);
            }
            out.put(track.getKey(), new TrackRecord(0L, 0.0, 0, 0, Map.of()).withPicks(state));
        }
        return out;
    }

    private static TrackPicks.Folded fold() throws IOException {
        Map<String, TrackPickAsset> picks = new LinkedHashMap<>();
        Map<String, TrackAsset> tracks = new HashMap<>();
        for (int t = 0; t <= PER_TRACK.length; t++) {
            boolean free = t == PER_TRACK.length;
            String track = free ? "Mmo_Tree_Root" : String.format(Locale.ROOT, "Mmo_Tree_T%02d", t);
            tracks.put(TrackKey.normalize(track), decode(TrackAsset.CODEC, TrackAsset.class, track,
                    "{ \"Points\": { \"PerLevel\": 1 } }"));
            int count = free ? FREE_PICKS : PER_TRACK[t];
            for (int p = 0; p < count; p++) {
                String id = String.format(Locale.ROOT, "%s_P%03d", track, p);
                String cost = free || p % 5 == 4 ? "" : ", \"Cost\": { \"Points\": 1 }";
                picks.put(id, decode(TrackPickAsset.CODEC, TrackPickAsset.class, id,
                        "{ \"Track\": \"" + track + "\", \"Branch\": \"B" + (p % 3) + "\"" + cost + " }"));
            }
        }
        return TrackPicks.fold(picks, id -> null, id -> tracks.get(TrackKey.normalize(id)));
    }

    private static <T extends JsonAsset<String>> T decode(AssetBuilderCodec<String, T> codec, Class<T> type,
            String id, String json) throws IOException {
        AssetExtraInfo.Data data = new AssetExtraInfo.Data(type, id, null);
        return codec.decodeJsonAsset(RawJsonReader.fromJsonString(json), new AssetExtraInfo<>(data));
    }
}
