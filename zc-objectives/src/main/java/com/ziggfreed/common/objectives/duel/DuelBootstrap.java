package com.ziggfreed.common.objectives.duel;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.event.events.player.AddPlayerToWorldEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.ziggfreed.common.damage.pvp.PvpLetThrough;
import com.ziggfreed.common.entity.CombatState;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerFileBindings;
import com.ziggfreed.common.util.Internal;

/**
 * Registers duels' runtime: the fighters' hits let past the world's PvP switch ({@link Duels#allows} as a
 * {@link PvpLetThrough} allowance), the finishing blow ({@link DuelFinishSystem}), a bout's end at a disconnect,
 * the {@code /zigduel} family and the Duels screen's binding over {@code duels.json}. The store and its load are the
 * wiring root's ({@code FrameworkAssetRegistrar}). Registration only; a failed registration rethrows.
 */
@Internal
public final class DuelBootstrap {

    private DuelBootstrap() {
    }

    /** Call from plugin {@code setup()}. */
    public static void install(@Nonnull PluginBase plugin) {
        try {
            PvpLetThrough.register(Duels::allows);
            // A bout is a fight for its whole length, its lulls between hits included, so every gate that keeps a
            // step out of a fight (a recall, a pocket) keeps it out of a duel.
            CombatState.countsAsFight("ziggfreedcommon:duels", Duels::inLiveBout);
            plugin.getEntityStoreRegistry().registerSystem(new DuelFinishSystem());
            plugin.getEventRegistry().register(PlayerDisconnectEvent.class, Duels::onDisconnect);
            plugin.getEventRegistry().registerGlobal(AddPlayerToWorldEvent.class, Duels::onWorldEnter);
            plugin.getCommandRegistry().registerCommand(new ZigDuelCommand());
            OwnerFileBindings.register(OwnerFileBinding.keyedStore(DuelConfig.BINDING, DuelConfig::file,
                    DuelConfig.getInstance(), DuelAsset.CODEC, DuelConfig::reloadOwner));
        } catch (Throwable t) {
            throw new IllegalStateException("[duel] could not register duels", t);
        }
    }
}
