package com.ziggfreed.common.stats.page;

import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.loot.stamp.StatGroups;
import com.ziggfreed.common.ui.kit.Picture;

/**
 * One tile of the Your Stats page: a stat of the player's, or anything else a {@link StatPageSource} reads the same way.
 * Made with {@link #of} and the methods that answer a copy with one thing more: its components may grow.
 *
 * @param id      what the page picks it by; a stat's is its id, another source's starts with a word of its own
 * @param group   the group it is under, a word {@link StatGroups#title} titles, kept in lower case
 * @param line    its name and its number in one text ("Critical Chance: 12%")
 * @param picture its picture; the page draws a stand-in for none
 * @param state   where it stands
 * @param detail  what is read beside the grid, asked only for the one picked; one that throws or
 *                answers null costs its own answer alone
 */
public record StatPageEntry(@Nonnull String id, @Nonnull String group, @Nonnull Message line, @Nonnull Picture picture,
        @Nonnull State state, @Nonnull Supplier<StatPageDetail> detail) {

    /** Where an entry stands, said on its tile. */
    public enum State {
        /** Its number is what it is. */
        PLAIN,
        /** More of it adds nothing. */
        CAPPED,
        /** Things give it, and none of them counts now. */
        IDLE
    }

    public StatPageEntry {
        Objects.requireNonNull(id, "id");
        group = Objects.requireNonNull(group, "group").trim().toLowerCase(Locale.ROOT);
        Objects.requireNonNull(line, "line");
        Objects.requireNonNull(detail, "detail");
        picture = picture == null ? Picture.NONE : picture;
        state = state == null ? State.PLAIN : state;
    }

    /** The entry {@code id} in {@code group}, read as {@code detail} once it is picked. */
    @Nonnull
    public static StatPageEntry of(@Nonnull String id, @Nonnull String group, @Nonnull Message line,
            @Nonnull Supplier<StatPageDetail> detail) {
        return new StatPageEntry(id, group, line, Picture.NONE, State.PLAIN, detail);
    }

    /** The same drawn as {@code picture}. */
    @Nonnull
    public StatPageEntry pictured(@Nonnull Picture picture) {
        return new StatPageEntry(id, group, line, picture, state, detail);
    }

    /** The same standing at {@code state}. */
    @Nonnull
    public StatPageEntry standing(@Nonnull State state) {
        return new StatPageEntry(id, group, line, picture, state, detail);
    }

    boolean is(@Nullable String other) {
        return id.equalsIgnoreCase(other);
    }
}
