package com.ziggfreed.common.world.guide;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.ziggfreed.common.interaction.type.InteractionTypes;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerFileBindings;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.world.cache.BuriedCacheDigSystem;
import com.ziggfreed.common.world.cache.BuriedCaches;

/**
 * Wires the ground guides and the buried caches at plugin {@code setup()}: the {@code ZigGroundGuide} interaction Type
 * (before any asset decodes, or a root naming it fails), the cache record on the chunk sections (before any world
 * loads, or a saved cache comes back as an unknown component), the step that digs a cache up, and the owner binding of
 * {@code guide-settings.json} the Ground Guides screen writes. The {@code Buried_Cache} reward kind registers with the
 * library's loot vocabulary, and the settings store with the other framework stores. Registration only; a failed
 * registration rethrows (R700), save the cache record's, which degrades to "nothing was ever buried" on its own.
 */
@Internal
public final class GuideBootstrap {

    private GuideBootstrap() {
    }

    /** Call once from plugin {@code setup()}. */
    public static void install(@Nonnull PluginBase plugin) {
        InteractionTypes.register(plugin, ZigGroundGuideInteraction.TYPE_NAME, ZigGroundGuideInteraction.class,
                ZigGroundGuideInteraction.codec());
        BuriedCaches.register(plugin.getChunkStoreRegistry());
        plugin.getEntityStoreRegistry().registerSystem(new BuriedCacheDigSystem());
        OwnerFileBindings.register(OwnerFileBinding.keyedStore(GuideSettingsConfig.BINDING, GuideSettingsConfig::file,
                GuideSettingsConfig.getInstance(), GuideSettingsAsset.CODEC, GuideSettingsConfig::reloadOwner));
    }
}
