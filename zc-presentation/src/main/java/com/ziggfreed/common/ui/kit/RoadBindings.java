package com.ziggfreed.common.ui.kit;

import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.ziggfreed.common.util.Internal;

/** What a press on a road sends: a row's action, and a folded decade's unfold. Null binds nothing. */
@Internal
public interface RoadBindings {

    /** Binds nothing: a road shown only to be read. */
    RoadBindings READ_ONLY = new RoadBindings() {
        @Override
        public EventData action(RoadEntry.Level row) {
            return null;
        }

        @Override
        public EventData decade(RoadEntry.Decade decade) {
            return null;
        }
    };

    /** A row's action button (a point to spend, a cache to collect). */
    @Nullable
    EventData action(RoadEntry.Level row);

    /** A folded decade, which unfolds it. */
    @Nullable
    EventData decade(RoadEntry.Decade decade);
}
