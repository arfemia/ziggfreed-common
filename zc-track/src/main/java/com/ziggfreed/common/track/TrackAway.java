package com.ziggfreed.common.track;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * How long each player was away before the join they are on: the time since their track record was last saved, read
 * once at the login settle ({@link TrackService#settle}, from {@code TrackComponent}'s {@code SavedAt}), with when that
 * join was. A world change counts no time away and keeps the join it follows; a player with no saved record (their first
 * join) has none. A surface that welcomes a player back reads it ({@link #of}), and keys "once per join" by
 * {@link Join#joinedAtMs}.
 *
 * <p>Transient and single-process: one small entry per player who joined since the server started, replaced at each of
 * their joins, never saved.
 */
public final class TrackAway {

    /** One join: how long the player had been away, and when the settle read it. */
    public record Join(long awayMs, long joinedAtMs) {
    }

    private static final Map<UUID, Join> JOINS = new ConcurrentHashMap<>();

    private TrackAway() {
    }

    /** The settle read {@code awayMs} away for {@code player} at {@code nowMs}; nothing for no time away. */
    static void took(@Nonnull UUID player, long awayMs, long nowMs) {
        if (awayMs > 0L) {
            JOINS.put(player, new Join(awayMs, nowMs));
        }
    }

    /** {@code player}'s join now, or null when none was read since the server started (a first join included). */
    @Nullable
    public static Join of(@Nullable UUID player) {
        return player == null ? null : JOINS.get(player);
    }
}
