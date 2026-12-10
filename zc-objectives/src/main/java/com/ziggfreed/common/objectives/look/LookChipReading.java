package com.ziggfreed.common.objectives.look;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.loot.reward.RewardChip;
import com.ziggfreed.common.loot.reward.RewardChips;
import com.ziggfreed.common.loot.reward.RewardSpec;

/**
 * How a {@code Look} reward READS, contributed process-wide so no reward has to say it: "Look:" and the look's own name
 * ({@link LookText#chip}). It answers only where the generic reading found nothing, so an authored {@code NameKey}
 * still wins.
 */
public final class LookChipReading {

    private LookChipReading() {
    }

    /** The reading; the look bootstrap contributes it once at setup. */
    @Nonnull
    public static RewardChips.Source source() {
        return LookChipReading::chipFor;
    }

    @Nullable
    private static RewardChip chipFor(@Nonnull RewardSpec spec) {
        if (!LookRewardKind.isLookReward(spec)) {
            return null;
        }
        String lookId = LookRewardKind.lookOf(spec);
        return lookId.isEmpty() ? null : RewardChip.of(null, LookText.chip(lookId));
    }
}
