package com.ziggfreed.common.world.temp;

import java.util.Set;

import javax.annotation.Nonnull;

import com.hypixel.hytale.builtin.blockphysics.BlockPhysicsSystems;
import com.hypixel.hytale.builtin.crafting.system.BenchSystems;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.blocktype.component.BlockPhysics;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.record.BlockRecordSection;

/**
 * Keeps a temporary block marked as decoration ({@code BlockPhysics.markDeco}) through the game's own writes to its cell.
 * {@link TempBlocks#place} marks it as it goes down, but the game clears the mark whenever the cell is set again with a
 * block that has a native {@code Support} (a bench's window closing, or a processing bench starting, writes its state,
 * and BlockOperations.setBlock resets the cell's physics value), and the physics would then break the block and drop
 * its item the next time something near it changed (the ground dug out from under it).
 *
 * <p>This system runs EVERY tick, after the game's processing benches (which write a bench's state in the tick) and
 * before the game's block physics ({@code BlockPhysicsSystems.Ticking}) in the same tick, over the chunk sections holding a temporary block's record: it puts the mark back on each recorded block that
 * is still ours and has lost it, by writing the section's own physics value in place (a lock-guarded nibble write, no
 * component added, so it is safe inside the tick). The physics therefore never reads an unmarked temporary block.
 */
final class TempBlockDecoSystem extends EntityTickingSystem<ChunkStore> {

    @Nonnull private final ComponentType<ChunkStore, BlockRecordSection<TempBlock>> recordType;
    @Nonnull private final Query<ChunkStore> query;

    /** Ordered after the game's processing benches (only where that system is registered). */
    private final boolean afterBenches;

    TempBlockDecoSystem(@Nonnull ComponentType<ChunkStore, BlockRecordSection<TempBlock>> recordType,
            boolean afterBenches) {
        this.recordType = recordType;
        this.afterBenches = afterBenches;
        this.query = Query.and(recordType, BlockPhysics.getComponentType(), BlockSection.getComponentType());
    }

    @Nonnull
    @Override
    public Query<ChunkStore> getQuery() {
        return query;
    }

    @Nonnull
    @Override
    public Set<Dependency<ChunkStore>> getDependencies() {
        if (!afterBenches) {
            return Set.of(new SystemDependency<>(Order.BEFORE, BlockPhysicsSystems.Ticking.class));
        }
        return Set.of(new SystemDependency<>(Order.BEFORE, BlockPhysicsSystems.Ticking.class),
                new SystemDependency<>(Order.AFTER, BenchSystems.ProcessingBenchTick.class));
    }

    @Override
    public void tick(float dt, int index, @Nonnull ArchetypeChunk<ChunkStore> archetypeChunk,
            @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> commandBuffer) {
        try {
            BlockRecordSection<TempBlock> records = archetypeChunk.getComponent(index, recordType);
            BlockPhysics physics = archetypeChunk.getComponent(index, BlockPhysics.getComponentType());
            BlockSection blocks = archetypeChunk.getComponent(index, BlockSection.getComponentType());
            if (records == null || physics == null || blocks == null || records.recordCount() == 0) {
                return;
            }
            records.forEachRecord((localX, localY, localZ, record) -> {
                if (!record.hasCell() || record.isSwap() || record.getBlock() == null) {
                    return;
                }
                int x = record.x();
                int y = record.y();
                int z = record.z();
                if (physics.isDeco(x, y, z)) {
                    return;
                }
                BlockType recorded = TempBlocks.recordedType(record);
                int id = blocks.get(x, y, z);
                BlockType type = recorded == null || id == BlockType.EMPTY_ID ? null : BlockType.getAssetMap().getAsset(id);
                // The cell's own type, a bench's state variant included: it is the same block while it is the same item.
                if (type != null && TempBlocks.sameBlock(recorded, type) && TempBlocks.needsSupport(type)) {
                    physics.set(ChunkUtil.indexBlock(x, y, z), BlockPhysics.IS_DECO_VALUE);
                }
            });
        } catch (Throwable t) {
            SafeLog.fine("[temp] a section's decoration marks could not be kept: " + t.getMessage());
        }
    }
}
