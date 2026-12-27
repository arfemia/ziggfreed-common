package com.ziggfreed.common.settings.page;

import com.ziggfreed.common.util.Internal;

/**
 * The Settings tab's numbers, which its documents spell too ({@code ZigCardsDocumentTest} holds the two
 * together): the paddings around the cards and the tile's footprint. A tile's height is its least one: it
 * grows with its words, and the grid with its tiles, so no height is worked out here.
 */
@Internal
public final class SettingsLayout {

    /** {@code #SettingsPanel}'s left padding, beside the rail. */
    public static final int PANEL_PADDING_LEFT = 12;

    /** {@code #Sections}' right padding, the scrollbar's room. */
    public static final int SECTIONS_PADDING_RIGHT = 8;

    /** {@code @ZigSectionCard}'s padding, all four sides. */
    public static final int CARD_PADDING = 12;

    /** {@code @ZigTile}'s width, its least height and the spacing after it. */
    public static final int TILE_WIDTH = 210;
    public static final int TILE_HEIGHT = 104;
    public static final int TILE_RIGHT = 8;
    public static final int TILE_BOTTOM = 8;

    private SettingsLayout() {
    }
}
