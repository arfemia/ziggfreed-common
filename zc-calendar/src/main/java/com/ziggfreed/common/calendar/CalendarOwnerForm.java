package com.ziggfreed.common.calendar;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bson.BsonDocument;

import com.ziggfreed.common.calendar.asset.CalendarEventAsset;
import com.ziggfreed.common.calendar.asset.CalendarEventConfig;
import com.ziggfreed.common.calendar.asset.CalendarOwnerLayers;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.season.DateWindow;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * The Calendar owner form's binding ({@code Server/ZiggfreedCommon/OwnerForms/Calendar_Events.json}, an Entries form
 * over {@code mods/ziggfreedcommon/calendar.json}, a row per calendar event). It reads like the almanac's: the file's one
 * reserved setting is {@code $Enabled} (every event off at once), and each event's own leaves are written through the
 * store's entry writer, each Default the value the packs give that event.
 *
 * <p>A day an owner types is held to what the codec reads before anything is written: {@code Window.Start} and
 * {@code Window.End} are {@code MM-DD} ({@link DateWindow#monthDay}, the one reader the calendar's windows use), so a
 * typed {@code 13-45} or {@code 5-1} writes nothing, never an event the calendar then reads as having no days. A blank
 * day is a Reset. A read again goes through {@link CalendarContent#reloadOwnerFile}, under the calendar's lock.
 */
@Internal
public final class CalendarOwnerForm {

    /** The owner file's id as an owner form names it: its path under {@code mods/}. */
    public static final String BINDING = "ziggfreedcommon/" + CalendarOwnerLayers.FILE;

    /** The two leaves a typed day is held to. */
    static final List<String> DAY_LEAVES = List.of("Window.Start", "Window.End");

    private CalendarOwnerForm() {
    }

    /** The binding of {@code calendar.json}: its {@code $Enabled} switch and each event, one at a time. */
    @Nonnull
    public static OwnerFileBinding binding() {
        CalendarEventConfig config = CalendarEventConfig.getInstance();
        OwnerFileBinding.Below events = OwnerFileBinding.belowFrom(config, CalendarEventAsset.CODEC);
        return OwnerFileBinding.builder(BINDING, CalendarOwnerForm::file)
                .reserved(CalendarOwnerLayers.GLOBAL_SWITCH)
                .below((entry, path) -> entry != null ? events.read(entry, path)
                        : CalendarOwnerLayers.GLOBAL_SWITCH.equals(path) ? Boolean.TRUE : null)
                .entries(checked(OwnerFileBinding.entriesOf(config, CalendarEventAsset.CODEC)))
                .reload(CalendarContent::reloadOwnerFile)
                .build();
    }

    @Nonnull
    private static Path file() {
        return CalendarOwnerLayers.directory().resolve(CalendarOwnerLayers.FILE);
    }

    /** {@code plain} with every typed day held to {@code MM-DD} before the write. */
    @Nonnull
    static OwnerFileBinding.Entries checked(@Nonnull OwnerFileBinding.Entries plain) {
        return new OwnerFileBinding.Entries() {
            @Override
            @Nonnull
            public List<String> ids() {
                return plain.ids();
            }

            @Override
            public boolean hasBelow(@Nonnull String id) {
                return plain.hasBelow(id);
            }

            @Override
            @Nullable
            public BsonDocument resolved(@Nonnull String id) {
                return plain.resolved(id);
            }

            @Override
            public boolean accepts(@Nullable String id) {
                return plain.accepts(id);
            }

            @Override
            public boolean put(@Nonnull Path path, @Nonnull String id, @Nonnull Map<String, Object> leaves) {
                String bad = badDay(leaves);
                if (bad != null) {
                    SafeLog.warn("[calendar] " + id + " was not written: " + bad + " is not a value the calendar reads: a day is written MM-DD, "
                            + "such as 10-31, and a Clock is a zone such as UTC or Europe/Paris");
                    return false;
                }
                return plain.put(path, id, leaves);
            }

            @Override
            public boolean remove(@Nonnull Path path, @Nonnull String id) {
                return plain.remove(path, id);
            }
        };
    }

    /** The path of the first typed day that is no real {@code MM-DD}; null when every one reads. Pure. */
    @Nullable
    static String badDay(@Nonnull Map<String, Object> leaves) {
        for (String leaf : DAY_LEAVES) {
            Object value = leaves.get(leaf);
            if (value != null && !String.valueOf(value).isBlank() && DateWindow.monthDay(String.valueOf(value)) == null) {
                return leaf;
            }
        }
        Object clock = leaves.get("Clock");
        if (clock != null && !String.valueOf(clock).isBlank() && AnnualWindow.zone(String.valueOf(clock).trim()) == null) {
            return "Clock";
        }
        return null;
    }
}
