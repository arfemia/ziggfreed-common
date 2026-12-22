package com.ziggfreed.common.ui.kit;

import java.util.Objects;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.util.Internal;

/**
 * One thing to pick whose whole line is its name (a stat with its number), beside a page that reads the picked one
 * ({@link PickTilePainter}).
 *
 * @param id        what the page's binding carries
 * @param name      the line, wrapping onto up to four
 * @param picture   its picture
 * @param state     one short line under it ("At its cap"), or null
 * @param stateTone the colour of that line
 * @param dimmed    whether it does not apply now, drawn a step back
 * @param selected  whether it is the one being read
 */
@Internal
public record PickTile(@Nonnull String id, @Nonnull Message name, @Nonnull Picture picture, @Nullable Message state,
        @Nonnull Tone stateTone, boolean dimmed, boolean selected) {

    public PickTile {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        picture = picture == null ? Picture.NONE : picture;
        stateTone = stateTone == null ? Tone.NEUTRAL : stateTone;
    }
}
