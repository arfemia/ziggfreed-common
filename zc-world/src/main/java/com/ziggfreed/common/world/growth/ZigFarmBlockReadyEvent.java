package com.ziggfreed.common.world.growth;

import java.util.UUID;

import javax.annotation.Nonnull;

import org.joml.Vector3i;

import com.hypixel.hytale.event.IEvent;
import com.hypixel.hytale.server.core.universe.world.World;

/**
 * A farming block a player placed (a crop, a sapling, a fishing trap: whoever the placed-block ledger names as its
 * placer) reached the last stage of its growth, the stage it is harvested or emptied at. Synchronous
 * {@code IEvent<Void>} on the shared engine bus, fired on the world's thread only when somebody listens, once per
 * time the block comes ready (a crop picked and grown again fires again); a wild block, one no player placed, fires
 * none. The engine's own growth, a {@code GrowthSpeed} credit and a growth jump ({@code ZigGrow}) all reach it, since
 * it watches the block's stage, not what moved it. A listener doing more than reading hops off the world tick first.
 *
 * @param world    the world the block stands in
 * @param placerId the player who placed the block
 * @param position the block's position
 * @param blockId  the block type id it shows now (its last stage's block)
 */
public record ZigFarmBlockReadyEvent(@Nonnull World world, @Nonnull UUID placerId, @Nonnull Vector3i position,
                                     @Nonnull String blockId) implements IEvent<Void> {

    public ZigFarmBlockReadyEvent {
        position = new Vector3i(position.x, position.y, position.z);
    }
}
