package com.ziggfreed.common.stats.condition;

import java.time.Instant;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.Internal;

/**
 * An entity condition that holds only on a hit whose target meets every one of its {@code Conditions} (the engine's
 * entity conditions and the library's, asked of the entity the hit lands on, {@link HitTargets#of}, on behalf of the
 * attacker, so a condition about the two, {@code ZigApproaching}, reads the attacker as the one asking), and never
 * outside a hit, whatever its {@code Inverse} says. Registered into the engine's entity condition map as
 * {@value #TYPE_NAME} (R700). It is hit-aware ({@link HitAwareCondition}), so a bound grant naming it never sits on its
 * stat: the bound hit term pays the grant on each hit whose target meets them where its other conditions hold, and a
 * proc whose {@code Holder} names it fires only on such a hit. So "you deal more to a guarding foe, a foe coming at
 * you, a stunned or a marked foe" is a shared stat ({@code DamageBonus}, {@code CritChance}) bound {@code While} this,
 * never a stat type of its own. {@code Inverse} turns the answer around: a hit whose target does not meet them (a hit
 * whose target is not known still never holds).
 *
 * <pre>{@code
 * { "Kind": "Stat", "Stat": "DamageBonus", "Add": 5,
 *   "While": [ { "Id": "ZigHitTarget", "Conditions": [ { "Id": "Wielding" } ] } ] }
 * }</pre>
 */
@Internal
public final class ZigHitTargetCondition extends Condition implements HitAwareCondition {

    /** The authored {@code "Id"} name. */
    public static final String TYPE_NAME = "ZigHitTarget";

    @Nullable
    private Condition[] conditions;

    private static final class Holder {
        static final BuilderCodec<ZigHitTargetCondition> CODEC = BuilderCodec.builder(
                        ZigHitTargetCondition.class, ZigHitTargetCondition::new, Condition.BASE_CODEC)
                .documentation("Holds only on a hit whose target meets every one of these conditions, never outside a "
                        + "hit: a bound grant naming it counts hit by hit against such a foe and never sits on its "
                        + "stat. Inverse: a hit whose target does not meet them.")
                .append(new KeyedCodec<>("Conditions", new ArrayCodec<>(Condition.CODEC, Condition[]::new), false),
                        (c, v) -> c.conditions = v, c -> c.conditions)
                .documentation("The entity conditions asked of the hit's target (the engine's, such as Wielding or "
                        + "HasEffect, and the library's), all of which must hold; a condition about the target and "
                        + "the attacker together (ZigApproaching) reads the attacker as the one asking. Any target "
                        + "when unauthored.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigHitTargetCondition> codec() {
        return Holder.CODEC;
    }

    /**
     * Make the engine's entity conditions know this kind when nothing has registered it yet: a consumer's file read
     * before setup (a unit-test JVM, which never runs setup) still decodes. On a server the library's setup has
     * registered it first, so this does nothing. Idempotent.
     */
    public static void ensureKnown() {
        if (Condition.CODEC.getCodecFor(TYPE_NAME) == null) {
            Condition.CODEC.register(TYPE_NAME, ZigHitTargetCondition.class, codec());
        }
    }

    /** Outside a hit it never holds, its {@code Inverse} included: there is no one the hit lands on. */
    @Override
    public boolean eval(@Nonnull ComponentAccessor<EntityStore> componentAccessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        return false;
    }

    @Override
    public boolean eval0(@Nonnull ComponentAccessor<EntityStore> componentAccessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        return false;
    }

    @Override
    public boolean evalOnHit(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> attacker,
            @Nonnull Damage damage, @Nonnull Instant now) {
        Ref<EntityStore> target = HitTargets.of(damage);
        if (target == null || !target.isValid()) {
            return false;
        }
        return inverse != HitTargets.allHoldAbout(accessor, target, attacker, conditions, now);
    }

    /** The conditions as written (null when unauthored), for an audit or a test. */
    @Nullable
    Condition[] conditions() {
        return conditions;
    }
}
