package com.ziggfreed.common.almanac;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.entity.title.ActiveTitles;
import com.ziggfreed.common.i18n.ContentKeys;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * What a page's {@code Roll} reads about titles: who holds one (zc-entity's {@link ActiveTitles}, the one record of
 * every player's earned titles, online or not) and what one is called. The name lives with the titles themselves
 * (zc-objectives' title text, its {@code Text.TitleKey} else its {@code title.<id>.name} key), which this module has no
 * edge to, so it is a seam the wiring root fills at setup ({@link #nameWith}); until then a title reads by its
 * convention key, said once.
 */
@Internal
public final class AlmanacTitles {

    private static volatile Function<String, Message> names;

    private static final AtomicBoolean FALLBACK_SAID = new AtomicBoolean();

    private AlmanacTitles() {
    }

    /** Name titles through {@code lookup} (the wiring root's fill: the title store's own name). Setup only. */
    public static void nameWith(@Nullable Function<String, Message> lookup) {
        names = lookup;
    }

    /** What {@code titleId} is called, through the filled seam, else its convention key. */
    @Nonnull
    public static Message nameOf(@Nonnull String titleId) {
        Function<String, Message> lookup = names;
        if (lookup != null) {
            try {
                Message name = lookup.apply(titleId);
                if (name != null) {
                    return name;
                }
            } catch (Throwable t) {
                SafeLog.fine("[almanac] a title's name could not be read: " + t.getMessage());
            }
        } else if (FALLBACK_SAID.compareAndSet(false, true)) {
            SafeLog.fine("[almanac] no title store names titles yet, so a roll reads each title by its key");
        }
        return ContentKeys.tr("title." + titleId.trim().toLowerCase(Locale.ROOT) + ".name");
    }

    /** Every player who holds {@code titleId}, online or not, in no set order. Any thread. */
    @Nonnull
    public static List<UUID> holdersOf(@Nonnull String titleId) {
        return ActiveTitles.holdersOf(titleId);
    }

    /** The name {@code player} last connected with, or null. Any thread. */
    @Nullable
    public static String usernameOf(@Nonnull UUID player) {
        return ActiveTitles.usernameOf(player);
    }
}
