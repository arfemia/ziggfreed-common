package com.ziggfreed.common.objectives.producer;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

/**
 * The block a hand harvest was of, as {@link HarvestWatch} saw it just before the engine gave the harvest: the block
 * (its base block, so a trap baited or full and a crop at any stage name one id), the exact block type it showed, its
 * state then ({@code Baited_StageFinal}, null for none), where it stood, and how long it had sat at its last stage
 * (seconds since it came ready, for a block a player placed; 0 when that is not known).
 *
 * @param block       the base block's id
 * @param type        the block type id the cell showed, a state variant's own generated id included
 * @param state       the block's state at the harvest, or null when it has none
 * @param spot        where the block stood
 * @param fullSeconds seconds the block sat at its last stage before the harvest; 0 when unknown
 */
public record HarvestedBlock(@Nonnull String block, @Nonnull String type, @Nullable String state,
                             @Nonnull Vector3i spot, double fullSeconds) {

    public HarvestedBlock {
        spot = new Vector3i(spot.x, spot.y, spot.z);
        fullSeconds = Double.isFinite(fullSeconds) ? Math.max(0.0, fullSeconds) : 0.0;
    }
}
