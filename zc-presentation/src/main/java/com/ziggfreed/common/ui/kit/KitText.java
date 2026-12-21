package com.ziggfreed.common.ui.kit;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.Message;

import com.ziggfreed.common.i18n.Msg;

/**
 * Every line the kit says itself, from the library's {@code ziggfreedcommon.ui.lang} under {@code kit.}: the
 * "Show N more" row, the no-match empty state and its button, and the progress block's count and percent. Numbers
 * bind as typed params, so the viewer's own client groups them.
 */
public final class KitText {

    public static final String PREFIX = "ziggfreedcommon.ui.kit.";

    private KitText() {
    }

    /** The full registered key of {@code key}. */
    @Nonnull
    public static String key(@Nonnull String key) {
        return PREFIX + key;
    }

    /** "Show {0} more". */
    @Nonnull
    public static Message showMore(long more) {
        return Msg.key(PREFIX + "show_more", more);
    }

    /** "Nothing matches": the empty state's title when filters hide every row. */
    @Nonnull
    public static Message nothingMatches() {
        return Msg.key(PREFIX + "nothing_matches");
    }

    /** The no-match empty state's line. */
    @Nonnull
    public static Message nothingMatchesLine() {
        return Msg.key(PREFIX + "nothing_matches_line");
    }

    /** "Clear filters": the no-match empty state's button. */
    @Nonnull
    public static Message clearFilters() {
        return Msg.key(PREFIX + "clear_filters");
    }

    /** "{0} / {1}": a count toward a total. */
    @Nonnull
    public static Message count(long current, long total) {
        return Msg.key(PREFIX + "count", current, total);
    }

    /** "{0}%". */
    @Nonnull
    public static Message percent(long percent) {
        return Msg.key(PREFIX + "percent", percent);
    }

    /** "{0}/{1}": a tree node's ranks taken of its ranks. */
    @Nonnull
    public static Message nodeCount(long taken, long ranks) {
        return Msg.key(PREFIX + "node.count", taken, ranks);
    }

    /** "Basics": the name of a tree board's row of picks in no branch, when the reader gives none. */
    @Nonnull
    public static Message basics() {
        return Msg.key(PREFIX + "tree.basics");
    }

    /** "Rank {0} of {1}": a medallion's rank line. */
    @Nonnull
    public static Message rank(long taken, long ranks) {
        return Msg.key(PREFIX + "medallion.rank", taken, ranks);
    }

    /** "Rank {0}": a medallion's rank line for a talent taken as often as a player likes. */
    @Nonnull
    public static Message rankOpen(long taken) {
        return Msg.key(PREFIX + "medallion.rank.open", taken);
    }

    /**
     * {@code amount} (a signed amount bound as a message of its own: "+8%") as a figure in a line of words: the strong
     * ink, bold, so it reads apart from its name. The one rule for a number inside a line, asked by every line that
     * says what a talent gives. A plain typed number ({@code {0, number}}) stays typed, never wrapped to be painted: it
     * has no ink of its own, and its line's plural counts by it.
     */
    @Nonnull
    public static Message figure(@Nonnull Message amount) {
        return Msg.bold(Msg.color(amount, ZigTokens.INK_STRONG));
    }

    /** "Top rank": a medallion's rank line once it is taken as often as it may be. */
    @Nonnull
    public static Message topRank() {
        return Msg.key(PREFIX + "medallion.top");
    }

    /** "You are here": the tag over the road's row the player stands on. */
    @Nonnull
    public static Message here() {
        return Msg.key(PREFIX + "road.here");
    }

    /** "Coming up": the head over the road's levels still ahead. */
    @Nonnull
    public static Message comingUp() {
        return Msg.key(PREFIX + "road.coming");
    }

    /** "Levels {0} to {1}": a folded decade of the road. */
    @Nonnull
    public static Message decade(long from, long to) {
        return Msg.key(PREFIX + "road.decade", from, to);
    }

    /** "{0} to {1}": the span a strip of levels covers, beside it. */
    @Nonnull
    public static Message span(long from, long to) {
        return Msg.key(PREFIX + "strip.span", from, to);
    }
}
