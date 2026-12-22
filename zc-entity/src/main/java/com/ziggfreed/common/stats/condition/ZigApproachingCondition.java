package com.ziggfreed.common.stats.condition;

import java.time.Instant;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.util.Internal;

/**
 * An entity condition about an entity and the one asking about it ({@link HitTargets#asker}): is the entity moving
 * across the ground toward the asker, at least {@code MinSpeed} blocks a second of its horizontal speed pointed at
 * them? Asked about another entity on a holder's behalf: a hit's target inside {@code ZigHitTarget} (the attacker
 * asking), a conditional stat's or a proc's {@code Target} group (the holder asking). With no one asking (an effect's
 * {@code ApplyConditions}, a holder's own {@code While}) it never holds, whatever its {@code Inverse} says. A player's
 * speed is the one their client last reported, a creature's the server's own, as {@code ZigMoving} reads it.
 * Registered into the engine's entity condition map as {@value #TYPE_NAME} (R700).
 *
 * <pre>{@code
 * { "Id": "ZigHitTarget", "Conditions": [ { "Id": "ZigApproaching" } ] }   // a hit on a foe coming at you
 * }</pre>
 */
@Internal
public final class ZigApproachingCondition extends Condition {

    /** The authored {@code "Id"} name. */
    public static final String TYPE_NAME = "ZigApproaching";

    /** The speed toward the asker, blocks a second, from which an entity counts as coming at them unless written. */
    public static final double DEFAULT_MIN_SPEED = 1.0;

    @Nullable
    private Double minSpeed;

    private static final class Holder {
        static final BuilderCodec<ZigApproachingCondition> CODEC = BuilderCodec.builder(
                        ZigApproachingCondition.class, ZigApproachingCondition::new, Condition.BASE_CODEC)
                .documentation("Holds while the entity moves toward the one asking about it (the attacker, inside "
                        + "ZigHitTarget; the holder, in a Target group). Never holds when no one asks. Inverse: while "
                        + "it does not.")
                .append(new KeyedCodec<>("MinSpeed", Codec.DOUBLE, false), (c, v) -> c.minSpeed = v, c -> c.minSpeed)
                .metadata(EditorSchema.defaultValue(DEFAULT_MIN_SPEED))
                .documentation("How fast, in blocks a second, the entity must move toward the one asking (the part of "
                        + "its speed across the ground pointed at them). 1 when unauthored.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigApproachingCondition> codec() {
        return Holder.CODEC;
    }

    /**
     * Make the engine's entity conditions know this kind when nothing has registered it yet: a consumer's file read
     * before setup (a unit-test JVM, which never runs setup) still decodes. Idempotent.
     */
    public static void ensureKnown() {
        if (Condition.CODEC.getCodecFor(TYPE_NAME) == null) {
            Condition.CODEC.register(TYPE_NAME, ZigApproachingCondition.class, codec());
        }
    }

    /** The threshold, 0 or more. */
    public double minSpeed() {
        return minSpeed == null || !Double.isFinite(minSpeed) ? DEFAULT_MIN_SPEED : Math.max(0.0, minSpeed);
    }

    /** With no one asking it never holds, its {@code Inverse} included. */
    @Override
    public boolean eval(@Nonnull ComponentAccessor<EntityStore> componentAccessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        Ref<EntityStore> asker = HitTargets.asker();
        if (asker == null || !asker.isValid() || Nearby.same(asker, ref)) {
            return false;
        }
        return inverse != towardAsker(componentAccessor, ref, asker);
    }

    @Override
    public boolean eval0(@Nonnull ComponentAccessor<EntityStore> componentAccessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        Ref<EntityStore> asker = HitTargets.asker();
        return asker != null && asker.isValid() && !Nearby.same(asker, ref)
                && towardAsker(componentAccessor, ref, asker);
    }

    /** Is {@code ref} moving toward {@code asker} at least {@link #minSpeed()}? False when it cannot tell. */
    private boolean towardAsker(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Ref<EntityStore> asker) {
        try {
            Velocity velocity = accessor.getComponent(ref, Velocity.getComponentType());
            Vector3d from = Nearby.positionOf(accessor, ref);
            Vector3d to = Nearby.positionOf(accessor, asker);
            if (velocity == null || from == null || to == null) {
                return false;
            }
            boolean player = accessor.getComponent(ref, PlayerRef.getComponentType()) != null;
            Vector3d v = player ? velocity.getClientVelocity() : velocity.getVelocity();
            return speedToward(v.x, v.z, to.x - from.x, to.z - from.z) >= minSpeed();
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * The part of a horizontal velocity ({@code vx}, {@code vz}) pointed along the horizontal offset ({@code dx},
     * {@code dz}), blocks a second; 0 when the two stand on one spot. Pure.
     */
    static double speedToward(double vx, double vz, double dx, double dz) {
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length < 1.0e-6) {
            return 0.0;
        }
        return (vx * dx + vz * dz) / length;
    }
}
