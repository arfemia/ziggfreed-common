package com.ziggfreed.common.track.tree;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.commerce.page.CommerceChips;
import com.ziggfreed.common.cost.Cost;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.grant.Grant;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.loot.claim.ClaimStore;
import com.ziggfreed.common.loot.reward.RewardChip;
import com.ziggfreed.common.loot.reward.RewardChips;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.track.PickState;
import com.ziggfreed.common.track.TrackDef;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.track.TrackReading;
import com.ziggfreed.common.track.TrackRecord;
import com.ziggfreed.common.track.TrackService;
import com.ziggfreed.common.track.TrackText;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.asset.TrackCategoryAsset;
import com.ziggfreed.common.track.asset.TrackCategoryConfig;
import com.ziggfreed.common.track.pick.PickLock;
import com.ziggfreed.common.track.pick.PickPicture;
import com.ziggfreed.common.track.pick.PickService;
import com.ziggfreed.common.track.pick.PickSources;
import com.ziggfreed.common.track.pick.PickTrainers;
import com.ziggfreed.common.track.pick.TrackPickAsset;
import com.ziggfreed.common.track.pick.TrackPicks;
import com.ziggfreed.common.track.pick.TrackTree;
import com.ziggfreed.common.ui.kit.BannerPainter;
import com.ziggfreed.common.ui.kit.DetailLine;
import com.ziggfreed.common.ui.kit.Pill;
import com.ziggfreed.common.ui.kit.Plate;
import com.ziggfreed.common.ui.kit.Stat;
import com.ziggfreed.common.ui.page.ComposedPlate;
import com.ziggfreed.common.ui.page.PlateComposition;

/**
 * One player's track as its page reads it, gathered once per paint ({@link #read}) and read by the pure plans
 * ({@link RoadPlan}, {@link TreePagePlan}) through a {@link Lookup}, so a unit JVM lays a page out from a fixture
 * track: the track, its tree ({@link TrackTree#read}, null for a track with none), the climb's level, the level picks
 * open up to, the best level, its value, how many times it was started again, the points earned, spent and left, the
 * takes paid from this track's points in the order they were made (this track's own first, then a pick on another track
 * priced in them), each unlock level with its Claim's state, each trainer's pick on this track, the respec, and when a
 * gain raised the climb to the level it stands at ({@code reachedAt}, epoch milliseconds, 0 when none is on record for
 * this level).
 *
 * <p>Store reads on a page open: one read of the climb, one more of each other track whose picks are priced in this
 * track's points (none on a shipped tree), the tree's one read ({@link TrackTree#read}: the climb again, the player's
 * gate query, a take status per pick), and one Claim lookup per unlock level the best level has passed; everything else
 * is the folded files.
 */
record TrackPageRead(@Nonnull TrackDef def, @Nullable TrackTree.View tree, int level, int pickLevel, int best,
        long value, int prestige, int earned, int spent, int left, @Nonnull List<String> takes,
        @Nonnull List<UnlockStep> unlocks, @Nonnull List<TrainerStep> trainers, boolean canUndo,
        boolean offersRespec, int respecClears, @Nullable Message respecPrice, @Nonnull List<String> plan,
        int remembered, @Nonnull PickService.Loadouts loadouts, long reachedAt,
        @Nonnull Map<String, List<LockLine>> locks) {

    TrackPageRead {
        takes = List.copyOf(takes);
        unlocks = List.copyOf(unlocks);
        trainers = List.copyOf(trainers);
        plan = List.copyOf(plan);
        remembered = Math.max(0, remembered);
        reachedAt = Math.max(0L, reachedAt);
        locks = locks == null ? Map.of() : Map.copyOf(locks);
    }

    /** A read with no time on record for the level the climb stands at, whose picks carry no lock a generator laid. */
    TrackPageRead(@Nonnull TrackDef def, @Nullable TrackTree.View tree, int level, int pickLevel, int best,
            long value, int prestige, int earned, int spent, int left, @Nonnull List<String> takes,
            @Nonnull List<UnlockStep> unlocks, @Nonnull List<TrainerStep> trainers, boolean canUndo,
            boolean offersRespec, int respecClears, @Nullable Message respecPrice, @Nonnull List<String> plan,
            int remembered, @Nonnull PickService.Loadouts loadouts) {
        this(def, tree, level, pickLevel, best, value, prestige, earned, spent, left, takes, unlocks, trainers, canUndo,
                offersRespec, respecClears, respecPrice, plan, remembered, loadouts, 0L, Map.of());
    }

    /**
     * One lock a pick generator laid on a pick of the tree ({@code PickLock}), as the player stands: the line it shows
     * and whether the player meets it now.
     */
    record LockLine(@Nonnull Message line, boolean met) {
    }

    /** The locks on {@code pickId}'s node that show a line, in order; empty for none. */
    @Nonnull
    List<LockLine> locksOf(@Nonnull String pickId) {
        List<LockLine> laid = locks.get(TrackKey.normalize(pickId));
        return laid == null ? List.of() : laid;
    }

    /** A read with no plan, nothing remembered and no saved build. */
    TrackPageRead(@Nonnull TrackDef def, @Nullable TrackTree.View tree, int level, int pickLevel, int best,
            long value, int prestige, int earned, int spent, int left, @Nonnull List<String> takes,
            @Nonnull List<UnlockStep> unlocks, @Nonnull List<TrainerStep> trainers, boolean canUndo,
            boolean offersRespec, int respecClears, @Nullable Message respecPrice) {
        this(def, tree, level, pickLevel, best, value, prestige, earned, spent, left, takes, unlocks, trainers, canUndo,
                offersRespec, respecClears, respecPrice, List.of(), 0, PickService.Loadouts.none(def.id()));
    }

    /** This read with {@code next} as its plan still to take (the plan's write answered in place). */
    @Nonnull
    TrackPageRead withPlan(@Nonnull List<String> next) {
        return new TrackPageRead(def, tree, level, pickLevel, best, value, prestige, earned, spent, left, takes,
                unlocks, trainers, canUndo, offersRespec, respecClears, respecPrice, next, remembered, loadouts,
                reachedAt, locks);
    }

    /** The places still to take of {@code pickId} in the plan, each its place's number (1 first). */
    @Nonnull
    List<Integer> planPlaces(@Nonnull String pickId) {
        String id = TrackKey.normalize(pickId);
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < plan.size(); i++) {
            if (plan.get(i).equals(id)) {
                out.add(i + 1);
            }
        }
        return out;
    }

    /** Where an unlock level's Claim stands for the player. */
    enum UnlockState {
        /** Paid and waiting on the Claims tab: Collect. */
        WAITING,
        /** Paid and collected (or paid on the spot, so never held). */
        COLLECTED,
        /** Not reached yet. */
        AHEAD
    }

    /**
     * One level an unlock row pays at: the row, the level, its Claim's id, where it stands, what it pays, and the row's
     * own name for it ({@code Text.NameKey}, null for none).
     */
    record UnlockStep(@Nonnull String row, int level, @Nonnull String claimId, @Nonnull UnlockState state,
            @Nonnull List<RewardChip> chips, @Nullable String nameKey) {

        UnlockStep {
            chips = List.copyOf(chips);
        }

        UnlockStep(@Nonnull String row, int level, @Nonnull String claimId, @Nonnull UnlockState state,
                @Nonnull List<RewardChip> chips) {
            this(row, level, claimId, state, chips, null);
        }

        /** What this level of the row pays, named: the row's own name, else "Level 50 reward". */
        @Nonnull
        Message title() {
            return nameKey != null ? Msg.key(nameKey, level) : TreeText.line("road.unlock", level);
        }
    }

    /** A pick a trainer teaches on this track: the level it opens at, whether it is learned, and who teaches it. */
    record TrainerStep(@Nonnull String pickId, int opensAt, boolean learned, @Nonnull List<String> placements) {

        TrainerStep {
            placements = List.copyOf(placements);
        }
    }

    /**
     * What the plans read besides the snapshot: names, words and prices from the folded files, and what a pick's
     * picture is read from ({@link PickPicture.Reads}).
     */
    interface Lookup extends PickPicture.Reads {

        /** The pick file {@code pickId} names, or null for one the fold lacks. */
        @Nullable
        TrackPickAsset asset(@Nonnull String pickId);

        /** What the pick is called. */
        @Nonnull
        Message pickName(@Nonnull String pickId);

        /** Its one plain sentence, or null for none. */
        @Nullable
        Message description(@Nonnull String pickId);

        /** What the branch is called. */
        @Nonnull
        Message branchName(@Nonnull TrackAsset track, @Nonnull String branch);

        /** What the trainer at a placement is called, or null when none reads. */
        @Nullable
        Message trainerName(@Nonnull String placement);

        /** What a track is called. */
        @Nonnull
        Message trackName(@Nullable String trackId);

        /** The pick's price beside its points at its next take, as lines; empty when it charges nothing else. */
        @Nonnull
        List<DetailLine> priceLines(@Nonnull String pickId, int taken);

        /**
         * {@link #priceLines(String, int)} with each part ticked met or short against {@code unpaid}, what the player
         * still lacks of it (a node's {@code unpaid}); unticked for null.
         */
        @Nonnull
        default List<DetailLine> priceLines(@Nonnull String pickId, int taken, @Nullable Cost unpaid) {
            return priceLines(pickId, taken);
        }

        /** Is its next take free of any price beside its points? */
        boolean free(@Nonnull String pickId, int taken);

        /**
         * The banner's plate: the track's own composition as written, else its category's (or the track's own when it
         * writes PlateItems) read onto the banner with the track's own pictures in its places ({@link BannerItems}).
         */
        @Nullable
        Plate.Layers plate(@Nonnull TrackAsset track);

        /** The figure for what every point spent gives, summed over {@code spent} points; null for none. */
        @Nullable
        Stat pointsFigure(@Nonnull TrackAsset track, int spent);

        /** The badge for a climb started again {@code prestige} times; null for none. */
        @Nullable
        Pill badge(int prestige);

        /** The time now, in epoch milliseconds: what a "you reached it today" line counts its days from. */
        default long nowMs() {
            return System.currentTimeMillis();
        }

        /**
         * The time zone a day turns over in for such a line: the server's own, since the server never reads a player's
         * locale or zone.
         */
        @Nonnull
        default ZoneId zone() {
            return ZoneId.systemDefault();
        }

        /** What one take of the pick grants (its file's {@code Grants}); empty for none. */
        @Nonnull
        default List<Grant> grants(@Nonnull String pickId) {
            TrackPickAsset asset = asset(pickId);
            return asset == null ? List.of() : asset.grants();
        }

        /**
         * What the pick gives taken {@code rank} times, as lines of name and value ({@link PickNumbers}); here its
         * grants alone, the server's reading adding every data file that answers to it. Empty for nothing.
         */
        @Nonnull
        default List<Message> gives(@Nonnull String pickId, int rank) {
            return TreeGrants.lines(grants(pickId), rank);
        }

        /** What the pick is good for (its {@code Text.GoodForKey}), or null for none. */
        @Nullable
        default Message goodFor(@Nonnull String pickId) {
            TrackPickAsset asset = asset(pickId);
            String key = asset == null ? null : asset.goodForKey();
            return key == null ? null : Msg.key(key);
        }
    }

    /** The server's own reading: the folded files, the trainers' names and the prestige look. */
    static final Lookup LIVE = new Lookup() {
        @Nullable
        @Override
        public TrackPickAsset asset(@Nonnull String pickId) {
            return PickPicture.asset(pickId);
        }

        @Nonnull
        @Override
        public Message pickName(@Nonnull String pickId) {
            return TrackText.pickName(pickId);
        }

        @Nullable
        @Override
        public Message description(@Nonnull String pickId) {
            return TrackText.pickDescription(pickId);
        }

        @Nonnull
        @Override
        public Message branchName(@Nonnull TrackAsset track, @Nonnull String branch) {
            return TrackText.branchName(track, branch);
        }

        @Nullable
        @Override
        public Message trainerName(@Nonnull String placement) {
            return PickTrainers.nameOf(placement);
        }

        @Nonnull
        @Override
        public Message trackName(@Nullable String trackId) {
            Message name = TrackText.nameOf(trackId);
            return name != null ? name : Msg.raw(trackId == null ? "" : trackId);
        }

        @Nonnull
        @Override
        public List<DetailLine> priceLines(@Nonnull String pickId, int taken) {
            return CommerceChips.priceLines(PickService.price(pickId, taken));
        }

        @Nonnull
        @Override
        public List<DetailLine> priceLines(@Nonnull String pickId, int taken, @Nullable Cost unpaid) {
            return CommerceChips.priceLines(PickService.price(pickId, taken), unpaid, null);
        }

        @Override
        public boolean free(@Nonnull String pickId, int taken) {
            return PickService.price(pickId, taken).isFree();
        }

        @Nullable
        @Override
        public Plate.Layers plate(@Nonnull TrackAsset track) {
            TrackCategoryAsset category = TrackCategoryConfig.getInstance().category(track.category());
            String accent = category == null ? null : category.getAccent();
            PlateComposition own = track.plate();
            if (own != null && track.plateItems().isEmpty()) {
                // A Plate of the track's own already pictures the track.
                return ComposedPlate.of(own, accent, BannerPainter.WIDTH, BannerPainter.HEIGHT);
            }
            PlateComposition shown = own != null ? own : category == null ? null : category.plate();
            return ComposedPlate.of(shown, BannerItems.live(track), accent, BannerPainter.WIDTH,
                    BannerPainter.HEIGHT);
        }

        @Nullable
        @Override
        public Stat pointsFigure(@Nonnull TrackAsset track, int spent) {
            return TreeGrants.figure(track.pointsGrants(), spent);
        }

        @Nullable
        @Override
        public Pill badge(int prestige) {
            return TreePages.prestigeBadge(prestige);
        }

        @Nonnull
        @Override
        public List<Message> gives(@Nonnull String pickId, int rank) {
            return PickNumbers.lines(pickId, rank);
        }
    };

    /** The furthest an open-ended track's unlock levels are listed past the best level reached. */
    static final int OPEN_UNLOCK_REACH = 100;

    /**
     * {@code player}'s track {@code trackId} as its page reads it now, or null when the track is unknown or switched off
     * or the player is not live here. World thread.
     */
    @Nullable
    static TrackPageRead read(@Nonnull UUID player, @Nonnull String trackId) {
        TrackDef def = TrackService.def(trackId);
        if (def == null) {
            return null;
        }
        TrackReading reading = TrackService.read(TrackKey.player(player, def.asset().getId()));
        if (reading == null) {
            return null;
        }
        TrackRecord record = reading.record();
        TrackTree.View tree = TrackTree.read(player, def.id());
        Map<String, TrackRecord> records = new HashMap<>();
        records.put(def.id(), record);
        int earned = tree != null ? tree.earned() : PickService.pointsEarned(def, record);
        int spent = tree != null ? tree.spent()
                : TrackPicks.spentOn(def.id(), TrackPicks.pricedIn(def.id()), id -> recordOf(player, id, records));
        List<String> takes = takesFromPool(player, def, records);
        int best = reading.best();
        List<UnlockStep> unlocks = unlocks(player, def, record, best);
        List<TrainerStep> trainers = trainers(def, record.picks());
        Message respecPrice = null;
        boolean offersRespec = TreePagePlan.offersRespec(def);
        int clears = 0;
        if (offersRespec) {
            clears = PickService.respecClears(player, def.id());
            List<DetailLine> price = CommerceChips.priceLines(PickService.respecPrice(player, def.id()));
            respecPrice = price.isEmpty() ? null : price.get(0).text();
        }
        return new TrackPageRead(def, tree, reading.level(), PickService.pickLevel(def, record), best, reading.value(),
                reading.prestige(), earned, spent, Math.max(0, earned - spent), takes, unlocks, trainers,
                PickService.canUndo(player), offersRespec, clears, respecPrice, record.picks().planLeft(),
                record.picks().rememberedTakes().size(), PickService.loadouts(player, def.id()),
                record.reached().at(reading.level()), locks(player, def.id()));
    }

    /**
     * The locks pick generators laid on {@code trackId}'s picks that word a line, each read for {@code player} now
     * (by lower-cased pick id); empty when the player is not live here or no pick carries one.
     */
    @Nonnull
    private static Map<String, List<LockLine>> locks(@Nonnull UUID player, @Nonnull String trackId) {
        Map<String, List<LockLine>> out = new HashMap<>();
        GateQuery query = null;
        for (TrackPicks.PickDef pick : TrackPicks.onTrack(trackId)) {
            for (PickLock lock : pick.locks()) {
                Message line = lock.line();
                if (line == null) {
                    continue;
                }
                if (query == null) {
                    Ref<EntityStore> ref = PlayerAccess.liveRef(player);
                    if (ref == null) {
                        return Map.of();
                    }
                    query = GateQuery.of(FactorContext.about(ref.getStore(), ref));
                }
                out.computeIfAbsent(pick.id(), k -> new ArrayList<>()).add(new LockLine(line, !lock.holds(query)));
            }
        }
        return out;
    }

    /**
     * Every take paid from {@code def}'s points, a pick taken twice listed twice, in the order made: this track's own
     * first ({@code Build.Order}), then each other track's pick priced in these points, in that track's order.
     */
    @Nonnull
    private static List<String> takesFromPool(@Nonnull UUID player, @Nonnull TrackDef def,
            @Nonnull Map<String, TrackRecord> records) {
        List<String> out = new ArrayList<>();
        List<String> otherTracks = new ArrayList<>();
        // The pool index holds exactly the folded picks paysFrom keeps (a folded pick always names its track, so its
        // cost track is never null), so this walks the pool's own picks, not every pick of every track.
        for (TrackPicks.PickDef pick : TrackPicks.pricedIn(def.id())) {
            if (!pick.trackId().equals(def.id()) && !otherTracks.contains(pick.trackId())) {
                otherTracks.add(pick.trackId());
            }
        }
        otherTracks.sort(String::compareTo);
        List<String> tracks = new ArrayList<>();
        tracks.add(def.id());
        tracks.addAll(otherTracks);
        for (String track : tracks) {
            TrackRecord record = recordOf(player, track, records);
            if (record == null) {
                continue;
            }
            for (String step : record.picks().order()) {
                if (PickState.isSlotKey(step)) {
                    continue;
                }
                TrackPicks.PickDef pick = TrackPicks.pick(step);
                if (pick != null && paysFrom(pick.asset(), pick.trackId(), def.id())) {
                    out.add(pick.id());
                }
            }
        }
        return out;
    }

    /** Is {@code pick} (on {@code onTrack}) paid for in {@code pool}'s points? */
    static boolean paysFrom(@Nonnull TrackPickAsset pick, @Nonnull String onTrack, @Nonnull String pool) {
        if (pick.costPoints() <= 0) {
            return false;
        }
        String from = pick.costTrack() == null ? onTrack : TrackKey.normalize(pick.costTrack());
        return pool.equals(from);
    }

    /** Each level every unlock row pays at, up to the cap (or past the best level by {@link #OPEN_UNLOCK_REACH}). */
    @Nonnull
    private static List<UnlockStep> unlocks(@Nonnull UUID player, @Nonnull TrackDef def, @Nonnull TrackRecord record,
            int best) {
        List<UnlockStep> out = new ArrayList<>();
        int cap = def.capLevel();
        int last = cap == Integer.MAX_VALUE ? best + OPEN_UNLOCK_REACH : cap;
        for (TrackAsset.Unlock unlock : def.asset().unlocks()) {
            if (!unlock.namesALevel()) {
                continue;
            }
            // What a level pays as the pass pays it ({Track} filled); a row waiting on an item no pack loads pays
            // nothing until it ships, so the road leaves it out.
            List<RewardSpec> pays = TrackService.unlockShown(def.asset().getId(), unlock);
            if (pays == null) {
                continue;
            }
            String row = unlock.key();
            int paid = record.paidThrough(row);
            List<RewardChip> chips = chips(pays);
            int level = unlock.nextLevelAfter(0);
            int guard = 0;
            while (level != Integer.MAX_VALUE && level <= last && guard++ < 1000) {
                String claim = TrackService.unlockClaimId(def.id(), row, level);
                UnlockState state = level > paid ? UnlockState.AHEAD
                        : held(player, claim) ? UnlockState.WAITING : UnlockState.COLLECTED;
                out.add(new UnlockStep(row, level, claim, state, chips, unlock.nameKey()));
                level = unlock.nextLevelAfter(level);
            }
        }
        return out;
    }

    @Nonnull
    private static List<RewardChip> chips(@Nonnull List<RewardSpec> pays) {
        try {
            return RewardChips.chipsFor(pays, null);
        } catch (Throwable t) {
            return List.of();
        }
    }

    private static boolean held(@Nonnull UUID player, @Nonnull String claimId) {
        try {
            return ClaimStore.shared().holds(player, claimId);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Every pick on the track a trainer teaches now (a trainer's ability, a Technique), by Order then id. */
    @Nonnull
    private static List<TrainerStep> trainers(@Nonnull TrackDef def, @Nonnull PickState state) {
        List<TrainerStep> out = new ArrayList<>();
        for (TrackPicks.PickDef pick : TrackPicks.onTrack(def.id())) {
            List<String> placements = PickSources.trainersOf(pick);
            if (!placements.isEmpty()) {
                out.add(new TrainerStep(pick.id(), pick.asset().opensAt(), state.count(pick.id()) > 0, placements));
            }
        }
        return out;
    }

    @Nullable
    private static TrackRecord recordOf(@Nonnull UUID player, @Nonnull String trackId,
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
