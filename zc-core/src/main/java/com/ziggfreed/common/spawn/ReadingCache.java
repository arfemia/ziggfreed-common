package com.ziggfreed.common.spawn;

import java.util.function.Supplier;

import javax.annotation.Nonnull;

/**
 * A lazily built reading that an invalidation can never leave stale: a build records the generation it began under and
 * publishes only if that generation is still current, the check and the publish done under the same lock an
 * invalidation takes, so a build that raced an invalidation is returned to its caller but never kept.
 */
final class ReadingCache<T> {

    private final Object lock = new Object();
    private long generation;
    private volatile T value;

    /** Drop the kept reading and mark every build in flight as stale. */
    void invalidate() {
        synchronized (lock) {
            generation++;
            value = null;
        }
    }

    /** The kept reading, else the result of {@code build}, kept only when no invalidation came meanwhile. */
    @Nonnull
    T get(@Nonnull Supplier<T> build) {
        T kept = value;
        if (kept != null) {
            return kept;
        }
        long began;
        synchronized (lock) {
            began = generation;
        }
        T built = build.get();
        synchronized (lock) {
            if (began == generation) {
                value = built;
            }
        }
        return built;
    }
}
