package com.ziggfreed.common.track.fusion;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerFileBindings;
import com.ziggfreed.common.track.prestige.PrestigeText;
import com.ziggfreed.common.util.Internal;

/**
 * Registers fusion slots at library setup, from {@code TrackBootstrap}: the native {@code ZigFusion} Type (the
 * library's own press), the Fusions owner form's binding over {@code fusions.json}, the line a prestige adds about the
 * slot it opens, and a departing player's in-memory fused cooldowns forgotten. The store itself is registered with the
 * other framework stores; the settings are the track settings' {@code Fusion} group. Registration only
 * ({@code RootRegistrationOnlyTest}); not guarded: a failed registration throws here, at setup.
 */
@Internal
public final class FusionBootstrap {

    /** The owner a prestige's fusion line is added under. */
    public static final String OWNER = "ziggfreedcommon:fusion";

    private FusionBootstrap() {
    }

    /** Everything fusions register, in order. */
    public static void install(@Nonnull JavaPlugin plugin) {
        plugin.getCodecRegistry(Interaction.CODEC).register(ZigFusionInteraction.TYPE_NAME,
                ZigFusionInteraction.class, ZigFusionInteraction.getCODEC());
        OwnerFileBindings.register(OwnerFileBinding.keyedStore(FusionConfig.BINDING, FusionConfig::file,
                FusionConfig.getInstance(), FusionAsset.CODEC, FusionConfig::reloadOwnerLayer));
        PrestigeText.contribute(OWNER, FusionText::prestigeLines);
        plugin.getEventRegistry().register(PlayerDisconnectEvent.class, Fusions::onDisconnect);
    }
}
