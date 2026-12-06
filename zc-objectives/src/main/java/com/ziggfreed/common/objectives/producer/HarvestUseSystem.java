package com.ziggfreed.common.objectives.producer;

import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.SafeLog;

/**
 * Notes the block a player is about to use ({@code UseBlockEvent.Pre}, the engine's own, fired before its
 * {@code HarvestCrop} interaction runs and by a harvest gather shape before each further harvest) for the harvest moment
 * that follows ({@link HarvestWatch#note}): a farming block's harvest gives its stacks through the engine's pickup
 * event, which names no block. Only a block whose gathering names a harvest is noted. It only listens: nothing is
 * cancelled or produced here, so no other system on the event is displaced.
 */
public final class HarvestUseSystem extends EntityEventSystem<EntityStore, UseBlockEvent.Pre> {

    public HarvestUseSystem() {
        super(UseBlockEvent.Pre.class);
    }

    @Nullable
    @Override
    public Query<EntityStore> getQuery() {
        return PlayerRef.getComponentType();
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> archetypeChunk, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull UseBlockEvent.Pre event) {
        try {
            if (event.isCancelled()) {
                return;
            }
            Ref<EntityStore> ref = archetypeChunk.getReferenceTo(index);
            PlayerRef player = store.getComponent(ref, PlayerRef.getComponentType());
            World world = store.getExternalData().getWorld();
            UUID worldId = world == null ? null : world.getWorldConfig().getUuid();
            HarvestWatch.note(player == null ? null : player.getUuid(), worldId, event.getBlockType(),
                    event.getTargetBlock());
        } catch (Throwable t) {
            SafeLog.fine("[harvest] a block use could not be noted: " + t.getMessage());
        }
    }
}
