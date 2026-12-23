package com.ziggfreed.common.stats.condition;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.Internal;

/**
 * The conditional stats that count on damage-over-time ticks alone, for the route step: a tick dealing a share of a
 * direct hit still takes these, since that hit never could. Public for the {@code stats.damage} package only.
 */
@Internal
public final class TickOnlyStats {

    private TickOnlyStats() {
    }

    /** The damage points (whole percent) {@code attacker}'s tick-only stats pay on {@code damage}; 0 off a tick. */
    public static double damagePoints(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> attacker, @Nullable Ref<EntityStore> target, @Nonnull Damage damage,
            @Nullable String causeId) {
        return ConditionalStats.tickOnlyDamagePoints(accessor, attacker, target, damage, causeId);
    }
}
