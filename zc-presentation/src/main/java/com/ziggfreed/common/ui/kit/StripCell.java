package com.ziggfreed.common.ui.kit;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;

/**
 * One cell of a decade strip ({@link StripPainter}): what one level gave, or what a rung of a ladder pays. Its
 * {@link Kind} sets the mark; {@code accent} is the colour of a spent point's dot (the branch it went to; null reads
 * the lit gold); {@code tooltip} only for a strip outside any button (a cell inside a tile or a folded decade carries
 * none, since a tooltip host takes its button's click); {@code number} and {@code caption} only for a ladder's rung (its
 * level, and what it pays), and {@code next} marks the next rung to reach, its caption in copper.
 */
public record StripCell(@Nonnull Kind kind, @Nullable String accent, @Nullable Message tooltip,
        @Nullable Message number, @Nullable Message caption, boolean next) {

    /** What a cell shows. */
    public enum Kind {
        /** A point spent: a dot in the colour of the branch it went to. */
        SPENT,
        /** A point waiting: the gold wash, a gold dot, a gold edge. */
        WAITING,
        /** The level the player stands on, its point spent: a white edge round the dot. */
        HERE,
        /** The level the player stands on, its point waiting: the gold wash, a gold dot, a white edge. */
        HERE_WAITING,
        /** A level still ahead: a small unlit dot. */
        AHEAD,
        /** A level that will open a row (or a rung still ahead): the game's diamond, unlit. */
        ROW_OPENS,
        /** A level that opened a row (or a rung reached): the game's diamond in gold. */
        OPENED,
        /** A cache waiting to be collected: the game's chest on the gold wash, a gold edge. */
        CACHE_WAITS,
        /** A cache collected: the game's chest. */
        COLLECTED,
        /** A cache still ahead: the game's dark chest. */
        CACHE_AHEAD,
        /** A level the player cannot reach yet (a switched-off track): the lock, faint. */
        LOCKED
    }

    public StripCell {
        kind = kind == null ? Kind.AHEAD : kind;
    }

    /** A cell of {@code kind} with nothing else. */
    @Nonnull
    public static StripCell of(@Nonnull Kind kind) {
        return new StripCell(kind, null, null, null, null, false);
    }

    /** A spent point in {@code accent}, the colour of the branch it went to. */
    @Nonnull
    public static StripCell spent(@Nullable String accent) {
        return new StripCell(Kind.SPENT, accent, null, null, null, false);
    }

    /** A ladder's rung: its mark, its level and what it pays, and whether it is the next to reach. */
    @Nonnull
    public static StripCell rung(@Nonnull Kind kind, @Nonnull Message number, @Nullable Message caption,
            boolean next) {
        return new StripCell(kind, null, null, number, caption, next);
    }

    /** This cell with {@code words} as its tooltip (only outside a button). */
    @Nonnull
    public StripCell withTooltip(@Nullable Message words) {
        return new StripCell(kind, accent, words, number, caption, next);
    }

    /** A rung counted as reached: its line lit up to it. */
    public boolean reached() {
        return kind == Kind.OPENED || kind == Kind.COLLECTED || kind == Kind.SPENT || kind == Kind.HERE;
    }
}
