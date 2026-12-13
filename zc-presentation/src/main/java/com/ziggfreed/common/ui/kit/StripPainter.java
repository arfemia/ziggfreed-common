package com.ziggfreed.common.ui.kit;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;

import com.ziggfreed.common.ui.UiRetint;

/**
 * Paints a decade strip (a tile's ten levels, a road's folded decade) and its rung form (a ladder of levels and what
 * each pays): each cell one {@code @ZigStripCell}, appended fresh ({@code Pages/ZigStripCell.ui} at 16,
 * {@code Pages/ZigStripCellLarge.ui} at 22, {@code Pages/ZigStripRung.ui} for a rung), so a cell is painted only where
 * its kind differs from the template's resting cell (a level ahead: the scrim and a small unlit dot), which keeps a
 * page of twenty-five strips light. Selectors: a cell {@code host[i] #Cell}; a rung {@code #Rungs[i]} (its cell
 * {@code #Cell}, {@code #RungLevel}, {@code #RungCaption}); a ladder's {@code #LadderLine} and {@code #LadderFill}.
 */
public final class StripPainter {

    public static final String CELL = "Pages/ZigStripCell.ui";
    public static final String CELL_LARGE = "Pages/ZigStripCellLarge.ui";
    public static final String RUNG = "Pages/ZigStripRung.ui";

    /** The two cell sides. */
    public static final int SIDE = 16;
    public static final int SIDE_LARGE = 22;

    /** A rung's width; the ladder's line runs from the first rung's centre to the last's. */
    public static final int RUNG_WIDTH = 120;

    /** Where the ladder's line sits: the large cell's middle. */
    static final int LINE_TOP = 10;

    /** A cell's mark. */
    enum Mark {
        DOT("#Dot", 6),
        BULLET("#Bullet", 3),
        CHEST("#Chest", 1),
        CHEST_OFF("#ChestOff", 1),
        LOCK("#Lock", 4);

        private final String id;
        /** The inset the template draws it at. */
        private final int resting;

        Mark(@Nonnull String id, int resting) {
            this.id = id;
            this.resting = resting;
        }
    }

    /**
     * How a cell of one kind differs from the resting cell: its edge's colour (null for none), the inset of its scrim
     * and of its gold wash (no wash at 0), its mark, the mark's inset and its tint (null keeps the template's).
     */
    record Look(@Nullable String edge, int backInset, int washInset, @Nonnull Mark mark, int markInset,
            @Nullable String markTint) {
    }

    private StripPainter() {
    }

    /** Clear {@code host} (an {@code @ZigStrip}) and append one cell per entry, 16 or 22 ({@code large}). */
    public static void paint(@Nonnull UICommandBuilder cmd, @Nonnull String host, @Nonnull List<StripCell> cells,
            boolean large) {
        cmd.clear(host);
        // Cleared just now, so each cell's place is its index here: no walk of the builder per cell (PAGELAG).
        for (int i = 0; i < cells.size(); i++) {
            appendAt(cmd, host, i, cells.get(i), large);
        }
    }

    /**
     * {@link #paint} for a strip inside a button (a track tile, a road's folded decade): every cell's tooltip left
     * off, since a tooltip host takes its button's click.
     */
    static void paintInButton(@Nonnull UICommandBuilder cmd, @Nonnull String host, @Nonnull List<StripCell> cells) {
        cmd.clear(host);
        for (int i = 0; i < cells.size(); i++) {
            StripCell cell = cells.get(i);
            appendAt(cmd, host, i, cell.tooltip() == null ? cell : cell.withTooltip(null), false);
        }
    }

    /**
     * Append one cell to {@code host} and paint it. Its place is the number of templates this same builder appended to
     * {@code host} since it last cleared it.
     *
     * @return the cell's selector, {@code host[i] #Cell}
     */
    @Nonnull
    public static String append(@Nonnull UICommandBuilder cmd, @Nonnull String host, @Nonnull StripCell cell,
            boolean large) {
        return appendAt(cmd, host, SegmentPainter.appendedSoFar(cmd, host), cell, large);
    }

    /** {@link #append} at a place the caller knows ({@code host[index]}, the templates appended since its clear). */
    @Nonnull
    private static String appendAt(@Nonnull UICommandBuilder cmd, @Nonnull String host, int index,
            @Nonnull StripCell cell, boolean large) {
        cmd.append(host, large ? CELL_LARGE : CELL);
        String c = KitPaint.child(host, index) + " #Cell";
        paintFresh(cmd, c, cell);
        return c;
    }

    /**
     * A ladder ({@code ladder}, an {@code @ZigStripLadder}): clear its rungs and append one per entry (its large cell
     * drawn bare on the line where its kind has no edge or wash, its level, and what it pays, in copper for the next to
     * reach), then the line from the first rung's centre to the last's and its lit part up to the last rung reached
     * ({@link #fillWidth}).
     */
    public static void ladder(@Nonnull UICommandBuilder cmd, @Nonnull String ladder, @Nonnull List<StripCell> rungs) {
        String host = ladder + " #Rungs";
        cmd.clear(host);
        for (int i = 0; i < rungs.size(); i++) {
            StripCell rung = rungs.get(i);
            cmd.append(host, RUNG);
            String r = KitPaint.child(host, i);
            String cell = r + " #Cell";
            Look look = paintFresh(cmd, cell, rung);
            if (look.edge() == null && look.washInset() == 0) {
                cmd.set(cell + " #Back.Visible", false);
            }
            KitPaint.optional(cmd, r + " #RungLevel", rung.number());
            Message caption = rung.caption();
            KitPaint.optional(cmd, r + " #RungCaption", caption);
            if (caption != null && rung.next()) {
                cmd.set(r + " #RungCaption.Style.TextColor", ZigTokens.INK_COPPER);
            }
        }
        cmd.setObject(ladder + " #LadderLine.Anchor", line(lineWidth(rungs.size())));
        int fill = fillWidth(rungs);
        cmd.set(ladder + " #LadderFill.Visible", fill > 0);
        if (fill > 0) {
            cmd.setObject(ladder + " #LadderFill.Anchor", line(fill));
        }
    }

    /** The ladder's whole line (pure): from the first rung's centre to the last's. */
    public static int lineWidth(int rungs) {
        return Math.max(0, rungs - 1) * RUNG_WIDTH;
    }

    /** The ladder line's lit part (pure): from the first rung's centre to the last rung reached; 0 below two. */
    public static int fillWidth(@Nonnull List<StripCell> rungs) {
        int last = -1;
        for (int i = 0; i < rungs.size(); i++) {
            if (rungs.get(i).reached()) {
                last = i;
            }
        }
        return Math.max(0, last) * RUNG_WIDTH;
    }

    /**
     * Paint {@code cell} onto a freshly appended cell at {@code c}: only what its kind changes of the resting cell, then
     * its tooltip when it has one.
     */
    @Nonnull
    private static Look paintFresh(@Nonnull UICommandBuilder cmd, @Nonnull String c, @Nonnull StripCell cell) {
        Look look = look(cell);
        if (look.edge() != null) {
            cmd.set(c + " #Edge.Visible", true);
            if (!ZigTokens.MARK_LIT.equals(look.edge())) {
                UiRetint.fill(cmd, c + " #Edge", look.edge());
            }
        }
        if (look.backInset() != 0) {
            cmd.setObject(c + " #Back.Anchor", inset(look.backInset()));
        }
        if (look.washInset() != 0) {
            cmd.set(c + " #Wash.Visible", true);
            if (look.washInset() != 1) {
                cmd.setObject(c + " #Wash.Anchor", inset(look.washInset()));
            }
        }
        if (look.mark() != Mark.DOT) {
            cmd.set(c + " #Dot.Visible", false);
            cmd.set(c + " " + look.mark().id + ".Visible", true);
        }
        if (look.markInset() != look.mark().resting) {
            cmd.setObject(c + " " + look.mark().id + ".Anchor", inset(look.markInset()));
        }
        if (look.markTint() != null) {
            UiRetint.retintColor(cmd, c + " " + look.mark().id, look.markTint());
        }
        if (cell.tooltip() != null) {
            KitPaint.tooltip(cmd, c, cell.tooltip());
        }
        return look;
    }

    /** What a cell of each kind changes of the resting cell (pure). */
    @Nonnull
    static Look look(@Nonnull StripCell cell) {
        String accent = cell.accent() != null ? cell.accent() : ZigTokens.MARK_LIT;
        return switch (cell.kind()) {
            case SPENT -> new Look(null, 0, 0, Mark.DOT, 4, accent);
            case WAITING -> new Look(ZigTokens.MARK_LIT, 1, 1, Mark.DOT, 3, ZigTokens.MARK_LIT);
            case HERE -> new Look(ZigTokens.INK_BRIGHT, 2, 0, Mark.DOT, 4, accent);
            case HERE_WAITING -> new Look(ZigTokens.INK_BRIGHT, 2, 2, Mark.DOT, 3, ZigTokens.MARK_LIT);
            case AHEAD -> new Look(null, 0, 0, Mark.DOT, 6, null);
            case ROW_OPENS -> new Look(null, 0, 0, Mark.BULLET, 3, null);
            case OPENED -> new Look(null, 0, 0, Mark.BULLET, 2, ZigTokens.MARK_LIT);
            case CACHE_WAITS -> new Look(ZigTokens.MARK_LIT, 1, 1, Mark.CHEST, 1, null);
            case COLLECTED -> new Look(null, 0, 0, Mark.CHEST, 1, null);
            case CACHE_AHEAD -> new Look(null, 0, 0, Mark.CHEST_OFF, 1, null);
            case LOCKED -> new Look(null, 0, 0, Mark.LOCK, 4, null);
        };
    }

    @Nonnull
    private static Anchor inset(int px) {
        Anchor anchor = new Anchor();
        anchor.setFull(Value.of(px));
        return anchor;
    }

    @Nonnull
    private static Anchor line(int width) {
        Anchor anchor = new Anchor();
        anchor.setLeft(Value.of(RUNG_WIDTH / 2));
        anchor.setTop(Value.of(LINE_TOP));
        anchor.setWidth(Value.of(width));
        anchor.setHeight(Value.of(2));
        return anchor;
    }
}
