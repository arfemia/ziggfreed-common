package com.ziggfreed.common.ui.kit;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import javax.annotation.Nonnull;

import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;

/**
 * The two tile paints as they read before PAGELAG, kept for the page-cost harness alone
 * ({@code ui.menu.PageOpenCostHarnessTest}), so a before and an after are timed in one JVM side by side: track tiles
 * whose strips placed each cell by walking the builder ({@link StripPainter#append}), and both grids writing every
 * part's {@code .Visible} whether or not it differs from the template. Nothing else calls it.
 */
public final class PaintedBeforePagelag {

    private PaintedBeforePagelag() {
    }

    /** {@link TilePainter#trackTiles} before PAGELAG. */
    public static void trackTiles(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String grid,
            @Nonnull List<TrackTile> tiles, @Nonnull Function<TrackTile, EventData> binding,
            @Nonnull Function<TrackTile, Message> tooltip) {
        cmd.clear(grid);
        for (int i = 0; i < tiles.size(); i++) {
            TrackTile tile = tiles.get(i);
            cmd.append(grid, TilePainter.TRACK_TEMPLATE);
            String t = KitPaint.child(grid, i) + " #Tile";
            KitPaint.picture(cmd, t + " #Pic", tile.picture());
            KitPaint.text(cmd, t + " #Name", tile.name());
            KitPaint.optional(cmd, t + " #Sub", tile.sub());
            KitPaint.text(cmd, t + " #Level", tile.level());
            Progress progress = tile.progress();
            cmd.set(t + " #BarTrack.Visible", progress != null);
            if (progress != null) {
                cmd.set(t + " #Bar.Value", progress.fraction());
            }
            String strip = t + " #Strip";
            cmd.clear(strip);
            for (StripCell cell : tile.strip()) {
                StripPainter.append(cmd, strip, cell.tooltip() == null ? cell : cell.withTooltip(null), false);
            }
            KitPaint.optional(cmd, t + " #Span", tile.span());
            KitPaint.optional(cmd, t + " #State", tile.state());
            if (tile.state() != null) {
                cmd.set(t + " #State.Style.TextColor", tile.stateTone().textHex());
            }
            Pill badge = tile.badge();
            cmd.set(t + " #Badge.Visible", badge != null);
            if (badge != null) {
                PillPainter.paint(cmd, t + " #Badge", badge);
            }
            cmd.set(t + " #Veil.Visible", tile.locked());
            cmd.set(t + " #Lock.Visible", tile.locked());
            Message tip = tooltip.apply(tile);
            if (tip != null) {
                KitPaint.tooltip(cmd, t, tip);
            }
            EventData data = binding.apply(tile);
            if (data != null) {
                events.addEventBinding(CustomUIEventBindingType.Activating, t, data);
            }
        }
    }

    /** {@link TilePainter#wares} before PAGELAG. */
    @Nonnull
    public static List<String> wares(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull String grid, @Nonnull List<WareTile> tiles, @Nonnull Function<WareTile, EventData> binding) {
        cmd.clear(grid);
        List<String> selectors = new ArrayList<>(tiles.size());
        for (int i = 0; i < tiles.size(); i++) {
            WareTile tile = tiles.get(i);
            cmd.append(grid, TilePainter.WARE_TEMPLATE);
            String w = KitPaint.child(grid, i) + " #Ware";
            if (tile.selected()) {
                ZigStyles.apply(cmd, w + ".Style", ZigStyles.Name.TILE_SELECTED, null);
            }
            KitPaint.picture(cmd, w + " #Pic", tile.picture());
            KitPaint.text(cmd, w + " #Name", tile.name());
            Message cost = tile.cost();
            cmd.set(w + " #Foot.Visible", cost != null);
            if (cost != null) {
                KitPaint.text(cmd, w + " #Cost", cost);
                if (tile.costShort()) {
                    cmd.set(w + " #Cost.Style.TextColor", ZigTokens.TONE_DANGER_TEXT);
                }
                cmd.set(w + " #CostPic.Visible", KitPaint.picture(cmd, w + " #CostPic", tile.costPicture()));
            }
            Pill badge = tile.badge();
            cmd.set(w + " #Badge.Visible", badge != null);
            if (badge != null) {
                PillPainter.paint(cmd, w + " #Badge", badge);
            }
            cmd.set(w + " #Scrim.Visible", tile.dimmed());
            cmd.set(w + " #Lock.Visible", tile.locked());
            if (tile.tooltip() != null) {
                KitPaint.tooltip(cmd, w, tile.tooltip());
            }
            EventData data = binding.apply(tile);
            if (data != null) {
                events.addEventBinding(CustomUIEventBindingType.Activating, w, data, false);
            }
            selectors.add(w);
        }
        return selectors;
    }
}
