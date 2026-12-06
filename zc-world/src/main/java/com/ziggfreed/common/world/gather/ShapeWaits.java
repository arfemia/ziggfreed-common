package com.ziggfreed.common.world.gather;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.ziggfreed.common.util.SafeLog;

/**
 * Each player's last run of each gather shape that writes a {@code Wait}: a shape whose wait has not passed since its
 * last run starts nothing, unless it is asked again about the very cell that run started on within {@link
 * #SAME_MOMENT_MS} (a run's hit, its break, its drops and its further blocks are asked one after another, and are one
 * run). In memory only (a wait lasts seconds), forgotten when the player leaves. Thread-safe; the clock is passed in,
 * so the rule is pure to test.
 */
public final class ShapeWaits {

    /** How long after a run the same cell still reads as that run. */
    static final long SAME_MOMENT_MS = 2000L;

    private static final Map<UUID, Map<String, long[]>> RUNS = new ConcurrentHashMap<>();

    private ShapeWaits() {
    }

    /** May {@code shapeId} run for {@code playerId} on the cell at {@code nowMs}, with a wait of {@code waitMs}? */
    static boolean ready(@Nullable UUID playerId, @Nonnull String shapeId, long waitMs, int x, int y, int z,
            long nowMs) {
        if (waitMs <= 0L || playerId == null) {
            return true;
        }
        Map<String, long[]> runs = RUNS.get(playerId);
        long[] last = runs == null ? null : runs.get(shapeId.toLowerCase(Locale.ROOT));
        return ready(last, waitMs, cell(x, y, z), nowMs);
    }

    /** {@code playerId} ran {@code shapeId} on the cell at {@code nowMs}. */
    static void ran(@Nullable UUID playerId, @Nonnull String shapeId, int x, int y, int z, long nowMs) {
        if (playerId == null) {
            return;
        }
        RUNS.computeIfAbsent(playerId, id -> new ConcurrentHashMap<>())
                .put(shapeId.toLowerCase(Locale.ROOT), new long[] {nowMs, cell(x, y, z)});
    }

    /** Forget a player's runs (they left). */
    public static void clear(@Nullable UUID playerId) {
        if (playerId != null) {
            RUNS.remove(playerId);
        }
    }

    /** A player left the server: their runs go. */
    public static void onDisconnect(@Nonnull PlayerDisconnectEvent event) {
        try {
            PlayerRef player = event.getPlayerRef();
            if (player != null) {
                clear(player.getUuid());
            }
        } catch (Throwable t) {
            SafeLog.fine("[gather] a departing player's shape waits could not be forgotten: " + t.getMessage());
        }
    }

    /**
     * Whether a run {@code last} ({@code {atMs, cell}}, or null for none) leaves the shape free at {@code nowMs} on
     * {@code cell}: no run yet, the wait passed, or the same cell still within {@link #SAME_MOMENT_MS}. Pure.
     */
    static boolean ready(@Nullable long[] last, long waitMs, long cell, long nowMs) {
        if (last == null || waitMs <= 0L) {
            return true;
        }
        long since = nowMs - last[0];
        return since >= waitMs || (last[1] == cell && since >= 0L && since <= SAME_MOMENT_MS);
    }

    /** One cell as a key. */
    static long cell(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }
}
