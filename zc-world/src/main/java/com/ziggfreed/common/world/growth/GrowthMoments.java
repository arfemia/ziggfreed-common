package com.ziggfreed.common.world.growth;

import java.util.UUID;

import javax.annotation.Nonnull;

import org.joml.Vector3i;

import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.farming.FarmingStageData;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.world.PlaceProbe;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.placed.PlacedBlockLedger;

/**
 * The player moments the growth pieces remember, each a read of the engine's own event that changes nothing about it:
 * a break notes what stood in the cell ({@link JustBroken}); a harvest of a farming block notes it too and, for a wild
 * plant nobody placed, marks its picker on the cell once the harvest has landed (its regrowth then runs sooner for them,
 * {@link FarmGrowthWatch}); a placement into a cell forgets the cell's growth marks once it lands, so a new sapling or
 * crop starts fresh.
 */
final class GrowthMoments {

    private GrowthMoments() {
    }

    /** A player's break: what stood in the cell is remembered a few seconds. */
    static final class Broke extends EntityEventSystem<EntityStore, BreakBlockEvent> {

        Broke() {
            super(BreakBlockEvent.class);
        }

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return PlayerRef.getComponentType();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> archetypeChunk,
                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer,
                @Nonnull BreakBlockEvent event) {
            try {
                if (event.isCancelled() || event.getBlockType() == null || event.getTargetBlock() == null) {
                    return;
                }
                World world = store.getExternalData().getWorld();
                Vector3i at = event.getTargetBlock();
                if (world != null) {
                    JustBroken.note(world.getWorldConfig().getUuid(), at.x, at.y, at.z, event.getBlockType().getId());
                }
            } catch (Throwable t) {
                SafeLog.fine("[growth] a break could not be noted: " + t.getMessage());
            }
        }
    }

    /** A player's harvest of a farming block: noted, and a wild plant's picker marked once the harvest landed. */
    static final class Picked extends EntityEventSystem<EntityStore, UseBlockEvent.Post> {

        Picked() {
            super(UseBlockEvent.Post.class);
        }

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return PlayerRef.getComponentType();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> archetypeChunk,
                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer,
                @Nonnull UseBlockEvent.Post event) {
            try {
                BlockType type = event.getBlockType();
                Vector3i at = event.getTargetBlock();
                World world = store.getExternalData().getWorld();
                PlayerRef player = archetypeChunk.getComponent(index, PlayerRef.getComponentType());
                if (type == null || type.getFarming() == null || at == null || world == null || player == null) {
                    return;
                }
                UUID worldId = world.getWorldConfig().getUuid();
                JustBroken.note(worldId, at.x, at.y, at.z, type.getId());
                UUID picker = player.getUuid();
                int x = at.x;
                int y = at.y;
                int z = at.z;
                world.execute(() -> markPicked(world, worldId, x, y, z, picker));
            } catch (Throwable t) {
                SafeLog.fine("[growth] a harvest could not be noted: " + t.getMessage());
            }
        }

        /**
         * Mark the picker on a wild plant the harvest left growing again (a farming block nobody placed, no longer at
         * its last stage); a placed plant or one the harvest took away is left alone.
         */
        private static void markPicked(@Nonnull World world, @Nonnull UUID worldId, int x, int y, int z,
                @Nonnull UUID picker) {
            try {
                if (PlacedBlockLedger.getInstance().wasPlaced(worldId, x, y, z)) {
                    return;
                }
                Store<ChunkStore> chunks = world.getChunkStore().getStore();
                Ref<ChunkStore> section = world.getChunkStore().getChunkSectionReferenceAtBlock(x, y, z);
                Ref<ChunkStore> block = section == null ? null : BlockModule.getBlockEntity(chunks, section, x, y, z);
                FarmingBlock farming = block == null ? null : chunks.getComponent(block, FarmingBlock.getComponentType());
                BlockSection blocks = section == null ? null : chunks.getComponent(section, BlockSection.getComponentType());
                if (farming == null || blocks == null) {
                    return;
                }
                FarmingStageData[] stages = FarmStages.stagesOf(FarmStages.typeOf(farming, blocks.get(x, y, z)),
                        farming.getCurrentStageSet());
                if (stages == null || FarmStages.atLast(farming.getGrowthProgress(), stages.length)) {
                    return;
                }
                long now = System.currentTimeMillis();
                GrowthMarks.write(chunks, section, x, y, z, mark -> mark.setPicked(picker.toString(), now));
            } catch (Throwable t) {
                SafeLog.fine("[growth] a wild plant's picker could not be marked: " + t.getMessage());
            }
        }
    }

    /** A player's placement: once it lands, the cell's growth marks are forgotten. */
    static final class Placed extends EntityEventSystem<EntityStore, PlaceBlockEvent> {

        Placed() {
            super(PlaceBlockEvent.class);
        }

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return PlayerRef.getComponentType();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> archetypeChunk,
                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer,
                @Nonnull PlaceBlockEvent event) {
        if (PlaceProbe.active()) {
            // A probe asks a claim mod a question and places nothing: no mark, no count, no payment.
            return;
        }
            try {
                Vector3i at = event.getTargetBlock();
                World world = store.getExternalData().getWorld();
                if (event.isCancelled() || at == null || world == null || !GrowthMarks.has(world, at.x, at.y, at.z)) {
                    return;
                }
                int x = at.x;
                int y = at.y;
                int z = at.z;
                world.execute(() -> GrowthMarks.write(world, x, y, z, mark -> {
                    mark.clearGrown();
                    mark.clearSpent();
                    mark.clearPicked();
                }));
            } catch (Throwable t) {
                SafeLog.fine("[growth] a placement's cell could not be cleared: " + t.getMessage());
            }
        }
    }
}
