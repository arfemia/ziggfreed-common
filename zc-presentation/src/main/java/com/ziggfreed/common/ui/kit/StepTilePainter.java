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
 * Paints a grid of step tiles ({@code Pages/ZigStepTile.ui}, {@link StepTile}): a page that lets the player pick one
 * thing of many and read it beside the grid, each thing showing its steps at a glance (a trainer's skills, each with its
 * lessons). The grid is a wrapping group the page owns; it is cleared first and one tile appended per record, so a
 * repaint never doubles it, and each tile is bound to {@code binding}'s answer (null leaves it unbound) without locking
 * the interface, since a pick answers with a partial update.
 *
 * <p>Selectors: a tile's button {@code grid[i] #Tile}.
 */
@Internal
public final class StepTilePainter {

    /** One tile. */
    public static final String TEMPLATE = "Pages/ZigStepTile.ui";

    private StepTilePainter() {
    }

    /**
     * Tiles into {@code grid}: the selected look on the one being read, the picture, the name, the line under it, the
     * gold number, the steps ({@link StripPainter}, no cell tooltips inside a button) and the words after them, the state
     * line in its tone's colour, the gold edge on a tile where something waits, and the tooltip.
     */
    public static void paint(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String grid,
            @Nonnull List<StepTile> tiles, @Nonnull Function<StepTile, EventData> binding) {
        cmd.clear(grid);
        for (int i = 0; i < tiles.size(); i++) {
            StepTile tile = tiles.get(i);
            cmd.append(grid, TEMPLATE);
            String t = KitPaint.child(grid, i) + " #Tile";
            // Appended just now, so each part still reads as the template draws it (the gold number, the words after
            // the steps and the edge hidden): only a part that differs from that is written (PAGELAG).
            if (tile.selected()) {
                ZigStyles.apply(cmd, t + ".Style", ZigStyles.Name.TILE_SELECTED, null);
            }
            KitPaint.picture(cmd, t + " #Pic", tile.picture());
            KitPaint.text(cmd, t + " #Name", tile.name());
            if (tile.sub() != null) {
                KitPaint.text(cmd, t + " #Sub", tile.sub());
            }
            if (tile.level() != null) {
                cmd.set(t + " #Level.Visible", true);
                KitPaint.text(cmd, t + " #Level", tile.level());
            }
            StripPainter.paintInButton(cmd, t + " #Strip", tile.steps());
            if (tile.span() != null) {
                cmd.set(t + " #Span.Visible", true);
                KitPaint.text(cmd, t + " #Span", tile.span());
            }
            if (tile.state() != null) {
                KitPaint.text(cmd, t + " #State", tile.state());
                cmd.set(t + " #State.Style.TextColor", tile.stateTone().textHex());
            }
            if (tile.waits()) {
                cmd.set(t + " #Mark.Visible", true);
            }
            if (tile.tooltip() != null) {
                KitPaint.tooltip(cmd, t, tile.tooltip());
            }
            EventData data = binding.apply(tile);
            if (data != null) {
                events.addEventBinding(CustomUIEventBindingType.Activating, t, data, false);
            }
        }
    }
}
