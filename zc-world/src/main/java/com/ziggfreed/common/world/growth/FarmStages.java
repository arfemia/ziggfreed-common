package com.ziggfreed.common.world.growth;

import java.time.Instant;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.builtin.adventure.farming.config.stages.BlockStateFarmingStageData;
import com.hypixel.hytale.builtin.adventure.farming.config.stages.BlockTypeFarmingStageData;
import com.hypixel.hytale.builtin.adventure.farming.config.stages.PrefabFarmingStageData;
import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.math.util.HashUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.farming.FarmingData;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.farming.FarmingStageData;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.ziggfreed.common.util.SafeLog;

/**
 * Reading a farming block's growth the way the engine's farming plugin reads it ({@code FarmingUtil.tickFarming}), and
 * moving it the way the engine's own {@code ChangeFarmingStage} interaction does: the stage index is the whole part of
 * the block's {@code GrowthProgress} within its current stage set, a stage is applied through the stage's own
 * {@code apply} (a crop's next look, a sapling's next tree, pasted by the engine), the generation steps once a move,
 * and the block is ticked at once so the engine's own farming tick takes it from there (a last stage with no duration
 * ends its growth, as it does in the engine). Pure over the engine's own types; world thread for anything that writes.
 */
final class FarmStages {

    private FarmStages() {
    }

    /** The block type whose farming data a farming block reads: its prefab stage's remembered block, else the cell's. */
    @Nullable
    static BlockType typeOf(@Nullable FarmingBlock farming, int cellBlockId) {
        String previous = farming == null ? null : farming.getPreviousBlockType();
        return previous != null ? BlockType.getAssetMap().getAsset(previous) : BlockType.getAssetMap().getAsset(cellBlockId);
    }

    /** The stages of a farming block's current set, its starting set for none; null when the type has no farming. */
    @Nullable
    static FarmingStageData[] stagesOf(@Nullable BlockType type, @Nullable String stageSet) {
        FarmingData data = type == null ? null : type.getFarming();
        Map<String, FarmingStageData[]> sets = data == null ? null : data.getStages();
        if (sets == null) {
            return null;
        }
        FarmingStageData[] set = stageSet == null ? null : sets.get(stageSet);
        if (set == null && data.getStartingStageSet() != null) {
            set = sets.get(data.getStartingStageSet());
        }
        return set == null || set.length == 0 ? null : set;
    }

    /** The stage a growth progress stands at, held in the set. */
    static int stageIndex(float progress, int stages) {
        int index = (int) progress;
        return Math.max(0, Math.min(stages - 1, index));
    }

    /** Whether {@code progress} stands at or past the last of {@code stages} stages: ready to pick, or grown. */
    static boolean atLast(float progress, int stages) {
        return stages > 0 && (int) progress >= stages - 1;
    }

    /**
     * The stage a jump lands on from {@code current} in a set of {@code stages}: the last for {@code toLast}, else
     * {@code by} stages on, held in the set. Pure.
     */
    static int target(int current, int stages, int by, boolean toLast) {
        if (stages <= 0) {
            return 0;
        }
        int last = stages - 1;
        int from = Math.max(0, Math.min(last, current));
        if (toLast) {
            return last;
        }
        long to = (long) from + Math.max(0, by);
        return (int) Math.min(last, to);
    }

    /**
     * The seconds of growth a {@code sharePercent} share of the block's current stage is worth, as the engine sizes a
     * stage: its {@code Duration} range at the block's own random draw for this generation; 0 for a stage with no
     * duration (a last stage). Pure over the stage and the draw.
     */
    static double shareSeconds(@Nullable FarmingStageData stage, double draw, double sharePercent) {
        if (stage == null || stage.getDuration() == null || !(sharePercent > 0.0)) {
            return 0.0;
        }
        double min = stage.getDuration().min;
        double max = stage.getDuration().max;
        double duration = min + (max - min) * Math.max(0.0, Math.min(1.0, draw));
        return Math.max(0.0, duration) * Math.min(100.0, sharePercent) / 100.0;
    }

    /** The block a stage shows, where the stage names one (a look by block or by state); null for a tree or a spread. */
    @Nullable
    static String blockOfStage(@Nullable FarmingStageData stage, @Nonnull BlockType base) {
        if (stage instanceof BlockTypeFarmingStageData byBlock) {
            return byBlock.getBlock();
        }
        if (stage instanceof BlockStateFarmingStageData byState && byState.getState() != null) {
            BlockType state = base.getBlockForState(byState.getState());
            return state != null ? state.getId() : null;
        }
        return null;
    }

    /** Whether a stage pastes a tree. */
    static boolean isTree(@Nullable FarmingStageData stage) {
        return stage instanceof PrefabFarmingStageData;
    }

    /** The game time of {@code world}, or null when it cannot be read. */
    @Nullable
    static Instant now(@Nullable World world) {
        try {
            WorldTimeResource time = world == null ? null
                    : world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType());
            return time == null ? null : time.getGameTime();
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Credit {@code seconds} of growth to the farming block at the cell: its last growth tick moves back by that much
     * and it is ticked now, so the engine's own farming tick grows it through every stage rule and modifier it
     * applies. False when there is no growing farming block there or nothing to credit. World thread.
     */
    static boolean credit(@Nonnull World world, int x, int y, int z, double seconds) {
        if (!(seconds > 0.0)) {
            return false;
        }
        try {
            Store<ChunkStore> chunks = world.getChunkStore().getStore();
            Ref<ChunkStore> section = world.getChunkStore().getChunkSectionReferenceAtBlock(x, y, z);
            if (section == null || !section.isValid()) {
                return false;
            }
            Ref<ChunkStore> block = BlockModule.getBlockEntity(chunks, section, x, y, z);
            FarmingBlock farming = block == null ? null : chunks.getComponent(block, FarmingBlock.getComponentType());
            BlockSection blocks = chunks.getComponent(section, BlockSection.getComponentType());
            Instant now = now(world);
            if (farming == null || blocks == null || now == null || farming.getLastTickGameTime() == null) {
                return false;
            }
            FarmingStageData[] stages = stagesOf(typeOf(farming, blocks.get(x, y, z)), farming.getCurrentStageSet());
            if (stages == null || atLast(farming.getGrowthProgress(), stages.length)) {
                return false;
            }
            farming.setLastTickGameTime(farming.getLastTickGameTime().minusNanos((long) (seconds * 1_000_000_000L)));
            BlockModule.BlockStateInfo info = chunks.getComponent(block, BlockModule.BlockStateInfo.getComponentType());
            if (info != null) {
                info.markNeedsSaving();
            }
            blocks.scheduleTick(ChunkUtil.indexBlock(x, y, z), now);
            return true;
        } catch (Throwable t) {
            SafeLog.fine("[growth] growth could not be credited at (" + x + ", " + y + ", " + z + "): " + t.getMessage());
            return false;
        }
    }

    /**
     * Credit a {@code sharePercent} share of the current stage's growth to the farming block at the cell
     * ({@link #shareSeconds}, at the block's own draw for its generation, the engine's {@code HashUtil.random}).
     */
    static boolean creditShare(@Nonnull World world, int x, int y, int z, double sharePercent) {
        try {
            Store<ChunkStore> chunks = world.getChunkStore().getStore();
            Ref<ChunkStore> section = world.getChunkStore().getChunkSectionReferenceAtBlock(x, y, z);
            Ref<ChunkStore> block = section == null ? null : BlockModule.getBlockEntity(chunks, section, x, y, z);
            FarmingBlock farming = block == null ? null : chunks.getComponent(block, FarmingBlock.getComponentType());
            BlockSection blocks = section == null ? null : chunks.getComponent(section, BlockSection.getComponentType());
            if (farming == null || blocks == null) {
                return false;
            }
            FarmingStageData[] stages = stagesOf(typeOf(farming, blocks.get(x, y, z)), farming.getCurrentStageSet());
            if (stages == null) {
                return false;
            }
            FarmingStageData stage = stages[stageIndex(farming.getGrowthProgress(), stages.length)];
            double draw = HashUtil.random(farming.getGeneration(), x, y, z);
            return credit(world, x, y, z, shareSeconds(stage, draw, sharePercent));
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Move the farming block at the cell to stage {@code to} of its current set (or its starting set), as the engine's
     * {@code ChangeFarmingStage} does: the farming entity made when the block keeps none, progress set, generation
     * stepped, the stage applied from the one it stood at, and the block ticked now. The block at the cell must be a
     * farming block; answers the stage it landed on, or -1 when nothing moved. World thread, outside any chunk-store
     * system's tick.
     */
    static int jump(@Nonnull World world, int x, int y, int z, int by, boolean toLast) {
        try {
            Store<ChunkStore> chunks = world.getChunkStore().getStore();
            Ref<ChunkStore> section = world.getChunkStore().getChunkSectionReferenceAtBlock(x, y, z);
            if (section == null || !section.isValid()) {
                return -1;
            }
            BlockSection blocks = chunks.getComponent(section, BlockSection.getComponentType());
            BlockComponentSection components = chunks.getComponent(section, BlockComponentSection.getComponentType());
            Instant now = now(world);
            if (blocks == null || components == null || now == null) {
                return -1;
            }
            Ref<ChunkStore> block = BlockModule.getBlockEntity(chunks, section, x, y, z);
            FarmingBlock farming = block == null ? null : chunks.getComponent(block, FarmingBlock.getComponentType());
            BlockType type = typeOf(farming, blocks.get(x, y, z));
            FarmingData data = type == null ? null : type.getFarming();
            if (data == null || data.getStages() == null) {
                return -1;
            }
            String set = farming != null ? farming.getCurrentStageSet() : data.getStartingStageSet();
            FarmingStageData[] stages = stagesOf(type, set);
            if (stages == null) {
                return -1;
            }
            int current = farming != null ? stageIndex(farming.getGrowthProgress(), stages.length) : stages.length - 1;
            if (farming == null) {
                // A block whose farming entity is gone has finished its growth (the engine removes it at the end):
                // there is no stage to jump to.
                return -1;
            }
            int to = target(current, stages.length, by, toLast);
            if (to <= current) {
                return -1;
            }
            FarmingStageData previous = stages[current];
            farming.setCurrentStageSet(set);
            farming.setGrowthProgress(to);
            farming.setExecutions(0);
            farming.setGeneration(farming.getGeneration() + 1);
            farming.setLastTickGameTime(now);
            int index = ChunkUtil.indexBlock(x, y, z);
            components.markBlockNeedsSaving(index);
            blocks.scheduleTick(index, now);
            stages[to].apply(chunks, section, block, ChunkUtil.localCoordinate(x), ChunkUtil.localCoordinate(y),
                    ChunkUtil.localCoordinate(z), previous);
            blocks.setTicking(x, y, z, true);
            return to;
        } catch (Throwable t) {
            SafeLog.fine("[growth] a farming block at (" + x + ", " + y + ", " + z + ") could not be grown: "
                    + t.getMessage());
            return -1;
        }
    }

    /**
     * Put a farming block back at stage {@code stage} of the stage set {@code set} (its starting set when null), as the
     * engine's {@code ChangeFarmingStage} with {@code Stage} and {@code StageSet} does for a bait (the farming entity
     * made where the block keeps none). False when the block is no farming block or the set is unknown. World thread.
     */
    static boolean setStage(@Nonnull World world, int x, int y, int z, @Nullable String set, int stage) {
        try {
            Store<ChunkStore> chunks = world.getChunkStore().getStore();
            Ref<ChunkStore> section = world.getChunkStore().getChunkSectionReferenceAtBlock(x, y, z);
            if (section == null || !section.isValid()) {
                return false;
            }
            BlockSection blocks = chunks.getComponent(section, BlockSection.getComponentType());
            BlockComponentSection components = chunks.getComponent(section, BlockComponentSection.getComponentType());
            Instant now = now(world);
            if (blocks == null || components == null || now == null) {
                return false;
            }
            BlockType type = BlockType.getAssetMap().getAsset(blocks.get(x, y, z));
            FarmingData data = type == null ? null : type.getFarming();
            String setName = set != null ? set : data == null ? null : data.getStartingStageSet();
            FarmingStageData[] stages = data == null || data.getStages() == null || setName == null ? null
                    : data.getStages().get(setName);
            if (stages == null || stages.length == 0) {
                return false;
            }
            int to = Math.max(0, Math.min(stages.length - 1, stage));
            int index = ChunkUtil.indexBlock(x, y, z);
            Ref<ChunkStore> block = BlockModule.getBlockEntity(chunks, section, x, y, z);
            FarmingBlock farming;
            if (block == null) {
                Holder<ChunkStore> holder = ChunkStore.REGISTRY.newHolder();
                holder.putComponent(BlockModule.BlockStateInfo.getComponentType(),
                        new BlockModule.BlockStateInfo(index, section));
                farming = new FarmingBlock();
                farming.setLastTickGameTime(now);
                farming.setCurrentStageSet(setName);
                farming.setGrowthProgress(Math.max(0, stages.length - 2));
                holder.addComponent(FarmingBlock.getComponentType(), farming);
                block = chunks.addEntity(holder, AddReason.SPAWN);
                if (block == null) {
                    return false;
                }
            } else {
                farming = chunks.getComponent(block, FarmingBlock.getComponentType());
                if (farming == null) {
                    farming = new FarmingBlock();
                    farming.setLastTickGameTime(now);
                    chunks.putComponent(block, FarmingBlock.getComponentType(), farming);
                }
            }
            FarmingStageData[] was = data.getStages().get(farming.getCurrentStageSet());
            int wasIndex = (int) farming.getGrowthProgress();
            FarmingStageData previous = was != null && wasIndex >= 0 && wasIndex < was.length ? was[wasIndex] : null;
            farming.setCurrentStageSet(setName);
            farming.setGrowthProgress(to);
            farming.setExecutions(0);
            farming.setGeneration(farming.getGeneration() + 1);
            farming.setLastTickGameTime(now);
            components.markBlockNeedsSaving(index);
            blocks.scheduleTick(index, now);
            stages[to].apply(chunks, section, block, ChunkUtil.localCoordinate(x), ChunkUtil.localCoordinate(y),
                    ChunkUtil.localCoordinate(z), previous);
            blocks.setTicking(x, y, z, true);
            return true;
        } catch (Throwable t) {
            SafeLog.fine("[growth] a farming block at (" + x + ", " + y + ", " + z + ") could not be set: "
                    + t.getMessage());
            return false;
        }
    }
}
