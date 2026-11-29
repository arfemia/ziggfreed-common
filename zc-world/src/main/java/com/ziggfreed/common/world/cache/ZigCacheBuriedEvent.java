package com.ziggfreed.common.world.cache;

import java.util.UUID;

import javax.annotation.Nonnull;

import org.joml.Vector3i;

import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.event.IEvent;
import com.hypixel.hytale.event.IEventDispatcher;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.SafeLog;

/**
 * A cache was buried for a player ({@link BuriedCaches#bury}): where it lies, so a mark can point the player to it
 * straight away. Synchronous {@code IEvent<Void>} on the shared engine bus, fired on the world's thread only when
 * somebody listens, from inside the payout that buried it: a listener reads, and one doing more hops off the world
 * thread first. Where a player's caches lie later is {@link BuriedCaches#near}.
 *
 * @param store    the world's entity store
 * @param player   whose cache it is
 * @param world    the world's uuid
 * @param cell     the cell it lies in
 * @param lootable the loot table it holds
 * @param source   what buried it
 */
public record ZigCacheBuriedEvent(@Nonnull Store<EntityStore> store, @Nonnull UUID player, @Nonnull UUID world,
                                  @Nonnull Vector3i cell, @Nonnull String lootable, @Nonnull String source)
        implements IEvent<Void> {

    public ZigCacheBuriedEvent {
        cell = new Vector3i(cell.x, cell.y, cell.z);
    }

    /** Announce {@code event}: a no-op when nothing listens, and never a throw back to the caller. */
    static void fire(@Nonnull ZigCacheBuriedEvent event) {
        try {
            IEventDispatcher<ZigCacheBuriedEvent, ZigCacheBuriedEvent> dispatcher =
                    HytaleServer.get().getEventBus().dispatchFor(ZigCacheBuriedEvent.class);
            if (dispatcher.hasListener()) {
                dispatcher.dispatch(event);
            }
        } catch (Throwable t) {
            SafeLog.warn("[cache] failed to fire the cache buried event: " + t.getMessage());
        }
    }
}
