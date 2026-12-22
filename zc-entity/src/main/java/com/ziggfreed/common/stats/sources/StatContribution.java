package com.ziggfreed.common.stats.sources;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.ziggfreed.common.stats.condition.ActConditions;

/**
 * One thing that gives a player a stat, as {@link StatSheet} found it. A plain value: nothing here is live. A reader of
 * something that is no stat but is given the same way (a term of a gain's formula) holds one of these beside what only
 * it has (its step, a pool left), so one row draws both.
 *
 * <p>Made with {@link #of} and the methods that answer a copy with one thing more: its components may grow, so nothing
 * outside this class calls the constructor. What a giver is called, its picture, its kind and the page it opens are no
 * part of it: {@link StatGivers#of} answers them by {@code giver}.
 *
 * @param giver       who gives it: the key its own writer writes the native modifier under ({@code zigtrack:<track>:<pick>},
 *                    {@code zigset:<set>:<tier>:...}, the item bridge's {@code <namespace>:armor:<slot>}, a mod's own key),
 *                    a bound grant's without the runtime prefix, so a grant reads the same key bound or not; or one of
 *                    the keys this package makes for what the game sums without a name ({@link #WORN},
 *                    {@link #EFFECT} and the three remainders)
 * @param amount      the amount, in the stat's own unit; a multiplier as written (1.1 is a tenth more), a broken
 *                    piece's as the game counts it
 * @param how         where it enters the game's sum
 * @param state       whether it counts now
 * @param inTotal     whether it is in {@link StatLine#total} (every one that is, folded, equals it)
 * @param conditions  the conditions it is bound to, empty for one that always counts
 * @param holdSeconds how long they must have held first, 0 for at once
 * @param itemId      the item it comes from, or null when it is not one item's
 * @param secondsLeft how long it lasts yet, for one on a clock (a live effect with an end); null for one that does not
 *                    run out
 * @param shared      the share its act conditions name, or null: every row of the line naming the same one pays at most
 *                    that much between them on one act, so such rows are never summed past it
 */
public record StatContribution(@Nonnull String giver, double amount, @Nonnull How how, @Nonnull State state,
        boolean inTotal, @Nonnull List<Condition> conditions, double holdSeconds, @Nullable String itemId,
        @Nullable Double secondsLeft, @Nullable Shared shared) {

    /**
     * The most several grants pay together on one act ({@code ActShare}).
     *
     * @param id  the share's name, one spelling on every row naming it
     * @param max the smallest {@code Max} any of the player's grants naming it writes, in the stat's own unit
     */
    public record Shared(@Nonnull String id, double max) {

        public Shared {
            Objects.requireNonNull(id, "id");
        }
    }

    /** A worn piece's own stats: {@code zigworn:<armor slot index>}. */
    public static final String WORN = "zigworn:";

    /** A live effect's: {@code zigeffect:<effect id>}. */
    public static final String EFFECT = "zigeffect:";

    /** What the game sums for worn armour past what the pieces answer. */
    public static final String WORN_REST = WORN + "@rest";

    /** What the game sums for live effects past what the effects answer. */
    public static final String EFFECT_REST = EFFECT + "@rest";

    /** What the game's total holds past every giver found. */
    public static final String REST = "zigstat:@rest";

    /**
     * Where an amount enters the game's sum: {@code (base + every ADDS) * (every MULTIPLIES summed) + every ADDS_LAST}.
     * The game sums the multipliers rather than multiplying them one by one. More may be added: a {@code switch} over
     * this keeps a default.
     */
    public enum How {
        /** Added to the base, before the multipliers. */
        ADDS,
        /** Added to the sum of the multipliers. */
        MULTIPLIES,
        /** Added after them: the game's own resistance or outgoing damage, a modifier of a shape of its own, a remainder. */
        ADDS_LAST
    }

    /**
     * Whether an amount counts now. More may be added: a {@code switch} over this keeps a default, and shows a state it
     * does not know as one that does not count.
     */
    public enum State {
        /** It counts. */
        COUNTING,
        /**
         * It waits for its conditions to hold on the player: a grant bound to them, or everything on a conditional stat
         * whose own conditions do not hold (such a row stays {@link #inTotal}: the game keeps it on the stat and pays
         * nothing for it).
         */
        WAITING,
        /** It counts only on an act its conditions name (a hit, a heal, a gain), never as the player stands. */
        ON_ACT,
        /** A rule of the world the player stands in, or their game mode, switched it off. */
        OFF_HERE,
        /**
         * Only the largest of its kind counts, and another is larger. No stat row is ever this (the game sums a stat's
         * modifiers): it is for a gain's term whose rule takes the highest alone.
         */
        OUTDONE
    }

    public StatContribution {
        Objects.requireNonNull(giver, "giver");
        Objects.requireNonNull(how, "how");
        Objects.requireNonNull(state, "state");
        conditions = List.copyOf(conditions);
    }

    /** One that counts now and is in the total, bound to nothing, no one item's, on no clock and in no share. */
    @Nonnull
    public static StatContribution of(@Nonnull String giver, double amount, @Nonnull How how) {
        return new StatContribution(giver, amount, how, State.COUNTING, true, List.of(), 0.0, null, null, null);
    }

    /** The same from the item {@code id} (null for no one item's). */
    @Nonnull
    public StatContribution fromItem(@Nullable String id) {
        return new StatContribution(giver, amount, how, state, inTotal, conditions, holdSeconds, id, secondsLeft,
                shared);
    }

    /** The same for {@code seconds} more (null for one that does not run out). */
    @Nonnull
    public StatContribution lasting(@Nullable Double seconds) {
        return new StatContribution(giver, amount, how, state, inTotal, conditions, holdSeconds, itemId, seconds,
                shared);
    }

    /** The same bound to {@code asks}, which must have held {@code seconds} first. Its state stays as it is. */
    @Nonnull
    public StatContribution boundTo(@Nonnull List<Condition> asks, double seconds) {
        return new StatContribution(giver, amount, how, state, inTotal, asks, seconds, itemId, secondsLeft, shared);
    }

    /** The same standing at {@code now}, {@code counted} for one that is in the total all the same. */
    @Nonnull
    public StatContribution standing(@Nonnull State now, boolean counted) {
        return new StatContribution(giver, amount, how, now, counted, conditions, holdSeconds, itemId, secondsLeft,
                shared);
    }

    /** The same in the share {@code share} (null for none). */
    @Nonnull
    public StatContribution sharing(@Nullable Shared share) {
        return new StatContribution(giver, amount, how, state, inTotal, conditions, holdSeconds, itemId, secondsLeft,
                share);
    }

    /**
     * The words that say when it counts ("while you hold a hatchet"), the one wording every page of a grant reads
     * ({@link ActConditions#grantWords}); null for one bound to nothing. Never throws: a condition that cannot say its
     * own reads as one that asks something.
     */
    @Nullable
    public Message words() {
        return ActConditions.grantWords(conditions.toArray(new Condition[0]), holdSeconds);
    }

    /** The same contribution switched off where the player stands. */
    @Nonnull
    StatContribution offHere() {
        return standing(State.OFF_HERE, inTotal);
    }

    /**
     * The same contribution on a stat that waits for {@code asks} itself: what it was bound to, then those, held for the
     * longer of the two times. One that already does not count keeps its own state.
     */
    @Nonnull
    StatContribution waitingFor(@Nonnull List<Condition> asks, double seconds) {
        List<Condition> all = new ArrayList<>(conditions);
        all.addAll(asks);
        return boundTo(all, Math.max(holdSeconds, seconds))
                .standing(state == State.COUNTING ? State.WAITING : state, inTotal);
    }
}
