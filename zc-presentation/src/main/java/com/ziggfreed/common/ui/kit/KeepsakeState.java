package com.ziggfreed.common.ui.kit;

import com.ziggfreed.common.util.Internal;

/** A keepsake tile's state: earned, still to earn this year, or missed in a past year. */
@Internal
public enum KeepsakeState {
    EARNED,
    TO_EARN,
    MISSED
}
