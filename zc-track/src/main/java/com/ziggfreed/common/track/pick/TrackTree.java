package com.ziggfreed.common.track.pick;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.cost.Cost;
import com.ziggfreed.common.factor.FactorCondition;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.progress.gate.GateClause;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.progress.gate.GateRefusal;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.track.PickState;
import com.ziggfreed.common.track.TrackDef;
import com.ziggfreed.common.track.TrackFactors;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.track.TrackReading;
import com.ziggfreed.common.track.TrackRecord;
import com.ziggfreed.common.track.TrackService;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.pick.PickService.Status;
import com.ziggfreed.common.ui.kit.ZigTokens;
import com.ziggfreed.common.util.Internal;

/**
 * One player's tree on one track, read for a page (R736): the picks bought outright on the track's own page (a
 * trainer's that teaches now, and every choice, left out), by branch in the track's {@code Branches} order (the picks
 * in no branch first, as the root row), each branch's picks in rows by the points its row asks spent in that branch
 * (a {@code Requires} on {@code ziggfreedcommon:track_branch_spent} naming the track and the branch), and each pick
 * with its ranks, cost, level gate, the other faces of its choice node and what a take would answer now.
 *
 * <p>It only reads: a take is {@link PickService#take} on the track's own page, which asks every rule again. A
 * pick's state here is the take's own read ({@link PickService#takeStatus}, on the track's own page: taken as often as
 * it may be read first, so a pick a prestige kept reads as taken), one record cache across the page. World thread.
 */
@Internal
public final class TrackTree {

    /**
     * One pick of the tree as the player stands now: its id, branch (null for none), the points its row asks spent
     * in that branch, the level it opens at, how often it was taken and may be ({@link Integer#MAX_VALUE} for no
     * limit), the points one take costs and the track they come from (0 and null for a free pick), the other faces of
     * its choice node, the picks it needs first and which of them are not taken yet, what a take would answer, which
     * of its other faces the player holds (on this track or another, read off that track's record as a take's own
     * check reads it), the trainers that teach it now (a pick in a branch that is learned at a trainer, not here:
     * empty for one taken on this page), whether it is switched off on this server ({@code off}: a node shipped
     * off in its own file, shown in its place and never taken), for one its own Requires shuts
     * ({@link Status#LOCKED}), what of it is unmet ({@code lockedBy}, {@link PickService#lockedBy}; empty otherwise),
     * and whether its branch counts it as taken for the rows above it ({@code shutForEveryone}: no player on this
     * server can take it, {@link PickService#shutForEveryone}, nor any other face of its choice,
     * {@link TrackPicks#countsAsTaken}), and for one whose price the player cannot pay ({@link Status#CANNOT_PAY}) what
     * they still lack of it ({@code unpaid}, {@link PickService#unpaid}; null otherwise).
     */
    public record Node(@Nonnull String pickId, @Nullable String branch, int gate, int opensAt, int taken, int ranks,
                       int cost, @Nullable String costTrack, @Nonnull List<String> faces,
                       @Nonnull List<String> prerequisites, @Nonnull List<String> missing, @Nonnull Status status,
                       @Nonnull List<String> heldFaces, @Nonnull List<String> trainers, boolean off,
                       @Nonnull List<GateRefusal> lockedBy, boolean shutForEveryone, @Nullable Cost unpaid) {

        public Node {
            faces = List.copyOf(faces);
            prerequisites = List.copyOf(prerequisites);
            missing = List.copyOf(missing);
            heldFaces = List.copyOf(heldFaces);
            trainers = trainers == null ? List.of() : List.copyOf(trainers);
            lockedBy = lockedBy == null ? List.of() : List.copyOf(lockedBy);
        }

        /** A pick whose price, if any, the player can pay. */
        public Node(@Nonnull String pickId, @Nullable String branch, int gate, int opensAt, int taken, int ranks,
                int cost, @Nullable String costTrack, @Nonnull List<String> faces,
                @Nonnull List<String> prerequisites, @Nonnull List<String> missing, @Nonnull Status status,
                @Nonnull List<String> heldFaces, @Nonnull List<String> trainers, boolean off,
                @Nonnull List<GateRefusal> lockedBy, boolean shutForEveryone) {
            this(pickId, branch, gate, opensAt, taken, ranks, cost, costTrack, faces, prerequisites, missing, status,
                    heldFaces, trainers, off, lockedBy, shutForEveryone, null);
        }

        /** A pick no player on this server is shut out of by the server itself. */
        public Node(@Nonnull String pickId, @Nullable String branch, int gate, int opensAt, int taken, int ranks,
                int cost, @Nullable String costTrack, @Nonnull List<String> faces,
                @Nonnull List<String> prerequisites, @Nonnull List<String> missing, @Nonnull Status status,
                @Nonnull List<String> heldFaces, @Nonnull List<String> trainers, boolean off,
                @Nonnull List<GateRefusal> lockedBy) {
            this(pickId, branch, gate, opensAt, taken, ranks, cost, costTrack, faces, prerequisites, missing, status,
                    heldFaces, trainers, off, lockedBy, false);
        }

        /** A pick with nothing of its own Requires to explain. */
        public Node(@Nonnull String pickId, @Nullable String branch, int gate, int opensAt, int taken, int ranks,
                int cost, @Nullable String costTrack, @Nonnull List<String> faces,
                @Nonnull List<String> prerequisites, @Nonnull List<String> missing, @Nonnull Status status,
                @Nonnull List<String> heldFaces, @Nonnull List<String> trainers, boolean off) {
            this(pickId, branch, gate, opensAt, taken, ranks, cost, costTrack, faces, prerequisites, missing, status,
                    heldFaces, trainers, off, List.of());
        }

        /** A pick taken on the track's own page, switched on. */
        public Node(@Nonnull String pickId, @Nullable String branch, int gate, int opensAt, int taken, int ranks,
                int cost, @Nullable String costTrack, @Nonnull List<String> faces,
                @Nonnull List<String> prerequisites, @Nonnull List<String> missing, @Nonnull Status status,
                @Nonnull List<String> heldFaces) {
            this(pickId, branch, gate, opensAt, taken, ranks, cost, costTrack, faces, prerequisites, missing, status,
                    heldFaces, List.of(), false);
        }

        /** Is it learned at a trainer, not on this page? */
        public boolean atTrainer() {
            return !trainers.isEmpty();
        }

        /** Does the player hold {@code face} (any case), one of this pick's other faces? */
        public boolean holds(@Nullable String face) {
            return heldFaces.contains(TrackKey.normalize(face));
        }

        /** Taken as often as it may be? */
        public boolean maxed() {
            return status == Status.MAXED;
        }

        /** Could it be taken once more right now? */
        public boolean takeable() {
            return status == Status.DONE;
        }

        /** Is it one face of a choice node? */
        public boolean isFace() {
            return !faces.isEmpty();
        }
    }

    /**
     * One row of a branch: its place (1 for the first), the points it asks spent in the branch, how many more the
     * player needs (0 once it is open), and its picks in the track's order.
     */
    public record Row(int index, int gate, int missing, @Nonnull List<Node> nodes) {

        public Row {
            nodes = List.copyOf(nodes);
        }

        /** Is the row open: the branch's points it asks for spent? */
        public boolean open() {
            return missing == 0;
        }
    }

    /**
     * One branch ({@code id} null for the picks in no branch), the points spent in it, the points it would count once
     * the player has earned enough ({@code whenEarned}: a node nobody on this server can take counts for no more than
     * the points earned, so a branch holding one counts more as the player levels; {@code spent} where it holds none),
     * and its rows by gate.
     */
    public record Branch(@Nullable String id, int spent, int whenEarned, @Nonnull List<Row> rows) {

        public Branch {
            rows = List.copyOf(rows);
        }

        /** A branch that counts no more as the player levels: {@code whenEarned} is {@code spent}. */
        public Branch(@Nullable String id, int spent, @Nonnull List<Row> rows) {
            this(id, spent, spent, rows);
        }

        /**
         * Does earning more points alone open {@code row} (a node nobody here can take counting as the points come),
         * so the player need not spend them in the branch?
         */
        public boolean opensByEarning(@Nonnull Row row) {
            return !row.open() && whenEarned > spent && whenEarned >= row.gate();
        }

        /** Is it the root row: the picks in no branch? */
        public boolean isRoot() {
            return id == null;
        }
    }

    /**
     * The whole tree for one player: the track, the player's pick level, the points the track earned them, spent
     * from its pool and left, and the branches (the root first when any pick sits in none).
     */
    public record View(@Nonnull TrackDef def, int level, int earned, int spent, int left,
                       @Nonnull List<Branch> branches) {

        public View {
            branches = List.copyOf(branches);
        }

        /** Is there something to do in the tree: a point left to spend, or a node ready to take? */
        public boolean offersAny() {
            if (left > 0) {
                return true;
            }
            for (Branch branch : branches) {
                for (Row row : branch.rows()) {
                    for (Node node : row.nodes()) {
                        if (node.takeable()) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }

        /** The node {@code pickId} names (any case), or null when the tree holds none. */
        @Nullable
        public Node node(@Nullable String pickId) {
            String wanted = TrackKey.normalize(pickId);
            for (Branch branch : branches) {
                for (Row row : branch.rows()) {
                    for (Node node : row.nodes()) {
                        if (node.pickId().equals(wanted)) {
                            return node;
                        }
                    }
                }
            }
            return null;
        }

        /** The branch {@code id} names (null for the root), or null when the tree has none such. */
        @Nullable
        public Branch branch(@Nullable String id) {
            String wanted = id == null ? null : TrackKey.normalize(id);
            for (Branch branch : branches) {
                if (wanted == null ? branch.isRoot() : wanted.equals(branch.id())) {
                    return branch;
                }
            }
            return null;
        }
    }

    private TrackTree() {
    }

    /**
     * Does {@code trackId} (any case) carry a tree: a pick bought outright on its own page with a {@code Branch}?
     * One fold read; false for an unknown or switched-off track.
     */
    public static boolean has(@Nullable String trackId) {
        if (trackId == null || TrackService.def(trackId) == null) {
            return false;
        }
        for (TrackPicks.PickDef pick : TrackPicks.onTrack(trackId)) {
            if (inTree(pick) && pick.asset().branch() != null) {
                return true;
            }
        }
        return false;
    }

    /** {@code player}'s tree on {@code trackId}, or null when the track has none or the player is not live. */
    @Nullable
    public static View read(@Nonnull UUID player, @Nullable String trackId) {
        if (!has(trackId)) {
            return null;
        }
        TrackDef def = TrackService.def(trackId);
        TrackReading reading = def == null ? null : TrackService.read(TrackKey.player(player, def.asset().getId()));
        Ref<EntityStore> ref = PlayerAccess.liveRef(player);
        if (reading == null || ref == null) {
            return null;
        }
        GateQuery query = GateQuery.of(FactorContext.about(ref.getStore(), ref));
        Map<String, TrackRecord> records = new HashMap<>();
        records.put(def.id(), reading.record());
        PickState state = reading.record().picks();
        int level = PickService.pickLevel(def, reading.record());
        int earned = PickService.pointsEarned(def, reading.record());
        int spent = spentOn(player, def.id(), records);

        List<TrackPicks.PickDef> onTrack = TrackPicks.onTrack(def.id());
        // What a branch counts as taken (a node no player here can take), as its rows' gates and the panel read it.
        Predicate<TrackPicks.PickDef> shut = PickService.shutForEveryone(query);
        Map<String, List<Node>> byBranch = new LinkedHashMap<>();
        for (Shown shown : shownOn(def.id(), onTrack)) {
            TrackPicks.PickDef pick = shown.pick();
            String branch = pick.asset().branch();
            List<String> missing = new ArrayList<>();
            for (String needed : pick.asset().prerequisites()) {
                if (state.count(needed) < 1) {
                    missing.add(needed);
                }
            }
            Status status = shown.off() ? Status.UNKNOWN
                    : PickService.takeStatus(player, def, reading.record(), pick, null, query, records);
            Node node = new Node(pick.id(), branch, rowGate(pick.asset(), def.id()), pick.asset().opensAt(),
                    state.takesOf(pick.id()), pick.asset().repeatMax(), pick.asset().costPoints(),
                    pick.asset().costPoints() > 0 ? TrackKey.normalize(pick.asset().costTrack()) : null,
                    pick.otherFaces(), pick.asset().prerequisites(), missing, status,
                    heldFaces(player, pick, state, records), shown.trainers(), shown.off(),
                    status == Status.LOCKED ? PickService.lockedBy(pick, query) : List.of(),
                    status == Status.LOCKED && TrackPicks.countsAsTaken(pick, onTrack, shut),
                    status == Status.CANNOT_PAY ? PickService.unpaid(player, pick.id(), state.takesOf(pick.id()))
                            : null);
            byBranch.computeIfAbsent(branch == null ? "" : branch, k -> new ArrayList<>()).add(node);
        }
        List<Branch> branches = new ArrayList<>();
        List<Node> root = byBranch.remove("");
        if (root != null) {
            branches.add(branch(null, 0, root));
        }
        // The most points the track can earn: what a branch counts once the player has earned them all.
        int most = (int) Math.min(Integer.MAX_VALUE,
                (long) def.asset().pointsPerLevel() * Math.max(0, def.asset().pointsTo() - 1));
        for (String id : branchOrder(def.asset(), byBranch.keySet())) {
            int counted = PickService.branchSpent(def, reading.record(), id, query);
            branches.add(branch(id, counted,
                    Math.max(counted, TrackPicks.branchSpent(onTrack, state, id, shut, most)), byBranch.get(id)));
        }
        return new View(def, level, earned, spent, Math.max(0, earned - spent), branches);
    }

    /**
     * The other faces of {@code pick}'s node the player holds: one on its own track read off {@code state}, one on
     * another off that track's record, as {@code PickService.open} reads them for a take.
     */
    @Nonnull
    private static List<String> heldFaces(@Nonnull UUID player, @Nonnull TrackPicks.PickDef pick,
            @Nonnull PickState state, @Nonnull Map<String, TrackRecord> records) {
        List<String> held = new ArrayList<>();
        for (String face : pick.otherFaces()) {
            TrackPicks.PickDef other = TrackPicks.pick(face);
            PickState holder = state;
            if (other != null && !other.trackId().equals(pick.trackId())) {
                TrackRecord record = record(player, other.trackId(), records);
                holder = record == null ? null : record.picks();
            }
            if (holder != null && holder.count(face) > 0) {
                held.add(face);
            }
        }
        return held;
    }

    /**
     * Is {@code pick} one of the tree's: bought outright, taken on its track's own page (no trainer its
     * {@code Where} names teaches now), and not only ever taught ({@code TaughtOnly})?
     */
    static boolean inTree(@Nonnull TrackPicks.PickDef pick) {
        return !pick.isChoice() && !pick.asset().taughtOnly() && PickTrainers.of(pick.asset()).isEmpty();
    }

    /** Where a pick the tree shows is taken: on this page, at a trainer, or nowhere (switched off). */
    enum ShownKind { HERE, AT_TRAINER, OFF }

    /** One pick a page shows in its place on the tree: the trainers that teach it instead, and whether it is off. */
    record Shown(@Nonnull ShownKind kind, @Nonnull TrackPicks.PickDef pick, @Nonnull List<String> trainers) {

        boolean off() {
            return kind == ShownKind.OFF;
        }
    }

    /**
     * What the tree shows on {@code trackId}, by Order then id: every pick of the tree ({@link #inTree}); every pick in a
     * branch learned at a trainer instead (so the tree says where, never leaves a hole in its row); and every pick of the
     * tree as authored that its own file switched off ({@link TrackPicks#authored}: a node shipped off for a later pass,
     * shown in its place, never taken). A trainer's pick in no branch (an ability, a Technique) is the road's to show,
     * not the tree's, until its trainers stop teaching and it is taken here like any other.
     */
    @Nonnull
    static List<Shown> shownOn(@Nonnull String trackId, @Nonnull List<TrackPicks.PickDef> onTrack) {
        List<Shown> out = new ArrayList<>();
        for (TrackPicks.PickDef pick : onTrack) {
            if (pick.isChoice() || pick.asset().taughtOnly()) {
                continue;
            }
            List<String> trainers = PickTrainers.of(pick.asset());
            if (trainers.isEmpty()) {
                out.add(new Shown(ShownKind.HERE, pick, List.of()));
            } else if (pick.asset().branch() != null) {
                out.add(new Shown(ShownKind.AT_TRAINER, pick, trainers));
            }
        }
        String track = TrackKey.normalize(trackId);
        for (TrackPicks.PickDef pick : TrackPicks.authored().values()) {
            if (track.equals(pick.trackId()) && TrackPicks.pick(pick.id()) == null && !pick.isChoice()
                    && !pick.asset().taughtOnly()
                    && (pick.asset().branch() != null || PickTrainers.of(pick.asset()).isEmpty())) {
                out.add(new Shown(ShownKind.OFF, pick, List.of()));
            }
        }
        out.sort(Comparator.comparingInt((Shown s) -> s.pick().asset().order()).thenComparing(s -> s.pick().id()));
        return out;
    }

    /**
     * The branch ids {@code present} names, in the track's {@code Branches} order (each branch's {@code Order}, lower
     * first, then by id), then any the track does not declare, by id.
     */
    @Nonnull
    static List<String> branchOrder(@Nonnull TrackAsset track, @Nonnull Collection<String> present) {
        Map<String, TrackAsset.Branch> declared = track.branches();
        List<String> sorted = new ArrayList<>(declared.keySet());
        sorted.sort(Comparator.comparingInt((String id) -> declared.get(id).order()).thenComparing(id -> id));
        List<String> out = new ArrayList<>();
        for (String id : sorted) {
            if (present.contains(id)) {
                out.add(id);
            }
        }
        List<String> rest = new ArrayList<>();
        for (String id : present) {
            if (!out.contains(id)) {
                rest.add(id);
            }
        }
        rest.sort(String::compareTo);
        out.addAll(rest);
        return out;
    }

    /**
     * The colour {@code branchId}'s column, name and marks are drawn in on the track's page: the {@code Color} the
     * branch writes (clamped to the row's mark floor), else the kit's branch colour by its place among the track's
     * branches ({@link #branchOrder}: copper, blue, rust, violet, round again past the fourth).
     */
    @Nonnull
    public static String branchAccent(@Nonnull TrackAsset track, @Nullable String branchId) {
        String id = TrackKey.normalize(branchId);
        TrackAsset.Branch branch = track.branch(id);
        List<String> present = new ArrayList<>(track.branches().keySet());
        if (!present.contains(id)) {
            present.add(id);
        }
        int place = branchOrder(track, present).indexOf(id);
        return ZigTokens.branchAccent(branch == null ? null : branch.color(), Math.max(0, place));
    }

    /**
     * One branch's nodes in rows (pure): grouped by the points their row asks spent in the branch, lowest first, each
     * row's nodes in the order given, and how many more points each row needs at {@code spent}.
     */
    @Nonnull
    static Branch branch(@Nullable String id, int spent, @Nonnull List<Node> nodes) {
        return branch(id, spent, spent, nodes);
    }

    /** {@link #branch(String, int, List)} for a branch that would count {@code whenEarned} once enough is earned. */
    @Nonnull
    static Branch branch(@Nullable String id, int spent, int whenEarned, @Nonnull List<Node> nodes) {
        TreeMap<Integer, List<Node>> byGate = new TreeMap<>();
        for (Node node : nodes) {
            byGate.computeIfAbsent(id == null ? 0 : node.gate(), k -> new ArrayList<>()).add(node);
        }
        List<Row> rows = new ArrayList<>(byGate.size());
        int index = 1;
        for (Map.Entry<Integer, List<Node>> row : byGate.entrySet()) {
            rows.add(new Row(index++, row.getKey(), Math.max(0, row.getKey() - spent), row.getValue()));
        }
        return new Branch(id, spent, whenEarned, rows);
    }

    /**
     * The points {@code pick}'s row asks spent in its own branch (pure): the highest {@code Min} its {@code Requires}
     * (top level or an {@code AllOf} group) writes on {@code ziggfreedcommon:track_branch_spent} naming
     * {@code trackId} and the pick's {@code Branch}; 0 for a pick in no branch or one asking for none.
     */
    static int rowGate(@Nonnull TrackPickAsset pick, @Nonnull String trackId) {
        String branch = pick.branch();
        GateSpec requires = pick.requires();
        if (branch == null || requires == null) {
            return 0;
        }
        String track = TrackKey.normalize(trackId);
        int gate = gateIn(requires.factorsOrEmpty(), track, branch);
        for (GateClause group : requires.allOfOrEmpty()) {
            if (group != null) {
                gate = Math.max(gate, gateIn(group.factorsOrEmpty(), track, branch));
            }
        }
        return gate;
    }

    /** The highest branch-points {@code Min} among {@code factors} naming {@code track}'s {@code branch}. */
    private static int gateIn(@Nonnull FactorCondition[] factors, @Nonnull String track, @Nonnull String branch) {
        int gate = 0;
        for (FactorCondition condition : factors) {
            if (condition == null || condition.getMin() == null
                    || !TrackFactors.BRANCH_SPENT.equals(TrackKey.normalize(condition.getFactor()))) {
                continue;
            }
            String param = TrackKey.normalize(condition.getParam());
            int cut = param.lastIndexOf(TrackFactors.BRANCH_SEPARATOR);
            if (cut <= 0 || !param.substring(0, cut).equals(track) || !param.substring(cut + 1).equals(branch)) {
                continue;
            }
            double min = condition.getMin();
            gate = Math.max(gate, Double.isFinite(min) ? (int) Math.max(0, Math.min(Integer.MAX_VALUE, Math.ceil(min)))
                    : 0);
        }
        return gate;
    }

    /** The points {@code player} has spent of {@code poolId}'s pool, on every pick priced in it ({@link TrackPicks#pricedIn}). */
    private static int spentOn(@Nonnull UUID player, @Nonnull String poolId, @Nonnull Map<String, TrackRecord> records) {
        return TrackPicks.spentOn(poolId, TrackPicks.pricedIn(poolId), id -> record(player, id, records));
    }

    @Nullable
    private static TrackRecord record(@Nonnull UUID player, @Nonnull String trackId,
            @Nonnull Map<String, TrackRecord> records) {
        if (records.containsKey(trackId)) {
            return records.get(trackId);
        }
        TrackReading reading = TrackService.read(TrackKey.player(player, trackId));
        TrackRecord record = reading == null ? null : reading.record();
        records.put(trackId, record);
        return record;
    }
}
