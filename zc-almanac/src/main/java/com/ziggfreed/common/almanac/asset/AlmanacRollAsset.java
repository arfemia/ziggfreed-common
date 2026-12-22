package com.ziggfreed.common.almanac.asset;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.ziggfreed.common.text.ContentTextAsset;
import com.ziggfreed.common.util.Internal;

/**
 * A roll of honour in a page's {@code Sections}: every player who holds one of the {@code Titles}, named under the
 * first title of the list they hold, so a list written highest first names each holder once, under the highest they
 * hold. It reads the library's one record of who holds which title, online or not, so a holder who never logs in again
 * is named as surely as one who is on now.
 *
 * <pre>{@code
 * { "Roll": { "Text": { "TitleKey": "yourmod.hall.roll", "FlavorKey": "yourmod.hall.roll.line" },
 *     "Titles": [ "Yourmod_Champion_III", "Yourmod_Champion_II", "Yourmod_Champion_I" ],
 *     "CountKey": "yourmod.hall.roll.count",
 *     "Empty": { "TitleKey": "yourmod.hall.roll.empty", "FlavorKey": "yourmod.hall.roll.empty.line" } } }
 * }</pre>
 *
 * <p>Or its titles come from a mod ({@code "Source": "<id>"}, registered through {@code AlmanacRolls.register}): a
 * ladder the mod keeps as rows (one title a tier, the tiers an owner adds on a screen) reaches the roll with no title
 * written here. While nothing answers for the source, the roll reads its own {@code Titles}.
 */
@Internal
public final class AlmanacRollAsset {

    @Nullable private ContentTextAsset text;
    @Nullable private String source;
    @Nullable private String[] titles;
    @Nullable private String countKey;
    @Nullable private ContentTextAsset empty;

    public static final BuilderCodec<AlmanacRollAsset> CODEC =
            BuilderCodec.builder(AlmanacRollAsset.class, AlmanacRollAsset::new)
                    .append(new KeyedCodec<>("Text", ContentTextAsset.CODEC, false), (r, v) -> r.text = v, r -> r.text)
                    .documentation("The roll's heading (TitleKey) and a line under it (FlavorKey), as localization "
                            + "keys.").add()
                    .append(new KeyedCodec<>("Source", Codec.STRING, false), (r, v) -> r.source = v, r -> r.source)
                    .documentation("A source a mod registers for the roll's titles, by id: while one answers, the "
                            + "roll names the holders of the titles it lists (the highest first) in place of Titles, "
                            + "so a ladder the mod keeps as rows needs no title written here. With none registered "
                            + "under the id, Titles is read.").add()
                    .append(new KeyedCodec<>("Titles", new ArrayCodec<>(Codec.STRING, String[]::new), false),
                            (r, v) -> r.titles = v, r -> r.titles)
                    .documentation("The titles whose holders the roll names, by title id, the highest first: each "
                            + "holder is named once, under the first title of this list they hold. A title nobody "
                            + "holds shows no group. Read while the roll writes no Source, or nothing answers for "
                            + "it.").add()
                    .append(new KeyedCodec<>("CountKey", Codec.STRING, false),
                            (r, v) -> r.countKey = v, r -> r.countKey)
                    .documentation("How the count beside the heading reads, as a localization key whose {0} is the "
                            + "number of names (\"{0, number} keepers\"); unauthored reads the library's own.").add()
                    .append(new KeyedCodec<>("Empty", ContentTextAsset.CODEC, false),
                            (r, v) -> r.empty = v, r -> r.empty)
                    .documentation("What the roll says while nobody holds any of its titles: a title (TitleKey) and "
                            + "a line (FlavorKey); unauthored reads the library's own.").add()
                    .build();

    public AlmanacRollAsset() {
    }

    /** The source id written, trimmed, or null for none. */
    @Nullable
    public String source() {
        return AlmanacHeroAsset.blankToNull(source);
    }

    /**
     * The title ids written, trimmed, each once (matched without case), in the order written: the file's own list.
     * A reader of the titles a roll names now asks {@code AlmanacRolls.titlesOf}, which reads a source first.
     */
    @Nonnull
    public List<String> titles() {
        if (titles == null) {
            return List.of();
        }
        Set<String> seen = new LinkedHashSet<>();
        List<String> out = new ArrayList<>();
        for (String title : titles) {
            String id = AlmanacHeroAsset.blankToNull(title);
            if (id != null && seen.add(id.toLowerCase(Locale.ROOT))) {
                out.add(id);
            }
        }
        return List.copyOf(out);
    }

    /** Whether a title is written twice (matched without case), which names its holders once. */
    public boolean repeatsATitle() {
        return titles != null && titles().size() < countWritten();
    }

    private int countWritten() {
        int n = 0;
        for (String title : titles) {
            if (AlmanacHeroAsset.blankToNull(title) != null) {
                n++;
            }
        }
        return n;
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

    /** The count's key, or null for the library's own. */
    @Nullable
    public String countKey() {
        return AlmanacHeroAsset.blankToNull(countKey);
    }

    /** The empty roll's title key, or null for the library's own. */
    @Nullable
    public String emptyTitleKey() {
        return empty == null ? null : AlmanacHeroAsset.blankToNull(empty.getTitleKey());
    }

    /** The empty roll's line key, or null for the library's own. */
    @Nullable
    public String emptyFlavorKey() {
        return empty == null ? null : AlmanacHeroAsset.blankToNull(empty.getFlavorKey());
    }
}
