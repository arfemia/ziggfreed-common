package com.ziggfreed.common.world;

import javax.annotation.Nonnull;

import org.joml.Vector3i;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.Internal;

/**
 * The family's one way to ASK a claim mod "may this player place a block here?" without placing one. The engine offers
 * no query flag on its place event, so the question is the ordinary event (a claim mod hears the same event a player's
 * placement fires, which is the point) fired empty-handed inside {@link #ask}, which marks the calling thread while the
 * event runs. Every listener of the family that WRITES, COUNTS or PAYS on a place event returns at once while
 * {@link #active()} holds: the thrift step (which would clear a spared mark on the cell), the placed-block recorder and
 * the objective producer (nothing placed, nothing counted), the build rules, the gather shapes, the growth marks and the
 * temporary-block step that forgets a record. A rule that REFUSES (the world's block rules) still answers a probe, so a
 * refused cell stays refused.
 *
 * <p>It cannot leak: the mark is a thread-local depth, raised and lowered in one {@code try/finally} around the
 * synchronous {@code invoke}, so it is never set on another thread, never outlives the call, and a nested probe stays
 * marked until the outer one ends.
 */
@Internal
public final class PlaceProbe {

    private static final ThreadLocal<int[]> DEPTH = ThreadLocal.withInitial(() -> new int[1]);

    private PlaceProbe() {
    }

    /** Is a probe's place event being heard on this thread now? Listeners that write, count or pay return when so. */
    public static boolean active() {
        return DEPTH.get()[0] > 0;
    }

    /**
     * Fire an empty-handed place event for {@code cell} as {@code placer} and answer whether anything cancelled it.
     * World thread, outside any system's tick, as the engine's own place path is.
     */
    public static boolean refused(@Nonnull ComponentAccessor<EntityStore> entities, @Nonnull Ref<EntityStore> placer,
            @Nonnull Vector3i cell, @Nonnull RotationTuple rotation) {
        // Update 8 names the chunk grid a place lands in; a probe asks about the world's own grid.
        PlaceBlockEvent probe = new PlaceBlockEvent(entities.getExternalData().getWorld().getChunkStore(), null, cell,
                rotation);
        int[] depth = DEPTH.get();
        depth[0]++;
        try {
            entities.invoke(placer, probe);
        } finally {
            depth[0]--;
        }
        return probe.isCancelled();
    }
}
