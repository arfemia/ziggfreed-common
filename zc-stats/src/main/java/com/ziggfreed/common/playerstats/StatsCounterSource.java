package com.ziggfreed.common.playerstats;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.factor.CounterSource;
import com.ziggfreed.common.factor.FactorContext;

/**
 * The library's own answer to {@code ziggfreedcommon:counter}: the tally under the asked key in the
 * player's stat record, so a {@code Requires} block, a dialogue condition or a shop offer reads the same
 * numbers the board ranks, on any server. A consumer that keeps tallies of its own installs its own
 * source after this one.
 *
 * <p>No answer (null) with the store switched off, so a gate on a tally stays shut where nothing is counted; a
 * player with no record yet has done nothing, so a thing never done reads zero for them too, and a key is matched
 * without regard to case.
 */
public final class StatsCounterSource implements CounterSource {

    @Override
    @Nullable
    public Long count(@Nonnull FactorContext ctx, @Nonnull String key) {
        if (!StatsSwitch.isOn() || !ctx.hasLiveSubject()) {
            return null;
        }
        PlayerStatsComponent record = PlayerStatsComponent.peek(ctx.store(), ctx.subject());
        return record == null ? Long.valueOf(0L) : record.get(key.trim());
    }
}
