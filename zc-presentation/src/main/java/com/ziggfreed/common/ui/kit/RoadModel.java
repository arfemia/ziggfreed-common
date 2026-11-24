package com.ziggfreed.common.ui.kit;

import java.util.List;

import javax.annotation.Nonnull;

/** A whole road ({@link RoadPainter}): its entries top first (a track's newest level at the top, a reputation's top rank). */
public record RoadModel(@Nonnull List<RoadEntry> entries) {

    public RoadModel {
        entries = entries == null ? List.of() : List.copyOf(entries);
    }
}
