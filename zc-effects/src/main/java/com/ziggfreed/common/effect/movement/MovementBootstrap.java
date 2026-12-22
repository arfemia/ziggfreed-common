package com.ziggfreed.common.effect.movement;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.ziggfreed.common.effect.sync.StatEffectSync;
import com.ziggfreed.common.stats.StatHolds;
import com.ziggfreed.common.util.Internal;

/**
 * Registers the movement pass ({@link MovementReconciler}): its channel on the one stat-to-effect pass, which keeps
 * every living carrier's speed and knockback effects in step with its {@code MoveSpeed} and {@code KnockbackResist}
 * stats; the thrown projectile's speed ({@link ThrowSpeeds}), which a thrower's {@code ThrowSpeed} stat raises; and a
 * player's climbing speed ({@link ClimbSpeeds}), which their {@code ClimbSpeed} stat raises. Registration only. Nothing
 * to wire for a consumer: a server running the library alone gets the stats' speed, knockback, throw and climb, and a
 * consumer only raises the stats.
 */
@Internal
public final class MovementBootstrap {

    private MovementBootstrap() {
    }

    /** Call once from plugin {@code setup()}, after the stat-to-effect pass is registered. */
    public static void install(@Nonnull PluginBase plugin) {
        StatEffectSync.register(MovementReconciler.CHANNEL);
        plugin.getEntityStoreRegistry().registerSystem(new ThrowSpeeds.Launched());
        plugin.getEntityStoreRegistry().registerSystem(new ThrowSpeeds.Speeding());
        plugin.getEntityStoreRegistry().registerSystem(new ClimbSpeeds.Climbing());
        // How the pass holds each stat, for a page that says how much of one counts.
        StatHolds.register("move speed", MovementStats.speedHold());
        StatHolds.register("knockback resistance", MovementStats.knockbackHold());
        StatHolds.register("climb speed", MovementStats.climbHold());
        StatHolds.register("throw speed", ThrowSpeeds.hold());
    }
}
