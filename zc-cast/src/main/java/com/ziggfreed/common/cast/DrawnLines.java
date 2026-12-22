package com.ziggfreed.common.cast;

import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector3f;

import com.hypixel.hytale.builtin.beam.AttachedBeam;
import com.hypixel.hytale.builtin.beam.BeamComponent;
import com.hypixel.hytale.builtin.beam.BeamPlugin;
import com.hypixel.hytale.builtin.beam.asset.Beam;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.SafeLog;

/**
 * Draws a straight line between two points for a moment, then takes it away: the visible path of an
 * instant ray, a jump between two targets, a strike from above. The line is one of the game's own
 * {@code Beam} assets (its texture is its look), owned by a model-less entity the engine despawns by
 * itself and never saves.
 *
 * <p>The start is a fixed point. The end is a fixed point ({@link #draw}) or an entity
 * ({@link #drawTo}), which it follows while the line lasts.
 *
 * <p>Call it on the world thread, inside a system tick too: the entity is added through the world's own
 * task queue, never in the middle of a tick. Purely visual and fully guarded: nothing here throws, and
 * a line that cannot be drawn answers {@code false}. The game's Beam module is an optional dependency,
 * so on a server that turned it off every call draws nothing and the log says so once.
 */
public final class DrawnLines {

    /** The answer of the engine's indexed asset maps for an id they do not hold. */
    private static final int UNKNOWN_BEAM = Integer.MIN_VALUE;

    /** Shorter than this there is nothing to see, and the client has no direction to draw along. */
    private static final double MIN_LENGTH = 0.05;

    private static final AtomicBoolean MODULE_OFF_SAID = new AtomicBoolean();

    private DrawnLines() {}

    /**
     * Draws a line between two fixed points.
     *
     * @param beamId  the game {@code Beam} asset to draw with; null or blank draws nothing
     * @param width   how wide the line is, in the engine's beam scale; zero or less draws nothing
     * @param seconds how long the line stays; zero or less draws nothing
     * @return whether a line was handed to the world
     */
    public static boolean draw(@Nonnull Store<EntityStore> store, @Nullable String beamId,
                               @Nonnull Vector3d from, @Nonnull Vector3d to, float width, float seconds) {
        if (from.distance(to) < MIN_LENGTH) {
            return false;
        }
        int beam = beamIndex(beamId, width, seconds);
        if (beam == UNKNOWN_BEAM) {
            return false;
        }
        Vector3d end = new Vector3d(to);
        return spawnSoon(store, from, seconds, null, () -> AttachedBeam.toPosition(beam, width, null, end));
    }

    /**
     * Draws a line from a fixed point to an entity; the end follows the entity while the line lasts.
     *
     * @param targetHeight how far above the target's feet the line ends, in blocks
     * @return whether a line was handed to the world
     * @see #draw
     */
    public static boolean drawTo(@Nonnull Store<EntityStore> store, @Nullable String beamId,
                                 @Nonnull Vector3d from, @Nonnull Ref<EntityStore> target, double targetHeight,
                                 float width, float seconds) {
        if (!target.isValid()) {
            return false;
        }
        int beam = beamIndex(beamId, width, seconds);
        if (beam == UNKNOWN_BEAM) {
            return false;
        }
        Vector3f lift = new Vector3f(0.0f, (float) targetHeight, 0.0f);
        return spawnSoon(store, from, seconds, target,
                () -> AttachedBeam.toEntity(beam, width, null, new Vector3f(), target, null, lift));
    }

    /** The runtime index of a drawable line's beam, or {@link #UNKNOWN_BEAM} when nothing can be drawn. */
    private static int beamIndex(@Nullable String beamId, float width, float seconds) {
        if (beamId == null || beamId.isBlank() || !(width > 0.0f) || !(seconds > 0.0f)) {
            return UNKNOWN_BEAM;
        }
        try {
            BeamPlugin module = BeamPlugin.getInstance();
            if (module == null || module.getBeamComponentType() == null) {
                if (MODULE_OFF_SAID.compareAndSet(false, true)) {
                    SafeLog.warn("[DrawnLines] The game's Hytale:Beam module is off on this server, "
                            + "so no line is drawn");
                }
                return UNKNOWN_BEAM;
            }
            int index = Beam.getAssetMap().getIndex(beamId);
            if (index == UNKNOWN_BEAM) {
                SafeLog.fine("[DrawnLines] Unknown Beam asset '" + beamId + "', no line is drawn");
            }
            return index;
        } catch (Throwable t) {
            SafeLog.fine("[DrawnLines] Reading Beam asset '" + beamId + "' failed", t);
            return UNKNOWN_BEAM;
        }
    }

    /** What the line ends at, built only once the world runs the task. */
    @FunctionalInterface
    private interface BeamEnd {
        @Nonnull
        AttachedBeam build();
    }

    private static boolean spawnSoon(@Nonnull Store<EntityStore> store, @Nonnull Vector3d from, float seconds,
                                     @Nullable Ref<EntityStore> target, @Nonnull BeamEnd end) {
        Vector3d start = new Vector3d(from);
        try {
            World world = store.getExternalData().getWorld();
            world.execute(() -> {
                if (target != null && !target.isValid()) {
                    return;
                }
                try {
                    BeamComponent.spawn(store, start, seconds, end.build());
                } catch (Throwable t) {
                    SafeLog.fine("[DrawnLines] Drawing a line failed", t);
                }
            });
            return true;
        } catch (Throwable t) {
            SafeLog.fine("[DrawnLines] Could not reach the world to draw a line", t);
            return false;
        }
    }
}
