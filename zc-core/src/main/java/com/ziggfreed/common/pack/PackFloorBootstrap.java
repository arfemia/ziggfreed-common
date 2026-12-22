package com.ziggfreed.common.pack;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.event.events.BootEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerFileBindings;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * The companion pack floors' registration, called as one line from the wiring root's {@code setup()} before anything
 * else reads a pack: the floors are settled at once ({@link PackFloors#settle}, the earliest point the engine allows,
 * after it registered every pack and before any loads), then the owner file's binding for the Pack Floors screen, the
 * boot warnings and the operators' join line. The store itself registers with every framework store. Registration
 * only; every decision lives in {@link PackFloors}.
 */
@Internal
public final class PackFloorBootstrap {

    private PackFloorBootstrap() {
    }

    /** Settle the floors and wire what the owner hears. */
    public static void install(@Nonnull JavaPlugin plugin) {
        PackFloors.settle();
        try {
            OwnerFileBindings.register(OwnerFileBinding.keyedStore(PackFloorConfig.BINDING, PackFloorConfig::file,
                    PackFloorConfig.getInstance(), PackFloorAsset.CODEC, PackFloorConfig::reloadOwnerLayer));
            plugin.getEventRegistry().register(BootEvent.class, event -> PackFloors.warnAtBoot());
            plugin.getEventRegistry().registerGlobal(PlayerReadyEvent.class,
                    event -> PackFloors.tellOperator(event.getPlayerRef()));
        } catch (Throwable t) {
            SafeLog.warn("[packs] the pack floors' screen and lines could not be registered", t);
        }
    }
}
