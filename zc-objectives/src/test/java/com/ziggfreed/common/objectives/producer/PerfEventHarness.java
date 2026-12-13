package com.ziggfreed.common.objectives.producer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import com.ziggfreed.common.achievement.Achievement;
import com.ziggfreed.common.achievement.AchievementEngine;
import com.ziggfreed.common.match.When;
import com.ziggfreed.common.objectives.store.ZigAchievementStore;
import com.ziggfreed.common.objectives.store.ZigProgressComponent;
import com.ziggfreed.common.objectives.store.ZigQuestStore;
import com.ziggfreed.common.progress.MatchMode;
import com.ziggfreed.common.progress.ObjectiveDef;
import com.ziggfreed.common.progress.ObjectiveKind;
import com.ziggfreed.common.progress.ObjectiveKindRegistry;
import com.ziggfreed.common.progress.ObjectiveMatch;
import com.ziggfreed.common.progress.runtime.ProgressionRuntime;
import com.ziggfreed.common.quest.Quest;
import com.ziggfreed.common.quest.QuestEngine;
import com.ziggfreed.common.quest.QuestStatus;
import com.ziggfreed.common.subject.Subject;

/**
 * Slice E of the performance round (perf.md): what the shared engines cost for one player action, timed over the real
 * engine code with no client and no boot. Off unless {@code -DexportPerfEvents=true}; asserts nothing; writes its table
 * to {@code build/perf/PerfEventHarness.txt} and to standard out.
 *
 * <p>The catalogue is the MMO jar's shipped achievement criteria on the kinds a player action fires (counted from
 * {@code Server/ZiggfreedCommon/Achievements}: 37 on BREAK_BLOCK, 35 on GAIN_XP, 3 on DEAL_DAMAGE, 23 on KILL_ENTITY, 11
 * on PICKUP_ITEM, each with its shipped Target and MatchMode), every amount raised so nothing completes while timed.
 * Quests: the three shipped quests with BREAK_BLOCK steps (four steps, one quest active), and a player record holding
 * thirty other quests (a guess at a played character), so the store's casing scan runs as it does in play. Both
 * engines run over the default stores ({@link ZigQuestStore}, {@link ZigAchievementStore}) on a real
 * {@link ZigProgressComponent}, with native events off. The test JVM is C1-only (zc-module.gradle), so absolute numbers
 * read high against a server's C2: compare before with after, not with a tick.
 */
@EnabledIfSystemProperty(named = "exportPerfEvents", matches = "true")
class PerfEventHarness {

    private static final int WARM = 30_000;
    private static final int OPS = 60_000;
    private static final int ROUNDS = 7;

    private static final long NEVER = 1_000_000_000L;

    @AfterEach
    void reset() {
        ProgressionRuntime.resetForTests();
    }

    @Test
    void measure() throws IOException {
        ProgressionRuntime.resetForTests();
        List<String> out = new ArrayList<>();
        out.add("PerfEventHarness (zc-objectives), ns per op, median of " + ROUNDS + " rounds of " + OPS
                + " ops after " + WARM + " warm-up; C1-only test JVM");

        ObjectiveKindRegistry kinds = new ObjectiveKindRegistry();
        for (String kind : List.of("BREAK_BLOCK", "GAIN_XP", "DEAL_DAMAGE", "KILL_ENTITY", "PICKUP_ITEM")) {
            kinds.register(null, ObjectiveKind.of(kind));
        }
        AchievementEngine achievements = AchievementEngine.builder().objectiveKinds(kinds)
                .store(ZigAchievementStore.INSTANCE).nativeEvents(false).warn(m -> { }).build();
        achievements.setAchievements(shippedAchievements());
        QuestEngine quests = QuestEngine.builder().objectiveKinds(kinds).store(ZigQuestStore.INSTANCE)
                .nativeEvents(false).warn(m -> { }).build();
        List<Quest> questList = shippedBreakQuests();
        quests.setQuests(questList);

        ZigProgressComponent component = new ZigProgressComponent();
        for (int i = 0; i < 30; i++) {
            component.setQuestStatus("Played_Quest_" + i + "_Of_A_Character", i % 3 == 0 ? QuestStatus.COMPLETED
                    : QuestStatus.ACTIVE);
        }
        Subject player = new Subject(new UUID(7L, 7L), "perf", component);
        quests.accept(player, questList.get(0));

        out.add(time("engines, BREAK_BLOCK on stone (Rock_Stone)", () -> ProgressDispatch.dispatch(quests,
                achievements, player, player, "BREAK_BLOCK", "Rock_Stone", null, 1L, null)));
        out.add(time("engines, BREAK_BLOCK on ore (Ore_Copper_Stone)", () -> ProgressDispatch.dispatch(quests,
                achievements, player, player, "BREAK_BLOCK", "Ore_Copper_Stone", null, 1L, null)));
        out.add(time("engines, BREAK_BLOCK on grass (Plant_Grass_Sharp), only the match-all criterion", () ->
                ProgressDispatch.dispatch(quests, achievements, player, player, "BREAK_BLOCK", "Plant_Grass_Sharp",
                        null, 1L, null)));
        out.add(time("  of which the quest engine alone, ore", () -> ProgressDispatch.dispatch(quests,
                null, player, null, "BREAK_BLOCK", "Ore_Copper_Stone", null, 1L, null)));
        out.add(time("  of which the achievement engine alone, ore", () -> ProgressDispatch.dispatch(null,
                achievements, null, player, "BREAK_BLOCK", "Ore_Copper_Stone", null, 1L, null)));
        out.add(time("  the quest engine alone, stone", () -> ProgressDispatch.dispatch(quests,
                null, player, null, "BREAK_BLOCK", "Rock_Stone", null, 1L, null)));
        out.add(time("engines, GAIN_XP (SWORDS), the MMO's second pass per gain", () -> ProgressDispatch.dispatch(
                quests, achievements, player, player, "GAIN_XP", "SWORDS", null, 12L, null)));
        out.add(time("engines, DEAL_DAMAGE (Trork_Grunt), per hit dealt", () -> ProgressDispatch.dispatch(quests,
                achievements, player, player, "DEAL_DAMAGE", "Trork_Grunt", "Weapon_Sword_Iron", 7L, null)));
        out.add(time("engines, KILL_ENTITY (Trork_Grunt), per kill", () -> ProgressDispatch.dispatch(quests,
                achievements, player, player, "KILL_ENTITY", "Trork_Grunt", null, 1L, null)));
        out.add(time("engines, PICKUP_ITEM (Plant_Crop_Wheat_Item)", () -> ProgressDispatch.dispatch(quests,
                achievements, player, player, "PICKUP_ITEM", "Plant_Crop_Wheat_Item", null, 1L, null)));

        List<ObjectiveDef> breakCriteria = new ArrayList<>();
        for (Achievement achievement : shippedAchievements()) {
            for (ObjectiveDef criterion : achievement.criteria()) {
                if (criterion.kind().equals("BREAK_BLOCK")) {
                    breakCriteria.add(criterion);
                }
            }
        }
        out.add(time("ObjectiveMatch over the 37 BREAK_BLOCK criteria, one break", () -> {
            int hits = 0;
            for (ObjectiveDef criterion : breakCriteria) {
                if (ObjectiveMatch.targetMatches(criterion.target(), criterion.matchMode(), "Ore_Copper_Stone")) {
                    hits++;
                }
            }
            sink += hits;
        }));
        List<String> breakIds = new ArrayList<>();
        for (Achievement achievement : shippedAchievements()) {
            if (achievement.criteria().get(0).kind().equals("BREAK_BLOCK")) {
                breakIds.add(achievement.id());
            }
        }
        out.add(time("the store's status read for each of the 37 BREAK_BLOCK achievements, one break", () -> {
            int unlocked = 0;
            for (String id : breakIds) {
                if (ZigAchievementStore.INSTANCE.status(player, id).isUnlocked()) {
                    unlocked++;
                }
            }
            sink += unlocked;
        }));
        out.add(time("When.normalizeKind x4 (the track payer's kind checks, one moment)", () -> {
            sink += When.normalizeKind("BREAK_BLOCK").length() + When.normalizeKind("BREAK_BLOCK").length()
                    + When.normalizeKind("DEAL_DAMAGE").length() + When.normalizeKind("KILL_ENTITY").length();
        }));

        report(out);
    }

    // ==================== the catalogue ====================

    /** The shipped criteria on the action kinds, as {@code (kind, target, mode)}, one achievement each. */
    @Nonnull
    private static List<Achievement> shippedAchievements() {
        List<Achievement> list = new ArrayList<>();
        int n = 0;
        // BREAK_BLOCK: 37.
        list.add(achievement(n++, "BREAK_BLOCK", "", MatchMode.CONTAINS));
        for (int i = 0; i < 3; i++) {
            list.add(achievement(n++, "BREAK_BLOCK", "Ore", MatchMode.CONTAINS));
        }
        for (String ore : List.of("Adamantite", "Copper", "Gold", "Iron", "Mithril", "Silver")) {
            for (int i = 0; i < 4; i++) {
                list.add(achievement(n++, "BREAK_BLOCK", "Ore_" + ore, MatchMode.CONTAINS));
            }
        }
        for (int i = 0; i < 4; i++) {
            list.add(achievement(n++, "BREAK_BLOCK", "Soil", MatchMode.CONTAINS));
        }
        list.add(achievement(n++, "BREAK_BLOCK", "Stone", MatchMode.CONTAINS));
        for (int i = 0; i < 4; i++) {
            list.add(achievement(n++, "BREAK_BLOCK", "Wood", MatchMode.CONTAINS));
        }
        // GAIN_XP: 35.
        for (int i = 0; i < 5; i++) {
            list.add(achievement(n++, "GAIN_XP", "", MatchMode.EXACT));
        }
        for (String skill : List.of("ARCHERY", "ARTILLERY", "AXES", "BLUNT", "DAGGERS", "MAGIC", "POLEARMS", "STAVES",
                "SWORDS", "UNARMED")) {
            for (int i = 0; i < 3; i++) {
                list.add(achievement(n++, "GAIN_XP", skill, MatchMode.EXACT));
            }
        }
        // DEAL_DAMAGE: 3.
        for (int i = 0; i < 3; i++) {
            list.add(achievement(n++, "DEAL_DAMAGE", "", MatchMode.CONTAINS));
        }
        // KILL_ENTITY: 23.
        for (int i = 0; i < 14; i++) {
            list.add(achievement(n++, "KILL_ENTITY", "", MatchMode.CONTAINS));
        }
        for (int i = 0; i < 3; i++) {
            list.add(achievement(n++, "KILL_ENTITY", "Bear_Voidtaken", MatchMode.EXACT));
        }
        for (int i = 0; i < 4; i++) {
            list.add(achievement(n++, "KILL_ENTITY", "Skeleton", MatchMode.CONTAINS));
        }
        for (int i = 0; i < 2; i++) {
            list.add(achievement(n++, "KILL_ENTITY", "Trork", MatchMode.CONTAINS));
        }
        // PICKUP_ITEM: 11.
        for (String relic : List.of("Ancient_Lamp", "Burial_Urn", "Old_Skull", "Rune_Stone", "Rune_Stone",
                "Statuette")) {
            list.add(achievement(n++, "PICKUP_ITEM", "Mmo_Relic_" + relic, MatchMode.EXACT));
        }
        for (int i = 0; i < 5; i++) {
            list.add(achievement(n++, "PICKUP_ITEM", "Plant_Crop_", MatchMode.CONTAINS));
        }
        return list;
    }

    @Nonnull
    private static Achievement achievement(int n, @Nonnull String kind, @Nonnull String target,
            @Nonnull MatchMode mode) {
        String id = "Perf_" + kind.toLowerCase(Locale.ROOT) + "_" + n;
        return Achievement.builder(id).criterion(ObjectiveDef.builder("c-" + n, kind).target(target)
                .matchMode(mode).amount(NEVER).build()).build();
    }

    /** The three shipped quests with BREAK_BLOCK steps: four steps, the first quest carrying two. */
    @Nonnull
    private static List<Quest> shippedBreakQuests() {
        return List.of(
                Quest.builder("Perf_Quest_Miner")
                        .objective(ObjectiveDef.builder("ore", "BREAK_BLOCK").target("Ore_Copper")
                                .matchMode(MatchMode.CONTAINS).amount(NEVER).build())
                        .objective(ObjectiveDef.builder("stone", "BREAK_BLOCK").target("Stone")
                                .matchMode(MatchMode.CONTAINS).amount(NEVER).build())
                        .build(),
                Quest.builder("Perf_Quest_Lumber").objective(ObjectiveDef.builder("logs", "BREAK_BLOCK")
                        .target("Wood").matchMode(MatchMode.CONTAINS).amount(NEVER).build()).build(),
                Quest.builder("Perf_Quest_Digger").objective(ObjectiveDef.builder("soil", "BREAK_BLOCK")
                        .target("Soil").matchMode(MatchMode.CONTAINS).amount(NEVER).build()).build());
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
