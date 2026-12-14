package com.ziggfreed.common.instance.reward;

import java.util.List;

import javax.annotation.Nonnull;

/**
 * The result of an {@link InstanceRewardGranter#grantAll} pass: how many rewards were
 * granted, how many were BLOCKED by a full inventory (and held as {@link #pending} for a
 * retry / re-claim), and how many outright failed. The results screen reflects this in
 * its reward chips (granted vs pending), mirroring hyMMO's non-throwing
 * isolate-each-grant {@code GrantOutcome} shape.
 *
 * <p>{@code unpaid} is each failed row a reward kind deferred ({@link InstanceReward#spec}) that did not land
 * because this server has no command its line names (by name or alias), in the order the pass met them: still
 * owed, so a Claim press puts it back to wait for the next. Any other failed row (one that failed for another
 * reason, a currency the sink keeps none of, a loot table's plain command) is counted in {@code failed} only.
 */
public record GrantOutcome(int granted, int blocked, int failed, @Nonnull List<InstanceReward> pending,
                           @Nonnull List<InstanceReward> unpaid) {

    public GrantOutcome {
        pending = List.copyOf(pending);
        unpaid = List.copyOf(unpaid);
    }

    /** The counts and what was blocked, naming no unpaid row. */
    public GrantOutcome(int granted, int blocked, int failed, @Nonnull List<InstanceReward> pending) {
        this(granted, blocked, failed, pending, List.of());
    }

    /** True if at least one reward was granted. */
    public boolean anyGranted() {
        return granted > 0;
    }

    /** True if a reward was blocked by a full inventory (the player must make space). */
    public boolean anyBlocked() {
        return blocked > 0;
    }
}
