package com.ziggfreed.common.world.gather;

import java.util.Set;
import java.util.UUID;

import javax.annotation.Nonnull;

import org.joml.Vector3i;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.RootDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.placed.PlacedBlockLedger;

/**
 * A player's hand break that a drop shape starts on ({@link ShapeDrops#planFor}: a {@code Drop} swap, or a {@code Bag}
 * the block is in reach of) or that a registered {@link DropReceivers.Receiver} wants is refused before anything else hears it (this step runs first, as the spared block's
 * does) and broken again in a world task through the engine's own break with the player and no drop
 * ({@link ShapeDrops#rebreak}): that break fires the event afresh, so every listener (a claim mod, a block-break
 * reward, a gather shape starting) hears one break, and only the drop is the shape's, swapped or bagged. A break a shape
 * makes ({@link ShapedBreaks#active}), the rewrite's own break ({@link ShapeDrops#rewriting}) and a spared block (its
 * own step drops nothing for it) pass untouched.
 */
public final class ShapeDropSystem extends EntityEventSystem<EntityStore, BreakBlockEvent> {

    private static final Set<Dependency<EntityStore>> DEPENDENCIES = RootDependency.firstSet();

    public ShapeDropSystem() {
        super(BreakBlockEvent.class);
    }

    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return Player.getComponentType();
    }

    @Nonnull
    @Override
    public Set<Dependency<EntityStore>> getDependencies() {
        return DEPENDENCIES;
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> archetypeChunk, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull BreakBlockEvent event) {
        try {
            if (event.isCancelled() || ShapedBreaks.active() || ShapeDrops.rewriting()
                    || (GatherShapeConfig.getInstance().dropShapes().isEmpty() && DropReceivers.isEmpty())) {
                return;
            }
            BlockType type = event.getBlockType();
            Vector3i target = event.getTargetBlock();
            World world = store.getExternalData().getWorld();
            String blockId = type == null ? null : type.getId();
            if (blockId == null || blockId.isBlank() || "Empty".equals(blockId) || target == null || world == null) {
                return;
            }
            Ref<EntityStore> ref = archetypeChunk.getReferenceTo(index);
            PlayerRef player = store.getComponent(ref, PlayerRef.getComponentType());
            UUID worldId = player == null ? null : player.getWorldUuid();
            if (worldId != null && PlacedBlockLedger.getInstance().isSpared(worldId, target.x, target.y, target.z,
                    type)) {
                return;
            }
            Vector3i pos = new Vector3i(target.x, target.y, target.z);
            ShapeDrops.Plan plan = ShapeDrops.planFor(store, ref, blockId, pos, event.getItemInHand());
            if (plan == null) {
                return;
            }
            event.setCancelled(true);
            world.execute(() -> ShapeDrops.rebreak(store, ref, blockId, pos, plan));
        } catch (Throwable t) {
            SafeLog.fine("[gather] a drop shape's break could not be read: " + t.getMessage());
        }
    }
}
