package com.ziggfreed.common.commerce.page;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.server.core.Message;

import com.ziggfreed.common.factor.FactorNames;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.progress.gate.GateRefusal;

/**
 * The storefront page's plan ({@link ShopPlan}): what a buyer can buy reads first in its runs, what he cannot buy yet
 * waits under the Locked head grouped by what opens it, and a storefront with no locked row plans exactly as it always
 * did. Every case asserts where a row goes, in what order, under which head, with which words; none asserts a price.
 */
class ShopPlanTest {

    /** A prestige count on a track, named "<Skill> prestige" as the track library names it. */
    private static final String PRESTIGE = "shopplantest:track_prestige";

    /** A skill's level, named "<Skill> level". */
    private static final String LEVEL = "shopplantest:level";

    private static final List<String> SKILLS = List.of("Archery", "Fishing", "Mining", "Smithing", "Woodcutting");

    private static final int MAX_TILES = 200;

    @BeforeAll
    static void nameTheReadings() {
        FactorNames.registerParamNamer(PRESTIGE, param -> Msg.raw(param + " prestige"));
        FactorNames.registerParamNamer(LEVEL, param -> Msg.raw(param + " level"));
    }

    // ==================== a storefront with no locked row ====================

    @Test
    @DisplayName("a storefront with no locked row plans exactly as before: the same runs, rows, count and filters")
    void noLockedRowPlansAsBefore() {
        List<ShopPlan.Run> runs = List.of(
                run(ShopSections.Kind.SHELF, "featured", "f1", "f2"),
                run(ShopSections.Kind.CATEGORY, "items", "a", "b", "c"),
                run(ShopSections.Kind.CATEGORY, "boosts", "d"));
        Map<String, ShopPlan.Status> status = new HashMap<>();
        status.put("b", ShopPlan.Status.OUT_OF_REACH);

        for (String[] filters : new String[][] {
                { ShopSections.FILTER_ALL, ShopSections.FILTER_ALL },
                { ShopSections.runKey(ShopSections.Kind.CATEGORY, "items"), ShopSections.FILTER_ALL },
                { ShopSections.FILTER_ALL, ShopSections.KIND_ROTATING },
                { ShopSections.FILTER_ALL, ShopSections.KIND_STANDING } }) {
            ShopPlan.Layout layout = ShopPlan.layout(runs, status::get, ShopPlan.Settings.DEFAULT);
            ShopPlan.Plan plan = ShopPlan.view(layout, status::get,
                    new ShopPlan.View(filters[0], filters[1], null, false), MAX_TILES);

            assertEquals(runs, layout.drawable(), "every run is offered to the run filter, as before");
            assertFalse(layout.hasLocked(), "so no Can buy now or Locked entry joins the filter");
            List<ShopPlan.Run> before = new ArrayList<>();
            List<String> ids = new ArrayList<>();
            for (ShopPlan.Run r : runs) {
                if (ShopSections.runMatches(r.kind(), r.id(), filters[0], filters[1])) {
                    before.add(r);
                    ids.addAll(r.offerIds());
                }
            }
            assertEquals(before, plan.runs(), "the runs the filters kept before, in order, unchanged");
            assertEquals(ids, plan.orderedIds(), "every row in paint order, as before");
            assertEquals(ids, plan.selectable(), "and every one of them can be picked, as before");
            assertEquals(ids.size(), plan.forSale(), "the count line counts what it always counted");
            assertNull(plan.locked(), "no Locked head");
            assertFalse(plan.nothingToBuy(), "no line over the list");
        }
    }

    // ==================== the Prestige Rewards shop ====================

    @Test
    @DisplayName("prestige shop, nothing prestiged: the looks read first, every skill's two rows wait under its prestige")
    void prestigeShopWithNothingPrestiged() {
        ShopPlan.Plan plan = prestigePlan(Set.of(), ShopPlan.View.FRESH);

        assertEquals(List.of(run(ShopSections.Kind.CATEGORY, "looks", "radiant", "trailblazer")), plan.runs(),
                "what he can buy, in its category, first");
        ShopPlan.Locked locked = plan.locked();
        assertNotNull(locked);
        assertEquals(10, locked.rows(), "the head counts every locked row");
        assertEquals(SKILLS.size(), locked.groups().size(), "one group per skill's prestige");
        for (int g = 0; g < SKILLS.size(); g++) {
            String skill = SKILLS.get(g);
            ShopPlan.Group group = locked.groups().get(g);
            assertEquals(List.of("build_slot_iv_" + lower(skill), "cheaper_respec_" + lower(skill)), ids(group),
                    "the skill's fourth build, then its cheaper respec, in the shop's own order");
            assertHead(group, "ziggfreedcommon.progress.lock.factor", skill + " prestige");
            assertNull(group.meta(), "a presence check counts nothing");
        }
        assertTrue(locked.open(), "the head starts open");
        assertEquals(2, locked.shownGroups(), "its first two groups show");
        assertEquals(6, locked.hiddenRows(), "and a Show more row holds back the rest");
        assertFalse(plan.nothingToBuy(), "there is something to buy above");
        assertEquals(2, plan.forSale());
    }

    @Test
    @DisplayName("prestige shop, two skills prestiged: their four rows join the shop's own categories")
    void prestigeShopWithTwoPrestiged() {
        ShopPlan.Plan plan = prestigePlan(Set.of("Mining", "Smithing"), ShopPlan.View.FRESH);

        assertEquals(List.of(
                run(ShopSections.Kind.CATEGORY, "looks", "radiant", "trailblazer"),
                run(ShopSections.Kind.CATEGORY, "builds", "build_slot_iv_mining", "build_slot_iv_smithing"),
                run(ShopSections.Kind.CATEGORY, "respecs", "cheaper_respec_mining", "cheaper_respec_smithing")),
                plan.runs(), "the four he can buy are never buried: they read first, in the shop's own shelves");
        ShopPlan.Locked locked = plan.locked();
        assertNotNull(locked);
        assertEquals(6, locked.rows());
        List<String> heads = new ArrayList<>();
        for (ShopPlan.Group group : locked.groups()) {
            heads.add(group.head().param());
        }
        assertEquals(List.of("Archery", "Fishing", "Woodcutting"), heads, "the other skills wait below");
        assertEquals(6, plan.forSale());
    }

    @Test
    @DisplayName("prestige shop, every skill prestiged: no Locked head, the page as it always was")
    void prestigeShopWithAllPrestiged() {
        ShopPlan.Plan plan = prestigePlan(Set.copyOf(SKILLS), ShopPlan.View.FRESH);

        assertNull(plan.locked());
        assertEquals(prestigeRuns(), plan.runs());
        assertEquals(12, plan.forSale());
    }

    // ==================== groups, their words and their order ====================

    @Test
    @DisplayName("a row locked twice sits under its first requirement and counts the other")
    void aRowWithTwoRequirements() {
        List<ShopPlan.Run> runs = List.of(run(ShopSections.Kind.CATEGORY, "gear", "helm", "boots"));
        Map<String, ShopPlan.Status> status = Map.of(
                "helm", locked(level("Mining", 30, 27), GateRefusal.quest("intro")),
                "boots", locked(level("Mining", 50, 27)));

        ShopPlan.Plan plan = ShopPlan.of(runs, status::get, ShopPlan.Settings.DEFAULT, ShopPlan.View.FRESH,
                MAX_TILES);

        ShopPlan.Locked locked = plan.locked();
        assertNotNull(locked);
        assertEquals(1, locked.groups().size(), "one reading, one group, whatever bound each row asks");
        ShopPlan.Group group = locked.groups().get(0);
        assertEquals(List.of(new ShopPlan.Row("helm", 1), new ShopPlan.Row("boots", 0)), group.rows(),
                "the nearest bound first; the helm counts its second requirement");
        assertHead(group, "ziggfreedcommon.progress.lock.factor.bound", "Mining level");
        assertEquals("30", param(group.heading(), "1"), "headed by the nearest bound");
        assertNull(group.head().value(), "the head names the requirement; its meta carries how far he is");
        Message meta = group.meta();
        assertNotNull(meta);
        assertEquals("ziggfreedcommon.ui.kit.count", meta.getMessageId(), "the kit's own count, 27 / 30");
        assertEquals(new ShopPlan.Progress(27, 30), group.progress());
    }

    @Test
    @DisplayName("a group at least half way reads first, the nearest first; the rest keep the shop's order")
    void closeGroupsReadFirst() {
        List<ShopPlan.Run> runs = List.of(run(ShopSections.Kind.CATEGORY, "gear",
                "archery_30", "fishing_30", "mining_30", "rank_offer", "smithing_30"));
        Map<String, ShopPlan.Status> status = Map.of(
                "archery_30", locked(level("Archery", 30, 2)),
                "fishing_30", locked(level("Fishing", 30, 18)),
                "mining_30", locked(level("Mining", 30, 27)),
                "rank_offer", locked(GateRefusal.quest("meet_the_mayor")),
                "smithing_30", locked(level("Smithing", 30, 3)));

        ShopPlan.Plan plan = ShopPlan.of(runs, status::get, new ShopPlan.Settings(true, true, 0),
                ShopPlan.View.FRESH, MAX_TILES);

        assertNotNull(plan.locked());
        List<String> order = new ArrayList<>();
        for (ShopPlan.Group group : plan.locked().groups()) {
            order.add(ids(group).get(0));
        }
        assertEquals(List.of("mining_30", "fishing_30", "archery_30", "rank_offer", "smithing_30"), order,
                "Mining at 90% then Fishing at 60%, then the shop's own order");
        assertEquals(plan.locked().groups().size(), plan.locked().shownGroups(), "a Preview of 0 shows every group");
        assertEquals(0, plan.locked().hiddenRows(), "so no Show more row");
        assertHead(plan.locked().groups().get(3), "ziggfreedcommon.progress.lock.quest", null);
    }

    // ==================== what is never listed, and what stays where it was ====================

    @Test
    @DisplayName("a row hidden until it opens is listed nowhere while locked, and as any other row once it opens")
    void aHiddenRow() {
        List<ShopPlan.Run> runs = List.of(run(ShopSections.Kind.CATEGORY, "secrets", "vault", "key", "open"));
        Map<String, ShopPlan.Status> status = Map.of(
                "vault", new ShopPlan.Status(false, false, true, true, List.of(level("Mining", 50, 10))),
                "key", locked(level("Mining", 40, 10)),
                "open", new ShopPlan.Status(true, false, false, true, List.of()));

        ShopPlan.Plan plan = ShopPlan.of(runs, status::get, ShopPlan.Settings.DEFAULT, ShopPlan.View.FRESH,
                MAX_TILES);

        assertEquals(List.of(run(ShopSections.Kind.CATEGORY, "secrets", "open")), plan.runs(),
                "the secret row whose requirement passes reads like any other");
        assertNotNull(plan.locked());
        assertEquals(1, plan.locked().rows(), "the secret row still locked is in no list and no count");
        assertEquals(List.of("key"), ids(plan.locked().groups().get(0)));
        assertFalse(plan.orderedIds().contains("vault"));

        ShopPlan.Plan none = ShopPlan.of(runs, status::get, new ShopPlan.Settings(false, true, 2),
                ShopPlan.View.FRESH, MAX_TILES);
        assertNull(none.locked(), "a storefront that shows no locked rows keeps every one of them off the page");
        assertEquals(List.of("open"), none.orderedIds());
    }

    @Test
    @DisplayName("a row he owns stays where it was, even when its requirement shut again; a shelf keeps its rows")
    void ownedAndShelvedRowsStay() {
        List<ShopPlan.Run> runs = List.of(
                run(ShopSections.Kind.SHELF, "featured", "deal", "locked_deal"),
                run(ShopSections.Kind.CATEGORY, "titles", "adept", "master"));
        Map<String, ShopPlan.Status> status = Map.of(
                "locked_deal", locked(level("Mining", 30, 1)),
                "adept", new ShopPlan.Status(false, true, true, false, List.of(level("Mining", 50, 1))),
                "master", locked(level("Mining", 100, 1)));

        ShopPlan.Plan plan = ShopPlan.of(runs, status::get, ShopPlan.Settings.DEFAULT, ShopPlan.View.FRESH,
                MAX_TILES);

        assertEquals(List.of(run(ShopSections.Kind.SHELF, "featured", "deal", "locked_deal"),
                run(ShopSections.Kind.CATEGORY, "titles", "adept")), plan.runs(),
                "the shelf keeps its slot and countdown; the bought title keeps its category");
        assertNotNull(plan.locked());
        assertEquals(List.of("master"), ids(plan.locked().groups().get(0)));

        ShopPlan.Plan none = ShopPlan.of(runs, status::get, new ShopPlan.Settings(false, true, 2),
                ShopPlan.View.FRESH, MAX_TILES);
        assertEquals(List.of(run(ShopSections.Kind.SHELF, "featured", "deal"),
                run(ShopSections.Kind.CATEGORY, "titles", "adept")), none.runs(),
                "a storefront showing no locked rows keeps its shelf's locked row off the page too");
    }

    @Test
    @DisplayName("a shop of only locked rows says so over the list and opens its head, whatever it starts as")
    void aShopOfOnlyLockedRows() {
        List<ShopPlan.Run> runs = List.of(run(ShopSections.Kind.CATEGORY, "gifts", "suit", "hat"));
        Map<String, ShopPlan.Status> status = Map.of(
                "suit", locked(GateRefusal.quest("nice_list")),
                "hat", locked(GateRefusal.quest("nice_list")));

        ShopPlan.Plan plan = ShopPlan.of(runs, status::get, new ShopPlan.Settings(true, false, 2),
                ShopPlan.View.FRESH, MAX_TILES);

        assertTrue(plan.runs().isEmpty());
        assertTrue(plan.nothingToBuy(), "the line over the list: nothing to buy now, see what is locked below");
        assertEquals(0, plan.forSale());
        assertNotNull(plan.locked());
        assertTrue(plan.locked().open(), "nothing above it to keep clear, so it opens");
        assertEquals(List.of("suit", "hat"), plan.orderedIds(), "the panel opens on the first locked row");

        ShopPlan.Plan folded = ShopPlan.of(runs, status::get, new ShopPlan.Settings(true, false, 2),
                new ShopPlan.View(ShopSections.FILTER_ALL, ShopSections.FILTER_ALL, false, false), MAX_TILES);
        assertNotNull(folded.locked());
        assertFalse(folded.locked().open(), "his own press to fold it holds");
        assertEquals(List.of("suit", "hat"), folded.orderedIds(), "both stay painted, so his own pick survives");
        assertTrue(folded.selectable().isEmpty(), "but a fresh pick never opens on a row he cannot see");
    }

    // ==================== a long shop, the filters and the ceiling ====================

    @Test
    @DisplayName("a long shelf shop: one group per skill's level, its rows in the order they open, the nearest first")
    void aLongShop() {
        int[] levels = { 30, 50, 100, 150, 195 };
        List<String> ids = new ArrayList<>();
        Map<String, ShopPlan.Status> status = new HashMap<>();
        Map<String, Integer> skillLevel = Map.of("Archery", 1, "Fishing", 140, "Mining", 27, "Smithing", 1,
                "Woodcutting", 1);
        for (String skill : SKILLS) {
            for (int at : levels) {
                String id = lower(skill) + "_" + at;
                ids.add(id);
                int has = skillLevel.get(skill);
                status.put(id, has >= at ? ShopPlan.Status.READY : locked(level(skill, at, has)));
            }
        }
        List<ShopPlan.Run> runs = List.of(new ShopPlan.Run(ShopSections.Kind.CATEGORY, "shelf", ids));

        ShopPlan.Plan plan = ShopPlan.of(runs, status::get, ShopPlan.Settings.DEFAULT, ShopPlan.View.FRESH,
                MAX_TILES);

        assertEquals(List.of(run(ShopSections.Kind.CATEGORY, "shelf", "fishing_30", "fishing_50", "fishing_100")),
                plan.runs(), "the three he can buy read first");
        ShopPlan.Locked locked = plan.locked();
        assertNotNull(locked);
        assertEquals(22, locked.rows());
        assertEquals(List.of("fishing_150", "fishing_195"), ids(locked.groups().get(0)), "Fishing at 140 of 150");
        assertEquals(List.of("mining_30", "mining_50", "mining_100", "mining_150", "mining_195"),
                ids(locked.groups().get(1)), "Mining at 27 of 30, its rows in the order they open");
        assertEquals("150", param(locked.groups().get(0).heading(), "1"));
        assertEquals(List.of("archery_30", "smithing_30", "woodcutting_30"),
                List.of(ids(locked.groups().get(2)).get(0), ids(locked.groups().get(3)).get(0),
                        ids(locked.groups().get(4)).get(0)), "then the shop's own order");
        assertEquals(2, locked.shownGroups());
        assertEquals(15, locked.hiddenRows(), "Show 15 more");
        assertEquals(25, plan.orderedIds().size(), "every row is painted");
        assertEquals(10, plan.selectable().size(), "the three for sale and the two groups shown can be picked fresh");
        assertFalse(plan.selectable().contains("archery_30"), "a row behind Show more cannot");

        ShopPlan.Plan expanded = ShopPlan.of(runs, status::get, ShopPlan.Settings.DEFAULT,
                new ShopPlan.View(ShopSections.FILTER_ALL, ShopSections.FILTER_ALL, null, true), MAX_TILES);
        assertNotNull(expanded.locked());
        assertEquals(5, expanded.locked().shownGroups(), "his Show more shows every group");
        assertEquals(0, expanded.locked().hiddenRows());

        ShopPlan.Plan cut = ShopPlan.of(runs, status::get, ShopPlan.Settings.DEFAULT, ShopPlan.View.FRESH, 10);
        assertNotNull(cut.locked());
        assertEquals(22, cut.locked().rows(), "the head still counts every locked row");
        int painted = 0;
        for (ShopPlan.Group group : cut.locked().groups()) {
            painted += group.rows().size();
        }
        assertEquals(7, painted, "past the page's tile ceiling, the groups are cut as its runs are");

        ShopPlan.Plan full = ShopPlan.of(runs, status::get, ShopPlan.Settings.DEFAULT, ShopPlan.View.FRESH, 3);
        assertNotNull(full.locked(), "runs that fill the ceiling still leave the head and its count");
        assertTrue(full.locked().groups().isEmpty());
        assertEquals(22, full.locked().rows());
    }

    @Test
    @DisplayName("Can buy now keeps what he can buy this moment; Locked keeps the Locked head alone, every group open")
    void theTwoNewFilters() {
        List<ShopPlan.Run> runs = List.of(
                run(ShopSections.Kind.SHELF, "featured", "deal"),
                run(ShopSections.Kind.CATEGORY, "items", "a", "b", "c"));
        Map<String, ShopPlan.Status> status = Map.of(
                "b", ShopPlan.Status.OUT_OF_REACH,
                "c", locked(level("Mining", 30, 1)));

        ShopPlan.Plan buyable = ShopPlan.of(runs, status::get, new ShopPlan.Settings(true, false, 1),
                new ShopPlan.View(ShopSections.FILTER_BUYABLE, ShopSections.FILTER_ALL, null, false), MAX_TILES);
        assertEquals(List.of(run(ShopSections.Kind.SHELF, "featured", "deal"),
                run(ShopSections.Kind.CATEGORY, "items", "a")), buyable.runs());
        assertNull(buyable.locked());

        ShopPlan.Plan lockedOnly = ShopPlan.of(runs, status::get, new ShopPlan.Settings(true, false, 1),
                new ShopPlan.View(ShopSections.FILTER_LOCKED, ShopSections.FILTER_ALL, false, false), MAX_TILES);
        assertTrue(lockedOnly.runs().isEmpty());
        assertTrue(lockedOnly.lockedOnly());
        assertFalse(lockedOnly.nothingToBuy(), "he chose to see only what is locked");
        assertNotNull(lockedOnly.locked());
        assertTrue(lockedOnly.locked().open(), "open, whatever the storefront or his last press said");
        assertEquals(List.of("c"), lockedOnly.orderedIds());

        ShopPlan.Plan rotating = ShopPlan.of(runs, status::get, ShopPlan.Settings.DEFAULT,
                new ShopPlan.View(ShopSections.FILTER_ALL, ShopSections.KIND_ROTATING, null, false), MAX_TILES);
        assertNull(rotating.locked(), "locked rows are standing stock");

        ShopPlan.Plan oneRun = ShopPlan.of(runs, status::get, ShopPlan.Settings.DEFAULT,
                new ShopPlan.View(ShopSections.runKey(ShopSections.Kind.CATEGORY, "items"), ShopSections.FILTER_ALL,
                        null, false), MAX_TILES);
        assertEquals(List.of(run(ShopSections.Kind.CATEGORY, "items", "a", "b")), oneRun.runs());
        assertNull(oneRun.locked());
    }

    // ==================== fixtures ====================

    /** The Prestige Rewards shop's shape: two looks, then each skill's fourth build, then each skill's cheaper respec. */
    @Nonnull
    private static List<ShopPlan.Run> prestigeRuns() {
        List<String> builds = new ArrayList<>();
        List<String> respecs = new ArrayList<>();
        for (String skill : SKILLS) {
            builds.add("build_slot_iv_" + lower(skill));
            respecs.add("cheaper_respec_" + lower(skill));
        }
        return List.of(run(ShopSections.Kind.CATEGORY, "looks", "radiant", "trailblazer"),
                new ShopPlan.Run(ShopSections.Kind.CATEGORY, "builds", builds),
                new ShopPlan.Run(ShopSections.Kind.CATEGORY, "respecs", respecs));
    }

    @Nonnull
    private static ShopPlan.Plan prestigePlan(@Nonnull Set<String> prestiged, @Nonnull ShopPlan.View view) {
        Map<String, ShopPlan.Status> status = new HashMap<>();
        for (String skill : SKILLS) {
            if (prestiged.contains(skill)) {
                continue;
            }
            GateRefusal gate = GateRefusal.factor(PRESTIGE, skill, 1.0, null, 0.0);
            status.put("build_slot_iv_" + lower(skill), locked(gate));
            status.put("cheaper_respec_" + lower(skill), locked(gate));
        }
        Function<String, ShopPlan.Status> lookup = status::get;
        return ShopPlan.of(prestigeRuns(), lookup, ShopPlan.Settings.DEFAULT, view, MAX_TILES);
    }

    @Nonnull
    private static ShopPlan.Status locked(@Nonnull GateRefusal... refusals) {
        return new ShopPlan.Status(false, false, true, false, List.of(refusals));
    }

    @Nonnull
    private static GateRefusal level(@Nonnull String skill, double at, double has) {
        return GateRefusal.factor(LEVEL, skill, at, null, has);
    }

    @Nonnull
    private static ShopPlan.Run run(@Nonnull ShopSections.Kind kind, @Nonnull String id, @Nonnull String... offers) {
        return new ShopPlan.Run(kind, id, List.of(offers));
    }

    @Nonnull
    private static List<String> ids(@Nonnull ShopPlan.Group group) {
        List<String> out = new ArrayList<>();
        for (ShopPlan.Row row : group.rows()) {
            out.add(row.offerId());
        }
        return out;
    }

    /** The head's lock line, and the name it carries as its {0} (null to check the line alone). */
    private static void assertHead(@Nonnull ShopPlan.Group group, @Nonnull String lineKey, String name) {
        Message heading = group.heading();
        assertEquals(lineKey, heading.getMessageId(), "the shared lock line, never an id or a raw key");
        if (name != null) {
            assertEquals(name, param(heading, "0"), "naming the requirement in words");
        }
    }

    private static String param(@Nonnull Message message, @Nonnull String key) {
        return message.getFormattedMessage().messageParams.get(key).rawText;
    }

    @Nonnull
    private static String lower(@Nonnull String value) {
        return value.toLowerCase(Locale.ROOT);
    }
}
