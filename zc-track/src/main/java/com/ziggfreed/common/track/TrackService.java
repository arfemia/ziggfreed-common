package com.ziggfreed.common.track;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.entity.PlayerActivity;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.progress.gate.GateEpochs;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.stats.StatIndexCache;
import com.ziggfreed.common.stats.StatMirror;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.track.asset.DerivedReading;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.asset.TrackConfig;
import com.ziggfreed.common.track.curve.CurveTable;
import com.ziggfreed.common.track.curve.TrackCurves;
import com.ziggfreed.common.track.event.TrackEvents;
import com.ziggfreed.common.track.gain.GainPipeline;
import com.ziggfreed.common.track.gain.RestedFactor;
import com.ziggfreed.common.track.pick.PickService;
import com.ziggfreed.common.track.world.TrackWorldRules;
import com.ziggfreed.common.util.SafeLog;

/**
 * The one writer and reader of climbs. Every write is {@link #add} (a gain or a loss, through the gain seam),
 * {@link #set} (an exact value, past the seam; held in the track's range for a value that already moved somewhere
 * else), {@link #prestige}, a migration's silent {@link #seed} into an empty climb and {@link #raiseBest}, or
 * {@link #markPaidBelow} and {@link #markPaidThrough}; every read is
 * {@link #read} (a live subject, on its thread) or
 * {@link #load} (anyone, from any thread). All of them go through the {@link TrackStore} the key's subject kind
 * has ({@link TrackStores}).
 *
 * <p><b>A gain</b> runs through the gain seam first ({@link TrackGain}, the library's {@code gain.GainPipeline}:
 * the track's named factors, compiled once per player and track); {@link #explain} is the same write saying what
 * each factor did.
 *
 * <p><b>A committed move</b> keeps the new record first. When a reading moved (the level, the best level or the
 * prestige count; {@link TrackChange#readingsMoved}) it then writes the level onto the track's {@code Mirror} stat
 * (where that stat loads; a reading no file ships is answered off the record alone) and moves the player's gate
 * epoch, since the track readings are {@code Player}-volatile and a verdict kept over them must be read again; a move inside one level (the value or its fraction alone) leaves both alone, which
 * keeps a stream of small gains off the gate's hot path. Only then are the unlock Claims it owes worked out, so a
 * reward gated on the track's own reading reads the move that pays it, and written ({@link TrackUnlocks}: marks
 * saved first, a Claim that cannot be written put back and saved again), and {@code ZigTrackChangedEvent} fires.
 * A move that changes nothing does none of it.
 *
 * <p><b>The value</b> is kept whole, with the fraction a gain left over carried into the next one, so
 * fractional gains add up exactly. A gain stops at the start of the track's {@code Cap} level, or of a lower cap a
 * factor set for this player ({@link GainCall#capAtLevel}), the fraction dropped there as the MMO's accumulator
 * does; a loss stops at the curve's level 1. Writes are the live
 * subject's own thread only; an offline player's climb is read, never written.
 *
 * <p><b>A derived track</b> ({@code Derived}) keeps no value: its readings read its counted sources live
 * ({@link TrackReading#isDerived}, {@link #derivation}, {@link TrackDerivation#counted}), a gain or a set on a Highest
 * one lands on its highest source (the first listed on a tie) and is that source's move in every way, one on a Sum one
 * is refused ({@code DERIVED_SUM}), and it never prestiges. Its {@code Unlocks} pay against its reading: after every
 * committed move of a source that moved a reading, and at every settle, its own record keeping the rows' paid marks.
 */
public final class TrackService {

    /** The prefix of a mirror's modifier key on the native stat, followed by the track id. */
    public static final String MIRROR_KEY_PREFIX = "ziggfreedcommon:track:";

    /** What a write did. */
    public enum Status {
        /** The climb moved. */
        CHANGED,
        /** Nothing moved: a gain at the cap, a loss at the bottom, a gain the seam landed as nothing. */
        UNCHANGED,
        /** No such track on this server: unknown, switched off, gated out, or its curve not loaded. */
        UNKNOWN,
        /** The player does not meet the track's {@code Requires}. */
        LOCKED,
        /** The subject is not live here (offline, between worlds), or no store keeps its kind. */
        NOT_LIVE,
        /** The write asked for nothing (a zero, or not a number). */
        ZERO,
        /** A prestige the track does not allow: no prestige, or every rank already taken. */
        NOT_ALLOWED,
        /** A prestige whose level the current climb has not reached yet. */
        NOT_READY,
        /** A write on a derived track that sums its sources: it holds nothing of its own, so nothing is written. */
        DERIVED_SUM
    }

    /**
     * What a write did, the move when one was committed, and what each gain factor did when {@link #explain} asked
     * (null otherwise).
     */
    public record Result(@Nonnull Status status, @Nullable TrackChange change, @Nullable GainBreakdown breakdown) {

        static Result of(@Nonnull Status status) {
            return new Result(status, null, null);
        }

        /** Did the climb move? */
        public boolean moved() {
            return status == Status.CHANGED;
        }

        /** This result with {@code explained} as its breakdown. */
        @Nonnull
        Result explained(@Nullable GainBreakdown explained) {
            return explained == null ? this : new Result(status, change, explained);
        }
    }

    /** The gain seam ({@link TrackGain}); the library's default is the gain pipeline. */
    @Nonnull
    private static volatile TrackGain gain = GainPipeline.INSTANCE;

    private TrackService() {
    }

    // ==================== the seam ====================

    /**
     * Put {@code pipeline} in front of every {@link #add} in place of the library's gain pipeline; null restores
     * the pipeline. One seam per server: a second install replaces the first. A consumer adding one factor
     * registers it ({@code gain.GainFactors}) instead.
     */
    public static void gain(@Nullable TrackGain pipeline) {
        gain = pipeline == null ? GainPipeline.INSTANCE : pipeline;
    }

    /** The gain seam in force. */
    @Nonnull
    public static TrackGain gain() {
        return gain;
    }

    // ==================== reads ====================

    /**
     * The usable track {@code trackId} names (any case): switched on, its id usable, its curve tabulated, and, for a
     * derived track, at least one source usable; null otherwise.
     */
    @Nullable
    public static TrackDef def(@Nullable String trackId) {
        TrackAsset track = TrackConfig.getInstance().live(trackId);
        CurveTable table = track == null ? null : TrackCurves.table(track.curveId());
        return table == null || !usable(track, table) ? null : new TrackDef(track, table);
    }

    /** Does {@code trackId} (any case) name a usable track, the one {@link #def} answers? */
    public static boolean isUsable(@Nullable String trackId) {
        return def(trackId) != null;
    }

    /**
     * The id of the Claim one level of an unlock row pays as, {@code <track>:<row key>:<level>}: what a page showing a
     * track's unlocks asks the Claims store for, the one id the pass writes.
     */
    @Nonnull
    public static String unlockClaimId(@Nonnull String trackId, @Nonnull String rowKey, int level) {
        return TrackUnlocks.claimId(trackId, rowKey, level);
    }

    /**
     * What one level of {@code unlock} pays on {@code trackId} (the track's id as its file spells it), as a page shows
     * it: its {@code Rewards} then its {@code Auto}, each {@code {Track}} filled as the pass fills it; null while the row
     * waits on an item no pack loads, since it pays nothing until the item ships.
     */
    @Nullable
    public static List<RewardSpec> unlockShown(@Nonnull String trackId, @Nonnull TrackAsset.Unlock unlock) {
        return TrackUnlocks.shown(unlock, trackId);
    }

    /** Every usable track, by {@code Order} then id. */
    @Nonnull
    public static List<TrackDef> defs() {
        List<TrackDef> out = new ArrayList<>();
        for (TrackAsset track : TrackConfig.getInstance().liveTracks()) {
            CurveTable table = TrackCurves.table(track.curveId());
            if (table != null && usable(track, table)) {
                out.add(new TrackDef(track, table));
            }
        }
        return out;
    }

    /** Is a loaded {@code track} usable: an ordinary one always, a derived one while one of its sources is? */
    private static boolean usable(@Nonnull TrackAsset track, @Nonnull CurveTable table) {
        return !track.isDerived() || TrackDerivations.of(track, table) != null;
    }

    /**
     * The derivation of the derived track {@code trackId} names (any case): how it reads its sources and which of
     * them are usable, in order. Null for an ordinary track and an unusable one. Kept until a track or curve fold.
     */
    @Nullable
    public static TrackDerivation derivation(@Nullable String trackId) {
        TrackAsset track = TrackConfig.getInstance().live(trackId);
        if (track == null || !track.isDerived()) {
            return null;
        }
        CurveTable table = TrackCurves.table(track.curveId());
        return table == null ? null : TrackDerivations.of(track, table);
    }

    /**
     * The usable derived tracks that read {@code trackId} (any case), by {@code Order} then id: whose reading a move
     * of {@code trackId} may have moved. Empty for none. Kept until a track or curve fold.
     */
    @Nonnull
    public static List<TrackDef> derivedOver(@Nullable String trackId) {
        return TrackDerivations.over(trackId);
    }

    /**
     * {@code key}'s climb read on its live subject's own thread, or null when the track is not usable, the
     * subject is not live here, or no store keeps its kind. A derived track's reading carries each source's, read
     * for the same subject.
     */
    @Nullable
    public static TrackReading read(@Nonnull TrackKey key) {
        TrackDef def = def(key.track());
        TrackStore store = def == null ? null : TrackStores.forKey(key);
        TrackRecord record = store == null ? null : store.get(key);
        if (record == null) {
            return null;
        }
        TrackDerivation derivation = def.asset().isDerived() ? derivation(def.asset().getId()) : null;
        if (derivation == null) {
            return new TrackReading(key, def, record);
        }
        List<TrackDef> counted = derivation.counted();
        List<TrackReading> sources = new ArrayList<>(counted.size());
        for (TrackDef source : counted) {
            TrackKey sourceKey = key.onTrack(source.id());
            TrackRecord kept = store.get(sourceKey);
            if (kept == null) {
                return null;
            }
            sources.add(new TrackReading(sourceKey, source, kept));
        }
        return new TrackReading(key, def, record, sources);
    }

    /**
     * The next level {@code key}'s track pays an unlock at, above the best level its climb ever reached (the one
     * the unlocks pay against; a derived track's, the best level its counted sources read, as {@code payDerived}
     * pays it): what a page shows a player as the reward they are climbing toward. 0 when no row that pays something
     * is left above it, the track is not usable, or the subject is not live here. On the live subject's own thread.
     */
    public static int nextUnlockLevel(@Nonnull TrackKey key) {
        TrackReading reading = read(key);
        return reading == null ? 0 : reading.def().asset().nextUnlockAbove(reading.best());
    }

    /**
     * {@code key}'s climb, live or not, from any thread; null (completed) when the track is not usable or no store
     * keeps its subject's kind. An offline player's climb is read from their saved file; a derived track's sources
     * are read the same way.
     */
    @Nonnull
    public static CompletableFuture<TrackReading> load(@Nonnull TrackKey key) {
        TrackDef def = def(key.track());
        TrackStore store = def == null ? null : TrackStores.forKey(key);
        if (store == null) {
            return CompletableFuture.completedFuture(null);
        }
        TrackDerivation derivation = def.asset().isDerived() ? derivation(def.asset().getId()) : null;
        if (derivation == null) {
            return store.load(key).thenApply(record -> new TrackReading(key, def, record));
        }
        List<TrackDef> counted = derivation.counted();
        List<TrackKey> keys = new ArrayList<>();
        List<CompletableFuture<TrackRecord>> loads = new ArrayList<>();
        for (TrackDef source : counted) {
            TrackKey sourceKey = key.onTrack(source.id());
            keys.add(sourceKey);
            loads.add(store.load(sourceKey));
        }
        CompletableFuture<TrackRecord> own = store.load(key);
        return CompletableFuture.allOf(loads.toArray(new CompletableFuture<?>[0])).thenCombine(own,
                (ignored, record) -> {
                    List<TrackReading> sources = new ArrayList<>(keys.size());
                    for (int i = 0; i < keys.size(); i++) {
                        sources.add(new TrackReading(keys.get(i), counted.get(i), loads.get(i).join()));
                    }
                    return new TrackReading(key, def, record, sources);
                });
    }

    /**
     * Where a write on the derived track {@code key} names lands: its highest source's climb under Highest (the first
     * listed on a tie, read live), or a refusal: {@code DERIVED_SUM} under Sum, {@code NOT_LIVE} when a source's
     * climb cannot be read here.
     */
    @Nonnull
    private static Forward forward(@Nonnull TrackKey key, @Nonnull TrackDerivation derivation) {
        if (derivation.reading() == DerivedReading.SUM) {
            return new Forward(null, Status.DERIVED_SUM);
        }
        TrackStore store = TrackStores.forKey(key);
        if (store == null) {
            return new Forward(null, Status.NOT_LIVE);
        }
        boolean[] unread = {false};
        // The first counted source at the highest current level, as the Highest reading reads it.
        TrackDef target = derivation.writeTarget(source -> {
            TrackRecord kept = store.get(key.onTrack(source.id()));
            if (kept == null) {
                unread[0] = true;
                return 0;
            }
            return source.level(kept);
        });
        return unread[0] || target == null ? new Forward(null, Status.NOT_LIVE)
                : new Forward(key.onTrack(target.id()), Status.CHANGED);
    }

    /** Where a derived write lands ({@code key}), or why it lands nowhere ({@code refused}). */
    private record Forward(@Nullable TrackKey key, @Nonnull Status refused) {
    }

    // ==================== writes ====================

    /**
     * Move {@code key}'s climb by {@code amount} (negative to lose), through the gain seam: the one write path
     * every gain takes. On the live subject's own thread.
     *
     * @param source what asked: a reward's source id, {@code admin}, a moment's own label
     */
    @Nonnull
    public static Result add(@Nonnull TrackKey key, double amount, @Nonnull String source) {
        return add(key, amount, source, false);
    }

    /**
     * {@link #add}, saying what each gain factor did ({@link Result#breakdown()}): the breakdown is built only on
     * this path, never on an ordinary gain.
     */
    @Nonnull
    public static Result explain(@Nonnull TrackKey key, double amount, @Nonnull String source) {
        return add(key, amount, source, true, false);
    }

    /**
     * Move {@code key}'s climb by {@code amount} as it is, past every gain factor that scales a gain: a reward priced
     * in minutes of play (R618), whose worth was set when it was earned, so no bonus, boost, prestige extra or rested
     * pool scales it. The world's multiplier for the track still applies, a factor that stops the gain (a world paying
     * nothing, a switched-off track) still stops it, a factor's lower level cap (a permission's) still holds, the
     * track's {@code Requires} is asked and its {@code Cap} holds, and the move is kept and announced as a gain's is;
     * the idle factor never stops it (a collect or a use is activity). On the live subject's own thread.
     *
     * @param source what asked: a reward's source id, {@code admin}
     */
    @Nonnull
    public static Result addExact(@Nonnull TrackKey key, double amount, @Nonnull String source) {
        return add(key, amount, source, false, true);
    }

    @Nonnull
    private static Result add(@Nonnull TrackKey key, double amount, @Nonnull String source, boolean explain) {
        return add(key, amount, source, explain, false);
    }

    /**
     * Would an exact gain ({@link #addExact}) move {@code key}'s climb now: an ordinary usable track whose climb is
     * read here, its {@code Requires} met, no factor stopping a gain on it, its world paying on it, and the climb
     * below both its {@code Cap} and any lower level cap a factor sets. What a page offering a choice of tracks (a
     * lamp's picker) asks, so it never offers one that would take nothing. Writes nothing; the live subject's thread.
     */
    public static boolean paysExactly(@Nonnull TrackKey key) {
        TrackDef def = def(key.track());
        TrackStore store = def == null || def.asset().isDerived() ? null : TrackStores.forKey(key);
        TrackRecord before = store == null ? null : store.get(key);
        if (before == null) {
            return false;
        }
        Ref<EntityStore> ref = liveRef(key);
        if (!meetsRequires(def, ref)) {
            return false;
        }
        GainCall trial = trial(key, def, before, ref, 1.0, "trial", false);
        if (!(trial.landed() > 0.0) || atTop(trial)) {
            return false;
        }
        World world = ref == null ? null : ref.getStore().getExternalData().getWorld();
        return TrackWorldRules.gainMultiplier(world, def.asset().getId(), def.asset().category(),
                def.asset().pooled()) > 0.0;
    }

    /**
     * What a gain of {@code asked} would pay {@code key}'s climb now, and why: the track's {@code Requires} and then the
     * very chain a gain runs, on a trial call that is thrown away, so the answer cannot part from the payment. Nothing is
     * kept, announced, spent or counted. A derived track answers for the source a gain on it would land on. What a page
     * explaining a player's gain asks; it is the answer of this moment (a boost may end, a player may go idle).
     *
     * <p>Call it on the live player's own world thread alone, as a gain is: their climb, stats and boosts are read there.
     * It runs the whole chain, so a page asks as it paints, never every tick.
     */
    @Nonnull
    public static GainPreview preview(@Nonnull TrackKey key, double asked) {
        TrackDef def = def(key.track());
        if (def == null || !Double.isFinite(asked) || !(asked > 0.0)) {
            return GainPreview.none(key, asked, GainPreview.Status.UNAVAILABLE);
        }
        TrackDerivation derivation = def.asset().isDerived() ? derivation(def.asset().getId()) : null;
        if (derivation != null) {
            TrackKey to = forward(key, derivation).key();
            return to == null ? GainPreview.none(key, asked, GainPreview.Status.UNAVAILABLE) : preview(to, asked);
        }
        TrackStore store = TrackStores.forKey(key);
        TrackRecord before = store == null ? null : store.get(key);
        if (before == null) {
            return GainPreview.none(key, asked, GainPreview.Status.UNAVAILABLE);
        }
        Ref<EntityStore> ref = liveRef(key);
        if (!meetsRequires(def, ref)) {
            return GainPreview.none(key, asked, GainPreview.Status.LOCKED);
        }
        GainCall trial = trial(key, def, before, ref, asked, GainPreview.SOURCE, true);
        if (atTop(trial)) {
            return GainPreview.none(key, asked, GainPreview.Status.AT_TOP);
        }
        double landed = Double.isFinite(trial.landed()) ? Math.max(0.0, trial.landed()) : 0.0;
        List<GainTerm> terms = trial.terms();
        if (!GainTerm.foldsTo(terms, asked, landed)) {
            // Only a consumer's own seam in place of the pipeline: what it did is one multiplier with no name.
            terms = List.of(GainTerm.ofStep("", landed / asked));
        }
        long room = Math.max(0L, ceiling(def, trial.capLevel()) - before.value());
        return new GainPreview(key, asked, landed, room,
                landed > 0.0 ? GainPreview.Status.PAYS : GainPreview.Status.STOPPED,
                landed > 0.0 ? null : trial.stoppedAt(), terms);
    }

    /** Does the player at {@code ref} meet {@code def}'s {@code Requires}? True for none, and for no player here. */
    private static boolean meetsRequires(@Nonnull TrackDef def, @Nullable Ref<EntityStore> ref) {
        GateSpec requires = def.asset().liveRequires();
        return requires == null || ref == null
                || StoreGates.passes(requires, GateQuery.of(FactorContext.about(ref.getStore(), ref)));
    }

    /**
     * The one trial: a gain of {@code asked} run through the seam on a call that is thrown away, so nothing it writes is
     * kept. What the seam made of it is the call's {@code landed}, {@code asked} itself when the seam failed (as a gain
     * then lands), with the level cap, terms and stop its steps left on it.
     */
    @Nonnull
    private static GainCall trial(@Nonnull TrackKey key, @Nonnull TrackDef def, @Nonnull TrackRecord before,
            @Nullable Ref<EntityStore> ref, double asked, @Nonnull String source, boolean explain) {
        GainCall trial = new GainCall(key, def, before, ref, asked, source, explain);
        double through;
        try {
            through = gain.apply(trial);
        } catch (Throwable t) {
            through = asked;
        }
        trial.landed(through);
        return trial;
    }

    /** Does {@code trial}'s climb stand at the track's cap, or at a lower one a step set for this player? */
    private static boolean atTop(@Nonnull GainCall trial) {
        int level = trial.def().level(trial.before());
        return level >= trial.def().capLevel() || (trial.capLevel() > 0 && level >= trial.capLevel());
    }

    @Nonnull
    private static Result add(@Nonnull TrackKey key, double amount, @Nonnull String source, boolean explain,
            boolean exact) {
        // The track and the fold epoch in one snapshot, every consumer's catch-up run at that epoch first.
        TrackEpoch.Read<TrackDef> at = TrackCatchUps.caughtUp(key);
        TrackDef def = at.state();
        if (def == null) {
            return Result.of(Status.UNKNOWN);
        }
        if (!Double.isFinite(amount) || amount == 0.0) {
            return Result.of(Status.ZERO);
        }
        TrackDerivation derivation = def.asset().isDerived() ? derivation(def.asset().getId()) : null;
        if (derivation != null) {
            // A derived track holds no value: the gain lands on its highest source, through that one's own factors.
            Forward to = forward(key, derivation);
            return to.key() == null ? Result.of(to.refused()) : add(to.key(), amount, source, explain, exact);
        }
        TrackStore store = TrackStores.forKey(key);
        TrackRecord before = store == null ? null : store.get(key);
        if (before == null) {
            return Result.of(Status.NOT_LIVE);
        }
        Ref<EntityStore> ref = liveRef(key);
        if (!meetsRequires(def, ref)) {
            return Result.of(Status.LOCKED);
        }
        GainCall call = new GainCall(key, def, before, ref, amount, source, explain);
        double landed;
        try {
            landed = exact ? exactly(call) : gain.apply(call);
        } catch (Throwable t) {
            SafeLog.warn("[track] the gain seam failed on '" + key.track() + "', so the gain lands as asked: "
                    + t.getMessage());
            call.record(before);
            landed = amount;
        }
        if (!Double.isFinite(landed)) {
            landed = 0.0;
        }
        TrackRecord base = call.record();
        TrackRecord after = landed == 0.0 ? base : moved(def, base, landed, call.capLevel());
        if (after.equals(before)) {
            return Result.of(Status.UNCHANGED).explained(explain ? breakdown(call, landed, before, after) : null);
        }
        after = reachedOn(def, before, after, System.currentTimeMillis());
        Result result = commit(store, key, def, before, after, source, ref, amount, at.epoch());
        return result.explained(explain ? breakdown(call, landed, before, after) : null);
    }

    /**
     * What an exact gain lands as ({@link #addExact}): a gain as asked times the world's multiplier for the track
     * (where the player stands), a loss as asked. The gain seam is still asked on a trial call that changes nothing
     * (its record and breakdown thrown away): a factor that stops the gain (a world paying nothing, a switched-off
     * track, a gate a consumer's factor keeps) stops this one, and a factor's lower level cap
     * ({@link GainCall#capAtLevel}, a permission's) holds it; every factor that only scales a gain (a bonus, a boost,
     * the prestige extra, the rested pool) is passed over. An exact gain is a player's own collect or use, so it counts
     * as activity first, and the idle factor never stops it.
     */
    private static double exactly(@Nonnull GainCall call) {
        double asked = call.asked();
        if (!(asked > 0.0)) {
            return asked;
        }
        if (call.playerId() != null) {
            PlayerActivity.acted(call.playerId(), System.currentTimeMillis());
        }
        GainCall trial = trial(call.key(), call.def(), call.before(), call.ref(), asked, call.source(), false);
        if (!(trial.landed() > 0.0)) {
            return 0.0;
        }
        if (trial.capLevel() > 0) {
            call.capAtLevel(trial.capLevel());
        }
        Ref<EntityStore> ref = call.ref();
        World world = ref == null ? null : ref.getStore().getExternalData().getWorld();
        double multiplier = TrackWorldRules.gainMultiplier(world, call.def().asset().getId(),
                call.track().category(), call.def().asset().pooled());
        return Double.isFinite(multiplier) ? asked * Math.max(0.0, multiplier) : asked;
    }

    /**
     * Put {@code key}'s climb at exactly {@code value}, with {@code fraction} carried into the next gain, past the
     * gain seam: what an admin's set, a consumer's raw write and a one-time move from an older system call, where no
     * factor may scale the number and the track's own {@code Requires} is not asked. A value below the curve's level
     * 1 reads as that floor; the track's {@code Cap} does not hold it, so a move from a system that let a climb run
     * further keeps every point. The best level is raised to where the value now stands and never lowered. Then the
     * move is kept and announced as a gain is (the mirror, the gate epoch, the unlock Claims it owes, and
     * {@code ZigTrackChangedEvent}, whose {@code asked} is how far the value moved): a caller moving a climb an older
     * system already paid for marks those rows first ({@link #markPaidBelow}). A set on a derived track lands on its
     * highest source as a gain does, and one on a Sum track is refused ({@code DERIVED_SUM}). On the live subject's
     * own thread.
     *
     * @param source what asked: {@code admin}, a consumer's own label, a migration's id
     */
    @Nonnull
    public static Result set(@Nonnull TrackKey key, long value, double fraction, @Nonnull String source) {
        TrackEpoch.Read<TrackDef> at = TrackCatchUps.caughtUp(key);
        TrackDef def = at.state();
        if (def == null) {
            return Result.of(Status.UNKNOWN);
        }
        TrackDerivation derivation = def.asset().isDerived() ? derivation(def.asset().getId()) : null;
        if (derivation != null) {
            Forward to = forward(key, derivation);
            return to.key() == null ? Result.of(to.refused()) : set(to.key(), value, fraction, source);
        }
        TrackStore store = TrackStores.forKey(key);
        TrackRecord before = store == null ? null : store.get(key);
        if (before == null) {
            return Result.of(Status.NOT_LIVE);
        }
        long held = Math.max(def.table().minimum(), value);
        double carried = Double.isFinite(fraction) && fraction > 0.0 && fraction < 1.0 ? fraction : 0.0;
        TrackRecord after = before.withValue(held, carried)
                .withBest(Math.max(def.best(before), def.table().levelOf(held)));
        if (after.equals(before)) {
            return Result.of(Status.UNCHANGED);
        }
        return commit(store, key, def, before, after, source, liveRef(key), (double) (held - before.value()),
                at.epoch());
    }

    @Nonnull
    private static GainBreakdown breakdown(@Nonnull GainCall call, double landed, @Nonnull TrackRecord before,
            @Nonnull TrackRecord after) {
        return new GainBreakdown(call.key(), call.asked(), landed, after.value() - before.value(), call.explained());
    }

    /**
     * Start {@code key}'s climb again (R582, R615): the current value back to where a new climb starts, the
     * prestige count up one, the best level ever reached kept, so every gate and every unlock paid stays. The nth
     * prestige needs the current level at the track's {@code Prestige.Base} plus n. The picks its
     * {@code Prestige.Resets} group resets, kind by kind (R852, R876: by default the tree's picks and Techniques),
     * follow the track's build setting ({@link TrackDef#prestigeBuild}, R641): {@code Keep} leaves them,
     * {@code Remember} puts each slot aside to be offered again preselected as its level comes back, {@code Clear}
     * clears them; every other pick ({@code PickService.keptThroughPrestige}: by default the Mastery row, what a
     * trainer taught and learned abilities) stays under every build, held by design even when a gate it once met (a
     * branch's points) no longer is: nothing re-gates it, at the rebuild or after. The Resets group governs a
     * prestige alone; a respec clears every pick but what a trainer taught. The value the climb stood at is kept as
     * its {@code prestigedFrom} (the highest of every prestige's), for a consumer that keeps a copy of the climb for a
     * build knowing no prestige. Then the player's grants are rebuilt and the track's undo window closes
     * ({@code PickService.prestiged}). On the live subject's own thread.
     */
    @Nonnull
    public static Result prestige(@Nonnull TrackKey key, @Nonnull String source) {
        TrackEpoch.Read<TrackDef> at = TrackCatchUps.caughtUp(key);
        TrackDef def = at.state();
        if (def == null) {
            return Result.of(Status.UNKNOWN);
        }
        TrackStore store = TrackStores.forKey(key);
        TrackRecord before = store == null ? null : store.get(key);
        if (before == null) {
            return Result.of(Status.NOT_LIVE);
        }
        TrackAsset track = def.asset();
        int done = before.prestige();
        if (track.isDerived() || !track.prestigeOpen() || done >= track.prestigeRanks()) {
            return Result.of(Status.NOT_ALLOWED);
        }
        int level = def.level(before);
        if (level < track.prestigeLevel(done + 1)) {
            return Result.of(Status.NOT_READY);
        }
        TrackRecord after = before.withBest(def.best(before)).withValue(def.start(), 0.0).withPrestige(done + 1)
                .withPrestigedFrom(Math.max(before.prestigedFrom(), before.value()))
                .withPicks(before.picks().afterPrestige(def.prestigeBuild(), PickService.keptThroughPrestige(def)));
        Result result = commit(store, key, def, before, after, source, liveRef(key), Double.NaN, at.epoch());
        UUID playerId = key.playerId();
        if (result.moved() && playerId != null && key.isDefault()) {
            PickService.prestiged(playerId, def, !after.picks().equals(before.picks()));
        }
        return result;
    }

    /**
     * Mark every unlock row of {@code key}'s track paid through the level below {@code level}, so no Claim is
     * written for a level under it: what a one-time migration calls for a player whose rewards an older system
     * already paid. Marks only rise; nothing is paid or announced. On the live subject's own thread.
     *
     * @return how many rows' marks moved, or -1 when the track is not usable or the subject is not live here
     */
    public static int markPaidBelow(@Nonnull TrackKey key, int level) {
        TrackDef def = def(key.track());
        if (def == null) {
            return -1;
        }
        Set<String> rows = new LinkedHashSet<>();
        for (TrackAsset.Unlock unlock : def.asset().unlocks()) {
            rows.add(unlock.key());
        }
        return markPaidThrough(key, rows, level - 1);
    }

    /**
     * Mark the rows {@code rows} keys (a row's key, as {@link TrackAsset.Unlock#key()} spells it, or a mark a
     * module keeps on the record under a key of its own) paid through {@code level} on {@code key}'s climb.
     * Marks only rise; nothing is paid or announced. On the live subject's own thread.
     *
     * @return how many rows' marks moved, or -1 when the track is not usable or the subject is not live here
     */
    public static int markPaidThrough(@Nonnull TrackKey key, @Nonnull Collection<String> rows, int level) {
        TrackDef def = def(key.track());
        TrackStore store = def == null ? null : TrackStores.forKey(key);
        TrackRecord before = store == null ? null : store.get(key);
        if (before == null) {
            return -1;
        }
        Set<String> keys = new LinkedHashSet<>();
        for (String row : rows) {
            String normalized = TrackKey.normalize(row);
            if (!normalized.isEmpty()) {
                keys.add(normalized);
            }
        }
        TrackRecord after = before.withAllPaidThrough(keys, level);
        if (after.equals(before)) {
            return 0;
        }
        int moved = 0;
        for (String row : keys) {
            if (after.paidThrough(row) != before.paidThrough(row)) {
                moved++;
            }
        }
        return store.put(key, after) ? moved : -1;
    }

    /**
     * Raise {@code key}'s best level to {@code level} when it stands lower: what a one-time import calls when the
     * older system's record says the subject once stood higher than the climb it merged into shows. The best level
     * only rises; nothing is paid or announced, so an unlock Claim the higher best now owes is parked at the
     * player's next settle, as after a {@link #seed}; the mirror stat is written and the player's gate epoch moved,
     * since a reading moved. On the live subject's own thread.
     *
     * @return true when it rose
     */
    public static boolean raiseBest(@Nonnull TrackKey key, int level) {
        TrackDef def = def(key.track());
        TrackStore store = def == null ? null : TrackStores.forKey(key);
        TrackRecord before = store == null ? null : store.get(key);
        if (before == null) {
            return false;
        }
        TrackRecord after = before.withBest(level);
        if (after.equals(before) || !store.put(key, after)) {
            return false;
        }
        Ref<EntityStore> ref = liveRef(key);
        if (ref != null && key.isDefault()) {
            mirror(ref, def, after);
        }
        GateEpochs.bumpPlayer(key.playerId());
        return true;
    }

    /**
     * Put {@code key}'s {@code prestigedFrom} (the value a prestige started the climb again from) at {@code value}, 0
     * or more: a migration's silent move of it, for a consumer that keeps a copy of the climb for a build knowing no
     * prestige and found that copy moved there (XP earned on the older build while the player was back on it), so the
     * copy and the climb keep agreeing. No reading moves (the level, best and prestige count stand), so nothing is paid,
     * announced or mirrored. On the live subject's own thread.
     *
     * @return true when it moved
     */
    public static boolean setPrestigedFrom(@Nonnull TrackKey key, long value) {
        TrackDef def = def(key.track());
        TrackStore store = def == null ? null : TrackStores.forKey(key);
        TrackRecord before = store == null ? null : store.get(key);
        if (before == null) {
            return false;
        }
        TrackRecord after = before.withPrestigedFrom(value);
        return !after.equals(before) && store.put(key, after);
    }

    /**
     * Put {@code key}'s current climb at {@code value} held between the curve's level 1 and the track's ceiling, the
     * fraction dropped: what a write that already happened somewhere else is folded in as (an engine value an admin
     * moved, which the track's own value follows, never past the track's top). Otherwise the exact write
     * {@link #set(TrackKey, long, double, String)} is: kept, paid and announced, with no {@code Requires} asked,
     * since it already happened. On the live subject's own thread.
     *
     * @param source what moved it: {@code native}, {@code admin}
     */
    @Nonnull
    public static Result set(@Nonnull TrackKey key, long value, @Nonnull String source) {
        TrackDef def = def(key.track());
        return def == null ? Result.of(Status.UNKNOWN) : set(key, inRange(def, value), 0.0, source);
    }

    /**
     * Keep {@code record} as {@code key}'s climb when nothing is on record for it yet: the one-time import of a
     * climb an older system kept. Its value is held between the curve's level 1 and the track's ceiling, its best
     * level raised to where that value stands, and the marks it carries kept as the older system's word on what
     * it already paid. Nothing is paid, announced or credited, so an import is silent; the mirror stat is written
     * and the player's gate epoch moved, since a reading may have moved. A climb already on record is never
     * overwritten ({@code UNCHANGED}). On the live subject's own thread.
     *
     * @param source what imported it
     */
    @Nonnull
    public static Result seed(@Nonnull TrackKey key, @Nonnull TrackRecord record, @Nonnull String source) {
        TrackDef def = def(key.track());
        if (def == null) {
            return Result.of(Status.UNKNOWN);
        }
        TrackStore store = TrackStores.forKey(key);
        TrackRecord before = store == null ? null : store.get(key);
        if (before == null) {
            return Result.of(Status.NOT_LIVE);
        }
        if (!before.isEmpty()) {
            return Result.of(Status.UNCHANGED);
        }
        long value = inRange(def, record.value());
        TrackRecord after = record.withValue(value, 0.0).withBest(def.table().levelOf(value));
        if (after.equals(before)) {
            return Result.of(Status.UNCHANGED);
        }
        if (!store.put(key, after)) {
            return Result.of(Status.NOT_LIVE);
        }
        Ref<EntityStore> ref = liveRef(key);
        if (ref != null && key.isDefault()) {
            mirror(ref, def, after);
        }
        GateEpochs.bumpPlayer(key.playerId());
        return new Result(Status.CHANGED, new TrackChange(key, def, before, after, source, 0), null);
    }

    /**
     * A player's settle at login (and after any world entry): every usable track's level written onto its mirror
     * stat, and every unlock Claim owed and not yet parked (a row added since, a pass that stopped at its limit,
     * or a Claim that could not be written) parked now. On the player's world thread.
     */
    public static void settle(@Nonnull UUID playerId) {
        Ref<EntityStore> ref = PlayerAccess.liveRef(playerId);
        if (ref == null) {
            return;
        }
        // How long the player was away, asked once per login: a world change counts none.
        TrackComponent held = PlayerTrackStore.live(ref.getStore(), ref);
        long nowMs = System.currentTimeMillis();
        long awayMs = held == null ? 0L : held.takeAwayMs(nowMs);
        TrackAway.took(playerId, awayMs, nowMs);
        for (TrackDef def : defs()) {
            if (def.asset().isDerived()) {
                // A derived track keeps no climb, so nothing of its own to mirror or fill; its rows pay on its reading.
                if (!def.asset().unlocks().isEmpty()) {
                    payDerived(TrackKey.player(playerId, def.asset().getId()), playerId, ref);
                }
                continue;
            }
            TrackKey key = TrackKey.player(playerId, def.asset().getId());
            TrackStore store = TrackStores.forKey(key);
            TrackRecord record = store == null ? null : store.get(key);
            if (record == null) {
                continue;
            }
            TrackAsset.Rested rested = def.asset().rested();
            if (rested != null && awayMs > 0L) {
                TrackRecord filled = record.withRested(RestedFactor.fillFor(def, record, rested, awayMs));
                if (filled != record && store.put(key, filled)) {
                    record = filled;
                }
            }
            mirror(ref, def, record);
            if (def.asset().paysClaims()) {
                keepPaying(store, key, def, record, record, def.best(record), playerId, queryOf(ref), subjectOf(ref));
            }
        }
    }

    /**
     * Pay the unlock rows of the derived track {@code key} names against its reading now: its own record keeps each
     * row's paid mark (it holds no value), read against the best level its counted sources read
     * ({@link TrackReading#best}), so a row pays each level once as the reading reaches it, and a source dropping out
     * of the count pays nothing twice when it comes back. Nothing when the track has no rows, a source's climb cannot
     * be read here, or the subject is not live. On the live subject's own thread; never throws.
     */
    private static void payDerived(@Nonnull TrackKey key, @Nonnull UUID playerId, @Nullable Ref<EntityStore> ref) {
        try {
            TrackReading reading = read(key);
            if (reading == null || !reading.isDerived() || reading.def().asset().unlocks().isEmpty()) {
                return;
            }
            TrackStore store = TrackStores.forKey(key);
            if (store == null) {
                return;
            }
            keepPaying(store, key, reading.def(), reading.record(), reading.record(), reading.best(), playerId,
                    ref == null ? null : queryOf(ref), ref == null ? null : subjectOf(ref));
        } catch (Throwable t) {
            SafeLog.warn("[track] the unlocks of the derived track '" + key.track() + "' could not be paid for "
                    + playerId + ": " + t.getMessage());
        }
    }

    // ==================== the pieces ====================

    /**
     * {@code after} with the level a gain raised the climb to stamped at {@code nowMs} ({@link TrackRecord#reached}),
     * pure: only when the level rose from {@code before}'s; a move that keeps or lowers the level keeps the stamp it
     * had, which a page reads only while the climb stands at its level. Only a gain stamps: a set, a seed or a
     * migration's move never says a level was reached today.
     */
    @Nonnull
    static TrackRecord reachedOn(@Nonnull TrackDef def, @Nonnull TrackRecord before, @Nonnull TrackRecord after,
            long nowMs) {
        int level = def.level(after);
        return level > def.level(before) ? after.withReached(new TrackRecord.Reached(level, nowMs)) : after;
    }

    /** {@code value} held between the curve's level 1 and the track's ceiling. */
    private static long inRange(@Nonnull TrackDef def, long value) {
        return Math.max(def.table().minimum(), Math.min(def.ceiling(), value));
    }

    /** The most a gain carries a climb to: {@code def}'s ceiling, or the start of a lower {@code capLevel} (0 for none). */
    private static long ceiling(@Nonnull TrackDef def, int capLevel) {
        return capLevel >= 1 ? Math.min(def.ceiling(), def.table().ceiling(capLevel)) : def.ceiling();
    }

    /**
     * {@code before} moved by {@code amount}, pure: the fraction carried, a gain stopped at the track's ceiling
     * (the fraction dropped there), a loss stopped at the curve's level 1, and the best level raised to wherever
     * the value now stands.
     */
    @Nonnull
    static TrackRecord moved(@Nonnull TrackDef def, @Nonnull TrackRecord before, double amount) {
        return moved(def, before, amount, 0);
    }

    /**
     * {@link #moved(TrackDef, TrackRecord, double)} with a gain also stopped at the start of {@code capLevel} (a
     * factor's per-player cap, {@link GainCall#capAtLevel}; 0 for none), under the track's own ceiling.
     */
    @Nonnull
    static TrackRecord moved(@Nonnull TrackDef def, @Nonnull TrackRecord before, double amount, int capLevel) {
        long ceiling = ceiling(def, capLevel);
        long floor = def.table().minimum();
        double accumulated = before.fraction() + amount;
        long whole = (long) accumulated;
        double fraction = accumulated - whole;
        long value = before.value();
        if (amount > 0) {
            if (value >= ceiling) {
                return before.withValue(value, 0.0);
            }
            value = CurveTable.saturatingAdd(value, whole);
            if (value >= ceiling) {
                value = ceiling;
                fraction = 0.0;
            }
        } else {
            if (value <= floor) {
                return before.withValue(value, 0.0);
            }
            value = CurveTable.saturatingAdd(value, whole);
            if (value <= floor) {
                value = floor;
                fraction = 0.0;
            }
        }
        TrackRecord moved = before.withValue(value, fraction);
        // The best the record holds READS as its level when nothing is on record, so it is kept as read: a loss
        // never lowers it.
        return moved.withBest(Math.max(def.best(before), def.table().levelOf(value)));
    }

    /**
     * Keep a move and announce it: the move itself first, and, when a reading moved, the mirror and the epoch, so
     * the unlock pass after it reads the new climb (a reward gated on this track's own level sees the level that
     * pays it); then the Claims it owes, marks saved before Claims; the event always, carrying {@code epoch}, the fold
     * epoch the write read its track under ({@link TrackCatchUps#caughtUp}).
     */
    @Nonnull
    private static Result commit(@Nonnull TrackStore store, @Nonnull TrackKey key, @Nonnull TrackDef def,
            @Nonnull TrackRecord before, @Nonnull TrackRecord after, @Nonnull String source,
            @Nullable Ref<EntityStore> ref, double asked, long epoch) {
        UUID playerId = key.playerId();
        if (!store.put(key, after)) {
            return Result.of(Status.NOT_LIVE);
        }
        // A move of the value is what any reading reads; a move of the rested pool alone (a gain the cap stopped
        // after the pool paid) is kept and announced the same way.
        TrackChange moved = new TrackChange(key, def, before, after, source, 0);
        if (moved.readingsMoved()) {
            if (ref != null && key.isDefault()) {
                mirror(ref, def, after);
            }
            GateEpochs.bumpPlayer(playerId);
        }
        TrackRecord kept = after;
        int claims = 0;
        if (playerId != null && key.isDefault() && def.asset().paysClaims()) {
            // A refused save of the marks writes no Claim; the settle at the next login pays what is owed.
            TrackUnlocks.Parked parked = keepPaying(store, key, def, after, after, def.best(after), playerId,
                    ref == null ? null : queryOf(ref), ref == null ? null : subjectOf(ref));
            if (parked != null) {
                kept = parked.record();
                claims = parked.claims();
            }
        }
        if (playerId != null && key.isDefault() && moved.readingsMoved()) {
            // A derived track reading this one may have reached a level its rows pay at.
            for (TrackDef over : derivedOver(def.id())) {
                if (!over.asset().unlocks().isEmpty()) {
                    payDerived(key.onTrack(over.id()), playerId, ref);
                }
            }
        }
        TrackChange change = claims == 0 && kept == after ? moved
                : new TrackChange(key, def, before, kept, source, claims);
        TrackEvents.fireChanged(change, asked, epoch);
        return new Result(Status.CHANGED, change, null);
    }

    /**
     * Keep {@code record} with the unlock Claims it owes up to {@code best} (its best level; a derived track's, its
     * reading's), in the order that never loses or doubles one: the moved marks saved first (when they differ from
     * {@code stored}, what the store holds now), then each level's on-the-spot grants made through {@code subject} and
     * its Claim written, and the record saved again when either could not land and its row's mark was put back, so the
     * next pass pays it.
     *
     * @return what was kept and how many Claims were written, or null when the store refused the first save
     */
    @Nullable
    private static TrackUnlocks.Parked keepPaying(@Nonnull TrackStore store, @Nonnull TrackKey key,
            @Nonnull TrackDef def, @Nonnull TrackRecord stored, @Nonnull TrackRecord record, int best,
            @Nonnull UUID playerId, @Nullable GateQuery query, @Nullable Subject subject) {
        TrackUnlocks.Plan plan = TrackUnlocks.plan(playerId, query, def, record, best);
        if (!plan.record().equals(stored) && !store.put(key, plan.record())) {
            return null;
        }
        if (plan.owed().isEmpty()) {
            return new TrackUnlocks.Parked(plan.record(), 0);
        }
        TrackUnlocks.Parked paid = TrackUnlocks.pay(playerId, def, plan, System.currentTimeMillis(), subject);
        if (!paid.record().equals(plan.record()) && !store.put(key, paid.record())) {
            SafeLog.warn("[track] a put-back unlock mark of '" + def.id() + "' for " + playerId + " could not be "
                    + "saved, so that Claim waits for the player's next login");
        }
        return paid;
    }

    /**
     * Write {@code record}'s level onto the track's mirror stat, when it names one that loads. A {@code Mirror} may name
     * a reading no file ships (every reading of it asks the claim, {@link TrackMirrors}, never the stat), so a stat that
     * does not load is skipped quietly: there is no slot to keep in step and nothing has gone wrong. World thread.
     */
    static void mirror(@Nonnull Ref<EntityStore> ref, @Nonnull TrackDef def, @Nonnull TrackRecord record) {
        String stat = def.asset().mirrorStat();
        if (stat == null || !ref.isValid() || StatIndexCache.resolveCurrent(stat) == StatIndexCache.UNRESOLVED) {
            return;
        }
        int level = def.asset().mirrorsCurrent() ? def.level(record) : def.best(record);
        try {
            StatMirror.set(ref.getStore(), ref, stat, MIRROR_KEY_PREFIX + def.id(), level);
        } catch (Throwable t) {
            SafeLog.fine("[track] the mirror of '" + def.id() + "' could not be written: " + t.getMessage());
        }
    }

    /** The player's live entity for {@code key}, or null for another kind of subject or a player not here. */
    @Nullable
    private static Ref<EntityStore> liveRef(@Nonnull TrackKey key) {
        UUID playerId = key.playerId();
        return playerId == null ? null : PlayerAccess.liveRef(playerId);
    }

    @Nonnull
    private static GateQuery queryOf(@Nonnull Ref<EntityStore> ref) {
        return GateQuery.of(FactorContext.about(ref.getStore(), ref));
    }

    /** The live player at {@code ref} as a reward's subject (an on-the-spot grant's), or null when not a player. */
    @Nullable
    private static Subject subjectOf(@Nonnull Ref<EntityStore> ref) {
        try {
            if (!ref.isValid()) {
                return null;
            }
            Store<EntityStore> store = ref.getStore();
            return Subject.of(store.getComponent(ref, PlayerRef.getComponentType()),
                    store.getComponent(ref, Player.getComponentType()));
        } catch (Throwable t) {
            return null;
        }
    }

}
