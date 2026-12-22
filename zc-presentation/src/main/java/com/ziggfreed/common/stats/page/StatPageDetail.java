package com.ziggfreed.common.stats.page;

import java.util.List;
import java.util.Objects;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.Message;

/**
 * What the Your Stats page reads beside its grid for one {@link StatPageEntry}: a few plain lines under its title (a cap
 * in both numbers), then its lists of givers.
 */
public record StatPageDetail(@Nonnull List<Message> notes, @Nonnull List<Section> sections) {

    /** Nothing to say of it. */
    public static final StatPageDetail EMPTY = new StatPageDetail(List.of(), List.of());

    /**
     * One list under its title. {@code dimmed} is one whose rows do not count now: each says why, and none is in the
     * entry's number.
     */
    public record Section(@Nonnull String id, @Nonnull Message title, @Nonnull List<StatPageRow> rows,
            boolean dimmed) {

        public Section {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(title, "title");
            rows = List.copyOf(rows);
        }
    }

    public StatPageDetail {
        notes = List.copyOf(notes);
        sections = List.copyOf(sections);
    }
}
