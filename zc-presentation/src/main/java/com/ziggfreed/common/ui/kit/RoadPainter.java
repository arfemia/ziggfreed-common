package com.ziggfreed.common.ui.kit;

import java.util.List;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;

import com.ziggfreed.common.ui.UiRetint;
import com.ziggfreed.common.ui.icon.ItemQualityLook;
import com.ziggfreed.common.util.Internal;

/**
 * Paints a {@link RoadModel} into a host the page owns (a Top stack, scrolling where it is tall, and at least 400 wide:
 * a row's title wraps onto two lines, which crashes the client once its column falls under one ellipsis, M560; its meta
 * wraps onto as many lines as it needs, so a long one is never cut short): a head
 * ({@code Pages/ZigRoadHead.ui}), a level's row ({@code Pages/ZigRoadRow.ui}) or a folded decade
 * ({@code Pages/ZigRoadDecade.ui}) per entry, in order, the road's line running through every row's marker column. A
 * track's road and a reputation's ranks are the same rows (a rank road hides the number column), so one change
 * repaints both.
 *
 * <p>A row: its one marker shown (the game's rune checks, its gold check tinted in the take's accent, its diamond, its
 * chests); its number (gold while a point waits or the player stands on it, faint ahead; hidden with none); the gold tag
 * over the title (the row the player stands on reads "You are here" unless it says otherwise); its title and meta (faint
 * ahead); up to {@link #MAX_PAYS} small pay slots ({@code Pages/ZigPaySlotSmall.ui}: the item on its quality's slot
 * art, no tooltip); its one action (the kit's action look, bound through {@link RoadBindings#action} while it can be
 * pressed); and on the row the player stands on, the warm selected row with its gold edge. A decade is one button
 * ({@code #Fold}) bound through {@link RoadBindings#decade}: its span, its strip ({@link StripPainter}, 16) and its meta.
 *
 * <p>Selectors: an entry {@code host[i]}; a row's {@code #Marker} layers, {@code #Number}, {@code #Tag},
 * {@code #Title}, {@code #Meta}, {@code #Pays} (each slot {@code #Pays[j]}) and {@code #Action}; a decade's
 * {@code #Fold}, {@code #Span}, {@code #Strip}, {@code #Meta}; a head's {@code #HeadText}.
 */
@Internal
public final class RoadPainter {

    public static final String ROW = "Pages/ZigRoadRow.ui";
    public static final String DECADE = "Pages/ZigRoadDecade.ui";
    public static final String HEAD = "Pages/ZigRoadHead.ui";
    public static final String PAY_SLOT = "Pages/ZigPaySlotSmall.ui";

    /** The most pay slots a row shows. */
    public static final int MAX_PAYS = 4;

    /** A row's least height, with one line of title and one of meta. */
    public static final int ROW_HEIGHT = 56;

    private RoadPainter() {
    }

    /** Clear {@code host} and paint {@code road} into it, each row's action and each decade bound as {@code bindings} says. */
    public static void paint(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String host,
            @Nonnull RoadModel road, @Nonnull RoadBindings bindings, @Nullable PlayerRef viewer) {
        paint(cmd, events, host, road, bindings, viewer, ItemQualityLook::of, ItemQualityLook::ofQuality);
    }

    /** {@link #paint} over injected readings: an item's quality, and a quality's by its id (null for one not shipped). */
    static void paint(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String host,
            @Nonnull RoadModel road, @Nonnull RoadBindings bindings, @Nullable PlayerRef viewer,
            @Nonnull Function<String, ItemQualityLook> looks, @Nonnull Function<String, ItemQualityLook> qualities) {
        cmd.clear(host);
        List<RoadEntry> entries = road.entries();
        for (int i = 0; i < entries.size(); i++) {
            String entry = KitPaint.child(host, i);
            switch (entries.get(i)) {
                case RoadEntry.Head head -> {
                    cmd.append(host, HEAD);
                    KitPaint.text(cmd, entry + " #HeadText", head.text());
                }
                case RoadEntry.Level level -> {
                    cmd.append(host, ROW);
                    row(cmd, events, entry, level, bindings, viewer, looks, qualities);
                }
                case RoadEntry.Decade decade -> {
                    cmd.append(host, DECADE);
                    decade(cmd, events, entry, decade, bindings);
                }
            }
        }
    }

    private static void row(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String r,
            @Nonnull RoadEntry.Level row, @Nonnull RoadBindings bindings, @Nullable PlayerRef viewer,
            @Nonnull Function<String, ItemQualityLook> looks, @Nonnull Function<String, ItemQualityLook> qualities) {
        String marker = r + " " + markerId(row.marker());
        cmd.set(marker + ".Visible", true);
        if (row.marker() == RoadEntry.Marker.TAKEN) {
            UiRetint.retintColor(cmd, marker, row.accent() != null ? row.accent() : ZigTokens.MARK_LIT);
        }
        Message number = row.number();
        KitPaint.optional(cmd, r + " #Number", number);
        if (number != null && numberInk(row) != null) {
            cmd.set(r + " #Number.Style.TextColor", numberInk(row));
        }
        Message tag = row.tag() != null ? row.tag() : row.here() ? KitText.here() : null;
        KitPaint.optional(cmd, r + " #Tag", tag);
        KitPaint.text(cmd, r + " #Title", row.title());
        if (row.faint()) {
            cmd.set(r + " #Title.Style.TextColor", ZigTokens.INK_FAINT);
        }
        KitPaint.optional(cmd, r + " #Meta", row.meta());
        List<PaySlot> pays = row.pays();
        int shown = Math.min(MAX_PAYS, pays.size());
        cmd.set(r + " #Pays.Visible", shown > 0);
        String host = r + " #Pays";
        for (int j = 0; j < shown; j++) {
            PaySlot pay = pays.get(j);
            cmd.append(host, PAY_SLOT);
            String slot = KitPaint.child(host, j);
            String art = KitPaint.slotArt(pay, looks, qualities);
            cmd.set(slot + " #SlotSeen.Visible", art == null);
            cmd.set(slot + " #SlotArt.Visible", art != null);
            if (art != null) {
                cmd.set(slot + " #SlotArt.AssetPath", art);
            }
            KitPaint.picture(cmd, slot + " #Pic", pay.isChoice() ? pay.choices().get(0) : pay.picture());
        }
        DetailAction action = row.action();
        KitPaint.action(cmd, r + " #Action", action, viewer);
        if (action != null && action.enabled()) {
            EventData data = bindings.action(row);
            if (data != null) {
                events.addEventBinding(CustomUIEventBindingType.Activating, r + " #Action", data);
            }
        }
        if (row.here()) {
            UiRetint.fill(cmd, r, ZigTokens.SURFACE_ROW_SELECTED);
            UiRetint.fill(cmd, r + " #Edge", ZigTokens.MARK_LIT);
        }
    }

    private static void decade(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String d,
            @Nonnull RoadEntry.Decade decade, @Nonnull RoadBindings bindings) {
        KitPaint.text(cmd, d + " #Span", decade.span());
        StripPainter.paintInButton(cmd, d + " #Strip", decade.strip());
        KitPaint.optional(cmd, d + " #Meta", decade.meta());
        EventData data = bindings.decade(decade);
        if (data != null) {
            events.addEventBinding(CustomUIEventBindingType.Activating, d + " #Fold", data);
        }
    }

    /** The marker layer a row shows. */
    @Nonnull
    static String markerId(@Nonnull RoadEntry.Marker marker) {
        return switch (marker) {
            case AHEAD -> "#MarkAhead";
            case WAITING -> "#MarkWaiting";
            case HERE -> "#MarkHere";
            case TAKEN -> "#MarkTaken";
            case OPENS -> "#MarkOpens";
            case OPENS_AHEAD -> "#MarkOpensAhead";
            case CACHE -> "#MarkCache";
            case CACHE_AHEAD -> "#MarkCacheAhead";
        };
    }

    /** A row's number ink: gold while a point waits or the player stands on it, faint ahead, else as drawn. */
    @Nullable
    static String numberInk(@Nonnull RoadEntry.Level row) {
        if (row.here() || row.marker() == RoadEntry.Marker.WAITING || row.marker() == RoadEntry.Marker.HERE) {
            return ZigTokens.MARK_LIT;
        }
        return row.faint() ? ZigTokens.INK_FAINT : null;
    }
}
