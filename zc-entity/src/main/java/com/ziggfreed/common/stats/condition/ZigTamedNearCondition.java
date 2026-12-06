package com.ziggfreed.common.stats.condition;

import java.time.Instant;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;

/**
 * An entity condition: how many tamed creatures are near it? Anyone's tamed animals ({@link Nearby#tamedAround}'s
 * reading: the tamed roles' NPC group, and every creature some player owns through zc-core's creature-owner seam), or
 * with {@code Owned} only the creatures acting for the entity itself ({@link Nearby#ownedAround}), within
 * {@code Radius} blocks, meeting every one of {@code Conditions} (asked of each creature). It holds while the count is
 * at least {@code Min} and, when written, at most {@code Max}. Spatial, so a bound grant reads it from the holder's
 * memo ({@link BoundGrants#isSpatial}). Registered into the engine's entity condition map as {@value #TYPE_NAME}.
 *
 * <pre>{@code
 * { "Id": "ZigTamedNear", "Radius": 24, "Min": 10 }               // ten or more tamed animals within 24
 * { "Id": "ZigTamedNear", "Radius": 8, "Min": 1, "Owned": true }  // one of your own creatures within 8
 * }</pre>
 */
public final class ZigTamedNearCondition extends Condition {

    /** The authored {@code "Id"} name. */
    public static final String TYPE_NAME = "ZigTamedNear";

    /** The radius in blocks unless written. */
    public static final double DEFAULT_RADIUS = 16.0;

    /** The farthest it counts, in blocks. */
    public static final double RADIUS_CAP = 64.0;

    /** The most creatures it ever counts, so a crowded pen costs one bounded walk. */
    static final int COUNT_CAP = 64;

    @Nullable
    private Double radius;
    @Nullable
    private Integer min;
    @Nullable
    private Integer max;
    @Nullable
    private Boolean owned;
    @Nullable
    private Condition[] conditions;

    private static final class Holder {
        static final BuilderCodec<ZigTamedNearCondition> CODEC = BuilderCodec.builder(
                        ZigTamedNearCondition.class, ZigTamedNearCondition::new, Condition.BASE_CODEC)
                .documentation("Holds while the number of tamed creatures near the entity is inside a range: anyone's "
                        + "tamed animals (the game's tamed roles, and every creature a player owns), or with Owned "
                        + "only the entity's own.")
                .append(new KeyedCodec<>("Radius", Codec.DOUBLE, false), (c, v) -> c.radius = v, c -> c.radius)
                .metadata(EditorSchema.defaultValue(DEFAULT_RADIUS))
                .documentation("How far, in blocks, a creature counts, never past 64. 16 when unauthored.")
                .add()
                .append(new KeyedCodec<>("Min", Codec.INTEGER, false), (c, v) -> c.min = v, c -> c.min)
                .metadata(EditorSchema.defaultValue(1L))
                .documentation("The fewest creatures for it to hold. 1 when unauthored; 0 with Max 0 means none near.")
                .add()
                .append(new KeyedCodec<>("Max", Codec.INTEGER, false), (c, v) -> c.max = v, c -> c.max)
                .documentation("The most creatures for it to hold. No limit when unauthored.")
                .add()
                .append(new KeyedCodec<>("Owned", Codec.BOOLEAN, false), (c, v) -> c.owned = v, c -> c.owned)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True counts only the creatures acting for the entity (its companions, summons and "
                        + "the animals it tamed). False when unauthored.")
                .add()
                .append(new KeyedCodec<>("Conditions", new ArrayCodec<>(Condition.CODEC, Condition[]::new), false),
                        (c, v) -> c.conditions = v, c -> c.conditions)
                .documentation("Entity conditions each creature must meet to count, asked of the creature. Every one "
                        + "counts when unauthored.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigTamedNearCondition> codec() {
        return Holder.CODEC;
    }

    /** The radius, held to [0, {@value #RADIUS_CAP}]. */
    public double radius() {
        return radius == null || !Double.isFinite(radius) ? DEFAULT_RADIUS
                : Math.max(0.0, Math.min(RADIUS_CAP, radius));
    }

    /** Does it count only the entity's own creatures? */
    public boolean owned() {
        return Boolean.TRUE.equals(owned);
    }

    @Override
    public boolean eval0(@Nonnull ComponentAccessor<EntityStore> componentAccessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        int lowest = min == null ? 1 : Math.max(0, min);
        Integer highest = max == null ? null : Math.max(0, max);
        int stopAt = Math.min(COUNT_CAP, highest == null ? lowest : highest + 1);
        if (stopAt <= 0) {
            return lowest <= 0;
        }
        int count = Nearby.tamed(componentAccessor, ref, radius(), owned(), conditions, currentTime, stopAt);
        return ZigFoesNearCondition.inRange(count, lowest, highest);
    }
}
