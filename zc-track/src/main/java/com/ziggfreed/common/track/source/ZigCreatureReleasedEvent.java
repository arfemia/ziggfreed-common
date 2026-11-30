package com.ziggfreed.common.track.source;

import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.event.IEvent;
import com.hypixel.hytale.event.IEventDispatcher;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.ziggfreed.common.util.SafeLog;

/**
 * A player set free a creature an item stands up, in one of two ways. Either it came into the world: a spawn egg
 * hatched, a live fish placed ({@link ItemSpawnedMobs}: a chain the player started holding an item that stands a
 * creature up, and a creature the engine spawned at that spot within a moment). Or it was let go with no body: one of
 * the item taken from the player's hand by a proc's {@code TakeHeld} with {@code Release}, its role read off the item's
 * own spawn step, where no creature is born ({@code creatureId} null). Synchronous {@code IEvent<Void>} on the shared
 * engine bus, fired on the world's thread (a moment after the birth, or once the item is taken), only when somebody
 * listens, once per creature. A listener doing more than reading hops off the world tick first.
 *
 * @param world      the world the player stands in
 * @param playerId   the player who used the item
 * @param creatureId the creature's own id, or null when it was let go with no body
 * @param roleId     the creature's role ({@code Bluegill}), empty when the engine named none
 * @param itemId     the item the player held, or null when it was not read
 * @param position   where the creature stood up, or where the player let it go
 */
public record ZigCreatureReleasedEvent(@Nonnull World world, @Nonnull UUID playerId, @Nullable UUID creatureId,
                                       @Nonnull String roleId, @Nullable String itemId,
                                       @Nonnull Vector3d position) implements IEvent<Void> {

    public ZigCreatureReleasedEvent {
        position = new Vector3d(position.x, position.y, position.z);
    }

    /** Fire {@code event} when anything listens, on the world's thread. Never throws. */
    public static void fire(@Nonnull ZigCreatureReleasedEvent event) {
        try {
            IEventDispatcher<ZigCreatureReleasedEvent, ZigCreatureReleasedEvent> dispatcher =
                    HytaleServer.get().getEventBus().dispatchFor(ZigCreatureReleasedEvent.class);
            if (dispatcher.hasListener()) {
                dispatcher.dispatch(event);
            }
        } catch (Throwable t) {
            SafeLog.warn("[track] failed to fire the creature released event: " + t.getMessage());
        }
    }
}
