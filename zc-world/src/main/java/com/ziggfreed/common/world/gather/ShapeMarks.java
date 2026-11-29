package com.ziggfreed.common.world.gather;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.util.SafeLog;

/**
 * The corners each player marked for each gather shape that walks a {@code Marked} area: a use press on a block the
 * shape would start on marks the first corner, the next marks the opposite one (refused, with a line saying why, past
 * the shape's {@code Mark.Size}), and a third starts again. What a player marked is shown to them alone, as the
 * shape's {@code Mark.Particle} over each corner and a line in their chat ({@code ziggfreedcommon.gather.lang}). In
 * memory only, per player and shape, in the world they marked it in; forgotten when they leave. World-thread only for
 * {@link #press}; the rule ({@link #next}) is pure.
 */
public final class ShapeMarks {

    /** The widest a marked area may ever be, whatever a shape's formula says. */
    static final int MAX_SIZE = 49;

    private static final String PREFIX = "ziggfreedcommon.gather.mark.";

    /** One player's corners for one shape: the first, and the second once marked. */
    record Corners(@Nonnull UUID worldId, int ax, int ay, int az, boolean complete, int bx, int by, int bz) {
    }

    /** What a press did. */
    enum Outcome {
        FIRST, AREA, TOO_WIDE
    }

    /** A press's new corners and what it did. */
    record Pressed(@Nullable Corners corners, @Nonnull Outcome outcome) {
    }

    private static final Map<UUID, Map<String, Corners>> MARKS = new ConcurrentHashMap<>();

    private ShapeMarks() {
    }

    /**
     * {@code ref} pressed use on the block at {@code (x, y, z)} in the world {@code worldId}: mark a corner for every
     * Marked shape the press starts ({@link GatherShapes#marksOn}), show the player what they marked, and say it once.
     * World-thread only.
     */
    static void press(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull String blockId,
            int x, int y, int z) {
        PlayerRef player = store.getComponent(ref, PlayerRef.getComponentType());
        UUID playerId = player == null ? null : player.getUuid();
        UUID worldId = player == null ? null : player.getWorldUuid();
        if (playerId == null || worldId == null) {
            return;
        }
        List<GatherShapes.Marking> markings = GatherShapes.marksOn(store, ref, blockId, x, y, z);
        Pressed said = null;
        String particle = null;
        int size = 0;
        for (GatherShapes.Marking marking : markings) {
            String key = marking.shape().getId().toLowerCase(Locale.ROOT);
            Map<String, Corners> mine = MARKS.computeIfAbsent(playerId, id -> new ConcurrentHashMap<>());
            Pressed pressed = next(mine.get(key), worldId, x, y, z, marking.size());
            if (pressed.corners() != null) {
                mine.put(key, pressed.corners());
            }
            if (said == null) {
                said = pressed;
                particle = marking.shape().shape() == null ? null : marking.shape().shape().mark().particle();
                size = marking.size();
            }
        }
        if (said != null) {
            show(store, ref, player, said, particle, size);
        }
    }

    /**
     * The marked area of {@code shapeId} for {@code playerId} in {@code worldId}, as {@code {minX, minZ, maxX,
     * maxZ}}, or null while both corners are not marked there.
     */
    @Nullable
    static int[] area(@Nullable UUID playerId, @Nullable UUID worldId, @Nonnull String shapeId) {
        if (playerId == null || worldId == null) {
            return null;
        }
        Map<String, Corners> mine = MARKS.get(playerId);
        Corners corners = mine == null ? null : mine.get(shapeId.toLowerCase(Locale.ROOT));
        if (corners == null || !corners.complete() || !worldId.equals(corners.worldId())) {
            return null;
        }
        return new int[] {Math.min(corners.ax(), corners.bx()), Math.min(corners.az(), corners.bz()),
                Math.max(corners.ax(), corners.bx()), Math.max(corners.az(), corners.bz())};
    }

    /** Forget a player's corners (they left). */
    public static void clear(@Nullable UUID playerId) {
        if (playerId != null) {
            MARKS.remove(playerId);
        }
    }

    /** A player left the server: their corners go. */
    public static void onDisconnect(@Nonnull PlayerDisconnectEvent event) {
        try {
            PlayerRef player = event.getPlayerRef();
            if (player != null) {
                clear(player.getUuid());
            }
        } catch (Throwable t) {
            SafeLog.fine("[gather] a departing player's marked corners could not be forgotten: " + t.getMessage());
        }
    }

    /**
     * The corners after a press on {@code (x, y, z)} in {@code worldId}, from {@code prior} (null for none), for an
     * area at most {@code size} on a side: a first corner when none is held, when both are, or when the held one is in
     * another world; the opposite corner when it fits; else the held first corner kept and {@link Outcome#TOO_WIDE}.
     * Pure.
     */
    @Nonnull
    static Pressed next(@Nullable Corners prior, @Nonnull UUID worldId, int x, int y, int z, int size) {
        if (prior == null || prior.complete() || !worldId.equals(prior.worldId())) {
            return new Pressed(new Corners(worldId, x, y, z, false, x, y, z), Outcome.FIRST);
        }
        if (!ShapeWalks.fits(prior.ax(), prior.az(), x, z, size)) {
            return new Pressed(prior, Outcome.TOO_WIDE);
        }
        return new Pressed(new Corners(worldId, prior.ax(), prior.ay(), prior.az(), true, x, y, z), Outcome.AREA);
    }

    /** Show the player what the press marked: the corners' particle, to them alone, and one line. */
    private static void show(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef player, @Nonnull Pressed pressed, @Nullable String particle, int size) {
        try {
            Corners c = pressed.corners();
            switch (pressed.outcome()) {
                case FIRST:
                    player.sendMessage(Msg.key(PREFIX + "first"));
                    break;
                case AREA:
                    player.sendMessage(Msg.key(PREFIX + "area", (long) (Math.abs(c.ax() - c.bx()) + 1),
                            (long) (Math.abs(c.az() - c.bz()) + 1)));
                    break;
                case TOO_WIDE:
                default:
                    player.sendMessage(Msg.key(PREFIX + "wide", (long) size));
                    break;
            }
            if (particle == null || c == null) {
                return;
            }
            List<Ref<EntityStore>> viewer = List.of(ref);
            if (c.complete()) {
                int top = Math.max(c.ay(), c.by());
                for (int[] corner : new int[][] {{c.ax(), c.az()}, {c.bx(), c.bz()}, {c.ax(), c.bz()},
                        {c.bx(), c.az()}}) {
                    ParticleUtil.spawnParticleEffect(particle, corner[0] + 0.5, top + 1.1, corner[1] + 0.5, viewer,
                            store);
                }
            } else {
                ParticleUtil.spawnParticleEffect(particle, c.ax() + 0.5, c.ay() + 1.1, c.az() + 0.5, viewer, store);
            }
        } catch (Throwable t) {
            SafeLog.fine("[gather] a marked corner could not be shown: " + t.getMessage());
        }
    }
}
