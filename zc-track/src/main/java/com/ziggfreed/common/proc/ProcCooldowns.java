package com.ziggfreed.common.proc;

import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.SafeLog;

/**
 * The procs' waits: when each proc may run again, for each player (by their entity UUID, so a world change keeps a
 * wait) and, for a proc that waits per target, for each target (by its ref, dropped the moment the target leaves its
 * store, {@link ProcSystems.Left}). Transient and single-process: nothing is saved, and a player's waits go when they
 * disconnect. The engine keeps no per-player cooldown service a mod can reach, so this is the library's one. A wait
 * written in game hours ({@code Cooldown.GameHours}) is kept apart, per world, in that world's game milliseconds
 * (zc's {@code WorldTimeResource} reading), since each world keeps its own clock.
 */
final class ProcCooldowns {

    /** One wait: a proc, and the target it is kept for (null: the player's own). */
    private record Key(@Nonnull String proc, @Nullable Ref<EntityStore> target) {
    }

    /** How many waits a player may hold before the expired ones are swept. */
    private static final int SWEEP_AT = 64;

    private static final Map<UUID, Map<Key, Long>> BY_HOLDER = new ConcurrentHashMap<>();

    /** One wait on a world's game clock: a proc, its target (null: the player's own), and the world whose clock. */
    private record GameKey(@Nonnull String proc, @Nullable Ref<EntityStore> target, @Nonnull String world) {
    }

    /** Per player, the game-clock waits: when each ends, in that world's game milliseconds. */
    private static final Map<UUID, Map<GameKey, Long>> GAME_BY_HOLDER = new ConcurrentHashMap<>();

    /** How many game milliseconds an hour of the game clock holds. */
    static final long GAME_HOUR_MILLIS = 3_600_000L;

    private ProcCooldowns() {
    }

    /** May the proc {@code proc} run for {@code holder} (on {@code target}, for a per-target wait) at {@code nanos}? */
    static boolean ready(@Nonnull UUID holder, @Nonnull String proc, @Nullable Ref<EntityStore> target, long nanos) {
        Map<Key, Long> waits = BY_HOLDER.get(holder);
        Long until = waits == null ? null : waits.get(new Key(proc, target));
        return until == null || nanos >= until;
    }

    /**
     * Has the proc's game-clock wait ended for {@code holder} in the world {@code world}, whose clock reads
     * {@code gameMillis}? True when none was started there; true too when the clock cannot be read (null), so a
     * world with no clock never holds a proc back for good.
     */
    static boolean gameReady(@Nonnull UUID holder, @Nonnull String proc, @Nullable Ref<EntityStore> target,
            @Nullable String world, @Nullable Long gameMillis) {
        if (world == null || gameMillis == null) {
            return true;
        }
        Map<GameKey, Long> waits = GAME_BY_HOLDER.get(holder);
        Long until = waits == null ? null : waits.get(new GameKey(proc, target, world));
        return until == null || gameMillis >= until;
    }

    /**
     * Start the proc's game-clock wait in {@code world}: {@code hours} of its game clock from {@code gameMillis}, cut
     * by {@code cutPoints} held to {@code cutCeiling}, as a real-time wait is. Nothing when the clock cannot be read.
     */
    static void stampGame(@Nonnull UUID holder, @Nonnull String proc, @Nullable Ref<EntityStore> target,
            @Nullable String world, @Nullable Long gameMillis, double hours, double cutPoints, double cutCeiling) {
        if (world == null || gameMillis == null) {
            return;
        }
        long until = gameReadyAt(gameMillis, hours, cutPoints, cutCeiling);
        if (until <= gameMillis) {
            return;
        }
        Map<GameKey, Long> waits = GAME_BY_HOLDER.computeIfAbsent(holder, h -> new ConcurrentHashMap<>());
        if (waits.size() >= SWEEP_AT) {
            waits.entrySet().removeIf(e -> e.getKey().world().equals(world) && e.getValue() <= gameMillis);
        }
        waits.put(new GameKey(proc, target, world), until);
    }

    /**
     * When a game-clock wait of {@code hours} started at {@code gameMillis} ends, cut by {@code cutPoints} whole percent
     * points held to [0, {@code cutCeiling}]. {@code gameMillis} itself for no wait. Pure.
     */
    static long gameReadyAt(long gameMillis, double hours, double cutPoints, double cutCeiling) {
        if (!(hours > 0.0) || !Double.isFinite(hours)) {
            return gameMillis;
        }
        double ceiling = Double.isFinite(cutCeiling) ? Math.max(0.0, Math.min(100.0, cutCeiling)) : 0.0;
        double cut = Double.isFinite(cutPoints) ? Math.max(0.0, Math.min(cutPoints, ceiling)) : 0.0;
        double wait = hours * (1.0 - cut / 100.0);
        return wait > 0.0 ? gameMillis + (long) (wait * GAME_HOUR_MILLIS) : gameMillis;
    }

    /** Start the wait the proc runs into: {@code seconds}, cut by {@code cutPoints} held to {@code cutCeiling}. */
    static void stamp(@Nonnull UUID holder, @Nonnull String proc, @Nullable Ref<EntityStore> target, long nanos,
            double seconds, double cutPoints, double cutCeiling) {
        long until = readyAt(nanos, seconds, cutPoints, cutCeiling);
        if (until <= nanos) {
            return;
        }
        Map<Key, Long> waits = BY_HOLDER.computeIfAbsent(holder, h -> new ConcurrentHashMap<>());
        if (waits.size() >= SWEEP_AT) {
            waits.values().removeIf(at -> at <= nanos);
        }
        waits.put(new Key(proc, target), until);
    }

    /**
     * When a wait of {@code seconds} started at {@code nanos} ends, cut by {@code cutPoints} whole percent points held
     * to [0, {@code cutCeiling}] (the ceiling itself held to [0, 100]). {@code nanos} itself for no wait. Pure.
     */
    static long readyAt(long nanos, double seconds, double cutPoints, double cutCeiling) {
        if (!(seconds > 0.0) || !Double.isFinite(seconds)) {
            return nanos;
        }
        double ceiling = Double.isFinite(cutCeiling) ? Math.max(0.0, Math.min(100.0, cutCeiling)) : 0.0;
        double cut = Double.isFinite(cutPoints) ? Math.max(0.0, Math.min(cutPoints, ceiling)) : 0.0;
        double wait = seconds * (1.0 - cut / 100.0);
        return wait > 0.0 ? nanos + (long) (wait * 1_000_000_000L) : nanos;
    }

    /** Give back the player's own wait of the proc {@code proc} (lower-cased): a step the proc ran was refused after the wait was stamped. */
    static void unstamp(@Nonnull UUID holder, @Nonnull String proc) {
        Map<Key, Long> waits = BY_HOLDER.get(holder);
        if (waits != null) {
            waits.remove(new Key(proc, null));
        }
    }

    /** Forget every wait kept for {@code target} (it left its store). */
    static void forgetTarget(@Nonnull Ref<EntityStore> target) {
        for (Map<Key, Long> waits : BY_HOLDER.values()) {
            Iterator<Key> keys = waits.keySet().iterator();
            while (keys.hasNext()) {
                if (keys.next().target() == target) {
                    keys.remove();
                }
            }
        }
        for (Map<GameKey, Long> waits : GAME_BY_HOLDER.values()) {
            waits.keySet().removeIf(key -> key.target() == target);
        }
    }

    /** Forget a departing player's waits. */
    static void onDisconnect(@Nonnull PlayerDisconnectEvent event) {
        try {
            PlayerRef ref = event.getPlayerRef();
            UUID id = ref == null ? null : ref.getUuid();
            if (id != null) {
                BY_HOLDER.remove(id);
                GAME_BY_HOLDER.remove(id);
            }
        } catch (Throwable t) {
            SafeLog.fine("[proc] could not forget a departing player's waits: " + t.getMessage());
        }
    }

    /** Forget everything (a test). */
    static void clear() {
        BY_HOLDER.clear();
        GAME_BY_HOLDER.clear();
    }
}
