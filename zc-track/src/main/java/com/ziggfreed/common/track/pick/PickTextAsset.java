package com.ziggfreed.common.track.pick;

import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.ziggfreed.common.text.ContentTextAsset;

/**
 * What a player reads about a pick: the shared {@link ContentTextAsset} leaves ({@code TitleKey}, {@code FlavorKey},
 * {@code DisplayName}, {@code TextArgs}, ...) plus {@code GoodForKey}, the short line saying what the pick is good for,
 * which a choice's card on the Choose screen shows under its picture.
 *
 * <pre>{@code
 * "Text": { "TitleKey": "yourmod.pick.bare_blade.title", "GoodForKey": "yourmod.pick.bare_blade.good" }
 * }</pre>
 *
 * <p>Every leaf inherits on its own under {@code Parent}, so a pick can rename itself and keep its skeleton's line.
 */
public final class PickTextAsset extends ContentTextAsset {

    @Nullable private String goodForKey;

    public static final BuilderCodec<PickTextAsset> CODEC =
            BuilderCodec.builder(PickTextAsset.class, PickTextAsset::new, ContentTextAsset.CODEC)
                    .appendInherited(new KeyedCodec<>("GoodForKey", Codec.STRING, false),
                            (o, v) -> o.goodForKey = v, o -> o.goodForKey, (o, p) -> o.goodForKey = p.goodForKey)
                    .documentation("Localization key for the short line saying what the pick is good for (Duels, "
                            + "all in), shown under its picture where a player chooses between picks. Leave it out "
                            + "and the line is left out.").add()
                    .build();

    public PickTextAsset() {
    }

    /** The good-for line's key as written, trimmed, or null when none is authored. */
    @Nullable
    public String goodForKey() {
        return goodForKey == null || goodForKey.isBlank() ? null : goodForKey.trim();
    }
}
