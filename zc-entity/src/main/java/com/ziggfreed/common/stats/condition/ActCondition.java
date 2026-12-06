package com.ziggfreed.common.stats.condition;

import java.time.Instant;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * An entity condition that holds only at one act its holder does, never as the holder stands (an act-scoped grant):
 * a {@code Condition} subclass registered into the engine's {@code Condition.CODEC} that implements this. A grant
 * bound {@code While} one never sits on its stat; the reader of the stat at the act ({@link BoundGrants#actPoints})
 * adds it when every condition of its list holds there: this one on the act, every other as the holder pass reads it
 * (a weapon held, a crowd near). So one shared stat bound to an act ({@code TrackGain} on one track's gains,
 * {@code GatherSpeed} on one family of blocks) replaces a stat type per member. Its {@code eval} (the holder pass, an
 * effect's {@code ApplyConditions}) never holds, whatever its {@code Inverse} says.
 *
 * <p>The library's own: {@code ZigOnHit} (a hit, read through the bound hit term as a {@link HitAwareCondition}),
 * {@link ZigOnHealCondition} (a heal given), zc-track's {@code ZigOnGain} (a gain on a track), zc-world's
 * {@code ZigOnBlock} (a block broken, harvested or placed). A mod with an act of its own adds a kind.
 *
 * <p>It runs inside its act (a gain, a block hit, a heal), once per act and grant it is asked for: keep it a few reads,
 * never a scan; what costs a world read is read off the act only when asked.
 */
public interface ActCondition {

    /** The kind of a hit, answered through the bound hit term. */
    String HIT = "Hit";

    /** The kind of a heal given ({@link HealAct}). */
    String HEAL = "Heal";

    /** The kind of a gain on a track (zc-track's {@code GainAct}). */
    String GAIN = "Gain";

    /** The kind of a block broken, harvested or placed (zc-world's {@code BlockAct}). */
    String BLOCK = "Block";

    /** The kind of act this answers, as its acts' {@link Act#kind} names it. */
    @Nonnull
    String actKind();

    /**
     * Does the condition hold on {@code act}, an act {@code holder} does? False for an act of another kind; its
     * {@code Inverse} turns around only the answer on an act of its own kind. A condition that needs no entity read
     * answers with a null accessor or holder (a test, an audit); one that needs one answers false without it.
     */
    boolean holdsOnAct(@Nullable ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> holder,
            @Nonnull Act act, @Nonnull Instant now);

    /**
     * Does a reader of this act read {@code statId}, so a grant of that stat bound to it can pay? What the audit asks
     * ({@link ActConditions#ACT_STAT_UNREAD}). True unless the act's readers are known.
     */
    default boolean readsStat(@Nonnull String statId) {
        return true;
    }

    /** The share the grants bound to this act pay together under ({@link ActShare}), or null for none. */
    @Nullable
    default ActShare share() {
        return null;
    }

    /**
     * The words a page puts after the grant's line ("on hits against Undead"), a keyed sentence in the reader's own
     * language; never a sentence spelt in Java.
     */
    @Nonnull
    Message words();

    /**
     * Add what is wrong with the condition as authored on a grant of {@code statId} (a track no server runs, a family
     * nothing ships, a knob the stat's reader can never see) to {@code out}, each a code and a sentence naming it.
     * Nothing by default.
     */
    default void audit(@Nullable String statId, @Nonnull List<ActConditions.Problem> out) {
    }
}
