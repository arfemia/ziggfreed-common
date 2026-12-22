package com.ziggfreed.common.ui.kit;

import java.util.List;
import java.util.Objects;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.util.Internal;

/**
 * One branch of a tree board: its id, its name (drawn in its colour), its colour (a {@code #rrggbb} the reader
 * resolved through {@link ZigTokens#branchAccent}: the branch's own clamped, else the kit's branch colour by its place),
 * the points spent in it, the line saying how far its next row is (null hides it; the small board never shows it), and
 * its rows, first row first.
 */
@Internal
public record BoardColumn(@Nonnull String id, @Nonnull Message name, @Nonnull String accent, @Nullable Message points,
        @Nullable Message next, @Nonnull List<BoardRow> rows) {

    public BoardColumn {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        accent = accent == null ? ZigTokens.BRANCH_1 : accent;
        rows = rows == null ? List.of() : List.copyOf(rows);
    }
}
