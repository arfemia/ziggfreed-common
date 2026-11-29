package com.ziggfreed.common.world.growth;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * What stood in a cell a moment ago (not the per-player break memory of world.near's RecentBreaks): the block a player broke there, or harvested away, kept {@value #KEEP_MS} ms, so a
 * step that runs just after (a planting after a felled tree, a replant after a harvest that left the cell empty) still
 * knows what grew there. In memory only, per world; never more than the last few seconds' breaks.
 */
final class JustBroken {

    /** How long a break is remembered, in milliseconds. */
    static final long KEEP_MS = 5_000L;

    private record Key(@Nonnull UUID world, int x, int y, int z) {
    }

    private record Seen(@Nonnull String blockId, long at) {
    }

    private static final Map<Key, Seen> SEEN = new ConcurrentHashMap<>();

    private JustBroken() {
    }

    /** Remember that {@code blockId} stood at the cell until now. */
    static void note(@Nonnull UUID world, int x, int y, int z, @Nonnull String blockId) {
        long now = System.currentTimeMillis();
        if (SEEN.size() > 1024) {
            SEEN.entrySet().removeIf(e -> now - e.getValue().at() > KEEP_MS);
        }
        SEEN.put(new Key(world, x, y, z), new Seen(blockId, now));
    }

    /** The block that stood at the cell within the last {@value #KEEP_MS} ms, or null. */
    @Nullable
    static String at(@Nonnull UUID world, int x, int y, int z) {
        Seen seen = SEEN.get(new Key(world, x, y, z));
        return seen != null && System.currentTimeMillis() - seen.at() <= KEEP_MS ? seen.blockId() : null;
    }

    /** Forget everything (a test). */
    static void clear() {
        SEEN.clear();
    }
}
