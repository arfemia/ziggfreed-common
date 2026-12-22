package com.ziggfreed.common.ui.menu;

import com.ziggfreed.common.ui.ZigFrame;
import com.ziggfreed.common.ui.ZigType;
import com.ziggfreed.common.util.Internal;

/**
 * The shared menu frame's one set of numbers. {@code ZigFrames.ui}'s {@code @ZigMenuFrame} and
 * {@code Pages/ZigMenuTab.ui} spell the same values (a document cannot read a Java constant), and
 * {@code ZigMenuDocumentsTest} holds them together; a page on the frame derives its own widths from
 * {@link #BODY_WIDTH}, never a literal. The frame is the band (the game's Chapter look, {@link ZigFrame}) with the
 * rail as its left column, vanilla's own left rail ({@code Pages/WorldEvent/WorldEventNavButton.ui},
 * {@code Pages/UIGallery/CategoryButton.ui}).
 */
@Internal
public final class MenuFrame {

    /**
     * The frame's one size, for every page on the rail: the band's content column. The band ({@link ZigFrame})
     * reaches {@link ZigFrame#BAND_HEAD} above and below it for its head and foot, so the column is short enough for
     * the whole band, {@code FRAME_HEIGHT + 2 * BAND_HEAD} = 1076, to fit a 1080 screen.
     */
    public static final int FRAME_WIDTH = 1570;
    public static final int FRAME_HEIGHT = 920;

    /** The frame's {@code #Content} padding, all four sides. */
    public static final int FRAME_PADDING = 12;

    /** The rail column, {@link #RAIL}. */
    public static final int RAIL_WIDTH = 250;

    /** The rail pane's padding, all four sides (vanilla's pane padding). */
    public static final int RAIL_PADDING = 8;

    /** Vanilla's vertical separator between the rail and the page ({@code Common.ui}'s {@code @VerticalSeparator}). */
    public static final int SEPARATOR_WIDTH = 6;

    /** The space either side of the separator (vanilla's {@code Pages/Point/PointInspectorPage.ui} spacing). */
    public static final int SEPARATOR_MARGIN = 8;

    /** What a page's own columns share, beside the rail and its separator. */
    public static final int BODY_WIDTH = FRAME_WIDTH - 2 * FRAME_PADDING - RAIL_WIDTH - SEPARATOR_WIDTH
            - 2 * SEPARATOR_MARGIN;

    /** The rail host: a themeable pane (it carries a {@code Background}), holding the branding hosts and the list. */
    public static final String RAIL = "#MenuRail";

    /** The list the rail's rows are appended into, by index. */
    public static final String LIST = "#MenuList";

    /** One rail row: 32 high with 4 below, 10 in from each side (vanilla's row). */
    public static final int ROW_HEIGHT = 32;
    public static final int ROW_GAP = 4;
    public static final int ROW_PADDING = 10;

    /**
     * A tab's picture, before its label, centred in the row ({@link #ICON_INSET} above and below), and the space
     * after it.
     */
    public static final int ICON_SIZE = 28;
    public static final int ICON_INSET = (ROW_HEIGHT - ICON_SIZE) / 2;
    public static final int ICON_GAP = 8;

    /** The selected tab's accent bar. */
    public static final int MARKER_WIDTH = 3;

    /**
     * A tab's second line ({@link MenuSubline}), under its label: vanilla's 20-high one-line value row
     * ({@code Pages/WorldEvent/WorldEventCoordinateRow.ui}), its picture centred in it ({@link #SUBLINE_ICON_INSET}
     * above and below) and the space after the picture. A row showing one grows by exactly that line, to
     * {@link #TALL_ROW_HEIGHT}; a row without one keeps {@link #ROW_HEIGHT}.
     */
    public static final int SUBLINE_HEIGHT = 20;
    public static final int SUBLINE_ICON_SIZE = 16;
    public static final int SUBLINE_ICON_INSET = (SUBLINE_HEIGHT - SUBLINE_ICON_SIZE) / 2;
    public static final int SUBLINE_ICON_GAP = 6;
    public static final int TALL_ROW_HEIGHT = ROW_HEIGHT + SUBLINE_HEIGHT;

    /**
     * A tab label: the body step, uppercase, shrinking to fit but never under the floor. A section heading:
     * vanilla's section step, bold, uppercase. The sizes are {@link ZigType}'s ({@code Common/ZigType.ui}).
     */
    public static final int LABEL_SIZE = ZigType.BODY;
    public static final int LABEL_MIN_SIZE = ZigType.FLOOR;
    public static final int SECTION_LABEL_SIZE = ZigType.SECTION;

    /**
     * The longest rail label, in characters once uppercased (the rail draws it in capitals), that stays on one
     * line: the label has {@code RAIL_WIDTH - 2 * RAIL_PADDING - 4 (the list's scroll gutter) - 2 * ROW_PADDING
     * - ICON_SIZE - ICON_GAP} = 174px, and a capital at the 13px shrink floor is about 8.7px.
     */
    public static final int RAIL_LABEL_MAX_CHARS = 20;

    private MenuFrame() {
    }
}
