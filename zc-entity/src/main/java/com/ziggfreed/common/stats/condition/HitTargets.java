package com.ziggfreed.common.stats.condition;

import java.time.Instant;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.meta.MetaKey;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * Who a hit lands on, and who is asking about them: the two reads a target-side condition needs that the engine's
 * {@link Condition#eval} signature cannot carry.
 *
 * <p>The hit's target: {@link ConditionalStatSystems.HitTargetStamp}, in the engine's Gather damage group (which runs
 * before every Filter and Inspect step), notes on each damage the entity it is applied to ({@link #stamp}), so a
 * hit-aware condition asked about that damage later ({@link HitAwareCondition#evalOnHit}, which names only the
 * attacker) reads its target through {@link #of}. A damage no stamp reached (one read before the damage event ran)
 * names none.
 *
 * <p>The asker: a list of conditions asked ABOUT another entity on behalf of a holder (a {@code ZigHitTarget}'s
 * {@code Conditions} about the hit's target, a conditional stat's or a proc's {@code Target} group) runs inside
 * {@link #allHoldAbout}, which names the holder for the length of that ask, so a condition about the relation between
 * the two ({@code ZigApproaching}: is this creature coming at the one asking?) reads it through {@link #asker}. Outside
 * such an ask there is none. Both are world-thread reads.
 */
public final class HitTargets {

    /** The entity a damage is applied to, put on the damage by the Gather-group stamp. */
    private static final class Meta {
        static final MetaKey<Ref<EntityStore>> TARGET = Damage.META_REGISTRY.registerMetaObject();
    }

    /** The holder the conditions now being asked about another entity are asked for, or null outside such an ask. */
    private static final ThreadLocal<Ref<EntityStore>> ASKER = new ThreadLocal<>();

    private HitTargets() {
    }

    /** Note on {@code damage} that it lands on {@code target}, once (the first stamp stands). Never throws. */
    public static void stamp(@Nonnull Damage damage, @Nonnull Ref<EntityStore> target) {
        try {
            if (damage.getIfPresentMetaObject(Meta.TARGET) == null) {
                damage.putMetaObject(Meta.TARGET, target);
            }
        } catch (Throwable ignored) {
            // A meta store that cannot be written: the hit names no target, and no target condition holds on it.
        }
    }

    /** The entity {@code damage} lands on, as the stamp noted it, or null when none did. Never throws. */
    @Nullable
    public static Ref<EntityStore> of(@Nonnull Damage damage) {
        try {
            return damage.getIfPresentMetaObject(Meta.TARGET);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Do all of {@code conditions} hold on {@code target}, asked for {@code asker} (each condition reading the asker
     * through {@link #asker} for the length of the ask)? {@link Nearby#allHold}'s answer otherwise: true for none, a
     * condition that throws does not hold. An ask inside another restores the outer asker when it ends.
     */
    public static boolean allHoldAbout(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> target, @Nullable Ref<EntityStore> asker, @Nullable Condition[] conditions,
            @Nonnull Instant now) {
        if (conditions == null || conditions.length == 0) {
            return true;
        }
        Ref<EntityStore> outer = ASKER.get();
        ASKER.set(asker);
        try {
            return Nearby.allHold(accessor, target, conditions, now);
        } finally {
            if (outer == null) {
                ASKER.remove();
            } else {
                ASKER.set(outer);
            }
        }
    }

    /** The holder the conditions now being asked about another entity are asked for, or null outside such an ask. */
    @Nullable
    public static Ref<EntityStore> asker() {
        return ASKER.get();
    }
}
