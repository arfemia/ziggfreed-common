package com.ziggfreed.common.stats.page;

import java.util.Objects;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.route.Destination;

/**
 * One thing that gives what the Your Stats page is reading. Made with {@link #of} and the methods that answer a copy
 * with one thing more: its components may grow.
 *
 * @param name    what it is called
 * @param figure  what it gives, at the row's end ("+5%"), or null
 * @param picture its picture; the page draws a stand-in for none
 * @param sub     what it is and when it counts, under the name, or null
 * @param opens   the screen a tap on it opens, or null
 * @param shows   the id of another {@link StatPageEntry} a tap on it reads instead, or null
 */
public record StatPageRow(@Nonnull Message name, @Nullable Message figure, @Nonnull Picture picture,
        @Nullable Message sub, @Nullable Destination opens, @Nullable String shows) {

    public StatPageRow {
        Objects.requireNonNull(name, "name");
        picture = picture == null ? Picture.NONE : picture;
    }

    /** One called {@code name}, giving {@code figure}. */
    @Nonnull
    public static StatPageRow of(@Nonnull Message name, @Nullable Message figure) {
        return new StatPageRow(name, figure, Picture.NONE, null, null, null);
    }

    /** The same drawn as {@code picture}. */
    @Nonnull
    public StatPageRow pictured(@Nonnull Picture picture) {
        return new StatPageRow(name, figure, picture, sub, opens, shows);
    }

    /** The same with {@code sub} under its name (null for none). */
    @Nonnull
    public StatPageRow saying(@Nullable Message sub) {
        return new StatPageRow(name, figure, picture, sub, opens, shows);
    }

    /** The same opening {@code screen} on a tap (null for none). */
    @Nonnull
    public StatPageRow opening(@Nullable Destination screen) {
        return new StatPageRow(name, figure, picture, sub, screen, shows);
    }

    /** The same reading the entry {@code id} on a tap (null for none). */
    @Nonnull
    public StatPageRow showing(@Nullable String id) {
        return new StatPageRow(name, figure, picture, sub, opens, id);
    }

    /** Does a tap on it do anything? */
    boolean answers() {
        return opens != null || shows != null;
    }
}
