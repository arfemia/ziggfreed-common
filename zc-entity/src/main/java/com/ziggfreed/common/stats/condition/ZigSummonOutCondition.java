package com.ziggfreed.common.stats.condition;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.entity.CreatureOwners;
import com.ziggfreed.common.util.Internal;

/**
 * An entity condition: does the entity have at least {@code Min} live creatures of its own out (its summons, turrets
 * and pets: every creature claimed under it in {@link CreatureOwners}, the engine's deployables included), within
 * {@code Radius} blocks of it when written? {@code Inverse}: while it has fewer. Registered into the engine's entity
 * condition map as {@value #TYPE_NAME} (R700). A mod's own creature counts once that mod claims it.
 *
 * <pre>{@code
 * { "Id": "ZigSummonOut" }                      // a summon, a turret or a pet of yours is out
 * { "Id": "ZigSummonOut", "Min": 2, "Radius": 16 }
 * }</pre>
 */
@Internal
public final class ZigSummonOutCondition extends Condition {

    /** The authored {@code "Id"} name. */
    public static final String TYPE_NAME = "ZigSummonOut";

    @Nullable
    private Integer min;
    @Nullable
    private Double radius;

    private static final class Holder {
        static final BuilderCodec<ZigSummonOutCondition> CODEC = BuilderCodec.builder(
                        ZigSummonOutCondition.class, ZigSummonOutCondition::new, Condition.BASE_CODEC)
                .documentation("Holds while the entity has creatures of its own out (summons, turrets, pets). Inverse: "
                        + "while it has fewer than Min.")
                .append(new KeyedCodec<>("Min", Codec.INTEGER, false), (c, v) -> c.min = v, c -> c.min)
                .metadata(EditorSchema.defaultValue(1))
                .documentation("How many of its creatures must be out. 1 when unauthored.")
                .add()
                .append(new KeyedCodec<>("Radius", Codec.DOUBLE, false), (c, v) -> c.radius = v, c -> c.radius)
                .documentation("Only creatures within this many blocks of the entity count. Any distance when "
                        + "unauthored.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigSummonOutCondition> codec() {
        return Holder.CODEC;
    }

    /**
     * Make the engine's entity conditions know this kind when nothing has registered it yet: a consumer's file read
     * before setup (a unit-test JVM, which never runs setup) still decodes. Idempotent.
     */
    public static void ensureKnown() {
        if (Condition.CODEC.getCodecFor(TYPE_NAME) == null) {
            Condition.CODEC.register(TYPE_NAME, ZigSummonOutCondition.class, codec());
        }
    }

    /** How many creatures must be out, at least 1. */
    int min() {
        return min == null ? 1 : Math.max(1, min);
    }

    @Override
    public boolean eval0(@Nonnull ComponentAccessor<EntityStore> componentAccessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        try {
            UUIDComponent id = componentAccessor.getComponent(ref, UUIDComponent.getComponentType());
            UUID owner = id == null ? null : id.getUuid();
            List<Ref<EntityStore>> out = CreatureOwners.owned(owner);
            int need = min();
            if (out.size() < need) {
                return false;
            }
            if (radius == null || !Double.isFinite(radius)) {
                return true;
            }
            Vector3d at = Nearby.positionOf(componentAccessor, ref);
            if (at == null) {
                return false;
            }
            double reach = Math.max(0.0, radius);
            int near = 0;
            for (Ref<EntityStore> creature : out) {
                if (creature.getStore() != ref.getStore()) {
                    continue;
                }
                Vector3d there = Nearby.positionOf(componentAccessor, creature);
                if (there != null && there.distance(at) <= reach && ++near >= need) {
                    return true;
                }
            }
            return false;
        } catch (Throwable t) {
            return false;
        }
    }
}
