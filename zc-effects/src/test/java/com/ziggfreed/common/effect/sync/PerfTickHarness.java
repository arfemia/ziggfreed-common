package com.ziggfreed.common.effect.sync;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.EntityStatResetBehavior;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.effect.ActiveEntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.Modifier;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.StaticModifier;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.effect.grid.RuntimeEffectGrid;
import com.ziggfreed.common.effect.movement.MovementReconciler;
import com.ziggfreed.common.effect.outgoing.DamageBonusReconciler;
import com.ziggfreed.common.effect.resist.DamageResistReconciler;
import com.ziggfreed.common.stats.damage.DamageTypes;
import com.ziggfreed.common.testing.EngineAssetStores;
import com.ziggfreed.common.util.LowerKeys;

/**
 * The tick slice's timing harness (the second performance round, slice T): what one carrier's pass of
 * {@link StatEffectSync} costs, the three stat-to-effect channels the library registers (the per-type damage bonus,
 * the resistance, speed and knockback) asked of one carrier in step, as a tick asks a player every tick and a
 * creature every eighth. Two carriers: a creature reading zero on every family (what nearly every NPC is) and a
 * geared player wearing one bucket of each family. The stores are seeded as a loaded server holds them: every stat
 * file the library ships at its file's {@code Max}, the game's own stats, the MMO's count of further stats, the
 * game's damage causes and the library's three, and a catalogue of effects past index 127, looked up through the
 * engine's own case-insensitive hash.
 *
 * <p>It asserts no timing: it checks only that each carrier is in step (so the timed pass is the steady one, never a
 * reconcile, which needs a live store), prints the wanted buckets so a before and an after run can be compared for
 * the same answer, and writes nanoseconds and bytes per pass to {@code build/reports/perf-tick/}. The test JVM runs
 * C1 only with the serial collector ({@code gradle/zc-module.gradle}), so the absolute numbers read high against a
 * server's C2; the before-and-after ratio is the measure. The engine's armor merge
 * ({@code NativeResistance.percentsByKey}) is not reached here: it needs a live holder, so a geared player's real
 * pass costs that on top.
 *
 * <p>Gated on {@code -DexportPerfTick=true} (the module forwards {@code -Dexport*} into its test JVMs), so a build
 * never runs it. Tagged {@code engine-items}: the store swaps build the engine's {@code AssetStore}, which loads only
 * under the engine's own log manager.
 */
@Tag("engine-items")
@EnabledIfSystemProperty(named = "exportPerfTick", matches = "true")
class PerfTickHarness {

    /** The library's own stat files, read off the sibling module the way a server loads them. */
    private static final Path ZC_STATS = Path.of("..", "zc-entity", "src", "main", "resources", "Server", "Entity",
            "Stats");

    /** The game's own stats (its {@code Entity/Stats} files). */
    private static final List<String> VANILLA_STATS = List.of("Ammo", "DeployablePreview", "GlidingActive", "Health",
            "Immunity", "MagicCharges", "Mana", "Oxygen", "SignatureCharges", "SignatureEnergy", "Stamina",
            "StaminaRegenDelay");

    /** The MMO ships this many stat files of its own on top. */
    private static final int MMO_STATS = 42;

    /** The game's damage causes, then the library's own three. */
    private static final List<String> CAUSES = List.of("Bludgeoning", "Command", "Crush", "Drowning", "Earth",
            "Elemental", "Environment", "Environmental", "Fall", "Fire", "Ice", "Lightning", "OutOfWorld", "Physical",
            "Poison", "Projectile", "Slashing", "Suffocation", "Water", "Wind", "Arcane", "Life", "Void");

    /** Effects in the catalogue before the generated buckets, so a worn one sits past the boxed-integer cache. */
    private static final int FILLER_EFFECTS = 600;

    /** The first filler a carrier wears. */
    private static final int WORN_FROM = 300;

    private static final int WARMUP = 30_000;
    private static final int ROUNDS = 200_000;
    private static final int REPEATS = 5;

    /** A player every tick plus a creature every eighth: 20 players and 200 NPCs make 45 carriers a tick. */
    private static final int PLAYERS = 20;
    private static final int NPCS = 200;
    private static final int NPC_CADENCE = 8;

    /** Held-effect and proc ids, for the string-key comparison: the MMO's 440 held-effect files and 388 effects. */
    private static final int HELD_FILES = 440;
    private static final int HELD_EFFECTS = 388;

    private static final Pattern MAX = Pattern.compile("\"Max\"\\s*:\\s*(-?[0-9]+(?:\\.[0-9]+)?)");

    /** The three families' channels, in the order the library registers them. */
    private static final List<StatEffectChannel> CHANNELS = List.of(DamageBonusReconciler.CHANNEL,
            DamageResistReconciler.CHANNEL, MovementReconciler.CHANNEL);

    private static final String[] CHANNEL_NAMES = {"bonus", "resist", "movement"};

    /** Neither rule is installed and the holder is no live entity, so nothing here reads the accessor. */
    @SuppressWarnings("unchecked")
    private static final ComponentAccessor<EntityStore> ACCESSOR = (ComponentAccessor<EntityStore>) Proxy.newProxyInstance(
            PerfTickHarness.class.getClassLoader(), new Class<?>[] {ComponentAccessor.class},
            (proxy, method, args) -> {
                Class<?> type = method.getReturnType();
                if (type == boolean.class) {
                    return false;
                }
                if (type == int.class) {
                    return 0;
                }
                if (type == long.class) {
                    return 0L;
                }
                return null;
            });

    private static final Ref<EntityStore> HOLDER = new Ref<>(null);

    private static final com.sun.management.ThreadMXBean THREADS =
            (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();

    /** One carrier as a tick meets it. */
    private record Carrier(@Nonnull String name, @Nonnull EntityStatMap stats, @Nonnull EffectControllerComponent ctrl) {
    }

    /** One measured pass: nanoseconds and bytes, each the best of the repeats. */
    private record Cost(double nanos, double bytes) {
    }

    @Test
    void statEffectSyncPerCarrier() throws IOException {
        StringBuilder report = new StringBuilder();
        report.append("PerfTickHarness, StatEffectSync per carrier (C1 only, serial GC, best of ").append(REPEATS)
                .append(" x ").append(ROUNDS).append(" passes)\n");

        EntityStatType[] statTypes = statTypes();
        DamageCause[] causes = CAUSES.stream().map(DamageCause::new).toArray(DamageCause[]::new);
        report.append("stats seeded: ").append(statTypes.length).append(", causes: ").append(causes.length)
                .append('\n');

        try (EngineAssetStores.Swap statSwap = EngineAssetStores.statTypeCatalog(statTypes);
                EngineAssetStores.Swap causeSwap = EngineAssetStores.damageCauseCatalog(causes)) {
            DamageTypes.invalidate();
            try {
                report.append("bonus types: ").append(DamageTypes.bonusTypes().size()).append(", resist types: ")
                        .append(DamageTypes.resistTypes().size()).append('\n');

                // The geared player's buckets, asked of an empty controller, name the effects the catalogue holds.
                EntityStatMap gearedStats = statMap();
                gear(gearedStats, "DamageResist_Physical", 10f);
                gear(gearedStats, "DamageBonus_Physical", 12f);
                gear(gearedStats, "MoveSpeed", 15f);
                List<String> bucketIds = new ArrayList<>();
                EffectControllerComponent bare = new EffectControllerComponent();
                for (StatEffectChannel channel : CHANNELS) {
                    for (RuntimeEffectGrid.Bucket bucket : channel.wanted(ACCESSOR, HOLDER, gearedStats, bare)) {
                        bucketIds.add(channel.grid().effectId(bucket));
                    }
                }
                assertFalse(bucketIds.isEmpty(), "the geared player wants a bucket");

                EntityEffect[] effects = new EntityEffect[FILLER_EFFECTS + bucketIds.size()];
                for (int i = 0; i < FILLER_EFFECTS; i++) {
                    effects[i] = new EntityEffect(String.format(Locale.ROOT, "Test_Perf_Effect_%03d", i));
                }
                for (int i = 0; i < bucketIds.size(); i++) {
                    effects[FILLER_EFFECTS + i] = new EntityEffect(bucketIds.get(i));
                }

                try (EngineAssetStores.Swap effectSwap = EngineAssetStores.effectCatalog(effects)) {
                    Carrier npc = new Carrier("npc, every family at zero, 2 effects", statMap(),
                            wearing(effects, 2, List.of()));
                    Carrier player = new Carrier("player, one bucket per family, 6 other effects", gearedStats,
                            wearing(effects, 6, bucketIds));

                    Cost npcCost = measure(npc, report);
                    Cost playerCost = measure(player, report);

                    int npcsDue = NPCS / NPC_CADENCE;
                    double tickNanos = PLAYERS * playerCost.nanos() + npcsDue * npcCost.nanos();
                    double tickBytes = PLAYERS * playerCost.bytes() + npcsDue * npcCost.bytes();
                    report.append(String.format(Locale.ROOT,
                            "per tick at %d players and %d NPCs (%d carriers due): %.1f us, %.0f bytes;"
                                    + " per second at 30 ticks: %.2f ms, %.2f MB%n",
                            PLAYERS, NPCS, PLAYERS + npcsDue, tickNanos / 1_000.0, tickBytes,
                            tickNanos * 30 / 1_000_000.0, tickBytes * 30 / 1_000_000.0));
                }
            } finally {
                DamageTypes.invalidate();
            }
        }

        stringKeys(report);
        write(report);
    }

    /** One carrier's pass of every channel, timed; the carrier checked in step first. */
    @Nonnull
    private static Cost measure(@Nonnull Carrier carrier, @Nonnull StringBuilder report) {
        report.append("-- ").append(carrier.name()).append('\n');
        for (int c = 0; c < CHANNELS.size(); c++) {
            StatEffectChannel channel = CHANNELS.get(c);
            List<RuntimeEffectGrid.Bucket> wanted = channel.wanted(ACCESSOR, HOLDER, carrier.stats(), carrier.ctrl());
            assertTrue(channel.grid().carriesExactly(carrier.ctrl(), wanted),
                    carrier.name() + " is in step on " + CHANNEL_NAMES[c] + ", so the pass reconciles nothing");
            report.append("   ").append(CHANNEL_NAMES[c]).append(" wants ").append(wanted).append('\n');
        }
        for (int i = 0; i < WARMUP; i++) {
            pass(carrier);
        }
        double bestNanos = Double.MAX_VALUE;
        double bestBytes = Double.MAX_VALUE;
        for (int r = 0; r < REPEATS; r++) {
            long bytes0 = THREADS.getCurrentThreadAllocatedBytes();
            long t0 = System.nanoTime();
            for (int i = 0; i < ROUNDS; i++) {
                pass(carrier);
            }
            long t1 = System.nanoTime();
            long bytes1 = THREADS.getCurrentThreadAllocatedBytes();
            bestNanos = Math.min(bestNanos, (t1 - t0) / (double) ROUNDS);
            bestBytes = Math.min(bestBytes, (bytes1 - bytes0) / (double) ROUNDS);
        }
        for (int c = 0; c < CHANNELS.size(); c++) {
            StatEffectChannel channel = CHANNELS.get(c);
            double channelNanos = Double.MAX_VALUE;
            double channelBytes = Double.MAX_VALUE;
            for (int r = 0; r < REPEATS; r++) {
                long bytes0 = THREADS.getCurrentThreadAllocatedBytes();
                long t0 = System.nanoTime();
                for (int i = 0; i < ROUNDS; i++) {
                    channel.keepInStep(ACCESSOR, HOLDER, carrier.stats(), carrier.ctrl());
                }
                long t1 = System.nanoTime();
                long bytes1 = THREADS.getCurrentThreadAllocatedBytes();
                channelNanos = Math.min(channelNanos, (t1 - t0) / (double) ROUNDS);
                channelBytes = Math.min(channelBytes, (bytes1 - bytes0) / (double) ROUNDS);
            }
            report.append(String.format(Locale.ROOT, "   %-8s %8.0f ns %8.0f bytes%n", CHANNEL_NAMES[c],
                    channelNanos, channelBytes));
        }
        report.append(String.format(Locale.ROOT, "   all three %6.0f ns %8.0f bytes per pass%n", bestNanos,
                bestBytes));
        return new Cost(bestNanos, bestBytes);
    }

    private static void pass(@Nonnull Carrier carrier) {
        for (StatEffectChannel channel : CHANNELS) {
            channel.keepInStep(ACCESSOR, HOLDER, carrier.stats(), carrier.ctrl());
        }
    }

    /**
     * The held-effect pass's string keys, measured apart: each held-effect file id and each effect id folded to lower
     * case once a pass, against the remembered fold ({@link LowerKeys}).
     */
    private static void stringKeys(@Nonnull StringBuilder report) {
        String[] ids = new String[HELD_FILES + HELD_EFFECTS];
        for (int i = 0; i < HELD_FILES; i++) {
            ids[i] = String.format(Locale.ROOT, "Mmo_Held_Talent_Branch_%03d", i);
        }
        for (int i = 0; i < HELD_EFFECTS; i++) {
            ids[HELD_FILES + i] = String.format(Locale.ROOT, "Mmo_Talent_Effect_Held_%03d", i);
        }
        int rounds = ROUNDS / 100;
        long sink = 0;
        for (int i = 0; i < rounds; i++) {
            for (String id : ids) {
                sink += id.toLowerCase(Locale.ROOT).length() + LowerKeys.of(id).length();
            }
        }
        double foldNanos = Double.MAX_VALUE;
        double foldBytes = Double.MAX_VALUE;
        double keptNanos = Double.MAX_VALUE;
        double keptBytes = Double.MAX_VALUE;
        for (int r = 0; r < REPEATS; r++) {
            long bytes0 = THREADS.getCurrentThreadAllocatedBytes();
            long t0 = System.nanoTime();
            for (int i = 0; i < rounds; i++) {
                for (String id : ids) {
                    sink += id.toLowerCase(Locale.ROOT).length();
                }
            }
            long t1 = System.nanoTime();
            long bytes1 = THREADS.getCurrentThreadAllocatedBytes();
            foldNanos = Math.min(foldNanos, (t1 - t0) / (double) rounds);
            foldBytes = Math.min(foldBytes, (bytes1 - bytes0) / (double) rounds);

            bytes0 = THREADS.getCurrentThreadAllocatedBytes();
            t0 = System.nanoTime();
            for (int i = 0; i < rounds; i++) {
                for (String id : ids) {
                    sink += LowerKeys.of(id).length();
                }
            }
            t1 = System.nanoTime();
            bytes1 = THREADS.getCurrentThreadAllocatedBytes();
            keptNanos = Math.min(keptNanos, (t1 - t0) / (double) rounds);
            keptBytes = Math.min(keptBytes, (bytes1 - bytes0) / (double) rounds);
        }
        report.append(String.format(Locale.ROOT,
                "-- held-effect string keys, %d ids a player pass (sink %d)%n"
                        + "   toLowerCase   %8.0f ns %8.0f bytes per pass%n"
                        + "   LowerKeys.of  %8.0f ns %8.0f bytes per pass%n",
                ids.length, sink % 10, foldNanos, foldBytes, keptNanos, keptBytes));
    }

    /** Every stat a loaded server holds: the library's files at their {@code Max}, the game's, and the MMO's count. */
    @Nonnull
    private static EntityStatType[] statTypes() throws IOException {
        assertTrue(Files.isDirectory(ZC_STATS), "the library's stat files are at " + ZC_STATS.toAbsolutePath());
        List<EntityStatType> out = new ArrayList<>();
        try (Stream<Path> files = Files.walk(ZC_STATS)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                String name = file.getFileName().toString();
                String id = name.substring(0, name.length() - ".json".length());
                Matcher max = MAX.matcher(Files.readString(file, StandardCharsets.UTF_8));
                int top = max.find() ? (int) Math.round(Double.parseDouble(max.group(1))) : 0;
                out.add(stat(id, top));
            }
        }
        for (String id : VANILLA_STATS) {
            out.add(stat(id, 100));
        }
        for (int i = 0; i < MMO_STATS; i++) {
            out.add(stat(String.format(Locale.ROOT, "Test_Perf_Stat_%02d", i), 0));
        }
        return out.toArray(EntityStatType[]::new);
    }

    @Nonnull
    private static EntityStatType stat(@Nonnull String id, int max) {
        return new EntityStatType(id, max, Math.min(-1000, max), max, false, null, null, null,
                EntityStatResetBehavior.InitialValue);
    }

    /** A fresh map over the seeded types, its update queues emptied as at a tick's start. */
    @Nonnull
    private static EntityStatMap statMap() {
        EntityStatMap stats = new EntityStatMap();
        stats.update();
        stats.clearUpdates();
        return stats;
    }

    /** A worn item's stat line: {@code points} added to the stat's maximum, as gear's {@code StatModifiers} add. */
    private static void gear(@Nonnull EntityStatMap stats, @Nonnull String statId, float points) {
        int index = EntityStatType.getAssetMap().getIndex(statId);
        assertTrue(index >= 0, statId + " is seeded");
        stats.putModifier(index, "Test_Perf_Gear", new StaticModifier(Modifier.ModifierTarget.MAX,
                StaticModifier.CalculationType.ADDITIVE, points));
        stats.clearUpdates();
    }

    /** A controller wearing {@code fillers} catalogue effects past index 127 and each of {@code bucketIds}. */
    @Nonnull
    private static EffectControllerComponent wearing(@Nonnull EntityEffect[] catalogue, int fillers,
            @Nonnull List<String> bucketIds) {
        List<ActiveEntityEffect> worn = new ArrayList<>();
        for (int i = 0; i < fillers; i++) {
            worn.add(new ActiveEntityEffect(catalogue[WORN_FROM + i].getId(), 0, 30f, false, null, false));
        }
        for (String id : bucketIds) {
            worn.add(new ActiveEntityEffect(id, 0, 30f, false, null, false));
        }
        EffectControllerComponent ctrl = new EffectControllerComponent();
        ctrl.addActiveEntityEffects(worn.toArray(ActiveEntityEffect[]::new));
        ctrl.clearChanges();
        return ctrl;
    }

    private static void write(@Nonnull StringBuilder report) throws IOException {
        Path out = Path.of("build", "reports", "perf-tick", "PerfTickHarness.txt");
        Files.createDirectories(out.getParent());
        Files.writeString(out, report.toString(), StandardCharsets.UTF_8);
        System.out.println(report);
    }
}
