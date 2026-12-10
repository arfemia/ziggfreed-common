package com.ziggfreed.common.objectives.title.page;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.objectives.look.LookConfig;
import com.ziggfreed.common.objectives.title.MarkConfig;
import com.ziggfreed.common.objectives.title.TitleConfig;
import com.ziggfreed.common.util.SafeLog;

/**
 * What the title picker shows, worked out with nothing but the player's titles, the fold and a source lookup in
 * hand: the earned titles on offer as tiles in picker order, at most one of them shown; every other title on offer
 * the player may see as a line, with the achievement or quest that gives it and the player's progress when one they
 * can see does (a {@code Hidden} title stays off until earned, R166); the count "n of N" ({@link TitleConfig.Tally}); and
 * which empty state reads, if any. A plan, because a page cannot be stood up in a unit JVM.
 */
final class TitlePickerRows {

    /** One earned title: its tile, shown or not. */
    record Tile(@Nonnull String titleId, boolean shown) {

        Tile {
            Objects.requireNonNull(titleId, "titleId");
        }
    }

    /**
     * One title still to earn, with the achievement or quest that gives it; no source when none the player can see
     * does.
     */
    record Line(@Nonnull String titleId, @Nullable TitleSources.Source source) {

        Line {
            Objects.requireNonNull(titleId, "titleId");
        }
    }

    /** The whole picker, with the tally its lists come from. */
    record Plan(@Nonnull List<Tile> earned, @Nonnull List<Line> notEarned, @Nonnull TitleConfig.Tally tally) {

        Plan {
            earned = List.copyOf(earned);
            notEarned = List.copyOf(notEarned);
            Objects.requireNonNull(tally, "tally");
        }

        /** Nothing earned, something to earn: "No titles yet" over the lines. */
        boolean noneYet() {
            return earned.isEmpty() && !notEarned.isEmpty();
        }

        /** The server offers no title at all: the empty state alone. */
        boolean noneOnServer() {
            return earned.isEmpty() && notEarned.isEmpty() && tally.secret() == 0;
        }

        /** Nothing earned and every title on offer a secret: the empty state says some stay secret until earned. */
        boolean secretsOnly() {
            return earned.isEmpty() && notEarned.isEmpty() && tally.secret() > 0;
        }
    }

    /**
     * A part of the picker above the titles (the marks, the looks): what the player holds that is on offer, as tiles
     * in picker order (at most one shown or worn), and the tally they come from; nothing to show when the server
     * offers none and they hold none on offer.
     */
    record HeldRows(@Nonnull List<Tile> held, @Nonnull TitleConfig.Tally tally) {

        HeldRows {
            held = List.copyOf(held);
            Objects.requireNonNull(tally, "tally");
        }

        /** Does the part show at all: one held, or one on offer to get (a secret one included)? */
        boolean shows() {
            return tally.total() > 0 || tally.secret() > 0;
        }
    }

    private TitlePickerRows() {
    }

    /** The marks part for a player holding {@code held} and showing {@code shown}, against {@code marks}. */
    @Nonnull
    static HeldRows marks(@Nonnull Collection<String> held, @Nullable String shown, @Nonnull MarkConfig marks) {
        TitleConfig.Tally tally = marks.tally(held);
        return new HeldRows(tiles(tally, shown), tally);
    }

    /** The looks part for a player owning {@code owned} and wearing {@code worn}, against {@code looks}. */
    @Nonnull
    static HeldRows looks(@Nonnull Collection<String> owned, @Nullable String worn, @Nonnull LookConfig looks) {
        TitleConfig.Tally tally = looks.tally(owned);
        return new HeldRows(tiles(tally, worn), tally);
    }

    /** The tally's earned (held, owned) ones as tiles in its order, only {@code on} (the one shown or worn) on. */
    @Nonnull
    private static List<Tile> tiles(@Nonnull TitleConfig.Tally tally, @Nullable String on) {
        String shown = key(on);
        List<Tile> tiles = new ArrayList<>(tally.earned().size());
        for (String id : tally.earned()) {
            tiles.add(new Tile(id, id.equals(shown)));
        }
        return tiles;
    }

    /**
     * The picker for a player holding {@code unlocked} and showing {@code active}: every title {@code titles} offers,
     * in picker order, the earned ones as tiles and the rest they may see as lines, each line's source from
     * {@code sources} (a lookup that throws, or answers null, leaves that line without one).
     */
    @Nonnull
    static Plan plan(@Nonnull Collection<String> unlocked, @Nullable String active, @Nonnull TitleConfig titles,
            @Nonnull Function<String, TitleSources.Source> sources) {
        TitleConfig.Tally tally = titles.tally(unlocked);
        List<Tile> earned = tiles(tally, active);
        List<Line> notEarned = new ArrayList<>(tally.toEarn().size());
        for (String id : tally.toEarn()) {
            notEarned.add(new Line(id, sourceOf(id, sources)));
        }
        return new Plan(earned, notEarned, tally);
    }

    /** The single-choice rule: {@code tiles} with only {@code shownId} shown, or none when it names no tile. */
    @Nonnull
    static List<Tile> showing(@Nonnull List<Tile> tiles, @Nullable String shownId) {
        String shown = key(shownId);
        List<Tile> out = new ArrayList<>(tiles.size());
        for (Tile tile : tiles) {
            out.add(new Tile(tile.titleId(), tile.titleId().equals(shown)));
        }
        return out;
    }

    @Nullable
    private static TitleSources.Source sourceOf(@Nonnull String titleId,
            @Nonnull Function<String, TitleSources.Source> sources) {
        try {
            return sources.apply(titleId);
        } catch (Throwable t) {
            SafeLog.warn("[title] what gives the title '" + titleId + "' could not be read: " + t.getMessage());
            return null;
        }
    }

    @Nullable
    private static String key(@Nullable String titleId) {
        return titleId == null || titleId.isBlank() ? null : titleId.trim().toLowerCase(Locale.ROOT);
    }
}
