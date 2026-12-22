package com.ziggfreed.common.world.building;

import java.util.List;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.ziggfreed.common.interaction.type.InteractionTypeSpec;
import com.ziggfreed.common.interaction.type.InteractionTypes;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerFileBindings;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * Wires the building rules at plugin {@code setup()}: the placement listener (shapes, crumbling, mirrors, turns, the
 * mark), the guard on a foe's break, the air placement, the builder's square's Type, the leave-time clears and the
 * Building Rules screen's owner file. The rule store itself is registered with the other framework stores. One phase,
 * called once from the wiring root; each part registers on its own and says what a server goes without if it fails.
 */
@Internal
public final class BuildBootstrap {

    private BuildBootstrap() {
    }

    /** The square's Type as a spec. Building it never builds a codec. */
    @Nonnull
    static List<InteractionTypeSpec> specs() {
        return List.of(InteractionTypeSpec.of(ZigSquareInteraction.TYPE_NAME, ZigSquareInteraction.class,
                ZigSquareInteraction::getCODEC));
    }

    /** Register the building rules' systems, Type and owner file. */
    public static void install(@Nonnull PluginBase plugin) {
        // Through zc-cast's one registration path, which rethrows a failed Type at setup.
        InteractionTypes.registerAll(plugin, specs());
        try {
            plugin.getEntityStoreRegistry().registerSystem(new BuildPlaceSystem());
            plugin.getEntityStoreRegistry().registerSystem(new BuildGuardSystem());
            plugin.getEntityStoreRegistry().registerSystem(new AirPlaceSystem());
        } catch (Throwable t) {
            SafeLog.warn("[build] the building rules' systems could not be registered: no shape, mirror, crumbling,"
                    + " guard or air placement runs this boot", t);
        }
        try {
            plugin.getEventRegistry().register(PlayerDisconnectEvent.class, SquareState::onDisconnect);
            plugin.getEventRegistry().register(PlayerDisconnectEvent.class, BuildGuardSystem::onDisconnect);
            plugin.getEventRegistry().register(PlayerDisconnectEvent.class, AirPlaceSystem::onDisconnect);
        } catch (Throwable t) {
            SafeLog.warn("[build] the leave-time clear could not be registered: a departed player's square marks and"
                    + " waits stay in memory this boot", t);
        }
        // The Building Rules screen: each rule read off its store under the owner's layer, each write through the
        // store's own entry writer, each reload the store's own owner read.
        OwnerFileBindings.register(OwnerFileBinding.keyedStore(BuildRuleConfig.BINDING, BuildRuleConfig::file,
                BuildRuleConfig.getInstance(), BuildRuleAsset.CODEC, BuildRuleConfig::reloadOwner));
    }
}
