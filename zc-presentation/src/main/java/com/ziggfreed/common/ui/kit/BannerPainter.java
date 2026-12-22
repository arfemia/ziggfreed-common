package com.ziggfreed.common.ui.kit;

import java.util.List;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;

import com.ziggfreed.common.ui.ZigRichButton;
import com.ziggfreed.common.ui.icon.ItemQualityLook;
import com.ziggfreed.common.util.Internal;

/**
 * Paints a {@link Banner} into the kit's {@code @ZigBannerPlate} ({@code Common/ZigKit.ui}, {@value #WIDTH} x
 * {@value #HEIGHT}): the hero plate's layers at a banner's size ({@link PlatePainter#paintLayers}, its pictures kept on
 * the plate by the one clamp, {@link PlatePainter#placePicture}, and its glow by {@link PlatePainter#fitGlow}), the way
 * back, the page's picture on the game's item slot art, its name under the gold mask with a pill beside it, the line
 * under it, the game's bar and up to {@link #MAX_FIGURES} figures. A full paint ({@link #paint}) draws everything and
 * binds the way back; a partial update ({@link #repaint}) repaints the words, the bar and the figures of a live banner
 * in place and binds nothing, since a second binding on a live element fires twice. Every leaf is painted both ways.
 */
@Internal
public final class BannerPainter {

    /** The plate's size. */
    public static final int WIDTH = 1250;
    public static final int HEIGHT = 112;

    /** The most figures a banner shows at its end. */
    public static final int MAX_FIGURES = 3;

    /** One figure's width and height ({@code @ZigStat}), and the figures' top on the plate ({@code #BannerFigures}). */
    static final int FIGURE_WIDTH = 150;
    static final int FIGURE_HEIGHT = 60;
    static final int FIGURES_TOP = 26;

    private BannerPainter() {
    }

    /**
     * Paint {@code banner} into the banner at {@code selector} (the {@code @ZigBannerPlate} instance's id), in a full
     * build: its layers, its pictures (the host cleared first, so a repaint never doubles them), and the way back bound
     * to {@code back} (null binds nothing).
     */
    public static void paint(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String selector,
            @Nonnull Banner banner, @Nullable EventData back) {
        paint(cmd, events, selector, banner, back, ItemQualityLook::ofQuality);
    }

    /** {@link #paint} over an injected quality reading (a quality id to its look; null for one the server lacks). */
    static void paint(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String selector,
            @Nonnull Banner banner, @Nullable EventData back, @Nonnull Function<String, ItemQualityLook> qualities) {
        layers(cmd, selector, banner.plate());
        String button = selector + " #BannerBack";
        Message backLabel = banner.back();
        cmd.set(button + ".Visible", backLabel != null);
        if (backLabel != null) {
            ZigRichButton.text(cmd, button, backLabel);
            if (back != null) {
                events.addEventBinding(CustomUIEventBindingType.Activating, button, back);
            }
        }
        String art = TreeBoardPainter.frameArt(banner.frame(), qualities);
        cmd.set(selector + " #BannerFrame.Visible", art != null);
        if (art != null) {
            cmd.set(selector + " #BannerFrame.AssetPath", art);
        }
        KitPaint.picture(cmd, selector + " #BannerPic", banner.picture());
        repaint(cmd, selector, banner);
    }

    /**
     * Repaint a live banner's words, badge, bar and figures in place (a partial update after a press): its layers, its
     * picture and its way back stay as the full paint drew them.
     */
    public static void repaint(@Nonnull UICommandBuilder cmd, @Nonnull String selector, @Nonnull Banner banner) {
        KitPaint.text(cmd, selector + " #BannerName", banner.name());
        String badge = selector + " #BannerBadge";
        Pill pill = banner.badge();
        cmd.set(badge + ".Visible", pill != null);
        if (pill != null) {
            PillPainter.paint(cmd, badge, pill);
        }
        KitPaint.optional(cmd, selector + " #BannerLine", banner.line());
        String bar = selector + " #BannerBar";
        Progress progress = banner.progress();
        cmd.set(bar + ".Visible", progress != null);
        if (progress != null) {
            cmd.set(bar + " #Bar.Value", progress.fraction());
        }
        List<Stat> figures = banner.figures();
        for (int i = 0; i < MAX_FIGURES; i++) {
            String figure = selector + " #BannerFigure" + i;
            boolean shown = i < figures.size();
            cmd.set(figure + ".Visible", shown);
            if (shown) {
                StatPainter.paint(cmd, figure, figures.get(i));
            }
        }
        // As wide as the figures shown, so the name and its bar take the rest of the row (a whole Anchor).
        cmd.setObject(selector + " #BannerFigures.Anchor", figuresAnchor(Math.min(MAX_FIGURES, figures.size())));
    }

    /** The figures' room for {@code shown} figures: one stat's width each, at the template's top and height. */
    @Nonnull
    static Anchor figuresAnchor(int shown) {
        Anchor anchor = new Anchor();
        anchor.setTop(Value.of(FIGURES_TOP));
        anchor.setHeight(Value.of(FIGURE_HEIGHT));
        anchor.setWidth(Value.of(Math.max(0, shown) * FIGURE_WIDTH));
        return anchor;
    }

    /**
     * The plate's layers, bottom up, through the kit's one layer painter: a plate with no layers is the plain plate
     * (its own fill, no art, no sky, no glow, no pictures), so a repaint of a banner whose composition went away clears it.
     */
    private static void layers(@Nonnull UICommandBuilder cmd, @Nonnull String selector,
            @Nullable Plate.Layers plate) {
        PlatePainter.Ids ids = new PlatePainter.Ids(selector, selector + " #BannerArt", selector + " #BannerSky",
                selector + " #BannerGlow", selector + " #BannerItems");
        cmd.clear(ids.pictures());
        PlatePainter.paintLayers(cmd, ids, plate != null ? plate : PLAIN);
    }

    /** The plain plate: no art, its authored fill, no sky, no glow, no pictures. */
    private static final Plate.Layers PLAIN = new Plate.Layers() {
        @Nullable
        @Override
        public String artTexture() {
            return null;
        }

        @Nullable
        @Override
        public String fillHex() {
            return ZigTokens.SURFACE_ROW;
        }

        @Nullable
        @Override
        public String skyHex() {
            return null;
        }

        @Nullable
        @Override
        public Plate.Light glow() {
            return null;
        }

        @Nonnull
        @Override
        public List<? extends Plate.Picture> pictures() {
            return List.of();
        }
    };
}
