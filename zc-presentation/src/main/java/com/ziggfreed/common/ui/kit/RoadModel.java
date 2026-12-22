package com.ziggfreed.common.ui.kit;

import java.util.List;

import javax.annotation.Nonnull;

import com.ziggfreed.common.util.Internal;

/** A whole road ({@link RoadPainter}): its entries top first (a track's newest level at the top, a reputation's top rank). */
@Internal
public record RoadModel(@Nonnull List<RoadEntry> entries) {

    public RoadModel {
        entries = entries == null ? List.of() : List.copyOf(entries);
    }
}
