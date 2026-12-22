package com.ziggfreed.common.almanac.asset;

import java.util.List;

import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.ziggfreed.common.ui.page.BannerAsset;
import com.ziggfreed.common.ui.page.PageParts;
import com.ziggfreed.common.ui.page.PageSection;
import com.ziggfreed.common.util.Internal;

/**
 * One entry of a page's {@code Sections}: ONE part of the page's body, named by the one group the
 * entry writes. There is no {@code Type} to pick: the group IS the part. The Almanac's parts are registered on
 * the page kit's part registry under {@link #PAGE} ({@code AlmanacBootstrap.registerParts}), so this entry is
 * read against whatever parts the page has when the file decodes.
 *
 * <pre>{@code
 * "Sections": [ { "Banner": { "Art": "UI/Custom/Almanac/Spring_Fair_Band.png" } },
 *               { "Achievements": {} }, { "Collection": { "Items": [ { "Item": "Spring_Fair_Ribbon" } ] } },
 *               { "Tallies": {} }, { "Keepsakes": {} }, { "Links": {} },
 *               { "Roll": { "Titles": [ "Spring_Fair_Champion" ] } }, { "Record": { "Source": "Yourmod_Record" } },
 *               { "Note": { "Text": { "TitleKey": "yourmod.note" } } },
 *               { "Actions": { "Buttons": [ { "Button": { "TextKey": "yourmod.go", "Destination": "Titles" } } ] } } ]
 * }</pre>
 *
 * <p>An entry naming two parts draws the first in registration order ({@link #PARTS}) and the page reports it;
 * an entry naming none is skipped, and one naming a group that is no part of the page is skipped with one
 * warning. Only the drawn part's group is handed out ({@link #banner()} and its siblings are null for any
 * other), so a second part written beside it can never draw.
 */
@Internal
public final class AlmanacSectionAsset extends PageSection {

    /** The page's name on the part registry. */
    public static final String PAGE = "Almanac";

    public static final String BANNER = "Banner";
    public static final String COLLECTION = "Collection";
    public static final String ACHIEVEMENTS = "Achievements";
    public static final String TALLIES = "Tallies";
    public static final String KEEPSAKES = "Keepsakes";
    public static final String LINKS = "Links";
    public static final String ROLL = "Roll";
    public static final String RECORD = "Record";
    public static final String NOTE = "Note";
    public static final String ACTIONS = "Actions";

    /** The parts in registration order: the order that picks an entry's drawn part when it names two. */
    public static final List<String> PARTS = List.of(BANNER, COLLECTION, ACHIEVEMENTS, TALLIES, KEEPSAKES, LINKS,
            ROLL, RECORD, NOTE, ACTIONS);

    /** The parts the page draws itself, each at most once: the first place it is written. */
    public static final List<String> BUILT_IN = List.of(ACHIEVEMENTS, TALLIES, KEEPSAKES, LINKS);

    /**
     * The parts that read a season's calendar run (its years, its keepsakes, its achievements filed under the season):
     * a standing page, which no calendar event answers for, draws none of them.
     */
    public static final List<String> SEASON_ONLY = List.of(ACHIEVEMENTS, TALLIES, KEEPSAKES);

    /** One entry, read against the parts registered on {@link #PAGE}. */
    public static final Codec<AlmanacSectionAsset> CODEC =
            PageParts.of(PAGE).sectionCodec(AlmanacSectionAsset.class, AlmanacSectionAsset::new);

    public AlmanacSectionAsset() {
    }

    /** The banner, when it is this entry's drawn part; else null. */
    @Nullable
    public BannerAsset banner() {
        return drawn(BANNER, BannerAsset.class);
    }

    /** The collection, when it is this entry's drawn part; else null. */
    @Nullable
    public AlmanacCollectionAsset collection() {
        return drawn(COLLECTION, AlmanacCollectionAsset.class);
    }

    /** The achievements section, when it is this entry's drawn part; else null. */
    @Nullable
    public AlmanacAchievementsAsset achievements() {
        return drawn(ACHIEVEMENTS, AlmanacAchievementsAsset.class);
    }

    /** The roll of a title's holders, when it is this entry's drawn part; else null. */
    @Nullable
    public AlmanacRollAsset roll() {
        return drawn(ROLL, AlmanacRollAsset.class);
    }

    /** The reader's record from a mod's source, when it is this entry's drawn part; else null. */
    @Nullable
    public AlmanacRecordAsset record() {
        return drawn(RECORD, AlmanacRecordAsset.class);
    }

    /** The note, when it is this entry's drawn part; else null. */
    @Nullable
    public AlmanacNoteAsset note() {
        return drawn(NOTE, AlmanacNoteAsset.class);
    }

    /** The row of buttons, when it is this entry's drawn part; else null. */
    @Nullable
    public AlmanacActionsAsset actions() {
        return drawn(ACTIONS, AlmanacActionsAsset.class);
    }
}
