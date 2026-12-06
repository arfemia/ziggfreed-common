package com.ziggfreed.common.world.cache;

import java.util.UUID;

import javax.annotation.Nonnull;

import org.joml.Vector3i;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.event.IEvent;
import com.hypixel.hytale.event.IEventDispatcher;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.SafeLog;

/**
 * A player dug up a cache of theirs ({@link BuriedCaches}): fired once, as its record goes and just before what it
 * holds is handed over, so a mark pointing to it can come down or a quest can count the find. Synchronous
 * {@code IEvent<Void>} on the shared engine bus, fired on the world's thread only when somebody listens, from a world
 * task outside any system's tick.
 *
 * @param store    the world's entity store
 * @param finder   the player's entity
 * @param player   whose cache it was
 * @param world    the world's uuid
 * @param cell     the cell it lay in
 * @param lootable the loot table it held
 * @param source   what buried it
 */
public record ZigCacheDugEvent(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> finder,
                               @Nonnull UUID player, @Nonnull UUID world, @Nonnull Vector3i cell,
                               @Nonnull String lootable, @Nonnull String source) implements IEvent<Void> {

    public ZigCacheDugEvent {
        cell = new Vector3i(cell.x, cell.y, cell.z);
    }

    /** Announce {@code event}: a no-op when nothing listens, and never a throw back to the caller. */
    static void fire(@Nonnull ZigCacheDugEvent event) {
        try {
            IEventDispatcher<ZigCacheDugEvent, ZigCacheDugEvent> dispatcher =
                    HytaleServer.get().getEventBus().dispatchFor(ZigCacheDugEvent.class);
            if (dispatcher.hasListener()) {
                dispatcher.dispatch(event);
            }
        } catch (Throwable t) {
            SafeLog.warn("[cache] failed to fire the cache dug event: " + t.getMessage());
        }
    }
}
