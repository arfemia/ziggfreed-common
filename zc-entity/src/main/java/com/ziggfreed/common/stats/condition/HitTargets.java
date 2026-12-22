package com.ziggfreed.common.stats.condition;

import java.time.Instant;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.Internal;

/**
 * Who a hit lands on, and who is asking about them: the two reads a target-side condition needs that the engine's
 * {@link Condition#eval} signature cannot carry.
 *
 * <p>The hit's target: {@link ConditionalStatSystems.HitTargetStamp}, in the engine's Gather damage group (which runs
 * before every Filter and Inspect step), notes on each damage the entity it is applied to ({@link HitReads#noteTarget},
 * the one note), so a hit-aware condition asked about that damage later ({@link HitAwareCondition#evalOnHit}, which
 * names only the attacker) reads its target through {@link #of}, the same note {@link HitReads#targetOf} reads. A
 * damage no stamp reached (one read before the damage event ran) names none.
 *
 * <p>The asker: a list of conditions asked ABOUT another entity on behalf of a holder (a {@code ZigHitTarget}'s
 * {@code Conditions} about the hit's target, a conditional stat's or a proc's {@code Target} group) runs inside
 * {@link #allHoldAbout}, which names the holder for the length of that ask, so a condition about the relation between
 * the two ({@code ZigApproaching}: is this creature coming at the one asking?) reads it through {@link #asker}. Outside
 * such an ask there is none. Both are world-thread reads.
 */
@Internal
public final class HitTargets {

    /** The holder the conditions now being asked about another entity are asked for, or null outside such an ask. */
    private static final ThreadLocal<Ref<EntityStore>> ASKER = new ThreadLocal<>();

    private HitTargets() {
    }

    /** The entity {@code damage} lands on, as the stamp noted it, or null when none did. Never throws. */
    @Nullable
    public static Ref<EntityStore> of(@Nonnull Damage damage) {
        return HitReads.targetOf(damage);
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
