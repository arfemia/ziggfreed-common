package com.ziggfreed.common.world.pull;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * Wires the item pull's owner marks at plugin {@code setup()}: the saved mark's type ({@link ZigItemOwnerComponent},
 * before any world loads), the notes of a player's drop and death and the mark on the loose item that appears beside
 * one ({@link LooseItemOwners}), which every pull asks before it moves an item.
 * Registration only.
 */
@Internal
public final class PullBootstrap {

    private PullBootstrap() {
    }

    /** Call once from plugin {@code setup()}. */
    public static void install(@Nonnull PluginBase plugin) {
        try {
            ZigItemOwnerComponent.register(plugin.getEntityStoreRegistry());
        } catch (Throwable t) {
            SafeLog.warn("[world] the loose items' saved owner mark could not be registered: a mark lasts only while"
                    + " its item stays loaded this boot", t);
        }
        try {
            plugin.getEntityStoreRegistry().registerSystem(new LooseItemOwners.Dropping());
            plugin.getEntityStoreRegistry().registerSystem(new LooseItemOwners.Died());
            plugin.getEntityStoreRegistry().registerSystem(new LooseItemOwners.Marks());
        } catch (Throwable t) {
            SafeLog.warn("[world] the loose items' owner marks could not be registered: a pull may bring another"
                    + " player's dropped item this boot", t);
        }
    }
}
