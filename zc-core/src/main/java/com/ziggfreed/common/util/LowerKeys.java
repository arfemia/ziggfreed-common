package com.ziggfreed.common.util;

import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;

/**
 * An id's lower-cased key, {@code id.toLowerCase(Locale.ROOT)}, remembered: for a per-tick or per-carrier read that
 * keys a map by a lower-cased id it was handed (a damage type, a stat, an effect or a file id), so the same few ids
 * are not copied and hashed again on every read. The answer always equals {@code id.toLowerCase(Locale.ROOT)}, so a
 * caller swaps one for the other with no change in what it reads; only the instance is shared, never compare it with
 * {@code ==}.
 *
 * <p>Bounded: at most {@value #CAP} ids are remembered for the life of the process, after which an id not yet held is
 * lower-cased afresh each time (the same answer, only not kept), so an unbounded input (typed text) can never grow it
 * past that. Thread-safe; any world thread reads it. Keys only what a loaded asset or the code names, never typed text.
 */
@Internal
public final class LowerKeys {

    /** The most ids remembered: well over every id a server's loaded stats, causes, effects and files name. */
    static final int CAP = 8192;

    @Nonnull
    private static final ConcurrentHashMap<String, String> LOWER = new ConcurrentHashMap<>();

    private LowerKeys() {
    }

    /** {@code id.toLowerCase(Locale.ROOT)}, remembered (up to {@value #CAP} ids). */
    @Nonnull
    public static String of(@Nonnull String id) {
        String held = LOWER.get(id);
        if (held != null) {
            return held;
        }
        String lower = id.toLowerCase(Locale.ROOT);
        if (LOWER.size() < CAP) {
            String raced = LOWER.putIfAbsent(id, lower);
            return raced != null ? raced : lower;
        }
        return lower;
    }
}
