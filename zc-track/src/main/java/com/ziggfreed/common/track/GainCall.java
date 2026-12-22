package com.ziggfreed.common.track;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.track.asset.TrackAsset;

/**
 * One gain on its way through the {@link TrackGain} seam: whose climb, on which track, what was asked and by whom,
 * the record as it stands, and (only when asked for) the breakdown of what each factor did and the terms each wrote
 * ({@link GainTerm}). One per {@link TrackService#add}, on the subject's own thread, never kept.
 *
 * <p>The record is the one thing a factor may change: a factor spending something the record keeps (the rested
 * pool) writes the spent record back through {@link #record(TrackRecord)}, and the move lands on it.
 */
public final class GainCall {

    @Nonnull private final TrackKey key;
    @Nonnull private final TrackDef def;
    @Nonnull private final TrackRecord before;
    @Nonnull private TrackRecord record;
    @Nullable private final Ref<EntityStore> ref;
    private final double asked;
    @Nonnull private final String source;
    @Nullable private final List<GainBreakdown.Factor> explained;
    /** The terms of the steps that have run, in order; null unless explaining. */
    @Nullable private final List<GainTerm> terms;
    /** What the step running now has said so far; null unless explaining. */
    @Nullable private List<GainTerm> said;
    /** The step that let nothing through ({@link #stopAt}), or null. */
    @Nullable private String stoppedAt;
    /** The lowest level cap a factor set on this gain ({@link #capAtLevel}), 0 for none. */
    private int capLevel;
    /** What the chain made of a trial call ({@code TrackService}'s own). */
    private double landed;

    GainCall(@Nonnull TrackKey key, @Nonnull TrackDef def, @Nonnull TrackRecord before,
            @Nullable Ref<EntityStore> ref, double asked, @Nonnull String source, boolean explain) {
        this.key = key;
        this.def = def;
        this.before = before;
        this.record = before;
        this.ref = ref;
        this.asked = asked;
        this.source = source;
        this.explained = explain ? new ArrayList<>(6) : null;
        this.terms = explain ? new ArrayList<>() : null;
        this.said = explain ? new ArrayList<>() : null;
    }

    /** A call built outside {@link TrackService} (a test, a preview), explaining when {@code explain}. */
    @Nonnull
    public static GainCall of(@Nonnull TrackKey key, @Nonnull TrackDef def, @Nonnull TrackRecord before,
            @Nullable Ref<EntityStore> ref, double asked, @Nonnull String source, boolean explain) {
        return new GainCall(key, def, before, ref, asked, source, explain);
    }

    /** Whose climb, on which track. */
    @Nonnull
    public TrackKey key() {
        return key;
    }

    /** The player whose climb this is, or null for another kind of subject. */
    @Nullable
    public UUID playerId() {
        return key.playerId();
    }

    /** The track and its curve. */
    @Nonnull
    public TrackDef def() {
        return def;
    }

    /** The track as folded. */
    @Nonnull
    public TrackAsset track() {
        return def.asset();
    }

    /** The record before this gain. */
    @Nonnull
    public TrackRecord before() {
        return before;
    }

    /** The record the move lands on: {@link #before()}, unless a factor spent something it keeps. */
    @Nonnull
    public TrackRecord record() {
        return record;
    }

    /** Write back the record a factor spent something from (the rested pool). */
    public void record(@Nonnull TrackRecord spent) {
        this.record = spent;
    }

    /** The player's live entity, or null for another kind of subject or a player not here. */
    @Nullable
    public Ref<EntityStore> ref() {
        return ref;
    }

    /** What was asked, before any factor. */
    public double asked() {
        return asked;
    }

    /** What asked: a reward's source id, {@code admin}, a track source's label. */
    @Nonnull
    public String source() {
        return source;
    }

    /**
     * Stop this gain at the start of {@code level} as well as at the track's own {@code Cap}: a factor's way to cap one
     * player lower (a permission's level cap, a server owner's per-track setting). The lowest cap any factor names
     * wins, the track's own Cap stands over all of them, and a climb already at or past it gains nothing (the
     * fraction dropped there, as at the Cap). A level below 1 sets nothing.
     */
    public void capAtLevel(int level) {
        if (level >= 1 && (capLevel == 0 || level < capLevel)) {
            capLevel = level;
        }
    }

    /** The lowest level cap a factor set on this gain ({@link #capAtLevel}), or 0 when none did. */
    public int capLevel() {
        return capLevel;
    }

    /** Is a breakdown wanted? Only then does a pipeline say what each factor did. */
    public boolean explaining() {
        return explained != null;
    }

    /** Say what the factor {@code id} did, as the multiplier it applied; nothing unless {@link #explaining()}. */
    public void explain(@Nonnull String id, double multiplier) {
        if (explained != null) {
            explained.add(new GainBreakdown.Factor(id, multiplier));
        }
    }

    /** What the factors said, in order; empty when nothing was explained. */
    @Nonnull
    List<GainBreakdown.Factor> explained() {
        return explained == null ? List.of() : List.copyOf(explained);
    }

    /**
     * Write down one thing the step running now applied, from the numbers it has just used. A step asks
     * {@link #explaining()} first, so an ordinary gain builds no term; what it says must fold to what it answers
     * ({@link GainTerm#fold}), else the chain throws its terms away and writes its multiplier in their place.
     */
    public void say(@Nonnull GainTerm term) {
        if (said != null) {
            said.add(term);
        }
    }

    /** What the step that has just run said, taken off the call: the chain's own, never a step's. */
    @Nonnull
    public List<GainTerm> takeSaid() {
        if (said == null || said.isEmpty()) {
            return List.of();
        }
        List<GainTerm> taken = said;
        said = new ArrayList<>();
        return taken;
    }

    /** Keep {@code settled} as the terms of the step at {@code link} in the chain: the chain's own, never a step's. */
    public void place(@Nonnull List<GainTerm> settled, int link) {
        if (terms != null) {
            for (GainTerm term : settled) {
                terms.add(term.at(link));
            }
        }
    }

    /** Every term of the steps that have run, in the chain's order; empty when nothing was explained. */
    @Nonnull
    public List<GainTerm> terms() {
        return terms == null ? List.of() : List.copyOf(terms);
    }

    /** The step {@code id} let nothing through; the first one named stands. The chain's own, while explaining. */
    public void stopAt(@Nonnull String id) {
        if (stoppedAt == null) {
            stoppedAt = id;
        }
    }

    /** The id of the step that let nothing through, or null when none did or nothing was explained. */
    @Nullable
    public String stoppedAt() {
        return stoppedAt;
    }

    /** What the chain made of this trial call. */
    double landed() {
        return landed;
    }

    void landed(double amount) {
        this.landed = amount;
    }
}
