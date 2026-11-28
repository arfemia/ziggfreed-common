package com.ziggfreed.common.almanac;

import java.util.List;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.entity.title.ActiveTitles;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.ui.kit.DetailBlock;
import com.ziggfreed.common.ui.kit.DetailLine;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.kit.Tick;

/**
 * The library's sample record source ({@value #ID}), which its sample standing page reads
 * ({@code Almanac/ZiggfreedCommon/Zc_Example_Hall.json}, switched off): the reader's own titles, how many they have
 * earned and the one they show, off the library's record of every player's titles. It is the shape a mod's source takes
 * ({@link AlmanacRecords.Source}): one class, one registration at setup, answering the kit's own records for the player
 * looking.
 */
public final class AlmanacExampleRecord {

    /** The source's id, which the sample page's {@code Record} names. */
    public static final String ID = "Zc_Example_Titles";

    private AlmanacExampleRecord() {
    }

    /** The reader's titles: how many they have earned, and what they show beside their name. */
    @Nullable
    public static AlmanacRecords.Record read(@Nonnull AlmanacRecords.Viewer viewer) {
        Set<String> earned = ActiveTitles.earned(viewer.player());
        String shown = ActiveTitles.of(viewer.player());
        return record(earned.size(), shown == null ? null : AlmanacTitles.nameOf(shown));
    }

    /** The record for a reader holding {@code earned} titles and showing {@code shown} (null for none). */
    @Nonnull
    static AlmanacRecords.Record record(int earned, @Nullable Message shown) {
        List<DetailLine> lines = List.of(
                new DetailLine(Picture.NONE, AlmanacText.line("example.record.earned"), Msg.num(earned), null,
                        Tick.NONE, null, false),
                new DetailLine(Picture.NONE, AlmanacText.line("example.record.shown"),
                        shown != null ? shown : AlmanacText.line("example.record.none"), null, Tick.NONE, null, false));
        return new AlmanacRecords.Record(null, null, null,
                List.of(new DetailBlock("titles", AlmanacText.line("example.record.block"), null, lines)), null,
                List.of());
    }
}
