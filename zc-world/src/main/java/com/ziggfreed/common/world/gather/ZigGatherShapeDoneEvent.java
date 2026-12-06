package com.ziggfreed.common.world.gather;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.event.IEvent;
import com.hypixel.hytale.event.IEventDispatcher;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.SafeLog;

/**
 * A gather shape's further blocks finished for a player: a vein mined out, a tree felled, an area dug flat. Fired once
 * per shape per moment, after its last block broke or harvested, and only when it took at least one block beyond the
 * first (a shape that found nothing more, or stopped at its first refused cell, fires none). Synchronous
 * {@code IEvent<Void>} on the shared engine bus, fired on the world's thread only when somebody listens, from the world
 * task the shape ran in, outside any system's tick, so {@link #commandBuffer()} is null there; a listener may read the
 * store straight away, and one doing more than reading hops off the world thread first.
 *
 * @param store         the world's entity store the player is in
 * @param commandBuffer the command buffer in hand when the shape finished, or null (a world task holds none)
 * @param player        the player whose shape it was
 * @param shapeId       the shape's id, as its file names it
 * @param blocks        how many blocks the shape took beyond the first, 1 or more
 * @param origin        the first block's position (the block the player broke or harvested by hand)
 * @param originBlockId the first block's type id, as it stood before the player broke it
 */
public record ZigGatherShapeDoneEvent(@Nonnull Store<EntityStore> store,
                                      @Nullable CommandBuffer<EntityStore> commandBuffer,
                                      @Nonnull Ref<EntityStore> player, @Nonnull String shapeId, int blocks,
                                      @Nonnull Vector3i origin, @Nonnull String originBlockId)
        implements IEvent<Void> {

    public ZigGatherShapeDoneEvent {
        origin = new Vector3i(origin.x, origin.y, origin.z);
    }

    /** Is anybody listening? A no-server JVM (a unit test) is nobody listening. */
    static boolean listening() {
        try {
            HytaleServer server = HytaleServer.get();
            return server != null && server.getEventBus().dispatchFor(ZigGatherShapeDoneEvent.class).hasListener();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Announce {@code event}: a no-op when nothing listens, and never a throw back to the caller. */
    static void fire(@Nonnull ZigGatherShapeDoneEvent event) {
        try {
            IEventDispatcher<ZigGatherShapeDoneEvent, ZigGatherShapeDoneEvent> dispatcher =
                    HytaleServer.get().getEventBus().dispatchFor(ZigGatherShapeDoneEvent.class);
            if (dispatcher.hasListener()) {
                dispatcher.dispatch(event);
            }
        } catch (Throwable t) {
            SafeLog.warn("[gather] failed to fire the gather shape done event: " + t.getMessage());
        }
    }
}
