package com.ziggfreed.common.track.tree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.JsonAsset;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.track.PickState;
import com.ziggfreed.common.track.TrackDef;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.curve.CurveTable;
import com.ziggfreed.common.track.pick.PickService;
import com.ziggfreed.common.track.pick.PickService.Status;
import com.ziggfreed.common.track.pick.TrackPickAsset;
import com.ziggfreed.common.track.pick.TrackTree;
import com.ziggfreed.common.ui.kit.BoardColumn;
import com.ziggfreed.common.ui.kit.BoardNode;
import com.ziggfreed.common.ui.kit.BoardRow;
import com.ziggfreed.common.ui.kit.DetailLine;
import com.ziggfreed.common.ui.kit.NodeState;
import com.ziggfreed.common.ui.kit.Pill;
import com.ziggfreed.common.ui.kit.Plate;
import com.ziggfreed.common.ui.kit.RoadEntry;
import com.ziggfreed.common.ui.kit.RoadModel;
import com.ziggfreed.common.ui.kit.Stat;
import com.ziggfreed.common.ui.kit.TreeBoard;
import com.ziggfreed.common.ui.kit.TreeBoardPainter;

/**
 * A track's page laid out from fixture tracks, no server (the reader's pure layout, {@link TreePagePlan} and
 * {@link RoadPlan}): every tree shape lands inside the page's board, whatever its author wrote (four branches, a fifth, no
 * picks outside the branches, a branch switched off whole, a row wider than its column, a very long tree), a choice is
 * one node, and the road lays each point on the level that paid it, in the order the takes were made, folding the
 * decades behind the player; a track whose levels are named tiers reads as a rank road with no level numbers.
 */
class TrackPagePlanTest {

    /** The fixture's picks by id: each a branch, an optional choice group and a frame. */
    private final Map<String, TrackPickAsset> picks = new HashMap<>();

    private final TrackPageRead.Lookup lookup = new TrackPageRead.Lookup() {
        @Nullable
        @Override
        public TrackPickAsset asset(@Nonnull String pickId) {
            return picks.get(TrackKey.normalize(pickId));
        }

        @Nonnull
        @Override
        public Message pickName(@Nonnull String pickId) {
            return Message.raw(pickId);
        }

        @Nullable
        @Override
        public Message description(@Nonnull String pickId) {
            return null;
        }

        @Nonnull
        @Override
        public Message branchName(@Nonnull TrackAsset track, @Nonnull String branch) {
            return Message.raw(branch);
        }

        @Nullable
        @Override
        public Message trainerName(@Nonnull String placement) {
            return Message.raw(placement);
        }

        @Nonnull
        @Override
        public Message trackName(@Nullable String trackId) {
            return Message.raw(String.valueOf(trackId));
        }

        @Nonnull
        @Override
        public List<DetailLine> priceLines(@Nonnull String pickId, int taken) {
            return List.of();
        }

        @Override
        public boolean free(@Nonnull String pickId, int taken) {
            return true;
        }

        @Nullable
        @Override
        public Plate.Layers plate(@Nonnull TrackAsset track) {
            return null;
        }

        @Nullable
        @Override
        public Stat pointsFigure(@Nonnull TrackAsset track, int spent) {
            return null;
        }

        @Nullable
        @Override
        public Pill badge(int prestige) {
            return null;
        }
    };

    // ==================== the board ====================

    @Test
    void fourBranchesShareOneBoardAndAWideRowGoesOnUnderItsGate() throws IOException {
        TrackPageRead read = read(tree(List.of(
                root(node("root_a"), node("root_b")),
                branch("first", 0, row(1, 0, 0, nodes("f", 5))),
                branch("second", 0, row(1, 0, 0, nodes("s", 2))),
                branch("third", 0, row(1, 0, 0, nodes("t", 2))),
                branch("fourth", 0, row(1, 0, 0, nodes("u", 2))))), 10);
        List<TreeBoard> boards = TreePagePlan.boards(read, lookup, null);
        assertEquals(1, boards.size(), "four branches share one board");
        TreeBoard board = boards.get(0);
        assertEquals(4, board.columns().size());
        assertEquals(2, board.basics().size(), "the picks outside the branches across the top");
        int perRow = TreeBoardPainter.nodesPerRow(TreePagePlan.SIZE, 4);
        BoardColumn first = board.columns().get(0);
        assertEquals(2, first.rows().size(), "five talents in a quarter of the board go on in a second row");
        assertEquals(first.rows().get(0).gate(), first.rows().get(1).gate(), "under the same gate");
        assertEquals(5, first.rows().get(0).nodes().size() + first.rows().get(1).nodes().size());
        assertEverythingFits(boards);
        assertTrue(perRow >= 3, "a quarter of the board still holds three talents a row");
    }

    @Test
    void aFifthBranchStartsASecondBoardWithNoBasics() throws IOException {
        List<TrackTree.Branch> branches = new ArrayList<>();
        branches.add(root(node("root_a")));
        for (String id : List.of("a", "b", "c", "d", "e")) {
            branches.add(branch(id, 0, row(1, 0, 0, nodes(id, 2))));
        }
        List<TreeBoard> boards = TreePagePlan.boards(read(tree(branches), 10), lookup, null);
        assertEquals(2, boards.size());
        assertEquals(4, boards.get(0).columns().size());
        assertEquals(1, boards.get(1).columns().size());
        assertTrue(boards.get(1).basics().isEmpty(), "the basics row stays on the first board");
        assertEverythingFits(boards);
    }

    @Test
    void noPicksOutsideTheBranchesHidesTheBasicsRow() throws IOException {
        List<TreeBoard> boards = TreePagePlan.boards(read(tree(List.of(
                branch("first", 0, row(1, 0, 0, nodes("f", 2))))), 10), lookup, null);
        assertTrue(boards.get(0).basics().isEmpty());
        assertNull(boards.get(0).basicsLine());
    }

    @Test
    void aBranchSwitchedOffWholeShowsItsNodesVeiledInTheirPlaces() throws IOException {
        TrackTree.Node off = new TrackTree.Node("shade_1", "shade", 0, 1, 0, 3, 1, null, List.of(), List.of(),
                List.of(), Status.UNKNOWN, List.of(), List.of(), true);
        List<TreeBoard> boards = TreePagePlan.boards(read(tree(List.of(
                branch("first", 0, row(1, 0, 0, nodes("f", 2))),
                branch("shade", 0, row(1, 0, 0, List.of(off))))), 10), lookup, null);
        BoardColumn shade = boards.get(0).columns().get(1);
        BoardNode node = shade.rows().get(0).nodes().get(0);
        assertEquals(NodeState.OFF, node.state(), "a switched-off talent is drawn off, never a hole");
        assertFalse(node.canTake());
    }

    @Test
    void aVeryLongTreeKeepsEveryRowInItsColumn() throws IOException {
        List<TrackTree.Row> rows = new ArrayList<>();
        for (int r = 0; r < 16; r++) {
            rows.add(row(r + 1, r * 5, Math.max(0, r * 5 - 20), nodes("l" + r, 3)));
        }
        List<TreeBoard> boards = TreePagePlan.boards(read(tree(List.of(
                new TrackTree.Branch("long", 20, rows))), 10), lookup, null);
        BoardColumn column = boards.get(0).columns().get(0);
        assertEquals(16, column.rows().size(), "one board row a row of the tree, the board host scrolls");
        assertEquals(BoardRow.State.OPEN, column.rows().get(4).state());
        assertEquals(BoardRow.State.NEXT, column.rows().get(5).state(), "the first row not open is the next");
        assertEquals(BoardRow.State.LOCKED, column.rows().get(6).state());
        assertEverythingFits(boards);
    }

    @Test
    void aChoiceIsOneNodeShowingItsFacesUntilOneIsTaken() throws IOException {
        picks.put("duel_a", pick("duel_a", "{ \"Branch\": \"first\", \"Node\": [ \"Duel\" ], \"Frame\": \"Rare\" }"));
        picks.put("duel_b", pick("duel_b", "{ \"Branch\": \"first\", \"Node\": [ \"Duel\" ], \"Frame\": \"Rare\" }"));
        TrackTree.Node a = new TrackTree.Node("duel_a", "first", 0, 1, 0, 1, 1, null, List.of("duel_b"), List.of(),
                List.of(), Status.DONE, List.of());
        TrackTree.Node b = new TrackTree.Node("duel_b", "first", 0, 1, 0, 1, 1, null, List.of("duel_a"), List.of(),
                List.of(), Status.DONE, List.of());
        BoardNode untaken = TreePagePlan.boards(read(tree(List.of(branch("first", 0, row(1, 0, 0, List.of(a, b))))),
                10), lookup, "duel_b").get(0).columns().get(0).rows().get(0).nodes().get(0);
        assertTrue(untaken.showsFaces(), "an untaken choice shows its faces");
        assertEquals(2, untaken.faces().size());
        assertTrue(untaken.selected(), "read while either face is the one picked");
        assertEquals("Rare", untaken.frame());

        TrackTree.Node took = new TrackTree.Node("duel_b", "first", 0, 1, 1, 1, 1, null, List.of("duel_a"), List.of(),
                List.of(), Status.MAXED, List.of());
        TrackTree.Node closed = new TrackTree.Node("duel_a", "first", 0, 1, 0, 1, 1, null, List.of("duel_b"),
                List.of(), List.of(), Status.NODE_TAKEN, List.of("duel_b"));
        BoardNode taken = TreePagePlan.boards(read(tree(List.of(branch("first", 1, row(1, 0, 0,
                List.of(closed, took))))), 10), lookup, null).get(0).columns().get(0).rows().get(0).nodes().get(0);
        assertEquals("duel_b", taken.id(), "the face taken is the one the node shows");
        assertFalse(taken.showsFaces());
        assertTrue(taken.top());
    }

    // ==================== the road ====================

    @Test
    void eachPointLandsOnTheLevelThatPaidItInTheOrderTakesWereMade() throws IOException {
        picks.put("cheap", pick("cheap", "{ \"Branch\": \"first\", \"Cost\": { \"Points\": 1 }, \"Repeat\": { \"Max\": 3 } }"));
        picks.put("big", pick("big", "{ \"Branch\": \"second\", \"Cost\": { \"Points\": 3 } }"));
        TrackPageRead read = new TrackPageRead(def(100), tree(List.of(branch("first", 2, row(1, 0, 0,
                nodes("f", 1))))), 8, 8, 8, 0L, 0, 7, 5, 2, List.of("cheap", "big", "cheap"), List.of(), List.of(),
                false, false, 0, null);
        Map<Integer, List<RoadPlan.Point>> points = RoadPlan.points(read, lookup);
        assertEquals("cheap", points.get(2).get(0).pickId(), "level 2 paid the first take");
        assertEquals("big", points.get(3).get(0).pickId(), "a pick costing three spans three levels");
        assertEquals("big", points.get(5).get(0).pickId());
        assertEquals("cheap", points.get(6).get(0).pickId());
        assertEquals(2, points.get(6).get(0).rank(), "its second rank");
        assertTrue(points.get(7).get(0).waiting(), "earned and not spent: waiting");
        assertTrue(points.get(8).get(0).waiting());
        assertTrue(points.get(9).get(0).ahead(), "past the level: ahead");
    }

    @Test
    void theRoadShowsTheLevelsAheadFaintAndFoldsTheDecadesBehind() throws IOException {
        TrackPageRead read = new TrackPageRead(def(100), tree(List.of(branch("first", 0, row(1, 0, 0,
                nodes("f", 1))))), 52, 52, 52, 0L, 0, 51, 0, 51, List.of(), List.of(), List.of(), false, false, 0,
                null);
        RoadModel road = RoadPlan.road(read, lookup, Set.of());
        assertTrue(road.entries().get(0) instanceof RoadEntry.Head, "Coming up heads the road");
        RoadEntry.Level next = (RoadEntry.Level) road.entries().get(1);
        assertEquals("point:54", next.id(), "two levels ahead, newest first");
        assertTrue(next.faint());
        RoadEntry.Level here = levelRow(road, "point:52");
        assertTrue(here.here(), "the player stands on 52");
        assertEquals(RoadEntry.Marker.HERE, here.marker());
        assertNotNull(here.action(), "a point waiting there: Spend");
        long decades = road.entries().stream().filter(e -> e instanceof RoadEntry.Decade).count();
        assertEquals(4, decades, "levels 1 to 40 fold, a strip row each; the decade before the player's stays open");
        assertNull(find(road, "point:35"), "a folded level has no row of its own");
        assertNotNull(find(road, "point:45"), "the decade before stays unfolded");

        RoadModel unfolded = RoadPlan.road(read, lookup, Set.of(3));
        assertNotNull(find(unfolded, "point:35"), "a decade the player opened shows its levels");
        for (RoadEntry entry : unfolded.entries()) {
            if (entry instanceof RoadEntry.Decade decade) {
                assertEquals(10, decade.strip().size(), "a decade's strip holds its ten levels");
            }
        }
    }

    @Test
    void aTrackOfNamedTiersReadsAsARankRoadWithNoNumbers() throws IOException {
        TrackAsset asset = decode(TrackAsset.CODEC, TrackAsset.class, "Ranks", "{ \"Cap\": 30 }");
        CurveTable table = CurveTable.build(List.of(CurveTable.Piece.hybrid(10, 2, 30)), 0,
                List.of(new CurveTable.Tier("low", 1, null), new CurveTable.Tier("mid", 10, null),
                        new CurveTable.Tier("high", 20, null)));
        TrackPageRead read = new TrackPageRead(new TrackDef(asset, table), null, 12, 12, 12, 0L, 0, 0, 0, 0,
                List.of(), List.of(), List.of(), false, false, 0, null);
        RoadModel road = RoadPlan.road(read, lookup, Set.of());
        assertEquals(3, road.entries().size(), "one row a tier");
        for (RoadEntry entry : road.entries()) {
            assertNull(((RoadEntry.Level) entry).number(), "a rank road shows no level numbers");
        }
        assertEquals("tier:high", ((RoadEntry.Level) road.entries().get(0)).id(), "the top tier first");
        assertTrue(((RoadEntry.Level) road.entries().get(1)).here(), "the player stands in the middle tier");
    }

    // ==================== helpers ====================

    /** No node on any board is drawn past its column: each row holds no more than its column fits. */
    private static void assertEverythingFits(@Nonnull List<TreeBoard> boards) {
        for (TreeBoard board : boards) {
            assertTrue(board.columns().size() <= TreeBoardPainter.MAX_COLUMNS);
            int perRow = TreeBoardPainter.nodesPerRow(TreePagePlan.SIZE, board.columns().size());
            for (BoardColumn column : board.columns()) {
                for (BoardRow row : column.rows()) {
                    assertTrue(row.nodes().size() <= perRow, column.id() + " holds a row wider than its column");
                }
            }
        }
    }

    // ==================== the plan's points, its spend's line, and when a level was reached ====================

    /**
     * The plan's count is in points (digest 221): each rank planned costs its pick's points, so a perk at 3 points
     * counts 3; while the points to spend cover it the line says the sum, else both numbers; no plan, no line.
     */
    @Test
    void thePlansCountSumsWhatEachRankCostsAndSaysBothWhenItHoldsMore() throws IOException {
        picks.put("perk", pick("perk", "{ \"Branch\": \"first\", \"Cost\": { \"Points\": 3 }, \"Repeat\": { \"Max\": 3 } }"));
        picks.put("cheap", pick("cheap", "{ \"Branch\": \"first\", \"Cost\": { \"Points\": 1 } }"));
        TreePagePlan.Toolbar over = TreePagePlan.toolbar(planRead(List.of("perk", "perk", "cheap"), 5), lookup, false);
        assertEquals(3, over.planLeft(), "three ranks planned");
        assertEquals(7, over.planPoints(), "two ranks at 3 points and one at 1 cost 7 points, not 3");
        assertTrue(over.planCount().getMessageId().endsWith("tree.plan.count.over"), "7 planned, 5 to spend: both");
        TreePagePlan.Toolbar covered = TreePagePlan.toolbar(planRead(List.of("cheap", "perk"), 5), lookup, false);
        assertEquals(4, covered.planPoints());
        assertTrue(covered.planCount().getMessageId().endsWith("tree.plan.count"), "the points cover it: the sum");
        assertNull(TreePagePlan.toolbar(planRead(List.of(), 5), lookup, false).planCount(), "no plan, no line");
    }

    /** A plan's spend always says what it did, naming in the same line what it passed over. */
    @Test
    void aPlansSpendSaysWhatItTookAndWhatItPassedOver() {
        Message passed = Message.raw("Flow");
        assertTrue(TreePagePlan.planToast(3, null).message().getMessageId().endsWith("toast.plan.spent"));
        assertTrue(TreePagePlan.planToast(3, passed).message().getMessageId().endsWith("toast.plan.spent.passed"));
        assertTrue(TreePagePlan.planToast(0, passed).message().getMessageId().endsWith("toast.plan.passed"),
                "nothing taken but something passed over: it says which");
        assertTrue(TreePagePlan.planToast(0, null).message().getMessageId().endsWith("toast.plan.none"));
    }

    /**
     * When a level was reached reads in whole days of the server's zone, so the words move on at midnight and read
     * the same after a restart: today, yesterday, a few days ago, the date, then over a year ago.
     */
    @Test
    void aReachedLevelReadsTodayYesterdayDaysADateThenOverAYear() {
        ZoneId zone = ZoneId.of("UTC");
        long reached = LocalDateTime.of(2026, 11, 29, 23, 59).atZone(zone).toInstant().toEpochMilli();
        long sameNight = LocalDateTime.of(2026, 11, 29, 23, 59, 59).atZone(zone).toInstant().toEpochMilli();
        long pastMidnight = LocalDateTime.of(2026, 11, 30, 0, 0, 1).atZone(zone).toInstant().toEpochMilli();
        assertEquals(ReachedLine.When.TODAY, ReachedLine.dayOf(reached, sameNight, zone).when());
        assertEquals(ReachedLine.When.YESTERDAY, ReachedLine.dayOf(reached, pastMidnight, zone).when(),
                "two minutes later, past midnight: yesterday");
        ReachedLine.Day three = ReachedLine.dayOf(reached, pastMidnight + 2L * 86_400_000L, zone);
        assertEquals(ReachedLine.When.DAYS, three.when());
        assertEquals(3, three.days());
        ReachedLine.Day week = ReachedLine.dayOf(reached, pastMidnight + 6L * 86_400_000L, zone);
        assertEquals(ReachedLine.When.DATE, week.when(), "a week on: the date");
        assertEquals(11, week.month());
        assertEquals(29, week.dayOfMonth());
        assertEquals(ReachedLine.When.LONG_AGO, ReachedLine.dayOf(reached, reached + 400L * 86_400_000L, zone).when());
        assertEquals(ReachedLine.When.TODAY, ReachedLine.dayOf(reached, reached - 3_600_000L, zone).when(),
                "a clock set back never reads a day in the future");
        assertNull(ReachedLine.of(52, 0L, sameNight, zone), "no time on record: no line");
    }

    /** The You are here row carries when its level was reached, and nothing while no time is on record. */
    @Test
    void theHereRowSaysWhenItsLevelWasReachedOnlyWhileATimeIsOnRecord() throws IOException {
        TrackPageRead none = hereRead(0L);
        assertNull(levelRow(RoadPlan.road(none, lookup, Set.of()), "point:52").meta(), "no time: nothing said");
        TrackPageRead today = hereRead(System.currentTimeMillis());
        Message meta = levelRow(RoadPlan.road(today, lookup, Set.of()), "point:52").meta();
        assertNotNull(meta);
        assertTrue(meta.getMessageId().startsWith(TreeText.PREFIX + "road.reached."), meta.getMessageId());
    }

    /**
     * A consumer's button that shows once a talent is taken appears with the take and leaves with its undo: the row is
     * painted again only when the host's buttons changed, and a press on a button gone since opens nothing.
     */
    @Test
    void aHostsButtonAppearsWithTheTakeThatShowsItAndLeavesWithItsUndo() {
        TreePages.Button sources = new TreePages.Button("stat_sources", Message.raw("Stat sources"), null,
                (viewer, track) -> false);
        TreePages.Button herd = new TreePages.Button("herd_book", Message.raw("Herd Book"), null,
                (viewer, track) -> false);
        // A host answering its buttons off the picks: the second button while its talent is taken.
        Function<PickState, List<TreePages.Button>> host = state -> state.takesOf("Your_Herd_Book") > 0
                ? List.of(sources, herd) : List.of(sources);
        List<TreePages.Button> painted = host.apply(PickState.EMPTY);
        PickState spent = PickState.EMPTY.withTakes("Your_Herd_Book", 1);
        List<TreePages.Button> afterSpend = host.apply(spent);
        assertTrue(TreePagePlan.buttonsMoved(painted, afterSpend), "the spend shows the button: the row is painted again");
        assertNotNull(TreePagePlan.pressed(afterSpend, "herd_book"));
        List<TreePages.Button> afterUndo = host.apply(spent.withTakes("Your_Herd_Book", -1));
        assertTrue(TreePagePlan.buttonsMoved(afterSpend, afterUndo), "its undo takes the button away again");
        assertNull(TreePagePlan.pressed(afterUndo, "herd_book"), "a press on the gone button opens nothing");
        assertFalse(TreePagePlan.buttonsMoved(afterUndo, host.apply(PickState.EMPTY)),
                "the same buttons: the row is left as it is, never bound twice");
    }

    /**
     * With one build open there is no Compare (nothing to compare it with) and the next build shows locked, its press
     * saying how it opens and that the picks saved there are kept; with two open, Compare opens the other one. The
     * locked tile stands among the open ones in build order, so a third opened before the second reads after it.
     */
    @Test
    void oneOpenBuildHasNoCompareAndShowsTheNextLocked() throws IOException {
        PickService.LockedLoadout second = new PickService.LockedLoadout(2, 4, null, null);
        TreePagePlan.Toolbar one = TreePagePlan.toolbar(buildsRead(List.of(new PickService.LoadoutView(1, 6, true)),
                List.of(second)), lookup, false);
        assertEquals(0, one.compare(), "one build open: nothing to compare");
        assertEquals(second, one.locked());
        assertTrue(one.lockedOnToolbar(), "beside the one open build");
        assertTrue(TreePagePlan.lockedToast("first", second).message().getMessageId().endsWith("toast.build.locked.kept"),
                "picks saved there: the line says they are kept");
        PickService.LockedLoadout empty = new PickService.LockedLoadout(2, 0, null, null);
        assertTrue(TreePagePlan.lockedToast("first", empty).message().getMessageId().endsWith("toast.build.locked"));

        TreePagePlan.Toolbar two = TreePagePlan.toolbar(buildsRead(List.of(new PickService.LoadoutView(1, 6, true),
                new PickService.LoadoutView(2, 3, false)), List.of()), lookup, false);
        assertEquals(2, two.compare(), "two open: Compare opens the other");
        assertNull(two.locked(), "nothing closed, no locked tile");
        assertFalse(two.lockedOnToolbar());

        assertEquals(1, one.lockedAt(), "the locked second stands after the open first");
        TreePagePlan.Toolbar thirdFirst = TreePagePlan.toolbar(buildsRead(List.of(new PickService.LoadoutView(1, 6, true),
                new PickService.LoadoutView(3, 2, false)), List.of(second)), lookup, false);
        assertEquals(1, thirdFirst.lockedAt(),
                "the third opened first: the locked second stands between them, in build order");
    }

    @Nonnull
    private TrackPageRead planRead(@Nonnull List<String> plan, int left) throws IOException {
        TrackDef def = def(100);
        return new TrackPageRead(def, tree(List.of(branch("first", 0, row(1, 0, 0, nodes("f", 1))))), 20, 20, 20, 0L,
                0, left, 0, left, List.of(), List.of(), List.of(), false, false, 0, null, plan, 0,
                PickService.Loadouts.none(def.id()));
    }

    @Nonnull
    private TrackPageRead buildsRead(@Nonnull List<PickService.LoadoutView> open,
            @Nonnull List<PickService.LockedLoadout> locked) throws IOException {
        TrackDef def = def(100);
        return new TrackPageRead(def, tree(List.of(branch("first", 0, row(1, 0, 0, nodes("f", 1))))), 20, 20, 20, 0L,
                0, 5, 0, 5, List.of(), List.of(), List.of(), false, false, 0, null, List.of(), 0,
                new PickService.Loadouts(def.id(), 1, 1, open, locked));
    }

    @Nonnull
    private TrackPageRead hereRead(long reachedAt) throws IOException {
        TrackDef def = def(100);
        return new TrackPageRead(def, tree(List.of(branch("first", 0, row(1, 0, 0, nodes("f", 1))))), 52, 52, 52, 0L,
                0, 51, 0, 51, List.of(), List.of(), List.of(), false, false, 0, null, List.of(), 0,
                PickService.Loadouts.none(def.id()), reachedAt, Map.of());
    }

    @Nullable
    private static RoadEntry find(@Nonnull RoadModel road, @Nonnull String id) {
        for (RoadEntry entry : road.entries()) {
            if (entry instanceof RoadEntry.Level level && level.id().equals(id)) {
                return level;
            }
        }
        return null;
    }

    @Nonnull
    private static RoadEntry.Level levelRow(@Nonnull RoadModel road, @Nonnull String id) {
        RoadEntry entry = find(road, id);
        assertNotNull(entry, id);
        return (RoadEntry.Level) entry;
    }

    @Nonnull
    private TrackPageRead read(@Nonnull TrackTree.View tree, int level) throws IOException {
        return new TrackPageRead(def(100), tree, level, level, level, 0L, 0, level - 1, 0, level - 1, List.of(),
                List.of(), List.of(), false, false, 0, null);
    }

    @Nonnull
    private static TrackTree.View tree(@Nonnull List<TrackTree.Branch> branches) throws IOException {
        return new TrackTree.View(def(100), 10, 9, 0, 9, branches);
    }

    @Nonnull
    private static TrackDef def(int cap) throws IOException {
        TrackAsset asset = decode(TrackAsset.CODEC, TrackAsset.class, "Sample",
                "{ \"Cap\": " + cap + ", \"Points\": { \"PerLevel\": 1 } }");
        return new TrackDef(asset, CurveTable.build(List.of(CurveTable.Piece.hybrid(10, 2, cap)), 0, List.of()));
    }

    @Nonnull
    private static TrackTree.Branch root(@Nonnull TrackTree.Node... nodes) {
        return new TrackTree.Branch(null, 0, List.of(new TrackTree.Row(1, 0, 0, List.of(nodes))));
    }

    @Nonnull
    private static TrackTree.Branch branch(@Nonnull String id, int spent, @Nonnull TrackTree.Row... rows) {
        return new TrackTree.Branch(id, spent, List.of(rows));
    }

    @Nonnull
    private static TrackTree.Row row(int index, int gate, int missing, @Nonnull List<TrackTree.Node> nodes) {
        return new TrackTree.Row(index, gate, missing, nodes);
    }

    @Nonnull
    private static List<TrackTree.Node> nodes(@Nonnull String prefix, int count) {
        List<TrackTree.Node> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            out.add(node(prefix + "_" + i));
        }
        return out;
    }

    @Nonnull
    private static TrackTree.Node node(@Nonnull String id) {
        return new TrackTree.Node(id, null, 0, 1, 0, 3, 1, null, List.of(), List.of(), List.of(), Status.DONE,
                List.of());
    }

    @Nonnull
    private static TrackPickAsset pick(@Nonnull String id, @Nonnull String json) throws IOException {
        return decode(TrackPickAsset.CODEC, TrackPickAsset.class, id, json);
    }

    private static <T extends JsonAsset<String>> T decode(AssetBuilderCodec<String, T> codec, Class<T> type,
            String id, String json) throws IOException {
        AssetExtraInfo.Data data = new AssetExtraInfo.Data(type, id, null);
        return codec.decodeJsonAsset(RawJsonReader.fromJsonString(json), new AssetExtraInfo<>(data));
    }
}
