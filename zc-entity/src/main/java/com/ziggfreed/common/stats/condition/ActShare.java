package com.ziggfreed.common.stats.condition;

import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.ziggfreed.common.asset.EditorSchema;

/**
 * The {@code Shared} group of an act condition: the grants whose act condition names the same {@code Id} pay together
 * at most {@code Max} on one act, in the stat's own units, whatever talents, gear sets and counters each add (a bonus
 * against one foe family that many skill trees and a set piece raise, held to +50% between them). A grant is in one
 * share at most, its first act condition's; with differing {@code Max} the smallest written holds. A share is held
 * per reading: on a hit each per-hit reader reads its stat once (the damage step every damage line of the hit
 * together), and at any other act each stat the reader reads is held on its own, so a share is written on one stat.
 * The plain stat's own ceiling still holds the whole payout after it (the damage step's {@code DamageBonusMax}).
 *
 * <pre>{@code
 * "Shared": { "Id": "Foe_Undead", "Max": 50 }
 * }</pre>
 */
public final class ActShare {

    @Nullable protected String id;
    @Nullable protected Double max;

    public static final BuilderCodec<ActShare> CODEC = BuilderCodec.builder(ActShare.class, ActShare::new)
            .documentation("Grants whose act condition names the same Id pay at most Max together on one act.")
            .append(new KeyedCodec<>("Id", Codec.STRING, false), (o, v) -> o.id = v, o -> o.id)
            .documentation("The share's name, matched without regard to case (Foe_Undead): every grant naming it is "
                    + "held to one Max between them. No share when unauthored.").add()
            .append(new KeyedCodec<>("Max", Codec.DOUBLE, false), (o, v) -> o.max = v, o -> o.max)
            .documentation("The most the share's grants pay together on one act, in the stat's own units (50 is +50% "
                    + "on a damage stat). With differing values the smallest written holds. No limit when "
                    + "unauthored.").add()
            .build();

    public ActShare() {
    }

    /** A share named {@code id} held to {@code max} (a test, a consumer's own default). */
    @Nonnull
    public static ActShare of(@Nonnull String id, double max) {
        ActShare share = new ActShare();
        share.id = id;
        share.max = max;
        return share;
    }

    /** The share's name, lower-cased and trimmed, or null when unauthored or blank. */
    @Nullable
    public String key() {
        return id == null || id.isBlank() ? null : id.trim().toLowerCase(Locale.ROOT);
    }

    /** The share's name as written, trimmed, or null. */
    @Nullable
    public String id() {
        return id == null || id.isBlank() ? null : id.trim();
    }

    /** The most it pays, positive infinity when unauthored or not a number. */
    public double max() {
        return max == null || !Double.isFinite(max) ? Double.POSITIVE_INFINITY : max;
    }
}
