package com.ziggfreed.common.stats.condition;

import java.time.Instant;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.util.Internal;

/**
 * An entity condition that holds only on a hit a projectile dealt after bouncing at least {@code MinBounces} times
 * (the engine's own count on the projectile's standard physics: a thrown bomb skipping off the ground before it goes
 * off, its blast or its strike), and never outside a hit, whatever its {@code Inverse} says. Registered into the
 * engine's entity condition map as {@value #TYPE_NAME} (R700). It is hit-aware ({@link HitAwareCondition}), so a bound
 * grant naming it counts hit by hit. {@code Inverse}: a projectile's hit before it bounced that often (a hit no
 * projectile dealt still never holds).
 *
 * <pre>{@code
 * { "Kind": "Stat", "Stat": "DamageBonus", "Add": 6, "While": [ { "Id": "ZigBounced" } ] }
 * }</pre>
 */
@Internal
public final class ZigBouncedCondition extends Condition implements HitAwareCondition {

    /** The authored {@code "Id"} name. */
    public static final String TYPE_NAME = "ZigBounced";

    @Nullable
    private Integer minBounces;

    private static final class Holder {
        static final BuilderCodec<ZigBouncedCondition> CODEC = BuilderCodec.builder(
                        ZigBouncedCondition.class, ZigBouncedCondition::new, Condition.BASE_CODEC)
                .documentation("Holds only on a hit a projectile dealt after it bounced (a bomb skipping off the "
                        + "ground before it goes off), never outside a hit. Inverse: a projectile's hit before it "
                        + "bounced that often.")
                .append(new KeyedCodec<>("MinBounces", Codec.INTEGER, false), (c, v) -> c.minBounces = v,
                        c -> c.minBounces)
                .metadata(EditorSchema.defaultValue(1))
                .documentation("How many times the projectile must have bounced. 1 when unauthored.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigBouncedCondition> codec() {
        return Holder.CODEC;
    }

    /**
     * Make the engine's entity conditions know this kind when nothing has registered it yet: a consumer's file read
     * before setup (a unit-test JVM, which never runs setup) still decodes. Idempotent.
     */
    public static void ensureKnown() {
        if (Condition.CODEC.getCodecFor(TYPE_NAME) == null) {
            Condition.CODEC.register(TYPE_NAME, ZigBouncedCondition.class, codec());
        }
    }

    /** How many bounces count, at least 1. */
    int minBounces() {
        return minBounces == null ? 1 : Math.max(1, minBounces);
    }

    /** Outside a hit it never holds, its {@code Inverse} included. */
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
        if (ProjectileHits.projectileOf(damage) == null) {
            return false;
        }
        return inverse != (ProjectileHits.bounces(accessor, damage) >= minBounces());
    }
}
