package com.ziggfreed.common.ui.toast;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.ItemGridSlot;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.ziggfreed.common.ui.UiRetint;
import com.ziggfreed.common.util.Internal;

/**
 * Single source of truth for the {@code #ZigToast} element-id contract over the shared
 * {@code Pages/ZigToast.ui} fragment (appended once per page by
 * {@code ToastablePage.renderToastInto}). Both the in-page overlay and a future HUD overlay
 * write through this, over the same markup block, so the contract lives in exactly one place.
 *
 * <p><b>Show/hide via Anchor collapse.</b> The toast Group is always {@code Visible} (never
 * toggled - a page {@code sendUpdate} cannot drive {@code Visible} {@code false->true}).
 * Instead {@link #apply} expands its {@code Anchor} to the full panel size and
 * {@link #applyIdle} collapses it to {@code 0x0} (the engine-sanctioned "zero-size styling"
 * that IS settable over {@code sendUpdate}). A collapsed {@code 0x0} box renders nothing, so
 * the bordered panel is invisible when idle. This lets a toast show without a page reopen,
 * preserving scroll position.
 *
 * <p><b>The headline.</b> It sits in a Left-laid row ({@code #ZigToastHead}) so a picture can
 * lead it; the icon cell and its gap collapse to zero width when the toast carries none, and the
 * centered label takes the whole panel width back.
 *
 * <p><b>Body rows.</b> The fragment pre-bakes {@link #MAX_LINES} reward rows
 * ({@code #ZigToastRow<i>}: a 24px {@code ItemGrid} icon + a Label), because a
 * {@code sendUpdate} can only restyle existing elements, never append new ones. A used row
 * expands its Anchor and fills text + icon slots; an unused row collapses to {@code 0x0} with
 * cleared text/slots so it can never paint. An icon-less line collapses just the row's icon
 * cell (same Anchor trick).
 *
 * <p><b>Sections.</b> A {@link ToastLine#heading() heading} row paints its words bold in the
 * toast kind's colour; every other used row resets them to the document's own, so a row reused
 * after a heading never keeps its look. An {@link ToastLine#indented() indented} row insets by its
 * Anchor's {@code Left} (a margin in the inner panel's Top stack), so its picture sits under the
 * heading's words.
 */
@Internal
public final class ToastRenderer {

    /** Body row capacity. MUST match the {@code #ZigToastRow<i>} count in {@code ZigToast.ui}. */
    public static final int MAX_LINES = 21;

    // WIDTH/HEIGHT/ROW_* mirror the static #ZigToast geometry in ZigToast.ui. Top is no longer a
    // constant: the toast is centered in the top third of the screen (see topFor), so apply()
    // recomputes it from the panel height each show.
    private static final int TOP_THIRD_CENTER = 180; // ~1080 canvas / 6; tune in-game if needed
    private static final int WIDTH = 460;
    // Base panel height = outer frame rim (Padding Full 12 -> 24) + inner padding (Vertical 16 -> 32)
    // + the fixed headline height (28). Each visible row then adds its top gap + ROW_H; row 0 uses
    // TITLE_GAP (the title->reward gap), later rows ROW_GAP. Sized to fit content exactly (no
    // FlexWeight slack) so the panel never shows empty space below the last row. MUST match ZigToast.ui.
    private static final int HEIGHT = 84;
    private static final int TITLE_GAP = 16;
    private static final int ROW_GAP = 6;
    private static final int ROW_H = 28;
    private static final int ICON_W = 24;
    // The row's #RowIconGap width, so an indented row's picture lands under a heading's words.
    private static final int ROW_ICON_GAP = 8;
    private static final int INDENT = ICON_W + ROW_ICON_GAP;
    // A row label's own colour in ZigToast.ui (#RowText's Style.TextColor), restored on a plain row.
    private static final String ROW_TEXT_COLOR = "#eef3fa";
    // The headline's own picture and the gap between it and the words. Both collapse to 0 for a
    // toast carrying no icon, which hands the centered label the full panel width back.
    private static final int HEAD_ICON_W = 24;
    private static final int HEAD_ICON_GAP = 8;

    private ToastRenderer() {}

    /** Show the toast: expand the panel + set the headline, kind color and body rows. The
     *  headline + each row text are client-resolved {@link com.hypixel.hytale.server.core.Message}s. */
    public static void apply(@Nonnull UICommandBuilder cmd, @Nonnull ToastSpec spec) {
        List<ToastLine> lines = spec.lines();
        cmd.setObject("#ZigToast.Anchor", anchor(WIDTH, panelHeight(lines.size())));
        // Text from a Message rides TextSpans, NOT .Text: a Label's .Text is a client String
        // property that cannot construct from a raw/composite Message object (it aborts the whole
        // CustomUI update). TextSpans is the Message sink (it encodes the full FormattedMessage,
        // renders any markup per-locale, and renders plain Messages unchanged - the dialogue page
        // pattern). The kind colour stays on the base Style.TextColor (the Message carries no colour).
        cmd.set("#ZigToastText.TextSpans", spec.message());
        cmd.set("#ZigToastText.Style.TextColor", spec.kind().textColor());
        setHeadIcon(cmd, spec.iconItemId());
        // Tint the white frame texture to the kind color (gold REWARD / green SUCCESS / red ERROR)
        // through the shared retint primitive (the ToastKind hex is always 6-digit, so the
        // primitive's hex guard is a no-op here).
        UiRetint.retintColor(cmd, "#ZigToast", spec.kind().textColor());
        for (int i = 0; i < MAX_LINES; i++) {
            if (i < lines.size()) {
                setRow(cmd, i, lines.get(i), spec.kind().textColor());
            } else {
                clearRow(cmd, i);
            }
        }
    }

    /** Hide the toast: collapse the panel to 0x0 (invisible) and clear all content. */
    public static void applyIdle(@Nonnull UICommandBuilder cmd) {
        cmd.setObject("#ZigToast.Anchor", anchor(0, 0));
        cmd.set("#ZigToastText.TextSpans", Message.empty());
        setHeadIcon(cmd, null);
        for (int i = 0; i < MAX_LINES; i++) {
            clearRow(cmd, i);
        }
    }

    /**
     * Show the headline's picture, or ({@code itemId} null or blank) collapse and clear it.
     *
     * <p>The item is a PICTURE here, not a pickup: quantity one and no badge, the same reading the
     * body rows take, because the words beside it already say what it is and how many.
     */
    private static void setHeadIcon(@Nonnull UICommandBuilder cmd, @Nullable String itemId) {
        boolean shown = itemId != null && !itemId.isBlank();
        cmd.setObject("#ZigToastIcon.Anchor", anchorWh(shown ? HEAD_ICON_W : 0, shown ? HEAD_ICON_W : 0));
        cmd.setObject("#ZigToastIconGap.Anchor", anchorWh(shown ? HEAD_ICON_GAP : 0, 0));
        cmd.set("#ZigToastIcon.Slots", shown
                ? List.of(new ItemGridSlot(new ItemStack(itemId.trim(), 1)))
                : List.<ItemGridSlot>of());
    }

    /**
     * Collapse + clear one unused body row. Its words' colour and weight are left as they are: a
     * collapsed row paints nothing, and {@link #setRow} writes both whenever it fills the row again.
     */
    private static void clearRow(@Nonnull UICommandBuilder cmd, int index) {
        String sel = "#ZigToastRow" + index;
        cmd.setObject(sel + ".Anchor", anchor(0, 0));
        cmd.set(sel + " #RowText.TextSpans", Message.empty());
        cmd.set(sel + " #RowIcon.Slots", List.<ItemGridSlot>of());
    }

    /**
     * Fill + expand one body row. A heading paints its words bold in {@code headingColor}; every
     * other row restores the document's own look, so a row reused after a heading never keeps it.
     */
    private static void setRow(@Nonnull UICommandBuilder cmd, int index, @Nonnull ToastLine line,
            @Nonnull String headingColor) {
        String sel = "#ZigToastRow" + index;
        cmd.setObject(sel + ".Anchor", rowAnchor(index, line.indented()));
        cmd.set(sel + " #RowText.TextSpans", line.text());
        cmd.set(sel + " #RowText.Style.TextColor", line.heading() ? headingColor : ROW_TEXT_COLOR);
        cmd.set(sel + " #RowText.Style.RenderBold", line.heading());
        if (line.hasIcon()) {
            cmd.setObject(sel + " #RowIcon.Anchor", anchorWh(ICON_W, ICON_W));
            cmd.set(sel + " #RowIcon.Slots", List.of(
                    new ItemGridSlot(new ItemStack(line.iconItemId(), Math.max(1, line.quantity())))));
        } else {
            // Text-only line: collapse the icon cell so no empty slot frame paints.
            cmd.setObject(sel + " #RowIcon.Anchor", anchorWh(0, 0));
            cmd.set(sel + " #RowIcon.Slots", List.<ItemGridSlot>of());
        }
    }

    @Nonnull
    private static Anchor anchor(int width, int height) {
        // Width-without-Horizontal centers horizontally (native EventTitle pattern); adding
        // Horizontal here would stretch the panel to full width. Top is computed so the panel is
        // centered in the top third of the screen.
        Anchor a = new Anchor();
        a.setTop(Value.of(topFor(height)));
        a.setWidth(Value.of(width));
        a.setHeight(Value.of(height));
        return a;
    }

    /** Top offset that centers a panel of the given height in the top third of the screen. */
    private static int topFor(int height) {
        return Math.max(12, TOP_THIRD_CENTER - height / 2);
    }

    /** Panel height that exactly fits the fixed headline + the visible rows. Row 0 carries the
     *  TITLE_GAP (title->reward gap), later rows ROW_GAP. No FlexWeight slack, so the panel never
     *  shows empty space below the last row. */
    private static int panelHeight(int rows) {
        int height = HEIGHT;
        for (int i = 0; i < rows; i++) {
            height += (i == 0 ? TITLE_GAP : ROW_GAP) + ROW_H;
        }
        return height;
    }

    /** Expanded body-row anchor: top gap + fixed height, flexible width. Row 0 uses the larger
     *  TITLE_GAP so the first reward sits clear of the headline; later rows use ROW_GAP. An indented
     *  row also sets Left (a margin in the Top stack) so it sits under a heading's words; set as the
     *  whole typed object, a plain row's anchor carries no Left and so drops a reused row's inset. */
    @Nonnull
    private static Anchor rowAnchor(int index, boolean indented) {
        Anchor a = new Anchor();
        a.setTop(Value.of(index == 0 ? TITLE_GAP : ROW_GAP));
        a.setHeight(Value.of(ROW_H));
        if (indented) {
            a.setLeft(Value.of(INDENT));
        }
        return a;
    }

    /** A plain width x height anchor (no margins), e.g. the row icon cell. */
    @Nonnull
    private static Anchor anchorWh(int width, int height) {
        Anchor a = new Anchor();
        a.setWidth(Value.of(width));
        a.setHeight(Value.of(height));
        return a;
    }
}
