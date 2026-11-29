package com.ziggfreed.common.spawn;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.plugin.PluginBase;

/** Wires the spawn-place reading's reload hook ({@link SpawnPlaces}); registration only, called once from setup. */
public final class SpawnBootstrap {

    private SpawnBootstrap() {
    }

    /** Call once from plugin {@code setup()}. */
    public static void install(@Nonnull PluginBase plugin) {
        SpawnPlaces.install(plugin);
    }
}
