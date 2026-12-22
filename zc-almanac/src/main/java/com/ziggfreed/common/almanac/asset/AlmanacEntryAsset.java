package com.ziggfreed.common.almanac.asset;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.codec.InheritMapCodec;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.text.ContentTextAsset;
import com.ziggfreed.common.ui.page.BannerAsset;
import com.ziggfreed.common.ui.page.LinkAsset;
import com.ziggfreed.common.ui.page.PlateComposition;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.validation.Finding;

/**
 * One page in the Almanac, at {@code Server/ZiggfreedCommon/Almanac/<Owner>/<Id>.json}: a season's page, whose FILE
 * name is the calendar event id it belongs to, or, with {@code "Standing": true}, a standing page that belongs to no
 * season (a hall of records, a roll of honour), always listed after the seasons, whose file name is its own id. The
 * folder above it is the author's own grouping and never part of the id. A page another mod or pack adds is one file
 * here; nothing is registered for it.
 *
 * <pre>{@code
 * { "Standing": true, "Text": { "TitleKey": "yourmod.hall.title", "FlavorKey": "yourmod.hall.flavor" },
 *   "Icon": "Yourmod_Plaque", "Order": 10,
 *   "Sections": [ { "Record": { "Source": "Yourmod_Standing" } },
 *                 { "Roll": { "Titles": [ "Yourmod_Champion_II", "Yourmod_Champion_I" ] } },
 *                 { "Note": { "Text": { "TitleKey": "yourmod.hall.how" } } } ] }
 * }</pre>
 *
 * <p>Any page may write {@code Enabled} (false takes it out of the Almanac, which a server owner switches on the
 * Almanac's owner screen) and a {@code Requires} block: a plain {@code hytale:mod_installed} condition leaves the file
 * off a server without that mod, and the rest is asked of each player, who sees the page listed only while it lets them
 * through. A season's page:
 *
 * <pre>{@code
 * { "Text": { "TitleKey": "almanac.spring_fair.title", "FlavorKey": "almanac.spring_fair.flavor" },
 *   "Icon": "Spring_Fair_Ribbon", "Order": 10, "Keepsake": "Spring_Fair_Keepsake", "Accent": "#e8752a",
 *   "Hero": { "Art": "UI/Custom/Almanac/Spring_Fair.png" },
 *   "Links": [ { "TextKey": "almanac.spring_fair.link.book", "Destination": "Achievements" } ],
 *   "Sections": [ { "Banner": { "Text": { "TitleKey": "almanac.spring_fair.banner" } } },
 *                 { "Collection": { "Items": [ { "Item": "Spring_Fair_Ribbon", "Hidden": true } ] } },
 *                 { "Tallies": {} }, { "Achievements": {} } ],
 *   "Stats": { "Kites_Flown": { "Kind": "USE_ITEM", "Target": "Kite_", "MatchMode": "PREFIX" } } }
 * }</pre>
 *
 * <p>The calendar decides whether the season is on; this page only says what the Almanac shows about
 * it. A season's achievements are the ones filed under category {@code Seasons} with this event id as
 * subcategory, so nothing here lists them. {@code Keepsake} names the yearly keepsake's base id: each
 * year mints its own copy, {@code <id>_<year>}, and the Almanac lists every year's copy a player
 * earned. Every leaf is {@code appendInherited} and {@code Stats} merges per line, so a page with a
 * {@code Parent} can retune one line and keep the rest; {@code Hero} merges leaf by leaf except its
 * {@code Composition}, which is one piece ({@link AlmanacHeroAsset}, the page kit's {@link PlateComposition}),
 * {@code Links} replaces whole,
 * and {@code Sections} replaces whole ({@link AlmanacSectionAsset}: one part of the body per entry, in
 * the order written; unauthored reads the page's own order).
 *
 * <p>A server owner overrides any of it per season in {@code mods/ziggfreedcommon/almanac.json}
 * ({@link AlmanacOwnerLayers}), decoded against the pack's page by the same rules.
 */
@Internal
public final class AlmanacEntryAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, AlmanacEntryAsset>> {

    /** The store's content path; the folders below it are the author's own grouping. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/Almanac";

    /** A finding's code: a colour leaf ({@code Accent}, a composition's colours) that is not {@code #rrggbb}. */
    public static final String FINDING_COLOUR = "COLOUR_NOT_HEX";

    /** A finding's code: a link left out, for want of words or of a destination this server can open. */
    public static final String FINDING_LINK = "LINK_LEFT_OUT";

    /** A finding's code: more hero items written than the hero draws. */
    public static final String FINDING_HERO_ITEMS = "HERO_ITEMS_OVER_CAP";

    /** How many items a composed hero draws. */
    public static final int HERO_MAX_ITEMS = PlateComposition.MAX_PICTURES;

    /**
     * A finding's code: a composition's picture (the hero's or a banner's) naming both an {@code Item} and an
     * {@code Npc}; the item is drawn and the NPC ignored.
     */
    public static final String FINDING_PICTURE_HAS_TWO = "PICTURE_HAS_TWO";

    /** A finding's code: a {@code Sections} entry that names no part, so it is skipped. */
    public static final String FINDING_SECTION_EMPTY = "SECTION_EMPTY";

    /**
     * A finding's code: a {@code Sections} entry naming a group that is no part of a season page (none registered on
     * the page under that name), which never draws: the entry is skipped when it names no part as well.
     */
    public static final String FINDING_SECTION_UNKNOWN_PART = "SECTION_UNKNOWN_PART";

    /** A finding's code: a {@code Sections} entry naming two or more parts; only the first draws. */
    public static final String FINDING_SECTION_HAS_TWO = "SECTION_HAS_TWO";

    /** A finding's code: a built-in part placed again; it draws at its first place only. */
    public static final String FINDING_SECTION_REPEATED = "SECTION_REPEATED";

    /** A finding's code: more {@code Sections} entries than the page draws. */
    public static final String FINDING_SECTIONS_OVER_CAP = "SECTIONS_OVER_CAP";

    /** A finding's code: a banner that names nothing to show, so it is skipped. */
    public static final String FINDING_BANNER_EMPTY = "BANNER_EMPTY";

    /** A finding's code: more banner items written than a banner draws. */
    public static final String FINDING_BANNER_ITEMS = "BANNER_ITEMS_OVER_CAP";

    /**
     * A finding's code: more slots written in a collection than its grid reads; it counts every slot written, a
     * repeat included, as the grid does.
     */
    public static final String FINDING_COLLECTION_ITEMS_OVER_CAP = "COLLECTION_ITEMS_OVER_CAP";

    /** A finding's code: an item written twice in one collection; it keeps its first place. */
    public static final String FINDING_COLLECTION_ITEM_REPEATED = "COLLECTION_ITEM_REPEATED";

    /**
     * A finding's code: something only a season's page reads, written on a standing page ({@code Stats}, a
     * {@code Keepsake}, or a {@code Tallies}, {@code Keepsakes} or {@code Achievements} section), so it is not shown.
     */
    public static final String FINDING_SEASON_ONLY = "SEASON_ONLY_ON_STANDING_PAGE";

    /** A finding's code: a roll that names no title, so it is skipped. */
    public static final String FINDING_ROLL_EMPTY = "ROLL_NAMES_NO_TITLE";

    /** A finding's code: a roll naming one title twice, whose holders it names once. */
    public static final String FINDING_ROLL_TITLE_REPEATED = "ROLL_TITLE_REPEATED";

    /** A finding's code: a page written {@code OnlyWithNames} with no {@code Roll}, so it is never listed. */
    public static final String FINDING_NAMES_WITHOUT_ROLL = "ONLY_WITH_NAMES_NO_ROLL";

    /** A finding's code: a record that names no source, so it is skipped. */
    public static final String FINDING_RECORD_NO_SOURCE = "RECORD_NAMES_NO_SOURCE";

    /** A finding's code: a note with no heading, no paragraph and no bullet, so it is skipped. */
    public static final String FINDING_NOTE_EMPTY = "NOTE_EMPTY";

    /** A finding's code: more bullets written in a note than it draws. */
    public static final String FINDING_NOTE_BULLETS_OVER_CAP = "NOTE_BULLETS_OVER_CAP";

    /** A finding's code: a row of buttons with no button this server can show, so it is skipped. */
    public static final String FINDING_ACTIONS_EMPTY = "ACTIONS_EMPTY";

    /** A finding's code: more buttons on one row than it draws. */
    public static final String FINDING_ACTIONS_OVER_CAP = "ACTIONS_OVER_CAP";

    /** How many buttons one row of {@code Actions} draws: the links' line. */
    public static final int ACTIONS_MAX = 4;

    /** How many {@code Sections} entries a page draws. */
    public static final int SECTIONS_MAX = 16;

    /**
     * How many of a collection's slots its grid reads, in the order written: five rows of nine. A repeat or an item
     * the server lacks among them draws nothing and gives its place to no later slot; a slot gated on a missing mod
     * is not on this server, so it is never among them ({@link AlmanacCollectionAsset#slots()}).
     */
    public static final int COLLECTION_MAX_ITEMS = 45;

    private static final String DOMAIN = AlmanacValidator.DOMAIN;

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable private ContentTextAsset text;
    @Nullable private String icon;
    @Nullable private Integer order;
    @Nullable private String keepsake;
    @Nullable private Map<String, AlmanacStatAsset> stats;
    @Nullable private String accent;
    @Nullable private AlmanacHeroAsset hero;
    @Nullable private LinkAsset[] links;
    @Nullable private AlmanacSectionAsset[] sections;
    @Nullable private Boolean standing;
    @Nullable private Boolean enabled;
    @Nullable private Boolean onlyWithNames;
    @Nullable private GateSpec requires;

    /** The live part of {@link #requires}, lifted once ({@link #liveRequires}); null until first asked. */
    @Nullable private volatile GateSpec[] live;

    public static final AssetBuilderCodec<String, AlmanacEntryAsset> CODEC = AssetBuilderCodec.builder(
                    AlmanacEntryAsset.class,
                    AlmanacEntryAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id == null ? null : id.toLowerCase(Locale.ROOT),
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .appendInherited(new KeyedCodec<>("Standing", Codec.BOOLEAN, false),
                    (a, v) -> a.standing = v, a -> a.standing, (a, p) -> a.standing = p.standing)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("True makes this a standing page: one that belongs to no season (a hall of records, a "
                    + "roll of honour), always listed after the seasons by its Order, its file name its own id. False "
                    + "or unwritten, the page is a season's, named for its calendar event and listed while the "
                    + "calendar knows that event.")
            .add()
            .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled, (a, p) -> a.enabled = p.enabled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Set false to take the page out of the Almanac. A server owner switches a page on or off "
                    + "on the Almanac's screen in the owner menu (/zigadmin), saved in mods/ziggfreedcommon/almanac.json "
                    + "under the page's id. A season's tallies keep counting while its page is off.")
            .add()
            .appendInherited(new KeyedCodec<>("OnlyWithNames", Codec.BOOLEAN, false),
                    (a, v) -> a.onlyWithNames = v, a -> a.onlyWithNames, (a, p) -> a.onlyWithNames = p.onlyWithNames)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("True lists the page only while a Roll on it names somebody: a hall whose titles nobody "
                    + "can earn any more stays out of the Almanac on a server where nobody holds one, and the "
                    + "Almanac tab does not appear for it alone. False or unwritten, the page is listed whatever its "
                    + "rolls say. Enabled false still takes the page out either way.")
            .add()
            .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                    (a, v) -> a.requires = v, a -> a.requires, (a, p) -> a.requires = p.requires)
            .documentation("Who the page is listed for, in the Requires shape quests use (Factors, Permission, "
                    + "Quests, Custom, AllOf, AnyOf, Not), every condition read. A plain { \"Factor\": "
                    + "\"hytale:mod_installed\", \"Param\": \"Group:Name\", \"Min\": 1 } leaves the file off a server "
                    + "without that mod; the rest is asked of each player, and one it shuts out does not see the page.")
            .add()
            .appendInherited(new KeyedCodec<>("Text", ContentTextAsset.CODEC, false),
                    (a, v) -> a.text = v, a -> a.text, (a, p) -> a.text = p.text)
            .documentation("What the season is called and a line about it, as localization keys.")
            .add()
            .appendInherited(new KeyedCodec<>("Icon", Codec.STRING, false),
                    (a, v) -> a.icon = v, a -> a.icon, (a, p) -> a.icon = p.icon)
            .metadata(EditorSchema.assetRef(Item.class))
            .documentation("The item whose picture stands beside the season's name in the Almanac's list, and at "
                    + "the top of its page when no Hero is drawn.")
            .add()
            .appendInherited(new KeyedCodec<>("Order", Codec.INTEGER, false),
                    (a, v) -> a.order = v, a -> a.order, (a, p) -> a.order = p.order)
            .documentation("Where the page sits in the Almanac's list, lowest first: a season after every season on "
                    + "now, a standing page among the standing pages, which follow the seasons. Unauthored sorts after "
                    + "every page that names one; leave gaps (10, 20, 30).")
            .add()
            .appendInherited(new KeyedCodec<>("Keepsake", Codec.STRING, false),
                    (a, v) -> a.keepsake = v, a -> a.keepsake, (a, p) -> a.keepsake = p.keepsake)
            .documentation("The achievement id of the season's yearly keepsake. Each year mints its own copy, "
                    + "named <id>_<year>, and the Almanac shows one tile per year: earned, still to earn or "
                    + "missed. Leave it out for a season with no keepsake.")
            .add()
            .appendInherited(new KeyedCodec<>("Stats", new InheritMapCodec<>(AlmanacStatAsset.CODEC), false),
                    (a, v) -> a.stats = v, a -> a.stats, (a, p) -> a.stats = p.stats)
            .documentation("The tallies the Almanac keeps for this season, keyed by tally name. A child page "
                    + "may retune one line by its key and keeps every line it did not mention.")
            .add()
            .appendInherited(new KeyedCodec<>("Accent", Codec.STRING, false),
                    (a, v) -> a.accent = v, a -> a.accent, (a, p) -> a.accent = p.accent)
            .documentation("The season's own colour, #rrggbb, drawn as a thin strip under the top of its page "
                    + "and, darkened, behind a composed top that names no colour. One too dark to read against a "
                    + "row is replaced by the shared accent.")
            .add()
            .appendInherited(new KeyedCodec<>("Hero", AlmanacHeroAsset.CODEC, false),
                    (a, v) -> a.hero = v, a -> a.hero, (a, p) -> a.hero = p.hero)
            .documentation("The top of the season's page: a shipped picture (Art), one composed from pictures "
                    + "the game has (Composition), and the switch between them (ShowArt). Leave it out and the "
                    + "page composes its top from the season's Icon. A server owner may override any leaf per "
                    + "season in mods/ziggfreedcommon/almanac.json; an owner's Composition replaces the pack's whole.")
            .add()
            .appendInherited(new KeyedCodec<>("Links",
                            new ArrayCodec<>(LinkAsset.CODEC, LinkAsset[]::new), false),
                    (a, v) -> a.links = v, a -> a.links, (a, p) -> a.links = p.links)
            .documentation("Lines at the foot of the season's page that open another screen, each a TextKey and "
                    + "a Destination. A link to a screen no installed mod opens is left out. A list written by a "
                    + "child or the owner replaces the inherited one whole.")
            .add()
            .appendInherited(new KeyedCodec<>("Sections",
                            new ArrayCodec<>(AlmanacSectionAsset.CODEC, AlmanacSectionAsset[]::new), false),
                    (a, v) -> a.sections = v, a -> a.sections, (a, p) -> a.sections = p.sections)
            .documentation("The page below its top, in the order written, one part per entry: Banner, Collection, "
                    + "Achievements, Tallies, Keepsakes, Links, Roll (who holds a title), Record (the reader's own, "
                    + "from a mod), Note (plain words) or Actions (a row of buttons). A standing page draws no "
                    + "Achievements, Tallies or Keepsakes, which read a season. Leave it out for the page's own order "
                    + "(a season's: Tallies, Keepsakes, Achievements, Links; a standing page's: Links). A list written "
                    + "by a child or the owner replaces the inherited one whole.")
            .add()
            .build();

    public AlmanacEntryAsset() {
    }

    /** The page's id, lower-cased: a season's calendar event id, or a standing page's own. */
    @Override
    public String getId() {
        return id;
    }

    /** Is this a standing page, one no season answers for? False unless written true. */
    public boolean standing() {
        return standing != null && standing;
    }

    /** {@code Enabled}: true unless written false. */
    public boolean isEnabled() {
        return enabled == null || enabled;
    }

    /** {@code OnlyWithNames}: is the page listed only while a Roll on it names somebody? False unless written true. */
    public boolean onlyWithNames() {
        return onlyWithNames != null && onlyWithNames;
    }

    /** {@code Requires}, or null when unwritten. */
    @Nullable
    public GateSpec requires() {
        return requires;
    }

    /**
     * The part of its {@code Requires} asked of each player (zc-core's {@code StoreGates.live}: the block less its plain
     * mod-presence conditions, which the store's fold decides), lifted once; null when it asks nothing more.
     */
    @Nullable
    public GateSpec liveRequires() {
        GateSpec[] held = live;
        if (held == null) {
            held = new GateSpec[] {StoreGates.live(requires)};
            live = held;
        }
        return held[0];
    }

    /** The key the season's name is authored under, or null. */
    @Nullable
    public String titleKey() {
        return text == null ? null : blankToNull(text.getTitleKey());
    }

    /** The key of the line about the season, or null. */
    @Nullable
    public String flavorKey() {
        return text == null ? null : blankToNull(text.getFlavorKey());
    }

    /** The item pictured for the season, or null. */
    @Nullable
    public String getIcon() {
        return blankToNull(icon);
    }

    /** Sort key among seasons, or {@link Integer#MAX_VALUE} when unauthored. */
    public int orderOrLast() {
        return order == null ? Integer.MAX_VALUE : order;
    }

    /** The keepsake's base achievement id, or null for a season with none. */
    @Nullable
    public String getKeepsake() {
        return blankToNull(keepsake);
    }

    /** The stat lines keyed as authored; never null. */
    @Nonnull
    public Map<String, AlmanacStatAsset> getStats() {
        return stats == null ? Map.of() : Map.copyOf(stats);
    }

    /** The season's colour as a lower-case {@code #rrggbb}, or null when unauthored or not a colour. */
    @Nullable
    public String accent() {
        return AlmanacHeroAsset.hex(accent);
    }

    /** The top of the season's page as authored, or null when no {@code Hero} group is written. */
    @Nullable
    public AlmanacHeroAsset hero() {
        return hero;
    }

    /** The links that have words and somewhere this server can open, in the order written. */
    @Nonnull
    public List<LinkAsset> links() {
        if (links == null) {
            return List.of();
        }
        List<LinkAsset> out = new ArrayList<>();
        for (LinkAsset link : links) {
            if (link != null && link.usable()) {
                out.add(link);
            }
        }
        return List.copyOf(out);
    }

    /**
     * The body's parts as authored, in the order written: null when no {@code Sections} is written (the
     * view then reads the page's own order), else every entry the list holds, an empty list staying empty.
     * The entries are read as written; the view caps and checks them.
     */
    @Nullable
    public List<AlmanacSectionAsset> sections() {
        if (sections == null) {
            return null;
        }
        List<AlmanacSectionAsset> out = new ArrayList<>();
        for (AlmanacSectionAsset section : sections) {
            if (section != null) {
                out.add(section);
            }
        }
        return List.copyOf(out);
    }

    /**
     * What is wrong with this page that does not stop it loading, each a warning: a colour that is not
     * {@code #rrggbb} (read as unauthored), a link left out, more hero items than the hero draws, a picture
     * naming both an item and an NPC; and in the {@code Sections} the page draws, an entry naming no part or
     * two, a group that is no part of the page (one warning per entry), a built-in part placed again, too many
     * entries, a banner with nothing to show or too many items, a
     * collection repeating an item or listing too many, a slot's {@code Requires} condition a slot does not read,
     * and a banner's or a collection's button left out; a roll naming no title or one twice, a record naming no
     * source, an empty note or one with too many bullets, a row of buttons with none to show, too many, or one left
     * out; and on a standing page, anything only a season's page reads. A slot gated on a missing mod is not on this
     * server, so it raises none.
     */
    @Nonnull
    public List<Finding> findings() {
        String source = id == null ? "" : id;
        List<Finding> out = new ArrayList<>();
        if (blankToNull(accent) != null && accent() == null) {
            out.add(Finding.warning(DOMAIN, FINDING_COLOUR, "Accent '" + accent.trim() + "' is not a #rrggbb "
                    + "colour, so the season takes the shared accent", source));
        }
        PlateComposition composition = hero == null ? null : hero.composition();
        if (composition != null) {
            colourFindings(composition, "Hero.Composition", "the composed top", source, out);
            pictureFindings(composition, "Hero.Composition", source, out);
            if (composition.items().size() > HERO_MAX_ITEMS) {
                out.add(Finding.warning(DOMAIN, FINDING_HERO_ITEMS, "Hero.Composition.Items names "
                        + composition.items().size() + " items and the hero draws the first " + HERO_MAX_ITEMS,
                        source));
            }
        }
        if (links != null) {
            for (LinkAsset link : links) {
                if (link != null && !link.usable()) {
                    out.add(Finding.warning(DOMAIN, FINDING_LINK, "a link "
                            + (link.textKey() == null ? "with no TextKey" : "'" + link.textKey() + "'")
                            + " has no words or opens nothing this server has, so it is left out", source));
                }
            }
        }
        if (standing()) {
            if (stats != null && !stats.isEmpty()) {
                out.add(Finding.warning(DOMAIN, FINDING_SEASON_ONLY, "Stats counts a season's tallies, and this "
                        + "standing page belongs to no season, so they are not shown", source));
            }
            if (getKeepsake() != null) {
                out.add(Finding.warning(DOMAIN, FINDING_SEASON_ONLY, "Keepsake names a season's yearly keepsake, "
                        + "and this standing page belongs to no season, so it shows no keepsake shelf", source));
            }
        }
        sectionFindings(source, out);
        if (onlyWithNames() && !anyRoll()) {
            out.add(Finding.warning(DOMAIN, FINDING_NAMES_WITHOUT_ROLL, "OnlyWithNames lists the page only while a "
                    + "Roll on it names somebody, and it has no Roll, so it is never listed", source));
        }
        return List.copyOf(out);
    }

    /** Does a {@code Sections} entry the page draws hold a {@code Roll}? */
    private boolean anyRoll() {
        List<AlmanacSectionAsset> entries = sections();
        for (int i = 0; i < entries.size() && i < SECTIONS_MAX; i++) {
            if (entries.get(i).roll() != null) {
                return true;
            }
        }
        return false;
    }

    /** The three colour checks a composition gets, the hero's and every banner's alike. */
    private static void colourFindings(@Nonnull PlateComposition composition, @Nonnull String where,
            @Nonnull String what, @Nonnull String source, @Nonnull List<Finding> out) {
        if (composition.backgroundMalformed()) {
            out.add(Finding.warning(DOMAIN, FINDING_COLOUR, where + ".Background is not a #rrggbb colour, so "
                    + what + " takes the season's accent", source));
        }
        if (composition.gradientMalformed()) {
            out.add(Finding.warning(DOMAIN, FINDING_COLOUR, where + ".Gradient needs a #rrggbb Top and Bottom, so "
                    + "it is not drawn", source));
        }
        if (composition.glowMalformed()) {
            out.add(Finding.warning(DOMAIN, FINDING_COLOUR, where + ".Glow needs a #rrggbb Color, so it is not "
                    + "drawn", source));
        }
    }

    /** A composition's pictures that name both an item and an NPC, the hero's and every banner's alike. */
    private static void pictureFindings(@Nonnull PlateComposition composition, @Nonnull String where,
            @Nonnull String source, @Nonnull List<Finding> out) {
        for (PlateComposition.Placement placement : composition.items()) {
            if (placement.namesBoth()) {
                out.add(Finding.warning(DOMAIN, FINDING_PICTURE_HAS_TWO, where + ".Items names the item '"
                        + placement.item() + "' and the NPC '" + placement.npc() + "' in one picture; a picture "
                        + "shows one, so the item is drawn and the NPC is ignored", source));
            }
        }
    }

    /** The {@code Sections} findings, entry by entry over the entries the page draws, then the cap. */
    private void sectionFindings(@Nonnull String source, @Nonnull List<Finding> out) {
        List<AlmanacSectionAsset> entries = sections();
        if (entries == null) {
            return;
        }
        Set<String> placed = new HashSet<>();
        for (int i = 0; i < entries.size() && i < SECTIONS_MAX; i++) {
            AlmanacSectionAsset entry = entries.get(i);
            String where = "Sections[" + i + "]";
            List<String> written = entry.partsWritten();
            String part = entry.part();
            List<String> unknown = entry.unknownParts();
            if (part == null) {
                if (unknown.isEmpty()) {
                    out.add(Finding.warning(DOMAIN, FINDING_SECTION_EMPTY, where + " names no part, so it is skipped",
                            source));
                } else {
                    out.add(Finding.warning(DOMAIN, FINDING_SECTION_UNKNOWN_PART, where + " names " + quoted(unknown)
                            + ", which is no part of a season page, so it is skipped", source));
                }
                continue;
            }
            if (!unknown.isEmpty()) {
                out.add(Finding.warning(DOMAIN, FINDING_SECTION_UNKNOWN_PART, where + " also names " + quoted(unknown)
                        + ", which is no part of a season page, so only " + part + " is drawn", source));
            }
            if (written.size() > 1) {
                out.add(Finding.warning(DOMAIN, FINDING_SECTION_HAS_TWO, where + " names " + spoken(written)
                        + "; one entry draws one part, so only " + part + " is drawn", source));
            }
            if (standing() && AlmanacSectionAsset.SEASON_ONLY.contains(part)) {
                out.add(Finding.warning(DOMAIN, FINDING_SEASON_ONLY, where + " places " + part + ", which reads a "
                        + "season, and this standing page belongs to no season, so it is skipped", source));
                continue;
            }
            if (AlmanacSectionAsset.BUILT_IN.contains(part) && !placed.add(part)) {
                out.add(Finding.warning(DOMAIN, FINDING_SECTION_REPEATED, where + " places " + part + " again, "
                        + "which is drawn at its first place only", source));
            }
            BannerAsset banner = entry.banner();
            if (banner != null) {
                bannerFindings(banner, where + ".Banner", source, out);
            }
            AlmanacCollectionAsset collection = entry.collection();
            if (collection != null) {
                collectionFindings(collection, where + ".Collection", source, out);
            }
            recordPartFindings(entry, where, source, out);
        }
        if (entries.size() > SECTIONS_MAX) {
            out.add(Finding.warning(DOMAIN, FINDING_SECTIONS_OVER_CAP, "Sections names " + entries.size()
                    + " entries and the page draws the first " + SECTIONS_MAX, source));
        }
    }

    /** The four parts that read records rather than a season: a roll, a record, a note and a row of buttons. */
    private static void recordPartFindings(@Nonnull AlmanacSectionAsset entry, @Nonnull String where,
            @Nonnull String source, @Nonnull List<Finding> out) {
        AlmanacRollAsset roll = entry.roll();
        if (roll != null) {
            if (roll.titles().isEmpty() && roll.source() == null) {
                out.add(Finding.warning(DOMAIN, FINDING_ROLL_EMPTY, where + ".Roll names no title in Titles and no "
                        + "Source, so it is skipped", source));
            } else if (roll.repeatsATitle()) {
                out.add(Finding.warning(DOMAIN, FINDING_ROLL_TITLE_REPEATED, where + ".Roll names a title twice in "
                        + "Titles; its holders are named once, under its first place", source));
            }
        }
        AlmanacRecordAsset record = entry.record();
        if (record != null && record.source() == null) {
            out.add(Finding.warning(DOMAIN, FINDING_RECORD_NO_SOURCE, where + ".Record names no Source, so it is "
                    + "skipped", source));
        }
        AlmanacNoteAsset note = entry.note();
        if (note != null) {
            if (note.nothingWritten()) {
                out.add(Finding.warning(DOMAIN, FINDING_NOTE_EMPTY, where + ".Note names no heading, paragraph or "
                        + "bullet, so it is skipped", source));
            } else if (note.bullets().size() > AlmanacNoteAsset.BULLETS_MAX) {
                out.add(Finding.warning(DOMAIN, FINDING_NOTE_BULLETS_OVER_CAP, where + ".Note names "
                        + note.bullets().size() + " bullets and draws the first " + AlmanacNoteAsset.BULLETS_MAX,
                        source));
            }
        }
        AlmanacActionsAsset actions = entry.actions();
        if (actions != null) {
            int leftOut = actions.buttonsLeftOut();
            if (leftOut > 0) {
                out.add(Finding.warning(DOMAIN, FINDING_LINK, where + ".Actions has " + leftOut + " button(s) with "
                        + "no words or opening nothing this server has, so they are left out", source));
            }
            if (actions.entries().isEmpty()) {
                out.add(Finding.warning(DOMAIN, FINDING_ACTIONS_EMPTY, where + ".Actions has no button this server "
                        + "can show, so it is skipped", source));
            } else if (actions.entries().size() > ACTIONS_MAX) {
                out.add(Finding.warning(DOMAIN, FINDING_ACTIONS_OVER_CAP, where + ".Actions names "
                        + actions.entries().size() + " buttons and one row draws the first " + ACTIONS_MAX, source));
            }
        }
    }

    private static void bannerFindings(@Nonnull BannerAsset banner, @Nonnull String where,
            @Nonnull String source, @Nonnull List<Finding> out) {
        if (banner.nothingWritten()) {
            out.add(Finding.warning(DOMAIN, FINDING_BANNER_EMPTY, where + " names no Art, Composition, Text or "
                    + "Button, so it shows nothing and is skipped", source));
        }
        PlateComposition composition = banner.composition();
        if (composition != null) {
            colourFindings(composition, where + ".Composition", "the banner", source, out);
            pictureFindings(composition, where + ".Composition", source, out);
            if (composition.items().size() > HERO_MAX_ITEMS) {
                out.add(Finding.warning(DOMAIN, FINDING_BANNER_ITEMS, where + ".Composition.Items names "
                        + composition.items().size() + " items and a banner draws the first " + HERO_MAX_ITEMS,
                        source));
            }
        }
        if (banner.buttonLeftOut()) {
            out.add(Finding.warning(DOMAIN, FINDING_LINK, where + ".Button has no words or opens nothing this "
                    + "server has, so it is left out", source));
        }
    }

    private static void collectionFindings(@Nonnull AlmanacCollectionAsset collection, @Nonnull String where,
            @Nonnull String source, @Nonnull List<Finding> out) {
        List<AlmanacCollectionAsset.Slot> slots = collection.slots();
        Set<String> seen = new HashSet<>();
        for (AlmanacCollectionAsset.Slot slot : slots) {
            if (!seen.add(slot.item().toLowerCase(Locale.ROOT))) {
                out.add(Finding.warning(DOMAIN, FINDING_COLLECTION_ITEM_REPEATED, where + ".Items lists '"
                        + slot.item() + "' again; an item keeps its first place", source));
            }
        }
        if (slots.size() > COLLECTION_MAX_ITEMS) {
            out.add(Finding.warning(DOMAIN, FINDING_COLLECTION_ITEMS_OVER_CAP, where + ".Items names "
                    + slots.size() + " items and the grid reads only the first " + COLLECTION_MAX_ITEMS, source));
        }
        if (collection.buttonLeftOut()) {
            out.add(Finding.warning(DOMAIN, FINDING_LINK, where + ".Button has no words or opens nothing this "
                    + "server has, so it is left out", source));
        }
    }

    /** {@code Banner}, {@code Banner and Tallies}, {@code Banner, Collection and Tallies}. */
    @Nonnull
    private static String spoken(@Nonnull List<String> parts) {
        if (parts.size() < 2) {
            return String.join("", parts);
        }
        return String.join(", ", parts.subList(0, parts.size() - 1)) + " and " + parts.get(parts.size() - 1);
    }

    /** {@code 'Picks'}, {@code 'Picks' and 'Road'}: names an author wrote, quoted. */
    @Nonnull
    private static String quoted(@Nonnull List<String> names) {
        List<String> out = new ArrayList<>();
        for (String name : names) {
            out.add("'" + name + "'");
        }
        return spoken(out);
    }

    @Nullable
    private static String blankToNull(@Nullable String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
