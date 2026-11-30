package com.ziggfreed.common.almanac.asset;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.achievement.asset.AchievementAssetStore;
import com.ziggfreed.common.almanac.AlmanacKeepsakeCheck;
import com.ziggfreed.common.almanac.AlmanacKeys;
import com.ziggfreed.common.almanac.AlmanacRecords;
import com.ziggfreed.common.almanac.AlmanacRolls;
import com.ziggfreed.common.almanac.AlmanacSwitch;
import com.ziggfreed.common.almanac.view.AlmanacView;
import com.ziggfreed.common.inventory.ItemIds;
import com.ziggfreed.common.occurrence.Occurrences;
import com.ziggfreed.common.progress.ObjectiveKindRegistry;
import com.ziggfreed.common.progress.runtime.ProgressionRuntime;
import com.ziggfreed.common.ui.page.BannerAsset;
import com.ziggfreed.common.ui.page.LinkAsset;
import com.ziggfreed.common.ui.page.PlateComposition;
import com.ziggfreed.common.ui.route.Destination;
import com.ziggfreed.common.ui.route.Destinations;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.validation.Finding;
import com.ziggfreed.common.validation.TextKeyAudit;

/**
 * The content audit over the folded pages (a season's and a standing one), filed under the {@value #DOMAIN} domain:
 * what an author
 * got wrong in a page, said while the file is still open. While the owner has the Almanac switched off the
 * engine walk reports nothing, since off means absent.
 *
 * <p>Split the way every validator in this family is: {@link #audit()} is the engine walk (it never throws,
 * and asks the calendar through zc-core's occurrence slot, never zc-calendar) and the second {@code audit}
 * is the pure core a test drives with fakes for the calendar, the item store, the objective vocabulary and
 * the lang catalogue.
 *
 * <p>A page's own findings ({@link AlmanacEntryAsset#findings()}: {@code COLOUR_NOT_HEX},
 * {@code LINK_LEFT_OUT}, {@code HERO_ITEMS_OVER_CAP}, {@code PICTURE_HAS_TWO} (a hero's or a banner's picture
 * naming both an {@code Item} and an {@code Npc}: the item is drawn), and over its {@code Sections}
 * {@code SECTION_EMPTY}, {@code SECTION_UNKNOWN_PART}, {@code SECTION_HAS_TWO}, {@code SECTION_REPEATED},
 * {@code SECTIONS_OVER_CAP},
 * {@code BANNER_EMPTY}, {@code BANNER_ITEMS_OVER_CAP}, {@code COLLECTION_ITEMS_OVER_CAP},
 * and {@code COLLECTION_ITEM_REPEATED}, each a warning) are folded in as they are. A collection slot gated on a mod this server lacks is not here at all
 * ({@code AlmanacCollectionAsset.slots()}), so nothing below asks it. The codes this audit adds, each a stable
 * machine token a consumer may filter on:
 * <ul>
 *   <li>ERROR {@link #PAGE_ID_UNUSABLE} (the page is skipped whole, so nothing more is asked of it),
 *       {@link #STAT_ID_UNUSABLE}, {@link #MISSING_KIND} and {@link #UNPRODUCIBLE_KIND} (the tally line can
 *       never count; the last two are the tokens the quest and achievement pools use);</li>
 *   <li>WARNING {@link #UNKNOWN_EVENT} (a season's page is never listed; a standing page, which no event answers
 *       for, is never asked), {@link #UNKNOWN_RECORD_SOURCE} (a {@code Record} part names a source no installed mod
 *       registered, so it draws nothing; the engine walk asks it of the live sources), {@link #UNKNOWN_ROLL_SOURCE} (a
 *       {@code Roll} names such a source and writes no {@code Titles} to read instead; INFO {@link #PAGE_WAITS_FOR_NAMES}
 *       in the engine walk, a page written {@code OnlyWithNames} not listed yet), {@link #UNKNOWN_KEEPSAKE} (the page's
 *       {@code Keepsake} names no achievement file this server loads, or only an {@code Abstract} one, so the
 *       page shows no keepsake shelf), {@link #UNKNOWN_ICON}, {@link #UNKNOWN_HERO_ITEM}, {@link #UNKNOWN_KIND},
 *       {@link #UNKNOWN_COLLECTION_ITEM} (that slot is left out), {@link #COLLECTION_EMPTY} (a collection none
 *       of whose slots the grid reads names an item this server has, so it is left out whole, and nothing it
 *       would show is asked further), {@link #UNKNOWN_BANNER_ITEM} (that picture is left off the banner),
 *       {@link #UNKNOWN_HERO_NPC} and {@link #UNKNOWN_BANNER_NPC} (a picture's {@code Npc} names no NPC role this
 *       server has, so that portrait is left off; asked only of a picture that names no item, and only when the
 *       roles are in hand), and {@link TextKeyAudit#UNKNOWN_TEXT_KEY} for a key the page shows that no loaded lang
 *       file ships, its sections' keys included;</li>
 *   <li>and each section Button's destination, asked of its own type (the engine walk asks
 *       {@code Destinations.validate}, so a storefront button that names no storefront reports what the
 *       storefront's own check says).</li>
 * </ul>
 *
 * <p>A page's {@code Keepsake} is also asked against the cross-season ladders: the engine walk carries
 * {@code AlmanacKeepsakeCheck}'s findings ({@code KEEPSAKE_NOT_PICKED}, {@code PICKED_NOT_A_KEEPSAKE}), so
 * zc's boot audit counts them in this pass. The page's {@code Hero.Art} picture is not asked.
 */
public final class AlmanacValidator {

    public static final String DOMAIN = "almanac";

    /** The label the Almanac audit's lines carry when it is logged whole (zc's boot audit). */
    public static final String LOG_LABEL = "[almanac] audit";

    public static final String PAGE_ID_UNUSABLE = "PAGE_ID_UNUSABLE";
    public static final String UNKNOWN_EVENT = "UNKNOWN_EVENT";
    public static final String UNKNOWN_KEEPSAKE = "UNKNOWN_KEEPSAKE";
    public static final String UNKNOWN_ICON = "UNKNOWN_ICON";
    public static final String UNKNOWN_HERO_ITEM = "UNKNOWN_HERO_ITEM";
    public static final String STAT_ID_UNUSABLE = "STAT_ID_UNUSABLE";
    public static final String MISSING_KIND = "MISSING_KIND";
    public static final String UNKNOWN_KIND = "UNKNOWN_KIND";
    public static final String UNPRODUCIBLE_KIND = "UNPRODUCIBLE_KIND";
    public static final String UNKNOWN_COLLECTION_ITEM = "UNKNOWN_COLLECTION_ITEM";
    public static final String COLLECTION_EMPTY = "COLLECTION_EMPTY";
    public static final String UNKNOWN_BANNER_ITEM = "UNKNOWN_BANNER_ITEM";
    public static final String UNKNOWN_HERO_NPC = "UNKNOWN_HERO_NPC";
    public static final String UNKNOWN_BANNER_NPC = "UNKNOWN_BANNER_NPC";
    public static final String UNKNOWN_RECORD_SOURCE = "UNKNOWN_RECORD_SOURCE";
    public static final String UNKNOWN_ROLL_SOURCE = "UNKNOWN_ROLL_SOURCE";
    public static final String PAGE_WAITS_FOR_NAMES = "PAGE_WAITS_FOR_NAMES";

    /** The pure core's destination check when none is asked: nothing to say. */
    private static final BiFunction<Destination, String, List<Finding>> NO_DESTINATION_CHECK =
            (destination, source) -> List.of();

    private AlmanacValidator() {
    }

    /**
     * The engine walk over every folded page, against the calendar (through the occurrence slot), the live
     * item store, the shared objective vocabulary, the lang catalogue and the loaded achievement files; then the
     * keepsake check over the loaded pages and achievement files ({@code AlmanacKeepsakeCheck}, which prints
     * nothing itself on a boot that runs this walk as zc's boot audit).
     */
    @Nonnull
    public static List<Finding> audit() {
        try {
            if (!AlmanacSwitch.isOn()) {
                return List.of();
            }
            List<Finding> out = new ArrayList<>(audit(AlmanacEntryConfig.getInstance().all().values(),
                    AlmanacValidator::eventLoaded, ItemIds::exists, ProgressionRuntime.objectiveKinds(),
                    TextKeyAudit.liveCatalogue(),
                    // A keepsake the mod gate refused is absent by design and named nowhere.
                    keepsake -> AlmanacKeepsakeCheck.loaded(keepsake, AchievementAssetStore.getInstance().assets())
                            || AchievementAssetStore.getInstance().modGateRefused(keepsake),
                    Destinations::validate, AlmanacView::roleLoaded));
            out.addAll(unknownRecordSources(AlmanacEntryConfig.getInstance().all().values(), AlmanacRecords::has));
            out.addAll(unknownRollSources(AlmanacEntryConfig.getInstance().all().values(), AlmanacRolls::has));
            out.addAll(waitingForNames(AlmanacEntryConfig.getInstance().all().values(),
                    AlmanacView::namesSomebodyIfAsked));
            out.addAll(AlmanacKeepsakeCheck.findings());
            return out;
        } catch (Throwable t) {
            SafeLog.warn("[almanac] the Almanac audit failed: " + t.getMessage(), t);
            return List.of();
        }
    }

    /**
     * The pure core, pages in id order and each page's lines in name order, so a report reads the same
     * twice running.
     *
     * @param eventLoaded whether the calendar has loaded an event of that id, switched on or off
     * @param itemKnown   whether an item id names a loaded item
     * @param kinds       the objective vocabulary a tally line's Kind is asked of; null asks nothing
     * @param keyShipped  whether a loaded lang file ships a key
     */
    @Nonnull
    public static List<Finding> audit(@Nonnull Collection<AlmanacEntryAsset> pages,
            @Nonnull Predicate<String> eventLoaded, @Nonnull Predicate<String> itemKnown,
            @Nullable ObjectiveKindRegistry kinds, @Nonnull Predicate<String> keyShipped) {
        return audit(pages, eventLoaded, itemKnown, kinds, keyShipped, null, NO_DESTINATION_CHECK);
    }

    /**
     * {@link #audit(Collection, Predicate, Predicate, ObjectiveKindRegistry, Predicate)} that also asks each page's
     * {@code Keepsake} of the achievements.
     *
     * @param keepsakeKnown whether a keepsake id (normalized) names an achievement this server loads; null asks
     *                      nothing
     */
    @Nonnull
    public static List<Finding> audit(@Nonnull Collection<AlmanacEntryAsset> pages,
            @Nonnull Predicate<String> eventLoaded, @Nonnull Predicate<String> itemKnown,
            @Nullable ObjectiveKindRegistry kinds, @Nonnull Predicate<String> keyShipped,
            @Nullable Predicate<String> keepsakeKnown) {
        return audit(pages, eventLoaded, itemKnown, kinds, keyShipped, keepsakeKnown, NO_DESTINATION_CHECK);
    }

    /**
     * {@link #audit(Collection, Predicate, Predicate, ObjectiveKindRegistry, Predicate)} that also asks each
     * section Button's destination of its own type.
     *
     * @param destinationCheck what a destination's type says about its fields, given the destination and the
     *                         page's id (so its findings carry the page as their source)
     */
    @Nonnull
    public static List<Finding> audit(@Nonnull Collection<AlmanacEntryAsset> pages,
            @Nonnull Predicate<String> eventLoaded, @Nonnull Predicate<String> itemKnown,
            @Nullable ObjectiveKindRegistry kinds, @Nonnull Predicate<String> keyShipped,
            @Nonnull BiFunction<Destination, String, List<Finding>> destinationCheck) {
        return audit(pages, eventLoaded, itemKnown, kinds, keyShipped, null, destinationCheck);
    }

    /**
     * The pure core: every page check, each page's {@code Keepsake} asked of the achievements when
     * {@code keepsakeKnown} is given, and each section Button's destination asked of its own type.
     *
     * @param keepsakeKnown    whether a keepsake id (normalized) names an achievement this server loads; null
     *                         asks nothing
     * @param destinationCheck what a destination's type says about its fields, given the destination and the
     *                         page's id (so its findings carry the page as their source)
     */
    @Nonnull
    public static List<Finding> audit(@Nonnull Collection<AlmanacEntryAsset> pages,
            @Nonnull Predicate<String> eventLoaded, @Nonnull Predicate<String> itemKnown,
            @Nullable ObjectiveKindRegistry kinds, @Nonnull Predicate<String> keyShipped,
            @Nullable Predicate<String> keepsakeKnown,
            @Nonnull BiFunction<Destination, String, List<Finding>> destinationCheck) {
        return audit(pages, eventLoaded, itemKnown, kinds, keyShipped, keepsakeKnown, destinationCheck, null);
    }

    /**
     * The pure core with every check: {@link #audit(Collection, Predicate, Predicate, ObjectiveKindRegistry,
     * Predicate, Predicate, BiFunction)} that also asks each picture's {@code Npc} (one naming no item) of the
     * server's NPC roles.
     *
     * @param roleKnown whether an NPC role id names a role this server has; null asks nothing
     */
    @Nonnull
    public static List<Finding> audit(@Nonnull Collection<AlmanacEntryAsset> pages,
            @Nonnull Predicate<String> eventLoaded, @Nonnull Predicate<String> itemKnown,
            @Nullable ObjectiveKindRegistry kinds, @Nonnull Predicate<String> keyShipped,
            @Nullable Predicate<String> keepsakeKnown,
            @Nonnull BiFunction<Destination, String, List<Finding>> destinationCheck,
            @Nullable Predicate<String> roleKnown) {
        List<AlmanacEntryAsset> ordered = new ArrayList<>();
        for (AlmanacEntryAsset page : pages) {
            if (page != null && page.getId() != null) {
                ordered.add(page);
            }
        }
        ordered.sort(Comparator.comparing(AlmanacEntryAsset::getId));
        List<Finding> out = new ArrayList<>();
        for (AlmanacEntryAsset page : ordered) {
            auditPage(page, eventLoaded, itemKnown, kinds, keyShipped, keepsakeKnown, destinationCheck, roleKnown,
                    out);
        }
        return out;
    }

    /**
     * Every {@code Record} part, among the parts each page draws, naming a source {@code sourceKnown} says no installed
     * mod registered: a {@link #UNKNOWN_RECORD_SOURCE} warning, since it draws nothing until that mod is installed.
     * Pages in id order.
     */
    @Nonnull
    public static List<Finding> unknownRecordSources(@Nonnull Collection<AlmanacEntryAsset> pages,
            @Nonnull Predicate<String> sourceKnown) {
        List<AlmanacEntryAsset> ordered = new ArrayList<>();
        for (AlmanacEntryAsset page : pages) {
            if (page != null && page.getId() != null && page.sections() != null) {
                ordered.add(page);
            }
        }
        ordered.sort(Comparator.comparing(AlmanacEntryAsset::getId));
        List<Finding> out = new ArrayList<>();
        for (AlmanacEntryAsset page : ordered) {
            List<AlmanacSectionAsset> sections = page.sections();
            for (int i = 0; i < sections.size() && i < AlmanacEntryAsset.SECTIONS_MAX; i++) {
                AlmanacRecordAsset record = sections.get(i).record();
                String source = record == null ? null : record.source();
                if (source != null && !sourceKnown.test(source)) {
                    out.add(Finding.warning(DOMAIN, UNKNOWN_RECORD_SOURCE, "the page '" + page.getId() + "' Sections["
                            + i + "].Record names the source '" + source + "', which no installed mod registers, so it "
                            + "draws nothing", page.getId()));
                }
            }
        }
        return out;
    }

    /**
     * Every {@code Roll} part, among the parts each page draws, naming a source {@code sourceKnown} says no installed
     * mod registered and writing no {@code Titles} to read instead: a {@link #UNKNOWN_ROLL_SOURCE} warning, since it
     * draws nothing until that mod is installed. A roll with its own Titles reads them meanwhile, and says nothing.
     * Pages in id order.
     */
    @Nonnull
    public static List<Finding> unknownRollSources(@Nonnull Collection<AlmanacEntryAsset> pages,
            @Nonnull Predicate<String> sourceKnown) {
        List<AlmanacEntryAsset> ordered = new ArrayList<>();
        for (AlmanacEntryAsset page : pages) {
            if (page != null && page.getId() != null && page.sections() != null) {
                ordered.add(page);
            }
        }
        ordered.sort(Comparator.comparing(AlmanacEntryAsset::getId));
        List<Finding> out = new ArrayList<>();
        for (AlmanacEntryAsset page : ordered) {
            List<AlmanacSectionAsset> sections = page.sections();
            for (int i = 0; i < sections.size() && i < AlmanacEntryAsset.SECTIONS_MAX; i++) {
                AlmanacRollAsset roll = sections.get(i).roll();
                String source = roll == null ? null : roll.source();
                if (source != null && roll.titles().isEmpty() && !sourceKnown.test(source)) {
                    out.add(Finding.warning(DOMAIN, UNKNOWN_ROLL_SOURCE, "the page '" + page.getId() + "' Sections["
                            + i + "].Roll names the source '" + source + "', which no installed mod registers, and "
                            + "writes no Titles to read instead, so it names nobody", page.getId()));
                }
            }
        }
        return out;
    }

    /**
     * Every switched-on page written {@code OnlyWithNames} that {@code named} says no roll of names anybody yet: an
     * INFO {@link #PAGE_WAITS_FOR_NAMES} line, since the Almanac does not list it until somebody holds one of its
     * titles. Pages in id order.
     */
    @Nonnull
    public static List<Finding> waitingForNames(@Nonnull Collection<AlmanacEntryAsset> pages,
            @Nonnull Predicate<AlmanacEntryAsset> named) {
        List<AlmanacEntryAsset> ordered = new ArrayList<>();
        for (AlmanacEntryAsset page : pages) {
            if (page != null && page.getId() != null && page.isEnabled() && page.onlyWithNames()) {
                ordered.add(page);
            }
        }
        ordered.sort(Comparator.comparing(AlmanacEntryAsset::getId));
        List<Finding> out = new ArrayList<>();
        for (AlmanacEntryAsset page : ordered) {
            if (!named.test(page)) {
                out.add(Finding.info(DOMAIN, PAGE_WAITS_FOR_NAMES, "the page '" + page.getId() + "' is listed only "
                        + "while a Roll on it names somebody, and none does yet, so the Almanac does not list it",
                        page.getId()));
            }
        }
        return out;
    }

    private static void auditPage(@Nonnull AlmanacEntryAsset page, @Nonnull Predicate<String> eventLoaded,
            @Nonnull Predicate<String> itemKnown, @Nullable ObjectiveKindRegistry kinds,
            @Nonnull Predicate<String> keyShipped, @Nullable Predicate<String> keepsakeKnown,
            @Nonnull BiFunction<Destination, String, List<Finding>> destinationCheck,
            @Nullable Predicate<String> roleKnown, @Nonnull List<Finding> out) {
        String id = page.getId();
        String where = (page.standing() ? "the standing page '" : "the season page '") + id + "'";
        if (!AlmanacKeys.usableId(id)) {
            out.add(Finding.error(DOMAIN, PAGE_ID_UNUSABLE, where + " is named with a character the tally format "
                    + "reserves (/ @ | : or a leading $), so the Almanac skips it whole; rename its file", id));
            return;
        }
        out.addAll(page.findings());
        if (!page.standing() && !eventLoaded.test(id)) {
            out.add(Finding.warning(DOMAIN, UNKNOWN_EVENT, where + " is named for no calendar event this server "
                    + "loads, so the Almanac never lists it; a page's file name is its event's id", id));
        }
        String keepsake = page.getKeepsake();
        if (keepsakeKnown != null && keepsake != null && !keepsake.isBlank()
                && !keepsakeKnown.test(AlmanacKeys.normalize(keepsake))) {
            out.add(Finding.warning(DOMAIN, UNKNOWN_KEEPSAKE, where + " names '" + keepsake.trim() + "' as its "
                    + "Keepsake, which is no achievement this server loads (or only an Abstract base other files "
                    + "inherit from), so the page shows no keepsake shelf; name the season's yearly keepsake", id));
        }
        checkItem(where + " Icon", page.getIcon(), UNKNOWN_ICON, "it shows no picture", itemKnown, id, out);
        TextKeyAudit.check(out, DOMAIN, id, where + " Text.TitleKey", page.titleKey(), keyShipped,
                "the season's name shows the raw key");
        TextKeyAudit.check(out, DOMAIN, id, where + " Text.FlavorKey", page.flavorKey(), keyShipped,
                "the line about the season shows the raw key");
        AlmanacHeroAsset hero = page.hero();
        PlateComposition composition = hero == null ? null : hero.composition();
        if (composition != null) {
            for (PlateComposition.Placement placement : composition.items()) {
                checkPicture(where + " Hero.Composition.Items", placement, UNKNOWN_HERO_ITEM, UNKNOWN_HERO_NPC,
                        "that picture is left off the top of the page", itemKnown, roleKnown, id, out);
            }
        }
        for (Map.Entry<String, AlmanacStatAsset> stat : new TreeMap<>(page.getStats()).entrySet()) {
            auditStat(where + " tally line '" + stat.getKey() + "'", stat.getKey(), stat.getValue(), itemKnown, kinds,
                    keyShipped, id, out);
        }
        for (LinkAsset link : page.links()) {
            TextKeyAudit.check(out, DOMAIN, id, where + " link", link.textKey(), keyShipped,
                    "the link shows the raw key");
        }
        List<AlmanacSectionAsset> sections = page.sections();
        if (sections == null) {
            return;
        }
        Set<String> placed = new HashSet<>();
        for (int i = 0; i < sections.size() && i < AlmanacEntryAsset.SECTIONS_MAX; i++) {
            AlmanacSectionAsset section = sections.get(i);
            String part = section.part();
            if (part == null || (page.standing() && AlmanacSectionAsset.SEASON_ONLY.contains(part))
                    || (AlmanacSectionAsset.BUILT_IN.contains(part) && !placed.add(part))) {
                continue;
            }
            auditSection(where + " Sections[" + i + "]", section, itemKnown, keyShipped, destinationCheck, roleKnown,
                    id, out);
        }
    }

    /**
     * One drawn section: its pictures' items, every key it shows, and its button's destination. A collection with no
     * item this server has is left out whole: its unknown items and {@link #COLLECTION_EMPTY} say why, and nothing
     * it would show is asked.
     */
    private static void auditSection(@Nonnull String where, @Nonnull AlmanacSectionAsset section,
            @Nonnull Predicate<String> itemKnown, @Nonnull Predicate<String> keyShipped,
            @Nonnull BiFunction<Destination, String, List<Finding>> destinationCheck,
            @Nullable Predicate<String> roleKnown, @Nonnull String id, @Nonnull List<Finding> out) {
        BannerAsset banner = section.banner();
        if (banner != null) {
            String at = where + ".Banner";
            PlateComposition composition = banner.composition();
            if (composition != null) {
                for (PlateComposition.Placement placement : composition.items()) {
                    checkPicture(at + ".Composition.Items", placement, UNKNOWN_BANNER_ITEM, UNKNOWN_BANNER_NPC,
                            "that picture is left off the banner", itemKnown, roleKnown, id, out);
                }
            }
            TextKeyAudit.check(out, DOMAIN, id, at + ".Text.TitleKey", banner.titleKey(), keyShipped,
                    "the banner's title shows the raw key");
            TextKeyAudit.check(out, DOMAIN, id, at + ".Text.FlavorKey", banner.flavorKey(), keyShipped,
                    "the banner's line shows the raw key");
            auditButton(at + ".Button", banner.button(), keyShipped, destinationCheck, id, out);
        }
        AlmanacCollectionAsset collection = section.collection();
        if (collection != null) {
            String at = where + ".Collection";
            List<AlmanacCollectionAsset.Slot> slots = collection.slots();
            boolean draws = false;
            for (int i = 0; i < slots.size(); i++) {
                AlmanacCollectionAsset.Slot slot = slots.get(i);
                checkItem(at + ".Items", slot.item(), UNKNOWN_COLLECTION_ITEM, "that slot is left out", itemKnown,
                        id, out);
                draws |= i < AlmanacEntryAsset.COLLECTION_MAX_ITEMS && slot.item() != null
                        && itemKnown.test(slot.item());
            }
            if (draws) {
                TextKeyAudit.check(out, DOMAIN, id, at + ".Text.TitleKey", collection.titleKey(), keyShipped,
                        "the grid's heading shows the raw key");
                TextKeyAudit.check(out, DOMAIN, id, at + ".Text.FlavorKey", collection.flavorKey(), keyShipped,
                        "the line under the grid's heading shows the raw key");
                for (AlmanacCollectionAsset.Slot slot : slots) {
                    TextKeyAudit.check(out, DOMAIN, id, at + ".Items '" + slot.item() + "' SourceKey",
                            slot.sourceKey(), keyShipped, "its tooltip shows the raw key");
                }
                auditButton(at + ".Button", collection.button(), keyShipped, destinationCheck, id, out);
            } else {
                out.add(Finding.warning(DOMAIN, COLLECTION_EMPTY, at + " lists no item this server has among the "
                        + "slots its grid reads, so the grid is left out, its words and its button with it", id));
            }
        }
        AlmanacAchievementsAsset achievements = section.achievements();
        if (achievements != null && achievements.showButton()) {
            String at = where + ".Achievements.Button";
            TextKeyAudit.check(out, DOMAIN, id, at + ".TextKey", achievements.buttonTextKey(), keyShipped,
                    "the button into the book shows the raw key");
            if (achievements.buttonDestination() != null) {
                out.addAll(destinationCheck.apply(achievements.buttonDestination(), id));
            }
        }
        auditRecordParts(where, section, keyShipped, destinationCheck, id, out);
    }

    /** A roll's, a record's, a note's and a row of buttons' keys, and each button's destination. */
    private static void auditRecordParts(@Nonnull String where, @Nonnull AlmanacSectionAsset section,
            @Nonnull Predicate<String> keyShipped,
            @Nonnull BiFunction<Destination, String, List<Finding>> destinationCheck, @Nonnull String id,
            @Nonnull List<Finding> out) {
        AlmanacRollAsset roll = section.roll();
        if (roll != null && (!roll.titles().isEmpty() || roll.source() != null)) {
            String at = where + ".Roll";
            TextKeyAudit.check(out, DOMAIN, id, at + ".Text.TitleKey", roll.titleKey(), keyShipped,
                    "the roll's heading shows the raw key");
            TextKeyAudit.check(out, DOMAIN, id, at + ".Text.FlavorKey", roll.flavorKey(), keyShipped,
                    "the line under the roll's heading shows the raw key");
            TextKeyAudit.check(out, DOMAIN, id, at + ".CountKey", roll.countKey(), keyShipped,
                    "the roll's count shows the raw key");
            TextKeyAudit.check(out, DOMAIN, id, at + ".Empty.TitleKey", roll.emptyTitleKey(), keyShipped,
                    "the empty roll's title shows the raw key");
            TextKeyAudit.check(out, DOMAIN, id, at + ".Empty.FlavorKey", roll.emptyFlavorKey(), keyShipped,
                    "the empty roll's line shows the raw key");
        }
        AlmanacRecordAsset record = section.record();
        if (record != null && record.source() != null) {
            String at = where + ".Record";
            TextKeyAudit.check(out, DOMAIN, id, at + ".Text.TitleKey", record.titleKey(), keyShipped,
                    "the record's heading shows the raw key");
            TextKeyAudit.check(out, DOMAIN, id, at + ".Text.FlavorKey", record.flavorKey(), keyShipped,
                    "the line under the record's heading shows the raw key");
        }
        AlmanacNoteAsset note = section.note();
        if (note != null) {
            String at = where + ".Note";
            TextKeyAudit.check(out, DOMAIN, id, at + ".Text.TitleKey", note.titleKey(), keyShipped,
                    "the note's heading shows the raw key");
            TextKeyAudit.check(out, DOMAIN, id, at + ".Text.FlavorKey", note.flavorKey(), keyShipped,
                    "the note's paragraph shows the raw key");
            for (AlmanacNoteAsset.Bullet bullet : note.bullets()) {
                TextKeyAudit.check(out, DOMAIN, id, at + ".Bullets TitleKey", bullet.titleKey(), keyShipped,
                        "the bullet shows the raw key");
                TextKeyAudit.check(out, DOMAIN, id, at + ".Bullets FlavorKey", bullet.flavorKey(), keyShipped,
                        "the line under the bullet shows the raw key");
            }
        }
        AlmanacActionsAsset actions = section.actions();
        if (actions != null) {
            for (AlmanacActionsAsset.Entry entry : actions.entries()) {
                auditButton(where + ".Actions.Buttons", entry.button(), keyShipped, destinationCheck, id, out);
            }
        }
    }

    /** A usable button's words, and its destination asked of its own type. */
    private static void auditButton(@Nonnull String where, @Nullable LinkAsset button,
            @Nonnull Predicate<String> keyShipped,
            @Nonnull BiFunction<Destination, String, List<Finding>> destinationCheck, @Nonnull String id,
            @Nonnull List<Finding> out) {
        if (button == null) {
            return;
        }
        TextKeyAudit.check(out, DOMAIN, id, where + ".TextKey", button.textKey(), keyShipped,
                "the button shows the raw key");
        out.addAll(destinationCheck.apply(button.destination(), id));
    }

    private static void auditStat(@Nonnull String where, @Nonnull String name, @Nonnull AlmanacStatAsset stat,
            @Nonnull Predicate<String> itemKnown, @Nullable ObjectiveKindRegistry kinds,
            @Nonnull Predicate<String> keyShipped, @Nonnull String id, @Nonnull List<Finding> out) {
        String statId = AlmanacKeys.normalize(name);
        if (!AlmanacKeys.usableId(statId)) {
            out.add(Finding.error(DOMAIN, STAT_ID_UNUSABLE, where + " is named with a character the tally format "
                    + "reserves (/ @ | : or a leading $), so the line is skipped; rename it", id));
            return;
        }
        if (stat.isBlank()) {
            out.add(Finding.error(DOMAIN, MISSING_KIND, where + " names no Kind, so nothing could ever count it "
                    + "and the line is skipped", id));
            return;
        }
        if (kinds != null) {
            String kind = stat.toDefBuilder(statId, kinds).build().kind();
            if (!kinds.isRegistered(kind)) {
                out.add(Finding.warning(DOMAIN, UNKNOWN_KIND, where + " counts '" + stat.getKind().trim()
                        + "', which nothing registered, so it counts nothing until whichever mod fires it is "
                        + "installed", id));
            } else if (!kinds.isProducible(kind)) {
                out.add(Finding.error(DOMAIN, UNPRODUCIBLE_KIND, where + " counts '" + stat.getKind().trim()
                        + "', which is registered as something nothing ever fires, so it never counts", id));
            }
        }
        checkItem(where + " Icon", stat.getIcon(), UNKNOWN_ICON, "it shows no picture", itemKnown, id, out);
        TextKeyAudit.check(out, DOMAIN, id, where + " TextKey", stat.getTextKey(), keyShipped,
                "the line shows the raw key");
    }

    /**
     * One composed picture: its item asked of the items, else (a picture naming no item) its NPC asked of the roles
     * when they are in hand. A picture naming both draws its item, so its NPC is never asked here; the page's own
     * {@code PICTURE_HAS_TWO} says it is ignored.
     */
    private static void checkPicture(@Nonnull String where, @Nonnull PlateComposition.Placement placement,
            @Nonnull String itemCode, @Nonnull String npcCode, @Nonnull String cost,
            @Nonnull Predicate<String> itemKnown, @Nullable Predicate<String> roleKnown, @Nonnull String id,
            @Nonnull List<Finding> out) {
        if (placement.item() != null) {
            checkItem(where, placement.item(), itemCode, cost, itemKnown, id, out);
            return;
        }
        String npc = placement.npc();
        if (npc != null && roleKnown != null && !roleKnown.test(npc)) {
            out.add(Finding.warning(DOMAIN, npcCode, where + " names the NPC '" + npc + "', which is no NPC role "
                    + "this server has, so " + cost, id));
        }
    }

    private static void checkItem(@Nonnull String where, @Nullable String itemId, @Nonnull String code,
            @Nonnull String cost, @Nonnull Predicate<String> itemKnown, @Nonnull String id,
            @Nonnull List<Finding> out) {
        if (itemId != null && !itemKnown.test(itemId)) {
            out.add(Finding.warning(DOMAIN, code, where + " names the item '" + itemId + "', which is no loaded "
                    + "item, so " + cost, id));
        }
    }

    /**
     * Has the calendar loaded {@code eventId}, switched on or off? Asked of the occurrence slot itself rather
     * than {@code OccurrenceAlmanacCalendar}, whose answer is absence for an event switched off: a year answers
     * for any loaded event ({@code OccurrenceSource.currentYear}). Before the calendar fills the slot, or when
     * the source throws, nothing can be told, and cannot tell is not "missing".
     */
    private static boolean eventLoaded(@Nonnull String eventId) {
        try {
            return !Occurrences.isFilled()
                    || Occurrences.source().currentYear(eventId, System.currentTimeMillis()) != null;
        } catch (Throwable t) {
            return true;
        }
    }
}
