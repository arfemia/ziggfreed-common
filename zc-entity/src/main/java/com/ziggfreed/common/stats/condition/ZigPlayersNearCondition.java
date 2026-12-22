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
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.util.Internal;

/**
 * An entity condition: how many of its allies are near it? An ally is another living player zc-core's one ally rule
 * names (R859: the player's party, else any other player while the world's PvP is off; a creature has none), within
 * {@code Radius} blocks, meeting every one of {@code Conditions} (each asked of that player: one under half health).
 * It holds while the count is at least {@code Min} and, when written, at most {@code Max}. Registered into the engine's
 * entity condition map as {@value #TYPE_NAME} (R700).
 *
 * <pre>{@code
 * { "Id": "ZigPlayersNear", "Radius": 8 }
 * { "Id": "ZigPlayersNear", "Radius": 8,
 *   "Conditions": [ { "Id": "ZigStatPercent", "Stat": "Health", "Below": 50 } ] }
 * }</pre>
 */
@Internal
public final class ZigPlayersNearCondition extends Condition implements ActWords.Holding {

    /** The authored {@code "Id"} name. */
    public static final String TYPE_NAME = "ZigPlayersNear";

    /** The radius in blocks unless written. */
    public static final double DEFAULT_RADIUS = 8.0;

    @Nullable
    private Double radius;
    @Nullable
    private Integer min;
    @Nullable
    private Integer max;
    @Nullable
    private Condition[] conditions;
    @Nullable
    private Boolean friends;

    private static final class Holder {
        static final BuilderCodec<ZigPlayersNearCondition> CODEC = BuilderCodec.builder(
                        ZigPlayersNearCondition.class, ZigPlayersNearCondition::new, Condition.BASE_CODEC)
                .documentation("Holds while the number of the entity's allies near it is inside a range: the other "
                        + "living players in its party, else every other player while the world's PvP is off. A "
                        + "creature has no allies.")
                .append(new KeyedCodec<>("Radius", Codec.DOUBLE, false), (c, v) -> c.radius = v, c -> c.radius)
                .metadata(EditorSchema.defaultValue(DEFAULT_RADIUS))
                .documentation("How far, in blocks, an ally counts. 8 when unauthored.")
                .add()
                .append(new KeyedCodec<>("Min", Codec.INTEGER, false), (c, v) -> c.min = v, c -> c.min)
                .metadata(EditorSchema.defaultValue(1L))
                .documentation("The fewest allies for it to hold. 1 when unauthored.")
                .add()
                .append(new KeyedCodec<>("Max", Codec.INTEGER, false), (c, v) -> c.max = v, c -> c.max)
                .documentation("The most allies for it to hold. No limit when unauthored.")
                .add()
                .append(new KeyedCodec<>("Conditions", new ArrayCodec<>(Condition.CODEC, Condition[]::new), false),
                        (c, v) -> c.conditions = v, c -> c.conditions)
                .documentation("Entity conditions each ally must meet to count, asked of that ally. Every ally "
                        + "counts when unauthored.")
                .add()
                .append(new KeyedCodec<>("Friends", Codec.BOOLEAN, false), (c, v) -> c.friends = v, c -> c.friends)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the creatures that act for the entity or for one of its allies (a pet or "
                        + "summon of theirs or their party's) count too, asked the same Conditions. False when "
                        + "unauthored: players alone.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigPlayersNearCondition> codec() {
        return Holder.CODEC;
    }

    /** The radius, 0 or more. */
    public double radius() {
        return radius == null || !Double.isFinite(radius) ? DEFAULT_RADIUS : Math.max(0.0, radius);
    }

    /** As a grant's holder state: "with 1 or more allies within 8 blocks", turned around by Inverse. */
    @Nonnull
    @Override
    public Message holdingWords() {
        return ActWords.near("allies", min == null ? 1 : Math.max(0, min), max == null ? null : Math.max(0, max),
                radius(), conditions, inverse);
    }

    @Override
    public boolean eval0(@Nonnull ComponentAccessor<EntityStore> componentAccessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        int lowest = min == null ? 1 : Math.max(0, min);
        Integer highest = max == null ? null : Math.max(0, max);
        int stopAt = highest == null ? lowest : highest + 1;
        if (stopAt <= 0) {
            return lowest <= 0;
        }
        int count = Nearby.players(componentAccessor, ref, radius(), conditions, currentTime, stopAt);
        if (Boolean.TRUE.equals(friends) && count < stopAt) {
            count += Nearby.alliedOwnedAround(componentAccessor, ref, Nearby.positionOf(componentAccessor, ref),
                    radius(), conditions, currentTime, stopAt - count).size();
        }
        return ZigFoesNearCondition.inRange(count, lowest, highest);
    }
}
