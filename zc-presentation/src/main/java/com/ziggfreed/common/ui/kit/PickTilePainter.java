package com.ziggfreed.common.ui.kit;

import java.util.List;
import java.util.function.Function;

import javax.annotation.Nonnull;

import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.ziggfreed.common.util.Internal;

/**
 * Paints {@link PickTile}s ({@code @ZigPickTile}): the whole tile one button, its picture, its line and one short state
 * line, the selected look on the one being read. Two sizes, one template: a grid of them ({@link #TEMPLATE}) and a row of
 * large ones ({@link #TEMPLATE_LARGE}).
 *
 * <p>Selectors: a tile's button is {@code host[i] #Tile}.
 */
@Internal
public final class PickTilePainter {

    /** One tile of a wrapping grid. */
    public static final String TEMPLATE = "Pages/ZigPickTile.ui";

    /** One large tile of a row. */
    public static final String TEMPLATE_LARGE = "Pages/ZigPickTileLarge.ui";

    private PickTilePainter() {
    }

    /**
     * Tiles into {@code grid} (a scroll group laid out {@code LeftWrap}, or a group inside one), cleared first, each
     * bound to {@code binding}'s answer. In a build or a partial update alike.
     */
    public static void grid(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String grid,
            @Nonnull List<PickTile> tiles, @Nonnull Function<PickTile, EventData> binding) {
        append(cmd, events, grid, TEMPLATE, tiles, binding);
    }

    /** {@link #grid} with the large tile, for a row a page always shows. Repaint it with {@link #repaintLarge}. */
    public static void large(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String row,
            @Nonnull List<PickTile> tiles, @Nonnull Function<PickTile, EventData> binding) {
        append(cmd, events, row, TEMPLATE_LARGE, tiles, binding);
    }

    /**
     * The large tiles {@code row} already holds, written again in place and bound to nothing new. {@code tiles} is the
     * same things in the same order the row was painted with.
     */
    public static void repaintLarge(@Nonnull UICommandBuilder cmd, @Nonnull String row, @Nonnull List<PickTile> tiles) {
        for (int i = 0; i < tiles.size(); i++) {
            String tile = KitPaint.child(row, i) + " #Tile";
            largeName(cmd, tile);
            paint(cmd, tile, tiles.get(i), true);
        }
    }

    /** The large tile's name at rest: a step larger than the grid's, and back from the ink of one that was dimmed. */
    private static void largeName(@Nonnull UICommandBuilder cmd, @Nonnull String tile) {
        ZigStyles.applyText(cmd, tile + " #Name.Style", ZigStyles.Text.BULLET_NAME);
    }

    private static void append(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String host,
            @Nonnull String template, @Nonnull List<PickTile> tiles, @Nonnull Function<PickTile, EventData> binding) {
        cmd.clear(host);
        for (int i = 0; i < tiles.size(); i++) {
            cmd.append(host, template);
            String tile = KitPaint.child(host, i) + " #Tile";
            if (template.equals(TEMPLATE_LARGE)) {
                largeName(cmd, tile);
            }
            paint(cmd, tile, tiles.get(i), false);
            EventData data = binding.apply(tiles.get(i));
            if (data != null) {
                events.addEventBinding(CustomUIEventBindingType.Activating, tile, data);
            }
        }
    }

    /** One tile; on a {@code live} one every part is written both ways, on a fresh one only what parts from the template. */
    private static void paint(@Nonnull UICommandBuilder cmd, @Nonnull String tile, @Nonnull PickTile data, boolean live) {
        if (live || data.selected()) {
            ZigStyles.apply(cmd, tile + ".Style",
                    data.selected() ? ZigStyles.Name.TILE_SELECTED : ZigStyles.Name.TILE, null);
        }
        KitPaint.picture(cmd, tile + " #Pic", data.picture());
        KitPaint.text(cmd, tile + " #Name", data.name());
        if (data.dimmed()) {
            cmd.set(tile + " #Name.Style.TextColor", ZigTokens.INK_MUTED);
        }
        if (live || data.dimmed()) {
            cmd.set(tile + " #Veil.Visible", data.dimmed());
        }
        if (live || data.state() != null) {
            KitPaint.optional(cmd, tile + " #State", data.state());
            cmd.set(tile + " #State.Style.TextColor", data.stateTone().textHex());
        }
    }
}
