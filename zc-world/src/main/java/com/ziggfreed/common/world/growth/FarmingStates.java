package com.ziggfreed.common.world.growth;

import javax.annotation.Nonnull;

import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.farming.FarmingStageData;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.ziggfreed.common.util.Internal;

/**
 * Where a farming block stands in its growth, read the way the engine's farming plugin and {@link FarmStages} read it:
 * a block is still growing while the engine keeps a farming entity for it that has stages to go; when growth ends at a
 * last stage the engine removes that entity (a crop ripe to pick, a trap full, a tree grown). A block that never had
 * a farming entity (a wild plant) is no farming block and so reads as finished. World thread; never throws.
 */
@Internal
public final class FarmingStates {

    private FarmingStates() {
    }

    /**
     * Is the block at the world cell a farming block that still has stages to grow through (a sapling, a crop not yet
     * ripe)? False for a ripe or grown block, for any block that is no farming block, for an unloaded cell and when
     * anything cannot be read.
     */
    public static boolean growing(@Nonnull World world, int x, int y, int z) {
        try {
            Store<ChunkStore> chunks = world.getChunkStore().getStore();
            Ref<ChunkStore> section = world.getChunkStore().getChunkSectionReferenceAtBlock(x, y, z);
            if (section == null || !section.isValid()) {
                return false;
            }
            Ref<ChunkStore> block = BlockModule.getBlockEntity(chunks, section, x, y, z);
            FarmingBlock farming = block == null ? null : chunks.getComponent(block, FarmingBlock.getComponentType());
            BlockSection blocks = chunks.getComponent(section, BlockSection.getComponentType());
            if (farming == null || blocks == null) {
                return false;
            }
            FarmingStageData[] stages = FarmStages.stagesOf(FarmStages.typeOf(farming, blocks.get(x, y, z)),
                    farming.getCurrentStageSet());
            return stages != null && !FarmStages.atLast(farming.getGrowthProgress(), stages.length);
        } catch (Throwable t) {
            return false;
        }
    }
}
