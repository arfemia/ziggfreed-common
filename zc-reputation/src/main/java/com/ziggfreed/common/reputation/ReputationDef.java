package com.ziggfreed.common.reputation;

import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.reputation.asset.ReputationAsset;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.util.Internal;

/**
 * One reputation this server knows and has switched on: the native group's own id (the engine's spelling),
 * its starting value, and the companion file when one exists. Every companion leaf reads its default when
 * there is no file.
 */
@Internal
public record ReputationDef(@Nonnull String id, int initial, @Nullable ReputationAsset companion) {

    @Nullable
    public String titleKey() {
        return companion == null ? null : companion.titleKey();
    }

    @Nullable
    public String flavorKey() {
        return companion == null ? null : companion.flavorKey();
    }

    @Nullable
    public String icon() {
        return companion == null ? null : companion.icon();
    }

    public int order() {
        return companion == null ? 0 : companion.order();
    }

    @Nullable
    public Integer cap() {
        return companion == null ? null : companion.cap();
    }

    /** The companion's {@code Prestige} group, or null when it writes none (the reputation never prestiges). */
    @Nullable
    public TrackAsset.Prestige prestige() {
        return companion == null ? null : companion.prestige();
    }

    @Nullable
    public String rankNameKey(@Nonnull String rankId) {
        return companion == null ? null : companion.rankNameKey(rankId);
    }

    /** This reputation's own ranks above the server's top, rank id to floor; empty without a companion. */
    @Nonnull
    public Map<String, Integer> tierFloors() {
        return companion == null ? Map.of() : companion.tierFloors();
    }

    @Nonnull
    public List<ReputationAsset.Kill> kills() {
        return companion == null ? List.of() : companion.kills();
    }

    public int beyondEvery() {
        return companion == null ? 0 : companion.beyondEvery();
    }

    @Nonnull
    public List<RewardSpec> beyondRewards() {
        return companion == null ? List.of() : companion.beyondRewards();
    }

    /** Does it pay past its top at all: an Every above zero and at least one reward row this server pays? */
    public boolean hasBeyond() {
        return beyondEvery() > 0 && !beyondRewards().isEmpty();
    }

    /** Does a Beyond payout wait to be collected (true unless its file says {@code Collect: false})? */
    public boolean beyondCollects() {
        return companion == null || companion.beyondCollects();
    }

    /** The authored How to earn lines' keys, in order; empty when none. */
    @Nonnull
    public List<String> earnKeys() {
        return companion == null ? List.of() : companion.earnKeys();
    }
}
