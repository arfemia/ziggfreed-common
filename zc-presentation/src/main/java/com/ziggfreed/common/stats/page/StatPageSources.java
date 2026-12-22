package com.ziggfreed.common.stats.page;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nonnull;

import com.ziggfreed.common.registry.RegistryLedger;
import com.ziggfreed.common.util.WarnOnce;

/**
 * Everything the Your Stats page lists: the player's stats, the library's own source, and whatever another module or a
 * mod registers beside them. A source that throws costs its own entries alone, named once in the log.
 */
public final class StatPageSources {

    private static final RegistryLedger<StatPageSource> SOURCES = new RegistryLedger<>("stat page sources");

    private static final WarnOnce FAILURES = new WarnOnce();

    private StatPageSources() {
    }

    /** List what {@code source} answers; {@code owner} names it. Once, at setup; the same owner again replaces it. */
    public static void register(@Nonnull String owner, @Nonnull StatPageSource source) {
        SOURCES.put(owner, owner, source);
        FAILURES.forget(owner);
    }

    /** Every source's entries for one paint; an id two of them give is the first's. */
    @Nonnull
    static List<StatPageEntry> entries(@Nonnull StatPageSource.Ask ask) {
        Map<String, StatPageEntry> out = new LinkedHashMap<>();
        for (String owner : SOURCES.ids()) {
            StatPageSource source = SOURCES.get(owner);
            try {
                if (source != null) {
                    for (StatPageEntry entry : source.entries(ask)) {
                        out.putIfAbsent(entry.id().toLowerCase(Locale.ROOT), entry);
                    }
                }
            } catch (Throwable t) {
                SOURCES.recordFailure(owner, String.valueOf(t.getMessage()));
                FAILURES.warn(owner, "[stats] what '" + owner + "' lists on the Your Stats page could not be read, so the "
                        + "page leaves it out", t);
            }
        }
        return new ArrayList<>(out.values());
    }
}
