package com.ziggfreed.common.track.tree;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.i18n.ContentKeys;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.progress.gate.GateRefusal;
import com.ziggfreed.common.progress.gate.RefusalLines;
import com.ziggfreed.common.track.TrackDef;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.track.TrackText;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.asset.TrackCategoryAsset;
import com.ziggfreed.common.track.asset.TrackCategoryConfig;
import com.ziggfreed.common.track.pick.PickPicture;
import com.ziggfreed.common.track.pick.PickService;
import com.ziggfreed.common.track.pick.PickService.Status;
import com.ziggfreed.common.track.pick.TrackPickAsset;
import com.ziggfreed.common.track.pick.TrackPicks;
import com.ziggfreed.common.track.pick.TrackTree;
import com.ziggfreed.common.ui.kit.BoardColumn;
import com.ziggfreed.common.ui.kit.BoardNode;
import com.ziggfreed.common.ui.kit.BoardRow;
import com.ziggfreed.common.ui.kit.DetailLine;
import com.ziggfreed.common.ui.kit.MedallionView;
import com.ziggfreed.common.ui.kit.NodeState;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.kit.Pill;
import com.ziggfreed.common.ui.kit.Tick;
import com.ziggfreed.common.ui.kit.Tone;
import com.ziggfreed.common.ui.kit.TreeBoard;
import com.ziggfreed.common.ui.kit.TreeBoardPainter;
import com.ziggfreed.common.ui.toast.ToastKind;
import com.ziggfreed.common.ui.toast.ToastSpec;

/**
 * What a track's Talent tree shows (pure, over a {@link TrackPageRead}), and the one place the page document's ids are
 * spelled: the whole tree on the kit's board (the picks in no branch across the top, then a column per branch in the
 * track's order, each row's gate in its gutter, a choice's faces on one node, a node switched off on this server in its
 * place, a pick a trainer teaches where it sits), and the panel reading the talent the player picked (its medallion, its
 * sentence, what it needs, ticked, its price, where it is learned, Spend and Undo last). Every press the panel draws acts
 * through {@link PickService}, which asks every rule again.
 *
 * <p>A tree the approved mocks did not draw still lays out inside the page: a fourth branch takes a quarter of the board
 * ({@link TreeBoardPainter#columnWidth}); a fifth and on start a second board under the first, four to a board; a row
 * holding more talents than its column fits ({@link TreeBoardPainter#nodesPerRow}) goes on in a row of the same gate under
 * it; a basics row longer than a line wraps; no picks outside the branches hides the basics row; a branch whose nodes
 * are all switched off shows them veiled, never as a hole; a tree taller than the page scrolls in its host.
 */
final class TreePagePlan {

    static final String DOCUMENT = "Pages/ZigTrackTreePage.ui";
    static final String CLOSE = "#CloseButton";
    static final String COLUMN = "#TrackColumn";
    static final String BANNER = "#Banner";
    static final String VIEW_TABS = "#ViewTabs";
    static final String HEADER_BUTTONS = "#HeaderButtons";
    static final String RESPEC = "#RespecButton";
    static final String ROAD_VIEW = "#RoadView";
    static final String ROAD = "#Road";
    static final String BUILD_HEAD = "#BuildHead";
    static final String BUILD_BRANCHES = "#BuildBranches";
    static final String BUILD_BASICS = "#BuildBasics";
    static final String BUILD_BASICS_NAME = "#BuildBasicsName";
    static final String BUILD_BASICS_POINTS = "#BuildBasicsPoints";
    static final String FURTHER_HEAD = "#FurtherHead";
    static final String FURTHER = "#FurtherLines";
    static final String BUILD_SPEND = "#BuildSpend";
    static final String TREE_VIEW = "#TreeView";
    static final String BOARD = "#Board";
    static final String BOARD_MORE = "#BoardMore";
    static final String PANEL = "#Panel";
    static final String MEDALLION = "#Medallion";
    static final String PANEL_LEAD = "#PanelLead";
    static final String NEEDS_HEAD = "#PanelNeedsHead";
    static final String NEEDS = "#PanelNeeds";
    static final String CHOICE_HEAD = "#PanelChoiceHead";
    static final String CHOICE = "#PanelChoice";
    static final String SPEND = "#SpendButton";
    static final String UNDO = "#UndoButton";
    static final String HINT = "#PanelHint";
    static final String NOW = "#PanelNow";
    static final String NOW_HEAD = "#PanelNowHead";
    static final String NOW_LINE = "#PanelNowLine";
    static final String NEXT_EDGE = "#PanelNextEdge";
    static final String NEXT_HEAD = "#PanelNextHead";
    static final String NEXT_LINE = "#PanelNextLine";
    static final String PLAN_BUTTON = "#PlanButton";
    static final String TOOLBAR = "#TreeToolbar";
    static final String BUILD_TILES = "#BuildTiles";
    static final String BUILD_TILES_MORE = "#BuildTilesMore";
    static final String COMPARE = "#CompareButton";
    static final String PLAN_TOGGLE = "#PlanToggle";
    static final String SPEND_PLAN = "#SpendPlanButton";
    static final String REMEMBERED = "#RememberedButton";
    static final String PLAN_COUNT = "#PlanCount";

    /** A build tile's width in the kit's segment template, its gap included. */
    static final int TILE_STEP = 138;

    /** The page's tools ({@link TreeActions#TOOL}'s {@code Tab}). */
    static final String TOOL_PLAN_MODE = "planmode";
    static final String TOOL_PLAN = "plan";
    static final String TOOL_SPEND_PLAN = "spendplan";
    static final String TOOL_RESPEND = "respend";
    static final String TOOL_LOCKED_BUILD = "lockedbuild";

    /** The pages of the window a track page opens ({@link TreeActions#OPEN}'s {@code Tab}, before its id). */
    static final String OPEN_CHOOSE = "choose:";
    static final String OPEN_COMPARE = "compare:";

    /** One branch of the build beside the road, appended per branch into {@link #BUILD_BRANCHES}. */
    static final String BRANCH_TEMPLATE = "Pages/ZigTrackBuildBranch.ui";
    static final String BRANCH_ROOT = "#ZigTrackBuildBranch";
    static final String BRANCH_NAME = "#BranchName";
    static final String BRANCH_POINTS = "#BranchPoints";
    static final String BRANCH_BAR = "#BranchBar";
    static final String BRANCH_BIG = "#BranchBig";
    static final String BRANCH_NEXT = "#BranchNext";

    /** One consumer's button beside the views, appended per button into {@link #HEADER_BUTTONS}. */
    static final String BUTTON_TEMPLATE = "Pages/ZigTrackPageButton.ui";
    static final String BUTTON = "#PageButton";
    /** One consumer button's width in its template, its gap included: the header's buttons are this many a button. */
    static final int BUTTON_STEP = 168;
    /** The row of views' height, which the header buttons' pushed Anchor keeps. */
    static final int VIEW_ROW_HEIGHT = 40;

    /** The board this page draws: the full board, nodes at 46. */
    static final TreeBoardPainter.Size SIZE = TreeBoardPainter.Size.BOARD;

    /** The frames a talent counts as a choice by on the board when the files say none: a choice group's. */
    private static final String CHOICE_FRAME = "Rare";

    private TreePagePlan() {
    }

    /**
     * What the panel reads for the talent the player picked: the pick shown (one face of a choice), its medallion, its
     * sentence, what it needs (ticked, its price lines, where it is learned), a choice's faces to read another by, Spend
     * (its words, whether it can be pressed now, why not, and whether a press charges a price and so asks twice), Undo
     * last, and the caption under them.
     */
    record Panel(@Nonnull String pickId, @Nonnull MedallionView medallion, @Nullable Message lead,
            @Nonnull List<DetailLine> needs, @Nonnull List<DetailLine> faces, @Nonnull Message spend,
            boolean spendEnabled, @Nullable Message spendTip, boolean charges, boolean undoEnabled,
            @Nonnull Message hint, @Nullable Message now, @Nullable Message next, boolean chooses,
            @Nullable Message planLabel, boolean planEnabled) {

        Panel {
            needs = List.copyOf(needs);
            faces = List.copyOf(faces);
        }
    }

    /**
     * The tools over the board: the saved builds (each a tile, the one in use lit), the open builds the toolbar has no
     * room for (each a tile on the row under it, {@link #BUILD_TILES_MORE}; empty for none), the next build not open yet
     * ({@code locked}, a tile of its own among the open ones in build order, whose press says how it opens; null for
     * none), the build
     * Compare opens beside the one in use (0 for none: fewer than two builds are open, so there is nothing to compare),
     * the plan's switch, its places still to take, whether the points now allow Spend my plan, the remembered takes
     * waiting to be taken back, what the places still to take cost in this track's points ({@code planPoints}: a rank's
     * cost each, so a perk at 3 points counts 3) and the points there are to spend ({@code points}).
     */
    record Toolbar(@Nonnull List<PickService.LoadoutView> builds, @Nonnull List<PickService.LoadoutView> moreBuilds,
            @Nullable PickService.LockedLoadout locked, int compare, boolean planMode, int planLeft,
            boolean planSpends, int remembered, int planPoints, int points) {

        Toolbar {
            builds = List.copyOf(builds);
            moreBuilds = List.copyOf(moreBuilds);
        }

        /**
         * Does the locked build's tile sit on the toolbar's own row: there while its open tiles leave a place, else on
         * the row under it after the builds past the toolbar's room.
         */
        boolean lockedOnToolbar() {
            return locked != null && builds.size() < MAX_TILES;
        }

        /**
         * Where the locked build's tile stands among its row's open tiles (the toolbar's while {@link #lockedOnToolbar},
         * else the row under it): before the first one numbered past it, so a row reads in build order ("Build 1 |
         * Build 2: locked | Build 3" for a player who opened the third first); 0 with no locked build.
         */
        int lockedAt() {
            List<PickService.LoadoutView> row = lockedOnToolbar() ? builds : moreBuilds;
            int at = 0;
            while (locked != null && at < row.size() && row.get(at).slot() < locked.slot()) {
                at++;
            }
            return at;
        }

        /**
         * What the plan costs, in points, said truly (digest 221): "Your plan: 5 points" while the points to spend cover
         * it, else both numbers ("12 points planned, 5 to spend"); null for no plan left.
         */
        @Nullable
        Message planCount() {
            if (planLeft <= 0) {
                return null;
            }
            return planPoints <= points ? TreeText.line("tree.plan.count", planPoints)
                    : TreeText.line("tree.plan.count.over", planPoints, points);
        }
    }

    /** The whole Talent tree: its boards (four branches a board), the panel, the pick it reads, and the tools. */
    record Plan(@Nonnull List<TreeBoard> boards, @Nullable Panel panel, @Nullable String selected,
            @Nonnull Toolbar toolbar) {

        Plan {
            boards = List.copyOf(boards);
        }
    }

    /**
     * The tree for {@code read}, the panel reading {@code selected} when the tree still shows it (else the first talent
     * that can be taken now, else the first), its medallion playing its sheen when {@code justTaken} names it.
     */
    @Nonnull
    static Plan of(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup, @Nullable String selected,
            @Nullable String justTaken) {
        return of(read, lookup, selected, justTaken, false);
    }

    /**
     * {@link #of(TrackPageRead, TrackPageRead.Lookup, String, String)} with the plan's switch ({@code planMode}: a press
     * on a talent plans it) as the player left it.
     */
    @Nonnull
    static Plan of(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup, @Nullable String selected,
            @Nullable String justTaken, boolean planMode) {
        Toolbar toolbar = toolbar(read, lookup, planMode);
        TrackTree.View tree = read.tree();
        if (tree == null) {
            return new Plan(List.of(), null, null, toolbar);
        }
        String shown = tree.node(selected) != null ? tree.node(selected).pickId() : firstToRead(tree, lookup);
        List<TreeBoard> boards = boards(read, lookup, shown);
        TrackTree.Node node = shown == null ? null : tree.node(shown);
        Panel panel = node == null ? null : panel(read, lookup, node,
                node.pickId().equals(justTaken == null ? null : TrackKey.normalize(justTaken)));
        return new Plan(boards, panel, shown, toolbar);
    }

    /**
     * Does the row of a consumer's buttons beside the views need painting again: the host now answers other buttons, by
     * id and in order, than the row holds ({@code painted}). A button whose showing hangs on what the player just did
     * on the page (a talent taken, an offer on sale) appears or leaves with that step this way.
     */
    static boolean buttonsMoved(@Nonnull List<TreePages.Button> painted, @Nonnull List<TreePages.Button> now) {
        if (painted.size() != now.size()) {
            return true;
        }
        for (int i = 0; i < now.size(); i++) {
            if (!painted.get(i).id().equals(now.get(i).id())) {
                return true;
            }
        }
        return false;
    }

    /**
     * The button a press names ({@code id}) among those the host answers {@code now}; null when it is gone (its talent
     * undone, its offer off sale), so the press repaints the page rather than opening what is no longer offered.
     */
    @Nullable
    static TreePages.Button pressed(@Nonnull List<TreePages.Button> now, @Nullable String id) {
        if (id == null) {
            return null;
        }
        for (TreePages.Button button : now) {
            if (button.id().equals(id)) {
                return button;
            }
        }
        return null;
    }

    /**
     * The tools for {@code read}: its open builds, the next one not open yet, the one Compare opens (only with two
     * builds or more open: with one, its own tile opens the same screen), and the plan.
     */
    @Nonnull
    static Toolbar toolbar(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup, boolean planMode) {
        PickService.Loadouts loadouts = read.loadouts();
        int compare = 0;
        if (loadouts.slots().size() > 1) {
            for (PickService.LoadoutView build : loadouts.slots()) {
                if (!build.active() && compare == 0) {
                    compare = build.slot();
                }
            }
        }
        PickService.LockedLoadout locked = loadouts.locked().isEmpty() ? null : loadouts.locked().get(0);
        boolean spends = !read.plan().isEmpty() && read.left() > 0 && read.tree() != null;
        List<PickService.LoadoutView> tiles = tiles(loadouts.slots());
        return new Toolbar(tiles, rest(loadouts.slots(), tiles), locked, compare, planMode, read.plan().size(),
                spends, read.remembered(), planPoints(read, lookup), read.left());
    }

    /**
     * What a press on the locked build's tile says (pure but for the words): its row's own line ({@code HintKey}, its
     * number and the track's name in it), which names where the key is sold, so only while a shop does sell it; else
     * that it opens with its key and who that is got from ({@code PickSources.where}); else that it is not open yet;
     * and, when the player saved picks there while it was open, that they wait for it.
     */
    @Nonnull
    static ToastSpec lockedToast(@Nonnull String trackId, @Nonnull PickService.LockedLoadout locked) {
        Message how;
        if (locked.hintKey() != null && (locked.keyPick() == null || locked.sources().sold())) {
            how = ContentKeys.tr(locked.hintKey(), locked.slot(), trackName(trackId));
        } else if (locked.keyPick() == null) {
            how = TreeText.line("toast.build.locked", locked.slot());
        } else {
            Message key = TrackText.pickName(locked.keyPick());
            Message where = locked.sources().where();
            how = where == null ? TreeText.line("toast.build.locked.key", locked.slot(), key)
                    : TreeText.line("toast.build.locked.key.at", locked.slot(), key, where);
        }
        return ToastSpec.of(ToastKind.INFO, locked.picks() > 0
                ? TreeText.line("toast.build.locked.kept", how, locked.picks()) : how);
    }

    /**
     * What the plan's places still to take cost in {@code read}'s track's points: each place its pick's points per rank
     * ({@code Cost.Points}), a pick paid from another track's points or one the fold no longer has counting nothing.
     */
    static int planPoints(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup) {
        long sum = 0L;
        for (String pickId : read.plan()) {
            TrackPickAsset asset = lookup.asset(pickId);
            if (asset != null && TrackPageRead.paysFrom(asset, read.def().id(), read.def().id())) {
                sum += asset.costPoints();
            }
        }
        return (int) Math.min(Integer.MAX_VALUE, sum);
    }

    /**
     * The open builds {@code shown} leaves out, in order (pure): the row under the toolbar holds them, so every build a
     * player owns has a tile however many their slots open.
     */
    @Nonnull
    static List<PickService.LoadoutView> rest(@Nonnull List<PickService.LoadoutView> builds,
            @Nonnull List<PickService.LoadoutView> shown) {
        List<PickService.LoadoutView> out = new ArrayList<>();
        for (PickService.LoadoutView build : builds) {
            if (!shown.contains(build)) {
                out.add(build);
            }
        }
        return out;
    }

    /** The most build tiles the row over the board holds beside its other tools (872 wide). */
    static final int MAX_TILES = 3;

    /** The builds shown as tiles: the one in use first kept, then the rest in order, at most {@link #MAX_TILES}. */
    @Nonnull
    static List<PickService.LoadoutView> tiles(@Nonnull List<PickService.LoadoutView> builds) {
        if (builds.size() <= MAX_TILES) {
            return builds;
        }
        List<PickService.LoadoutView> out = new ArrayList<>();
        // The one in use always shows: until it is placed, one place is kept for it.
        boolean placed = builds.stream().noneMatch(PickService.LoadoutView::active);
        for (PickService.LoadoutView build : builds) {
            int room = MAX_TILES - out.size();
            if (build.active()) {
                out.add(build);
                placed = true;
            } else if (room > (placed ? 0 : 1)) {
                out.add(build);
            }
            if (out.size() == MAX_TILES) {
                break;
            }
        }
        return out;
    }

    // ==================== the board ====================

    /**
     * The boards (pure): the basics row and the first four branches on the first, each further four on a board of their
     * own, every node grouped by its choice and its row wrapped to its column.
     */
    @Nonnull
    static List<TreeBoard> boards(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup,
            @Nullable String selected) {
        TrackTree.View tree = read.tree();
        if (tree == null) {
            return List.of();
        }
        TrackAsset track = read.def().asset();
        List<BoardNode> basics = new ArrayList<>();
        List<TrackTree.Branch> branches = new ArrayList<>();
        for (TrackTree.Branch branch : tree.branches()) {
            if (branch.isRoot()) {
                for (TrackTree.Row row : branch.rows()) {
                    basics.addAll(nodes(read, lookup, groups(row, lookup), selected));
                }
            } else {
                branches.add(branch);
            }
        }
        List<TreeBoard> out = new ArrayList<>();
        int max = TreeBoardPainter.MAX_COLUMNS;
        for (int from = 0; from < branches.size() || out.isEmpty(); from += max) {
            List<TrackTree.Branch> chunk = branches.subList(Math.min(from, branches.size()),
                    Math.min(from + max, branches.size()));
            int perRow = TreeBoardPainter.nodesPerRow(SIZE, chunk.size());
            List<BoardColumn> columns = new ArrayList<>();
            for (TrackTree.Branch branch : chunk) {
                columns.add(column(read, lookup, track, branch, selected, perRow));
            }
            boolean first = out.isEmpty();
            out.add(new TreeBoard(null, first ? basics : List.of(),
                    first && !basics.isEmpty() ? TreeText.line("detail.meta.root") : null, columns));
            if (branches.isEmpty()) {
                break;
            }
        }
        return out;
    }

    /** One branch's column: its name in its colour, its points, how far its next row is, and its rows. */
    @Nonnull
    private static BoardColumn column(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup,
            @Nonnull TrackAsset track, @Nonnull TrackTree.Branch branch, @Nullable String selected, int perRow) {
        List<BoardRow> rows = new ArrayList<>();
        boolean nextMarked = false;
        Message next = null;
        for (TrackTree.Row row : branch.rows()) {
            BoardRow.State state;
            if (row.open()) {
                state = BoardRow.State.OPEN;
            } else if (!nextMarked) {
                state = BoardRow.State.NEXT;
                nextMarked = true;
                next = TreeText.line("build.row.next", row.gate(), row.missing());
            } else {
                state = BoardRow.State.LOCKED;
            }
            List<BoardNode> nodes = nodes(read, lookup, groups(row, lookup), selected);
            for (int at = 0; at < nodes.size() || at == 0; at += perRow) {
                rows.add(new BoardRow(row.gate(), state, nodes.subList(Math.min(at, nodes.size()),
                        Math.min(at + perRow, nodes.size()))));
                if (nodes.isEmpty()) {
                    break;
                }
            }
        }
        return new BoardColumn(branch.id(), lookup.branchName(track, branch.id()),
                TrackTree.branchAccent(track, branch.id()), TreeText.line("column.points", branch.spent()), next,
                rows);
    }

    /**
     * A row's nodes grouped by the choice each is a face of on this track (its {@code Node}'s first group, the row's own
     * choice), in the row's order: a pick in no choice is a group of its own.
     */
    @Nonnull
    static List<List<TrackTree.Node>> groups(@Nonnull TrackTree.Row row, @Nonnull TrackPageRead.Lookup lookup) {
        Map<String, List<TrackTree.Node>> groups = new LinkedHashMap<>();
        for (TrackTree.Node node : row.nodes()) {
            TrackPickAsset asset = lookup.asset(node.pickId());
            String group = asset != null && asset.node() != null ? "node/" + asset.node() : "pick/" + node.pickId();
            groups.computeIfAbsent(group, k -> new ArrayList<>()).add(node);
        }
        return new ArrayList<>(groups.values());
    }

    @Nonnull
    private static List<BoardNode> nodes(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup,
            @Nonnull List<List<TrackTree.Node>> groups, @Nullable String selected) {
        List<BoardNode> out = new ArrayList<>(groups.size());
        for (List<TrackTree.Node> group : groups) {
            out.add(node(read, lookup, group, selected));
        }
        return out;
    }

    /**
     * One node on the board for a group of faces (one for a talent in no choice): the face taken, else the first, its
     * frame, picture, ranks and state; an untaken choice of two faces or more shows its faces; read by the panel when
     * any of its faces is the one picked. Its id is the face it shows, what a press on it carries.
     */
    @Nonnull
    static BoardNode node(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup,
            @Nonnull List<TrackTree.Node> group, @Nullable String selected) {
        TrackTree.Node shown = group.get(0);
        boolean read0 = false;
        for (TrackTree.Node face : group) {
            if (face.taken() > 0 && shown.taken() == 0) {
                shown = face;
            }
            read0 |= face.pickId().equals(selected);
        }
        TrackPickAsset asset = lookup.asset(shown.pickId());
        String frame = asset == null ? (group.size() > 1 ? CHOICE_FRAME : null) : asset.frame();
        NodeState state = groupState(shown, group);
        Message tooltip = TreeText.line("node.tip", lookup.pickName(shown.pickId()), stateWord(shown));
        BoardNode node = BoardNode.of(shown.pickId(), picture(lookup, shown.pickId()), frame, shown.taken(),
                ranks(shown), state, tooltip).withSelected(read0);
        if (group.size() > 1) {
            List<Picture> faces = new ArrayList<>(group.size());
            for (TrackTree.Node face : group) {
                faces.add(picture(lookup, face.pickId()));
            }
            node = node.withFaces(faces);
        }
        List<Integer> places = new ArrayList<>();
        for (TrackTree.Node face : group) {
            places.addAll(read.planPlaces(face.pickId()));
        }
        return node.withPlan(placesLine(places));
    }

    /** A node's places in the plan as its copper box reads them: "1", "2,3", or "4+" past two; null for none. */
    @Nullable
    static Message placesLine(@Nonnull List<Integer> places) {
        if (places.isEmpty()) {
            return null;
        }
        List<Integer> sorted = places.stream().sorted().toList();
        return switch (sorted.size()) {
            case 1 -> Msg.num(sorted.get(0));
            case 2 -> TreeText.line("plan.places", sorted.get(0), sorted.get(1));
            default -> TreeText.line("plan.places.more", sorted.get(0));
        };
    }

    /** A node's ranks as the kit draws them: its limit, or {@link BoardNode#UNLIMITED}. */
    private static int ranks(@Nonnull TrackTree.Node node) {
        return node.ranks() == Integer.MAX_VALUE ? BoardNode.UNLIMITED : Math.max(1, node.ranks());
    }

    /**
     * A talent's picture, which every tree surface draws (its node, its detail, a choice's cards, the compare view):
     * the one reading every page that shows a pick asks ({@link PickPicture}), so a talent naming no icon still draws.
     */
    @Nonnull
    static Picture picture(@Nonnull TrackPageRead.Lookup lookup, @Nonnull String pickId) {
        return PickPicture.of(lookup, pickId);
    }

    /**
     * Where a group of faces stands: its face taken reads as that face does; an untaken choice another track holds a
     * face of is locked; else as its first face.
     */
    @Nonnull
    static NodeState groupState(@Nonnull TrackTree.Node shown, @Nonnull List<TrackTree.Node> group) {
        if (shown.taken() == 0) {
            for (TrackTree.Node face : group) {
                if (face.status() == Status.NODE_TAKEN && !face.heldFaces().isEmpty()) {
                    return NodeState.LOCKED;
                }
            }
        }
        return state(shown);
    }

    /** Where one talent stands, as the kit draws it. */
    @Nonnull
    static NodeState state(@Nonnull TrackTree.Node node) {
        if (node.off()) {
            return NodeState.OFF;
        }
        if (node.atTrainer()) {
            return node.taken() > 0 ? NodeState.NO_POINTS : NodeState.LOCKED;
        }
        return switch (node.status()) {
            case DONE -> NodeState.CAN_TAKE;
            case MAXED, NO_POINTS, SPEND_CAP, CANNOT_PAY -> NodeState.NO_POINTS;
            default -> node.taken() > 0 ? NodeState.NO_POINTS : NodeState.LOCKED;
        };
    }

    /** The word a node's tooltip says under its name. */
    @Nonnull
    static Message stateWord(@Nonnull TrackTree.Node node) {
        if (node.off()) {
            return TreeText.line("state.off");
        }
        if (node.atTrainer()) {
            return TreeText.line(node.taken() > 0 ? "state.taken" : "state.trainer");
        }
        return switch (node.status()) {
            case MAXED -> TreeText.line("state.taken");
            case DONE -> TreeText.line("state.ready");
            case NOT_OPEN -> TreeText.line("state.level", node.opensAt());
            case NODE_TAKEN -> TreeText.line("state.closed");
            case NO_POINTS, SPEND_CAP -> TreeText.line("state.points");
            default -> TreeText.line("state.locked");
        };
    }

    /** The talent the panel reads when the player has picked none: the first that can be taken now, else the first. */
    @Nullable
    static String firstToRead(@Nonnull TrackTree.View tree, @Nonnull TrackPageRead.Lookup lookup) {
        String first = null;
        for (TrackTree.Branch branch : tree.branches()) {
            for (TrackTree.Row row : branch.rows()) {
                for (TrackTree.Node node : row.nodes()) {
                    if (first == null) {
                        first = node.pickId();
                    }
                    if (node.takeable()) {
                        return node.pickId();
                    }
                }
            }
        }
        return first;
    }

    // ==================== the panel ====================

    /**
     * The panel for {@code node}: its medallion (its sheen played when {@code shine}, its place in the plan in its copper
     * box), sentence, what it gives now and at its next rank (one stat a line), needs, Spend (Choose for an untaken
     * choice, which opens the Choose screen), Undo last, and Add to or Take out of my plan.
     */
    @Nonnull
    static Panel panel(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup,
            @Nonnull TrackTree.Node node, boolean shine) {
        TrackTree.View tree = read.tree();
        TrackTree.Branch branch = tree == null ? null : tree.branch(node.branch());
        TrackTree.Row row = rowOf(branch, node);
        TrackAsset track = read.def().asset();
        Message branchName = node.branch() == null ? null : lookup.branchName(track, node.branch());
        Message tag = branchName == null ? TreeText.line("detail.meta.root")
                : TreeText.line("detail.meta", branchName, row == null ? 1 : row.index());
        TrackPickAsset asset = lookup.asset(node.pickId());
        MedallionView medallion = MedallionView.of(picture(lookup, node.pickId()), asset == null ? null : asset.frame(),
                lookup.pickName(node.pickId()), tag, node.taken(), ranks(node), state(node)).withShine(shine)
                .withPlan(placesLine(read.planPlaces(node.pickId())));
        List<DetailLine> faces = faces(lookup, row, node);
        boolean free = lookup.free(node.pickId(), node.taken());
        boolean can = node.takeable() && !node.off() && !node.atTrainer();
        // An untaken choice is chosen on its own screen, face beside face: Spend opens it.
        List<TrackTree.Node> group = choiceGroup(lookup, row, node);
        boolean chooses = can && group.size() > 1 && group.stream().allMatch(face -> face.taken() == 0);
        Message spend = chooses ? TreeText.line("action.choose")
                : node.cost() > 0 ? TreeText.line("action.spend", node.cost())
                : !free ? TreeText.line("action.buy") : TreeText.line("action.take");
        Message tip = can ? null : node.maxed() ? reason(read, lookup, node, row, Status.MAXED)
                : reason(read, lookup, node, row, node.status());
        // What it gives at its rank and at the next, read from its own data (its grants, the files that answer to
        // it), so a talent whose effect lives in a proc or a mod shows what its next point adds too.
        List<Message> givesNow = lookup.gives(node.pickId(), node.taken());
        List<Message> givesNext = node.maxed() ? List.of() : lookup.gives(node.pickId(), node.taken() + 1);
        Message now = null;
        Message next = null;
        if (!(givesNow.isEmpty() && givesNext.isEmpty())) {
            Message held = TreeGrants.stacked(givesNow);
            now = held != null ? held : TreeText.line("panel.nothing");
            Message added = TreeGrants.stacked(givesNext);
            next = node.maxed() ? TreeText.line("panel.top") : added != null ? added : TreeText.line("panel.nothing");
        }
        boolean plannable = !node.off() && !node.atTrainer() && !node.maxed();
        boolean planned = !read.planPlaces(node.pickId()).isEmpty();
        Message planLabel = planned ? TreeText.line("plan.remove") : plannable ? TreeText.line("plan.add") : null;
        return new Panel(node.pickId(), medallion, lookup.description(node.pickId()),
                needs(read, lookup, node, row, branchName), faces, spend, can, tip, !free, read.canUndo(),
                TreeText.line("hint.undo.short"), now, next, chooses, planLabel, planned || plannable);
    }

    @Nullable
    private static TrackTree.Row rowOf(@Nullable TrackTree.Branch branch, @Nonnull TrackTree.Node node) {
        if (branch == null) {
            return null;
        }
        for (TrackTree.Row row : branch.rows()) {
            for (TrackTree.Node each : row.nodes()) {
                if (each.pickId().equals(node.pickId())) {
                    return row;
                }
            }
        }
        return null;
    }

    /**
     * What the talent needs, each ticked when met: its row's points in its branch, its level, what comes first, what
     * shuts it past its row (a feature this server lacks, a lock a pick generator laid such as a trainer's task), else
     * something else its files ask, its points (from another track's when they pay), its price beside them; then where
     * it is learned when a trainer teaches it, or that it is switched off here.
     */
    @Nonnull
    private static List<DetailLine> needs(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup,
            @Nonnull TrackTree.Node node, @Nullable TrackTree.Row row, @Nullable Message branchName) {
        List<DetailLine> lines = new ArrayList<>();
        if (node.off()) {
            lines.add(DetailLine.of(Picture.NONE, TreeText.line("state.off")));
            return lines;
        }
        if (branchName != null && node.gate() > 0) {
            lines.add(ticked(TreeText.line("need.branch", node.gate(), branchName), row == null || row.open()));
        }
        if (node.opensAt() > 1) {
            lines.add(ticked(TreeText.line("need.level", node.opensAt()), read.pickLevel() >= node.opensAt()));
        }
        for (String needed : node.prerequisites()) {
            lines.add(ticked(TreeText.line("need.before", lookup.pickName(needed)), !node.missing().contains(needed)));
        }
        // What shuts it past its row reads as one list: its own Requires' named part (a feature this server lacks)
        // first, then each lock a pick generator laid on it (a trainer's task), ticked once met.
        GateRefusal own = node.status() == Status.LOCKED ? specificLock(node) : null;
        if (own != null) {
            lines.add(ticked(RefusalLines.line(own), false));
        }
        if (node.shutForEveryone()) {
            // Shut for everyone here: its branch counts it as taken, so the rows above it still open.
            lines.add(DetailLine.of(Picture.NONE, TreeText.line("need.counts_above")).wrapped());
        }
        boolean lockHolds = false;
        for (TrackPageRead.LockLine lock : read.locksOf(node.pickId())) {
            lines.add(ticked(lock.line(), lock.met()));
            lockHolds |= !lock.met();
        }
        if (node.status() == Status.LOCKED && own == null && !lockHolds && (row == null || row.open())) {
            lines.add(ticked(TreeText.line("need.other"), false));
        }
        // Ticked like every need above it once the player is short of it: which part is still missing.
        List<DetailLine> price = lookup.priceLines(node.pickId(), node.taken(), node.unpaid());
        if (node.cost() <= 0) {
            if (price.isEmpty()) {
                lines.add(DetailLine.of(Picture.NONE, TreeText.line("need.free")));
            }
        } else if (node.costTrack() == null || node.costTrack().equals(read.def().id())) {
            lines.add(ticked(TreeText.line("need.points", node.cost()), read.left() >= node.cost()));
        } else {
            lines.add(ticked(TreeText.line("need.points.from", node.cost(), lookup.trackName(node.costTrack())),
                    node.status() != Status.NO_POINTS && node.status() != Status.SPEND_CAP));
        }
        lines.addAll(price);
        if (node.atTrainer()) {
            boolean named = false;
            for (String placement : node.trainers()) {
                Message trainer = lookup.trainerName(placement);
                if (trainer != null) {
                    lines.add(DetailLine.of(Picture.NONE,
                            TreeText.line("road.trainer.at", lookup.pickName(node.pickId()), trainer)).wrapped());
                    named = true;
                }
            }
            if (!named) {
                lines.add(DetailLine.of(Picture.NONE, TreeText.line("state.trainer")));
            }
        }
        return lines;
    }

    /** The faces of the choice {@code node} is one of, in its row's order; {@code node} alone for no choice. */
    @Nonnull
    static List<TrackTree.Node> choiceGroup(@Nonnull TrackPageRead.Lookup lookup, @Nullable TrackTree.Row row,
            @Nonnull TrackTree.Node node) {
        if (row != null) {
            for (List<TrackTree.Node> group : groups(row, lookup)) {
                if (group.stream().anyMatch(n -> n.pickId().equals(node.pickId()))) {
                    return group;
                }
            }
        }
        return List.of(node);
    }

    /** The row of the tree {@code node} sits in, or null for none. */
    @Nullable
    static TrackTree.Row rowOf(@Nonnull TrackPageRead read, @Nonnull TrackTree.Node node) {
        TrackTree.View tree = read.tree();
        return rowOf(tree == null ? null : tree.branch(node.branch()), node);
    }

    /** A choice's faces in its row, to read another by: the one read, the one taken tagged. Empty for no choice. */
    @Nonnull
    private static List<DetailLine> faces(@Nonnull TrackPageRead.Lookup lookup, @Nullable TrackTree.Row row,
            @Nonnull TrackTree.Node node) {
        if (row == null) {
            return List.of();
        }
        for (List<TrackTree.Node> group : groups(row, lookup)) {
            if (group.size() < 2 || group.stream().noneMatch(n -> n.pickId().equals(node.pickId()))) {
                continue;
            }
            List<DetailLine> lines = new ArrayList<>();
            for (TrackTree.Node face : group) {
                boolean shown = face.pickId().equals(node.pickId());
                Pill tag = face.taken() > 0 ? Pill.of(TreeText.line("tag.taken"), Tone.DONE)
                        : shown ? Pill.of(TreeText.line("tag.this"), Tone.NEUTRAL) : null;
                lines.add(new DetailLine(picture(lookup, face.pickId()), lookup.pickName(face.pickId()), null, tag,
                        Tick.NONE, shown ? null : face.pickId(), shown));
            }
            return lines;
        }
        return List.of();
    }

    /** A need ticked met or locked, wrapping: a requirement's own words can be a whole sentence. */
    @Nonnull
    private static DetailLine ticked(@Nonnull Message text, boolean met) {
        return new DetailLine(Picture.NONE, text, null, null, met ? Tick.DONE : Tick.LOCKED, null, false).wrapped();
    }

    /**
     * Why a take was or would be refused, in the player's words: a row still locked by its branch's points says how many
     * more, a choice closed off names the face held and its track, a trainer's pick where it is learned, a price the
     * player cannot pay what they still lack of it, and every other answer reads as every page that takes a pick says it
     * ({@link TrackText#refusal(Status, int, Message)}).
     */
    @Nonnull
    static Message reason(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup,
            @Nonnull TrackTree.Node node, @Nullable TrackTree.Row row, @Nonnull Status status) {
        if (node.off()) {
            return TreeText.line("state.off");
        }
        if (node.atTrainer()) {
            return TrackText.refusal(Status.ELSEWHERE);
        }
        if (status == Status.LOCKED && specificLock(node) != null) {
            // What shuts it past its row (a feature this server lacks) first: no branch points open it.
            return lockLine(node);
        }
        if (status == Status.LOCKED && row != null && !row.open() && node.branch() != null) {
            // A branch counting a node nobody here can take opens this row as the points are earned, spent or not.
            TrackTree.View tree = read.tree();
            TrackTree.Branch branch = tree == null ? null : tree.branch(node.branch());
            return TreeText.line(branch != null && branch.opensByEarning(row) ? "refused.row.earned" : "refused.row",
                    lookup.branchName(read.def().asset(), node.branch()), row.missing());
        }
        if (status == Status.LOCKED) {
            for (TrackPageRead.LockLine lock : read.locksOf(node.pickId())) {
                if (!lock.met()) {
                    return lock.line();
                }
            }
        }
        if (status == Status.NODE_TAKEN && !node.heldFaces().isEmpty()) {
            String face = node.heldFaces().get(0);
            TrackPicks.PickDef held = TrackPicks.pick(face);
            if (held != null) {
                return TrackText.nodeTaken(lookup.pickName(face), lookup.trackName(held.trackId()));
            }
        }
        return TrackText.refusal(status, node.opensAt(), TrackText.name(read.def().asset()), node.unpaid());
    }

    /**
     * Why the pick's own Requires shuts it, in the one wording every requirement reads with (zc-core's
     * {@code RefusalLines}: a factor its Factors file names reads as that name, as "Requires a mod on this server"),
     * else the page's own "something else it asks" line.
     */
    @Nonnull
    static Message lockLine(@Nonnull TrackTree.Node node) {
        GateRefusal refusal = specificLock(node);
        return refusal == null ? TreeText.line("need.other") : RefusalLines.line(refusal);
    }

    /**
     * The first unmet part of the pick's own Requires past its row (its branch points are the row's own line) that
     * names what it asks, or null for none.
     */
    @Nullable
    private static GateRefusal specificLock(@Nonnull TrackTree.Node node) {
        for (GateRefusal refusal : PickService.pastItsRow(node.lockedBy())) {
            if (RefusalLines.isSpecific(refusal)) {
                return refusal;
            }
        }
        return null;
    }

    // ==================== the presses ====================

    /**
     * Take {@code pickId} once more on the track's own page, and say how it went: a refusal (the page read it as
     * takeable, so something moved since) as every page that takes a pick says it.
     */
    @Nonnull
    static ToastSpec take(@Nonnull UUID player, @Nonnull String trackId, @Nonnull String pickId) {
        PickService.Result result = PickService.take(player, trackId, pickId, null);
        if (result.done()) {
            return ToastSpec.of(ToastKind.SUCCESS, TreeText.line("toast.taken", TrackText.pickName(pickId)));
        }
        return ToastSpec.of(ToastKind.WARNING, TrackText.refusal(result));
    }

    /**
     * Undo the player's latest pick (the server's own undo, newest first), and say how it went: a batch made in one go
     * (a starter build, remembered takes re-spent) by how many picks came back and on which track, as
     * {@code /zigtrack undo} says it.
     */
    @Nonnull
    static ToastSpec undo(@Nonnull UUID player) {
        PickService.Result result = PickService.undo(player);
        return switch (result.status()) {
            case DONE -> ToastSpec.of(ToastKind.SUCCESS, result.isBatch()
                    ? TreeText.line("toast.undone.batch", result.count(), trackName(result.trackId()))
                    : TreeText.line("toast.undone", undone(result)));
            case NOTHING -> ToastSpec.of(ToastKind.WARNING, TreeText.line("toast.undo.none"));
            case NEEDED -> ToastSpec.of(ToastKind.WARNING, result.isBatch()
                    ? TreeText.line("toast.undo.needed.batch", result.count(), trackName(result.trackId()))
                    : TreeText.line("toast.undo.needed", undone(result)));
            // A kind respec's undo takes back what it gave: a player who spent it hears what they still lack.
            case CANNOT_PAY -> ToastSpec.of(ToastKind.WARNING, TrackText.refusal(result));
            default -> ToastSpec.of(ToastKind.WARNING, TreeText.line("action.failed"));
        };
    }

    /** What an undo was about: a choice's option, else the pick. */
    @Nonnull
    private static Message undone(@Nonnull PickService.Result result) {
        String id = result.slot() != null && !result.options().isEmpty() ? result.options().get(0) : result.pickId();
        return TrackText.pickName(id);
    }

    /** Buy the respec, and say what it did as every page that offers one says it ({@link TrackText#respecLine}). */
    @Nonnull
    static ToastSpec buyRespec(@Nonnull UUID player, @Nonnull String trackId) {
        PickService.Result result = PickService.buyRespec(player, trackId);
        return ToastSpec.of(result.done() ? ToastKind.SUCCESS : ToastKind.WARNING,
                TrackText.respecLine(result, trackName(trackId)));
    }

    /**
     * Put {@code pickId} into the plan (one more rank) or, when it is planned already, take it out; null when it went
     * as asked (the board's copper box says so), else a toast saying why not.
     */
    @Nullable
    static ToastSpec plan(@Nonnull UUID player, @Nonnull String trackId, @Nonnull String pickId, boolean remove) {
        PickService.Result result = remove ? PickService.planRemove(player, trackId, pickId)
                : PickService.planAdd(player, trackId, pickId);
        return switch (result.status()) {
            case DONE, NOTHING -> null;
            case MAXED -> ToastSpec.of(ToastKind.WARNING, TreeText.line("toast.plan.full", TrackText.pickName(pickId)));
            default -> ToastSpec.of(ToastKind.WARNING, TreeText.line("toast.plan.cannot", TrackText.pickName(pickId)));
        };
    }

    /**
     * Spend the plan in its order as far as the points allow, and say how far it went, naming in the same line any
     * talent it passed over because it cannot be taken as planned (switched off, its gate changed), so a press never
     * does nothing unexplained.
     */
    @Nonnull
    static ToastSpec spendPlan(@Nonnull UUID player, @Nonnull String trackId) {
        PickService.PlanSpent spent = PickService.spendPlanPassing(player, trackId);
        return planToast(spent.result().done() ? spent.result().count() : 0, names(spent.passedOver()));
    }

    /** The toast a plan's spend raises (pure): {@code took} talents taken, {@code passed} what it passed over or null. */
    @Nonnull
    static ToastSpec planToast(int took, @Nullable Message passed) {
        if (took > 0) {
            return ToastSpec.of(ToastKind.SUCCESS, passed == null ? TreeText.line("toast.plan.spent", took)
                    : TreeText.line("toast.plan.spent.passed", took, passed));
        }
        return ToastSpec.of(ToastKind.WARNING, passed == null ? TreeText.line("toast.plan.none")
                : TreeText.line("toast.plan.passed", passed));
    }

    /** What the picks {@code pickIds} are called, joined as one list; null for none. */
    @Nullable
    private static Message names(@Nonnull List<String> pickIds) {
        if (pickIds.isEmpty()) {
            return null;
        }
        List<Message> names = new ArrayList<>();
        for (String pickId : pickIds) {
            names.add(TrackText.pickName(pickId));
        }
        return RoadPlan.joined(names);
    }

    /** Take back the picks a Remember prestige put aside, as far as the points allow, and say how many came back. */
    @Nonnull
    static ToastSpec respend(@Nonnull UUID player, @Nonnull String trackId) {
        PickService.Result result = PickService.respendRemembered(player, trackId);
        return result.done()
                ? ToastSpec.of(ToastKind.SUCCESS, TreeText.line("toast.respent", result.count()))
                : ToastSpec.of(ToastKind.WARNING, TreeText.line("toast.respent.none"));
    }

    /** Save the picks in use as the build {@code slot}, and say so. */
    @Nonnull
    static ToastSpec save(@Nonnull UUID player, @Nonnull String trackId, int slot) {
        PickService.Result result = PickService.saveLoadout(player, trackId, slot);
        return result.done()
                ? ToastSpec.of(ToastKind.SUCCESS, TreeText.line("build.toast.saved", slot, result.count()))
                : ToastSpec.of(ToastKind.WARNING, TrackText.refusal(result));
    }

    /**
     * Put the build {@code slot} in use ({@code force}: even though picks no build holds would be lost, which the page
     * has warned of), and say so; null when it would lose picks unsaved and {@code force} is false (the page asks).
     */
    @Nullable
    static ToastSpec swap(@Nonnull UUID player, @Nonnull String trackId, int slot, boolean force) {
        PickService.Result result = PickService.swapLoadout(player, trackId, slot, force);
        return switch (result.status()) {
            case DONE -> ToastSpec.of(ToastKind.SUCCESS, TreeText.line("build.toast.swapped", slot, result.count()));
            case NOTHING -> ToastSpec.of(ToastKind.WARNING, TreeText.line("build.toast.in_use"));
            case UNSAVED -> null;
            default -> ToastSpec.of(ToastKind.WARNING, TrackText.refusal(result));
        };
    }

    /** What the track {@code trackId} is called, else its id as written. */
    @Nonnull
    static Message trackName(@Nullable String trackId) {
        return TrackPageRead.LIVE.trackName(trackId);
    }

    /** Does the track (or its category) write a {@code Respec} group, so a player buys one here? */
    static boolean offersRespec(@Nonnull TrackDef def) {
        if (def.asset().respec() != null) {
            return true;
        }
        TrackCategoryAsset category = TrackCategoryConfig.getInstance().category(def.asset().category());
        return category != null && category.respec() != null;
    }
}
