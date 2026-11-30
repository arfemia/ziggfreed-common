package com.ziggfreed.common.track.tree;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.loot.reward.RewardChip;
import com.ziggfreed.common.track.pick.TrackTree;
import com.ziggfreed.common.ui.kit.StripCell;
import com.ziggfreed.common.util.SafeLog;

/**
 * What happens at each level of a player's track besides its point, and what a stretch of levels gave: the one reading a
 * track's Road ({@link RoadPlan}) and every surface outside its page share, so a menu's tile, a level-up notice and the
 * Road never say two things about one level. A level may pay an unlock (its reward, a Claim waiting on the Claims tab,
 * read through the unlock pass's own fill), open talents in the track's tree, and make a trainer's pick ready; a track
 * that pays talent points pays its {@code Points.PerLevel} at each level up to its {@code Points.To}.
 *
 * <p>Built once per paint over a {@link TrackPageRead} ({@link #read}: the player's live climb, on their world thread),
 * so a unit JVM reads it from a fixture track through {@link #of}. It names no consumer: a consumer words what it reads.
 */
public final class LevelEvents {

    /** One level an unlock row pays at, as a surface reads it: its Claim, its level, its name, and where it stands. */
    public record Unlock(@Nonnull String claimId, int level, @Nonnull Message title, boolean reached, boolean waiting,
            @Nonnull List<RewardChip> chips) {

        public Unlock {
            chips = List.copyOf(chips);
        }
    }

    /**
     * What a stretch of levels gave on one track ({@link #gave}): the talent points those levels paid, the points left to
     * spend now, the unlocks reached there whose Claims wait, the talents they opened in the tree, the trainers' picks they
     * made ready to learn (each by name), and the next take in the player's plan (null for none).
     */
    public record Gave(@Nonnull String trackId, int from, int to, int points, int pointsLeft,
            @Nonnull List<Unlock> unlocks, @Nonnull List<Message> opens, @Nonnull List<Message> trainers,
            @Nullable Message planNext) {

        public Gave {
            unlocks = List.copyOf(unlocks);
            opens = List.copyOf(opens);
            trainers = List.copyOf(trainers);
        }

        /** Did the levels give nothing a player is told of? */
        public boolean isEmpty() {
            return points <= 0 && unlocks.isEmpty() && opens.isEmpty() && trainers.isEmpty();
        }
    }

    @Nonnull private final TrackPageRead read;
    @Nonnull private final TrackPageRead.Lookup lookup;
    @Nonnull private final Map<Integer, List<TrackPageRead.UnlockStep>> unlocks;
    @Nonnull private final TreeMap<Integer, List<Message>> opens;
    @Nonnull private final Map<Integer, List<TrackPageRead.TrainerStep>> trainers;
    @Nullable private Map<Integer, List<RoadPlan.Point>> points;

    private LevelEvents(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup,
            @Nonnull Map<Integer, List<TrackPageRead.UnlockStep>> unlocks, @Nonnull TreeMap<Integer, List<Message>> opens,
            @Nonnull Map<Integer, List<TrackPageRead.TrainerStep>> trainers) {
        this.read = read;
        this.lookup = lookup;
        this.unlocks = unlocks;
        this.opens = opens;
        this.trainers = trainers;
    }

    /** The events of {@code read}'s track, named through {@code lookup}. Pure. */
    @Nonnull
    static LevelEvents of(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup) {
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
        return new LevelEvents(read, lookup, unlocks, opens, trainers);
    }

    /**
     * {@code player}'s track {@code trackId} read now, or null when the track is unknown or switched off or the player is
     * not live here. Their world thread. Never throws.
     */
    @Nullable
    public static LevelEvents read(@Nonnull UUID player, @Nullable String trackId) {
        if (trackId == null || trackId.isBlank()) {
            return null;
        }
        try {
            TrackPageRead read = TrackPageRead.read(player, trackId);
            return read == null ? null : of(read, TrackPageRead.LIVE);
        } catch (Throwable t) {
            SafeLog.warn("[tree] a track's levels could not be read for '" + trackId + "'", t);
            return null;
        }
    }

    // ==================== what the Road reads ====================

    @Nonnull
    TrackPageRead pageRead() {
        return read;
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

    /** The points each level paid ({@link RoadPlan#points}), read once. */
    @Nonnull
    Map<Integer, List<RoadPlan.Point>> points() {
        Map<Integer, List<RoadPlan.Point>> at = points;
        if (at == null) {
            at = RoadPlan.points(read, lookup);
            points = at;
        }
        return at;
    }

    // ==================== what a surface outside the page reads ====================

    /** The track (lower-cased). */
    @Nonnull
    public String trackId() {
        return read.def().id();
    }

    /** The level of the climb the player is making. */
    public int level() {
        return read.level();
    }

    /** The highest level the track allows ({@link Integer#MAX_VALUE} for none). */
    public int capLevel() {
        return read.def().capLevel();
    }

    /** The talent points waiting to be spent on the track now. */
    public int pointsLeft() {
        return read.left();
    }

    /** Does the track carry a tree the player spends points on? */
    public boolean hasTree() {
        return read.tree() != null;
    }

    /** The first level of the ten the climb's level stands in: 1, 11, 21 and so on. */
    public int decadeFrom() {
        return RoadPlan.decade(read.level()) * 10 + 1;
    }

    /**
     * The ten levels the climb stands in as one strip, the first level first, each the first of these that applies: an
     * unlock's Claim waiting, a point waiting, the level the player stands on, a point spent (in its branch's colour), a
     * reward collected, talents opening or a trainer's pick (lit once reached), else a level ahead. No cell carries a
     * tooltip, so the strip may sit inside a button.
     */
    @Nonnull
    public List<StripCell> decade() {
        int from = decadeFrom();
        List<StripCell> cells = new ArrayList<>(10);
        for (int level = from; level < from + 10; level++) {
            cells.add(RoadPlan.cell(read, lookup, points().get(level), this, level));
        }
        return cells;
    }

    /** Every level an unlock row pays at, lowest first, as {@link Unlock}s. */
    @Nonnull
    public List<Unlock> unlocks() {
        List<Unlock> out = new ArrayList<>();
        for (Integer level : new TreeMap<>(unlocks).keySet()) {
            for (TrackPageRead.UnlockStep step : unlocks(level)) {
                out.add(unlockOf(step));
            }
        }
        return out;
    }

    /** How many unlock Claims wait on the Claims tab. */
    public int unlocksWaiting() {
        int waiting = 0;
        for (TrackPageRead.UnlockStep step : read.unlocks()) {
            if (step.state() == TrackPageRead.UnlockState.WAITING) {
                waiting++;
            }
        }
        return waiting;
    }

    /** The lowest level an unlock row pays at that the player has not reached, else 0. */
    public int nextUnlockLevel() {
        int next = 0;
        for (TrackPageRead.UnlockStep step : read.unlocks()) {
            if (step.state() == TrackPageRead.UnlockState.AHEAD && (next == 0 || step.level() < next)) {
                next = step.level();
            }
        }
        return next;
    }

    /** The lowest level past the one picks open up to where talents open in the tree, else 0. */
    public int nextOpensLevel() {
        Integer next = opens.higherKey(read.pickLevel());
        return next == null ? 0 : next;
    }

    /**
     * What the levels {@code from} (excluded) to {@code to} (included) of the climb gave. Points and the tree's openings
     * count only while the climb stands at the level picks open up to (a climb started again under a prestige that keeps
     * every pick passes levels whose points and talents it already holds); an unlock only while the climb stands at its
     * best level, since an unlock pays once against the best level; a trainer's pick only while it is still to learn.
     */
    @Nonnull
    public Gave gave(int from, int to) {
        int low = Math.max(0, from);
        int high = Math.max(low, to);
        boolean picksNew = read.pickLevel() <= high;
        int points = 0;
        List<Message> opened = new ArrayList<>();
        List<Message> ready = new ArrayList<>();
        if (picksNew) {
            int per = read.def().asset().pointsPerLevel();
            int lastPoint = RoadPlan.lastPointLevel(read);
            for (int level = Math.max(2, low + 1); level <= high && level <= lastPoint && per > 0; level++) {
                points += per;
            }
            for (Map.Entry<Integer, List<Message>> at : opens.subMap(low, false, high, true).entrySet()) {
                opened.addAll(at.getValue());
            }
            for (TrackPageRead.TrainerStep step : read.trainers()) {
                int at = Math.max(1, step.opensAt());
                if (at > low && at <= high && !step.learned()) {
                    ready.add(lookup.pickName(step.pickId()));
                }
            }
        }
        List<Unlock> reached = new ArrayList<>();
        if (read.best() <= high) {
            for (TrackPageRead.UnlockStep step : read.unlocks()) {
                if (step.level() > low && step.level() <= high
                        && step.state() == TrackPageRead.UnlockState.WAITING) {
                    reached.add(unlockOf(step));
                }
            }
        }
        Message planNext = read.plan().isEmpty() ? null : lookup.pickName(read.plan().get(0));
        return new Gave(trackId(), low, high, points, read.left(), reached, opened, ready, planNext);
    }

    @Nonnull
    private static Unlock unlockOf(@Nonnull TrackPageRead.UnlockStep step) {
        return new Unlock(step.claimId(), step.level(), step.title(),
                step.state() != TrackPageRead.UnlockState.AHEAD, step.state() == TrackPageRead.UnlockState.WAITING,
                step.chips());
    }
}
