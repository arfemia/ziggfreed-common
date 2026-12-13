package com.ziggfreed.common.playerstats;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.counter.CounterMap;
import com.ziggfreed.common.instance.leaderboard.Leaderboard;
import com.ziggfreed.common.instance.leaderboard.StatColumnDef;
import com.ziggfreed.common.instance.leaderboard.statboard.StatBoard;
import com.ziggfreed.common.instance.leaderboard.statboard.StatBoardSource;
import com.ziggfreed.common.instance.leaderboard.statboard.StatPeriod;
import com.ziggfreed.common.instance.leaderboard.statboard.StatSectionAsset;
import com.ziggfreed.common.instance.leaderboard.statboard.StatSectionConfig;
import com.ziggfreed.common.playerstats.board.StatBoardRankFeed;

/**
 * The W slice's timing harness for a bag copy and a skill publish on the stat board (perf round 2, Dec 13): what one
 * publish of a player's skill gauges costs against how many tallies the player's all-time entry already
 * holds, a gauge call per line (the shape before) against one {@link PlayerStats#gauges} batch (after). A
 * publish runs at every world entry, every level-up, every ten seconds on the XP path and at a logout.
 *
 * <p>Off by default: it runs only under {@code -DexportPerfWorld=true} (forwarded to the test JVM like every
 * {@code -Dexport*} property). It asserts no timing; it checks only that both shapes leave the same board,
 * and writes its table to {@code build/perf-world/zc-stats.txt}. The test JVM runs C1 only with the serial
 * collector, so the absolute numbers run higher than a server's; the before and after are taken alike.
 */
@EnabledIfSystemProperty(named = "exportPerfWorld", matches = "true")
class PerfWorldHarness {

    private static final UUID ADA = new UUID(0, 1);

    /** The MMO's listable skills on 2.0 (its track files less the skeleton, the total and the retired Magic). */
    private static final int SKILLS = 27;

    private static final StatBoardSource ON = new StatBoardSource() {
        @Override
        public boolean enabled() {
            return true;
        }

        @Override
        @Nullable
        public StatColumnDef column(@Nonnull String line) {
            return null;
        }
    };

    @AfterEach
    void reset() {
        StatBoard.use(null);
        StatBoard.setSource(null);
        StatSectionConfig.getInstance().mergePackLayer(Map.of());
        PlayerStats.rankInto(null);
    }

    @Test
    void skillPublishAgainstTheAllTimeEntrysSize() throws IOException {
        StatSectionConfig.getInstance().mergePackLayer(Map.of("skills", skillsSection()));
        PlayerStats.rankInto(new StatBoardRankFeed());
        StatBoard.setSource(ON);

        List<PlayerStats.Gauge> lines = publishLines();
        StringBuilder out = new StringBuilder();
        out.append("Skill publish on the stat board: ").append(lines.size()).append(" gauge lines (")
                .append(SKILLS).append(" skills x 3 + 3 totals)\n");
        out.append(String.format(Locale.ROOT, "%-22s %14s %14s %8s%n", "tallies already held", "before us/op",
                "after us/op", "x"));
        for (int held : new int[] {0, 200, 1000, 3000}) {
            Leaderboard before = board(held);
            double singles = medianMicros(() -> {
                for (PlayerStats.Gauge g : lines) {
                    PlayerStats.gauge(ADA, "Ada", g.statId(), g.thing(), g.value());
                }
            }, before, 50, 11, 20);
            Leaderboard after = board(held);
            double batch = medianMicros(() -> PlayerStats.gauges(ADA, "Ada", lines), after, 50, 11, 20);
            assertEquals(before.forBucket(StatPeriod.ALL_TIME).get(ADA).counters().all(),
                    after.forBucket(StatPeriod.ALL_TIME).get(ADA).counters().all(),
                    "a batch leaves the board a gauge call per line leaves");
            out.append(String.format(Locale.ROOT, "%-22d %14.1f %14.1f %8.1f%n", held, singles, batch,
                    singles / Math.max(0.001, batch)));
        }
        report("zc-stats.txt", out.toString());
    }

    /**
     * What one copy of a player's bag costs against its size: every stat board write copies the player's whole
     * bag in each bucket it writes (copy on write). Before: the copy summed each key in through the case-blind
     * scan ({@code mergeSums} into an empty bag, what {@link CounterMap#copy} ran); after: {@link CounterMap#copy}.
     */
    @Test
    void bagCopyAgainstItsSize() throws IOException {
        StringBuilder out = new StringBuilder();
        out.append("One CounterMap copy (a stat board write copies the player's whole bag per bucket)\n");
        out.append(String.format(Locale.ROOT, "%-22s %14s %14s %8s%n", "tallies in the bag", "before us/op",
                "after us/op", "x"));
        for (int held : new int[] {100, 500, 1000, 3000}) {
            Map<String, Long> tallies = new LinkedHashMap<>();
            for (int i = 0; i < held; i++) {
                tallies.put("Blocks_Broken/block_" + i, (long) (i + 1));
            }
            CounterMap bag = CounterMap.of(tallies);
            int heavy = held >= 1000 ? 1 : 5;
            double before = medianMicros(() -> {
                CounterMap scanned = new CounterMap();
                scanned.mergeSums(bag);
            }, null, heavy, 5, heavy);
            double after = medianMicros(bag::copy, null, 50, 11, 20);
            CounterMap scanned = new CounterMap();
            scanned.mergeSums(bag);
            assertEquals(scanned.all(), bag.copy().all(), "the copy holds what the scan held");
            out.append(String.format(Locale.ROOT, "%-22d %14.1f %14.1f %8.1f%n", held, before, after,
                    before / Math.max(0.001, after)));
        }
        report("zc-stats-copy.txt", out.toString());
    }

    /** A fresh board holding {@code held} other tallies for the player, installed as the stat board. */
    @Nonnull
    private static Leaderboard board(int held) {
        Leaderboard board = new Leaderboard("stats-board", Runnable::run);
        Map<String, Long> tallies = new LinkedHashMap<>();
        for (int i = 0; i < held; i++) {
            tallies.put("Blocks_Broken/block_" + i, (long) (i + 1));
        }
        if (!tallies.isEmpty()) {
            board.setStats(StatPeriod.ALL_TIME, ADA, "Ada", tallies);
        }
        StatBoard.use(board);
        return board;
    }

    /** The lines one MMO publish sets: each skill's level, XP and prestige, then the three totals. */
    @Nonnull
    private static List<PlayerStats.Gauge> publishLines() {
        List<PlayerStats.Gauge> lines = new ArrayList<>();
        for (int i = 0; i < SKILLS; i++) {
            String skill = "SKILL_" + i;
            lines.add(new PlayerStats.Gauge("Skill_Level", skill, 40 + i));
            lines.add(new PlayerStats.Gauge("Skill_Xp", skill, 100_000L + i));
            lines.add(new PlayerStats.Gauge("Skill_Prestige", skill, i % 2));
        }
        lines.add(new PlayerStats.Gauge("Skill_Level", null, 1500));
        lines.add(new PlayerStats.Gauge("Skill_Xp", null, 3_000_000L));
        lines.add(new PlayerStats.Gauge("Skill_Prestige", null, 13));
        return lines;
    }

    @Nonnull
    private static StatSectionAsset skillsSection() throws IOException {
        return StatSectionAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(
                "{ \"Stats\": [\"Skill_Level\", \"Skill_Level/*\", \"Skill_Xp\", \"Skill_Xp/*\","
                        + " \"Skill_Prestige\", \"Skill_Prestige/*\"] }"), null,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(StatSectionAsset.class, "Skills", null)));
    }

    /** The median microseconds of one {@code op} over several timed rounds, after a warm-up on the same board. */
    private static double medianMicros(@Nonnull Runnable op, @Nullable Leaderboard board, int warm, int rounds,
            int perRound) {
        if (board != null) {
            StatBoard.use(board);
        }
        for (int i = 0; i < warm; i++) {
            op.run();
        }
        double[] samples = new double[rounds];
        for (int r = 0; r < rounds; r++) {
            long start = System.nanoTime();
            for (int i = 0; i < perRound; i++) {
                op.run();
            }
            samples[r] = (System.nanoTime() - start) / 1000.0 / perRound;
        }
        Arrays.sort(samples);
        return samples[rounds / 2];
    }

    private static void report(@Nonnull String file, @Nonnull String table) throws IOException {
        System.out.println(table);
        Path dir = Paths.get("build", "perf-world");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(file), table, StandardCharsets.UTF_8);
    }
}
