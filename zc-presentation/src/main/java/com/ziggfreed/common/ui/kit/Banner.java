package com.ziggfreed.common.ui.kit;

import java.util.List;
import java.util.Objects;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.util.Internal;

/**
 * A page's banner, as {@link BannerPainter} draws it ({@code @ZigBannerPlate}, 1250 x 112): the way back's words (null
 * shows no way back), the page's picture on the game's item slot art of {@code frame} (an item quality id; null reads
 * {@link BoardNode#DEFAULT_FRAME}), its name under the gold mask, a pill beside it ({@code badge}, a prestige rank; null
 * for none), the line under the name ({@code line}, a level and what the next one costs; null hides it), the game's bar
 * ({@code progress}, null hides it), up to {@link BannerPainter#MAX_FIGURES} figures at its end, and the plate's
 * layers ({@code plate}: a composition read onto the plate, its pictures kept on it; null draws the plain plate). A
 * reader builds it (a track's page from its track); the kit names nothing it shows.
 */
@Internal
public record Banner(@Nullable Message back, @Nonnull Picture picture, @Nullable String frame, @Nonnull Message name,
        @Nullable Pill badge, @Nullable Message line, @Nullable Progress progress, @Nonnull List<Stat> figures,
        @Nullable Plate.Layers plate) {

    public Banner {
        picture = picture == null ? Picture.NONE : picture;
        frame = frame == null || frame.isBlank() ? BoardNode.DEFAULT_FRAME : frame.trim();
        Objects.requireNonNull(name, "name");
        figures = figures == null ? List.of() : List.copyOf(figures);
    }
}
