package com.ziggfreed.common.damage.pvp;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.ziggfreed.common.stats.StatHolds;
import com.ziggfreed.common.util.Internal;

/**
 * Registers the PvP hit step ({@link PvpHitSystem}: a disarmed attacker's hits cancelled, a player's hits on another
 * player cut by the victim's PvP stats), the friendly creature step ({@link FriendlyCreatureHits}: a creature acting for
 * a player harms only whom its owner may, and takes a hit only from whom may harm its owner, a summon none from its
 * summoner's friends, a tamed animal its owner's and his party's), the hits let past the
 * engine's PvP switch ({@link PvpLetThrough}: a player's
 * own hits on a wearer of its tag, a duel's pair) and the disarm's chain refusal ({@link DisarmChainSystem}) at plugin
 * {@code setup()}, after the crit step. Registration only. Nothing to wire for a consumer: a server running the library
 * alone gets both, and content only raises the stats or tags an effect. A failed registration rethrows (R700).
 */
@Internal
public final class PvpHitBootstrap {

    private PvpHitBootstrap() {
    }

    /** Call once from plugin {@code setup()}, after the on-hit steps are installed. */
    public static void install(@Nonnull PluginBase plugin) {
        try {
            plugin.getEntityStoreRegistry().registerSystem(new PvpHitSystem.Disarmed());
            plugin.getEntityStoreRegistry().registerSystem(new FriendlyCreatureHits());
            plugin.getEntityStoreRegistry().registerSystem(new PvpHitSystem.Stamp());
            plugin.getEntityStoreRegistry().registerSystem(new PvpHitSystem());
            plugin.getEntityStoreRegistry().registerSystem(new DisarmChainSystem());
            plugin.getEntityStoreRegistry().registerSystem(new PvpLetThrough.Mark());
            plugin.getEntityStoreRegistry().registerSystem(new PvpLetThrough.Restore());
            StatHolds.register("pvp damage", PvpHits.hold(PvpHits.RESIST, PvpHits.RESIST_CAP));
            StatHolds.register("pvp knockback", PvpHits.hold(PvpHits.KNOCKBACK_RESIST, PvpHits.KNOCKBACK_CAP));
        } catch (Throwable t) {
            throw new IllegalStateException("[pvp] could not register the PvP hit step and the disarm", t);
        }
    }
}
