package com.ziggfreed.common.world.ignite;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.ziggfreed.common.interaction.type.InteractionTypeSpec;
import com.ziggfreed.common.interaction.type.InteractionTypes;
import com.ziggfreed.common.util.Internal;

/**
 * Registers the native {@code ZigIgnite} Type ({@link ZigIgniteInteraction}) at plugin {@code setup()}, before any
 * asset decodes. Registration only; called once from {@code ZiggfreedCommonPlugin.setup()}.
 */
@Internal
public final class IgniteBootstrap {

    private IgniteBootstrap() {
    }

    /** The ignite Type as a spec. Building it never builds the codec. */
    @Nonnull
    static InteractionTypeSpec igniteSpec() {
        return InteractionTypeSpec.of(ZigIgniteInteraction.TYPE_NAME, ZigIgniteInteraction.class,
                ZigIgniteInteraction::getCODEC);
    }

    /** Register the ignite Type; it throws at setup when it fails to register. */
    public static void install(@Nonnull PluginBase plugin) {
        InteractionTypes.register(plugin, igniteSpec());
    }
}
