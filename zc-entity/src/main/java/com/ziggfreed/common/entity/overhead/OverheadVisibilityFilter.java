package com.ziggfreed.common.entity.overhead;

import java.util.UUID;

import javax.annotation.Nonnull;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.tracker.EntityVisibilityFilter;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.Internal;

/**
 * The per-viewer half of an overhead indicator: the engine's own visibility filter (Update 8's
 * {@link EntityVisibilityFilter}, the shape its hidden-players filter takes) keeps every marker entity
 * out of the view of a player it is not for.
 *
 * <p>The tracker asks a filter only about the entities its query matches, so the query is the
 * engine's {@link Intangible} marker every overhead marker carries (the card and the floating item
 * alike); each asked entity costs one map read against the world's marker table, and a world with no
 * marker standing answers {@link #appliesTo} false, so nothing is asked there at all. The tracker
 * evaluates filters every tick on the world thread, so a viewer's changed state shows on the next tick.
 *
 * <p>Nothing else is needed for the despawn: the engine's send phase compares what a viewer was
 * sent against what they can see, and a marker hidden from them is sent as removed.
 */
@Internal
public final class OverheadVisibilityFilter extends EntityVisibilityFilter {

    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return Intangible.getComponentType();
    }

    @Override
    public boolean appliesTo(@Nonnull ArchetypeChunk<EntityStore> viewerChunk, int viewerIndex,
            @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        if (viewerChunk.getComponent(viewerIndex, PlayerRef.getComponentType()) == null) {
            return false;
        }
        OverheadRegistry registry = registryOf(commandBuffer);
        return registry != null && !registry.hasNoMarkers();
    }

    @Override
    public boolean isHidden(@Nonnull ArchetypeChunk<EntityStore> viewerChunk, int viewerIndex,
            @Nonnull Ref<EntityStore> targetRef, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        OverheadRegistry registry = registryOf(commandBuffer);
        OverheadRegistry.Marker marker = registry == null ? null : registry.markers().get(targetRef);
        if (marker == null) {
            return false;
        }
        PlayerRef playerRef = viewerChunk.getComponent(viewerIndex, PlayerRef.getComponentType());
        UUID viewerId = playerRef == null ? null : playerRef.getUuid();
        if (viewerId == null) {
            return false;
        }
        return !marker.stateKey().equals(marker.host().stateFor(viewerId, System.currentTimeMillis()));
    }

    private static OverheadRegistry registryOf(@Nonnull CommandBuffer<EntityStore> commandBuffer) {
        World world = commandBuffer.getExternalData().getWorld();
        return world == null ? null : OverheadRegistry.peek(world);
    }
}
