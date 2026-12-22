package com.ziggfreed.common.proc;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.protocol.ColorLight;
import com.ziggfreed.common.asset.EditorDataSets;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.util.Internal;

/**
 * A light a talent gives, the engine's own {@code DynamicLight} (the light a dropped torch carries): its colour and
 * radius as an item's or a block's own {@code Light} writes them. A held effect's {@code Light} puts it on the holder
 * (and the allies its {@code Reach} reaches) while it is on, reading {@code Color} and {@code Radius}; a proc's
 * {@code Light} action sets it at a point for {@code Seconds}: where a missed projectile landed, else the moment's target
 * with {@code OnTarget}, else the holder's feet.
 *
 * <pre>{@code
 * "Light": { "Color": "#fd9", "Radius": { "Base": 12 }, "Seconds": { "Base": 20 } }
 * }</pre>
 */
@Internal
public final class LightSpec {

    /** The colour unless written: a torch's warm light. */
    public static final String DEFAULT_COLOR = "#fc8";

    /** The radius unless written. */
    public static final double DEFAULT_RADIUS = 8.0;

    /** The widest a light shines, whatever its radius says (the engine carries it in a byte; a brazier is 12). */
    public static final double RADIUS_CAP = 24.0;

    /** How long a light at a point lasts unless written, in seconds. */
    public static final double DEFAULT_SECONDS = 20.0;

    /** The longest a light at a point lasts, whatever its seconds say. */
    public static final double SECONDS_CAP = 600.0;

    @Nullable protected String color;
    @Nullable protected FactorFormula radius;
    @Nullable protected FactorFormula seconds;
    @Nullable protected Boolean onTarget;

    public static final BuilderCodec<LightSpec> CODEC = BuilderCodec.builder(LightSpec.class, LightSpec::new)
            .appendInherited(new KeyedCodec<>("Color", Codec.STRING, false),
                    (o, v) -> o.color = v, o -> o.color, (o, p) -> o.color = p.color)
            .metadata(EditorSchema.defaultValue(DEFAULT_COLOR))
            .documentation("The light's colour as an item's own Light writes it: #rgb, each digit how bright that "
                    + "channel shines (#fc8 a torch's warm light), or #rrggbb. A torch's warm light when unauthored.")
            .add()
            .appendInherited(new KeyedCodec<>("Radius", FactorFormula.codec(EditorDataSets.FACTORS), false),
                    (o, v) -> o.radius = v, o -> o.radius, (o, p) -> o.radius = p.radius)
            .documentation("How far it shines, as an item's own Light Radius (a brazier's is 12), a formula read with "
                    + "the holder as subject, never past 24. 8 when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Seconds", FactorFormula.codec(EditorDataSets.FACTORS), false),
                    (o, v) -> o.seconds = v, o -> o.seconds, (o, p) -> o.seconds = p.seconds)
            .documentation("For a proc's light at a point: how long it lasts, a formula, never past 600. A held "
                    + "effect's light lasts while the effect is on, whatever this says. 20 when unauthored.").add()
            .appendInherited(new KeyedCodec<>("OnTarget", Codec.BOOLEAN, false),
                    (o, v) -> o.onTarget = v, o -> o.onTarget, (o, p) -> o.onTarget = p.onTarget)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("For a proc's light at a point: true sets it where the moment's target stands. A missed "
                    + "projectile's light is always where it landed. False when unauthored: at the holder's feet.")
            .add()
            .build();

    public LightSpec() {
    }

    @Nullable
    public FactorFormula radius() {
        return radius;
    }

    @Nullable
    public FactorFormula seconds() {
        return seconds;
    }

    public boolean onTarget() {
        return Boolean.TRUE.equals(onTarget);
    }

    /** The engine's light for this colour at {@code radiusBlocks} (held to [0, {@value #RADIUS_CAP}]). */
    @Nonnull
    public ColorLight light(double radiusBlocks) {
        return light(color, radiusBlocks);
    }

    /**
     * The engine's light for {@code hex} (#rgb, each digit a channel's brightness, or #rrggbb, each pair read down to
     * that scale as the engine's own parse does; a torch's warm light when unreadable) at {@code radiusBlocks}. Pure.
     */
    @Nonnull
    static ColorLight light(@Nullable String hex, double radiusBlocks) {
        byte radius = (byte) Math.round(Math.max(0.0, Math.min(RADIUS_CAP,
                Double.isFinite(radiusBlocks) ? radiusBlocks : DEFAULT_RADIUS)));
        int[] rgb = channels(hex);
        if (rgb == null) {
            rgb = channels(DEFAULT_COLOR);
        }
        return new ColorLight(radius, (byte) rgb[0], (byte) rgb[1], (byte) rgb[2]);
    }

    /** {@code hex}'s three channels, each 0 to 15, or null when it is no #rgb or #rrggbb colour. Pure. */
    @Nullable
    static int[] channels(@Nullable String hex) {
        if (hex == null) {
            return null;
        }
        String digits = hex.trim();
        if (digits.startsWith("#")) {
            digits = digits.substring(1);
        }
        for (int i = 0; i < digits.length(); i++) {
            if (Character.digit(digits.charAt(i), 16) < 0) {
                return null;
            }
        }
        if (digits.length() == 3) {
            return new int[] {Character.digit(digits.charAt(0), 16), Character.digit(digits.charAt(1), 16),
                    Character.digit(digits.charAt(2), 16)};
        }
        if (digits.length() == 6) {
            return new int[] {Integer.parseInt(digits.substring(0, 2), 16) / 17,
                    Integer.parseInt(digits.substring(2, 4), 16) / 17, Integer.parseInt(digits.substring(4, 6), 16) / 17};
        }
        return null;
    }
}
