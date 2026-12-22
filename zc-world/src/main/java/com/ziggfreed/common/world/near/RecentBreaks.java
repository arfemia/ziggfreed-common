package com.ziggfreed.common.world.near;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.ziggfreed.common.match.MatchKey;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * Each player's last few breaks of the blocks a condition watches, for "how far from where you last broke one"
 * ({@link ZigAwayFromRecentBreaksCondition}). A condition declares what it watches as it decodes ({@link #watch}: its
 * keys and how near two breaks are to be one place), and every break a player makes is offered to every watch
 * ({@link #broke}, fed from the produced break moment, so a placed block, a cancelled break and a refused one are never
 * remembered); a watch keeps its own ring per player, so breaking a hundred other blocks forgets nothing it keeps.
 *
 * <p>In memory only, never saved; a player's rings go when they leave. Thread-safe: a player's breaks arrive on their
 * world's thread and a ring is read on the same, but a player in another world reads and writes their own.
 */
@Internal
public final class RecentBreaks {

    /** The most breaks one ring keeps. */
    public static final int MAX_KEEP = 64;

    /** One remembered break: the world and the cell. */
    public record Spot(@Nonnull UUID world, int x, int y, int z) {

        /** The squared distance from this spot to the cell, or infinity in another world. */
        public double distanceSquared(@Nonnull UUID inWorld, double px, double py, double pz) {
            if (!world.equals(inWorld)) {
                return Double.POSITIVE_INFINITY;
            }
            double dx = x + 0.5 - px;
            double dy = y + 0.5 - py;
            double dz = z + 0.5 - pz;
            return dx * dx + dy * dy + dz * dz;
        }
    }

    /** What one watch counts: its keys, how near two breaks are to be one place, and how many it keeps. */
    private record Watch(@Nonnull List<MatchKey> keys, double mergeWithin, int keep) {
    }

    /** One player's breaks for one watch, oldest first, at most the watch's keep. */
    static final class Ring {

        private final ArrayList<Spot> spots = new ArrayList<>();

        /** Remember a break, or move the newest spot onto it when it lies within {@code mergeWithin} of it. */
        synchronized void add(@Nonnull Spot spot, double mergeWithin, int keep) {
            if (!spots.isEmpty() && mergeWithin > 0.0) {
                Spot newest = spots.get(spots.size() - 1);
                if (newest.distanceSquared(spot.world(), spot.x() + 0.5, spot.y() + 0.5, spot.z() + 0.5)
                        <= mergeWithin * mergeWithin) {
                    spots.set(spots.size() - 1, spot);
                    return;
                }
            }
            spots.add(spot);
            while (spots.size() > Math.max(1, keep)) {
                spots.remove(0);
            }
        }

        /** The spots, newest first. */
        @Nonnull
        synchronized List<Spot> newestFirst() {
            List<Spot> out = new ArrayList<>(spots.size());
            for (int i = spots.size() - 1; i >= 0; i--) {
                out.add(spots.get(i));
            }
            return out;
        }
    }

    private static final Map<String, Watch> WATCHES = new ConcurrentHashMap<>();
    private static final Map<UUID, Map<String, Ring>> RINGS = new ConcurrentHashMap<>();

    private RecentBreaks() {
    }

    /** The watch id for {@code keys} merged within {@code mergeWithin}: one spelling whatever the order or casing. */
    @Nonnull
    public static String signature(@Nonnull List<MatchKey> keys, double mergeWithin) {
        return BlockKeys.signature(keys) + "|" + Math.max(0.0, mergeWithin);
    }

    /**
     * Start remembering breaks of {@code keys} under {@code signature} ({@link #signature}), keeping {@code keep}
     * (held at {@link #MAX_KEEP}); a second watch of the same signature keeps the larger of the two. Keys naming
     * nothing watch nothing.
     */
    public static void watch(@Nonnull String signature, @Nonnull List<MatchKey> keys, double mergeWithin, int keep) {
        if (keys.isEmpty()) {
            return;
        }
        int held = Math.max(1, Math.min(MAX_KEEP, keep));
        WATCHES.merge(signature, new Watch(List.copyOf(keys), Math.max(0.0, mergeWithin), held),
                (old, next) -> next.keep() > old.keep() ? next : old);
    }

    /** {@code player} broke {@code blockId} at the cell in {@code world}: every watch it matches remembers it. */
    public static void broke(@Nullable UUID player, @Nullable UUID world, @Nullable String blockId, int x, int y,
            int z) {
        if (player == null || world == null || blockId == null || WATCHES.isEmpty()) {
            return;
        }
        Spot spot = new Spot(world, x, y, z);
        Map<String, Ring> rings = null;
        for (Map.Entry<String, Watch> entry : WATCHES.entrySet()) {
            Watch watch = entry.getValue();
            if (!BlockKeys.matches(watch.keys(), blockId)) {
                continue;
            }
            if (rings == null) {
                rings = RINGS.computeIfAbsent(player, id -> new ConcurrentHashMap<>());
            }
            rings.computeIfAbsent(entry.getKey(), key -> new Ring()).add(spot, watch.mergeWithin(), watch.keep());
        }
    }

    /** {@code player}'s remembered breaks for {@code signature}, newest first; empty for none. */
    @Nonnull
    public static List<Spot> recent(@Nullable UUID player, @Nonnull String signature) {
        Map<String, Ring> rings = player == null ? null : RINGS.get(player);
        Ring ring = rings == null ? null : rings.get(signature);
        return ring == null ? List.of() : ring.newestFirst();
    }

    /** Forget a player's breaks (they left). */
    public static void forget(@Nullable UUID player) {
        if (player != null) {
            RINGS.remove(player);
        }
    }

    /** A player left the server: their breaks go. */
    public static void onDisconnect(@Nonnull PlayerDisconnectEvent event) {
        try {
            PlayerRef player = event.getPlayerRef();
            if (player != null) {
                forget(player.getUuid());
            }
        } catch (Throwable t) {
            SafeLog.fine("[near] a departing player's breaks could not be forgotten: " + t.getMessage());
        }
    }

    /** Forget every watch and ring; for a test starting from nothing. */
    public static void resetForTests() {
        WATCHES.clear();
        RINGS.clear();
    }
}
