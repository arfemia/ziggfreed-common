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
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.world.DropAhead;

/**
 * An entity condition: does the ground fall away ahead of the entity? It walks from the feet along the entity's level
 * facing (its head's yaw), following the ground as a walker would, and holds when within {@code Reach} blocks a fall
 * of {@code Min} blocks or more opens (zc-core's {@link DropAhead}, the one read the ground guide's flash shares). A
 * wall ahead ends the walk with no drop. Registered into the engine's entity condition map as {@value #TYPE_NAME}
 * (R700), so a held effect's {@code Holder}, a bound grant's {@code While} and an effect's {@code ApplyConditions} may
 * all name it.
 *
 * <pre>{@code
 * { "Id": "ZigDropAhead", "Min": 5, "Reach": 4 }   // a fall of 5 blocks or more within 4 blocks ahead
 * }</pre>
 */
public final class ZigDropAheadCondition extends Condition {

    /** The authored {@code "Id"} name. */
    public static final String TYPE_NAME = "ZigDropAhead";

    /** The fall it asks about when unwritten, in blocks. */
    static final int DEFAULT_MIN = 4;

    /** How far ahead it looks when unwritten, in blocks. */
    static final double DEFAULT_REACH = 4.0;

    @Nullable
    private Integer min;
    @Nullable
    private Double reach;

    private static final class Holder {
        static final BuilderCodec<ZigDropAheadCondition> CODEC = BuilderCodec.builder(
                        ZigDropAheadCondition.class, ZigDropAheadCondition::new, Condition.BASE_CODEC)
                .documentation("Holds while the ground ahead of the entity, along its level facing, falls away by Min "
                        + "blocks or more within Reach blocks. A wall ahead ends the look with no drop.")
                .append(new KeyedCodec<>("Min", Codec.INTEGER, false), (c, v) -> c.min = v, c -> c.min)
                .metadata(EditorSchema.defaultValue((long) DEFAULT_MIN))
                .documentation("How many blocks the ground must fall away to count, at least 1, at most "
                        + DropAhead.MAX_DEPTH + ". Defaults to " + DEFAULT_MIN + ".")
                .add()
                .append(new KeyedCodec<>("Reach", Codec.DOUBLE, false), (c, v) -> c.reach = v, c -> c.reach)
                .metadata(EditorSchema.defaultValue(DEFAULT_REACH))
                .documentation("How far ahead the drop may open, in blocks, at most " + (int) DropAhead.MAX_REACH
                        + ". Defaults to " + DEFAULT_REACH + ".")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigDropAheadCondition> codec() {
        return Holder.CODEC;
    }

    /** The fall asked about, as written or the default. */
    int min() {
        return min == null ? DEFAULT_MIN : min;
    }

    /** The reach, as written or the default. */
    double reach() {
        return reach == null ? DEFAULT_REACH : reach;
    }

    @Override
    public boolean eval0(@Nonnull ComponentAccessor<EntityStore> componentAccessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        try {
            Vector3d at = Nearby.positionOf(componentAccessor, ref);
            HeadRotation head = componentAccessor.getComponent(ref, HeadRotation.getComponentType());
            Vector3d look = head == null ? null : head.getDirection();
            if (at == null || look == null) {
                return false;
            }
            World world = componentAccessor.getExternalData().getWorld();
            return world != null && DropAhead.find(world, at, look.x, look.z, reach(), min()) != null;
        } catch (Throwable t) {
            return false;
        }
    }
}
