package com.ziggfreed.common.almanac.asset;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.ziggfreed.common.text.ContentTextAsset;
import com.ziggfreed.common.util.Internal;

/**
 * Plain words in a page's {@code Sections}: a heading, a paragraph, and bullets, each bullet a name with a line under
 * it, all localization keys. What a page teaches in place (M527): what the page is, how its numbers count.
 *
 * <pre>{@code
 * { "Note": { "Text": { "TitleKey": "yourmod.hall.how", "FlavorKey": "yourmod.hall.how.line" },
 *     "Bullets": [ { "TitleKey": "yourmod.hall.how.who", "FlavorKey": "yourmod.hall.how.who.line" } ] } }
 * }</pre>
 */
@Internal
public final class AlmanacNoteAsset {

    /** How many bullets a note draws. */
    public static final int BULLETS_MAX = 12;

    @Nullable private ContentTextAsset text;
    @Nullable private ContentTextAsset[] bullets;

    public static final BuilderCodec<AlmanacNoteAsset> CODEC =
            BuilderCodec.builder(AlmanacNoteAsset.class, AlmanacNoteAsset::new)
                    .append(new KeyedCodec<>("Text", ContentTextAsset.CODEC, false), (n, v) -> n.text = v, n -> n.text)
                    .documentation("The note's heading (TitleKey) and its paragraph (FlavorKey), as localization "
                            + "keys; either may be left out.").add()
                    .append(new KeyedCodec<>("Bullets", new ArrayCodec<>(ContentTextAsset.CODEC,
                                    ContentTextAsset[]::new), false),
                            (n, v) -> n.bullets = v, n -> n.bullets)
                    .documentation("Bullets under the paragraph, in the order written, at most 12: each a name "
                            + "(TitleKey) and a line under it (FlavorKey). A bullet with no TitleKey is left out.")
                    .add()
                    .build();

    public AlmanacNoteAsset() {
    }

    /** The heading's key, or null. */
    @Nullable
    public String titleKey() {
        return text == null ? null : AlmanacHeroAsset.blankToNull(text.getTitleKey());
    }

    /** The paragraph's key, or null. */
    @Nullable
    public String flavorKey() {
        return text == null ? null : AlmanacHeroAsset.blankToNull(text.getFlavorKey());
    }

    /** One bullet: its name's key and its line's key (null for none). */
    public record Bullet(@Nonnull String titleKey, @Nullable String flavorKey) {
    }

    /** The bullets that name something, in the order written (the reader caps them). */
    @Nonnull
    public List<Bullet> bullets() {
        if (bullets == null) {
            return List.of();
        }
        List<Bullet> out = new ArrayList<>();
        for (ContentTextAsset bullet : bullets) {
            String name = bullet == null ? null : AlmanacHeroAsset.blankToNull(bullet.getTitleKey());
            if (name != null) {
                out.add(new Bullet(name, AlmanacHeroAsset.blankToNull(bullet.getFlavorKey())));
            }
        }
        return List.copyOf(out);
    }

    /** Whether the note writes nothing to show: no heading, no paragraph and no bullet. */
    public boolean nothingWritten() {
        return titleKey() == null && flavorKey() == null && bullets().isEmpty();
    }
}
