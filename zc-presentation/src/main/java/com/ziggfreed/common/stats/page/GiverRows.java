package com.ziggfreed.common.stats.page;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ObjDoubleConsumer;
import java.util.function.Supplier;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bson.BsonDocument;
import org.bson.BsonString;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.stats.sources.Giver;
import com.ziggfreed.common.stats.sources.StatContribution;
import com.ziggfreed.common.stats.sources.StatContribution.State;
import com.ziggfreed.common.stats.sources.StatGivers;
import com.ziggfreed.common.stats.sources.StatLine;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.route.Destination;
import com.ziggfreed.common.ui.route.Destinations;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.WarnOnce;

/**
 * One giver as a row of the Your Stats page, the same wherever it stands: under a stat it gives, or under something else
 * a {@link StatPageSource} reads that a stat goes into. World thread, once per paint.
 */
@Internal
public final class GiverRows {

    private static final WarnOnce FAILURES = new WarnOnce();

    private GiverRows() {
    }

    /**
     * Tell {@code each} every giver of {@code line} that counts now and what it is worth in the stat's own points, the
     * largest first: with the line's base they add up to its total.
     */
    public static void counting(@Nonnull StatLine line, @Nonnull ObjDoubleConsumer<StatContribution> each) {
        StatPoints.of(line.base(), line.contributions(), List.of()).counting()
                .forEach(row -> each.accept(row.from(), row.points()));
    }

    /** Every giver of {@code line} that does not count now, in the line's own order. */
    @Nonnull
    public static List<StatContribution> waiting(@Nonnull StatLine line) {
        return StatPoints.of(line.base(), line.contributions(), List.of()).waiting();
    }

    /**
     * {@code one}'s row, {@code figure} at its end: its giver's name, picture and page ({@link StatGivers}), what it is,
     * then {@code under}'s lines. One that cannot be read keeps its figure and loses its words, so a column still adds
     * up; {@code of} names what it gives, for the log.
     */
    @Nonnull
    public static StatPageRow row(@Nonnull String of, @Nonnull StatContribution one, @Nullable Message figure,
            @Nullable Ref<EntityStore> player, @Nonnull Supplier<List<Message>> under) {
        try {
            Giver giver = StatGivers.of(one, player);
            List<Message> lines = new ArrayList<>();
            if (giver.what() != null) {
                lines.add(giver.what());
            }
            lines.addAll(under.get());
            return StatPageRow.of(giver.name(), figure).pictured(Picture.of(giver.picture()))
                    .saying(lines.isEmpty() ? null : Msg.lines(lines)).opening(screen(giver.opens()));
        } catch (Throwable t) {
            FAILURES.warn("row:" + one.giver(), "[stats] the giver '" + one.giver() + "' of " + of
                    + " could not be drawn, so its row says only what it gives", t);
            return StatPageRow.of(StatPageText.line("row.unknown"), figure)
                    .saying(one.state() == State.COUNTING ? null : StatPageText.line("when.unknown"));
        }
    }

    /** When {@code one} counts; null for one that always does. One that does not count now always says something. */
    @Nullable
    public static Message when(@Nonnull StatContribution one) {
        if (one.state() == State.OFF_HERE) {
            return StatPageText.line("when.off_here");
        }
        Message words = one.words();
        if (words != null) {
            return StatPageText.line("when", words);
        }
        return one.state() == State.COUNTING ? null : StatPageText.line("when.unknown");
    }

    /** A multiplier at a row's end ("x1.1"). */
    @Nonnull
    public static Message times(double multiplier) {
        return StatPageText.line("times", multiplier);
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
