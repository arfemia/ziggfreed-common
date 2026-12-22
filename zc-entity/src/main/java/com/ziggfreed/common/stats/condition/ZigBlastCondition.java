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
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.util.Internal;

/**
 * An entity condition that holds only on a hit that is a projectile's blast (a thrown bomb going off: the engine's own
 * explosion, {@link ProjectileHits#isBlast}), and never outside a hit, whatever its {@code Inverse} says. Its knobs ask
 * more of the blast, each unauthored asking nothing: {@code MinDistance} and {@code MaxDistance}, how far from where the
 * blast went off the foe it struck stood; {@code MinFoes}, how many foes stood within {@code Radius} blocks of it (the
 * one struck among them: what the blast caught, read as the attacker's foes, {@code Nearby.foesAround}). Registered
 * into the engine's entity condition map as {@value #TYPE_NAME} (R700). It is hit-aware ({@link HitAwareCondition}),
 * so a bound grant naming it counts blast by blast; a step per foe caught is one bound grant per count (MinFoes 2, 3,
 * 4), never a stat of its own. {@code Inverse}: a blast that does not meet the knobs (a hit that is no blast still never
 * holds).
 *
 * <pre>{@code
 * { "Id": "ZigBlast", "MaxDistance": 1.5 }             // a foe right at the burst
 * { "Id": "ZigBlast", "MinFoes": 3, "Radius": 4 }      // a blast that caught three foes or more
 * }</pre>
 */
@Internal
public final class ZigBlastCondition extends Condition implements HitAwareCondition {

    /** The authored {@code "Id"} name. */
    public static final String TYPE_NAME = "ZigBlast";

    /** The reach, in blocks around the burst, in which {@code MinFoes} counts foes unless written. */
    public static final double DEFAULT_RADIUS = 4.0;

    @Nullable
    private Double minDistance;
    @Nullable
    private Double maxDistance;
    @Nullable
    private Integer minFoes;
    @Nullable
    private Double radius;

    /** The last blast's foe count on this thread, so the bound lists one blast asks share one walk. */
    private static final class LastCount {
        @Nullable Damage damage;
        double radius = Double.NaN;
        int needed;
        int count;
    }

    private static final ThreadLocal<LastCount> LAST = ThreadLocal.withInitial(LastCount::new);

    private static final class Holder {
        static final BuilderCodec<ZigBlastCondition> CODEC = BuilderCodec.builder(
                        ZigBlastCondition.class, ZigBlastCondition::new, Condition.BASE_CODEC)
                .documentation("Holds only on a hit that is a projectile's blast (a thrown bomb going off), never "
                        + "outside a hit. Its knobs ask more of the blast. Inverse: a blast that does not meet them.")
                .append(new KeyedCodec<>("MinDistance", Codec.DOUBLE, false), (c, v) -> c.minDistance = v,
                        c -> c.minDistance)
                .documentation("Only a foe at least this many blocks from where the blast went off. Any when "
                        + "unauthored.")
                .add()
                .append(new KeyedCodec<>("MaxDistance", Codec.DOUBLE, false), (c, v) -> c.maxDistance = v,
                        c -> c.maxDistance)
                .documentation("Only a foe at most this many blocks from where the blast went off. Any when "
                        + "unauthored.")
                .add()
                .append(new KeyedCodec<>("MinFoes", Codec.INTEGER, false), (c, v) -> c.minFoes = v, c -> c.minFoes)
                .documentation("Only a blast that caught at least this many foes: your foes standing within Radius "
                        + "blocks of where it went off, the one struck among them. Any blast when unauthored.")
                .add()
                .append(new KeyedCodec<>("Radius", Codec.DOUBLE, false), (c, v) -> c.radius = v, c -> c.radius)
                .metadata(EditorSchema.defaultValue(DEFAULT_RADIUS))
                .documentation("How far from where the blast went off MinFoes counts foes, in blocks. 4 when "
                        + "unauthored.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigBlastCondition> codec() {
        return Holder.CODEC;
    }

    /**
     * Make the engine's entity conditions know this kind when nothing has registered it yet: a consumer's file read
     * before setup (a unit-test JVM, which never runs setup) still decodes. Idempotent.
     */
    public static void ensureKnown() {
        if (Condition.CODEC.getCodecFor(TYPE_NAME) == null) {
            Condition.CODEC.register(TYPE_NAME, ZigBlastCondition.class, codec());
        }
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
        if (!ProjectileHits.isBlast(damage)) {
            return false;
        }
        return inverse != meets(accessor, attacker, damage, now);
    }

    /** Does the blast meet every written knob? */
    private boolean meets(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> attacker,
            @Nonnull Damage damage, @Nonnull Instant now) {
        boolean distance = minDistance != null || maxDistance != null;
        int needed = minFoes == null ? 0 : minFoes;
        if (!distance && needed <= 1) {
            return true;
        }
        Vector3d burst = ProjectileHits.burstPoint(accessor, damage);
        if (burst == null) {
            return false;
        }
        if (distance) {
            Ref<EntityStore> target = HitTargets.of(damage);
            Vector3d at = target == null || !target.isValid() ? null : Nearby.positionOf(accessor, target);
            if (at == null || !within(at.distance(burst), minDistance, maxDistance)) {
                return false;
            }
        }
        return needed <= 1 || caught(accessor, attacker, damage, burst, now, needed) >= needed;
    }

    /** Is {@code distance} inside the written bounds? Pure. */
    static boolean within(double distance, @Nullable Double min, @Nullable Double max) {
        return (min == null || distance >= min) && (max == null || distance <= max);
    }

    /** The foes within the radius of the burst, counted up to {@code needed}, one walk a blast and radius. */
    private int caught(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> attacker,
            @Nonnull Damage damage, @Nonnull Vector3d burst, @Nonnull Instant now, int needed) {
        double reach = radius == null || !Double.isFinite(radius) ? DEFAULT_RADIUS : Math.max(0.0, radius);
        LastCount last = LAST.get();
        if (last.damage == damage && last.radius == reach && last.needed >= needed) {
            return last.count;
        }
        int count = Nearby.foesAround(accessor, attacker, burst, reach, null, now, needed).size();
        last.damage = damage;
        last.radius = reach;
        last.needed = needed;
        last.count = count;
        return count;
    }
}
