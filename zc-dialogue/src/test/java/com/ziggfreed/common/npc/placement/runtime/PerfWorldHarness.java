package com.ziggfreed.common.npc.placement.runtime;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.ziggfreed.common.util.RecordFile;

/**
 * The W slice's timing harness for the library's record files (perf round 2, Dec 13): what one whole-file
 * write costs on this machine, through the same {@code RecordFile} and engine {@code FileUtil.writeStringAtomic}
 * a server uses, at the sizes the placement ledger, the Claims and the stat board reach. Every library store
 * writes its whole file per write; the placement ledger writes once per placed NPC and once per adopted one,
 * on the world thread, which is what an instance start or a fresh world pays.
 *
 * <p>Off by default: it runs only under {@code -DexportPerfWorld=true}, in {@code engineItemTest} (the
 * engine's file writer logs at class init, which the plain unit JVM cannot load). It asserts nothing about
 * time and writes its table to {@code build/perf-world/zc-dialogue.txt}.
 */
@Tag("engine-items")
@EnabledIfSystemProperty(named = "exportPerfWorld", matches = "true")
class PerfWorldHarness {

    @TempDir
    Path tmp;

    @AfterEach
    void reset() {
        NpcPlacementLedger.getInstance().setFile(null);
        NpcPlacementLedger.getInstance().clearForTests();
    }

    @Test
    void recordFileWrites() throws IOException {
        StringBuilder out = new StringBuilder();
        out.append("Placement ledger: one record() = one whole-file atomic write (world thread)\n");
        out.append(String.format(Locale.ROOT, "%-14s %12s %14s%n", "rows held", "file bytes", "ms per record"));
        NpcPlacementLedger ledger = NpcPlacementLedger.getInstance();
        for (int rows : new int[] {50, 500, 2000}) {
            Path file = tmp.resolve("ledger-" + rows + ".json");
            seedLedger(file, rows);
            ledger.setFile(file);
            int timed = 20;
            double[] samples = new double[timed];
            for (int i = 0; i < timed; i++) {
                long start = System.nanoTime();
                ledger.record("instance-1", "placement_new_" + rows, "anchor_" + i, new UUID(rows, i));
                samples[i] = (System.nanoTime() - start) / 1_000_000.0;
            }
            out.append(String.format(Locale.ROOT, "%-14d %12d %14.2f%n", rows, Files.size(file), median(samples)));
        }

        // An instance start (or a fresh world) placing 20 NPCs into a ledger holding 200 rows: one write each today.
        Path start = tmp.resolve("ledger-start.json");
        seedLedger(start, 200);
        ledger.setFile(start);
        long t0 = System.nanoTime();
        for (int i = 0; i < 20; i++) {
            ledger.record("dungeon-7", "boss_room_" + i, "anchor", new UUID(7, i));
        }
        double twenty = (System.nanoTime() - t0) / 1_000_000.0;
        long t1 = System.nanoTime();
        ledger.record("dungeon-7", "one_more", "anchor", new UUID(8, 1));
        double one = (System.nanoTime() - t1) / 1_000_000.0;
        out.append(String.format(Locale.ROOT, "20 placements into 200 rows: %.2f ms in 20 writes;"
                + " one write of the same file %.2f ms%n%n", twenty, one));

        out.append("RecordFile.writeNow of a Claims-shaped document (one ~1 KB entry per Claim)\n");
        out.append(String.format(Locale.ROOT, "%-10s %14s %12s %14s %12s%n", "entries", "pretty bytes",
                "pretty ms", "compact bytes", "compact ms"));
        for (int entries : new int[] {100, 1000, 5000}) {
            Measured pretty = writeDoc(tmp.resolve("claims-pretty-" + entries + ".json"), entries, false);
            Measured compact = writeDoc(tmp.resolve("claims-compact-" + entries + ".json"), entries, true);
            out.append(String.format(Locale.ROOT, "%-10d %14d %12.2f %14d %12.2f%n", entries, pretty.bytes,
                    pretty.ms, compact.bytes, compact.ms));
        }
        report(out.toString());
    }

    /** A ledger file holding {@code rows} rows, in the shape the ledger writes. */
    private static void seedLedger(@Nonnull Path file, int rows) throws IOException {
        JsonObject byKey = new JsonObject();
        for (int i = 0; i < rows; i++) {
            byKey.addProperty(NpcPlacementLedger.key("world_" + (i % 8), "placement_" + i, "anchor_" + (i % 3)),
                    new UUID(1, i).toString());
        }
        JsonObject doc = new JsonObject();
        doc.addProperty(RecordFile.VERSION_KEY, 1);
        doc.add("uuidByKey", byKey);
        Files.writeString(file, RecordFile.gson().toJson(doc), StandardCharsets.UTF_8);
    }

    private record Measured(long bytes, double ms) {
    }

    /** Median ms of a whole-file write of {@code entries} Claim-shaped entries, pretty or compact. */
    @Nonnull
    private static Measured writeDoc(@Nonnull Path file, int entries, boolean compact) throws IOException {
        JsonObject doc = claimsDoc(entries);
        RecordFile.Builder builder = RecordFile.builder("perf", "a harness document", new RecordFile.Body() {
            @Override
            @Nonnull
            public JsonObject write() {
                return doc.deepCopy();
            }

            @Override
            public void read(@Nonnull JsonObject saved, int version) {
            }

            @Override
            public void forget() {
            }
        });
        if (compact) {
            builder.compact();
        }
        RecordFile record = builder.build();
        record.persistTo(file, null);
        record.writeNow();
        int timed = 9;
        double[] samples = new double[timed];
        for (int i = 0; i < timed; i++) {
            long start = System.nanoTime();
            record.writeNow();
            samples[i] = (System.nanoTime() - start) / 1_000_000.0;
        }
        return new Measured(Files.size(file), median(samples));
    }

    /** A document of {@code entries} objects about the size and shape of one waiting Claim. */
    @Nonnull
    private static JsonObject claimsDoc(int entries) {
        JsonObject players = new JsonObject();
        for (int i = 0; i < entries; i++) {
            JsonObject claim = new JsonObject();
            claim.addProperty("Id", "quest:example_" + i + ":reward");
            claim.addProperty("Source", "quest");
            claim.addProperty("TitleKey", "zc.claims.title.quest_reward");
            claim.addProperty("CreatedAt", 1_765_000_000_000L + i);
            JsonArray rewards = new JsonArray();
            for (int r = 0; r < 3; r++) {
                JsonObject reward = new JsonObject();
                reward.addProperty("Type", "Item");
                reward.addProperty("Item", "Ingredient_Bar_Iron_" + r);
                reward.addProperty("Amount", 4 + r);
                reward.addProperty("Chance", 1.0);
                rewards.add(reward);
            }
            claim.add("Rewards", rewards);
            JsonArray args = new JsonArray();
            args.add("Example quest " + i);
            claim.add("TitleArgs", args);
            String player = new UUID(2, i / 4).toString();
            JsonArray held = players.has(player) ? players.getAsJsonArray(player) : new JsonArray();
            held.add(claim);
            players.add(player, held);
        }
        JsonObject doc = new JsonObject();
        doc.add("players", players);
        return doc;
    }

    private static double median(@Nonnull double[] samples) {
        double[] sorted = samples.clone();
        Arrays.sort(sorted);
        return sorted[sorted.length / 2];
    }

    private static void report(@Nonnull String table) throws IOException {
        System.out.println(table);
        Path dir = Paths.get("build", "perf-world");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("zc-dialogue.txt"), table, StandardCharsets.UTF_8);
    }
}
