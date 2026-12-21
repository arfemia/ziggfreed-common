package com.ziggfreed.common.ui.kit;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;

import com.ziggfreed.common.ui.ZigRichButton;

/**
 * A segmented choice ({@code @ZigSegment}, {@code Pages/ZigSegment.ui} or the narrow {@code Pages/ZigSegmentNarrow.ui},
 * or the two-line {@code @ZigSegmentTwoLine}, {@code Pages/ZigSegmentTwoLine.ui}): its label on
 * {@code #Label.TextSpans}, on and off as the
 * {@code ZigSegmentOnStyle} / {@code ZigSegmentStyle} swap, an optional check and dot.
 */
public final class SegmentPainter {

    /** One appended segment. */
    public static final String TEMPLATE = "Pages/ZigSegment.ui";

    /** One appended segment whose label may wrap onto a second line ({@code @ZigSegmentTwoLine}, the same ids). */
    public static final String TEMPLATE_TWO_LINE = "Pages/ZigSegmentTwoLine.ui";

    /** One appended segment at {@link #NARROW_WIDTH} ({@code @ZigSegment} with its {@code @Width}, the same ids). */
    public static final String TEMPLATE_NARROW = "Pages/ZigSegmentNarrow.ui";

    /**
     * A segment's width ({@link #TEMPLATE}), the narrow one's ({@link #TEMPLATE_NARROW}) and the gap after either, as
     * their templates spell them: a row of n segments takes n times the width and the gap.
     */
    public static final int WIDTH = 132;
    public static final int NARROW_WIDTH = 116;
    public static final int GAP = 6;

    private SegmentPainter() {
    }

    /**
     * Does a row {@code room} wide hold {@code count} segments at the usual width? A row that does not takes the narrow
     * ones ({@link #appendNarrow}).
     */
    public static boolean fits(int count, int room) {
        return count * (WIDTH + GAP) <= room;
    }

    /**
     * Paint a segment already in the document (an inline {@code @ZigSegment}, or one appended earlier), in a build
     * or a partial update.
     *
     * @param selector the segment's button (an inline instance's id, or {@code host[i] #Seg})
     */
    public static void set(@Nonnull UICommandBuilder cmd, @Nonnull String selector, @Nonnull Message label,
            boolean on, @Nullable PlayerRef viewer) {
        ZigRichButton.text(cmd, selector, label);
        ZigStyles.apply(cmd, selector + ".Style", on ? ZigStyles.Name.SEGMENT_ON : ZigStyles.Name.SEGMENT, viewer);
    }

    /**
     * Append one segment to {@code host}, paint it and bind it. The new segment's position is the number of
     * templates this same builder appended to {@code host} since it last cleared it, so a page clears the host (or
     * builds it fresh) in the same update before appending.
     *
     * @return the appended segment's button selector
     */
    @Nonnull
    public static String append(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String host,
            @Nonnull Message label, boolean on, boolean check, boolean dot, @Nullable EventData binding) {
        return append(cmd, events, host, TEMPLATE, label, on, check, dot, binding);
    }

    /**
     * {@link #append} with the two-line segment ({@link #TEMPLATE_TWO_LINE}), 44 tall, for a row whose choices can
     * carry a long name: the label wraps onto a second line rather than ending in an ellipsis.
     *
     * @return the appended segment's button selector
     */
    @Nonnull
    public static String appendTwoLine(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull String host, @Nonnull Message label, boolean on, boolean check, boolean dot,
            @Nullable EventData binding) {
        return append(cmd, events, host, TEMPLATE_TWO_LINE, label, on, check, dot, binding);
    }

    /**
     * {@link #append} with the narrow segment ({@link #TEMPLATE_NARROW}, {@link #NARROW_WIDTH} wide), for a row that
     * must hold more choices than {@link #fits} at the usual width; its label shrinks to the caption step as any
     * segment's does.
     *
     * @return the appended segment's button selector
     */
    @Nonnull
    public static String appendNarrow(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull String host, @Nonnull Message label, boolean on, boolean check, boolean dot,
            @Nullable EventData binding) {
        return append(cmd, events, host, TEMPLATE_NARROW, label, on, check, dot, binding);
    }

    /** One segment of a {@link #row}: its label, whether it is on, its dot, and its press (null leaves it unbound). */
    public record Segment(@Nonnull Message label, boolean on, boolean dot, @Nullable EventData press) {
    }

    /**
     * A row of choices whose length rides the page's data (a filter by category): {@code host} cleared, then each of
     * {@code segments} appended in order, painted and bound, all at the usual width when a row {@code room} wide holds
     * them ({@link #fits}), else all narrow ({@link #appendNarrow}), so the row never runs past its room unevenly. In a
     * build or a partial update alike, since it clears first.
     */
    public static void row(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String host,
            @Nonnull List<Segment> segments, int room) {
        cmd.clear(host);
        String template = fits(segments.size(), room) ? TEMPLATE : TEMPLATE_NARROW;
        for (Segment segment : segments) {
            append(cmd, events, host, template, segment.label(), segment.on(), false, segment.dot(), segment.press());
        }
    }

    @Nonnull
    private static String append(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String host,
            @Nonnull String template, @Nonnull Message label, boolean on, boolean check, boolean dot,
            @Nullable EventData binding) {
        int index = appendedSoFar(cmd, host);
        cmd.append(host, template);
        String seg = KitPaint.child(host, index) + " #Seg";
        ZigRichButton.text(cmd, seg, label);
        if (on) {
            ZigStyles.apply(cmd, seg + ".Style", ZigStyles.Name.SEGMENT_ON, null);
        }
        cmd.set(seg + " #Check.Visible", check);
        cmd.set(seg + " #Dot.Visible", dot);
        if (binding != null) {
            events.addEventBinding(CustomUIEventBindingType.Activating, seg, binding);
        }
        return seg;
    }

    /** How many templates this builder appended to {@code host} since it last cleared it. */
    static int appendedSoFar(@Nonnull UICommandBuilder cmd, @Nonnull String host) {
        int count = 0;
        for (CustomUICommand command : cmd.getCommands()) {
            if (!host.equals(command.selector)) {
                continue;
            }
            if (command.type == CustomUICommandType.Clear) {
                count = 0;
            } else if (command.type == CustomUICommandType.Append) {
                count++;
            }
        }
        return count;
    }
}
