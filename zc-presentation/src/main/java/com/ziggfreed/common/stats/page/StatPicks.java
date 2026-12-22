package com.ziggfreed.common.stats.page;

import java.util.List;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Which entry the Your Stats page reads, by id in any case. Pure. */
final class StatPicks {

    private StatPicks() {
    }

    /**
     * The entry to read: {@code picked} while it is {@code listed}, else the first of {@code asked} (what a link named,
     * in its order) that is, else, with nothing picked yet, the first of them the page may show ({@code shown}), which
     * nothing gives; null for none of these, and the page falls back on its own first.
     */
    @Nullable
    static String read(@Nonnull List<String> listed, @Nullable String picked, @Nonnull List<String> asked,
            @Nonnull Predicate<String> shown) {
        String there = find(listed, picked);
        for (int i = 0; there == null && i < asked.size(); i++) {
            there = find(listed, asked.get(i));
        }
        return there != null || picked != null ? there : asked.stream().filter(shown).findFirst().orElse(null);
    }

    @Nullable
    private static String find(@Nonnull List<String> listed, @Nullable String id) {
        return listed.stream().filter(one -> one.equalsIgnoreCase(id)).findFirst().orElse(null);
    }
}
