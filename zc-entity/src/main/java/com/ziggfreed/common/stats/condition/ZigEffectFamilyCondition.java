package com.ziggfreed.common.stats.condition;

import java.time.Instant;
import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.i18n.LangCatalog;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.util.Internal;

/**
 * An entity condition: does the entity carry an effect of a family ({@link EffectFamilyAsset}: Burning, Poisoned,
 * Hindered)? The engine's own {@code HasEffect} names one effect; a family names every burn at once, a mod's own
 * included through its {@code ZigEffectFamily} tag. Registered into the engine's entity condition map as
 * {@value #TYPE_NAME} (R700).
 *
 * <pre>{@code
 * { "Id": "ZigEffectFamily", "Family": "Burning" }
 * }</pre>
 */
@Internal
public final class ZigEffectFamilyCondition extends Condition implements ActWords.Described {

    /** The authored {@code "Id"} name. */
    public static final String TYPE_NAME = "ZigEffectFamily";

    @Nullable
    private String family;

    private static final class Holder {
        static final BuilderCodec<ZigEffectFamilyCondition> CODEC = BuilderCodec.builder(
                        ZigEffectFamilyCondition.class, ZigEffectFamilyCondition::new, Condition.BASE_CODEC)
                .documentation("Holds while the entity carries an effect of the family (an EffectFamilies file).")
                .append(new KeyedCodec<>("Family", Codec.STRING, false), (c, v) -> c.family = v, c -> c.family)
                .documentation("The family's id: an EffectFamilies file name (Burning, Poisoned, Slowed, "
                        + "Hindered). An unknown family never holds.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigEffectFamilyCondition> codec() {
        return Holder.CODEC;
    }

    /** The family as written, trimmed, or null. */
    @Nullable
    public String family() {
        return family == null || family.isBlank() ? null : family.trim();
    }

    @Override
    public boolean eval0(@Nonnull ComponentAccessor<EntityStore> componentAccessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        return EffectFamilies.carries(componentAccessor, ref, family());
    }

    /**
     * As an act's target: the family's own line ({@code ziggfreedcommon.act.effect.<family>}, "a burning target"), else
     * the plain one naming the family's id, turned around by Inverse.
     */
    @Nonnull
    @Override
    public Message words() {
        String id = family();
        Message words;
        if (id == null) {
            words = ActWords.line("target.other");
        } else {
            String key = ActWords.PREFIX + "effect." + id.toLowerCase(Locale.ROOT);
            words = LangCatalog.has(key) ? Msg.key(key) : ActWords.line("effect.other", id);
        }
        return inverse ? ActWords.not(words) : words;
    }
}
