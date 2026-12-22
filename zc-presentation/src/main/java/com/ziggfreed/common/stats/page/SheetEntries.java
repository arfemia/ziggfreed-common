package com.ziggfreed.common.stats.page;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bson.BsonDocument;
import org.bson.BsonString;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.loot.stamp.StatGroups;
import com.ziggfreed.common.loot.stamp.StatPictures;
import com.ziggfreed.common.loot.stamp.StatWords;
import com.ziggfreed.common.stats.StatHolds;
import com.ziggfreed.common.stats.sources.Giver;
import com.ziggfreed.common.stats.sources.StatContribution;
import com.ziggfreed.common.stats.sources.StatContribution.How;
import com.ziggfreed.common.stats.sources.StatContribution.State;
import com.ziggfreed.common.stats.sources.StatGivers;
import com.ziggfreed.common.stats.sources.StatLine;
import com.ziggfreed.common.stats.sources.StatSheet;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.route.Destination;
import com.ziggfreed.common.ui.route.Destinations;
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
            Message figure = one.how() == How.MULTIPLIES ? StatPageText.line("times", one.amount())
                    : StatWords.figure(id, one.amount());
            waiting.add(row(line, one, figure, player));
        }

        List<StatPageDetail.Section> sections = new ArrayList<>();
        if (!counting.isEmpty()) {
            sections.add(new StatPageDetail.Section("counting", StatPageText.line("section.counting"), counting, false));
        }
        if (!waiting.isEmpty()) {
            sections.add(new StatPageDetail.Section("waiting", StatPageText.line("section.waiting"), waiting, true));
        }
        return new StatPageDetail(notes, sections);
    }

    /** A counting row and what it is worth, to sort by. */
    private record Sized(double points, @Nonnull StatPageRow row) {
    }

    /** One giver's row; one that cannot be read keeps its number and loses its words, so the column still adds up. */
    @Nonnull
    private static StatPageRow row(@Nonnull StatLine line, @Nonnull StatContribution one, @Nonnull Message figure,
            @Nonnull Ref<EntityStore> player) {
        try {
            Giver giver = StatGivers.of(one, player);
            List<Message> under = new ArrayList<>();
            if (giver.what() != null) {
                under.add(giver.what());
            }
            if (one.how() == How.MULTIPLIES && one.state() == State.COUNTING) {
                under.add(StatPageText.line("multiplies", one.amount()));
            }
            Message when = when(one);
            if (when != null) {
                under.add(when);
            }
            if (sharesALimit(line, one)) {
                under.add(StatPageText.line("shared", StatWords.figure(line.statId(), one.shared().max())));
            }
            return StatPageRow.of(giver.name(), figure).pictured(Picture.of(giver.picture()))
                    .saying(under.isEmpty() ? null : Msg.lines(under)).opening(screen(giver.opens()));
        } catch (Throwable t) {
            FAILURES.warn("row:" + one.giver(), "[stats] the giver '" + one.giver() + "' of " + line.statId()
                    + " could not be drawn, so its row says only what it gives", t);
            return StatPageRow.of(StatPageText.line("row.unknown"), figure)
                    .saying(one.state() == State.COUNTING ? null : StatPageText.line("when.unknown"));
        }
    }

    /** When it counts; null for one that always does. A row that does not count now always says something. */
    @Nullable
    private static Message when(@Nonnull StatContribution one) {
        if (one.state() == State.OFF_HERE) {
            return StatPageText.line("when.off_here");
        }
        Message words = one.words();
        if (words != null) {
            return StatPageText.line("when", words);
        }
        return one.state() == State.COUNTING ? null : StatPageText.line("when.unknown");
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

    /** The screen {@code opens} names, or null when nothing on this server opens it. */
    @Nullable
    private static Destination screen(@Nullable Giver.Opens opens) {
        if (opens == null || !Destinations.isRegistered(opens.type())) {
            return null;
        }
        try {
            BsonDocument link = new BsonDocument("Type", new BsonString(opens.type()));
            if (opens.field() != null && opens.target() != null) {
                link.append(opens.field(), new BsonString(opens.target()));
            }
            return Destination.CODEC.decode(link, new ExtraInfo());
        } catch (Throwable t) {
            FAILURES.warn("screen:" + opens.type(), "[stats] a giver names the screen '" + opens.type()
                    + "', which does not read as a link, so its row opens nothing", t);
            return null;
        }
    }
}
