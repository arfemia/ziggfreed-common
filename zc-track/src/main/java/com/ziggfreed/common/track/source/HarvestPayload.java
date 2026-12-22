package com.ziggfreed.common.track.source;

import javax.annotation.Nullable;

import com.ziggfreed.common.util.Internal;

/**
 * A harvest moment's payload that names the block harvested, not only the item it gave: the block's type, its state
 * at the harvest (a trap's baited stage, a crop's last), where it stood ({@link #spot()}) and how long it sat at its
 * last stage before the harvest. A proc's {@code Match} reads the block through it, a proc's {@code RunInteraction}
 * runs at its place, and a bonus row may ask its state and its time full. zc-objectives' harvest payload implements
 * it for a harvest of a block; a pickup of a loose item names none.
 */
@Internal
public interface HarvestPayload extends SpotPayload {

    /** The block type harvested, as its asset id, or null when the harvest was of no block. */
    @Nullable
    String harvestedBlock();

    /** The block's state id at the harvest ({@code Baited_StageFinal}), or null when it has none. */
    @Nullable
    String harvestedState();

    /** The seconds the block sat at its last stage before the harvest; 0 when unknown. */
    double fullSeconds();
}
