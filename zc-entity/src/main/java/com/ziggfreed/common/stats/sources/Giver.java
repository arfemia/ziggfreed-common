package com.ziggfreed.common.stats.sources;

import java.util.Objects;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.icon.IconSpec;

/**
 * Who gives a stat, as a player reads it: what {@link StatGivers#of} answers for a {@link StatContribution}'s key.
 * Made with {@link #of} and the methods that answer a copy with one thing more, never the constructor: its components
 * may grow. Build one per row painted; it holds messages, which a page may colour.
 *
 * @param kind    what sort of thing it is
 * @param name    what it is called ("Iron Chestplate", "Second Wind")
 * @param picture its picture, or null for none (a page draws its own stand-in)
 * @param what    what it is, under its name ("Talent, Swords"): the kind's own words unless it says more; null when
 *                there is nothing to say past the name
 * @param opens   the screen that shows it, or null when it opens nothing
 */
public record Giver(@Nonnull GiverKind kind, @Nonnull Message name, @Nullable IconSpec picture,
        @Nullable Message what, @Nullable Opens opens) {

    /**
     * A screen as the plain words a file would write, since the routes themselves sit in a module above this one:
     * {@code { "Type": type, field: target }}, which that module's {@code Destination} codec reads into a link.
     *
     * @param type   the destination's {@code Type} id ({@code Track_Tree})
     * @param field  the field naming its target ({@code Track}), or null for a screen that takes none
     * @param target what the field holds, or null with no field
     */
    public record Opens(@Nonnull String type, @Nullable String field, @Nullable String target) {

        public Opens {
            Objects.requireNonNull(type, "type");
        }
    }

    public Giver {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(name, "name");
    }

    /** One called {@code name}, said to be its {@code kind}; {@link GiverKind#OTHER} says nothing of itself. */
    @Nonnull
    public static Giver of(@Nonnull GiverKind kind, @Nonnull Message name) {
        return new Giver(kind, name, null, kind.equals(GiverKind.OTHER) ? null : kind.words(), null);
    }

    /** One known only by its {@code kind}, whose words are its name, so nothing is said again under it. */
    @Nonnull
    public static Giver unnamed(@Nonnull GiverKind kind) {
        return new Giver(kind, kind.words(), null, null, null);
    }

    /** The same drawn as {@code icon} (null or an empty one for none). */
    @Nonnull
    public Giver pictured(@Nullable IconSpec icon) {
        return new Giver(kind, name, icon == null || icon.isEmpty() ? null : icon, what, opens);
    }

    /** The same said to be {@code words}. */
    @Nonnull
    public Giver being(@Nullable Message words) {
        return new Giver(kind, name, picture, words, opens);
    }

    /** The same opening the screen {@code type}, its {@code field} naming {@code target} (both null for none). */
    @Nonnull
    public Giver opening(@Nonnull String type, @Nullable String field, @Nullable String target) {
        return new Giver(kind, name, picture, what, new Opens(type, field, target));
    }
}
