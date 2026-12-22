package com.ziggfreed.common.world.growth;

import javax.annotation.Nonnull;

import com.hypixel.hytale.assetstore.event.LoadedAssetsEvent;
import com.hypixel.hytale.assetstore.event.RemovedAssetsEvent;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.ziggfreed.common.interaction.type.InteractionTypes;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerFileBindings;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * Wires the growth pieces at plugin {@code setup()}: the growth interaction Types ({@code ZigGrow}, {@code ZigPlant},
 * {@code ZigReplant}, {@code ZigFertilize}) before any asset decodes, the growth marks on the chunk sections before any
 * world loads, the moments they remember (a break, a harvest, a placement), the tree readings every vocabulary
 * resolves, the owner bindings of {@code regrowth.json} and {@code fertilizer-reach.json} their screens write, and the
 * watch over the engine's farming blocks (a block come ready, a grown tree's planter, a picker's regrowth), which a
 * server without the farming module goes without. The {@code Moment_Seed} reward kind registers with the library's loot
 * vocabulary, and the regrowth and fertilizer reach stores with the other framework stores. Registration only; a failed Type registration rethrows (R700).
 */
@Internal
public final class GrowthBootstrap {

    private GrowthBootstrap() {
    }

    /** Call once from plugin {@code setup()}. */
    public static void install(@Nonnull PluginBase plugin) {
        InteractionTypes.register(plugin, ZigGrowInteraction.TYPE_NAME, ZigGrowInteraction.class,
                ZigGrowInteraction.getCODEC());
        InteractionTypes.register(plugin, ZigPlantInteraction.TYPE_NAME, ZigPlantInteraction.class,
                ZigPlantInteraction.getCODEC());
        InteractionTypes.register(plugin, ZigReplantInteraction.TYPE_NAME, ZigReplantInteraction.class,
                ZigReplantInteraction.getCODEC());
        InteractionTypes.register(plugin, ZigFertilizeInteraction.TYPE_NAME, ZigFertilizeInteraction.class,
                ZigFertilizeInteraction.getCODEC());
        GrowthMarks.register(plugin.getChunkStoreRegistry());
        TreeFactors.contribute();
        // The seeds and saplings are read off the game's items (and the saplings' tree prefabs): an item load or
        // removal reads them again.
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, Item.class,
                (LoadedAssetsEvent<String, Item, DefaultAssetMap<String, Item>> ev) -> PlantSeeds.invalidate());
        plugin.getEventRegistry().register(RemovedAssetsEvent.class, Item.class,
                (RemovedAssetsEvent<String, Item, DefaultAssetMap<String, Item>> ev) -> PlantSeeds.invalidate());
        OwnerFileBindings.register(OwnerFileBinding.keyedStore(RegrowthConfig.BINDING, RegrowthConfig::file,
                RegrowthConfig.getInstance(), RegrowthAsset.CODEC, RegrowthConfig::reloadOwner));
        OwnerFileBindings.register(OwnerFileBinding.keyedStore(FertilizerReachConfig.BINDING,
                FertilizerReachConfig::file, FertilizerReachConfig.getInstance(), FertilizerReachAsset.CODEC,
                FertilizerReachConfig::reloadOwner));
        try {
            plugin.getEntityStoreRegistry().registerSystem(new GrowthMoments.Broke());
            plugin.getEntityStoreRegistry().registerSystem(new GrowthMoments.Picked());
            plugin.getEntityStoreRegistry().registerSystem(new GrowthMoments.Placed());
        } catch (Throwable t) {
            SafeLog.warn("[growth] the growth moments could not be registered: a planting after a felled tree and a"
                    + " wild plant's regrowth for its picker are off this boot", t);
        }
        try {
            ComponentType<ChunkStore, FarmingBlock> farming = FarmingBlock.getComponentType();
            ComponentType<ChunkStore, BlockModule.BlockStateInfo> state = BlockModule.BlockStateInfo.getComponentType();
            if (farming == null || state == null) {
                SafeLog.warn("[growth] the engine's farming components are not registered, so no farming block comes"
                        + " ready for a proc and no grown tree remembers its planter this boot");
                return;
            }
            plugin.getChunkStoreRegistry().registerSystem(new FarmGrowthWatch.Ready(farming, state));
            plugin.getChunkStoreRegistry().registerSystem(new FarmGrowthWatch.Tick(farming, state));
        } catch (Throwable t) {
            SafeLog.warn("[growth] the farming watch could not be registered: no farming block comes ready for a proc"
                    + " and no grown tree remembers its planter this boot", t);
        }
    }
}
