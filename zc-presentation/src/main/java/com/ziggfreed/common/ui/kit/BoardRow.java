package com.ziggfreed.common.ui.kit;

import java.util.List;

import javax.annotation.Nonnull;

import com.ziggfreed.common.util.Internal;

/**
 * One row of a tree branch: the points it asks spent in its branch (its gate, shown in the row's gutter), whether it is
 * open, the next to open, or further off ({@link State}, the gate number's look), and its nodes in order.
 */
@Internal
public record BoardRow(int gate, @Nonnull State state, @Nonnull List<BoardNode> nodes) {

    /** A row's gate as its gutter shows it. */
    public enum State {
        /** Its points are spent: the gate in the strong ink. */
        OPEN,
        /** The next row of its branch to open: the gate in gold. */
        NEXT,
        /** Further off: the gate in the faint ink. */
        LOCKED
    }

    public BoardRow {
        state = state == null ? State.LOCKED : state;
        nodes = nodes == null ? List.of() : List.copyOf(nodes);
    }
}
