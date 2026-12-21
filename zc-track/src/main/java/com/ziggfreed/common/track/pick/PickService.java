package com.ziggfreed.common.track.pick;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.cast.WorldEvictors;
import com.ziggfreed.common.commerce.fold.CommerceFold;
import com.ziggfreed.common.cost.Cost;
import com.ziggfreed.common.encounter.run.EncounterRuns;
import com.ziggfreed.common.entity.CombatState;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.progress.gate.GateEpochs;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.progress.gate.GateRefusal;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.ServerWideGates;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.track.PickState;
import com.ziggfreed.common.track.TrackDef;
import com.ziggfreed.common.track.TrackDerived;
import com.ziggfreed.common.track.TrackFactors;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.track.TrackReading;
import com.ziggfreed.common.track.TrackRecord;
import com.ziggfreed.common.track.TrackService;
import com.ziggfreed.common.track.TrackStore;
import com.ziggfreed.common.track.TrackStores;
import com.ziggfreed.common.track.asset.PrestigeBuild;
import com.ziggfreed.common.track.asset.SlotRow;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.event.TrackEvents;
import com.ziggfreed.common.track.event.ZigTrackPicksChangedEvent;
import com.ziggfreed.common.track.stance.Stances;
import com.ziggfreed.common.util.SafeLog;

/**
 * The one reader and writer of the picks a player makes on their tracks. Every write ({@link #choose},
 * {@link #take}, an admin's {@link #teach}, {@link #undo}, {@link #respec}, {@link #buyRespec}, {@link #swapLoadout},
 * {@link #respendRemembered}, {@link #spendInOrder}, {@link #holdToLimits}) is the live player's own world thread, keeps the record through
 * the track's store, moves the player's gate epoch (the {@code ziggfreedcommon:track_pick} and
 * {@code ziggfreedcommon:track_branch_spent} readings, Volatility Player), rebuilds the player's grants
 * ({@code TrackDerived.rebuild}) and fires {@code ZigTrackPicksChangedEvent}.
 *
 * <p><b>What is owed is derived, never kept</b> ({@link #waiting}): the slots a pick's groups have opened up to the
 * player's pick level, less the ones made; a free pick bought outright not yet taken as often as it may be; and the
 * points a track has earned and not spent. Nothing is ever parked as a Claim, and the Claims tab lists it through
 * {@code PickClaims}. A pick whose {@code Where} names a trainer that teaches ({@link PickTrainers}) is that trainer
 * page's to offer ({@link #trainerPicks}), so it is never owed here; one whose trainers are all switched off or gone
 * is owed and taken on the track's own page like any other (R608).
 *
 * <p><b>A pick only ever taught</b> ({@code TaughtOnly}) is never owed, never on a trainer's page and never taken
 * ({@link Status#TAUGHT_ONLY}): {@link #teach} gives it (an admin, a one-time move, a {@code Pick} reward), and a
 * respec, a saved build swap and a prestige keep it. <b>A pick in a stance</b> ({@code Stance}) is owned once taken
 * ({@link #count}) and lives only while its face is held ({@link #liveCount}, {@code stance.Stances}); every change of
 * picks frees the held faces it left unowned.
 *
 * <p><b>The pick level</b> ({@link #pickLevel}) is the level slots open up to: the best level ever under a
 * {@code Keep} prestige build (the picks stay, and nothing new opens until the climb passes them), the current
 * climb's under {@code Remember} and {@code Clear} (a re-levelled level offers its slot again, the old pick
 * preselected under {@code Remember}). Points follow it the same way: a track earns its {@code Points.PerLevel} for
 * each level past the first, up to its {@code Points.To}.
 *
 * <p><b>A tree</b> (R736): a pick's {@code Branch} counts its points toward that branch, which a later row's
 * {@code Requires} reads; the picks sharing a {@code Node} are one choice, on one track or across several (R859), so
 * taking one face locks the others ({@link Status#NODE_TAKEN}) until it is undone or its track is respecced.
 *
 * <p><b>Undo</b> (R650): every choice and take can be undone until the page it was made on closes
 * ({@link #closeUndo}), never more than five minutes after, newest first; the server holds that state
 * ({@code PickUndo}), a batch of takes made in one go ({@link #spendInOrder}, {@link #respendRemembered}) as one
 * entry, undone whole. An undo that would leave a pick the player still holds short of what it needed when it was
 * taken (its {@code Requires} or prerequisites) is refused ({@link Status#NEEDED}), so no gate is ever left unmet.
 *
 * <p><b>A respec</b> ({@link #respec}, {@link #buyRespec}) keeps only what a trainer taught (a pick whose
 * {@code Where} names placements, its gate a level that stays met): every pick bought with points, the Mastery row
 * included, is cleared and its points come back to spend again. What a Remember or Clear prestige keeps is the
 * track's {@code Prestige.Resets} group's word, kind by kind (a pick's {@code ResetsAs}, R852, R876,
 * {@link #keptThroughPrestige}; a Keep prestige moves nothing, R895), and governs a prestige alone, where a kept pick
 * stays held by design even when a gate it once met (a branch's points) no longer is: nothing re-gates a pick already
 * held.
 *
 * <p><b>A respec of a kind of pick</b> ({@link #respecKind}, a {@code TrackPickRespecAsset}): every pick of one kind
 * ({@code ResetsAs}) on every track the player climbs is cleared but what was only ever taught and what its
 * {@code Keep} names, each cleared take's price today given back at the respec's {@code Refund} shares (its points
 * whole, as every respec gives points back), the faces of a stance those picks held freed by the settle that follows,
 * at the respec's fee, refused in combat or mid-encounter, and undone whole by one {@link #undo} while its window
 * stays open.
 *
 * <p><b>A price that grows</b>: a pick's {@code Cost.Scaling} grows its {@code Cost.Price} with every take already
 * owned ({@code PickPrices}), read by {@link #price(String, int)}, {@link #takeStatus} and {@link #take}; a pick
 * writing none costs its {@code Price} every take, exactly as before.
 *
 * <p><b>Saved builds</b> (R736): a track's {@code Loadouts.Max} builds, and each further build its
 * {@code Loadouts.Slots} opens on its row ({@code LoadoutSlots}), saved ({@link #saveLoadout}) and swapped
 * ({@link #swapLoadout}) for the track's swap price, never in combat or mid-encounter. A pick a trainer taught, or one
 * with a price, stays in use through every swap and is never saved into a build ({@link #keptInUse}, read off the
 * pick files alone, never the prestige settings). A swap
 * away from the build in use writes the picks in use back over it first, keeping every saved pick that could not be
 * loaded ({@code PickState.Loadout.writtenOver}), so a swap never loses a saved pick; with no build in use it is
 * refused ({@link Status#UNSAVED}) while picks no build holds would be lost, unless the caller forces it. A build is
 * spent again in the order its picks were made, choices and takes interleaved.
 */
public final class PickService {

    /** What a pick, an undo, a respec or a swap did. */
    public enum Status {
        /** Done. */
        DONE,
        /** No such track or pick here (unknown, switched off, or on another track). */
        UNKNOWN,
        /** The player is not live here. */
        NOT_LIVE,
        /** The slot or pick has not opened yet at the player's pick level. */
        NOT_OPEN,
        /** That slot's choice is already made. */
        ALREADY_MADE,
        /** An option asked for is not in the slot's offer. */
        NOT_OFFERED,
        /** The slot takes another number of options. */
        WRONG_COUNT,
        /** The player does not meet the pick's {@code Requires}. */
        LOCKED,
        /** A pick or option the pick needs first has not been taken. */
        NEEDS_PREREQUISITE,
        /** The points it costs are not there. */
        NO_POINTS,
        /** Taking it would spend more of its pool than its {@code SpendCap} allows. */
        SPEND_CAP,
        /** It has been taken as often as it may be. */
        MAXED,
        /** It is taken at a trainer its {@code Where} names, not here. */
        ELSEWHERE,
        /** There is nothing to undo or clear. */
        NOTHING,
        /** Another face of its choice node ({@code Node}) is taken. */
        NODE_TAKEN,
        /** Undoing it would leave a pick still held short of what it needed (a later row on its branch points). */
        NEEDED,
        /** The track keeps no saved builds, or not one by that number. */
        NO_LOADOUT,
        /** The player is in combat. */
        IN_COMBAT,
        /** The player is in an encounter (a boss fight). */
        IN_ENCOUNTER,
        /** The price cannot be paid. */
        CANNOT_PAY,
        /** No saved build is in use and a swap would lose picks no build holds: save them first, or force it. */
        UNSAVED,
        /** The pick is only ever taught ({@code TaughtOnly}): an admin, a one-time move or a reward gives it. */
        TAUGHT_ONLY
    }

    /**
     * One pick owed: a choice slot ({@code slot} set, its offer, the options a Remember prestige preselects there
     * and how many the slot takes) or a free pick bought outright ({@code slot} null).
     */
    public record Owed(@Nonnull String trackId, @Nonnull String pickId, @Nullable String slot, int level,
                       @Nonnull List<String> offer, @Nonnull List<String> preselected, int choose) {

        public Owed {
            offer = List.copyOf(offer);
            preselected = List.copyOf(preselected);
        }

        /** Is it a choice slot rather than a pick bought outright? */
        public boolean isChoice() {
            return slot != null;
        }
    }

    /** What one track owes a player: the picks owed, lowest level first, and the points left to spend there. */
    public record Waiting(@Nonnull String trackId, @Nonnull List<Owed> owed, int pointsLeft) {

        public Waiting {
            owed = List.copyOf(owed);
            pointsLeft = Math.max(0, pointsLeft);
        }

        /** Nothing owed on {@code trackId}. */
        @Nonnull
        public static Waiting none(@Nonnull String trackId) {
            return new Waiting(trackId, List.of(), 0);
        }

        /** How many choices wait: every owed pick, and each point left to spend. */
        public int count() {
            return owed.size() + pointsLeft;
        }

        public boolean isEmpty() {
            return count() == 0;
        }
    }

    /**
     * What a write did, what it was about, and how many picks a respec cleared or a swap or re-spend put back; for
     * {@link Status#CANNOT_PAY}, what the player still lacks of the price ({@code unpaid}, null when it could not be
     * weighed), which is what the refusal says ({@code TrackText.refusal(Result)}).
     */
    public record Result(@Nonnull Status status, @Nullable String trackId, @Nullable String pickId,
                         @Nullable String slot, @Nonnull List<String> options, int count, @Nullable Cost unpaid) {

        public Result {
            options = List.copyOf(options);
        }

        /** A write that answers no price. */
        public Result(@Nonnull Status status, @Nullable String trackId, @Nullable String pickId,
                @Nullable String slot, @Nonnull List<String> options, int count) {
            this(status, trackId, pickId, slot, options, count, null);
        }

        static Result of(@Nonnull Status status) {
            return new Result(status, null, null, null, List.of(), 0);
        }

        /** {@link Status#CANNOT_PAY}: {@code price} could not be charged to the player at {@code ref}. */
        @Nonnull
        static Result cannotPay(@Nonnull Ref<EntityStore> ref, @Nonnull Cost price) {
            return new Result(Status.CANNOT_PAY, null, null, null, List.of(), 0, PickPayments.unpaid(ref, price));
        }

        public boolean done() {
            return status == Status.DONE;
        }

        /**
         * Was this undo ({@link #undo}, done or refused as {@link Status#NEEDED}) of a batch of takes made in one go (a
         * starter build spent, or remembered takes re-spent), given back or kept whole? It names no pick, slot or
         * option then, and {@code count} is the batch's takes.
         */
        public boolean isBatch() {
            return pickId == null && slot == null && options.isEmpty();
        }
    }

    /** One saved build as a page lists it: its number, how many picks it holds, and whether it is in use. */
    public record LoadoutView(int slot, int picks, boolean active) {

        /** Is anything saved there? */
        public boolean saved() {
            return picks > 0;
        }
    }

    /**
     * One saved build a row of the track numbers that is not open to the player yet ({@code LoadoutSlots.closed}): its
     * number, how many picks they saved there while it was open (kept, and back the moment it opens again), the key
     * pick that opens it (lower-cased, null for a row opening on its {@code Requires} alone), the row's
     * {@code HintKey} (null for none) and where that key is got now ({@link PickSources}, none for no key).
     */
    public record LockedLoadout(int slot, int picks, @Nullable String keyPick, @Nullable String hintKey,
                                @Nonnull PickSources sources) {

        /** A build whose key's sources are not read. */
        public LockedLoadout(int slot, int picks, @Nullable String keyPick, @Nullable String hintKey) {
            this(slot, picks, keyPick, hintKey, PickSources.NONE);
        }
    }

    /**
     * A track's saved builds for one player: how many it keeps, the one in use (0 for none), each open slot, and the
     * builds its rows number that are not open to them yet ({@code locked}, ascending).
     */
    public record Loadouts(@Nonnull String trackId, int max, int active, @Nonnull List<LoadoutView> slots,
                           @Nonnull List<LockedLoadout> locked) {

        public Loadouts {
            slots = List.copyOf(slots);
            locked = List.copyOf(locked);
        }

        /** No saved builds on {@code trackId}. */
        @Nonnull
        public static Loadouts none(@Nonnull String trackId) {
            return new Loadouts(trackId, 0, 0, List.of(), List.of());
        }
    }

    /**
     * One pick a trainer's page offers a player ({@link #trainerPicks}): the pick and its track, the level it opens
     * at and the player's pick level there, the points one take costs and the track they come from (0 and null for a
     * free pick), how many times it was taken and may be ({@link Integer#MAX_VALUE} for no limit), and what a take
     * at that trainer would answer now: {@link Status#DONE} when it can be learned, {@link Status#MAXED} once learned
     * as often as it may be.
     */
    public record TrainerPick(@Nonnull String trackId, @Nonnull String pickId, int opensAt, int level,
                              int costPoints, @Nullable String costTrack, int taken, int max,
                              @Nonnull Status status) {

        /** Has it been learned as often as it may be? */
        public boolean learned() {
            return status == Status.MAXED;
        }
    }

    /** One live climb read for a write: its track, key, store, record and the player's entity. */
    private record Climb(@Nonnull TrackDef def, @Nonnull TrackKey key, @Nonnull TrackStore store,
                         @Nonnull TrackRecord record, @Nonnull Ref<EntityStore> ref) {

        /** This climb holding {@code next} instead (after a write that kept it). */
        @Nonnull
        Climb with(@Nonnull TrackRecord next) {
            return new Climb(def, key, store, next, ref);
        }
    }

    private PickService() {
    }

    // ==================== reads ====================

    /**
     * The level {@code record}'s slots open up to on {@code def}: its best level ever under a {@code Keep}
     * prestige build, else its current climb's level.
     */
    public static int pickLevel(@Nonnull TrackDef def, @Nonnull TrackRecord record) {
        return def.prestigeBuild() == PrestigeBuild.KEEP ? def.best(record) : def.level(record);
    }

    /**
     * The points {@code record} has earned on {@code def}: its {@code Points.PerLevel} each level past the first, up
     * to its {@code Points.To}.
     */
    public static int pointsEarned(@Nonnull TrackDef def, @Nonnull TrackRecord record) {
        int level = Math.min(pickLevel(def, record), def.asset().pointsTo());
        long earned = (long) def.asset().pointsPerLevel() * Math.max(0, level - 1);
        return (int) Math.min(Integer.MAX_VALUE, earned);
    }

    /** What {@code player} owes themselves on {@code trackId}. Their world thread; nothing owed when not live. */
    @Nonnull
    public static Waiting waiting(@Nonnull UUID player, @Nullable String trackId) {
        Climb climb = climb(player, trackId);
        if (climb == null) {
            return Waiting.none(TrackKey.normalize(trackId));
        }
        String id = climb.def().id();
        int level = pickLevel(climb.def(), climb.record());
        GateQuery query = queryOf(climb.ref());
        PickState state = climb.record().picks();
        Map<String, TrackRecord> records = new HashMap<>();
        records.put(id, climb.record());
        List<Owed> owed = new ArrayList<>();
        Function<String, PickState> elsewhere = statesOf(player, records);
        for (TrackPicks.PickDef pick : TrackPicks.onTrack(id)) {
            if (pick.asset().taughtOnly() || !PickTrainers.of(pick.asset()).isEmpty()
                    || open(pick, state, level, query, elsewhere) != Status.DONE) {
                continue;
            }
            boolean costed = pick.asset().costPoints() > 0;
            if (costed && costStatus(player, pick, records) != Status.DONE) {
                continue;
            }
            if (pick.isChoice()) {
                for (TrackPicks.GroupDef group : pick.groups()) {
                    for (int at : group.levels(level)) {
                        String slot = pick.slotKey(group, at);
                        if (!state.chosen(slot).isEmpty()) {
                            continue;
                        }
                        List<String> offer = group.offerAt(at);
                        if (offer.isEmpty()) {
                            continue;
                        }
                        List<String> preselected = new ArrayList<>(state.rememberedAt(slot));
                        preselected.retainAll(offer);
                        owed.add(new Owed(id, pick.id(), slot, at, offer, preselected,
                                Math.min(group.choose(), offer.size())));
                    }
                }
            } else if (!costed && pick.asset().price() == null && pick.asset().repeatMax() != Integer.MAX_VALUE
                    && state.takesOf(pick.id()) < pick.asset().repeatMax()) {
                // A free pick with no limit is always there to take, so it is never owed; a priced one is bought,
                // never owed.
                owed.add(new Owed(id, pick.id(), null, pick.asset().opensAt(), List.of(), List.of(), 1));
            }
        }
        owed.sort(Comparator.comparingInt(Owed::level).thenComparing(Owed::pickId)
                .thenComparing(o -> o.slot() == null ? "" : o.slot()));
        int points = 0;
        if (climb.def().asset().pointsPerLevel() > 0 && pricedHere(id)) {
            points = pointsEarned(climb.def(), climb.record()) - spentOn(player, id, records);
        }
        return new Waiting(id, owed, points);
    }

    /** What {@code player} owes themselves on every usable track that carries a pick, empty ones left out. */
    @Nonnull
    public static List<Waiting> waiting(@Nonnull UUID player) {
        List<Waiting> out = new ArrayList<>();
        if (!TrackPicks.any()) {
            return out;
        }
        for (TrackDef def : TrackService.defs()) {
            if (TrackPicks.onTrack(def.id()).isEmpty() && !pricedHere(def.id())) {
                continue;
            }
            Waiting waiting = waiting(player, def.id());
            if (!waiting.isEmpty()) {
                out.add(waiting);
            }
        }
        return out;
    }

    /**
     * How many times {@code player} took the pick or option {@code id} on {@code trackId}, owned for good (a pick in a
     * stance counted whether its face is held or not); 0 when not live. {@link #liveCount} counts only what lives.
     */
    public static int count(@Nonnull UUID player, @Nullable String trackId, @Nullable String id) {
        TrackReading reading = trackId == null ? null : TrackService.read(TrackKey.player(player, trackId));
        return reading == null ? 0 : reading.record().picks().count(id);
    }

    /**
     * Does {@code player} hold the pick {@code pickId}, bought outright on {@code trackId}, as often as it may be taken,
     * so a teach of it gives nothing ({@link #teach} answers {@link Status#MAXED}): what a shop asks before it sells a
     * Pick reward. False for a pick that is none, a choice, or a player not live.
     */
    public static boolean held(@Nonnull UUID player, @Nullable String trackId, @Nullable String pickId) {
        TrackPicks.PickDef pick = TrackPicks.pick(pickId);
        TrackReading reading = trackId == null ? null : TrackService.read(TrackKey.player(player, trackId));
        if (pick == null || pick.isChoice() || reading == null || !pick.trackId().equals(reading.def().id())) {
            return false;
        }
        return reading.record().picks().takesOf(pick.id()) >= pick.asset().repeatMax();
    }

    /**
     * How many times {@code player} took the pick or option {@code id} on {@code trackId} counting only what lives
     * ({@code TrackPicks.liveCount}): exactly {@link #count} for a pick in no stance, and for one in a stance its
     * count while its face is held, else 0. What {@code ziggfreedcommon:track_pick} reads, and what a talent's proc,
     * ability change or form should open on. 0 when not live. Their world thread.
     */
    public static int liveCount(@Nonnull UUID player, @Nullable String trackId, @Nullable String id) {
        TrackReading reading = trackId == null ? null : TrackService.read(TrackKey.player(player, trackId));
        return reading == null ? 0 : TrackPicks.liveCount(TrackPicks.onTrack(reading.def().id()),
                reading.record().picks(), id, Stances.counts(player));
    }

    /**
     * The points {@code player} counts as spent in the branch {@code branch} of {@code trackId}'s tree (what a row's
     * {@code ziggfreedcommon:track_branch_spent} gate reads: a node shut for everyone counted taken, up to the points
     * the player has earned there, {@link TrackPicks#branchSpent(Collection, PickState, String, Predicate, int)}); 0
     * when not live.
     */
    public static int branchSpent(@Nonnull UUID player, @Nullable String trackId, @Nullable String branch) {
        TrackReading reading = trackId == null ? null : TrackService.read(TrackKey.player(player, trackId));
        Ref<EntityStore> ref = PlayerAccess.liveRef(player);
        return reading == null ? 0 : branchSpent(reading.def(), reading.record(), branch,
                ref == null ? null : queryOf(ref));
    }

    /**
     * The points {@code record} counts as spent in the branch {@code branch} of {@code def}'s tree for {@code query}'s
     * player: what was paid there, and each node no player on this server can take counted taken for the rows above
     * it, never for more than the points {@code record} has earned on the track ({@link #pointsEarned}, spent or not)
     * and not paid in the branch, so with them the branch never counts more than was earned.
     * The one reading of a branch's points: the {@code track_branch_spent} gate, the tree page and this service's own
     * read all ask it.
     */
    public static int branchSpent(@Nonnull TrackDef def, @Nonnull TrackRecord record, @Nullable String branch,
            @Nullable GateQuery query) {
        return TrackPicks.branchSpent(TrackPicks.onTrack(def.id()), record.picks(), branch, shutForEveryone(query),
                pointsEarned(def, record));
    }

    /**
     * Is {@code pick} shut for every player on this server by its own {@code Requires}, whatever they do: the part of
     * it that reads the same for everyone (a feature the server lacks, a mod not installed: zc-core's
     * {@code ServerWideGates}) is unmet for {@code query}? Such a pick shows locked with its reason, takes no points,
     * a walk passes it over, and its branch counts it as taken for the rows above it ({@link #branchSpent}). A pick
     * shut only for the player's own reasons (a level, a quest, a task, branch points, an either-or) is never one.
     * False without a query.
     */
    public static boolean shutForEveryone(@Nonnull TrackPicks.PickDef pick, @Nullable GateQuery query) {
        return query != null && ServerWideGates.shuts(pick.asset().liveRequires(), query);
    }

    /** {@link #shutForEveryone(TrackPicks.PickDef, GateQuery)} for one question, the predicate a branch reading takes. */
    @Nonnull
    public static Predicate<TrackPicks.PickDef> shutForEveryone(@Nullable GateQuery query) {
        return query == null ? pick -> false : pick -> shutForEveryone(pick, query);
    }

    /**
     * The starter build of {@code trackId}: pick ids in the order they are spent, a repeat for each further rank
     * ({@code Starter}). Read by a one-time claim of points earned before the tree existed (R727) and by a trainer's
     * suggested build, each spending it through {@link #spendInOrder}; empty for none or no such track.
     */
    @Nonnull
    public static List<String> starter(@Nullable String trackId) {
        TrackDef def = TrackService.def(trackId);
        return def == null ? List.of() : def.asset().starter();
    }

    /**
     * The takes of {@code trackId}'s suggested build ({@link #starter}) {@code player} has not made yet, in its order,
     * read off the build's first {@code maxPoints} points: each pick's first takes stand for the ranks the player
     * already holds, so a build half made is finished from where it stands, never taken again on top, and the read
     * stops at the first take that would carry the build past {@code maxPoints} points, every take's points counted
     * whether it is held or not ({@code Cost.Points}; a pick not loaded counts none). So spending what this answers
     * ({@link #spendInOrder}) never spends past the build's first {@code maxPoints} points, and spending it twice
     * spends nothing the second time: what a one-time claim of points earned before the tree existed spends (R727),
     * {@link Integer#MAX_VALUE} for the whole build (a trainer's suggested build). Empty for a track with no suggested
     * build, or {@code maxPoints} below 1. Their world thread.
     */
    @Nonnull
    public static List<String> starterLeft(@Nonnull UUID player, @Nullable String trackId, int maxPoints) {
        List<String> starter = starter(trackId);
        if (starter.isEmpty()) {
            return List.of();
        }
        return starterLeft(starter, id -> count(player, trackId, id), PickService::pointsOf, maxPoints);
    }

    /**
     * {@link #starterLeft(UUID, String, int)} over the build {@code starter}, the ranks held of each pick
     * ({@code held}) and the points one take of each costs ({@code cost}), each asked once a pick. Pure.
     */
    @Nonnull
    static List<String> starterLeft(@Nonnull List<String> starter, @Nonnull ToIntFunction<String> held,
            @Nonnull ToIntFunction<String> cost, int maxPoints) {
        if (starter.isEmpty() || maxPoints < 1) {
            return List.of();
        }
        Map<String, Integer> ranks = new HashMap<>();
        Map<String, Integer> named = new HashMap<>();
        Map<String, Integer> prices = new HashMap<>();
        List<String> left = new ArrayList<>();
        long points = 0L;
        for (String pickId : starter) {
            String id = TrackKey.normalize(pickId);
            points += Math.max(0, prices.computeIfAbsent(id, cost::applyAsInt));
            if (points > maxPoints) {
                break;
            }
            int has = ranks.computeIfAbsent(id, held::applyAsInt);
            if (named.merge(id, 1, Integer::sum) > has) {
                left.add(pickId);
            }
        }
        return List.copyOf(left);
    }

    /** The points one take of the pick {@code pickId} costs ({@code Cost.Points}); 0 for one not loaded. */
    private static int pointsOf(@Nullable String pickId) {
        TrackPicks.PickDef pick = TrackPicks.pick(pickId);
        return pick == null ? 0 : pick.asset().costPoints();
    }

    /** The takes a Remember prestige put aside on {@code trackId}, in the order they are re-spent; empty when none. */
    @Nonnull
    public static List<String> rememberedTakes(@Nonnull UUID player, @Nullable String trackId) {
        TrackReading reading = trackId == null ? null : TrackService.read(TrackKey.player(player, trackId));
        return reading == null ? List.of() : reading.record().picks().rememberedTakes();
    }

    /**
     * {@code player}'s saved builds on {@code trackId}: every build open to them ({@code Loadouts.Max}, and each further
     * one whose {@code Loadouts.Slots} row is open), ascending, {@code max} how many that is; none when the track keeps
     * none or they are not live. A build saved in a slot that has closed is kept, out of the list until it opens again;
     * each further build not open yet is listed apart ({@code locked}), with what was saved there and its row's key and
     * line, so a page can say it exists and how it opens.
     */
    @Nonnull
    public static Loadouts loadouts(@Nonnull UUID player, @Nullable String trackId) {
        TrackReading reading = trackId == null ? null : TrackService.read(TrackKey.player(player, trackId));
        if (reading == null) {
            return Loadouts.none(TrackKey.normalize(trackId));
        }
        List<Integer> open = openLoadouts(player, reading.def());
        PickState state = reading.record().picks();
        List<LoadoutView> slots = new ArrayList<>();
        for (int slot : open) {
            slots.add(new LoadoutView(slot, state.loadout(slot).size(), state.activeLoadout() == slot));
        }
        List<LockedLoadout> locked = new ArrayList<>();
        for (LoadoutSlots.Closed closed : closedLoadouts(player, reading.def())) {
            String key = closed.row().pick(reading.def().id());
            locked.add(new LockedLoadout(closed.slot(), state.loadout(closed.slot()).size(), key,
                    closed.row().hintKey(), key == null ? PickSources.NONE : PickSources.of(player, key)));
        }
        return new Loadouts(reading.def().id(), open.size(),
                open.contains(state.activeLoadout()) ? state.activeLoadout() : 0, slots, locked);
    }

    /**
     * The saved builds open to {@code player} on {@code def}, ascending ({@link LoadoutSlots#open}): 1 to its
     * {@code Loadouts.Max}, then each {@code Loadouts.Slots} row past it that is open, its key pick owned on any track
     * and its {@code Requires} met (unmet while the player is not live). A track writing no rows asks nothing.
     */
    @Nonnull
    private static List<Integer> openLoadouts(@Nonnull UUID player, @Nonnull TrackDef def) {
        List<SlotRow> rows = def.loadoutRows();
        if (rows.isEmpty()) {
            return LoadoutSlots.open(def.loadoutsMax(), rows, def.id(), id -> false, spec -> false);
        }
        Ref<EntityStore> ref = PlayerAccess.liveRef(player);
        return LoadoutSlots.open(def.loadoutsMax(), rows, def.id(), ownership(player),
                ref == null ? spec -> false : passer(ref));
    }

    /**
     * The further builds {@code def}'s rows number that are not open to {@code player} ({@link LoadoutSlots#closed}),
     * ascending, a build nothing on this server can open left out ({@link #reachable}). None for a track writing no
     * rows.
     */
    @Nonnull
    private static List<LoadoutSlots.Closed> closedLoadouts(@Nonnull UUID player, @Nonnull TrackDef def) {
        List<SlotRow> rows = def.loadoutRows();
        if (rows.isEmpty()) {
            return List.of();
        }
        Ref<EntityStore> ref = PlayerAccess.liveRef(player);
        GateQuery query = ref == null ? null : queryOf(ref);
        return LoadoutSlots.closed(def.loadoutsMax(), rows, def.id(), ownership(player),
                ref == null ? spec -> false : passer(ref), row -> reachable(row, def.id(), query));
    }

    /**
     * Can anything on this server still open {@code row} on {@code trackId} for {@code query}'s player (null for none
     * live: no lock is asked)? Not while its own {@code Requires} is shut for everyone ({@code ServerWideGates}), nor,
     * for a row with a key, while that key is got nowhere here ({@link PickSources}: a trainer, a shop on sale, a quest
     * on offer or the pick's own page): the one rule every locked saved build is shown by.
     */
    static boolean reachable(@Nonnull SlotRow row, @Nonnull String trackId, @Nullable GateQuery query) {
        if (query != null && ServerWideGates.shuts(row.requires(), query)) {
            return false;
        }
        String key = row.pick(trackId);
        return key == null || PickSources.of(key, query).any();
    }

    /**
     * What starts a content text word naming a saved build by its number ({@link #buildWord}):
     * {@code "@build:<Pick id>"} reads the lowest saved build that key opens, {@code "@build:<Pick id>.Last"} the
     * highest. A shop offer, a key's own name and a Claim selling a build say which one this way, read off the track's
     * {@code Loadouts} ({@code Max} and the order of its {@code Slots}), so a change of either renames them all and no
     * text spells a position.
     */
    public static final String BUILD_WORD = "@build:";

    /** What ends a {@link #BUILD_WORD} reading the highest build its key opens. */
    private static final String LAST_BUILD = ".Last";

    /**
     * The saved build the key pick a {@link #BUILD_WORD} names ({@code word}, past the prefix) opens on the key's own
     * track, a typed number ({@link LoadoutSlots#openedBy}); null for a pick that is none, a track that is not usable or
     * a key no row names, which the word's registry reads as nothing ({@code ContentArgs.unanswered}).
     */
    @Nullable
    public static Object buildWord(@Nonnull String word) {
        String text = word.trim();
        boolean last = text.length() > LAST_BUILD.length()
                && text.regionMatches(true, text.length() - LAST_BUILD.length(), LAST_BUILD, 0, LAST_BUILD.length());
        String id = last ? text.substring(0, text.length() - LAST_BUILD.length()) : text;
        TrackPicks.PickDef key = TrackPicks.pick(id);
        TrackDef def = key == null ? null : TrackService.def(key.trackId());
        if (def == null) {
            return null;
        }
        List<Integer> builds = LoadoutSlots.openedBy(def.loadoutsMax(), def.loadoutRows(), def.id(), id);
        if (builds.isEmpty()) {
            return null;
        }
        return Long.valueOf(last ? builds.get(builds.size() - 1) : builds.get(0));
    }

    /** Is the saved build {@code slot} open to {@code player} on {@code def} ({@link #openLoadouts})? */
    private static boolean loadoutOpen(@Nonnull UUID player, @Nonnull TrackDef def, int slot) {
        List<SlotRow> rows = def.loadoutRows();
        if (rows.isEmpty() || slot <= def.loadoutsMax()) {
            return LoadoutSlots.isOpen(slot, def.loadoutsMax(), rows, def.id(), id -> false, spec -> false);
        }
        Ref<EntityStore> ref = PlayerAccess.liveRef(player);
        return LoadoutSlots.isOpen(slot, def.loadoutsMax(), rows, def.id(), ownership(player),
                ref == null ? spec -> false : passer(ref));
    }

    /**
     * Does {@code player} own a pick (by id, any case): taken at least once on its own track, a pick the fold does not
     * know never? Asked once a pick for the predicate's life (one read's): what a slot row's key ({@link SlotRow#opens})
     * asks, a stance's slots and a track's further saved builds alike.
     */
    @Nonnull
    public static Predicate<String> ownership(@Nullable UUID player) {
        Map<String, Boolean> asked = new HashMap<>();
        return pickId -> {
            String id = TrackKey.normalize(pickId);
            if (player == null || id.isEmpty()) {
                return false;
            }
            return asked.computeIfAbsent(id, key -> {
                TrackPicks.PickDef pick = TrackPicks.pick(key);
                return pick != null && count(player, pick.trackId(), key) > 0;
            });
        };
    }

    /**
     * How many takes {@code player} owns, on every track they climb, of every pick or option whose id matches
     * {@code pattern} (any case, {@code *} matching any run of characters, {@code Your_*_Rank}): the sum of
     * {@code ziggfreedcommon:track_pick_owned} over each such id ({@link TrackPicks#takenMatching}), what
     * {@code ziggfreedcommon:track_picks_taken} reads. 0 for a blank pattern or a player not live. World thread.
     */
    public static int takenMatching(@Nonnull UUID player, @Nullable String pattern) {
        if (pattern == null || pattern.isBlank()) {
            return 0;
        }
        long total = 0L;
        for (TrackDef def : TrackService.defs()) {
            if (def.asset().isDerived()) {
                continue;
            }
            TrackReading reading = TrackService.read(TrackKey.player(player, def.id()));
            if (reading != null) {
                total += TrackPicks.takenMatching(reading.record().picks(), pattern);
            }
        }
        return (int) Math.min(Integer.MAX_VALUE, total);
    }

    /**
     * Every pick bought outright whose {@code Where} names {@code placement}, as {@code player} meets it now: what that
     * trainer's page lists, track by track in the tracks' order and each track's picks in theirs. Each one's status is
     * what a take there would answer ({@link #take} with that placement), read without writing, a pick learned as
     * often as it may be reading {@link Status#MAXED} first. A choice whose {@code Where} names the placement is left
     * out: a trainer's page takes picks bought outright, and a choice's slots are made on the track's own page. A
     * track the player is not live on lists its picks as {@link Status#NOT_LIVE}. World thread.
     */
    @Nonnull
    public static List<TrainerPick> trainerPicks(@Nonnull UUID player, @Nullable String placement) {
        String at = TrackKey.normalize(placement);
        List<TrainerPick> out = new ArrayList<>();
        if (at.isEmpty() || !TrackPicks.any()) {
            return out;
        }
        for (TrackDef def : TrackService.defs()) {
            List<TrackPicks.PickDef> taught = new ArrayList<>();
            for (TrackPicks.PickDef pick : TrackPicks.onTrack(def.id())) {
                if (!pick.isChoice() && !pick.asset().taughtOnly() && PickTrainers.namesAt(pick.asset(), at)) {
                    taught.add(pick);
                }
            }
            if (taught.isEmpty()) {
                continue;
            }
            Climb climb = climb(player, def.id());
            GateQuery query = climb == null ? null : queryOf(climb.ref());
            for (TrackPicks.PickDef pick : taught) {
                out.add(trainerPick(player, climb, query, pick, at));
            }
        }
        return out;
    }

    /** {@code pick} as the trainer page at {@code placement} reads it for {@code player}. */
    @Nonnull
    private static TrainerPick trainerPick(@Nonnull UUID player, @Nullable Climb climb, @Nullable GateQuery query,
            @Nonnull TrackPicks.PickDef pick, @Nonnull String placement) {
        TrackPickAsset asset = pick.asset();
        int max = asset.repeatMax();
        int cost = asset.costPoints();
        String costTrack = cost > 0 ? TrackKey.normalize(asset.costTrack()) : null;
        if (climb == null) {
            return new TrainerPick(pick.trackId(), pick.id(), asset.opensAt(), 0, cost, costTrack, 0, max,
                    Status.NOT_LIVE);
        }
        int taken = climb.record().picks().takesOf(pick.id());
        Status status = takeStatus(player, climb, pick, placement, query);
        return new TrainerPick(pick.trackId(), pick.id(), asset.opensAt(), pickLevel(climb.def(), climb.record()),
                cost, costTrack, taken, max, status);
    }

    /**
     * How many of {@code player}'s picks on {@code trackId} a respec would clear (every pick but what a trainer
     * taught): what a respec offer says before it charges, 0 when there is nothing to clear or the player is not
     * live. World thread.
     */
    public static int respecClears(@Nonnull UUID player, @Nullable String trackId) {
        Climb climb = climb(player, trackId);
        if (climb == null) {
            return 0;
        }
        PickState state = climb.record().picks();
        return Math.max(0, state.size() - respecced(climb.def(), state).size());
    }

    /** Can {@code player} undo a pick right now? */
    public static boolean canUndo(@Nonnull UUID player) {
        return PickUndo.any(player, System.currentTimeMillis());
    }

    /** The most minutes a pick stays undoable after it was made (its page closing ends it sooner). */
    public static long undoWindowMinutes() {
        return PickUndo.WINDOW_MS / 60_000L;
    }

    /**
     * Which of {@code def}'s picks a prestige leaves be, whatever the track's Build says (R641, R852): a pick whose kind
     * ({@code ResetsAs}, else a trainer's or the tree's own) the track's {@code Prestige.Resets} says a prestige keeps
     * (by default the Mastery row, what a trainer taught and learned abilities, R876), and one the fold does not know
     * on this track (switched off or gone, so nothing is lost while it cannot be read). Takes a pick id in any case.
     * A respec reads {@link #taughtByTrainer} instead, and a saved build {@link #keptInUse}.
     */
    @Nonnull
    public static Predicate<String> keptThroughPrestige(@Nonnull TrackDef def) {
        TrackAsset track = def.asset();
        return byPick(def, pick -> pick.asset().taughtOnly() || !track.prestigeResets(pick.asset().resetsAs()));
    }

    /**
     * Which of {@code def}'s picks stay in use through every swap of a saved build and are never saved into one: what
     * a trainer taught (its {@code Where} names placements, learned at the trainer and never re-spent by a swap), a
     * pick with a {@code Cost.Price} (bought, and a swap's walk never charges), and one the fold does not know on this
     * track. Read off the pick files alone, never the track's prestige settings: what a prestige resets shapes a
     * prestige, never a saved build. Takes a pick id in any case.
     */
    @Nonnull
    public static Predicate<String> keptInUse(@Nonnull TrackDef def) {
        return byPick(def, pick -> staysInUse(pick.asset()));
    }

    /** Does {@code pick} stay in use through every swap: taught at a trainer, priced, or only ever taught? */
    static boolean staysInUse(@Nonnull TrackPickAsset pick) {
        return !pick.placements().isEmpty() || pick.price() != null || pick.taughtOnly();
    }

    /**
     * Which of {@code def}'s picks a respec leaves be, read off the folded pick files: a pick a trainer taught (its
     * {@code Where} names placements, its gate a level that stays met), one only ever taught ({@code TaughtOnly}: a
     * player can never take it back), and one the fold does not know on this track (switched off or gone, so nothing
     * is lost while it cannot be read). Every other pick, the Mastery row included, is cleared by a respec. Takes a
     * pick id in any case.
     */
    @Nonnull
    public static Predicate<String> taughtByTrainer(@Nonnull TrackDef def) {
        return byPick(def, pick -> !pick.asset().placements().isEmpty() || pick.asset().taughtOnly());
    }

    /**
     * Per pick id on {@code def} (any case), the other faces of its choice node ({@code PickDef.otherFaces}): what a
     * swap's write-back reads, so a face taken since stands in the saved face's place. None for a pick in no node or
     * one the fold does not know on this track.
     */
    @Nonnull
    private static Function<String, List<String>> facesOn(@Nonnull TrackDef def) {
        Map<String, List<String>> faces = new HashMap<>();
        for (TrackPicks.PickDef pick : TrackPicks.onTrack(def.id())) {
            faces.put(pick.id(), pick.otherFaces());
        }
        return pickId -> faces.getOrDefault(TrackKey.normalize(pickId), List.of());
    }

    /** What {@code answer} says of each pick on {@code def}, by id in any case; true for one the fold does not know. */
    @Nonnull
    private static Predicate<String> byPick(@Nonnull TrackDef def,
            @Nonnull Predicate<TrackPicks.PickDef> answer) {
        Map<String, Boolean> known = new HashMap<>();
        for (TrackPicks.PickDef pick : TrackPicks.onTrack(def.id())) {
            known.put(pick.id(), answer.test(pick));
        }
        return pickId -> known.getOrDefault(TrackKey.normalize(pickId), Boolean.TRUE);
    }

    // ==================== writes ====================

    /**
     * Make the choice at {@code slot} ({@code <pick>/<group>/<level>}) on {@code trackId}: {@code options}, as many
     * as the slot takes, all from its offer. {@code placement} is the trainer the page belongs to (null for the
     * track's own page). World thread.
     */
    @Nonnull
    public static Result choose(@Nonnull UUID player, @Nullable String trackId, @Nullable String slot,
            @Nonnull List<String> options, @Nullable String placement) {
        if (TrackService.def(trackId) == null) {
            return Result.of(Status.UNKNOWN);
        }
        Climb climb = climb(player, trackId);
        if (climb == null) {
            return Result.of(Status.NOT_LIVE);
        }
        TrackPicks.Slot parts = TrackPicks.slot(slot);
        List<String> wanted = normalized(options);
        Status status = chooseStatus(player, climb, parts, wanted, placement, queryOf(climb.ref()));
        if (status != Status.DONE) {
            return Result.of(status);
        }
        TrackPicks.PickDef pick = TrackPicks.pick(parts.pickId());
        String key = pick.slotKey(pick.group(parts.groupKey()), parts.level());
        PickState state = climb.record().picks();
        List<String> remembered = state.rememberedAt(key);
        if (!climb.store().put(climb.key(), climb.record().withPicks(state.withChoice(key, wanted)))) {
            return Result.of(Status.NOT_LIVE);
        }
        PickUndo.record(player, new PickUndo.Entry(climb.def().id(), pick.id(), key, wanted, remembered,
                System.currentTimeMillis()));
        changed(player, climb, ZigTrackPicksChangedEvent.Change.CHOSEN, pick.id(), key, wanted);
        return new Result(Status.DONE, climb.def().id(), pick.id(), key, wanted, 1);
    }

    /**
     * Take the pick bought outright {@code pickId} on {@code trackId} once more, paying its {@code Cost}: its points,
     * and its {@code Cost.Price} (grown for the takes already owned when it writes {@code Cost.Scaling}) charged through
     * the library's one price ({@link Status#CANNOT_PAY} when it cannot be
     * paid, nothing taken), given back if the take cannot be kept or is undone. A rank of it a Remember prestige set
     * aside is held again, so the take leaves what is remembered (the oldest such take; an undo puts it back at the
     * head). {@code placement} is the trainer the page belongs to (null for the track's own page). World thread.
     */
    @Nonnull
    public static Result take(@Nonnull UUID player, @Nullable String trackId, @Nullable String pickId,
            @Nullable String placement) {
        if (TrackService.def(trackId) == null) {
            return Result.of(Status.UNKNOWN);
        }
        Climb climb = climb(player, trackId);
        if (climb == null) {
            return Result.of(Status.NOT_LIVE);
        }
        TrackPicks.PickDef pick = TrackPicks.pick(pickId);
        Status status = takeStatus(player, climb, pick, placement, queryOf(climb.ref()));
        if (status != Status.DONE) {
            return Result.of(status);
        }
        PickState state = climb.record().picks();
        Cost price = priceOf(pick, state.takesOf(pick.id()));
        PickPayments.Paid paid = PickPayments.charge(climb.ref(), price, "the pick " + pick.id());
        if (paid == null) {
            return Result.cannotPay(climb.ref(), price);
        }
        PickState next = state.withTakes(pick.id(), 1).withoutRememberedTake(pick.id());
        // A rank a prestige put aside, bought again, leaves what is remembered; its undo puts it back at the head.
        List<String> remembered = next.rememberedTakes().size() < state.rememberedTakes().size()
                ? List.of(pick.id()) : List.of();
        if (!climb.store().put(climb.key(), climb.record().withPicks(next))) {
            paid.refund();
            return Result.of(Status.NOT_LIVE);
        }
        PickUndo.record(player, new PickUndo.Entry(climb.def().id(), pick.id(), null, List.of(), remembered,
                System.currentTimeMillis(), List.of(), paid));
        changed(player, climb, ZigTrackPicksChangedEvent.Change.TAKEN, pick.id(), null, List.of());
        return new Result(Status.DONE, climb.def().id(), pick.id(), null, List.of(), 1);
    }

    /**
     * An admin's teach: take the pick bought outright {@code pickId} on {@code trackId} for {@code player} once more,
     * by every rule {@link #take} obeys (its rank, its choice node, its {@code Requires}, its prerequisites, its
     * points) but two: the level it opens at and where it is taught, so an admin hands a player a pick their level
     * has not reached, wherever they stand (a trainer's pick included); its {@code Cost.Price} is never charged.
     * Kept, the epoch moved, the grants rebuilt and
     * {@code ZigTrackPicksChangedEvent} fired ({@code TAKEN}) as a take is; it leaves no undo, since the player made no
     * pick to take back. Only an admin's path calls it, or a consumer's one-time update restoring what a player had
     * already learned in its older system as the picks that stand for it now (never a reward); never a player's page.
     * World thread.
     */
    @Nonnull
    public static Result teach(@Nonnull UUID player, @Nullable String trackId, @Nullable String pickId) {
        if (TrackService.def(trackId) == null) {
            return Result.of(Status.UNKNOWN);
        }
        Climb climb = climb(player, trackId);
        if (climb == null) {
            return Result.of(Status.NOT_LIVE);
        }
        TrackPicks.PickDef pick = TrackPicks.pick(pickId);
        Status status = takeStatus(player, climb.def(), climb.record(), pick, null, queryOf(climb.ref()),
                new HashMap<>(), true);
        if (status != Status.DONE) {
            return Result.of(status);
        }
        PickState state = climb.record().picks();
        PickState next = state.withTakes(pick.id(), 1).withoutRememberedTake(pick.id());
        if (!climb.store().put(climb.key(), climb.record().withPicks(next))) {
            return Result.of(Status.NOT_LIVE);
        }
        changed(player, climb, ZigTrackPicksChangedEvent.Change.TAKEN, pick.id(), null, List.of());
        return new Result(Status.DONE, climb.def().id(), pick.id(), null, List.of(), 1);
    }

    /**
     * Undo {@code player}'s latest pick still in its window, newest first: the slot unmade, or the take given back
     * (a re-spent remembered take goes back to the head of what is remembered). Refused, and kept undoable, when it
     * would leave a pick the player still holds short of what it met when it was taken ({@link Status#NEEDED}). A
     * kind respec ({@link #respecKind}) undoes whole: what it gave back is taken back ({@link Status#CANNOT_PAY}, kept
     * undoable, while the player no longer has it), every track it cleared gets its picks back as they were, and its fee
     * is given back; the faces of a stance it freed stay free, to hold again. World thread.
     */
    @Nonnull
    public static Result undo(@Nonnull UUID player) {
        PickUndo.Entry entry = PickUndo.pop(player, System.currentTimeMillis());
        if (entry == null) {
            return Result.of(Status.NOTHING);
        }
        if (entry.respec() != null) {
            return undoKindRespec(player, entry, entry.respec());
        }
        Climb climb = climb(player, entry.trackId());
        if (climb == null) {
            PickUndo.putBack(player, entry);
            return Result.of(Status.NOT_LIVE);
        }
        PickState state = climb.record().picks();
        PickState next;
        if (entry.isBatch()) {
            next = PickUndo.undoBatch(state, entry);
            if (next == null) {
                return Result.of(Status.NOTHING);
            }
        } else if (entry.slot() != null) {
            if (!state.chosen(entry.slot()).equals(entry.options())) {
                return Result.of(Status.NOTHING);
            }
            next = state.withChoice(entry.slot(), List.of()).withRemembered(entry.slot(), entry.remembered());
        } else {
            if (state.takesOf(entry.pickId()) < 1) {
                return Result.of(Status.NOTHING);
            }
            next = state.withTakes(entry.pickId(), -1);
            if (!entry.remembered().isEmpty()) {
                next = next.withRememberedTakeFirst(entry.pickId());
            }
        }
        GateQuery query = queryOf(climb.ref());
        Map<String, Boolean> held = gatesHeld(player, query);
        if (!climb.store().put(climb.key(), climb.record().withPicks(next))) {
            PickUndo.putBack(player, entry);
            return Result.of(Status.NOT_LIVE);
        }
        GateEpochs.bumpPlayer(player);
        if (losesAGate(player, query, held)) {
            climb.store().put(climb.key(), climb.record());
            GateEpochs.bumpPlayer(player);
            PickUndo.putBack(player, entry);
            return entry.isBatch()
                    ? new Result(Status.NEEDED, climb.def().id(), null, null, List.of(), entry.batch().size())
                    : new Result(Status.NEEDED, climb.def().id(), entry.pickId(), entry.slot(), entry.options(), 0);
        }
        if (entry.isBatch()) {
            changed(player, climb, ZigTrackPicksChangedEvent.Change.UNDONE, null, null, List.of());
            return new Result(Status.DONE, climb.def().id(), null, null, List.of(), entry.batch().size());
        }
        if (entry.paid() != null) {
            // A take that was paid for gives back what its charge took, never its price as it reads now.
            entry.paid().refund();
        }
        changed(player, climb, ZigTrackPicksChangedEvent.Change.UNDONE, entry.pickId(), entry.slot(),
                entry.options());
        return new Result(Status.DONE, climb.def().id(), entry.pickId(), entry.slot(), entry.options(), 1);
    }

    /** The page {@code player} made picks on closed: nothing made so far can be undone any more. */
    public static void closeUndo(@Nullable UUID player) {
        PickUndo.close(player);
    }

    /** A player left the server: their undo window closes. */
    public static void onDisconnect(@Nonnull PlayerDisconnectEvent event) {
        try {
            PlayerRef player = event.getPlayerRef();
            closeUndo(player == null ? null : player.getUuid());
        } catch (Throwable t) {
            SafeLog.fine("[track] could not close a departing player's undo window: " + t.getMessage());
        }
    }

    /**
     * Respec {@code player}'s picks on {@code trackId}, for free: only what a trainer taught stays
     * ({@link #taughtByTrainer}); every other pick, the Mastery row included, is cleared, each slot reopening with the
     * same offer it had (an offer reads the files alone, R724), and every point
     * they spent comes back to spend again. What a prestige put aside and every saved build stay, and the picks in
     * use no longer count as any saved build's. A player's own respec is {@link #buyRespec}, at the track's price;
     * this is the clearing alone (an admin's). World thread.
     *
     * @return the result, its {@code count} the picks cleared ({@link Status#NOTHING} when there were none to clear)
     */
    @Nonnull
    public static Result respec(@Nonnull UUID player, @Nullable String trackId) {
        if (TrackService.def(trackId) == null) {
            return Result.of(Status.UNKNOWN);
        }
        Climb climb = climb(player, trackId);
        if (climb == null) {
            return Result.of(Status.NOT_LIVE);
        }
        PickState state = climb.record().picks();
        PickState next = respecced(climb.def(), state);
        int cleared = state.size() - next.size();
        if (cleared == 0) {
            return Result.of(Status.NOTHING);
        }
        if (!climb.store().put(climb.key(), climb.record().withPicks(next))) {
            return Result.of(Status.NOT_LIVE);
        }
        PickUndo.closeTrack(player, climb.def().id());
        changed(player, climb, ZigTrackPicksChangedEvent.Change.RESPEC, null, null, List.of());
        return new Result(Status.DONE, climb.def().id(), null, null, List.of(), cleared);
    }

    /**
     * A player's own respec of {@code trackId}: the track's respec price ({@link #respecPrice}: its
     * {@code Respec.Cost}, else its category's, else free, any wallet or item, paid {@code Respec.PerLevel} times per
     * level of the best level; R665, R733) taken, then every pick but what a trainer taught cleared as
     * {@link #respec} does. Refused in combat ({@link Status#IN_COMBAT}) and mid-encounter
     * ({@link Status#IN_ENCOUNTER}), as a swap is. Nothing is taken when there is nothing to clear, and the receipt
     * is given back when the clearing cannot be kept or throws. World thread.
     */
    @Nonnull
    public static Result buyRespec(@Nonnull UUID player, @Nullable String trackId) {
        TrackDef def = TrackService.def(trackId);
        if (def == null) {
            return Result.of(Status.UNKNOWN);
        }
        Climb climb = climb(player, trackId);
        if (climb == null) {
            return Result.of(Status.NOT_LIVE);
        }
        Ref<EntityStore> ref = climb.ref();
        Status refused = refusal(ref);
        if (refused != null) {
            return Result.of(refused);
        }
        PickState state = climb.record().picks();
        if (respecced(def, state).size() == state.size()) {
            return Result.of(Status.NOTHING);
        }
        Cost price = PickPayments.respecPrice(def, climb.record());
        PickPayments.Paid paid = PickPayments.charge(ref, price, "the respec of " + def.id());
        if (paid == null) {
            return Result.cannotPay(ref, price);
        }
        Result result;
        try {
            result = respec(player, trackId);
        } catch (Throwable t) {
            paid.refund();
            throw t;
        }
        if (!result.done()) {
            paid.refund();
        }
        return result;
    }

    /**
     * What {@code player}'s own respec of {@code trackId} costs right now ({@link #buyRespec}'s price at their best
     * level, less what their owned picks' {@code RespecDiscount} takes off); free when the track is unknown or they are
     * not live. World thread.
     */
    @Nonnull
    public static Cost respecPrice(@Nonnull UUID player, @Nullable String trackId) {
        Climb climb = climb(player, trackId);
        return climb == null ? Cost.FREE : PickPayments.respecPrice(climb.def(), climb.record());
    }

    // ==================== a kind of pick, respecced ====================

    /**
     * What a respec of a kind does to one player, read without writing: each track it clears picks on, its picks before
     * and after (by lower-cased track id, in the tracks' order), how many picks it clears, and what it gives back.
     */
    record KindPlan(@Nonnull Map<String, PickState> before, @Nonnull Map<String, PickState> after, int cleared,
                    @Nonnull Cost refund) {
    }

    /**
     * {@code player}'s own respec of a kind of pick ({@code respecId}, a switched-on {@code TrackPickRespecAsset}),
     * at {@code placement} (the trainer the page belongs to, null for none): refused away from the trainers its
     * {@code Where} names that stand ({@link Status#ELSEWHERE}), in combat or mid-encounter as a respec is
     * ({@link #respecRefusal}), and with nothing of its kind to clear ({@link Status#NOTHING}, nothing charged); else
     * its fee is charged ({@link Status#CANNOT_PAY}), every pick of its kind on every track is cleared but what was only
     * ever taught and what its {@code Keep} names (a saved build in use stays linked unless a cleared pick could have
     * been saved in it), and what each cleared take cost at its price today comes back at its {@code Refund} shares (the
     * points whole). One undo entry, undone whole ({@link #undo}); the tracks' older picks are no longer undoable. The
     * faces of a stance that stop being owned are freed, free, by the settle that follows. World thread.
     *
     * @return the result, its {@code trackId} the first track cleared and its {@code count} the picks cleared
     */
    @Nonnull
    public static Result respecKind(@Nonnull UUID player, @Nullable String respecId, @Nullable String placement) {
        return respecKind(player, respecId, placement, false);
    }

    /**
     * An admin's respec of a kind of pick for {@code player}: {@link #respecKind} anywhere, in a fight or not, free,
     * leaving no undo; the refund is the respec's own, as for the player's. World thread.
     */
    @Nonnull
    public static Result respecKindAsAdmin(@Nonnull UUID player, @Nullable String respecId) {
        return respecKind(player, respecId, null, true);
    }

    /**
     * How many of {@code player}'s picks the respec {@code respecId} would clear now, on every track: what a page says
     * before it charges; 0 for a respec unknown or off, nothing of its kind held, or a player not live. World thread.
     */
    public static int respecKindClears(@Nonnull UUID player, @Nullable String respecId) {
        KindPlan plan = planKind(player, respecId);
        return plan == null ? 0 : plan.cleared();
    }

    /**
     * What the respec {@code respecId} would give {@code player} back now: each cleared take's price today at its
     * {@code Refund} shares; free for nothing to clear, a respec unknown or off, or a player not live. World thread.
     */
    @Nonnull
    public static Cost respecKindRefund(@Nonnull UUID player, @Nullable String respecId) {
        KindPlan plan = planKind(player, respecId);
        return plan == null ? Cost.FREE : plan.refund();
    }

    /** What a player's own respec {@code respecId} costs (its {@code Cost}, folded); free for none or no such respec. */
    @Nonnull
    public static Cost respecKindFee(@Nullable String respecId) {
        TrackPickRespecAsset respec = TrackPickRespecConfig.getInstance().live(respecId);
        return respec == null ? Cost.FREE : feeOf(respec);
    }

    /**
     * Is {@code placement} somewhere {@code respec} is bought: one of the trainers its {@code Where} names that stand
     * now ({@link PickTrainers#teachingAmong}), or anywhere while none it names stands.
     */
    public static boolean respecHere(@Nonnull TrackPickRespecAsset respec, @Nullable String placement) {
        List<String> trainers = PickTrainers.teachingAmong(respec.placements());
        return trainers.isEmpty() || (placement != null && trainers.contains(TrackKey.normalize(placement)));
    }

    @Nonnull
    private static Result respecKind(@Nonnull UUID player, @Nullable String respecId, @Nullable String placement,
            boolean admin) {
        TrackPickRespecAsset respec = TrackPickRespecConfig.getInstance().live(respecId);
        if (respec == null) {
            return Result.of(Status.UNKNOWN);
        }
        Ref<EntityStore> ref = PlayerAccess.liveRef(player);
        if (ref == null) {
            return Result.of(Status.NOT_LIVE);
        }
        if (!admin) {
            if (!respecHere(respec, placement)) {
                return Result.of(Status.ELSEWHERE);
            }
            Status refused = refusal(ref);
            if (refused != null) {
                return Result.of(refused);
            }
        }
        Map<String, Climb> climbs = climbs(player);
        KindPlan plan = planKind(respec, picksOf(climbs), TrackPicks::pick);
        if (plan.cleared() == 0) {
            return Result.of(Status.NOTHING);
        }
        String source = "the respec " + respec.getId();
        PickPayments.Paid fee = admin ? PickPayments.Paid.FREE : PickPayments.charge(ref, feeOf(respec), source);
        if (fee == null) {
            return Result.cannotPay(ref, feeOf(respec));
        }
        List<Climb> written = new ArrayList<>();
        for (Map.Entry<String, PickState> next : plan.after().entrySet()) {
            Climb climb = climbs.get(next.getKey());
            if (climb == null || !climb.store().put(climb.key(), climb.record().withPicks(next.getValue()))) {
                putBack(written);
                fee.refund();
                return Result.of(Status.NOT_LIVE);
            }
            written.add(climb);
        }
        if (!PickPayments.give(ref, plan.refund(), source)) {
            putBack(written);
            fee.refund();
            return Result.of(Status.NOT_LIVE);
        }
        for (String trackId : plan.after().keySet()) {
            PickUndo.closeTrack(player, trackId);
        }
        if (!admin) {
            PickUndo.record(player, PickUndo.Entry.kindRespec(new PickUndo.KindRespec(TrackKey.normalize(
                    respec.getId()), plan.before(), plan.after(), fee, plan.refund(), plan.cleared()),
                    System.currentTimeMillis()));
        }
        changedOn(player, ref, plan.after().keySet(), ZigTrackPicksChangedEvent.Change.RESPEC);
        return new Result(Status.DONE, plan.after().keySet().iterator().next(), null, null, List.of(),
                plan.cleared());
    }

    /** Undo a kind respec (the {@link #undo} of a {@code respec} entry). */
    @Nonnull
    private static Result undoKindRespec(@Nonnull UUID player, @Nonnull PickUndo.Entry entry,
            @Nonnull PickUndo.KindRespec respec) {
        Ref<EntityStore> ref = PlayerAccess.liveRef(player);
        if (ref == null) {
            PickUndo.putBack(player, entry);
            return Result.of(Status.NOT_LIVE);
        }
        Map<String, Climb> climbs = new LinkedHashMap<>();
        for (Map.Entry<String, PickState> after : respec.after().entrySet()) {
            Climb climb = climb(player, after.getKey());
            if (climb == null) {
                PickUndo.putBack(player, entry);
                return Result.of(Status.NOT_LIVE);
            }
            if (!climb.record().picks().equals(after.getValue())) {
                // A pick changed since in a way no undo recorded (an admin's teach): nothing to put back as it was.
                return Result.of(Status.NOTHING);
            }
            climbs.put(after.getKey(), climb);
        }
        PickPayments.Paid back = PickPayments.charge(ref, respec.given(),
                "taking back what the respec " + respec.respecId() + " gave");
        if (back == null) {
            PickUndo.putBack(player, entry);
            return Result.cannotPay(ref, respec.given());
        }
        List<Climb> written = new ArrayList<>();
        for (Map.Entry<String, Climb> one : climbs.entrySet()) {
            Climb climb = one.getValue();
            if (!climb.store().put(climb.key(), climb.record().withPicks(respec.before().get(one.getKey())))) {
                putBack(written);
                back.refund();
                PickUndo.putBack(player, entry);
                return Result.of(Status.NOT_LIVE);
            }
            written.add(climb);
        }
        respec.fee().refund();
        changedOn(player, ref, climbs.keySet(), ZigTrackPicksChangedEvent.Change.UNDONE);
        return new Result(Status.DONE, entry.trackId(), null, null, List.of(), respec.cleared());
    }

    /** Each climb of {@code climbs} written back as it was read (a write that could not be finished). */
    private static void putBack(@Nonnull List<Climb> climbs) {
        for (Climb climb : climbs) {
            climb.store().put(climb.key(), climb.record());
        }
    }

    /** {@code player}'s live climbs on every usable track that keeps picks of its own, by lower-cased track id. */
    @Nonnull
    private static Map<String, Climb> climbs(@Nonnull UUID player) {
        Map<String, Climb> out = new LinkedHashMap<>();
        for (TrackDef def : TrackService.defs()) {
            if (def.asset().isDerived()) {
                continue;
            }
            Climb climb = climb(player, def.id());
            if (climb != null) {
                out.put(def.id(), climb);
            }
        }
        return out;
    }

    @Nonnull
    private static Map<String, PickState> picksOf(@Nonnull Map<String, Climb> climbs) {
        Map<String, PickState> out = new LinkedHashMap<>();
        climbs.forEach((trackId, climb) -> out.put(trackId, climb.record().picks()));
        return out;
    }

    /** {@code player}'s plan under the respec {@code respecId}, or null for a respec unknown or off. */
    @Nullable
    private static KindPlan planKind(@Nonnull UUID player, @Nullable String respecId) {
        TrackPickRespecAsset respec = TrackPickRespecConfig.getInstance().live(respecId);
        return respec == null ? null : planKind(respec, picksOf(climbs(player)), TrackPicks::pick);
    }

    /**
     * The pure core of a kind respec over {@code states} (each track's picks, by track id, any case) and the folded
     * picks ({@code picks} by id, any case): on each track every pick {@code respec} clears
     * ({@link TrackPickRespecAsset#clears}) leaves, a pick the fold does not know on that track staying, and the build
     * in use unlinked only where a cleared pick could have been saved in it ({@link #staysInUse}); what each cleared
     * take bought outright cost at its price today ({@link PickPrices#paidFor}, its growth included) summed, then shared
     * by the respec's {@code Refund} ({@link PickPrices#shared}). A track it clears nothing on is left out.
     */
    @Nonnull
    static KindPlan planKind(@Nonnull TrackPickRespecAsset respec, @Nonnull Map<String, PickState> states,
            @Nonnull Function<String, TrackPicks.PickDef> picks) {
        Map<String, PickState> before = new LinkedHashMap<>();
        Map<String, PickState> after = new LinkedHashMap<>();
        int cleared = 0;
        Cost paid = Cost.FREE;
        for (Map.Entry<String, PickState> track : states.entrySet()) {
            String trackId = TrackKey.normalize(track.getKey());
            PickState state = track.getValue();
            Map<String, Boolean> known = new HashMap<>();
            Predicate<String> goes = id -> known.computeIfAbsent(TrackKey.normalize(id), key -> {
                TrackPicks.PickDef pick = picks.apply(key);
                return pick != null && pick.trackId().equals(trackId) && respec.clears(pick.asset());
            });
            PickState next = state.keptOnly(goes.negate());
            int gone = state.size() - next.size();
            if (gone == 0) {
                continue;
            }
            boolean unlink = false;
            for (Map.Entry<String, Integer> take : state.takes().entrySet()) {
                if (goes.test(take.getKey())) {
                    TrackPicks.PickDef pick = picks.apply(take.getKey());
                    paid = PickPrices.plus(paid, PickPrices.paidFor(PickPrices.base(pick.asset()), take.getValue()));
                    unlink |= !staysInUse(pick.asset());
                }
            }
            for (String slot : state.slots().keySet()) {
                TrackPicks.Slot parts = TrackPicks.slot(slot);
                if (parts != null && goes.test(parts.pickId())) {
                    unlink |= !staysInUse(picks.apply(parts.pickId()).asset());
                }
            }
            before.put(trackId, state);
            after.put(trackId, unlink ? next.unlinked() : next);
            cleared += gone;
        }
        return new KindPlan(before, after, cleared, PickPrices.shared(paid, respec::currencyShare,
                respec.itemShare()));
    }

    /** {@code respec}'s fee ({@code Cost}), folded through the library's one price; free for none. */
    @Nonnull
    private static Cost feeOf(@Nonnull TrackPickRespecAsset respec) {
        return respec.fee() == null ? Cost.FREE : CommerceFold.cost(respec.fee(), "the respec " + respec.getId());
    }

    /**
     * Save the picks {@code player} has in use on {@code trackId} as the build {@code slot} (1 to the track's
     * {@code Loadouts.Max}, or a further build its {@code Loadouts.Slots} opens for them), replacing what was saved
     * there, and mark it the build in use. A pick a trainer taught or
     * a priced one ({@link #keptInUse}) is never saved: it stays in use through every swap. Free. World thread.
     *
     * @return the result, its {@code count} the picks saved
     */
    @Nonnull
    public static Result saveLoadout(@Nonnull UUID player, @Nullable String trackId, int slot) {
        TrackDef def = TrackService.def(trackId);
        if (def == null) {
            return Result.of(Status.UNKNOWN);
        }
        Climb climb = climb(player, trackId);
        if (climb == null) {
            return Result.of(Status.NOT_LIVE);
        }
        if (!loadoutOpen(player, def, slot)) {
            return Result.of(Status.NO_LOADOUT);
        }
        PickState state = climb.record().picks();
        PickState.Loadout build = state.snapshot(keptInUse(def));
        PickState saved = state.withLoadout(slot, build).withActiveLoadout(slot);
        if (state.activeLoadout() != slot && !saved.plans().containsKey(slot) && !state.plan().isEmpty()) {
            // The plan goes with the picks in use into the build they are saved as, when that build has none.
            saved = saved.withPlanAt(slot, state.plan());
        }
        if (!climb.store().put(climb.key(), climb.record().withPicks(saved))) {
            return Result.of(Status.NOT_LIVE);
        }
        return new Result(Status.DONE, def.id(), null, null, List.of(), build.size());
    }

    /**
     * Swap {@code player}'s picks on {@code trackId} for the saved build {@code slot}, at the track's swap price
     * ({@code Loadouts.SwapCost}, else its category's, else free). Refused in combat ({@link Status#IN_COMBAT}) and
     * mid-encounter ({@link Status#IN_ENCOUNTER}). The picks in use are written back over the build they came from
     * first (unless that is {@code slot}, when the swap puts that build back as it was saved), every saved pick
     * they lack kept in its place ({@code PickState.Loadout.writtenOver}: one a lower climb, points not yet back or
     * a pick switched off kept from loading), so a swap never loses a saved pick. With no build in use (never saved,
     * or unlinked by a respec or a prestige) a swap would lose the picks in use, so it is refused
     * ({@link Status#UNSAVED}, nothing charged) while any would be lost, unless {@code force} says to swap anyway (a
     * page asks the player first). Then every pick not kept in use ({@link #keptInUse}) is cleared and the build is
     * spent again in the order its picks were made, choices and takes interleaved as they were made, each by every
     * rule a pick obeys, so a pick the track no longer allows is passed over and no gate is left unmet. An unsaved
     * slot is an
     * empty build. A swap to the build in use, unchanged since it was saved, does nothing and costs nothing
     * ({@link Status#NOTHING}); changed since, it puts that build back as it was saved, for free (nothing is gained
     * by paying). The track's undo window closes. World thread.
     *
     * @param force swap even though no build is in use and picks no build holds would be lost
     * @return the result, its {@code count} the picks the build put back
     */
    @Nonnull
    public static Result swapLoadout(@Nonnull UUID player, @Nullable String trackId, int slot, boolean force) {
        TrackDef def = TrackService.def(trackId);
        if (def == null) {
            return Result.of(Status.UNKNOWN);
        }
        Climb climb = climb(player, trackId);
        if (climb == null) {
            return Result.of(Status.NOT_LIVE);
        }
        if (!loadoutOpen(player, def, slot)) {
            return Result.of(Status.NO_LOADOUT);
        }
        Ref<EntityStore> ref = climb.ref();
        Status refused = refusal(ref);
        if (refused != null) {
            return Result.of(refused);
        }
        Predicate<String> kept = keptInUse(def);
        PickState state = climb.record().picks();
        int active = state.activeLoadout();
        PickState.Loadout inUse = state.snapshot(kept);
        if (active == slot && inUse.equals(state.loadout(slot))) {
            // That build is in use exactly as it was saved: nothing to swap, so nothing is charged.
            return Result.of(Status.NOTHING);
        }
        boolean linked = active >= 1 && loadoutOpen(player, def, active);
        if (!linked && !force && !inUse.isEmpty()) {
            // No build holds the picks in use, so the swap would lose them: the caller asks first.
            return Result.of(Status.UNSAVED);
        }
        // A swap to the build in use only puts it back as it was saved: nothing is gained by paying, so it is free.
        String swapSource = "a build swap on " + def.id();
        Cost swap = active == slot ? Cost.FREE : CommerceFold.cost(def.swapCost(), swapSource);
        PickPayments.Paid paid = PickPayments.charge(ref, swap, swapSource);
        if (paid == null) {
            return Result.cannotPay(ref, swap);
        }
        PickState base = state;
        if (linked && active != slot) {
            base = base.withLoadout(active, inUse.writtenOver(state.loadout(active), facesOn(def)));
        }
        PickState.Loadout build = base.loadout(slot);
        TrackRecord start = climb.record().withPicks(base.keptOnly(kept).withActiveLoadout(slot));
        if (!climb.store().put(climb.key(), start)) {
            paid.refund();
            return Result.of(Status.NOT_LIVE);
        }
        GateEpochs.bumpPlayer(player);
        Climb now = climb.with(start);
        GateQuery query = queryOf(ref);
        int loaded = 0;
        for (String step : build.order()) {
            // In the order the picks were made, so a choice a take opened (its points, a prerequisite) follows it.
            Climb after = PickState.isSlotKey(step)
                    ? chooseInto(player, now, step, build.slots().getOrDefault(step, List.of()), query)
                    : takeInto(player, now, TrackPicks.pick(step), query);
            if (after != null) {
                now = after;
                loaded++;
            }
        }
        PickUndo.closeTrack(player, def.id());
        changed(player, now, ZigTrackPicksChangedEvent.Change.SWAPPED, null, null, List.of());
        return new Result(Status.DONE, def.id(), null, null, List.of(), loaded);
    }

    /**
     * What a swap to the build {@code slot} on {@code trackId} would cost {@code player} now ({@link #swapLoadout}'s
     * charge): free to the build in use, else the track's {@code Loadouts.SwapCost} (its category's, else free).
     */
    @Nonnull
    public static Cost swapPrice(@Nonnull UUID player, @Nullable String trackId, int slot) {
        TrackDef def = TrackService.def(trackId);
        TrackReading reading = def == null ? null : TrackService.read(TrackKey.player(player, def.id()));
        if (reading == null || reading.record().picks().activeLoadout() == slot || def.swapCost() == null) {
            return Cost.FREE;
        }
        return CommerceFold.cost(def.swapCost(), "a build swap on " + def.id());
    }

    /**
     * Spend again, in order, the takes a Remember prestige put aside on {@code trackId} (R641), as far as the points
     * that have come back allow: each is taken by every rule a pick obeys, and the walk stops at the first that must
     * wait (for points, a level, a gate or a prerequisite), keeping it and every later one for the next time; one
     * that can never come back as it was (taken as often as it may be, or its node taken another way) is dropped,
     * and one switched off or priced is kept and passed over (a priced one comes back when the player buys it again,
     * {@link #take}, which takes it off what is remembered). A choice the player confirms, never automatic (R598);
     * the whole re-spend is one undo, every take back to the head of what is remembered in its order. World thread.
     *
     * @return the result, its {@code count} the takes re-spent ({@link Status#NOTHING} when none could be)
     */
    @Nonnull
    public static Result respendRemembered(@Nonnull UUID player, @Nullable String trackId) {
        TrackDef def = TrackService.def(trackId);
        if (def == null) {
            return Result.of(Status.UNKNOWN);
        }
        Climb climb = climb(player, trackId);
        if (climb == null) {
            return Result.of(Status.NOT_LIVE);
        }
        List<String> remembered = climb.record().picks().rememberedTakes();
        if (remembered.isEmpty()) {
            return Result.of(Status.NOTHING);
        }
        Walk walk = walk(player, climb, remembered);
        Climb now = walk.climb();
        TrackRecord kept = now.record().withPicks(now.record().picks().withRememberedTakes(walk.left()));
        if (!now.store().put(now.key(), kept)) {
            return Result.of(Status.NOT_LIVE);
        }
        if (walk.spent().isEmpty() && walk.left().equals(remembered)) {
            return Result.of(Status.NOTHING);
        }
        if (!walk.spent().isEmpty()) {
            PickUndo.record(player, PickUndo.Entry.batch(def.id(), walk.spent(), true, System.currentTimeMillis()));
        }
        changed(player, now.with(kept), ZigTrackPicksChangedEvent.Change.RESPENT, null, null, List.of());
        return new Result(walk.spent().isEmpty() ? Status.NOTHING : Status.DONE, def.id(), null, null, List.of(),
                walk.spent().size());
    }

    /**
     * Take each of {@code picks} (pick ids bought outright, a repeat for each further rank) once on
     * {@code trackId}, in order, by every rule a pick obeys, stopping at the first that must wait (for points, a
     * level, a gate or a prerequisite) and passing over one that can never be taken here (unknown here, taken as often
     * as it may be, its node taken another way, a trainer's, or a priced one): the walk a one-time claim of points
     * earned before the
     * tree existed spends a track's {@link #starter} with (R727). The whole walk is one undo, however many takes it
     * made, so a 99-point starter build comes back in one press. World thread.
     *
     * @return the result, its {@code count} the takes made ({@link Status#NOTHING} when none could be)
     */
    @Nonnull
    public static Result spendInOrder(@Nonnull UUID player, @Nullable String trackId, @Nonnull List<String> picks) {
        TrackDef def = TrackService.def(trackId);
        if (def == null) {
            return Result.of(Status.UNKNOWN);
        }
        Climb climb = climb(player, trackId);
        if (climb == null) {
            return Result.of(Status.NOT_LIVE);
        }
        Walk walk = walk(player, climb, picks);
        if (walk.spent().isEmpty()) {
            return Result.of(Status.NOTHING);
        }
        PickUndo.record(player, PickUndo.Entry.batch(def.id(), walk.spent(), false, System.currentTimeMillis()));
        changed(player, walk.climb(), ZigTrackPicksChangedEvent.Change.TAKEN, null, null, List.of());
        return new Result(Status.DONE, def.id(), null, null, List.of(), walk.spent().size());
    }

    // ==================== the plan ====================

    /**
     * {@code player}'s plan on {@code trackId} still to take, in order: the build in use's plan ({@code PickState.plan},
     * slot 0 while none is in use), each place a rank of its pick, a place met once the pick is taken that often (so a
     * take, a walk or an undo moves the plan with no write). Empty with no plan or no climb.
     */
    @Nonnull
    public static List<String> plan(@Nonnull UUID player, @Nullable String trackId) {
        TrackReading reading = trackId == null ? null : TrackService.read(TrackKey.player(player, trackId));
        return reading == null ? List.of() : reading.record().picks().planLeft();
    }

    /**
     * Plan one more rank of {@code pickId} on {@code trackId}, after everything planned: refused for a pick that is not
     * this track's or not bought outright on its page ({@link Status#UNKNOWN}: a trainer's, one only ever taught, one
     * switched off, or one with a {@code Cost.Price}, which a plan's spend never buys), and one whose ranks are all taken
     * or planned ({@link Status#MAXED}). Free, no undo: a plan only says what the player means to take. World thread.
     */
    @Nonnull
    public static Result planAdd(@Nonnull UUID player, @Nullable String trackId, @Nullable String pickId) {
        Climb climb = climb(player, trackId);
        if (climb == null) {
            return Result.of(TrackService.def(trackId) == null ? Status.UNKNOWN : Status.NOT_LIVE);
        }
        TrackPicks.PickDef pick = TrackPicks.pick(pickId);
        if (pick == null || !pick.trackId().equals(climb.def().id()) || pick.asset().taughtOnly()
                || !pick.asset().placements().isEmpty() || pick.asset().price() != null) {
            return Result.of(Status.UNKNOWN);
        }
        PickState state = climb.record().picks();
        int taken = state.takesOf(pick.id());
        long planned = state.planLeft().stream().filter(pick.id()::equals).count();
        if (taken + planned >= pick.asset().repeatMax()) {
            return Result.of(Status.MAXED);
        }
        return writePlan(climb, PickState.planWith(state.plan(), pick.id(), taken), pick.id());
    }

    /** Take every rank of {@code pickId} out of {@code player}'s plan on {@code trackId}. World thread. */
    @Nonnull
    public static Result planRemove(@Nonnull UUID player, @Nullable String trackId, @Nullable String pickId) {
        Climb climb = climb(player, trackId);
        if (climb == null || pickId == null) {
            return Result.of(Status.NOT_LIVE);
        }
        PickState state = climb.record().picks();
        List<String> next = PickState.planWithout(state.plan(), pickId);
        return next.size() == state.plan().size() ? Result.of(Status.NOTHING)
                : writePlan(climb, next, TrackKey.normalize(pickId));
    }

    /** Clear {@code player}'s plan on {@code trackId} (the build in use's). World thread. */
    @Nonnull
    public static Result planClear(@Nonnull UUID player, @Nullable String trackId) {
        Climb climb = climb(player, trackId);
        if (climb == null) {
            return Result.of(Status.NOT_LIVE);
        }
        return climb.record().picks().plan().isEmpty() ? Result.of(Status.NOTHING)
                : writePlan(climb, List.of(), null);
    }

    /**
     * What a plan's spend did ({@link #spendPlanPassing}): its result (its {@code count} the takes made) and the places
     * it passed over because they cannot be taken as planned, in the plan's order, each a pick id.
     */
    public record PlanSpent(@Nonnull Result result, @Nonnull List<String> passedOver) {

        public PlanSpent {
            passedOver = List.copyOf(passedOver);
        }
    }

    /**
     * Spend {@code player}'s plan on {@code trackId} in its order, as far as the points allow
     * ({@link #spendPlanPassing}, the places it passed over left unsaid). World thread.
     *
     * @return the result, its {@code count} the takes made ({@link Status#NOTHING} when none could be)
     */
    @Nonnull
    public static Result spendPlan(@Nonnull UUID player, @Nullable String trackId) {
        return spendPlanPassing(player, trackId).result();
    }

    /**
     * Spend {@code player}'s plan on {@code trackId} in its order, as far as the points and the level allow, one undo for
     * the whole walk. A place waiting for points or a level stops the walk, it and every later one kept for the next
     * time. A place whose gate is not met yet (a row's branch points, a pick it needs first) waits while the places
     * after it are taken, and is taken as soon as one of them opens it; one still shut once the whole plan is walked
     * cannot be taken as planned. A place that can never be taken here (switched off, a trainer's, only ever taught,
     * given a price since, taken as often as it now may be, its node taken another way, its pool's spend cap reached)
     * is passed over. Both are named in {@link PlanSpent#passedOver}, so a page says what it skipped, and never a press
     * that does nothing unexplained. The plan keeps every place: a place taken is met, so it leaves what the plan shows,
     * and an undo brings it back. World thread.
     */
    @Nonnull
    public static PlanSpent spendPlanPassing(@Nonnull UUID player, @Nullable String trackId) {
        TrackDef def = TrackService.def(trackId);
        if (def == null) {
            return new PlanSpent(Result.of(Status.UNKNOWN), List.of());
        }
        Climb climb = climb(player, trackId);
        if (climb == null) {
            return new PlanSpent(Result.of(Status.NOT_LIVE), List.of());
        }
        List<String> left = climb.record().picks().planLeft();
        if (left.isEmpty()) {
            return new PlanSpent(Result.of(Status.NOTHING), List.of());
        }
        GateQuery query = queryOf(climb.ref());
        Climb[] now = {climb};
        List<String> spent = new ArrayList<>();
        PlanWalk.Outcome walked = PlanWalk.walk(left, node -> {
            TrackPicks.PickDef pick = TrackPicks.pick(node);
            Status status = takeStatus(player, now[0], pick, null, query);
            return PlanWalk.stepOf(status, pick != null && pick.asset().price() != null);
        }, node -> {
            Climb after = takeInto(player, now[0], TrackPicks.pick(node), query);
            if (after == null) {
                return false;
            }
            now[0] = after;
            spent.add(TrackKey.normalize(node));
            return true;
        });
        Result result;
        if (spent.isEmpty()) {
            result = Result.of(Status.NOTHING);
        } else {
            PickUndo.record(player, PickUndo.Entry.batch(def.id(), spent, false, System.currentTimeMillis()));
            changed(player, now[0], ZigTrackPicksChangedEvent.Change.TAKEN, null, null, List.of());
            result = new Result(Status.DONE, def.id(), null, null, List.of(), spent.size());
        }
        return new PlanSpent(result, walked.passedOver());
    }

    /** Keep {@code plan} as the plan of the build in use on {@code climb}. */
    @Nonnull
    private static Result writePlan(@Nonnull Climb climb, @Nonnull List<String> plan, @Nullable String pickId) {
        PickState next = climb.record().picks().withPlan(plan);
        if (!climb.store().put(climb.key(), climb.record().withPicks(next))) {
            return Result.of(Status.NOT_LIVE);
        }
        return new Result(Status.DONE, climb.def().id(), pickId, null, List.of(), next.planLeft().size());
    }

    /** What a walk along an ordered list of takes did: the climb after it, the takes made, and the ids left. */
    private record Walk(@Nonnull Climb climb, @Nonnull List<String> spent, @Nonnull List<String> left) {
    }

    /**
     * Take each of {@code picks} once on {@code climb}, in order, keeping each take: one taken goes; one that must
     * wait (points, a level, a gate, a prerequisite, a store that would not keep it) stops the walk, it and every
     * later one left; one that can never come back as it is (taken as often as it may be, its node taken another
     * way) is dropped; one unknown here, a trainer's, or one with a {@code Cost.Price} (a walk never charges) is left
     * and passed over. So a priced pick a prestige set aside (a Technique) never comes back on its own as the player
     * levels: it comes back when they buy it again ({@link #take}), which takes it off what is remembered. No undo,
     * grant or event: the caller's, once.
     */
    @Nonnull
    private static Walk walk(@Nonnull UUID player, @Nonnull Climb climb, @Nonnull List<String> picks) {
        GateQuery query = queryOf(climb.ref());
        Climb now = climb;
        List<String> spent = new ArrayList<>();
        List<String> left = new ArrayList<>();
        for (int i = 0; i < picks.size(); i++) {
            String node = TrackKey.normalize(picks.get(i));
            TrackPicks.PickDef pick = TrackPicks.pick(node);
            Status status = takeStatus(player, now, pick, null, query);
            if (status == Status.UNKNOWN || status == Status.ELSEWHERE || status == Status.TAUGHT_ONLY
                    || (status == Status.LOCKED && shutPastItsRow(pick, query))) {
                // A pick shut past its own row (a feature this server lacks) is passed over and left like a
                // trainer's: the walk goes on past it, and it comes back once it opens.
                left.add(node);
                continue;
            }
            if (status == Status.MAXED || status == Status.NODE_TAKEN) {
                continue;
            }
            if (pick.asset().price() != null) {
                // A walk never charges: a priced pick (a Technique bought with a wallet) is the player's to buy again.
                left.add(node);
                continue;
            }
            Climb after = status == Status.DONE ? takeInto(player, now, pick, query) : null;
            if (after == null) {
                for (int j = i; j < picks.size(); j++) {
                    left.add(TrackKey.normalize(picks.get(j)));
                }
                break;
            }
            now = after;
            spent.add(pick.id());
        }
        return new Walk(now, List.copyOf(spent), List.copyOf(left));
    }

    /**
     * A prestige of {@code def} acted on {@code player}'s picks (the track service's to call, after the record was
     * kept): the track's undo window closes, the grants are rebuilt, and the change is announced when the picks
     * moved. World thread.
     */
    public static void prestiged(@Nonnull UUID player, @Nonnull TrackDef def, boolean picksMoved) {
        PickUndo.closeTrack(player, def.id());
        if (picksMoved) {
            settleStances(player);
        }
        Ref<EntityStore> ref = PlayerAccess.liveRef(player);
        if (ref != null) {
            TrackDerived.rebuild(ref.getStore(), ref);
        }
        if (picksMoved) {
            GateEpochs.bumpPlayer(player);
            TrackEvents.firePicksChanged(player, def.id(), ZigTrackPicksChangedEvent.Change.PRESTIGE, null, null,
                    List.of());
        }
    }

    /**
     * Hold every pick {@code player} bought outright to its rank limit ({@code Repeat.Max}) on each track they climb:
     * a pick whose file now allows fewer ranks than the player saved (five ranks folded into one) gives the ranks past
     * its limit back, the newest first ({@code PickState.withinLimits}), and their points come back to spend again,
     * since the points spent are read off the takes. A pick no longer live, or one a choice holds, is left as it is,
     * so switching a pick back on gives it back whole; a {@code Cost.Price} paid for a rank given back is not returned,
     * since no receipt outlives the undo window. For each track it lowers: kept, its undo window closed, the epoch
     * moved, the grants rebuilt and {@code ZigTrackPicksChangedEvent} fired ({@code LOWERED}). Run at every ready
     * settle and, for everyone online, after a pick fold. World thread.
     *
     * @return how many ranks it gave back, 0 when the player is not live or nothing was past a limit
     */
    public static int holdToLimits(@Nonnull UUID player) {
        int given = 0;
        for (TrackDef def : TrackService.defs()) {
            if (def.asset().isDerived()) {
                continue;
            }
            Climb climb = climb(player, def.id());
            if (climb == null) {
                continue;
            }
            String trackId = TrackKey.normalize(def.id());
            PickState state = climb.record().picks();
            PickState next = state.withinLimits(id -> {
                TrackPicks.PickDef pick = TrackPicks.pick(id);
                return pick == null || pick.isChoice() || !pick.trackId().equals(trackId)
                        ? null : pick.asset().repeatMax();
            });
            if (next.equals(state) || !climb.store().put(climb.key(), climb.record().withPicks(next))) {
                continue;
            }
            given += state.size() - next.size();
            PickUndo.closeTrack(player, def.id());
            changed(player, climb.with(climb.record().withPicks(next)), ZigTrackPicksChangedEvent.Change.LOWERED,
                    null, null, List.of());
        }
        return given;
    }

    /** Queue {@link #holdToLimits} for every online player, each on their own world thread. Any thread. */
    public static void holdAllOnlineToLimits() {
        try {
            Universe universe = Universe.get();
            if (universe == null) {
                return;
            }
            for (PlayerRef player : universe.getPlayers()) {
                Ref<EntityStore> ref = player == null ? null : player.getReference();
                UUID id = player == null ? null : player.getUuid();
                if (ref == null || id == null || !ref.isValid()) {
                    continue;
                }
                WorldEvictors.worldOf(ref).execute(() -> {
                    try {
                        holdToLimits(id);
                    } catch (Throwable t) {
                        SafeLog.warn("[track] a player's picks could not be held to their rank limits: "
                                + t.getMessage());
                    }
                });
            }
        } catch (Throwable t) {
            // FINE: a stopping world refuses every task, and its players are held to the limits at their next settle.
            SafeLog.fine("[track] could not queue holding every online player's picks to their limits: "
                    + t.getMessage());
        }
    }

    // ==================== the pieces ====================

    /**
     * Is {@code pick} open to a record at {@code level}: its level reached, no other face of its node taken (on its
     * own track, read off {@code state}, or on another, read off {@code elsewhere} by lower-cased track id, null for a
     * track the player holds nothing on), its Requires met, its prerequisites taken.
     */
    @Nonnull
    static Status open(@Nonnull TrackPicks.PickDef pick, @Nonnull PickState state, int level,
            @Nullable GateQuery query, @Nonnull Function<String, PickState> elsewhere) {
        if (level < pick.asset().opensAt()) {
            return Status.NOT_OPEN;
        }
        for (String face : pick.otherFaces()) {
            TrackPicks.PickDef other = TrackPicks.pick(face);
            PickState holder = other == null || other.trackId().equals(pick.trackId()) ? state
                    : elsewhere.apply(other.trackId());
            if (holder != null && holder.count(face) > 0) {
                return Status.NODE_TAKEN;
            }
        }
        return gates(pick, state, query);
    }

    /** Each track's picks {@code player} holds, by lower-cased track id, read once through {@code records}. */
    @Nonnull
    private static Function<String, PickState> statesOf(@Nonnull UUID player,
            @Nonnull Map<String, TrackRecord> records) {
        return trackId -> {
            TrackRecord record = record(player, trackId, records);
            return record == null ? null : record.picks();
        };
    }

    /**
     * Does {@code pick} meet what it asks on {@code state}: its live Requires and every lock a pick generator lays on
     * it ({@link TrackPicks.PickDef#locks}), asked of {@code query}'s player ({@link Status#LOCKED}; not asked without
     * one), then its prerequisites ({@link Status#NEEDS_PREREQUISITE}).
     */
    @Nonnull
    private static Status gates(@Nonnull TrackPicks.PickDef pick, @Nonnull PickState state,
            @Nullable GateQuery query) {
        GateSpec requires = pick.asset().liveRequires();
        if (requires != null && query != null && !StoreGates.passes(requires, query)) {
            return Status.LOCKED;
        }
        for (PickLock lock : pick.locks()) {
            if (lock.holds(query)) {
                return Status.LOCKED;
            }
        }
        for (String needed : pick.asset().prerequisites()) {
            if (state.count(needed) < 1) {
                return Status.NEEDS_PREREQUISITE;
            }
        }
        return Status.DONE;
    }

    /**
     * What of {@code pick}'s own live Requires is unmet for {@code query} (every leaf, never kept), for a page saying
     * why a {@link Status#LOCKED} pick is shut ({@code RefusalLines.bestLineOf}); empty when it asks nothing, all of it
     * is met, or there is no query.
     */
    @Nonnull
    public static List<GateRefusal> lockedBy(@Nonnull TrackPicks.PickDef pick, @Nullable GateQuery query) {
        return query == null ? List.of() : StoreGates.refusals(pick.asset().liveRequires(), query);
    }

    /**
     * Is a {@link Status#LOCKED} pick shut past its own row for {@code query}'s player: its own Requires unmet only on
     * something other than its track's branch points (a feature this server lacks, a quest not done), or met while a
     * lock a pick generator laid on it holds (a trainer's task not done)? A walk passes such a pick over and leaves it,
     * where one its row still shuts stops the walk there, as a level does.
     */
    static boolean shutPastItsRow(@Nonnull TrackPicks.PickDef pick, @Nullable GateQuery query) {
        List<GateRefusal> refusals = lockedBy(pick, query);
        if (!refusals.isEmpty()) {
            return pastItsRow(refusals).size() == refusals.size();
        }
        for (PickLock lock : pick.locks()) {
            if (lock.holds(query)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Is {@code pick} closed past its own row by an either-or: a face of one of its LATER {@code Node} groups (every
     * group after its row's own choice, {@code node()}) held by the player, read off {@code states} by the face's
     * lower-cased track id (null for a track the player holds nothing on)? A face taken in the row's own choice is the
     * row's to settle, so it is left aside here as {@link #pastItsRow} leaves the row's branch points aside; a later
     * group (one choice across rows or tracks, R859) shuts the pick for as long as its face is held. Pure over the fold.
     */
    public static boolean closedPastItsRow(@Nonnull TrackPicks.PickDef pick,
            @Nonnull Function<String, PickState> states) {
        List<String> nodes = pick.asset().nodes();
        if (nodes.size() < 2) {
            return false;
        }
        List<String> later = nodes.subList(1, nodes.size());
        for (String face : pick.otherFaces()) {
            TrackPicks.PickDef other = TrackPicks.pick(face);
            if (other == null || Collections.disjoint(other.asset().nodes(), later)) {
                continue;
            }
            PickState holder = states.apply(other.trackId());
            if (holder != null && holder.count(face) > 0) {
                return true;
            }
        }
        return false;
    }

    /** The unmet parts of {@code refusals} past the pick's own row: each that asks no track's branch points. */
    @Nonnull
    public static List<GateRefusal> pastItsRow(@Nonnull List<GateRefusal> refusals) {
        List<GateRefusal> past = new ArrayList<>();
        for (GateRefusal refusal : refusals) {
            if (refusal != null && !asksBranchPoints(refusal)) {
                past.add(refusal);
            }
        }
        return past;
    }

    /** Does {@code refusal}, or a group inside it, ask for a track's branch points? */
    private static boolean asksBranchPoints(@Nullable GateRefusal refusal) {
        if (refusal == null) {
            return false;
        }
        if (refusal.kind() == GateRefusal.Kind.FACTOR) {
            return TrackFactors.BRANCH_SPENT.equalsIgnoreCase(refusal.factorId());
        }
        for (GateRefusal child : refusal.children()) {
            if (asksBranchPoints(child)) {
                return true;
            }
        }
        return false;
    }

    /** {@link #gates} as a yes or no: what an undo weighs each held pick by. */
    private static boolean meets(@Nonnull TrackPicks.PickDef pick, @Nonnull PickState state,
            @Nullable GateQuery query) {
        return gates(pick, state, query) == Status.DONE;
    }

    /**
     * What a take of {@code pick} on {@code player}'s {@code record} of {@code def} at {@code placement} (the trainer a
     * page belongs to, null for the track's own page) would answer now, read without writing: the one order a take, a
     * trainer's page and a track's tree page all ask. A pick bought outright on that track, else
     * {@link Status#UNKNOWN}; then one taken as often as it may be reads {@link Status#MAXED} first, so a pick held
     * at its full rank that has lost a gate it met since (a pick a prestige kept, past a branch's points) reads as
     * taken, never as locked; then its level, its node, its Requires and its prerequisites ({@link #open}, the
     * Requires asked of {@code query}'s player, not asked without one); then where it is taken
     * ({@link Status#ELSEWHERE}); then its points on their pool and its spend cap. {@code records} caches each track's
     * record for one read or one page's reads (a pick's pool may be another track's). World thread.
     */
    @Nonnull
    public static Status takeStatus(@Nonnull UUID player, @Nonnull TrackDef def, @Nonnull TrackRecord record,
            @Nullable TrackPicks.PickDef pick, @Nullable String placement, @Nullable GateQuery query,
            @Nonnull Map<String, TrackRecord> records) {
        return takeStatus(player, def, record, pick, placement, query, records, false);
    }

    /**
     * {@link #takeStatus(UUID, TrackDef, TrackRecord, TrackPicks.PickDef, String, GateQuery, Map)}, or with
     * {@code taught} an admin's {@link #teach}: the same order, past the level the pick opens at and where it is
     * taught.
     */
    @Nonnull
    private static Status takeStatus(@Nonnull UUID player, @Nonnull TrackDef def, @Nonnull TrackRecord record,
            @Nullable TrackPicks.PickDef pick, @Nullable String placement, @Nullable GateQuery query,
            @Nonnull Map<String, TrackRecord> records, boolean taught) {
        if (pick == null || pick.isChoice() || !pick.trackId().equals(def.id())) {
            return Status.UNKNOWN;
        }
        PickState state = record.picks();
        if (state.takesOf(pick.id()) >= pick.asset().repeatMax()) {
            return Status.MAXED;
        }
        if (!taught && pick.asset().taughtOnly()) {
            return Status.TAUGHT_ONLY;
        }
        Status open = open(pick, state, taught ? Integer.MAX_VALUE : pickLevel(def, record), query,
                statesOf(player, records));
        if (open != Status.DONE) {
            return open;
        }
        if (!taught && !at(pick, placement)) {
            return Status.ELSEWHERE;
        }
        Status cost = costStatus(player, pick, records);
        return cost != Status.DONE || taught ? cost : priceStatus(player, pick, state.takesOf(pick.id()));
    }

    /**
     * Can {@code player} pay {@code pick}'s {@code Cost.Price} for the take after {@code taken} owned now, read
     * without charging: {@link Status#DONE} for a free price, or for a player who is not live here (the write itself
     * answers that), else {@link Status#CANNOT_PAY} while their wallets or bags fall short.
     */
    @Nonnull
    private static Status priceStatus(@Nonnull UUID player, @Nonnull TrackPicks.PickDef pick, int taken) {
        Cost price = priceOf(pick, taken);
        if (price.isFree()) {
            return Status.DONE;
        }
        Ref<EntityStore> ref = PlayerAccess.liveRef(player);
        return ref == null || PickPayments.canPay(ref, price) ? Status.DONE : Status.CANNOT_PAY;
    }

    /**
     * What {@code player} still lacks of the price of the take of {@code pickId} after {@code taken} owned
     * ({@link #price(String, int)}), read without charging: what a page says beside {@link Status#CANNOT_PAY} before a
     * press, as the press's own {@link Result#unpaid} says it after. Free when they can pay it, it is free, or they are
     * not live here.
     */
    @Nonnull
    public static Cost unpaid(@Nonnull UUID player, @Nullable String pickId, int taken) {
        return PickPayments.unpaid(player, price(pickId, taken));
    }

    /**
     * What the first take of the pick {@code pickId} costs in wallets and items besides its points
     * ({@code Cost.Price}, folded through the library's one price): {@link #price(String, int)} with none owned.
     * {@link Cost#FREE} for a pick with none, or none of that id.
     */
    @Nonnull
    public static Cost price(@Nullable String pickId) {
        return price(pickId, 0);
    }

    /**
     * What the take of the pick {@code pickId} after {@code taken} takes owned costs in wallets and items besides its
     * points: its {@code Cost.Price}, grown for those takes when it writes {@code Cost.Scaling} ({@link PickPrices}),
     * the same every take when it writes none. What a trainer's page and a track's page show beside the points, given
     * the player's ranks of it. {@link Cost#FREE} for a pick with none, or none of that id.
     */
    @Nonnull
    public static Cost price(@Nullable String pickId, int taken) {
        return priceOf(TrackPicks.pick(pickId), taken);
    }

    /** {@link #price(String, int)} of a folded pick. */
    @Nonnull
    private static Cost priceOf(@Nullable TrackPicks.PickDef pick, int taken) {
        return pick == null ? Cost.FREE : PickPrices.nth(PickPrices.base(pick.asset()), taken);
    }

    /** {@link #takeStatus(UUID, TrackDef, TrackRecord, TrackPicks.PickDef, String, GateQuery, Map)} on a live climb. */
    @Nonnull
    private static Status takeStatus(@Nonnull UUID player, @Nonnull Climb climb, @Nullable TrackPicks.PickDef pick,
            @Nullable String placement, @Nullable GateQuery query) {
        return takeStatus(player, climb.def(), climb.record(), pick, placement, query, new HashMap<>());
    }

    /** May the slot {@code parts} names be chosen with {@code wanted} on {@code climb}: every rule a choice obeys. */
    @Nonnull
    private static Status chooseStatus(@Nonnull UUID player, @Nonnull Climb climb, @Nullable TrackPicks.Slot parts,
            @Nonnull List<String> wanted, @Nullable String placement, @Nullable GateQuery query) {
        TrackPicks.PickDef pick = parts == null ? null : TrackPicks.pick(parts.pickId());
        TrackPicks.GroupDef group = pick == null ? null : pick.group(parts.groupKey());
        if (group == null || !pick.isChoice() || !pick.trackId().equals(climb.def().id())) {
            return Status.UNKNOWN;
        }
        int level = pickLevel(climb.def(), climb.record());
        if (parts.level() > level || !group.opensAt(parts.level())) {
            return Status.NOT_OPEN;
        }
        PickState state = climb.record().picks();
        if (!state.chosen(pick.slotKey(group, parts.level())).isEmpty()) {
            return Status.ALREADY_MADE;
        }
        Map<String, TrackRecord> records = new HashMap<>();
        Status open = open(pick, state, level, query, statesOf(player, records));
        if (open != Status.DONE) {
            return open;
        }
        if (!at(pick, placement)) {
            return Status.ELSEWHERE;
        }
        List<String> offer = group.offerAt(parts.level());
        if (wanted.size() != Math.min(group.choose(), offer.size()) || wanted.isEmpty()) {
            return Status.WRONG_COUNT;
        }
        if (!offer.containsAll(wanted)) {
            return Status.NOT_OFFERED;
        }
        return costStatus(player, pick, records);
    }

    /**
     * Take {@code pick} once more on {@code climb} when every rule allows it, keep it and move the gate epoch so the
     * next ask reads it; no undo, grant or event (the caller's, once, after a walk). Null when it was not taken. A walk
     * never charges, so a pick with a {@code Cost.Price} is passed over: the player buys it themselves.
     */
    @Nullable
    private static Climb takeInto(@Nonnull UUID player, @Nonnull Climb climb, @Nullable TrackPicks.PickDef pick,
            @Nullable GateQuery query) {
        if (pick == null || pick.asset().price() != null) {
            return null;
        }
        if (takeStatus(player, climb, pick, null, query) != Status.DONE) {
            return null;
        }
        TrackRecord next = climb.record().withPicks(climb.record().picks().withTakes(pick.id(), 1));
        if (!climb.store().put(climb.key(), next)) {
            return null;
        }
        GateEpochs.bumpPlayer(player);
        return climb.with(next);
    }

    /** {@link #takeInto} for a choice: {@code options} chosen at {@code slot} when every rule allows it. */
    @Nullable
    private static Climb chooseInto(@Nonnull UUID player, @Nonnull Climb climb, @Nonnull String slot,
            @Nonnull List<String> options, @Nullable GateQuery query) {
        TrackPicks.Slot parts = TrackPicks.slot(slot);
        List<String> wanted = normalized(options);
        if (chooseStatus(player, climb, parts, wanted, null, query) != Status.DONE) {
            return null;
        }
        TrackPicks.PickDef pick = TrackPicks.pick(parts.pickId());
        String key = pick.slotKey(pick.group(parts.groupKey()), parts.level());
        TrackRecord next = climb.record().withPicks(climb.record().picks().withChoice(key, wanted));
        if (!climb.store().put(climb.key(), next)) {
            return null;
        }
        GateEpochs.bumpPlayer(player);
        return climb.with(next);
    }

    /**
     * {@code state} after a respec on {@code def}: only what a trainer taught stays ({@link #taughtByTrainer}), and
     * the picks in use no longer count as any saved build's, the plan of the build they came from staying in view
     * ({@code PickState.unlinked}, R1255). Nothing held is re-gated.
     */
    @Nonnull
    static PickState respecced(@Nonnull TrackDef def, @Nonnull PickState state) {
        return state.keptOnly(taughtByTrainer(def)).unlinked();
    }

    /**
     * Whether each pick {@code player} holds on any track meets what it asks right now (its Requires and
     * prerequisites), by pick id: what an undo is weighed against.
     */
    @Nonnull
    private static Map<String, Boolean> gatesHeld(@Nonnull UUID player, @Nonnull GateQuery query) {
        Map<String, Boolean> out = new TreeMap<>();
        Map<String, TrackRecord> records = new HashMap<>();
        for (TrackPicks.PickDef pick : TrackPicks.all().values()) {
            TrackRecord record = record(player, pick.trackId(), records);
            if (record != null && record.picks().count(pick.id()) > 0) {
                out.put(pick.id(), meets(pick, record.picks(), query));
            }
        }
        return out;
    }

    /** Does a pick that met what it asks in {@code before}, and is still held, no longer meet it now? */
    private static boolean losesAGate(@Nonnull UUID player, @Nonnull GateQuery query,
            @Nonnull Map<String, Boolean> before) {
        Map<String, TrackRecord> records = new HashMap<>();
        for (Map.Entry<String, Boolean> held : before.entrySet()) {
            if (!held.getValue()) {
                continue;
            }
            TrackPicks.PickDef pick = TrackPicks.pick(held.getKey());
            TrackRecord record = pick == null ? null : record(player, pick.trackId(), records);
            if (record != null && record.picks().count(pick.id()) > 0 && !meets(pick, record.picks(), query)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Why {@code player} may not rework their build right now: {@link Status#IN_COMBAT}, {@link Status#IN_ENCOUNTER}, or
     * null when nothing refuses it (a player not live here included, which the write itself answers). The one rule
     * {@link #buyRespec} and {@link #swapLoadout} keep, for a consumer's own priced respec (a scroll that clears with
     * the free {@link #respec}) to ask first; an admin's {@link #respec} asks nothing. World thread.
     */
    @Nullable
    public static Status respecRefusal(@Nonnull UUID player) {
        Ref<EntityStore> ref = PlayerAccess.liveRef(player);
        return ref == null ? null : refusal(ref);
    }

    @Nullable
    private static Status refusal(@Nonnull Ref<EntityStore> ref) {
        if (CombatState.inCombat(ref.getStore(), ref)) {
            return Status.IN_COMBAT;
        }
        return inEncounter(ref) ? Status.IN_ENCOUNTER : null;
    }

    /** Is the player at {@code ref} in a live encounter's roster (a boss fight under way)? */
    private static boolean inEncounter(@Nonnull Ref<EntityStore> ref) {
        try {
            return EncounterRuns.runOfMember(ref) != null || EncounterRuns.runRostering(ref.getStore(), ref) != null;
        } catch (Throwable t) {
            SafeLog.fine("[track] could not read whether a player is in an encounter: " + t.getMessage());
            return false;
        }
    }

    /**
     * Can {@code player} pay one more of {@code pick}: its points there on its cost track, and its spend cap not
     * passed. {@code records} caches each track's record for this one ask.
     */
    @Nonnull
    private static Status costStatus(@Nonnull UUID player, @Nonnull TrackPicks.PickDef pick,
            @Nonnull Map<String, TrackRecord> records) {
        int cost = pick.asset().costPoints();
        if (cost <= 0) {
            return Status.DONE;
        }
        TrackDef costDef = TrackService.def(pick.asset().costTrack());
        TrackRecord costRecord = costDef == null ? null : record(player, costDef.id(), records);
        if (costRecord == null) {
            return Status.NO_POINTS;
        }
        long spent = spentOn(player, costDef.id(), records);
        if (spent + cost > pointsEarned(costDef, costRecord)) {
            return Status.NO_POINTS;
        }
        int cap = pick.asset().spendCap();
        return cap > 0 && spent + cost > cap ? Status.SPEND_CAP : Status.DONE;
    }

    /**
     * The points {@code player} has spent of {@code costTrackId}'s pool, on every pick priced in it: the picks the
     * fold's pool index holds for it ({@link TrackPicks#pricedIn}), never every pick of every track.
     */
    private static int spentOn(@Nonnull UUID player, @Nonnull String costTrackId,
            @Nonnull Map<String, TrackRecord> records) {
        return TrackPicks.spentOn(costTrackId, TrackPicks.pricedIn(costTrackId), id -> record(player, id, records));
    }

    /** Does any pick price itself in {@code trackId}'s points (a lower-cased track id)? One lookup in the pool index. */
    private static boolean pricedHere(@Nonnull String trackId) {
        return !TrackPicks.pricedIn(trackId).isEmpty();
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

    /**
     * Is {@code placement} somewhere {@code pick} is taken: one of the trainers its {@code Where} names that teach
     * now, or anywhere for a pick naming none that teaches ({@link PickTrainers#of}).
     */
    private static boolean at(@Nonnull TrackPicks.PickDef pick, @Nullable String placement) {
        List<String> trainers = PickTrainers.of(pick.asset());
        return trainers.isEmpty() || (placement != null && trainers.contains(TrackKey.normalize(placement)));
    }

    /**
     * Keep a change's knock-on: the epoch, the faces held in a stance that stopped counting freed ({@code
     * Stances.settle}: a face no longer owned after an undo, a respec or a swap), the grants, the event.
     */
    private static void changed(@Nonnull UUID player, @Nonnull Climb climb,
            @Nonnull ZigTrackPicksChangedEvent.Change change, @Nullable String pickId, @Nullable String slot,
            @Nonnull List<String> options) {
        knockOn(player, climb.ref());
        TrackEvents.firePicksChanged(player, climb.def().id(), change, pickId, slot, options);
    }

    /**
     * {@link #changed} for a write on several tracks at once (a kind respec, its undo): the knock-on once, then one
     * event per track, naming no pick.
     */
    private static void changedOn(@Nonnull UUID player, @Nonnull Ref<EntityStore> ref,
            @Nonnull Collection<String> trackIds, @Nonnull ZigTrackPicksChangedEvent.Change change) {
        knockOn(player, ref);
        for (String trackId : trackIds) {
            TrackEvents.firePicksChanged(player, trackId, change, null, null, List.of());
        }
    }

    /** The epoch, the stances settled and the grants rebuilt: what every change of picks keeps, once. */
    private static void knockOn(@Nonnull UUID player, @Nonnull Ref<EntityStore> ref) {
        GateEpochs.bumpPlayer(player);
        settleStances(player);
        TrackDerived.rebuild(ref.getStore(), ref);
    }

    /** A slot row's {@code Requires} asked of the player at {@code ref}, through the server's one evaluator. */
    @Nonnull
    private static Predicate<GateSpec> passer(@Nonnull Ref<EntityStore> ref) {
        GateQuery query = queryOf(ref);
        return spec -> StoreGates.passes(spec, query);
    }

    /** Free the faces {@code player} holds that a change of picks left uncounted; its own guard, never stopping it. */
    private static void settleStances(@Nonnull UUID player) {
        try {
            Stances.settle(player);
        } catch (Throwable t) {
            SafeLog.warn("[track] a player's stances could not be settled after a change of picks: " + t.getMessage());
        }
    }

    @Nullable
    private static Climb climb(@Nonnull UUID player, @Nullable String trackId) {
        TrackDef def = TrackService.def(trackId);
        if (def == null) {
            return null;
        }
        TrackKey key = TrackKey.player(player, def.asset().getId());
        TrackStore store = TrackStores.forKey(key);
        TrackRecord record = store == null ? null : store.get(key);
        Ref<EntityStore> ref = PlayerAccess.liveRef(player);
        return record == null || ref == null ? null : new Climb(def, key, store, record, ref);
    }

    @Nonnull
    private static GateQuery queryOf(@Nonnull Ref<EntityStore> ref) {
        return GateQuery.of(FactorContext.about(ref.getStore(), ref));
    }

    @Nonnull
    private static List<String> normalized(@Nonnull List<String> options) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String option : options) {
            String id = TrackKey.normalize(option);
            if (!id.isEmpty()) {
                out.add(id);
            }
        }
        return List.copyOf(out);
    }
}
