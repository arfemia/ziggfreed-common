package com.ziggfreed.common.ui.kit;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.util.Internal;

/**
 * A whole tree on one board ({@link TreeBoardPainter}): the picks in no branch across the top (their nodes, the name
 * the row goes by, null for the kit's own word, and a caption beside them; no nodes hides the row), then the branches
 * as columns, in order. The kit draws up to {@link TreeBoardPainter#MAX_COLUMNS} branches side by side.
 */
@Internal
public record TreeBoard(@Nullable Message basicsName, @Nonnull List<BoardNode> basics, @Nullable Message basicsLine,
        @Nonnull List<BoardColumn> columns) {

    public TreeBoard {
        basics = basics == null ? List.of() : List.copyOf(basics);
        columns = columns == null ? List.of() : List.copyOf(columns);
    }
}
