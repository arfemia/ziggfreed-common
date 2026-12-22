package com.ziggfreed.common.ui.kit;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;

import com.ziggfreed.common.ui.UiRetint;
import com.ziggfreed.common.util.Internal;

/**
 * Paints {@code @ZigAccentBar} ({@code Common/ZigKit.ui}): a bar in a colour of its own, such as a tree branch's on a
 * track's page, where the game's own bar ({@code @ZigProgressBar}) cannot take a tint. Its lit part ({@code #Fill}) is
 * set as one whole Anchor (the only way a layout input changes from Java), from the bar's left edge to its share of the
 * bar's width, and coloured through its Background; painted both ways, so a partial update repaints a live bar whole.
 * The page says how wide the bar is drawn, since a document cannot hand its width to Java.
 */
@Internal
public final class AccentBarPainter {

    private AccentBarPainter() {
    }

    /**
     * Paint {@code progress} into the bar at {@code bar} (an {@code @ZigAccentBar} instance, inline or inside an appended
     * template), drawn {@code width} wide, its lit part in {@code accentHex} (a {@code #rrggbb}; null reads the lit gold).
     * No progress, or none made, shows the unlit line alone.
     */
    public static void paint(@Nonnull UICommandBuilder cmd, @Nonnull String bar, @Nullable Progress progress,
            @Nullable String accentHex, int width) {
        int lit = fillWidth(width, progress);
        String fill = bar + " #Fill";
        cmd.set(fill + ".Visible", lit > 0);
        if (lit <= 0) {
            return;
        }
        Anchor anchor = new Anchor();
        anchor.setLeft(Value.of(0));
        anchor.setTop(Value.of(0));
        anchor.setBottom(Value.of(0));
        anchor.setWidth(Value.of(lit));
        cmd.setObject(fill + ".Anchor", anchor);
        UiRetint.fill(cmd, fill, accentHex != null && UiRetint.isSixDigitHex(accentHex) ? accentHex
                : ZigTokens.MARK_LIT);
    }

    /**
     * The lit part's width on a bar {@code width} wide (pure): its share of the bar, rounded, never past the bar; 0 for no
     * progress, none made, or a bar with no width.
     */
    public static int fillWidth(int width, @Nullable Progress progress) {
        if (progress == null || width <= 0 || progress.total() <= 0 || progress.current() <= 0) {
            return 0;
        }
        double share = Math.min(1.0, (double) progress.current() / (double) progress.total());
        return (int) Math.max(1, Math.min(width, Math.round(share * width)));
    }
}
