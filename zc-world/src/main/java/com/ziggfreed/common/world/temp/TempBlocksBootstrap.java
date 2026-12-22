package com.ziggfreed.common.world.temp;

import javax.annotation.Nonnull;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.ziggfreed.common.interaction.type.InteractionTypeSpec;
import com.ziggfreed.common.interaction.type.InteractionTypes;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.record.BlockRecordSection;

/**
 * Wires temporary blocks at plugin {@code setup()}: the record component every temporary block's chunk section
 * carries ({@link TempBlocks#REGISTRY_ID}), registered before any world loads so a saved record comes back as data,
 * the crumble sweep over the sections holding one ({@link TempBlockSystem}), the placement step that forgets a
 * record whose block is gone ({@link TempBlockPlaceSystem}) and the native {@code ZigSwapBlocks} Type a chain swaps
 * blocks with ({@link ZigSwapBlocksInteraction}). One phase, called once from {@code ZiggfreedCommonPlugin.setup()},
 * which stays the one authority on call order.
 */
@Internal
public final class TempBlocksBootstrap {

    private TempBlocksBootstrap() {
    }

    /** The swap Type as a spec. Building it never builds the codec. */
    @Nonnull
    static InteractionTypeSpec swapSpec() {
        return InteractionTypeSpec.of(ZigSwapBlocksInteraction.TYPE_NAME, ZigSwapBlocksInteraction.class,
                ZigSwapBlocksInteraction::getCODEC);
    }

    /**
     * The decoration keeper: after the game's processing benches where that system exists, else (a server with the
     * crafting module off, where no bench changes state at all, so no mark is ever wiped) with no such order. Where the
     * block physics module is off nothing breaks a block, so no keeper is needed.
     */
    private static void registerKeeper(@Nonnull PluginBase plugin,
            @Nonnull ComponentType<ChunkStore, BlockRecordSection<TempBlock>> type) {
        try {
            plugin.getChunkStoreRegistry().registerSystem(new TempBlockDecoSystem(type, true));
            return;
        } catch (Throwable t) {
            SafeLog.fine("[temp] the decoration keeper could not be ordered after the processing benches: " + t.getMessage());
        }
        try {
            plugin.getChunkStoreRegistry().registerSystem(new TempBlockDecoSystem(type, false));
        } catch (Throwable t) {
            SafeLog.warn("[temp] the decoration keeper could not be registered (the block physics module is off?): a temporary"
                    + " block's mark is kept only as it is placed this boot", t);
        }
    }

    /**
     * Register the temporary-block record component, its crumble sweep and the swap Type. The Type registers before
     * any asset decode and throws at setup when it fails ({@link InteractionTypes}); the record is fail-soft.
     */
    public static void install(@Nonnull PluginBase plugin) {
        InteractionTypes.register(plugin, swapSpec());
        try {
            TempBlocks.register(plugin.getChunkStoreRegistry());
            ComponentType<ChunkStore, BlockRecordSection<TempBlock>> type = TempBlocks.componentType();
            if (type == null) {
                SafeLog.warn("[temp] the temporary-block record could not be registered: no temporary block is placed"
                        + " this boot");
                return;
            }
            plugin.getChunkStoreRegistry().registerSystem(new TempBlockSystem(type));
            plugin.getEntityStoreRegistry().registerSystem(new TempBlockPlaceSystem());
            plugin.getEntityStoreRegistry().registerSystem(new TempBlockSets.Died());
            plugin.getEventRegistry().register(PlayerDisconnectEvent.class, TempBlockSets::onDisconnect);
            registerKeeper(plugin, type);
        } catch (Throwable t) {
            SafeLog.warn("[temp] temporary blocks could not be registered: no temporary block is placed or crumbles"
                    + " this boot", t);
        }
    }
}
