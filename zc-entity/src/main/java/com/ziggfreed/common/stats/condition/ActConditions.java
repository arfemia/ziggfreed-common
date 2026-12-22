package com.ziggfreed.common.stats.condition;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.WarnOnce;

/**
 * The reads every reader of an act-scoped grant shares ({@link ActCondition}): whether a {@code While} list is scoped
 * to an act at all (a power reading, a tree audit), the share it pays under, the one rule a list holds on an act by,
 * the words a page puts after the grant's line, and the audit of a list as authored. Pure over the conditions, but
 * for what a condition itself reads.
 */
public final class ActConditions {

    /** A list naming act conditions of two kinds (a hit and a gain): no act is both, so it never counts. */
    public static final String ACT_KINDS_MIXED = "ACT_KINDS_MIXED";

    /** A grant bound to an act whose readers never read its stat, so it never counts. */
    public static final String ACT_STAT_UNREAD = "ACT_STAT_UNREAD";

    /** An act condition naming a track this server does not run. */
    public static final String ACT_UNKNOWN_TRACK = "ACT_UNKNOWN_TRACK";

    /** An act condition naming a track category this server does not have. */
    public static final String ACT_UNKNOWN_CATEGORY = "ACT_UNKNOWN_CATEGORY";

    /** An act condition naming a block family this server does not have. */
    public static final String ACT_UNKNOWN_BLOCK_FAMILY = "ACT_UNKNOWN_BLOCK_FAMILY";

    /** An act condition naming a damage type this server does not have. */
    public static final String ACT_UNKNOWN_DAMAGE_TYPE = "ACT_UNKNOWN_DAMAGE_TYPE";

    /** An act condition whose knobs no act can meet together (a placement's shape asked of a break). */
    public static final String ACT_NEVER_HOLDS = "ACT_NEVER_HOLDS";

    /** An act condition naming a moment of its act that does not exist (a block's {@code On} word). */
    public static final String ACT_UNKNOWN_MOMENT = "ACT_UNKNOWN_MOMENT";

    /** One thing wrong with an act-scoped list as authored: a code above and a sentence naming it. */
    public record Problem(@Nonnull String code, @Nonnull String text) {
    }

    private static final WarnOnce FAILURES = new WarnOnce();

    private ActConditions() {
    }

    /** Does {@code conditions} name an act condition, so its grant counts only at that act? */
    public static boolean isActScoped(@Nullable Condition[] conditions) {
        if (conditions == null) {
            return false;
        }
        for (Condition condition : conditions) {
            if (condition instanceof ActCondition) {
                return true;
            }
        }
        return false;
    }

    /** The share the list's first act condition names, or null for none. */
    @Nullable
    public static ActShare shareOf(@Nullable Condition[] conditions) {
        if (conditions == null) {
            return null;
        }
        for (Condition condition : conditions) {
            if (condition instanceof ActCondition act) {
                ActShare share = act.share();
                if (share != null && share.key() != null) {
                    return share;
                }
            }
        }
        return null;
    }

    /**
     * Does every one of {@code conditions} hold on {@code act}: each act condition asked of the act, every other
     * through {@code otherHolds} (the holder pass's reading, or a test's answer)? False for a list naming no act
     * condition (it is no act-scoped list) or one a condition of which throws.
     */
    public static boolean holdsOnAct(@Nullable ComponentAccessor<EntityStore> accessor,
            @Nullable Ref<EntityStore> holder, @Nullable Condition[] conditions, @Nonnull Act act,
            @Nonnull Instant now, @Nonnull Predicate<Condition> otherHolds) {
        if (conditions == null || conditions.length == 0) {
            return false;
        }
        boolean scoped = false;
        for (Condition condition : conditions) {
            if (condition == null) {
                continue;
            }
            boolean holds;
            try {
                if (condition instanceof ActCondition scopedTo) {
                    scoped = true;
                    holds = scopedTo.holdsOnAct(accessor, holder, act, now);
                } else {
                    holds = otherHolds.test(condition);
                }
            } catch (Throwable t) {
                holds = false;
            }
            if (!holds) {
                return false;
            }
        }
        return scoped;
    }

    /**
     * The words a page puts after a grant bound to {@code conditions}: each act condition's own, joined; null for a
     * list naming none.
     */
    @Nullable
    public static Message words(@Nullable Condition[] conditions) {
        if (conditions == null) {
            return null;
        }
        Message out = null;
        for (Condition condition : conditions) {
            if (condition instanceof ActCondition act) {
                Message words = act.words();
                out = out == null ? words : ActWords.joined(out, words);
            }
        }
        return out;
    }

    /**
     * The words a page puts after a grant bound to {@code conditions} held {@code holdSeconds}: every condition of the
     * list in order, an act condition by its own words ({@link ActCondition#words}), any other by what it asks of the
     * holder ({@link ActWords#holdingWord}: "while you hold a hatchet"), then the hold ("once that has held for 2
     * seconds"); joined, null for a grant that always counts. The one reading of a grant's {@code While} into words,
     * so no page shows a bound grant as one that counts everywhere. Never throws: a mod's condition that fails to say
     * its words reads as the plain line that it counts under a condition, named once.
     */
    @Nullable
    public static Message grantWords(@Nullable Condition[] conditions, double holdSeconds) {
        Message out = null;
        if (conditions != null) {
            for (Condition condition : conditions) {
                if (condition == null) {
                    continue;
                }
                Message words = wordsOf(condition);
                out = out == null ? words : ActWords.joined(out, words);
            }
        }
        if (out != null && Double.isFinite(holdSeconds) && holdSeconds > 0.0) {
            out = ActWords.joined(out, ActWords.line("while.hold", holdSeconds));
        }
        return out;
    }

    @Nonnull
    private static Message wordsOf(@Nonnull Condition condition) {
        try {
            return condition instanceof ActCondition act ? act.words() : ActWords.holdingWord(condition);
        } catch (Throwable t) {
            String kind = condition.getClass().getName();
            FAILURES.warn("words:" + kind, "[condition] " + kind + " could not say what it asks, so a page says only "
                    + "that it asks something", t);
            return ActWords.line("while.other");
        }
    }

    /** {@link #audit(String, Condition[], double)} for a grant with no hold. */
    @Nonnull
    public static List<Problem> audit(@Nullable String statId, @Nullable Condition[] conditions) {
        return audit(statId, conditions, 0.0);
    }

    /**
     * What is wrong with a grant of {@code statId} bound to {@code conditions}, as authored, holding
     * {@code holdSeconds}: two kinds of act ({@link #ACT_KINDS_MIXED}), a stat its act's readers never read
     * ({@link #ACT_STAT_UNREAD}), a hold with no standing condition to measure it over ({@link #ACT_NEVER_HOLDS}:
     * the hold is measured over the list's conditions on the holder's own state, and an act condition never holds
     * there), and each act condition's own findings. Empty for a list naming no act condition.
     */
    @Nonnull
    public static List<Problem> audit(@Nullable String statId, @Nullable Condition[] conditions, double holdSeconds) {
        List<Problem> out = new ArrayList<>();
        if (!isActScoped(conditions)) {
            return out;
        }
        Set<String> kinds = new LinkedHashSet<>();
        boolean standing = false;
        for (Condition condition : conditions) {
            if (condition != null && !(condition instanceof ActCondition)
                    && !(condition instanceof HitAwareCondition)) {
                standing = true;
            }
            if (!(condition instanceof ActCondition act)) {
                continue;
            }
            kinds.add(act.actKind());
            if (statId != null && !statId.isBlank() && !act.readsStat(statId.trim())) {
                out.add(new Problem(ACT_STAT_UNREAD, "it is bound to a " + act.actKind() + " act, but no reader of "
                        + "that act reads the stat '" + statId.trim() + "', so it never counts"));
            }
            act.audit(statId, out);
        }
        if (kinds.size() > 1) {
            out.add(new Problem(ACT_KINDS_MIXED, "its While names act conditions of " + String.join(" and ", kinds)
                    + ", and no act is both, so it never counts"));
        }
        if (Double.isFinite(holdSeconds) && holdSeconds > 0.0 && !standing) {
            out.add(new Problem(ACT_NEVER_HOLDS, "it holds " + holdSeconds + " seconds, but its While names no "
                    + "condition on the holder's own state to measure the hold over, so it never counts"));
        }
        return out;
    }
}
