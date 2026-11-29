package com.ziggfreed.common.effect.ground;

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
 * An entity condition: does the entity stand inside a live ground zone ({@link GroundZones#standsIn}) of one of
 * {@code Zones} (any of them when unwritten) whose owner is, as asked, the entity itself ({@code Own}), one of its
 * allies ({@code Allies}) or one of its foes ({@code Foes}); any owner when none is asked. So "while you stand in your
 * own smoke" is a held effect or a bound grant whose {@code While} names it, and "a foe in your zone" is a proc's
 * {@code Target} asking it with {@code Foes}. {@code Inverse}: while it stands in none. Registered into the engine's
 * entity condition map as {@value #TYPE_NAME} (R700).
 *
 * <pre>{@code
 * { "Id": "ZigInGround", "Zones": [ "My_Pack_Smoke" ], "Own": true, "Allies": true }
 * }</pre>
 */
public final class ZigInGroundCondition extends Condition {

    /** The authored {@code "Id"} name. */
    public static final String TYPE_NAME = "ZigInGround";

    @Nullable
    private String[] zones;
    @Nullable
    private Boolean own;
    @Nullable
    private Boolean allies;
    @Nullable
    private Boolean foes;

    private static final class Holder {
        static final BuilderCodec<ZigInGroundCondition> CODEC = BuilderCodec.builder(
                        ZigInGroundCondition.class, ZigInGroundCondition::new, Condition.BASE_CODEC)
                .documentation("Holds while the entity stands inside a live ground zone (a ZigGround deployable) of "
                        + "one of Zones, owned as asked. Inverse: while it stands in none.")
                .append(new KeyedCodec<>("Zones", new ArrayCodec<>(Codec.STRING, String[]::new), false),
                        (c, v) -> c.zones = v, c -> c.zones)
                .documentation("Ground zone ids (Server/ZiggfreedCommon/GroundZones), any case. Any zone when "
                        + "unauthored.")
                .add()
                .append(new KeyedCodec<>("Own", Codec.BOOLEAN, false), (c, v) -> c.own = v, c -> c.own)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: a zone the entity placed itself counts. False when unauthored.")
                .add()
                .append(new KeyedCodec<>("Allies", Codec.BOOLEAN, false), (c, v) -> c.allies = v, c -> c.allies)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: a zone one of its allies placed counts. False when unauthored.")
                .add()
                .append(new KeyedCodec<>("Foes", Codec.BOOLEAN, false), (c, v) -> c.foes = v, c -> c.foes)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: a zone one of its foes placed counts (a creature in a player's mine field). "
                        + "With none of Own, Allies and Foes written, a zone of any owner counts.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigInGroundCondition> codec() {
        return Holder.CODEC;
    }

    /**
     * Make the engine's entity conditions know this kind when nothing has registered it yet: a consumer's file read
     * before setup (a unit-test JVM, which never runs setup) still decodes. Idempotent.
     */
    public static void ensureKnown() {
        if (Condition.CODEC.getCodecFor(TYPE_NAME) == null) {
            Condition.CODEC.register(TYPE_NAME, ZigInGroundCondition.class, codec());
        }
    }

    @Override
    public boolean eval0(@Nonnull ComponentAccessor<EntityStore> componentAccessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        try {
            return GroundZones.standsIn(componentAccessor, ref, zones == null ? new String[0] : zones,
                    Boolean.TRUE.equals(own), Boolean.TRUE.equals(allies), Boolean.TRUE.equals(foes));
        } catch (Throwable t) {
            return false;
        }
    }
}
