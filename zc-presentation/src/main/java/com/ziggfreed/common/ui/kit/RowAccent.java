package com.ziggfreed.common.ui.kit;

import com.ziggfreed.common.util.Internal;

/**
 * What a list row's accent bar shows: its tone's fill (the default, as every list has always drawn it), the gold
 * accent of a featured row, or nothing. A list whose state pills already carry the tone frees the bar to mark the
 * rows that matter most (a quest list's main quests) and draws none on the rest.
 */
@Internal
public enum RowAccent {
    TONE,
    FEATURED,
    NONE
}
