package com.ziggfreed.common.ui.kit;

import java.util.List;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;

import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.ui.UiRetint;
import com.ziggfreed.common.ui.icon.ItemQualityLook;

/**
 * Paints a {@link TreeBoard}: a track's whole tree on one board, the picks in no branch across the top, then a column
 * per branch, each row's gate in its gutter and its talents as nodes ({@code @ZigTreeNode}, the game's item slot art as
 * the frame). The board is appended into a host the page owns and repainted whole ({@link #paint}); one node can be
 * appended on its own anywhere ({@link #appendNode}) or repainted in place ({@link #paintNode}). Two sizes
 * ({@link Size}): the board (nodes at 46, rows 58 high, three branches at 280) and Compare's small board (nodes at 26,
 * rows 34, three branches at 138); either takes up to {@link #MAX_COLUMNS} branches, sharing the board's width.
 *
 * <p>Selectors: the board {@code host[0] #Board}; its basics row {@code ... #Basics} (its nodes in {@code #BasicsNodes});
 * a column {@code ... #Columns[i] #Column}, its head ({@code #ColName}, {@code #ColPoints}, {@code #ColNext},
 * {@code #ColBar}) and its rows {@code ... #Rows[j] #Row} ({@code #Gate}, {@code #GateLine}, the nodes in
 * {@code #Nodes}); a node {@code nodes[k] #Node}, the one button a press binds.
 */
public final class TreeBoardPainter {

    public static final String BOARD = "Pages/ZigTreeBoard.ui";
    public static final String BOARD_SMALL = "Pages/ZigTreeBoardSmall.ui";
    public static final String COLUMN = "Pages/ZigTreeColumn.ui";
    public static final String COLUMN_SMALL = "Pages/ZigTreeColumnSmall.ui";
    public static final String ROW = "Pages/ZigTreeRow.ui";
    public static final String ROW_SMALL = "Pages/ZigTreeRowSmall.ui";
    public static final String NODE = "Pages/ZigTreeNode.ui";
    public static final String NODE_SMALL = "Pages/ZigTreeNodeSmall.ui";

    /** The most branches a board draws side by side (a pack's fourth branch included). */
    public static final int MAX_COLUMNS = 4;

    /** The gap between two columns. */
    public static final int COLUMN_GAP = 10;

    /** A board's two sizes: its width, its node's frame, and the four templates it appends. */
    public enum Size {
        /** The tree page's board: 860 wide, nodes at 46, rows 58 high. */
        BOARD(860, 46, TreeBoardPainter.BOARD, COLUMN, ROW, NODE),
        /** Compare's small board: 434 wide, nodes at 26, rows 34 high; no next-row line, no counts. */
        SMALL(434, 26, BOARD_SMALL, COLUMN_SMALL, ROW_SMALL, NODE_SMALL);

        private final int width;
        private final int face;
        private final String board;
        private final String column;
        private final String row;
        private final String node;

        Size(int width, int face, @Nonnull String board, @Nonnull String column, @Nonnull String row,
                @Nonnull String node) {
            this.width = width;
            this.face = face;
            this.board = board;
            this.column = column;
            this.row = row;
            this.node = node;
        }

        /** The board's width. */
        public int width() {
            return width;
        }

        /** A node's frame side. */
        public int face() {
            return face;
        }

        /** The node template this size appends. */
        @Nonnull
        public String nodeTemplate() {
            return node;
        }

        boolean small() {
            return this == SMALL;
        }
    }

    /** What a press on a node sends: {@code column} is null for a node of the basics row; null binds nothing. */
    @FunctionalInterface
    public interface Bindings {

        @Nullable
        EventData node(@Nullable BoardColumn column, @Nonnull BoardNode node);
    }

    /** Binds nothing: a board shown only to be read (Compare's small boards). */
    public static final Bindings READ_ONLY = (column, node) -> null;

    private TreeBoardPainter() {
    }

    /**
     * Clear {@code host}, append the board at {@code size} and paint {@code board} into it: the basics row (hidden with
     * no nodes; named by the board's own word, else the kit's), each branch as a column at its share of the board's
     * width ({@link #columnWidth}), its name in its colour, its points, its next-row line (the small board leaves it
     * out), its colour bar, each row's gate in the gate style its state takes, the gate line in its colour under the
     * last open row ({@link #lastOpenRow}), and every node ({@link #paintNode}), each bound to {@code bindings}' answer.
     *
     * @return the board's selector, {@code host[0] #Board}
     */
    @Nonnull
    public static String paint(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String host,
            @Nonnull TreeBoard board, @Nonnull Size size, @Nonnull Bindings bindings, @Nullable PlayerRef viewer) {
        return paint(cmd, events, host, board, size, bindings, viewer, ItemQualityLook::ofQuality);
    }

    /** {@link #paint} over an injected quality reading (a quality id to its look; null for one the server lacks). */
    @Nonnull
    static String paint(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String host,
            @Nonnull TreeBoard board, @Nonnull Size size, @Nonnull Bindings bindings, @Nullable PlayerRef viewer,
            @Nonnull Function<String, ItemQualityLook> qualities) {
        cmd.clear(host);
        cmd.append(host, size.board);
        String b = KitPaint.child(host, 0) + " #Board";

        List<BoardNode> basics = board.basics();
        cmd.set(b + " #Basics.Visible", !basics.isEmpty());
        if (!basics.isEmpty()) {
            Message name = board.basicsName();
            KitPaint.text(cmd, b + " #BasicsName", name != null ? name : KitText.basics());
            KitPaint.optional(cmd, b + " #BasicsLine", size.small() ? null : board.basicsLine());
            String nodes = b + " #BasicsNodes";
            for (int i = 0; i < basics.size(); i++) {
                node(cmd, events, nodes, i, basics.get(i), size, bindings.node(null, basics.get(i)), viewer,
                        qualities);
            }
        }

        List<BoardColumn> columns = board.columns();
        int count = Math.min(MAX_COLUMNS, columns.size());
        int width = columnWidth(size.width, count, COLUMN_GAP);
        String host2 = b + " #Columns";
        for (int c = 0; c < count; c++) {
            BoardColumn column = columns.get(c);
            cmd.append(host2, size.column);
            String slot = KitPaint.child(host2, c);
            cmd.setObject(slot + ".Anchor", columnAnchor(width, c < count - 1 ? COLUMN_GAP : 0));
            String col = slot + " #Column";
            KitPaint.text(cmd, col + " #ColName", column.name());
            cmd.set(col + " #ColName.Style.TextColor", column.accent());
            KitPaint.optional(cmd, col + " #ColPoints", column.points());
            KitPaint.optional(cmd, col + " #ColNext", size.small() ? null : column.next());
            UiRetint.fill(cmd, col + " #ColBar", column.accent());
            List<BoardRow> rows = column.rows();
            int lastOpen = lastOpenRow(rows);
            String rowsHost = col + " #Rows";
            for (int r = 0; r < rows.size(); r++) {
                BoardRow data = rows.get(r);
                cmd.append(rowsHost, size.row);
                String row = KitPaint.child(rowsHost, r) + " #Row";
                KitPaint.text(cmd, row + " #Gate", Msg.num(data.gate()));
                ZigStyles.apply(cmd, row + " #Gate.Style", gateStyle(data.state()), viewer);
                if (r == lastOpen) {
                    UiRetint.fill(cmd, row + " #GateLine", column.accent());
                }
                List<BoardNode> nodes = data.nodes();
                for (int n = 0; n < nodes.size(); n++) {
                    node(cmd, events, row + " #Nodes", n, nodes.get(n), size, bindings.node(column, nodes.get(n)),
                            viewer, qualities);
                }
            }
        }
        return b;
    }

    /**
     * Append one node at {@code size} to {@code host} on its own (a gallery's, or any page's row of talents), paint it
     * and bind it to {@code binding} (null binds nothing). Its place is the number of templates this same builder
     * appended to {@code host} since it last cleared it, so a page clears the host (or builds it fresh) in the same
     * update before appending.
     *
     * @return the node's selector, {@code host[i] #Node}
     */
    @Nonnull
    public static String appendNode(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull String host, @Nonnull BoardNode node, @Nonnull Size size, @Nullable EventData binding,
            @Nullable PlayerRef viewer) {
        return node(cmd, events, host, SegmentPainter.appendedSoFar(cmd, host), node, size, binding, viewer,
                ItemQualityLook::ofQuality);
    }

    @Nonnull
    private static String node(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String host,
            int index, @Nonnull BoardNode node, @Nonnull Size size, @Nullable EventData binding,
            @Nullable PlayerRef viewer, @Nonnull Function<String, ItemQualityLook> qualities) {
        cmd.append(host, size.node);
        String n = KitPaint.child(host, index) + " #Node";
        paintNode(cmd, n, node, size, viewer, qualities);
        if (binding != null) {
            events.addEventBinding(CustomUIEventBindingType.Activating, n, binding);
        }
        return n;
    }

    /**
     * Paint {@code node} into the node at {@code selector} (a {@code @ZigTreeNode}, {@code host[i] #Node}), every part
     * both ways, so a partial update repaints a live node whole: the edge by style (the pale gold when the page reads
     * it, the lit gold while a rank can be taken, none otherwise); its frame (its quality's slot art, else the plain
     * slot's, the plain slot's while switched off; hidden where neither reads); its picture, or an untaken choice's
     * first two faces; the locked veil and lock (a switched-off node the veil alone), or the lighter veil on an untaken
     * node there is nothing to take with; its count (never on the small board, never switched off)
     * in the body ink, white once partway, gold at its top rank; its place in the plan; its tooltip.
     */
    public static void paintNode(@Nonnull UICommandBuilder cmd, @Nonnull String selector, @Nonnull BoardNode node,
            @Nonnull Size size, @Nullable PlayerRef viewer) {
        paintNode(cmd, selector, node, size, viewer, ItemQualityLook::ofQuality);
    }

    static void paintNode(@Nonnull UICommandBuilder cmd, @Nonnull String n, @Nonnull BoardNode node,
            @Nonnull Size size, @Nullable PlayerRef viewer, @Nonnull Function<String, ItemQualityLook> qualities) {
        ZigStyles.apply(cmd, n + ".Style", edgeStyle(node), viewer);
        String art = frameArt(node.shownFrame(), qualities);
        cmd.set(n + " #Frame.Visible", art != null);
        if (art != null) {
            cmd.set(n + " #Frame.AssetPath", art);
        }
        boolean faces = node.showsFaces();
        cmd.set(n + " #Faces.Visible", faces);
        if (faces) {
            List<Picture> shown = node.faces();
            KitPaint.picture(cmd, n + " #Choice0", shown.get(0));
            KitPaint.picture(cmd, n + " #Choice1", shown.size() > 1 ? shown.get(1) : Picture.NONE);
            KitPaint.picture(cmd, n + " #Pic", Picture.NONE);
        } else {
            KitPaint.picture(cmd, n + " #Pic", node.picture());
        }
        boolean locked = node.state() == NodeState.LOCKED;
        cmd.set(n + " #VeilLocked.Visible", locked || node.state() == NodeState.OFF);
        cmd.set(n + " #Lock.Visible", locked);
        cmd.set(n + " #VeilDim.Visible", !locked && node.state() == NodeState.NO_POINTS && node.taken() == 0);
        boolean count = !size.small() && node.showsCount();
        cmd.set(n + " #CountBack.Visible", count);
        if (count) {
            KitPaint.text(cmd, n + " #Count", KitText.nodeCount(node.taken(), node.ranks()));
            cmd.set(n + " #Count.Style.TextColor", countInk(node));
        }
        Message plan = node.plan();
        cmd.set(n + " #Plan.Visible", plan != null);
        if (plan != null) {
            KitPaint.text(cmd, n + " #PlanNo", plan);
        }
        KitPaint.tooltip(cmd, n, node.tooltip());
    }

    /** The node's edge, by style: the page reads it, else a rank can be taken now, else none. */
    @Nonnull
    static ZigStyles.Name edgeStyle(@Nonnull BoardNode node) {
        if (node.selected()) {
            return ZigStyles.Name.TREE_NODE_SELECTED;
        }
        return node.canTake() ? ZigStyles.Name.TREE_NODE_CAN_TAKE : ZigStyles.Name.TREE_NODE;
    }

    /** A gate number's look by its row's state. */
    @Nonnull
    static ZigStyles.Name gateStyle(@Nonnull BoardRow.State state) {
        return switch (state) {
            case OPEN -> ZigStyles.Name.TREE_GATE;
            case NEXT -> ZigStyles.Name.TREE_GATE_NEXT;
            case LOCKED -> ZigStyles.Name.TREE_GATE_LOCKED;
        };
    }

    /** A node's count ink: gold at its top rank, white once partway, the body ink untaken. */
    @Nonnull
    static String countInk(@Nonnull BoardNode node) {
        if (node.top()) {
            return ZigTokens.MARK_LIT;
        }
        return node.taken() > 0 ? ZigTokens.INK_BRIGHT : ZigTokens.INK_BODY;
    }

    /**
     * The slot art a node's frame draws: its quality's, else the plain slot's ({@link BoardNode#DEFAULT_FRAME}), so an
     * unknown frame still draws a slot; null where neither reads (no quality store loaded).
     */
    @Nullable
    static String frameArt(@Nonnull String frame, @Nonnull Function<String, ItemQualityLook> qualities) {
        ItemQualityLook look = qualities.apply(frame);
        if (look == null || look.slotTexture() == null) {
            look = qualities.apply(BoardNode.DEFAULT_FRAME);
        }
        return look == null ? null : look.slotTexture();
    }

    /**
     * One column's width on a board {@code boardWidth} wide holding {@code columns} side by side, {@code gap} between
     * each two (pure): three on the board are 280, four 207; on the small board 138 and 101. No columns read as one.
     */
    public static int columnWidth(int boardWidth, int columns, int gap) {
        int n = Math.max(1, columns);
        return Math.max(0, (boardWidth - gap * (n - 1)) / n);
    }

    /**
     * The row a branch's gate line sits under (pure): the last open row that a row not yet open follows; -1 when every
     * row is open, none is, or the rows are empty.
     */
    public static int lastOpenRow(@Nonnull List<BoardRow> rows) {
        for (int i = 0; i + 1 < rows.size(); i++) {
            if (rows.get(i).state() == BoardRow.State.OPEN && rows.get(i + 1).state() != BoardRow.State.OPEN) {
                return i;
            }
        }
        return -1;
    }

    /** A column's place as the one whole Anchor the client takes: its width and the gap after it. */
    @Nonnull
    private static Anchor columnAnchor(int width, int gap) {
        Anchor anchor = new Anchor();
        anchor.setWidth(Value.of(width));
        anchor.setRight(Value.of(gap));
        return anchor;
    }
}
