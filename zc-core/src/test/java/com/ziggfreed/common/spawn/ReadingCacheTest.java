package com.ziggfreed.common.spawn;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

/** The reading cache never keeps a build that an invalidation overtook, the race the old check-then-publish left open. */
class ReadingCacheTest {

    @Test
    void aBuildOvertakenByAnInvalidationIsNotKept() {
        ReadingCache<String> cache = new ReadingCache<>();
        AtomicInteger builds = new AtomicInteger();
        String first = cache.get(() -> {
            builds.incrementAndGet();
            cache.invalidate(); // a spawn asset changes while this build copies
            return "stale";
        });
        assertEquals("stale", first); // the caller that asked gets what it built
        String second = cache.get(() -> {
            builds.incrementAndGet();
            return "fresh";
        });
        assertEquals("fresh", second);
        assertEquals(2, builds.get());
    }

    @Test
    void aFinishedBuildIsKeptUntilTheNextInvalidation() {
        ReadingCache<String> cache = new ReadingCache<>();
        AtomicInteger builds = new AtomicInteger();
        cache.get(() -> "a" + builds.incrementAndGet());
        assertEquals("a1", cache.get(() -> "a" + builds.incrementAndGet()));
        cache.invalidate();
        assertEquals("a2", cache.get(() -> "a" + builds.incrementAndGet()));
    }
}
