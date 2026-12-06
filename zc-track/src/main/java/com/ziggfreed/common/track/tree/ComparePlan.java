package com.ziggfreed.common.track.tree;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.commerce.page.CommerceChips;
import com.ziggfreed.common.track.PickState;
import com.ziggfreed.common.track.TrackDef;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.track.TrackReading;
import com.ziggfreed.common.track.TrackService;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.pick.PickService;
import com.ziggfreed.common.track.pick.TrackPickAsset;
import com.ziggfreed.common.track.pick.TrackTree;
import com.ziggfreed.common.ui.kit.BoardColumn;
import com.ziggfreed.common.ui.kit.BoardNode;
import com.ziggfreed.common.ui.kit.BoardRow;
import com.ziggfreed.common.ui.kit.DetailLine;
import com.ziggfreed.common.ui.kit.NodeState;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.kit.Pill;
import com.ziggfreed.common.ui.kit.Stat;
import com.ziggfreed.common.ui.kit.Tick;
import com.ziggfreed.common.ui.kit.Tone;
import com.ziggfreed.common.ui.kit.TreeBoard;
import com.ziggfreed.common.ui.kit.TreeBoardPainter;

/**
 * What Compare shows (mock 6; pure, over a {@link TrackPageRead} and the two builds' takes): the build in use beside a
 * saved build, each on the kit's small board (what it took lit, the rest dim, every talent where the two differ edged
 * in gold), what changes between them (each stat their grants sum differently, the one in use's figure and the other's
 * in its pill, Done where it gives more, Danger where less; the stats both give alike in one line), the talents only
 * each holds, and the warning when using the other would lose picks in use (changed since saved, or saved nowhere).
 * Its buttons: Use build N (with its price), Save to the build in use first (only when it changed since saved), and
 * Save the one in use as build N (armed twice: it replaces what build N holds).
 */
final class ComparePlan {

    /** The small board this page draws, nodes at 26. */
    static final TreeBoardPainter.Size SIZE = TreeBoardPainter.Size.SMALL;

    private ComparePlan() {
    }

    /**
     * The two builds as a player holds them: the takes in use (the picks a swap saves, every take of a pick bought
     * outright, by id), the build in use's number (0 for none, or one no longer open), whether the picks in use moved
     * since it was saved, the compared build's number and its saved takes, and what using it costs (null for free).
     */
    record Builds(@Nonnull Map<String, Integer> inUse, int active, boolean changed, int slot,
            @Nonnull Map<String, Integer> saved, @Nullable Message price) {

        Builds {
            inUse = Map.copyOf(inUse);
            saved = Map.copyOf(saved);
        }

        /** Would using the compared build lose picks no build holds (no build in use, picks taken)? */
        boolean unsaved() {
            return active <= 0 && !inUse.isEmpty();
        }

        /** {@code player}'s two builds on {@code trackId} now, or null when the climb or the build cannot be read. */
        @Nullable
        static Builds read(@Nonnull UUID player, @Nonnull String trackId, int slot) {
            TrackDef def = TrackService.def(trackId);
            TrackReading reading = def == null ? null : TrackService.read(TrackKey.player(player, def.id()));
            if (reading == null || slot <= 0) {
                return null;
            }
            PickState picks = reading.record().picks();
            PickState.Loadout inUse = picks.snapshot(PickService.keptInUse(def));
            int active = picks.activeLoadout();
            boolean open = false;
            for (PickService.LoadoutView build : PickService.loadouts(player, def.id()).slots()) {
                open |= build.slot() == active && active > 0;
            }
            int linked = open ? active : 0;
            List<DetailLine> price = CommerceChips.priceLines(PickService.swapPrice(player, def.id(), slot));
            return new Builds(counts(inUse.takes()), linked, linked > 0 && !inUse.equals(picks.loadout(linked)),
                    slot, counts(picks.loadout(slot).takes()), price.isEmpty() ? null : price.get(0).text());
        }
    }

    /** The screen: both boards with their heads, what changes, the warning, and the buttons' words. */
    record Screen(@Nonnull Message leftHead, @Nonnull Message leftState, @Nonnull TreeBoard left,
            @Nonnull Message rightHead, @Nonnull Message rightState, @Nonnull TreeBoard right,
            @Nonnull List<DetailLine> changes, @Nullable Message same, @Nullable Message onlyRight,
            @Nullable Message onlyLeft, @Nullable Message warning, @Nonnull Message use, @Nullable Message price,
            @Nullable Message saveFirst, @Nonnull Message saveHere) {

        Screen {
            changes = List.copyOf(changes);
        }
    }

    /** Compare for {@code builds} on {@code read}'s tree, or null for a track with no tree. */
    @Nullable
    static Screen of(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup, @Nonnull Builds builds) {
        if (read.tree() == null) {
            return null;
        }
        int slot = builds.slot();
        Message leftState = builds.active() <= 0 ? TreeText.line("compare.left.unsaved")
                : builds.changed() ? TreeText.line("compare.left.changed", builds.active())
                : TreeText.line("compare.left.saved", builds.active());
        TreeBoard left = board(read, lookup, builds.inUse(), builds.saved());
        TreeBoard right = board(read, lookup, builds.saved(), builds.inUse());

        Map<String, Double> mine = TreeGrants.sums(builds.inUse(), lookup::grants);
        Map<String, Double> theirs = TreeGrants.sums(builds.saved(), lookup::grants);
        Set<String> stats = new LinkedHashSet<>(mine.keySet());
        stats.addAll(theirs.keySet());
        List<DetailLine> changes = new ArrayList<>();
        for (String stat : stats) {
            double a = mine.getOrDefault(stat, 0.0);
            double b = theirs.getOrDefault(stat, 0.0);
            if (Math.abs(a - b) < 1e-9) {
                continue;
            }
            Pill other = Pill.of(TreeGrants.sumFigure(stat, b), b > a ? Tone.DONE : Tone.DANGER);
            changes.add(new DetailLine(Picture.NONE, TreeGrants.sumName(stat), TreeGrants.sumFigure(stat, a), other,
                    Tick.NONE, null, false));
        }
        // What every point spent gives (the track's own Points.Grants): alike when both builds spend alike.
        int spentMine = spentOf(read, builds.inUse());
        Stat figure = spentMine == spentOf(read, builds.saved())
                ? lookup.pointsFigure(read.def().asset(), spentMine) : null;
        Message same = figure != null
                ? TreeText.line("compare.same", TreeText.line("compare.figure", figure.value(), figure.label()))
                : changes.isEmpty() && !stats.isEmpty() ? TreeText.line("compare.none") : null;
        Message onlyRight = names(lookup, only(builds.saved(), builds.inUse()));
        Message onlyLeft = names(lookup, only(builds.inUse(), builds.saved()));
        Message warning = builds.unsaved() ? TreeText.line("compare.warn.unsaved", slot)
                : builds.changed() ? TreeText.line("compare.warn.changed", builds.active(), slot) : null;
        Message saveFirst = builds.changed() && builds.active() != slot
                ? TreeText.line("compare.save_first", builds.active()) : null;
        return new Screen(TreeText.line("compare.left"), leftState, left, TreeText.line("compare.col.right", slot),
                TreeText.line("compare.right.meta"), right, changes, same, onlyRight, onlyLeft, warning,
                TreeText.line("compare.use", slot), builds.price(), saveFirst, TreeText.line("compare.save_here", slot));
    }

    /**
     * One build on the small board: the tree's own shape, each talent read at the ranks {@code takes} holds (lit when
     * held, dim when not), edged in gold where {@code other} holds it a different number of times, and each branch's
     * points as this build spent them. A fifth branch on goes unshown: Compare reads the first four.
     */
    @Nonnull
    static TreeBoard board(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup,
            @Nonnull Map<String, Integer> takes, @Nonnull Map<String, Integer> other) {
        TrackTree.View tree = read.tree();
        TrackAsset track = read.def().asset();
        List<BoardNode> basics = new ArrayList<>();
        List<BoardColumn> columns = new ArrayList<>();
        int branches = 0;
        for (TrackTree.Branch branch : tree.branches()) {
            if (!branch.isRoot()) {
                branches++;
            }
        }
        int perRow = TreeBoardPainter.nodesPerRow(SIZE, Math.min(TreeBoardPainter.MAX_COLUMNS, branches));
        for (TrackTree.Branch branch : tree.branches()) {
            if (branch.isRoot()) {
                for (TrackTree.Row row : branch.rows()) {
                    for (List<TrackTree.Node> group : TreePagePlan.groups(row, lookup)) {
                        basics.add(node(lookup, group, takes, other));
                    }
                }
                continue;
            }
            if (columns.size() >= TreeBoardPainter.MAX_COLUMNS) {
                continue;
            }
            List<BoardRow> rows = new ArrayList<>();
            int spent = 0;
            for (TrackTree.Row row : branch.rows()) {
                List<BoardNode> nodes = new ArrayList<>();
                for (List<TrackTree.Node> group : TreePagePlan.groups(row, lookup)) {
                    nodes.add(node(lookup, group, takes, other));
                    for (TrackTree.Node face : group) {
                        spent += takes.getOrDefault(face.pickId(), 0) * Math.max(0, face.cost());
                    }
                }
                for (int at = 0; at < nodes.size() || at == 0; at += perRow) {
                    rows.add(new BoardRow(row.gate(), BoardRow.State.OPEN, nodes.subList(Math.min(at, nodes.size()),
                            Math.min(at + perRow, nodes.size()))));
                    if (nodes.isEmpty()) {
                        break;
                    }
                }
            }
            columns.add(new BoardColumn(branch.id(), lookup.branchName(track, branch.id()),
                    TrackTree.branchAccent(track, branch.id()), TreeText.line("column.points", spent), null, rows));
        }
        return new TreeBoard(null, basics, null, columns);
    }

    /** One choice (or one talent) at a build's ranks: the face it holds, else the first. */
    @Nonnull
    private static BoardNode node(@Nonnull TrackPageRead.Lookup lookup, @Nonnull List<TrackTree.Node> group,
            @Nonnull Map<String, Integer> takes, @Nonnull Map<String, Integer> other) {
        TrackTree.Node shown = group.get(0);
        boolean differs = false;
        for (TrackTree.Node face : group) {
            int here = takes.getOrDefault(face.pickId(), 0);
            if (here > 0 && takes.getOrDefault(shown.pickId(), 0) == 0) {
                shown = face;
            }
            differs |= here != other.getOrDefault(face.pickId(), 0);
        }
        TrackPickAsset asset = lookup.asset(shown.pickId());
        int taken = takes.getOrDefault(shown.pickId(), 0);
        int ranks = shown.ranks() == Integer.MAX_VALUE ? BoardNode.UNLIMITED : Math.max(1, shown.ranks());
        NodeState state = shown.off() ? NodeState.OFF : NodeState.NO_POINTS;
        return BoardNode.of(shown.pickId(), TreePagePlan.picture(lookup, shown.pickId()),
                asset == null ? null : asset.frame(), taken, ranks, state, lookup.pickName(shown.pickId()))
                .withSelected(differs);
    }

    /** The points a build's takes spend on the tree: each talent's cost for each rank taken. */
    static int spentOf(@Nonnull TrackPageRead read, @Nonnull Map<String, Integer> takes) {
        int spent = 0;
        if (read.tree() == null) {
            return 0;
        }
        for (TrackTree.Branch branch : read.tree().branches()) {
            for (TrackTree.Row row : branch.rows()) {
                for (TrackTree.Node node : row.nodes()) {
                    spent += takes.getOrDefault(node.pickId(), 0) * Math.max(0, node.cost());
                }
            }
        }
        return spent;
    }

    /** The picks {@code a} holds more of than {@code b}, by id, in id order. */
    @Nonnull
    static List<String> only(@Nonnull Map<String, Integer> a, @Nonnull Map<String, Integer> b) {
        List<String> out = new ArrayList<>();
        new TreeMap<>(a).forEach((pick, count) -> {
            if (count != null && count > b.getOrDefault(pick, 0)) {
                out.add(pick);
            }
        });
        return out;
    }

    /** The picks' names joined, or null for none. */
    @Nullable
    private static Message names(@Nonnull TrackPageRead.Lookup lookup, @Nonnull List<String> picks) {
        List<Message> names = new ArrayList<>(picks.size());
        for (String pick : picks) {
            names.add(lookup.pickName(pick));
        }
        return TreeGrants.joined(names);
    }

    /** Each pick's takes, counted off a build's takes in order (a pick once per rank). */
    @Nonnull
    static Map<String, Integer> counts(@Nonnull List<String> takes) {
        Map<String, Integer> out = new HashMap<>();
        for (String take : takes) {
            out.merge(TrackKey.normalize(take), 1, Integer::sum);
        }
        return out;
    }
}
