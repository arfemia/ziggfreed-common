package com.ziggfreed.common.world.cache;

import java.util.UUID;

import javax.annotation.Nonnull;

import org.joml.Vector3i;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.SectionBlockCursor;

/**
 * Digs up a buried cache: a player's break of the cell a cache of theirs lies in, or of a cell touching it, opens it
 * ({@link BuriedCaches#dig}). The engine's break event fires before the block goes and may still be refused (a claim
 * mod, a world rule, a later step's cancel), so the step only notes a break near a cache of the breaker's and looks
 * again in a world task: the cache opens only once the cell no longer holds the block that was broken. Anyone else's
 * break there finds nothing.
 */
@Internal
public final class BuriedCacheDigSystem extends EntityEventSystem<EntityStore, BreakBlockEvent> {

    public BuriedCacheDigSystem() {
        super(BreakBlockEvent.class);
    }

    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return Player.getComponentType();
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> archetypeChunk, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull BreakBlockEvent event) {
        try {
            if (event.isCancelled()) {
                return;
            }
            BlockType type = event.getBlockType();
            Vector3i target = event.getTargetBlock();
            Ref<EntityStore> ref = archetypeChunk.getReferenceTo(index);
            PlayerRef player = store.getComponent(ref, PlayerRef.getComponentType());
            UUID id = player == null ? null : player.getUuid();
            World world = store.getExternalData().getWorld();
            if (type == null || type.getId() == null || target == null || id == null || world == null) {
                return;
            }
            int x = target.x;
            int y = target.y;
            int z = target.z;
            if (!BuriedCaches.touches(world, id, x, y, z)) {
                return;
            }
            int broken = BlockType.getAssetMap().getIndex(type.getId());
            world.execute(() -> afterBreak(store, ref, id, world, broken, x, y, z));
        } catch (Throwable t) {
            SafeLog.fine("[cache] a break near a cache could not be read: " + t.getMessage());
        }
    }

    /** Once the break has landed (the cell no longer holds what was broken), dig the cache up. World task. */
    private static void afterBreak(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull UUID id,
            @Nonnull World world, int broken, int x, int y, int z) {
        try {
            if (!ref.isValid() || SectionBlockCursor.of(world).blockId(x, y, z) == broken) {
                return;
            }
            BuriedCaches.dig(store, ref, id, world, x, y, z);
        } catch (Throwable t) {
            SafeLog.warn("[cache] a cache could not be dug up at " + x + ", " + y + ", " + z + ": " + t.getMessage());
        }
    }
}
