package com.ziggfreed.common.ui.kit;

import java.util.Objects;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;

/**
 * A category tile: its id (the binding carries it), name, an optional count ("12 / 40"), picture, bar, the check
 * when complete, an optional pill ("On now"), an optional data accent strip ({@code #rrggbb}, clamped at paint
 * time), and {@code unseen} for the "new" mark. A tile that stands for a thing a player may not have yet can lay the
 * scrim over its picture ({@code dimmed}), wear its count line in a tone's ink ({@code countTone}, null for the
 * caption ink) and carry a hover tooltip ({@code tooltip}, null for none); the nine-part form leaves all three off.
 */
public record CollectionTile(@Nonnull String id, @Nonnull Message name, @Nullable Message count,
        @Nonnull Picture picture, @Nullable Progress progress, boolean complete, @Nullable Pill badge,
        @Nullable String accentHex, boolean unseen, boolean dimmed, @Nullable Tone countTone,
        @Nullable Message tooltip) {

    public CollectionTile {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        picture = picture == null ? Picture.NONE : picture;
    }

    /** A plain tile: no dimmed picture, no count tone, no tooltip. */
    public CollectionTile(@Nonnull String id, @Nonnull Message name, @Nullable Message count,
            @Nonnull Picture picture, @Nullable Progress progress, boolean complete, @Nullable Pill badge,
            @Nullable String accentHex, boolean unseen) {
        this(id, name, count, picture, progress, complete, badge, accentHex, unseen, false, null, null);
    }

    /** This tile with its picture dimmed (or not): a thing the player does not have yet. */
    @Nonnull
    public CollectionTile withDimmed(boolean dimmed) {
        return new CollectionTile(id, name, count, picture, progress, complete, badge, accentHex, unseen, dimmed,
                countTone, tooltip);
    }

    /** This tile with its count line in {@code tone}'s ink. */
    @Nonnull
    public CollectionTile withCountTone(@Nullable Tone tone) {
        return new CollectionTile(id, name, count, picture, progress, complete, badge, accentHex, unseen, dimmed,
                tone, tooltip);
    }

    /** This tile with a hover tooltip (its words fill their params in the viewer's locale). */
    @Nonnull
    public CollectionTile withTooltip(@Nullable Message tooltip) {
        return new CollectionTile(id, name, count, picture, progress, complete, badge, accentHex, unseen, dimmed,
                countTone, tooltip);
    }
}
