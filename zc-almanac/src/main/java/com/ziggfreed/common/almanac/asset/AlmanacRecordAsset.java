package com.ziggfreed.common.almanac.asset;

import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.ziggfreed.common.text.ContentTextAsset;
import com.ziggfreed.common.util.Internal;

/**
 * The reader's own record in a page's {@code Sections}: labelled lines a mod supplies for the player looking, through
 * the source this group names ({@code AlmanacRecords}, one registration in that mod's setup). The Almanac draws what
 * the source answers (a heading, a line, blocks of lines, a hint and a row of buttons) in its own look; a source no
 * installed mod registers, or one that answers nothing for this player, draws nothing.
 *
 * <pre>{@code
 * { "Record": { "Source": "Yourmod_Standing",
 *     "Text": { "TitleKey": "yourmod.hall.record", "FlavorKey": "yourmod.hall.record.line" } } }
 * }</pre>
 */
@Internal
public final class AlmanacRecordAsset {

    @Nullable private String source;
    @Nullable private ContentTextAsset text;

    public static final BuilderCodec<AlmanacRecordAsset> CODEC =
            BuilderCodec.builder(AlmanacRecordAsset.class, AlmanacRecordAsset::new)
                    .append(new KeyedCodec<>("Source", Codec.STRING, false), (r, v) -> r.source = v, r -> r.source)
                    .documentation("The record source a mod registered, by its id: what it answers for the player "
                            + "looking is drawn here. A source no installed mod registers draws nothing.").add()
                    .append(new KeyedCodec<>("Text", ContentTextAsset.CODEC, false), (r, v) -> r.text = v, r -> r.text)
                    .documentation("The record's heading (TitleKey) and a line under it (FlavorKey), as localization "
                            + "keys; the source may answer its own in their place.").add()
                    .build();

    public AlmanacRecordAsset() {
    }

    /** The source's id, trimmed, or null when unauthored. */
    @Nullable
    public String source() {
        return AlmanacHeroAsset.blankToNull(source);
    }

    /** The heading's key, or null. */
    @Nullable
    public String titleKey() {
        return text == null ? null : AlmanacHeroAsset.blankToNull(text.getTitleKey());
    }

    /** The key of the line under the heading, or null. */
    @Nullable
    public String flavorKey() {
        return text == null ? null : AlmanacHeroAsset.blankToNull(text.getFlavorKey());
    }
}
