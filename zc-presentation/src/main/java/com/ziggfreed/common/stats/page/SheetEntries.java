package com.ziggfreed.common.stats.page;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import javax.annotation.Nonnull;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.loot.stamp.StatGroups;
import com.ziggfreed.common.loot.stamp.StatPictures;
import com.ziggfreed.common.loot.stamp.StatWords;
import com.ziggfreed.common.stats.StatHolds;
import com.ziggfreed.common.stats.sources.StatContribution;
import com.ziggfreed.common.stats.sources.StatContribution.How;
import com.ziggfreed.common.stats.sources.StatContribution.State;
import com.ziggfreed.common.stats.sources.StatGivers;
import com.ziggfreed.common.stats.sources.StatLine;
import com.ziggfreed.common.stats.sources.StatSheet;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.util.WarnOnce;

/**
 * The library's own source: every stat something gives the player or could give now, off {@link StatSheet}, its givers
 * named by {@link StatGivers}. Nothing here knows a stat or a giver but the three pools the page always shows first
 * ({@link #VITALS}).
 */
final class SheetEntries implements StatPageSource {

    /** The game's own pools, always listed and always first, whatever gives them. */
    static final List<String> VITALS = List.of("Health", "Stamina", "Mana");

    /** Two numbers closer than this read the same. */
    private static final double SAME = 0.005;

    private static final WarnOnce FAILURES = new WarnOnce();

    @Nonnull
    @Override
    public List<StatPageEntry> entries(@Nonnull Ask ask) {
        StatSheet sheet = StatSheet.of(ask.player());
        StatLine picked = sheet.line(ask.picked());
        List<StatPageEntry> out = new ArrayList<>();
        for (StatLine line : sheet.lines()) {
            if (!line.given() && line != picked && !VITALS.contains(line.statId())) {
                continue;
            }
            // One with no words, or one its own file hides, is never a tile, whatever gives it or asks for it.
            if (!StatWords.isShown(line.statId())) {
                continue;
            }
            try {
                out.add(entry(line, ask.player()));
            } catch (Throwable t) {
                FAILURES.warn("line:" + line.statId(), "[stats] " + line.statId()
                        + " could not be listed on the Your Stats page", t);
            }
        }
        return out;
    }

    @Nonnull
    private static StatPageEntry entry(@Nonnull StatLine line, @Nonnull Ref<EntityStore> player) {
        String id = line.statId();
        StatPageEntry.State state = line.capped() ? StatPageEntry.State.CAPPED
                : idle(line) ? StatPageEntry.State.IDLE : StatPageEntry.State.PLAIN;
        return StatPageEntry.of(id, StatGroups.of(id), StatWords.line(id, Msg.num(line.counts())),
                () -> detail(line, player)).pictured(Picture.of(StatPictures.of(id))).standing(state);
    }

    private static boolean idle(@Nonnull StatLine line) {
        return line.given() && line.base() == 0.0 && line.sharedWith().isEmpty()
                && line.contributions().stream().noneMatch(one -> one.state() == State.COUNTING);
    }

    @Nonnull
    private static StatPageDetail detail(@Nonnull StatLine line, @Nonnull Ref<EntityStore> player) {
        String id = line.statId();
        boolean percent = StatWords.isPercent(id);
        StatPoints points = StatPoints.of(line.base(), line.contributions(), line.sharedWith());

        List<Message> notes = new ArrayList<>();
        Message counts = StatPageText.amount(line.counts(), percent);
        Message have = StatPageText.amount(points.have(), percent);
        if (line.capped() && line.counts() < points.have() - SAME) {
            notes.add(StatPageText.line("cap.both", counts, have));
        } else {
            if (Math.abs(line.counts() - points.have()) > SAME) {
                notes.add(switch (line.held()) {
                    case EACH_FOE -> StatPageText.line("held.each_foe", counts);
                    case FLOORED -> StatPageText.line("held.floor", counts, have);
                    // No row counts here, so what the player has is the game's own total, never the rows' sum.
                    case OFF_HERE -> StatPageText.line("held.off_here", counts,
                            StatPageText.amount(line.total(), percent));
                    case PLAIN -> StatPageText.line("held.plain", counts, have);
                });
            }
            if (line.capped()) {
                notes.add(StatPageText.line("cap.at", counts));
            }
        }

        List<Sized> on = new ArrayList<>();
        for (StatPoints.Row row : points.counting()) {
            on.add(new Sized(row.points(), row(line, row.from(), StatWords.figure(id, row.points()), player)));
        }
        for (StatHolds.Share share : line.sharedWith()) {
            on.add(new Sized(share.points(), beside(share)));
        }
        on.sort(Comparator.comparingDouble(Sized::points).reversed());
        List<StatPageRow> counting = new ArrayList<>();
        if (line.base() != 0.0) {
            counting.add(StatPageRow.of(StatPageText.line("base"), StatPageText.amount(line.base(), percent))
                    .pictured(Picture.of(StatPictures.of(id))));
        }
        on.forEach(one -> counting.add(one.row()));

        List<StatPageRow> waiting = new ArrayList<>();
        for (StatContribution one : points.waiting()) {
            Message figure = one.how() == How.MULTIPLIES ? GiverRows.times(one.amount())
                    : StatWords.figure(id, one.amount());
            waiting.add(row(line, one, figure, player));
        }

        List<StatPageDetail.Section> sections = new ArrayList<>();
        if (!counting.isEmpty()) {
            sections.add(new StatPageDetail.Section("counting", StatPageText.line("section.counting"), counting, false));
        }
        if (!waiting.isEmpty()) {
            sections.add(StatPageDetail.Section.notCounting(waiting));
        }
        return new StatPageDetail(notes, sections);
    }

    /** A counting row and what it is worth, to sort by. */
    private record Sized(double points, @Nonnull StatPageRow row) {
    }

    /** One giver's row ({@link GiverRows#row}): how it multiplies, when it counts and the limit it shares, under it. */
    @Nonnull
    private static StatPageRow row(@Nonnull StatLine line, @Nonnull StatContribution one, @Nonnull Message figure,
            @Nonnull Ref<EntityStore> player) {
        return GiverRows.row(line.statId(), one, figure, player, () -> {
            List<Message> under = new ArrayList<>();
            if (one.how() == How.MULTIPLIES && one.state() == State.COUNTING) {
                under.add(StatPageText.line("multiplies", one.amount()));
            }
            Message when = GiverRows.when(one);
            if (when != null) {
                under.add(when);
            }
            if (sharesALimit(line, one)) {
                under.add(StatPageText.line("shared", StatWords.figure(line.statId(), one.shared().max())));
            }
            return under;
        });
    }

    /** Does the limit {@code one} shares with others hold it, alone or beside another on this stat? */
    private static boolean sharesALimit(@Nonnull StatLine line, @Nonnull StatContribution one) {
        StatContribution.Shared shared = one.shared();
        return shared != null && (one.amount() > shared.max() || line.contributions().stream().anyMatch(
                other -> other != one && other.shared() != null && other.shared().id().equalsIgnoreCase(shared.id())));
    }

    /**
     * Another stat every reading adds to this one: its own whole line, a tap reading it. One the page does not show
     * keeps its number, so the column still adds up, and names nothing.
     */
    @Nonnull
    private static StatPageRow beside(@Nonnull StatHolds.Share share) {
        if (!StatWords.isShown(share.statId())) {
            return StatPageRow.of(StatPageText.line("row.unknown"), StatWords.figure(share.statId(), share.points()));
        }
        return StatPageRow.of(StatWords.line(share.statId(), StatWords.signed(share.points(), false)), null)
                .pictured(Picture.of(StatPictures.of(share.statId()))).saying(StatPageText.line("beside"))
                .showing(share.statId());
    }
}
