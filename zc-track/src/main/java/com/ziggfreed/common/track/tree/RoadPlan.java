package com.ziggfreed.common.track.tree;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.loot.reward.RewardChip;
import com.ziggfreed.common.track.TrackDef;
import com.ziggfreed.common.track.TrackText;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.curve.CurveTable;
import com.ziggfreed.common.track.pick.TrackPickAsset;
import com.ziggfreed.common.track.pick.TrackTree;
import com.ziggfreed.common.ui.kit.ActionLook;
import com.ziggfreed.common.ui.kit.ActionSlot;
import com.ziggfreed.common.ui.kit.Banner;
import com.ziggfreed.common.ui.kit.BoardNode;
import com.ziggfreed.common.ui.kit.DetailAction;
import com.ziggfreed.common.ui.kit.DetailLine;
import com.ziggfreed.common.ui.kit.KitText;
import com.ziggfreed.common.ui.kit.PaySlot;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.kit.Progress;
import com.ziggfreed.common.ui.kit.RoadEntry;
import com.ziggfreed.common.ui.kit.RoadModel;
import com.ziggfreed.common.ui.kit.Stat;
import com.ziggfreed.common.ui.kit.StripCell;
import com.ziggfreed.common.ui.kit.Tone;

/**
 * What a track's page shows above and beside its views, and its Road (pure, over a {@link TrackPageRead}): the banner
 * (the track, its level and what the next one costs, its bar, the points to spend, spent, and what every point spent
 * gives), the road (the next two levels faint under "Coming up", the level the player stands on, then every level
 * newest first: the point it paid and where that point went, a point still waiting with Spend, an unlock's reward with
 * what it pays and Collect while it waits, the talents a level opened, a trainer's pick it made ready; the decades before
 * the current and the last one folded into a strip row each), and the build beside it (each branch's points and bar in
 * its colour, its big talents, its next row; the picks outside the branches; what lies further up the road; Spend).
 *
 * <p>A track that pays no points and reads its levels as named tiers (a rank road) lists its tiers, top first, with no
 * level number; one that pays no points and names no tier lists only the levels where something happens. Every press it
 * draws carries the row's id ({@link #ROW_POINT}, {@link #ROW_UNLOCK}), answered from the read the last paint drew.
 */
final class RoadPlan {

    /** The levels ahead the road shows faint under its head. */
    static final int AHEAD_SHOWN = 2;

    /** How many decades before the one the player stands in stay unfolded. */
    static final int UNFOLDED_BACK = 1;

    /** The most lines "Further up the road" lists. */
    static final int FURTHER_LINES = 6;

    /**
     * The width a branch's bar is drawn across: the build column (430) less its scrolling body's right gutter (8), so a
     * full bar stops short of the scrollbar.
     */
    static final int BUILD_WIDTH = 422;

    /** A point row's id prefix (its level follows): its Spend opens the tree with a point to place. */
    static final String ROW_POINT = "point:";

    /** An unlock row's id prefix (its Claim's id follows): its Collect takes the Claim. */
    static final String ROW_UNLOCK = "unlock:";

    /** The frames a talent counts as one of a branch's big talents by (its weight). */
    private static final Set<String> BIG_FRAMES = Set.of("epic", "legendary");

    private RoadPlan() {
    }

    // ==================== the banner ====================

    /**
     * The banner: the track's picture on the game's plain item slot, its name, the climb's prestige badge, its level and
     * what the next costs (or that it is the top), its bar toward the next, and the figures (the points to spend in
     * gold while any wait, the points spent, what they give).
     */
    @Nonnull
    static Banner banner(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup, @Nullable Message back) {
        TrackDef def = read.def();
        TrackAsset track = def.asset();
        CurveTable table = def.table();
        int level = read.level();
        boolean top = level >= def.capLevel();
        Message levelLine = TreeText.line("header.level", level);
        Message line;
        Progress progress = null;
        if (top) {
            line = TreeText.line("header.list", levelLine, TreeText.line("header.top"));
        } else {
            long floor = table.floorOf(level);
            long next = table.floorOf(level + 1);
            line = TreeText.line("header.list", levelLine,
                    TreeText.line("header.xp", Math.max(0L, next - read.value()), level + 1));
            if (next > floor) {
                progress = new Progress(Math.max(0L, read.value() - floor), next - floor);
            }
        }
        List<Stat> figures = new ArrayList<>();
        if (track.pointsPerLevel() > 0 || read.tree() != null) {
            figures.add(new Stat(Msg.num(read.left()), TreeText.line("header.left"),
                    read.left() > 0 ? Tone.COLLECT : Tone.NEUTRAL));
            figures.add(new Stat(Msg.num(read.spent()), TreeText.line("header.spent"), Tone.NEUTRAL));
            Stat gives = lookup.pointsFigure(track, read.spent());
            if (gives != null) {
                figures.add(gives);
            }
        }
        return new Banner(back, Picture.item(track.icon()), BoardNode.DEFAULT_FRAME, TrackText.name(track),
                lookup.badge(read.prestige()), line, progress, figures, lookup.plate(track));
    }

    // ==================== the points along the road ====================

    /**
     * One point a level paid: the pick it was spent on and that pick's rank after it (null and 0 for a point spent on
     * no pick this page can name), or waiting to be spent, or not earned yet.
     */
    record Point(@Nullable String pickId, int rank, boolean waiting, boolean ahead) {

        boolean spent() {
            return !waiting && !ahead;
        }
    }

    /**
     * The points each level paid, by level (pure): {@code Points.PerLevel} a level from 2 to {@code Points.To} (or the
     * cap), the takes laid onto them in the order they were made (a pick costing three points spans three), the rest of
     * the points spent laid on unnamed, then the points still to spend waiting, and every level past the pick level
     * ahead. Empty for a track that pays no points.
     */
    @Nonnull
    static Map<Integer, List<Point>> points(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup) {
        TrackAsset track = read.def().asset();
        int per = track.pointsPerLevel();
        Map<Integer, List<Point>> out = new TreeMap<>();
        if (per <= 0) {
            return out;
        }
        List<Point> laid = new ArrayList<>();
        Map<String, Integer> ranks = new HashMap<>();
        for (String take : read.takes()) {
            TrackPickAsset asset = lookup.asset(take);
            int cost = asset == null ? 0 : asset.costPoints();
            if (cost <= 0) {
                continue;
            }
            int rank = ranks.merge(take, 1, Integer::sum);
            for (int k = 0; k < cost; k++) {
                laid.add(new Point(take, rank, false, false));
            }
        }
        int spent = Math.max(0, read.spent());
        while (laid.size() < spent) {
            laid.add(new Point(null, 0, false, false));
        }
        int last = lastPointLevel(read);
        for (int level = 2; level <= last; level++) {
            List<Point> points = new ArrayList<>(per);
            for (int p = 0; p < per; p++) {
                int index = (level - 2) * per + p;
                if (level > read.pickLevel()) {
                    points.add(new Point(null, 0, false, true));
                } else if (index < spent && index < laid.size()) {
                    points.add(laid.get(index));
                } else {
                    points.add(new Point(null, 0, true, false));
                }
            }
            out.put(level, points);
        }
        return out;
    }

    /** The last level that pays a point and the road can show: {@code Points.To}, held to the cap and to what lies ahead. */
    static int lastPointLevel(@Nonnull TrackPageRead read) {
        TrackAsset track = read.def().asset();
        int last = Math.min(track.pointsTo(), read.def().capLevel());
        if (last == Integer.MAX_VALUE) {
            last = Math.max(read.pickLevel(), read.level()) + AHEAD_SHOWN;
        }
        return last;
    }

    // ==================== the road ====================

    /** The road, top entry first, with the decades in {@code unfolded} shown whole. */
    @Nonnull
    static RoadModel road(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup,
            @Nonnull Set<Integer> unfolded) {
        TrackAsset track = read.def().asset();
        if (track.pointsPerLevel() <= 0 && !read.def().table().tiers().isEmpty()) {
            return rankRoad(read, lookup);
        }
        Map<Integer, List<Point>> points = points(read, lookup);
        Events events = Events.of(read, lookup);
        int reach = reach(read);
        int top = Math.min(read.def().capLevel(), reach + AHEAD_SHOWN);
        int floor = Math.max(0, decade(reach) - UNFOLDED_BACK);
        List<RoadEntry> entries = new ArrayList<>();
        if (top > reach) {
            entries.add(new RoadEntry.Head(KitText.comingUp()));
        }
        int foldedAt = -1;
        for (int level = top; level >= 1; level--) {
            int d = decade(level);
            if (d < floor) {
                if (d != foldedAt) {
                    foldedAt = d;
                    entries.add(decadeRow(read, lookup, points, events, d));
                }
                if (!unfolded.contains(d)) {
                    continue;
                }
            }
            entries.addAll(rows(read, lookup, points.get(level), events, level));
        }
        return new RoadModel(entries);
    }

    /** The decade {@code level} sits in: 0 for levels 1 to 10, 1 for 11 to 20, and so on. */
    static int decade(int level) {
        return Math.max(0, (level - 1) / 10);
    }

    /**
     * The last level the road shows as reached: the climb's level, or past it the level picks open up to (a climb
     * started again under a prestige that keeps every pick, whose points are all still earned).
     */
    static int reach(@Nonnull TrackPageRead read) {
        return Math.max(read.level(), read.pickLevel());
    }

    /** One level's rows: its point, its unlocks' rewards, the talents it opens, the trainer picks it makes ready. */
    @Nonnull
    private static List<RoadEntry> rows(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup,
            @Nullable List<Point> points, @Nonnull Events events, int level) {
        List<RoadEntry> out = new ArrayList<>();
        int here = read.level();
        boolean ahead = level > reach(read);
        if (points != null && !points.isEmpty()) {
            out.add(pointRow(read, lookup, points, level));
        } else if (level == here) {
            out.add(new RoadEntry.Level(ROW_POINT + level, RoadEntry.Marker.HERE, null, Msg.num(level), null,
                    TreeText.line("header.level", level), null, List.of(), null, true, false));
        }
        for (TrackPageRead.UnlockStep step : events.unlocks(level)) {
            out.add(unlockRow(step));
        }
        List<Message> opens = events.opens(level);
        if (!opens.isEmpty()) {
            out.add(new RoadEntry.Level("opens:" + level, ahead ? RoadEntry.Marker.OPENS_AHEAD : RoadEntry.Marker.OPENS,
                    null, Msg.num(level), null, TreeText.line("road.opens", joined(opens)), null, List.of(), null,
                    false, ahead));
        }
        for (TrackPageRead.TrainerStep step : events.trainers(level)) {
            out.add(trainerRow(read, lookup, step, level));
        }
        return out;
    }

    /** A level's point row: where its point went, or that it waits (Spend), or that it is still ahead. */
    @Nonnull
    private static RoadEntry.Level pointRow(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup,
            @Nonnull List<Point> points, int level) {
        int here = read.level();
        boolean isHere = level == here;
        Point last = points.get(points.size() - 1);
        boolean waiting = false;
        for (Point point : points) {
            waiting |= point.waiting();
        }
        String id = ROW_POINT + level;
        if (last.ahead()) {
            Message meta = level == here + 1 ? toGo(read) : null;
            return new RoadEntry.Level(id, RoadEntry.Marker.AHEAD, null, Msg.num(level), null,
                    TreeText.line("road.point.ahead"), meta, List.of(), null, isHere, !isHere);
        }
        if (waiting) {
            DetailAction spend = read.tree() == null ? null : new DetailAction(ActionSlot.PRIMARY,
                    TreeText.line("road.spend"), ActionLook.COLLECT, "spend", null, true, null);
            return new RoadEntry.Level(id, isHere ? RoadEntry.Marker.HERE : RoadEntry.Marker.WAITING, null,
                    Msg.num(level), null, TreeText.line("road.point.waiting"), null, List.of(), spend, isHere, false);
        }
        if (last.pickId() == null) {
            return new RoadEntry.Level(id, isHere ? RoadEntry.Marker.HERE : RoadEntry.Marker.TAKEN, null,
                    Msg.num(level), null, TreeText.line("road.point.used"), null, List.of(), null, isHere, false);
        }
        TrackPickAsset asset = lookup.asset(last.pickId());
        String branch = asset == null ? null : asset.branch();
        String accent = branch == null ? null : TrackTree.branchAccent(read.def().asset(), branch);
        return new RoadEntry.Level(id, isHere ? RoadEntry.Marker.HERE : RoadEntry.Marker.TAKEN, accent,
                Msg.num(level), null, TreeText.line("road.point.spent", lookup.pickName(last.pickId())),
                takeMeta(read, lookup, asset, branch, last.rank()), List.of(), null, isHere, false);
    }

    /** Where a take sits and its rank: "Gale, rank 3 of 3", "Basics, rank 1 of 2"; the branch alone with no limit. */
    @Nonnull
    private static Message takeMeta(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup,
            @Nullable TrackPickAsset asset, @Nullable String branch, int rank) {
        int ranks = asset == null ? 1 : asset.repeatMax();
        Message where = branch == null ? KitText.basics() : lookup.branchName(read.def().asset(), branch);
        if (ranks == Integer.MAX_VALUE) {
            return where;
        }
        return branch == null ? TreeText.line("road.point.root", rank, ranks)
                : TreeText.line("road.point.meta", where, rank, ranks);
    }

    /** The XP to the next level, on the next level's row. */
    @Nullable
    private static Message toGo(@Nonnull TrackPageRead read) {
        TrackDef def = read.def();
        if (read.level() >= def.capLevel()) {
            return null;
        }
        return TreeText.line("road.to_go", Math.max(0L, def.table().floorOf(read.level() + 1) - read.value()));
    }

    /** An unlock level's row: what it pays as pictures, and Collect while its Claim waits. */
    @Nonnull
    static RoadEntry.Level unlockRow(@Nonnull TrackPageRead.UnlockStep step) {
        List<PaySlot> pays = new ArrayList<>();
        for (RewardChip chip : step.chips()) {
            if (chip.hasIcon() && pays.size() < 4) {
                pays.add(PaySlot.of(Picture.item(chip.iconItemId())));
            }
        }
        Message title = step.title();
        Message what = chipLine(step.chips());
        String id = ROW_UNLOCK + step.claimId();
        return switch (step.state()) {
            case WAITING -> new RoadEntry.Level(id, RoadEntry.Marker.CACHE, null, null, null, title, what, pays,
                    new DetailAction(ActionSlot.PRIMARY, TreeText.line("road.collect"), ActionLook.COLLECT, "collect",
                            null, true, null), false, false);
            case COLLECTED -> new RoadEntry.Level(id, RoadEntry.Marker.CACHE, null, null, null, title,
                    TreeText.line("road.collected"), pays, null, false, false);
            case AHEAD -> new RoadEntry.Level(id, RoadEntry.Marker.CACHE_AHEAD, null, null, null, title, what, pays,
                    null, false, true);
        };
    }

    /** What a reward pays, its chips' words joined; null for none. */
    @Nullable
    private static Message chipLine(@Nonnull List<RewardChip> chips) {
        List<Message> words = new ArrayList<>();
        for (RewardChip chip : chips) {
            words.add(chip.label());
        }
        return joined(words);
    }

    /** A trainer's pick on its level's row: ready to learn and from whom, learned, or still ahead. */
    @Nonnull
    private static RoadEntry.Level trainerRow(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup,
            @Nonnull TrackPageRead.TrainerStep step, int level) {
        Message name = lookup.pickName(step.pickId());
        String id = "trainer:" + step.pickId();
        if (step.learned()) {
            return new RoadEntry.Level(id, RoadEntry.Marker.TAKEN, null, Msg.num(level), null,
                    TreeText.line("road.trainer.learned", name), null, List.of(), null, false, false);
        }
        Message where = trainerLine(lookup, step);
        if (level > read.pickLevel()) {
            return new RoadEntry.Level(id, RoadEntry.Marker.OPENS_AHEAD, null, Msg.num(level), null,
                    TreeText.line("road.trainer.later", name), where, List.of(), null, false, true);
        }
        return new RoadEntry.Level(id, RoadEntry.Marker.OPENS, null, Msg.num(level), null,
                TreeText.line("road.trainer", name), where, List.of(), null, false, false);
    }

    /** "Learn Rallying Cry from Bram", naming the first trainer that reads a name; null when none does. */
    @Nullable
    static Message trainerLine(@Nonnull TrackPageRead.Lookup lookup, @Nonnull TrackPageRead.TrainerStep step) {
        for (String placement : step.placements()) {
            Message trainer = lookup.trainerName(placement);
            if (trainer != null) {
                return TreeText.line("road.trainer.at", lookup.pickName(step.pickId()), trainer);
            }
        }
        return null;
    }

    /** A folded decade: its ten levels as one strip, and how its points went and what it paid. */
    @Nonnull
    private static RoadEntry.Decade decadeRow(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup,
            @Nonnull Map<Integer, List<Point>> points, @Nonnull Events events, int decade) {
        int from = decade * 10 + 1;
        int to = decade * 10 + 10;
        List<StripCell> cells = new ArrayList<>();
        Map<String, Integer> byBranch = new LinkedHashMap<>();
        int total = 0;
        Message collected = null;
        for (int level = from; level <= to; level++) {
            List<Point> paid = points.get(level);
            cells.add(cell(read, lookup, paid, events, level));
            if (paid != null) {
                for (Point point : paid) {
                    if (point.spent()) {
                        total++;
                        TrackPickAsset asset = point.pickId() == null ? null : lookup.asset(point.pickId());
                        byBranch.merge(asset == null || asset.branch() == null ? "" : asset.branch(), 1,
                                Integer::sum);
                    }
                }
            }
            for (TrackPageRead.UnlockStep step : events.unlocks(level)) {
                if (collected == null && step.state() == TrackPageRead.UnlockState.COLLECTED) {
                    collected = TreeText.line("road.decade.collected", step.title());
                }
            }
        }
        Message meta = null;
        if (total > 0) {
            List<Message> split = new ArrayList<>();
            for (Map.Entry<String, Integer> branch : byBranch.entrySet()) {
                split.add(TreeText.line("road.split", branch.getValue(), branch.getKey().isEmpty() ? KitText.basics()
                        : lookup.branchName(read.def().asset(), branch.getKey())));
            }
            meta = TreeText.line("road.decade.points", total, joined(split));
        }
        if (collected != null) {
            meta = meta == null ? collected : TreeText.line("header.list", meta, collected);
        }
        return new RoadEntry.Decade(Integer.toString(decade), KitText.decade(from, to), cells, meta);
    }

    /** One level's cell on a decade's strip, the first that applies: a reward waiting, a point waiting, here, a point spent, a reward collected, something opened, else ahead. */
    @Nonnull
    private static StripCell cell(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup,
            @Nullable List<Point> paid, @Nonnull Events events, int level) {
        boolean waiting = false;
        Point spent = null;
        if (paid != null) {
            for (Point point : paid) {
                waiting |= point.waiting();
                if (point.spent()) {
                    spent = point;
                }
            }
        }
        boolean cacheWaits = false;
        boolean collected = false;
        for (TrackPageRead.UnlockStep step : events.unlocks(level)) {
            cacheWaits |= step.state() == TrackPageRead.UnlockState.WAITING;
            collected |= step.state() == TrackPageRead.UnlockState.COLLECTED;
        }
        boolean here = level == read.level();
        if (cacheWaits) {
            return StripCell.of(StripCell.Kind.CACHE_WAITS);
        }
        if (waiting) {
            return StripCell.of(here ? StripCell.Kind.HERE_WAITING : StripCell.Kind.WAITING);
        }
        String accent = spent == null ? null : accentOf(read, lookup, spent.pickId());
        if (here) {
            return new StripCell(StripCell.Kind.HERE, accent, null, null, null, false);
        }
        if (spent != null) {
            return StripCell.spent(accent);
        }
        if (collected) {
            return StripCell.of(StripCell.Kind.COLLECTED);
        }
        if (!events.opens(level).isEmpty() || !events.trainers(level).isEmpty()) {
            return StripCell.of(level <= read.pickLevel() ? StripCell.Kind.OPENED : StripCell.Kind.ROW_OPENS);
        }
        return StripCell.of(StripCell.Kind.AHEAD);
    }

    /** The colour of the branch a pick sits in, or null (the lit gold) for one in none. */
    @Nullable
    private static String accentOf(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup,
            @Nullable String pickId) {
        TrackPickAsset asset = pickId == null ? null : lookup.asset(pickId);
        return asset == null || asset.branch() == null ? null
                : TrackTree.branchAccent(read.def().asset(), asset.branch());
    }

    /** A rank road: each tier, top first, with no level number; the one the player stands in marked. */
    @Nonnull
    private static RoadModel rankRoad(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup) {
        List<CurveTable.Tier> tiers = read.def().table().tiers();
        Events events = Events.of(read, lookup);
        CurveTable.Tier current = read.def().table().tierOf(read.best());
        List<RoadEntry> entries = new ArrayList<>();
        for (int i = tiers.size() - 1; i >= 0; i--) {
            CurveTable.Tier tier = tiers.get(i);
            int nextFrom = i + 1 < tiers.size() ? tiers.get(i + 1).from() : Integer.MAX_VALUE;
            for (Integer level : events.unlockLevelsDescending()) {
                if (level >= tier.from() && level < nextFrom) {
                    for (TrackPageRead.UnlockStep step : events.unlocks(level)) {
                        entries.add(unlockRow(step));
                    }
                }
            }
            boolean reached = read.best() >= tier.from();
            boolean here = current != null && current.id().equals(tier.id());
            boolean next = !reached && (i == 0 || read.best() >= tiers.get(i - 1).from());
            RoadEntry.Marker marker = here ? RoadEntry.Marker.HERE : reached ? RoadEntry.Marker.TAKEN
                    : RoadEntry.Marker.AHEAD;
            entries.add(new RoadEntry.Level("tier:" + tier.id(), marker, null, null, null, TrackText.tierName(tier),
                    next ? TreeText.line("road.to_go", Math.max(0L, read.def().table().floorOf(tier.from())
                            - read.value())) : null, List.of(), null, here, !reached));
        }
        return new RoadModel(entries);
    }

    // ==================== the build beside it ====================

    /** One branch in the build: its name in its colour, its points of all its own, its bar, its big talents, its next row. */
    record BranchLine(@Nonnull String id, @Nonnull Message name, @Nonnull String accent, @Nonnull Message points,
            @Nonnull Progress bar, @Nullable Message big, @Nullable Message next) {
    }

    /**
     * The build beside the road: each branch, the picks outside them (null for none), what lies further up the road,
     * and the points to spend (0 shows no Spend).
     */
    record Build(@Nonnull List<BranchLine> branches, @Nullable Message basics, @Nonnull List<DetailLine> further,
            int spend) {

        Build {
            branches = List.copyOf(branches);
            further = List.copyOf(further);
        }
    }

    /** The build beside the road. */
    @Nonnull
    static Build build(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup) {
        List<BranchLine> branches = new ArrayList<>();
        Message basics = null;
        TrackTree.View tree = read.tree();
        if (tree != null) {
            TrackAsset track = read.def().asset();
            for (TrackTree.Branch branch : tree.branches()) {
                if (branch.isRoot()) {
                    basics = TreeText.line("column.points", spentIn(branch, lookup));
                    continue;
                }
                int total = pointsIn(branch, lookup);
                branches.add(new BranchLine(branch.id(), lookup.branchName(track, branch.id()),
                        TrackTree.branchAccent(track, branch.id()),
                        TreeText.line("build.branch", branch.spent(), total), new Progress(branch.spent(),
                                Math.max(1, total)), big(branch, lookup), nextRow(branch)));
            }
        }
        return new Build(branches, basics, further(read, lookup), tree == null ? 0 : read.left());
    }

    /** The points a branch's whole tree costs: each talent's ranks at its cost, a choice counted once. */
    static int pointsIn(@Nonnull TrackTree.Branch branch, @Nonnull TrackPageRead.Lookup lookup) {
        long total = 0;
        for (TrackTree.Row row : branch.rows()) {
            Map<String, Long> groups = new HashMap<>();
            for (TrackTree.Node node : row.nodes()) {
                if (node.off() || node.ranks() == Integer.MAX_VALUE) {
                    continue;
                }
                TrackPickAsset asset = lookup.asset(node.pickId());
                String group = asset != null && asset.node() != null ? asset.node() : node.pickId();
                groups.merge(group, (long) node.cost() * node.ranks(), Math::max);
            }
            for (long cost : groups.values()) {
                total += cost;
            }
        }
        return (int) Math.min(Integer.MAX_VALUE, total);
    }

    /** The points spent on the talents outside every branch. */
    private static int spentIn(@Nonnull TrackTree.Branch root, @Nonnull TrackPageRead.Lookup lookup) {
        int spent = 0;
        for (TrackTree.Row row : root.rows()) {
            for (TrackTree.Node node : row.nodes()) {
                spent += node.taken() * Math.max(0, node.cost());
            }
        }
        return spent;
    }

    /** "Taken: Flow", or the next big talent and what opens it, or null for a branch with none. */
    @Nullable
    private static Message big(@Nonnull TrackTree.Branch branch, @Nonnull TrackPageRead.Lookup lookup) {
        List<Message> taken = new ArrayList<>();
        TrackTree.Node next = null;
        int nextGate = 0;
        for (TrackTree.Row row : branch.rows()) {
            for (TrackTree.Node node : row.nodes()) {
                TrackPickAsset asset = lookup.asset(node.pickId());
                if (asset == null || node.off() || !BIG_FRAMES.contains(asset.frame().toLowerCase(Locale.ROOT))) {
                    continue;
                }
                if (node.taken() > 0) {
                    taken.add(lookup.pickName(node.pickId()));
                } else if (next == null) {
                    next = node;
                    nextGate = row.gate();
                }
            }
        }
        if (!taken.isEmpty()) {
            return TreeText.line("build.big.taken", joined(taken));
        }
        if (next == null) {
            return null;
        }
        Message name = lookup.pickName(next.pickId());
        return next.opensAt() > 1 ? TreeText.line("build.big.next", name, nextGate, next.opensAt())
                : TreeText.line("build.big.next.points", name, nextGate);
    }

    /** "Next row at 31 points: 1 more", or that every row is open. */
    @Nonnull
    private static Message nextRow(@Nonnull TrackTree.Branch branch) {
        for (TrackTree.Row row : branch.rows()) {
            if (!row.open()) {
                return TreeText.line("build.row.next", row.gate(), row.missing());
            }
        }
        return TreeText.line("build.row.all");
    }

    /**
     * What lies further up the road, past the levels it shows: rewards, talents opening, trainers' picks, and the last
     * level paying a point; the nearest first, {@link #FURTHER_LINES} at most.
     */
    @Nonnull
    private static List<DetailLine> further(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup) {
        int from = Math.min(read.def().capLevel(), reach(read) + AHEAD_SHOWN) + 1;
        Events events = Events.of(read, lookup);
        TreeMap<Integer, List<Message>> byLevel = new TreeMap<>();
        for (TrackPageRead.UnlockStep step : read.unlocks()) {
            if (step.level() >= from && step.state() == TrackPageRead.UnlockState.AHEAD) {
                Message what = chipLine(step.chips());
                byLevel.computeIfAbsent(step.level(), k -> new ArrayList<>()).add(TreeText.line("build.ahead.unlock",
                        step.level(), what != null ? what : step.title()));
            }
        }
        for (Map.Entry<Integer, List<Message>> opens : events.opensByLevel().entrySet()) {
            if (opens.getKey() >= from) {
                byLevel.computeIfAbsent(opens.getKey(), k -> new ArrayList<>()).add(TreeText.line(
                        "build.ahead.opens", opens.getKey(), opens.getValue().size()));
            }
        }
        for (TrackPageRead.TrainerStep step : read.trainers()) {
            if (step.opensAt() >= from && !step.learned()) {
                byLevel.computeIfAbsent(step.opensAt(), k -> new ArrayList<>()).add(TreeText.line(
                        "build.ahead.unlock", step.opensAt(),
                        TreeText.line("road.trainer.later", lookup.pickName(step.pickId()))));
            }
        }
        int last = Math.min(read.def().asset().pointsTo(), read.def().capLevel());
        if (read.def().asset().pointsPerLevel() > 0 && last != Integer.MAX_VALUE && last >= from) {
            byLevel.computeIfAbsent(last, k -> new ArrayList<>()).add(TreeText.line("build.ahead.last", last));
        }
        List<DetailLine> out = new ArrayList<>();
        for (List<Message> lines : byLevel.values()) {
            for (Message line : lines) {
                if (out.size() < FURTHER_LINES) {
                    out.add(DetailLine.bullet(line, null));
                }
            }
        }
        return out;
    }

    // ==================== shared ====================

    /** {@code parts} joined into one, each pair through {@code header.list}; null for none. */
    @Nullable
    static Message joined(@Nonnull List<Message> parts) {
        return TreeGrants.joined(parts);
    }

    /** What happens at each level besides its point: unlock levels, the talents a level opens, trainers' picks. */
    private record Events(@Nonnull Map<Integer, List<TrackPageRead.UnlockStep>> unlocks,
            @Nonnull TreeMap<Integer, List<Message>> opens, @Nonnull Map<Integer, List<TrackPageRead.TrainerStep>> trainers) {

        @Nonnull
        static Events of(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup) {
            Map<Integer, List<TrackPageRead.UnlockStep>> unlocks = new HashMap<>();
            for (TrackPageRead.UnlockStep step : read.unlocks()) {
                unlocks.computeIfAbsent(step.level(), k -> new ArrayList<>()).add(step);
            }
            TreeMap<Integer, List<Message>> opens = new TreeMap<>();
            TrackTree.View tree = read.tree();
            if (tree != null) {
                for (TrackTree.Branch branch : tree.branches()) {
                    for (TrackTree.Row row : branch.rows()) {
                        for (TrackTree.Node node : row.nodes()) {
                            if (!node.off() && !node.atTrainer() && node.opensAt() > 1) {
                                opens.computeIfAbsent(node.opensAt(), k -> new ArrayList<>())
                                        .add(lookup.pickName(node.pickId()));
                            }
                        }
                    }
                }
            }
            Map<Integer, List<TrackPageRead.TrainerStep>> trainers = new HashMap<>();
            for (TrackPageRead.TrainerStep step : read.trainers()) {
                trainers.computeIfAbsent(Math.max(1, step.opensAt()), k -> new ArrayList<>()).add(step);
            }
            return new Events(unlocks, opens, trainers);
        }

        @Nonnull
        List<TrackPageRead.UnlockStep> unlocks(int level) {
            List<TrackPageRead.UnlockStep> at = unlocks.get(level);
            return at == null ? List.of() : at;
        }

        /** Every level an unlock pays at, the highest first. */
        @Nonnull
        List<Integer> unlockLevelsDescending() {
            List<Integer> levels = new ArrayList<>(unlocks.keySet());
            levels.sort((a, b) -> Integer.compare(b, a));
            return levels;
        }

        @Nonnull
        List<Message> opens(int level) {
            List<Message> at = opens.get(level);
            return at == null ? List.of() : at;
        }

        @Nonnull
        Map<Integer, List<Message>> opensByLevel() {
            return opens;
        }

        @Nonnull
        List<TrackPageRead.TrainerStep> trainers(int level) {
            List<TrackPageRead.TrainerStep> at = trainers.get(level);
            return at == null ? List.of() : at;
        }
    }
}
