package com.ziggfreed.common.ui.kit;

import java.util.List;
import java.util.Objects;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;

/**
 * One track as a tile on a menu of tracks ({@code Pages/ZigTrackTile.ui}, {@link TilePainter#trackTiles}, or the same
 * record at a glance, {@code Pages/ZigTrackTileCompact.ui}, {@link TilePainter#trackTilesCompact}): its id (what
 * a click carries), its picture, its name, its line under the name (the XP toward the next level), its level in gold,
 * how far it is to the next level (null hides the bar), the strip of its current ten levels ({@link StripCell}s, no
 * tooltips: the tile is one button), the span the strip covers ("51 to 60"), its one state line and that line's tone
 * (what waits, else what is next), a pill beside its level (a prestige rank; null for none), whether the track is
 * switched off for the player ({@code locked}: the lock and a veil), and the pill a compact tile shows in place of
 * {@code badge}, its column being too narrow for the words ({@code compactBadge}: the rank's numeral alone; null shows
 * {@code badge}).
 */
public record TrackTile(@Nonnull String id, @Nonnull Picture picture, @Nonnull Message name, @Nullable Message sub,
        @Nonnull Message level, @Nullable Progress progress, @Nonnull List<StripCell> strip, @Nullable Message span,
        @Nullable Message state, @Nonnull Tone stateTone, @Nullable Pill badge, boolean locked,
        @Nullable Pill compactBadge) {

    /** The most cells a tile's strip shows: a decade. */
    public static final int STRIP_CELLS = 10;

    public TrackTile {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(level, "level");
        picture = picture == null ? Picture.NONE : picture;
        strip = strip == null ? List.of() : List.copyOf(strip.subList(0, Math.min(STRIP_CELLS, strip.size())));
        stateTone = stateTone == null ? Tone.NEUTRAL : stateTone;
    }

    /** A tile whose compact form shows the same pill as the full one. */
    public TrackTile(@Nonnull String id, @Nonnull Picture picture, @Nonnull Message name, @Nullable Message sub,
            @Nonnull Message level, @Nullable Progress progress, @Nonnull List<StripCell> strip,
            @Nullable Message span, @Nullable Message state, @Nonnull Tone stateTone, @Nullable Pill badge,
            boolean locked) {
        this(id, picture, name, sub, level, progress, strip, span, state, stateTone, badge, locked, null);
    }

    /** The pill a compact tile shows: {@code compactBadge}, else {@code badge}; null for none. */
    @Nullable
    public Pill compactPill() {
        return compactBadge != null ? compactBadge : badge;
    }
}
