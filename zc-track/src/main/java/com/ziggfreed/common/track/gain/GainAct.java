package com.ziggfreed.common.track.gain;

import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.stats.condition.Act;
import com.ziggfreed.common.stats.condition.ActCondition;
import com.ziggfreed.common.util.Internal;

/**
 * A gain a player earns on one track ({@link ActCondition#GAIN}): the track gaining and its category, as the gain
 * pipeline's {@code Bonus} factor and a reputation's one writer read them. Built once per gain plan (the track and its
 * category move only with a fold, which builds every plan again) and answered by {@link ZigOnGainCondition}.
 *
 * @param trackId    the track gaining, lower-cased
 * @param categoryId its category, lower-cased, or null for none
 */
@Internal
public record GainAct(@Nonnull String trackId, @Nullable String categoryId) implements Act {

    /** A gain on {@code trackId} in {@code categoryId}, each lower-cased and trimmed. */
    @Nonnull
    public static GainAct of(@Nonnull String trackId, @Nullable String categoryId) {
        String category = categoryId == null || categoryId.isBlank() ? null
                : categoryId.trim().toLowerCase(Locale.ROOT);
        return new GainAct(trackId.trim().toLowerCase(Locale.ROOT), category);
    }

    @Nonnull
    @Override
    public String kind() {
        return ActCondition.GAIN;
    }
}
