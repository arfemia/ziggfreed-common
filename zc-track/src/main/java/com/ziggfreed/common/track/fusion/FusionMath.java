package com.ziggfreed.common.track.fusion;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.ToDoubleBiFunction;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The fusion's one composition, pure: what a fused cast costs and waits, and the timeline its chain runs (R660: the
 * cost and cooldown are the larger of the two parts' plus a little; the two parts chain on one button, with a fused
 * effect where the pair is authored). Every reader asks here, never a second copy of the rule.
 *
 * <ul>
 *   <li><b>The lead part</b> is the one that waits longer (the first on a tie): the fused cast pays from its pool.</li>
 *   <li><b>Cost</b>: the larger of the lead's cost and the other's cost restated in the lead's pool (a part costing
 *       nothing counts as 0, one in another pool the mod cannot restate as 0), times one plus the cost share. A lead
 *       costing nothing pays from the other part's pool. Two parts costing nothing cost nothing.</li>
 *   <li><b>Cooldown</b>: the longer of the two, times one plus the cooldown share, never under the floor.</li>
 *   <li><b>Timeline</b>: the first part at the press, the second {@code gapMs} later, each effect at its own time; on
 *       a tie the parts first, then the effects in authored order.</li>
 * </ul>
 */
public final class FusionMath {

    /** What a fused cast costs and waits, and which part leads. */
    public record Composed(@Nullable String costStat, double costAmount, long cooldownMs, int lead) {

        /** Does the fused cast cost anything? */
        public boolean costs() {
            return costStat != null && costAmount > 0.0;
        }
    }

    /** What one step of a fused chain does. */
    public enum Kind {
        /** Cast a part (its own cooldown started). */
        PART,
        /** Cast an effect through the owning mod (an ability only a chain casts). */
        CAST,
        /** Fire a game RootInteraction. */
        INTERACTION
    }

    /** One step of a fused chain: when (milliseconds after the press), what kind, and the id it names. */
    public record Step(long atMs, @Nonnull Kind kind, @Nonnull String id) {
    }

    private FusionMath() {
    }

    /**
     * The fused cost and cooldown of {@code first} then {@code second}: {@code costPercent} and {@code cooldownPercent}
     * the shares over the larger (10 is a tenth more), {@code floorMs} the least wait, and {@code costIn} a part's cost
     * restated in another pool (NaN where it cannot say).
     */
    @Nonnull
    public static Composed compose(@Nonnull FusionParts.Part first, @Nonnull FusionParts.Part second,
            double costPercent, double cooldownPercent, long floorMs,
            @Nonnull ToDoubleBiFunction<FusionParts.Part, String> costIn) {
        int lead = second.cooldownMs() > first.cooldownMs() ? 1 : 0;
        FusionParts.Part leader = lead == 0 ? first : second;
        FusionParts.Part other = lead == 0 ? second : first;
        String stat = leader.costs() ? leader.costStat() : other.costs() ? other.costStat() : null;
        double amount = 0.0;
        if (stat != null) {
            amount = Math.max(inPool(leader, stat, costIn), inPool(other, stat, costIn))
                    * (1.0 + Math.max(0.0, costPercent) / 100.0);
        }
        long longer = Math.max(Math.max(0L, first.cooldownMs()), Math.max(0L, second.cooldownMs()));
        long cooldown = Math.round(longer * (1.0 + Math.max(0.0, cooldownPercent) / 100.0));
        return new Composed(stat, amount, Math.max(cooldown, Math.max(0L, floorMs)), lead);
    }

    /** What {@code part} costs in the pool {@code stat}: as written there, restated from another, else 0. */
    static double inPool(@Nonnull FusionParts.Part part, @Nonnull String stat,
            @Nonnull ToDoubleBiFunction<FusionParts.Part, String> costIn) {
        if (!part.costs()) {
            return 0.0;
        }
        if (stat.equalsIgnoreCase(part.costStat())) {
            return part.costAmount();
        }
        double restated = costIn.applyAsDouble(part, stat);
        return Double.isNaN(restated) || restated < 0.0 ? 0.0 : restated;
    }

    /**
     * The chain of {@code first} then {@code second} ({@code gapMs} apart) with {@code effects}, in the order it runs.
     * An effect naming neither a cast nor an interaction is left out; one naming both runs its cast.
     */
    @Nonnull
    public static List<Step> timeline(@Nonnull String first, @Nonnull String second, long gapMs,
            @Nonnull List<FusionAsset.Effect> effects) {
        List<Step> steps = new ArrayList<>(2 + effects.size());
        steps.add(new Step(0L, Kind.PART, first));
        steps.add(new Step(Math.max(0L, gapMs), Kind.PART, second));
        for (FusionAsset.Effect effect : effects) {
            if (effect.cast() != null) {
                steps.add(new Step(effect.atMs(), Kind.CAST, effect.cast()));
            } else if (effect.interaction() != null) {
                steps.add(new Step(effect.atMs(), Kind.INTERACTION, effect.interaction()));
            }
        }
        // Stable: on a tie the parts (added first) stay ahead, then the effects in authored order.
        steps.sort(Comparator.comparingLong(Step::atMs));
        return List.copyOf(steps);
    }

    /** How long the chain runs from the press to its last step, in milliseconds. */
    public static long lengthMs(@Nonnull List<Step> steps) {
        long last = 0L;
        for (Step step : steps) {
            last = Math.max(last, step.atMs());
        }
        return last;
    }
}
