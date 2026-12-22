package com.ziggfreed.common.world.pocket;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.ziggfreed.common.inventory.ZigInventoryHeldEvent;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerFileBindings;
import com.ziggfreed.common.ui.kit.LedgerContributions;
import com.ziggfreed.common.util.Internal;

/**
 * Wires pockets at plugin {@code setup()}: the saved record ({@link PocketsComponent}), registered before any world
 * loads and attached to every player as they connect; the {@code Pocket} destination ({@link PocketDestinations}),
 * before any asset decodes; the Claims tab's rows for a pocket its player can no longer use ({@link PocketClaims}) and
 * its once-a-session word; the shutting of a pocket window as its player's bag is put away for a mode ({@code
 * ZigInventoryHeldEvent}); the {@code ziggfreedcommon:pocket_opens} reading a cast gate names; and the owner binding of
 * {@code pockets.json} the Pockets screen writes. The pocket store
 * registers with the other framework stores. Registration only; called once from {@code ZiggfreedCommonPlugin.setup()}.
 */
@Internal
public final class PocketBootstrap {

    private PocketBootstrap() {
    }

    /** Call once from plugin {@code setup()}. */
    public static void install(@Nonnull PluginBase plugin) {
        PocketsComponent.register(plugin.getEntityStoreRegistry());
        PocketsComponent.install(plugin);
        PocketDestinations.register();
        LedgerContributions.contribute(LedgerContributions.CLAIMS, PocketClaims.INSTANCE);
        plugin.getEventRegistry().registerGlobal(PlayerReadyEvent.class, PocketClaims::onPlayerReady);
        plugin.getEventRegistry().register(PlayerDisconnectEvent.class, PocketClaims::onPlayerDisconnect);
        plugin.getEventRegistry().register(PlayerDisconnectEvent.class, Pockets::onPlayerDisconnect);
        // A bag put away for a mode that took it shuts the player's pocket window before the bag is captured.
        plugin.getEventRegistry().registerGlobal(ZigInventoryHeldEvent.class, Pockets::onInventoryHeld);
        PocketFactors.contribute();
        OwnerFileBindings.register(OwnerFileBinding.keyedStore(PocketConfig.BINDING, PocketConfig::file,
                PocketConfig.getInstance(), PocketAsset.CODEC, PocketConfig::reloadOwner));
    }
}
