package com.ziggfreed.common.stats.condition;

import javax.annotation.Nonnull;

/**
 * One act an entity does that a bound grant may be scoped to (an act-scoped grant): a heal it gives, a gain it earns
 * on a track, a block it breaks, harvests or places. The reader of a stat at that act (the healing path, the gain
 * factor, a gather step) builds the act and asks {@link BoundGrants#actPoints} what the grants that count only on such
 * an act add to the stat there; each {@link ActCondition} on a grant's {@code While} list answers whether this act is
 * its own. A hit is the one act read another way: through the bound hit term, whose {@link HitAwareCondition} reads
 * the hit itself ({@code ZigOnHit}).
 *
 * <p>An act is a plain value its reader builds once per act, never kept: what it says is read off the moment (the
 * heal's target, the track gaining, the block), and what costs a world read (whether a block was placed by a player,
 * a tall tree's column) is read only when a condition asks. A mod with an act of its own ships an {@code Act}, an
 * {@code ActCondition} registered into {@code Condition.CODEC} and the one reader that asks
 * {@link BoundGrants#actPoints}.
 */
public interface Act {

    /** The act's kind, as an {@link ActCondition#actKind} answering it names it ({@link ActCondition#HEAL} and so on). */
    @Nonnull
    String kind();
}
