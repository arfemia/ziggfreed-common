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
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.world.DropAhead;

/**
 * An entity condition: is there open air straight under the entity's feet, {@code Min} blocks of it or more? It counts
 * the open cells below the feet down to the first solid block (zc-core's {@link DropAhead#openBelow}, where only a
 * solid block is ground, so water and plants count as open), so it holds high on a scaffold, a bridge or a ledge's lip
 * and never on the ground, whatever the world height ({@code ZigHeight} reads that). Registered into the engine's
 * entity condition map as {@value #TYPE_NAME} (R700), so a bound grant's {@code While}, a held effect's {@code Holder}
 * and an effect's {@code ApplyConditions} may all name it.
 *
 * <pre>{@code
 * { "Id": "ZigAirBelow", "Min": 12 }   // 12 or more blocks of air under the feet
 * }</pre>
 */
@Internal
public final class ZigAirBelowCondition extends Condition {

    /** The authored {@code "Id"} name. */
    public static final String TYPE_NAME = "ZigAirBelow";

    /** The air it asks about when unwritten, in blocks. */
    static final int DEFAULT_MIN = 4;

    @Nullable
    private Integer min;

    private static final class Holder {
        static final BuilderCodec<ZigAirBelowCondition> CODEC = BuilderCodec.builder(
                        ZigAirBelowCondition.class, ZigAirBelowCondition::new, Condition.BASE_CODEC)
                .documentation("Holds while Min blocks or more of open air lie straight under the entity's feet, down "
                        + "to the first solid block (water and plants count as open). Never holds on the ground.")
                .append(new KeyedCodec<>("Min", Codec.INTEGER, false), (c, v) -> c.min = v, c -> c.min)
                .metadata(EditorSchema.defaultValue((long) DEFAULT_MIN))
                .documentation("How many blocks of air under the feet it asks for, at least 1, at most "
                        + DropAhead.MAX_DEPTH + ". Defaults to " + DEFAULT_MIN + ".")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigAirBelowCondition> codec() {
        return Holder.CODEC;
    }

    /** The air asked about, as written or the default, held to 1 to {@link DropAhead#MAX_DEPTH}. */
    int min() {
        int asked = min == null ? DEFAULT_MIN : min;
        return Math.max(1, Math.min(DropAhead.MAX_DEPTH, asked));
    }

    @Override
    public boolean eval0(@Nonnull ComponentAccessor<EntityStore> componentAccessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        try {
            Vector3d at = Nearby.positionOf(componentAccessor, ref);
            if (at == null) {
                return false;
            }
            World world = componentAccessor.getExternalData().getWorld();
            int want = min();
            return world != null && DropAhead.openBelow(world, at, want) >= want;
        } catch (Throwable t) {
            return false;
        }
    }
}
