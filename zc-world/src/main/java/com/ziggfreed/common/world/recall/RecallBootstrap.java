package com.ziggfreed.common.world.recall;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.ziggfreed.common.interaction.type.InteractionTypeSpec;
import com.ziggfreed.common.interaction.type.InteractionTypes;
import com.ziggfreed.common.util.Internal;

/**
 * Wires recalls at plugin {@code setup()}: the saved marks record ({@link RecallMarksComponent}), registered before any
 * world loads and attached to every player as they connect, and the native {@code ZigRecall} Type
 * ({@link ZigRecallInteraction}). Registration only; called once from {@code ZiggfreedCommonPlugin.setup()}.
 */
@Internal
public final class RecallBootstrap {

    private RecallBootstrap() {
    }

    /** The recall Type as a spec. Building it never builds the codec. */
    @Nonnull
    static InteractionTypeSpec recallSpec() {
        return InteractionTypeSpec.of(ZigRecallInteraction.TYPE_NAME, ZigRecallInteraction.class,
                ZigRecallInteraction::getCODEC);
    }

    /** Register the marks record and the recall Type. The Type throws at setup when it fails to register. */
    public static void install(@Nonnull PluginBase plugin) {
        InteractionTypes.register(plugin, recallSpec());
        RecallMarksComponent.register(plugin.getEntityStoreRegistry());
        RecallMarksComponent.install(plugin);
    }
}
