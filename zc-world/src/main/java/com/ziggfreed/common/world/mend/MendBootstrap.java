package com.ziggfreed.common.world.mend;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.ziggfreed.common.interaction.type.InteractionTypeSpec;
import com.ziggfreed.common.interaction.type.InteractionTypes;
import com.ziggfreed.common.util.Internal;

/**
 * Registers the native {@code ZigMendHeld} Type ({@link ZigMendHeldInteraction}) at plugin {@code setup()}, before any
 * asset decodes. Registration only; called once from {@code ZiggfreedCommonPlugin.setup()}.
 */
@Internal
public final class MendBootstrap {

    private MendBootstrap() {
    }

    /** The mend Type as a spec. Building it never builds the codec. */
    @Nonnull
    static InteractionTypeSpec mendSpec() {
        return InteractionTypeSpec.of(ZigMendHeldInteraction.TYPE_NAME, ZigMendHeldInteraction.class,
                ZigMendHeldInteraction::getCODEC);
    }

    /** Register the mend Type; it throws at setup when it fails to register. */
    public static void install(@Nonnull PluginBase plugin) {
        InteractionTypes.register(plugin, mendSpec());
    }
}
