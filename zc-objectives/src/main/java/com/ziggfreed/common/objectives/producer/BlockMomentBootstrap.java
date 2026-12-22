package com.ziggfreed.common.objectives.producer;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.ziggfreed.common.objectives.runtime.ProgressionDefaults;
import com.ziggfreed.common.progress.runtime.ProgressionRuntime;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.growth.ZigFarmBlockReadyEvent;

/**
 * Registers what the break and harvest moments remember about their blocks, called once from the wiring root's
 * {@code setup()}: the use watch that notes the block a harvest is of ({@link HarvestUseSystem}), the library-default
 * listener feeding a produced break to zc-world's recent breaks and to the harvest note ({@link BlockMomentFeed}), the
 * readiness of placed farming blocks ({@link ZigFarmBlockReadyEvent}, read for how long a harvested block sat full),
 * and the forgetting of a departing player's note. Registration only.
 */
@Internal
public final class BlockMomentBootstrap {

    private BlockMomentBootstrap() {
    }

    public static void install(@Nonnull PluginBase plugin) {
        try {
            plugin.getEntityStoreRegistry().registerSystem(new HarvestUseSystem());
            ProgressionRuntime.defaults(ProgressionDefaults.OWNER).momentListener(BlockMomentFeed.INSTANCE);
            plugin.getEventRegistry().register(ZigFarmBlockReadyEvent.class, HarvestWatch::onReady);
            plugin.getEventRegistry().register(PlayerDisconnectEvent.class, HarvestWatch::onDisconnect);
        } catch (Throwable t) {
            SafeLog.warn("[harvest] the block moments' memory could not be registered, so a harvest names no block "
                    + "and no break is remembered", t);
        }
    }
}
