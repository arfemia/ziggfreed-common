package com.ziggfreed.common.world.gather;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.protocol.InteractionChainData;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.InteractionChain;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.event.InteractionChainStartEvent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.world.PlaceProbe;
import com.ziggfreed.common.cast.WorldTasks;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.SectionBlockCursor;

/**
 * The gather shapes that start on a press or a placement rather than a break or a harvest:
 *
 * <ul>
 *   <li>{@link Uses}: a player's own chain on a block (its target block, the chain's own data), a {@code Secondary} or
 *       a {@code Use} press: the {@code Use} shapes asked with the block as it stands ({@link GatherShapes#useShapesFor}),
 *       then, once the chain has had time to change it ({@value #USE_SETTLE_MS} ms, the hoe's till runs in under a
 *       quarter second), run in a world task on the block it became ({@link GatherShapes#runUses}); a press that changed
 *       nothing starts nothing. The same press marks a corner for a {@code Mark} shape ({@link ShapeMarks#press}).</li>
 *   <li>{@link Places}: a player's placement: the {@code Place} shapes it starts ({@link GatherShapes#placeShapesFor}),
 *       run in a world task once the engine has placed it ({@link GatherShapes#runPlaces}), never on a shape's own
 *       placement ({@link GatherShapes#filling}).</li>
 * </ul>
 */
public final class ShapeUseSystems {

    /** How long after a press its block change is read, in milliseconds. */
    static final long USE_SETTLE_MS = 350L;

    private ShapeUseSystems() {
    }

    /** A press on a block: the use shapes' till and the marked shapes' corners. */
    public static final class Uses extends EntityEventSystem<EntityStore, InteractionChainStartEvent> {

        public Uses() {
            super(InteractionChainStartEvent.class);
        }

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return Player.getComponentType();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull InteractionChainStartEvent event) {
            try {
                GatherShapeConfig config = GatherShapeConfig.getInstance();
                if (event.isCancelled() || (config.useShapes().isEmpty() && config.markedShapes().isEmpty())) {
                    return;
                }
                InteractionType type = event.getType();
                if (type != InteractionType.Secondary && type != InteractionType.Use) {
                    return;
                }
                Vector3i pos = targetOf(event.getChain());
                World world = store.getExternalData().getWorld();
                if (pos == null || world == null) {
                    return;
                }
                int beforeIndex = SectionBlockCursor.of(world).blockId(pos.x, pos.y, pos.z);
                BlockType before = beforeIndex == BlockType.EMPTY_ID ? null
                        : BlockType.getAssetMap().getAsset(beforeIndex);
                if (before == null) {
                    return;
                }
                String beforeId = before.getId();
                Ref<EntityStore> ref = chunk.getReferenceTo(index);
                if (!config.markedShapes().isEmpty()) {
                    world.execute(() -> ShapeMarks.press(store, ref, beforeId, pos.x, pos.y, pos.z));
                }
                List<GatherShapeAsset> shapes = config.useShapes().isEmpty() ? List.of()
                        : GatherShapes.useShapesFor(store, ref, beforeId, pos);
                if (shapes.isEmpty()) {
                    return;
                }
                WorldTasks.later(ref, USE_SETTLE_MS, later -> {
                    World now = later.getExternalData().getWorld();
                    int after = now == null ? beforeIndex : SectionBlockCursor.of(now).blockId(pos.x, pos.y, pos.z);
                    if (after != beforeIndex && after != BlockType.EMPTY_ID) {
                        GatherShapes.runUses(later, ref, beforeId, after, pos, type, shapes);
                    }
                });
            } catch (Throwable t) {
                SafeLog.fine("[gather] a press's gather shapes could not be asked: " + t.getMessage());
            }
        }

        /** The block a chain is aimed at, off its own data, or null for none. */
        @Nullable
        private static Vector3i targetOf(@Nullable InteractionChain chain) {
            InteractionChainData data = chain == null ? null : chain.getChainData();
            BlockPosition at = data == null ? null : data.blockPosition;
            return at == null ? null : new Vector3i(at.x, at.y, at.z);
        }
    }

    /** A placement: the place shapes' fill. */
    public static final class Places extends EntityEventSystem<EntityStore, PlaceBlockEvent> {

        public Places() {
            super(PlaceBlockEvent.class);
        }

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return Player.getComponentType();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull PlaceBlockEvent event) {
        if (PlaceProbe.active()) {
            // A probe asks a claim mod a question and places nothing: no mark, no count, no payment.
            return;
        }
            try {
                if (event.isCancelled() || GatherShapes.filling()
                        || GatherShapeConfig.getInstance().placeShapes().isEmpty()) {
                    return;
                }
                ItemStack held = event.getItemInHand();
                Vector3i target = event.getTargetBlock();
                World world = store.getExternalData().getWorld();
                if (held == null || held.isEmpty() || held.getItem() == null || target == null || world == null) {
                    return;
                }
                String itemId = held.getItemId();
                String blockId = held.getItem().getBlockId();
                if (blockId == null || blockId.isBlank()) {
                    return;
                }
                Ref<EntityStore> ref = chunk.getReferenceTo(index);
                Vector3i origin = new Vector3i(target.x, target.y, target.z);
                List<GatherShapeAsset> shapes = GatherShapes.placeShapesFor(store, ref, blockId, origin, held);
                if (!shapes.isEmpty()) {
                    world.execute(() -> GatherShapes.runPlaces(store, ref, itemId, origin, shapes));
                }
            } catch (Throwable t) {
                SafeLog.fine("[gather] a placement's gather shapes could not be asked: " + t.getMessage());
            }
        }
    }
}
