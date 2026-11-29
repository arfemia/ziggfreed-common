package com.ziggfreed.common.world.growth;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.event.IEventDispatcher;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.farming.FarmingStageData;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorRegistry;
import com.ziggfreed.common.factor.HytaleFactors;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.stats.CeilingTags;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.gather.GrowthSpeedSystem;
import com.ziggfreed.common.world.placed.PlacedBlockLedger;

/**
 * What a farming block's growth does beyond the engine's own, read off the engine's farming entities on the chunk
 * store (a server without the farming module registers neither, {@link GrowthBootstrap}):
 *
 * <ul>
 *   <li>{@link Ready}: the engine removes a farming block's farming entity when its growth ends at a last stage with no
 *       duration (a crop ripe to pick, a trap full, a tree grown). Seen as that removal, with the block still standing
 *       at its last stage: the placer, where the placed-block ledger names one, hears
 *       {@link ZigFarmBlockReadyEvent} on the world thread once the engine's tick is done; a grown tree's logs are
 *       marked for its planter ({@link GrownTrees}); a wild plant's picker mark is spent. A break, an unload or a block
 *       short of its last stage fires nothing.</li>
 *   <li>{@link Tick}: every {@value #INTERVAL_SEC} seconds, a planted sapling that moved into a tree stage since the
 *       last look has its tree's logs marked for its planter, and a wild plant a player picked has the share of the
 *       game time that passed its {@link RegrowthAsset} rules give that picker credited to its growth clock (the
 *       engine's own regrowth, sooner), as {@code GrowthSpeed} does for a planter.</li>
 * </ul>
 */
final class FarmGrowthWatch {

    /** How often the tick looks, in seconds of server time. */
    static final float INTERVAL_SEC = 5.0f;

    private static final FactorRegistry FACTORS = factors();

    private FarmGrowthWatch() {
    }

    private static FactorRegistry factors() {
        FactorRegistry registry = new FactorRegistry("regrowth");
        HytaleFactors.registerInto(registry, "ziggfreedcommon");
        return registry;
    }

    /** A farming block's end of growth, seen as the engine removing its farming entity. */
    static final class Ready extends RefSystem<ChunkStore> {

        @Nonnull private final ComponentType<ChunkStore, FarmingBlock> farmingType;
        @Nonnull private final ComponentType<ChunkStore, BlockModule.BlockStateInfo> stateType;
        @Nonnull private final Query<ChunkStore> query;

        Ready(@Nonnull ComponentType<ChunkStore, FarmingBlock> farmingType,
                @Nonnull ComponentType<ChunkStore, BlockModule.BlockStateInfo> stateType) {
            this.farmingType = farmingType;
            this.stateType = stateType;
            this.query = Query.and(farmingType, stateType);
        }

        @Nonnull
        @Override
        public Query<ChunkStore> getQuery() {
            return query;
        }

        @Override
        public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason,
                @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> commandBuffer) {
            // Nothing: a farming block starting out is no moment here.
        }

        @Override
        public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
                @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> commandBuffer) {
            if (reason != RemoveReason.REMOVE) {
                return;
            }
            try {
                FarmingBlock farming = commandBuffer.getComponent(ref, farmingType);
                BlockModule.BlockStateInfo state = commandBuffer.getComponent(ref, stateType);
                Ref<ChunkStore> section = state == null ? null : state.getSectionRef();
                if (farming == null || section == null || !section.isValid()) {
                    return;
                }
                BlockSection blocks = commandBuffer.getComponent(section, BlockSection.getComponentType());
                ChunkSection chunk = commandBuffer.getComponent(section, ChunkSection.getComponentType());
                if (blocks == null || chunk == null) {
                    return;
                }
                int index = state.getIndex();
                int x = ChunkUtil.xFromIndex(index);
                int y = ChunkUtil.yFromIndex(index);
                int z = ChunkUtil.zFromIndex(index);
                int cell = blocks.get(x, y, z);
                if (cell == BlockType.EMPTY_ID) {
                    return;
                }
                BlockType type = FarmStages.typeOf(farming, cell);
                FarmingStageData[] stages = FarmStages.stagesOf(type, farming.getCurrentStageSet());
                if (type == null || stages == null || !FarmStages.atLast(farming.getGrowthProgress(), stages.length)) {
                    return;
                }
                FarmingStageData last = stages[stages.length - 1];
                BlockType standing = BlockType.getAssetMap().getAsset(cell);
                UUID placer = PlacedBlockLedger.placerAt(commandBuffer, section, ref, x, y, z);
                World world = store.getExternalData().getWorld();
                if (world == null) {
                    return;
                }
                int wx = ChunkUtil.worldCoordFromLocalCoord(chunk.getX(), x);
                int wy = ChunkUtil.worldCoordFromLocalCoord(chunk.getY(), y);
                int wz = ChunkUtil.worldCoordFromLocalCoord(chunk.getZ(), z);
                String blockId = standing != null ? standing.getId() : type.getId();
                boolean tree = FarmStages.isTree(last);
                world.execute(() -> ready(world, placer, wx, wy, wz, blockId, tree));
            } catch (Throwable t) {
                SafeLog.fine("[growth] a farming block's end of growth could not be read: " + t.getMessage());
            }
        }
    }

    /** The world task after a block came ready: the placer's event, a grown tree's marks, a picker's mark spent. */
    private static void ready(@Nonnull World world, @Nullable UUID placer, int x, int y, int z,
            @Nonnull String blockId, boolean tree) {
        GrowthMarks.write(world, x, y, z, GrowthMark::clearPicked);
        if (placer == null) {
            return;
        }
        if (tree) {
            GrownTrees.record(world, x, y, z, placer);
        }
        fire(new ZigFarmBlockReadyEvent(world, placer, new Vector3i(x, y, z), blockId));
    }

    /** Announce {@code event}: a no-op when nothing listens, and never a throw back to the caller. */
    static void fire(@Nonnull ZigFarmBlockReadyEvent event) {
        try {
            IEventDispatcher<ZigFarmBlockReadyEvent, ZigFarmBlockReadyEvent> dispatcher =
                    HytaleServer.get().getEventBus().dispatchFor(ZigFarmBlockReadyEvent.class);
            if (dispatcher.hasListener()) {
                dispatcher.dispatch(event);
            }
        } catch (Throwable t) {
            SafeLog.warn("[growth] failed to fire the farm block ready event: " + t.getMessage());
        }
    }

    /** The periodic look over farming blocks: planted trees' marks, picked wild plants' regrowth. */
    static final class Tick extends EntityTickingSystem<ChunkStore> {

        @Nonnull private final ComponentType<ChunkStore, FarmingBlock> farmingType;
        @Nonnull private final ComponentType<ChunkStore, BlockModule.BlockStateInfo> stateType;
        @Nonnull private final Query<ChunkStore> query;

        /** One world's look: the time since the last, and the regrowth rates its pickers read this look. */
        private static final class Run {
            float sinceLast;
            @Nullable Instant lastGameTime;
            @Nullable Instant now;
            long elapsedNanos;
            final Map<String, Double> rates = new HashMap<>();
        }

        private final Map<Store<ChunkStore>, Run> runs = Collections.synchronizedMap(new WeakHashMap<>());

        /** The generation each planted farming block stood at when last seen, so a tree stage is marked once. */
        private final Map<Ref<ChunkStore>, Integer> seen = Collections.synchronizedMap(new WeakHashMap<>());

        Tick(@Nonnull ComponentType<ChunkStore, FarmingBlock> farmingType,
                @Nonnull ComponentType<ChunkStore, BlockModule.BlockStateInfo> stateType) {
            this.farmingType = farmingType;
            this.stateType = stateType;
            this.query = Query.and(farmingType, stateType);
        }

        @Nonnull
        @Override
        public Query<ChunkStore> getQuery() {
            return query;
        }

        @Override
        public void tick(float dt, int systemIndex, @Nonnull Store<ChunkStore> store) {
            Run run = runs.computeIfAbsent(store, s -> new Run());
            run.sinceLast += dt;
            if (run.sinceLast < INTERVAL_SEC) {
                return;
            }
            run.sinceLast = 0.0f;
            World world = worldOf(store);
            Instant now = FarmStages.now(world);
            Instant last = run.lastGameTime;
            run.lastGameTime = now;
            if (now == null) {
                return;
            }
            run.now = now;
            run.elapsedNanos = last == null || !now.isAfter(last) ? 0L : Duration.between(last, now).toNanos();
            run.rates.clear();
            super.tick(dt, systemIndex, store);
        }

        @Override
        public void tick(float dt, int index, @Nonnull ArchetypeChunk<ChunkStore> archetypeChunk,
                @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> commandBuffer) {
            try {
                Run run = runs.get(store);
                BlockModule.BlockStateInfo state = archetypeChunk.getComponent(index, stateType);
                FarmingBlock farming = archetypeChunk.getComponent(index, farmingType);
                if (run == null || run.now == null || state == null || farming == null) {
                    return;
                }
                Ref<ChunkStore> section = state.getSectionRef();
                if (section == null || !section.isValid()) {
                    return;
                }
                int blockIndex = state.getIndex();
                int x = ChunkUtil.xFromIndex(blockIndex);
                int y = ChunkUtil.yFromIndex(blockIndex);
                int z = ChunkUtil.zFromIndex(blockIndex);
                Ref<ChunkStore> self = archetypeChunk.getReferenceTo(index);
                UUID placer = PlacedBlockLedger.placerAt(commandBuffer, section, self, x, y, z);
                BlockSection blocks = commandBuffer.getComponent(section, BlockSection.getComponentType());
                if (blocks == null) {
                    return;
                }
                BlockType type = FarmStages.typeOf(farming, blocks.get(x, y, z));
                FarmingStageData[] stages = FarmStages.stagesOf(type, farming.getCurrentStageSet());
                if (type == null || stages == null) {
                    return;
                }
                if (placer != null) {
                    watchTree(store, commandBuffer, section, self, farming, stages, x, y, z, placer);
                    return;
                }
                regrow(run, store, commandBuffer, section, state, farming, blocks, stages, type, x, y, z);
            } catch (Throwable t) {
                SafeLog.fine("[growth] a farming block could not be looked at: " + t.getMessage());
            }
        }

        /** A planted sapling standing in a tree stage it was not seen in: its tree's logs marked once the paste is in. */
        private void watchTree(@Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer,
                @Nonnull Ref<ChunkStore> section, @Nonnull Ref<ChunkStore> self, @Nonnull FarmingBlock farming,
                @Nonnull FarmingStageData[] stages, int x, int y, int z, @Nonnull UUID placer) {
            FarmingStageData stage = stages[FarmStages.stageIndex(farming.getGrowthProgress(), stages.length)];
            if (!FarmStages.isTree(stage)) {
                return;
            }
            Integer was = seen.put(self, farming.getGeneration());
            if (was != null && was == farming.getGeneration()) {
                return;
            }
            ChunkSection chunk = buffer.getComponent(section, ChunkSection.getComponentType());
            World world = worldOf(store);
            if (chunk == null || world == null) {
                return;
            }
            int wx = ChunkUtil.worldCoordFromLocalCoord(chunk.getX(), x);
            int wy = ChunkUtil.worldCoordFromLocalCoord(chunk.getY(), y);
            int wz = ChunkUtil.worldCoordFromLocalCoord(chunk.getZ(), z);
            world.execute(() -> GrownTrees.record(world, wx, wy, wz, placer));
        }

        /** A wild plant a player picked: the share of the game time its rules give the picker credited to its clock. */
        private void regrow(@Nonnull Run run, @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer,
                @Nonnull Ref<ChunkStore> section, @Nonnull BlockModule.BlockStateInfo state,
                @Nonnull FarmingBlock farming, @Nonnull BlockSection blocks, @Nonnull FarmingStageData[] stages,
                @Nonnull BlockType type, int x, int y, int z) {
            if (run.elapsedNanos <= 0L || farming.getLastTickGameTime() == null
                    || FarmStages.atLast(farming.getGrowthProgress(), stages.length)) {
                return;
            }
            String pickedBy = GrowthMarks.read(buffer, section, x, y, z, GrowthMark::pickedBy, null);
            UUID picker = GrowthMarks.uuid(pickedBy);
            if (picker == null) {
                return;
            }
            long pickedAt = GrowthMarks.read(buffer, section, x, y, z, GrowthMark::pickedAt, 0L);
            String blockId = PlantSeeds.baseKey(type);
            String key = picker + "|" + blockId + "|" + (pickedAt / 1000L);
            double percent = run.rates.computeIfAbsent(key, k -> rateOf(store, picker, blockId, pickedAt));
            if (!(percent > 0.0)) {
                return;
            }
            long credit = (long) (run.elapsedNanos * percent / 100.0);
            if (credit <= 0L || run.now == null) {
                return;
            }
            farming.setLastTickGameTime(farming.getLastTickGameTime().minusNanos(credit));
            state.markNeedsSaving(buffer);
            blocks.scheduleTick(ChunkUtil.indexBlock(x, y, z), run.now);
        }
    }

    /**
     * The picker's regrowth rate on {@code blockId} in percent: every enabled rule covering the block, inside its time
     * since the pick and with its {@code Requires} met by the picker, summed and held at {@code GrowthSpeed}'s cap; 0
     * when they do not stand in this store's world.
     */
    static double rateOf(@Nonnull Store<ChunkStore> store, @Nonnull UUID picker, @Nonnull String blockId,
            long pickedAt) {
        try {
            World world = worldOf(store);
            Ref<EntityStore> ref = PlayerAccess.liveRef(picker);
            if (world == null || ref == null) {
                return 0.0;
            }
            Store<EntityStore> entities = world.getEntityStore().getStore();
            if (ref.getStore() != entities) {
                return 0.0;
            }
            FactorContext about = FactorContext.builder().store(entities).subject(ref).world(world).blockId(blockId)
                    .build();
            long since = System.currentTimeMillis() - pickedAt;
            double sum = 0.0;
            for (RegrowthAsset rule : RegrowthConfig.getInstance().all().values()) {
                if (rule == null || !rule.enabled() || rule.percent() == null || !rule.covers(blockId)
                        || since > rule.forMillis()) {
                    continue;
                }
                if (rule.liveRequires() != null && !StoreGates.passes(rule.liveRequires(),
                        GateQuery.builder().context(about).local(FACTORS).build())) {
                    continue;
                }
                double value = rule.percent().evaluate(FACTORS, about);
                if (Double.isFinite(value) && value > 0.0) {
                    sum += value;
                }
            }
            return Math.min(CeilingTags.ceilingOf(GrowthSpeedSystem.GROWTH_STAT, GrowthSpeedSystem.FALLBACK_CEILING),
                    sum);
        } catch (Throwable t) {
            return 0.0;
        }
    }

    @Nullable
    private static World worldOf(@Nonnull Store<ChunkStore> store) {
        try {
            return store.getExternalData().getWorld();
        } catch (Throwable t) {
            return null;
        }
    }
}
