package com.ziggfreed.common.almanac.page;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.almanac.AlmanacRecords;
import com.ziggfreed.common.almanac.AlmanacText;
import com.ziggfreed.common.almanac.AlmanacTitles;
import com.ziggfreed.common.almanac.asset.AlmanacNoteAsset;
import com.ziggfreed.common.almanac.view.AlmanacLines;
import com.ziggfreed.common.almanac.view.AlmanacView;
import com.ziggfreed.common.almanac.view.AlmanacView.AchievementsSection;
import com.ziggfreed.common.almanac.view.AlmanacView.ActionsSection;
import com.ziggfreed.common.almanac.view.AlmanacView.Banner;
import com.ziggfreed.common.almanac.view.AlmanacView.BannerSection;
import com.ziggfreed.common.almanac.view.AlmanacView.CollectionItem;
import com.ziggfreed.common.almanac.view.AlmanacView.CollectionSection;
import com.ziggfreed.common.almanac.view.AlmanacView.Feat;
import com.ziggfreed.common.almanac.view.AlmanacView.Hero;
import com.ziggfreed.common.almanac.view.AlmanacView.HeroComposition;
import com.ziggfreed.common.almanac.view.AlmanacView.HeroGlow;
import com.ziggfreed.common.almanac.view.AlmanacView.HeroItem;
import com.ziggfreed.common.almanac.view.AlmanacView.KeepsakesSection;
import com.ziggfreed.common.almanac.view.AlmanacView.LinksSection;
import com.ziggfreed.common.almanac.view.AlmanacView.MonthMarks;
import com.ziggfreed.common.almanac.view.AlmanacView.NoteSection;
import com.ziggfreed.common.almanac.view.AlmanacView.Record;
import com.ziggfreed.common.almanac.view.AlmanacView.RecordSection;
import com.ziggfreed.common.almanac.view.AlmanacView.RollGroup;
import com.ziggfreed.common.almanac.view.AlmanacView.RollName;
import com.ziggfreed.common.almanac.view.AlmanacView.RollSection;
import com.ziggfreed.common.almanac.view.AlmanacView.Scope;
import com.ziggfreed.common.almanac.view.AlmanacView.Season;
import com.ziggfreed.common.almanac.view.AlmanacView.SeasonAchievements;
import com.ziggfreed.common.almanac.view.AlmanacView.SeasonLink;
import com.ziggfreed.common.almanac.view.AlmanacView.SeasonPage;
import com.ziggfreed.common.almanac.view.AlmanacView.Section;
import com.ziggfreed.common.almanac.view.AlmanacView.Standing;
import com.ziggfreed.common.almanac.view.AlmanacView.StandingPage;
import com.ziggfreed.common.almanac.view.AlmanacView.TalliesSection;
import com.ziggfreed.common.almanac.view.AlmanacView.Tally;
import com.ziggfreed.common.almanac.view.AlmanacView.Timing;
import com.ziggfreed.common.almanac.view.AlmanacView.YearChip;
import com.ziggfreed.common.almanac.view.AlmanacView.YearKeepsake;
import com.ziggfreed.common.i18n.ContentKeys;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.i18n.NativeNames;
import com.ziggfreed.common.progress.runtime.ProgressionTexts;
import com.ziggfreed.common.ui.UiRetint;
import com.ziggfreed.common.ui.kit.DetailBlock;
import com.ziggfreed.common.ui.kit.DetailLine;
import com.ziggfreed.common.ui.kit.EmptyState;
import com.ziggfreed.common.ui.kit.ItemSlotTile;
import com.ziggfreed.common.ui.kit.KeepsakeState;
import com.ziggfreed.common.ui.kit.KeepsakeTile;
import com.ziggfreed.common.ui.kit.LedgerModel;
import com.ziggfreed.common.ui.kit.LedgerRow;
import com.ziggfreed.common.ui.kit.LedgerSection;
import com.ziggfreed.common.ui.kit.Mark;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.kit.Pill;
import com.ziggfreed.common.ui.kit.Plate;
import com.ziggfreed.common.ui.kit.PlatePainter;
import com.ziggfreed.common.ui.kit.StatTile;
import com.ziggfreed.common.ui.kit.Tone;
import com.ziggfreed.common.ui.kit.ZigTokens;
import com.ziggfreed.common.ui.page.PagePart;
import com.ziggfreed.common.ui.page.PartPlan;
import com.ziggfreed.common.ui.route.Destination;

/**
 * What the Almanac page shows, as the kit's records and a few flags: the list as a ledger (On now, then All seasons,
 * then the standing pages), the banner card, the year at a glance and the record card (both only while a season is
 * listed), and the page being read (a season's hero, year chips, scope, tiles, keepsake shelf, achievements and links,
 * or a standing page's hero and links, and the page's parts in the order it writes them), or the empty state when no
 * page is listed. Pure: {@link AlmanacView} decides what a page says (which years, which scope, what is earned, whose
 * names a roll holds) and {@link AlmanacLines} how it reads; this maps both onto what the kit paints, so a test can read
 * every choice the page would otherwise hide. {@link AlmanacPage} paints it and decides nothing.
 */
record AlmanacPagePlan(@Nonnull LedgerModel seasons, @Nullable String selected, @Nullable BannerCard banner,
        @Nonnull RecordCard record, @Nonnull List<GlanceMonth> months, @Nullable SeasonBody body,
        @Nonnull EmptyState empty, boolean seasonsListed) {

    /** The list's sections: the seasons on now, then every other season, then the standing pages. */
    static final String LIVE_SECTION = "live";
    static final String ALL_SECTION = "all";
    static final String STANDING_SECTION = "standing";

    /** The empty state's picture: the Almanac's own (the rail tab's). */
    static final String EMPTY_PICTURE = "Deco_Scroll";

    /** A section never cuts its seasons short: the page has no "Show more" (every pick paints the whole list anew). */
    private static final int LIST_CAP = 1000;

    /** Which top a season's page draws: shipped art, a hero composed from item pictures, or its own picture. */
    enum HeroKind { ART, COMPOSED, PICTURE }

    /** A box on the 962 x 240 plate, by its top-left corner. */
    record HeroBox(int x, int y, int width, int height) implements Plate.Box {
    }

    /**
     * One picture of a composed hero or banner: its texture (an item's own icon, or an NPC's portrait when
     * {@code portrait}), where it sits, how big; {@code itemId} is null for a portrait.
     */
    record HeroPicture(@Nullable String itemId, @Nonnull String iconPath, @Nonnull HeroBox box, boolean portrait)
            implements Plate.Picture {
    }

    /** A composed hero's glow: its tint and its box, fitted onto the plate. */
    record HeroLight(@Nonnull String colorHex, @Nonnull HeroBox box) implements Plate.Light {
    }

    /**
     * The hero: its kind; the texture its art layer draws ({@code artTexture}: the art, or a composition's
     * background texture; null hides the layer, so the plate behind shows); the flat fill over the plate
     * ({@code fillHex}); the tint of the white sky ({@code skyHex}, null hides it); the glow; the composed
     * pictures; the season's own picture ({@code pictureTexture}, the {@code PICTURE} kind only); the chip, the
     * name, the dates line, and the line under it ({@code next}: a monthly or weekly season's next run, null for
     * any other); and the accent strip's colour, clamped. The kit's {@link PlatePainter} paints it.
     */
    record HeroPlan(@Nonnull HeroKind kind, @Nullable String artTexture, @Nullable String fillHex,
            @Nullable String skyHex, @Nullable HeroLight glow, @Nonnull List<HeroPicture> pictures,
            @Nullable String pictureTexture, @Nonnull Pill chip, @Nonnull Message title, @Nullable Message dates,
            @Nullable Message next, @Nonnull String accentHex) implements Plate.Hero {
    }

    /** One year chip: its words, what its click carries ({@code Year}), and its check and dot. */
    record YearChoice(@Nonnull Message label, @Nonnull String value, boolean on, boolean check, boolean dot) {
    }

    /** The keepsake shelf: "1 of 2 years" and a tile per year. */
    record KeepsakeShelf(@Nonnull Message meta, @Nonnull List<KeepsakeTile> tiles) {
    }

    /** The achievements section: "4 of 9 earned" and its bar (both absent with nothing listed), and the feats. */
    record AchievementShelf(@Nullable Message meta, @Nullable Float fraction, @Nonnull List<Pill> feats) {
    }

    /** One link button: its words and where it opens. */
    record LinkButton(@Nonnull Message label, @Nonnull Destination destination) {
    }

    /**
     * One part of the season's body, in the order the page draws it, carrying what its part paints and naming that
     * part ({@link AlmanacParts}), which the kit's {@code PagePainter} appends and paints.
     */
    sealed interface SectionPlan extends PartPlan permits TalliesPlan, KeepsakesPlan, LinksPlan, AchievementsPlan,
            BannerPlan, CollectionPlan, RollPlan, RecordPlan, NotePlan, ActionsPlan {
    }

    /**
     * A roll of a title's holders: its heading and count, the line under it, the names as the kit's list (a section
     * per title, the player looking marked by {@code selected}, their row id), and what it says while nobody holds one.
     */
    record RollPlan(@Nonnull Message title, @Nonnull Message meta, @Nullable Message line, @Nonnull LedgerModel names,
            @Nullable String selected, @Nonnull EmptyState empty) implements SectionPlan {

        @Override
        @Nonnull
        public PagePart<?, ?> part() {
            return AlmanacRecordParts.ROLL;
        }
    }

    /** The reader's record: its heading and caption (null for none), its line, its blocks of lines and its hint. */
    record RecordPlan(@Nullable Message title, @Nullable Message meta, @Nullable Message line,
            @Nonnull List<DetailBlock> blocks, @Nullable Message hint) implements SectionPlan {

        @Override
        @Nonnull
        public PagePart<?, ?> part() {
            return AlmanacRecordParts.RECORD;
        }
    }

    /** Plain words: a heading and a paragraph (null for none), and the bullets as the kit's lines. */
    record NotePlan(@Nullable Message title, @Nullable Message line, @Nonnull List<DetailLine> bullets)
            implements SectionPlan {

        @Override
        @Nonnull
        public PagePart<?, ?> part() {
            return AlmanacRecordParts.NOTE;
        }
    }

    /** A row of buttons, each opening its own destination by its place in the row. */
    record ActionsPlan(@Nonnull List<LinkButton> buttons) implements SectionPlan {

        @Override
        @Nonnull
        public PagePart<?, ?> part() {
            return AlmanacRecordParts.ACTIONS;
        }
    }

    /**
     * The year chips (each a click reopening the page on {@code eventId} in that year), the scope header and its
     * meta, the tiles and the first-time hint: the body's own.
     */
    record TalliesPlan(@Nonnull String eventId, @Nonnull List<YearChoice> years, @Nonnull Message scopeHeader,
            @Nonnull Message scopeMeta, @Nonnull List<StatTile> tiles, boolean hint) implements SectionPlan {

        @Override
        @Nonnull
        public PagePart<?, ?> part() {
            return AlmanacParts.TALLIES;
        }
    }

    /** The keepsake shelf: the body's {@code keepsakes} (the plan places this part only with a shelf). */
    record KeepsakesPlan(@Nullable KeepsakeShelf keepsakes) implements SectionPlan {

        @Override
        @Nonnull
        public PagePart<?, ?> part() {
            return AlmanacParts.KEEPSAKES;
        }
    }

    /** The links: the body's {@code links}. */
    record LinksPlan(@Nonnull List<LinkButton> links) implements SectionPlan {

        @Override
        @Nonnull
        public PagePart<?, ?> part() {
            return AlmanacParts.LINKS;
        }
    }

    /** The achievements (the body's {@code achievements}) and the button into the book (null: none). */
    record AchievementsPlan(@Nullable AchievementShelf achievements, @Nullable LinkButton cta) implements SectionPlan {

        @Override
        @Nonnull
        public PagePart<?, ?> part() {
            return AlmanacParts.ACHIEVEMENTS;
        }
    }

    /**
     * An inline banner on its own 906 x {@code height} plate: the texture its art layer draws (the art, or a
     * composition's background texture), the flat fill, the sky's tint, the glow fitted onto the plate, the item
     * pictures, its title and line, and its button.
     */
    record BannerPlan(@Nullable String artTexture, @Nullable String fillHex, @Nullable String skyHex,
            @Nullable HeroLight glow, @Nonnull List<HeroPicture> pictures, int height, @Nullable Message title,
            @Nullable Message line, @Nullable LinkButton button) implements SectionPlan, Plate.Layers {

        @Override
        @Nonnull
        public PagePart<?, ?> part() {
            return AlmanacParts.BANNER;
        }
    }

    /** The items grid: its heading, "1 of 3 found" and its bar, the line under it, the slots, and its button. */
    record CollectionPlan(@Nonnull Message title, @Nonnull Message meta, float fraction, @Nullable Message line,
            @Nonnull List<ItemSlotTile> slots, @Nullable LinkButton button) implements SectionPlan {

        @Override
        @Nonnull
        public PagePart<?, ?> part() {
            return AlmanacParts.COLLECTION;
        }
    }

    /**
     * The page being read: everything the right column shows, and its parts in the order drawn. {@code eventId} is the
     * page's id (a season's calendar event, or a standing page's own); a standing page reads no year, so its scope
     * header and meta are null and its years, tiles and shelves empty.
     */
    record SeasonBody(@Nonnull String eventId, @Nonnull HeroPlan hero, @Nullable Message flavor,
            @Nonnull List<YearChoice> years, @Nullable Message scopeHeader, @Nullable Message scopeMeta,
            @Nonnull List<StatTile> tiles, boolean hint, @Nullable KeepsakeShelf keepsakes,
            @Nullable AchievementShelf achievements, @Nonnull List<LinkButton> links,
            @Nonnull List<SectionPlan> sections) {

        /** The button the part at {@code index} (as a click carries it) shows, or null. */
        @Nullable
        LinkButton sectionButton(@Nullable String index) {
            return sectionButton(index, null);
        }

        /**
         * The button the part at {@code index} shows, or null; on a row of buttons, the one at {@code link} in it (both
         * as a click carries them).
         */
        @Nullable
        LinkButton sectionButton(@Nullable String index, @Nullable String link) {
            int i = parse(index);
            if (i < 0 || i >= sections.size()) {
                return null;
            }
            return switch (sections.get(i)) {
                case BannerPlan b -> b.button();
                case CollectionPlan c -> c.button();
                case AchievementsPlan a -> a.cta();
                case ActionsPlan a -> {
                    int j = parse(link);
                    yield j >= 0 && j < a.buttons().size() ? a.buttons().get(j) : null;
                }
                case TalliesPlan t -> null;
                case KeepsakesPlan k -> null;
                case LinksPlan l -> null;
                case RollPlan r -> null;
                case RecordPlan r -> null;
                case NotePlan n -> null;
            };
        }

        /** An index as a click carries it, or -1 for none or one that is no number. */
        private static int parse(@Nullable String index) {
            if (index == null) {
                return -1;
            }
            try {
                return Integer.parseInt(index.trim());
            } catch (NumberFormatException e) {
                return -1;
            }
        }
    }

    /** The cross-season banner card: its picture, its name, its count and bar (absent when it has none). */
    record BannerCard(@Nonnull Picture picture, @Nonnull Message name, @Nullable Message meta,
            @Nullable Float fraction) {
    }

    /** The record card: seasons taken part in and keepsakes earned, each a figure over its words. */
    record RecordCard(@Nonnull Message seasonsFigure, @Nonnull Message seasonsCaption,
            @Nonnull Message keepsakesFigure, @Nonnull Message keepsakesCaption) {
    }

    /**
     * One month row of the year at a glance: its short name, whether it is this month, one mark per season
     * running in it (each the season's accent, clamped), and the season a click on it opens (null: none).
     */
    record GlanceMonth(int month, @Nonnull Message label, boolean current, @Nonnull List<String> markHexes,
            @Nullable String firstEventId) {
    }

    /**
     * The whole page.
     *
     * @param seasons      every listed season, On now first ({@link AlmanacView#seasons})
     * @param timings      each listed season's timing, by event id (a missing one reads On now or Between seasons)
     * @param page         the season being read, or null when no season is listed
     * @param months       the year at a glance ({@link AlmanacView#yearAtAGlance})
     * @param accents      each season's authored accent, by event id (null or missing: the kit's gold)
     * @param currentMonth today's month, 1 to 12
     * @param banner       the cross-season achievement, or null while none is in circulation
     * @param bannerIcon   its picture's item id, or null
     */
    @Nonnull
    static AlmanacPagePlan of(@Nonnull List<Season> seasons, @Nonnull Map<String, Timing> timings,
            @Nullable SeasonPage page, @Nonnull Record record, @Nonnull List<MonthMarks> months,
            @Nonnull Map<String, String> accents, int currentMonth, @Nullable Banner banner,
            @Nullable String bannerIcon) {
        return of(seasons, List.of(), timings, page, null, record, months, accents, currentMonth, banner, bannerIcon);
    }

    /**
     * The whole page, with the standing pages listed after the seasons and the page read being a season's
     * ({@code page}) or a standing one ({@code standingPage}), never both (the season wins).
     *
     * @param standing     every listed standing page, in order ({@link AlmanacView#standing})
     * @param standingPage the standing page being read, or null
     */
    @Nonnull
    static AlmanacPagePlan of(@Nonnull List<Season> seasons, @Nonnull List<Standing> standing,
            @Nonnull Map<String, Timing> timings, @Nullable SeasonPage page, @Nullable StandingPage standingPage,
            @Nonnull Record record, @Nonnull List<MonthMarks> months, @Nonnull Map<String, String> accents,
            int currentMonth, @Nullable Banner banner, @Nullable String bannerIcon) {
        SeasonBody body = page != null ? body(page) : standingPage != null ? body(standingPage) : null;
        return new AlmanacPagePlan(list(seasons, standing, timings), body == null ? null : body.eventId(),
                banner(banner, bannerIcon), record(record), glance(months, accents, currentMonth), body,
                new EmptyState(Picture.item(EMPTY_PICTURE), AlmanacText.line("empty.none.title"),
                        AlmanacText.line("empty.none.line"), null), !seasons.isEmpty());
    }

    /** A season's tone, on its row's bar and its chip's dot: on now, returning within 14 days, or neither. */
    @Nonnull
    static Tone tone(@Nonnull Timing timing) {
        return timing.live() ? Tone.LIVE : timing.soon() ? Tone.AVAILABLE : Tone.BLOCKED;
    }

    // ---- the left column ----

    @Nonnull
    private static LedgerModel list(@Nonnull List<Season> seasons, @Nonnull List<Standing> standing,
            @Nonnull Map<String, Timing> timings) {
        List<LedgerRow> live = new ArrayList<>();
        List<LedgerRow> rest = new ArrayList<>();
        List<LedgerRow> always = new ArrayList<>();
        for (Standing page : standing) {
            always.add(new LedgerRow(page.pageId(), AlmanacText.authored(page.titleKey(), page.pageId()), null,
                    Picture.item(page.icon()), Tone.NEUTRAL, null, null, null, Mark.NONE, false));
        }
        for (Season season : seasons) {
            Timing timing = timings.get(season.eventId());
            if (timing == null) {
                timing = new Timing(season.live(), null, false, null, false, null, null, null, false);
            }
            LedgerRow row = new LedgerRow(season.eventId(), AlmanacText.authored(season.titleKey(), season.eventId()),
                    AlmanacLines.chip(timing), Picture.item(season.icon()), tone(timing), null, null, null,
                    Mark.NONE, false);
            (season.live() ? live : rest).add(row);
        }
        List<LedgerSection> sections = new ArrayList<>();
        if (!live.isEmpty()) {
            sections.add(new LedgerSection(LIVE_SECTION, AlmanacText.line("status.live"), live, true, LIST_CAP));
        }
        if (!rest.isEmpty()) {
            sections.add(new LedgerSection(ALL_SECTION, AlmanacText.line("seasons.all"), rest, true, LIST_CAP));
        }
        if (!always.isEmpty()) {
            sections.add(new LedgerSection(STANDING_SECTION, AlmanacText.line("seasons.standing"), always, true,
                    LIST_CAP));
        }
        return LedgerModel.of(sections);
    }

    @Nullable
    private static BannerCard banner(@Nullable Banner banner, @Nullable String icon) {
        if (banner == null) {
            return null;
        }
        Message name = ProgressionTexts.titleOrUntitled(banner.achievementId());
        int total = banner.childrenTotal();
        if (total > 0) {
            int earned = Math.min(banner.childrenEarned(), total);
            return new BannerCard(Picture.item(icon), name,
                    AlmanacText.line("achievements.count", (long) earned, (long) total), (float) earned / total);
        }
        return new BannerCard(Picture.item(icon), name, null, banner.earned() ? 1f : null);
    }

    @Nonnull
    private static RecordCard record(@Nonnull Record record) {
        return new RecordCard(Msg.num(record.seasonsTakenPart()), AlmanacLines.recordSeasons(record.seasonsTakenPart()),
                Msg.num(record.keepsakes()), AlmanacLines.recordKeepsakes(record.keepsakes()));
    }

    @Nonnull
    private static List<GlanceMonth> glance(@Nonnull List<MonthMarks> months, @Nonnull Map<String, String> accents,
            int currentMonth) {
        List<GlanceMonth> out = new ArrayList<>();
        for (int month = 1; month <= AlmanacLayout.MONTHS; month++) {
            List<String> ids = List.of();
            for (MonthMarks marks : months) {
                if (marks.month() == month) {
                    ids = marks.eventIds();
                    break;
                }
            }
            List<String> hexes = new ArrayList<>();
            for (String id : ids) {
                if (hexes.size() >= AlmanacLayout.MONTH_MARKS_MAX) {
                    break;
                }
                hexes.add(ZigTokens.clampAccent(accents.get(id)));
            }
            out.add(new GlanceMonth(month, AlmanacLines.shortMonth(month), month == currentMonth, List.copyOf(hexes),
                    ids.isEmpty() ? null : ids.get(0)));
        }
        return List.copyOf(out);
    }

    // ---- the season being read ----

    @Nonnull
    private static SeasonBody body(@Nonnull SeasonPage page) {
        Season season = page.season();
        Scope scope = page.scope();
        long yearsTakenPart = 0L;
        Integer liveYear = null;
        for (YearChip chip : page.years()) {
            if (chip.tookPart()) {
                yearsTakenPart++;
            }
            if (chip.live()) {
                liveYear = chip.year();
            }
        }
        Message flavor = season.flavorKey() == null ? null : AlmanacText.authored(season.flavorKey(), season.eventId());
        // The first-time hint promises tallies, so a page that counts nothing never shows it.
        boolean hint = yearsTakenPart == 0L && !page.tallies().isEmpty();
        KeepsakeShelf keepsakes = keepsakes(page.keepsakes(), liveYear);
        AchievementShelf achievements = achievements(page.achievements());
        List<LinkButton> links = links(page.links());
        List<YearChoice> years = years(page.years(), scope);
        Message scopeHeader = AlmanacLines.scopeHeader(scope);
        Message scopeMeta = AlmanacLines.scopeMeta(scope, page.tookPartInScope(), yearsTakenPart);
        List<StatTile> tiles = tiles(page.tallies());
        TalliesPlan tallies = new TalliesPlan(season.eventId(), years, scopeHeader, scopeMeta, tiles, hint);
        return new SeasonBody(season.eventId(), hero(page), flavor, years, scopeHeader, scopeMeta, tiles, hint,
                keepsakes, achievements, links, sections(page.sections(), tallies,
                        keepsakes == null ? null : new KeepsakesPlan(keepsakes), achievements,
                        links.isEmpty() ? null : new LinksPlan(links)));
    }

    /**
     * A standing page: its hero, its flavor, its links and its parts. It reads no year, so it has no year chips, scope,
     * tiles, keepsakes or achievements.
     */
    @Nonnull
    private static SeasonBody body(@Nonnull StandingPage page) {
        Standing standing = page.standing();
        Message flavor = standing.flavorKey() == null ? null
                : AlmanacText.authored(standing.flavorKey(), standing.pageId());
        List<LinkButton> links = links(page.links());
        return new SeasonBody(standing.pageId(), hero(page), flavor, List.of(), null, null, List.of(), false, null,
                null, links, sections(page.sections(), null, null, null, links.isEmpty() ? null : new LinksPlan(links)));
    }

    // ---- the body's parts ----

    /**
     * The page's parts in the order it writes them. The tallies always draw on a season's page; the keepsakes, the
     * achievements and the links only with something to show (as without {@code Sections}: a null part here); a
     * built-in part already placed is skipped (the view drops repeats too); banners, grids, rolls, records, notes and
     * rows of buttons draw where written.
     */
    @Nonnull
    private static List<SectionPlan> sections(@Nonnull List<Section> sections, @Nullable TalliesPlan tallies,
            @Nullable KeepsakesPlan keepsakes, @Nullable AchievementShelf achievements, @Nullable LinksPlan links) {
        Set<Class<?>> placed = new HashSet<>();
        List<SectionPlan> out = new ArrayList<>();
        for (Section section : sections) {
            SectionPlan part = switch (section) {
                case TalliesSection t -> tallies;
                case KeepsakesSection k -> keepsakes;
                case AchievementsSection a -> achievements == null ? null
                        : new AchievementsPlan(achievements, callToAction(a));
                case LinksSection l -> links;
                case BannerSection b -> banner(b);
                case CollectionSection c -> collection(c);
                case RollSection r -> roll(r);
                case RecordSection r -> record(r);
                case NoteSection n -> note(n);
                case ActionsSection a -> actions(a);
            };
            if (part == null) {
                continue;
            }
            boolean once = part instanceof TalliesPlan || part instanceof KeepsakesPlan
                    || part instanceof AchievementsPlan || part instanceof LinksPlan;
            if (!once || placed.add(part.getClass())) {
                out.add(part);
            }
        }
        return List.copyOf(out);
    }

    /**
     * A roll: its heading (the library's "Holders" unless the page writes its own), the count of names (the page's
     * own words when it writes them), its line, a list section per title (headed by the title's name, each name a row,
     * the player looking marked), and its empty state.
     */
    @Nonnull
    private static RollPlan roll(@Nonnull RollSection roll) {
        Message title = roll.titleKey() == null ? AlmanacText.line("roll.title")
                : AlmanacText.authored(roll.titleKey(), roll.titleKey());
        long count = roll.count();
        Message meta = roll.countKey() == null ? AlmanacText.line("roll.count", count)
                : ContentKeys.tr(roll.countKey(), count);
        Message line = roll.flavorKey() == null ? null : AlmanacText.authored(roll.flavorKey(), roll.flavorKey());
        List<LedgerSection> groups = new ArrayList<>();
        for (RollGroup group : roll.groups()) {
            List<LedgerRow> rows = new ArrayList<>();
            for (RollName name : group.names()) {
                boolean self = name.player().equals(roll.viewer());
                rows.add(new LedgerRow(name.player().toString(), name.name(), null, Picture.NONE,
                        self ? Tone.COLLECT : Tone.NEUTRAL, null, null, null, Mark.NONE, false));
            }
            groups.add(new LedgerSection("title/" + group.titleId(), AlmanacTitles.nameOf(group.titleId()), rows, true,
                    LIST_CAP));
        }
        Message emptyTitle = roll.emptyTitleKey() == null ? AlmanacText.line("roll.empty.title")
                : AlmanacText.authored(roll.emptyTitleKey(), roll.emptyTitleKey());
        Message emptyLine = roll.emptyFlavorKey() == null ? AlmanacText.line("roll.empty.line")
                : AlmanacText.authored(roll.emptyFlavorKey(), roll.emptyFlavorKey());
        return new RollPlan(title, meta, line, LedgerModel.of(groups),
                roll.viewer() == null ? null : roll.viewer().toString(),
                new EmptyState(Picture.item(EMPTY_PICTURE), emptyTitle, emptyLine, null));
    }

    /** A record: the source's heading and line where it answers them, else the page file's; its blocks and hint. */
    @Nonnull
    private static RecordPlan record(@Nonnull RecordSection section) {
        AlmanacRecords.Record record = section.record();
        Message title = record.title() != null ? record.title()
                : section.titleKey() == null ? null : AlmanacText.authored(section.titleKey(), section.titleKey());
        Message line = record.line() != null ? record.line()
                : section.flavorKey() == null ? null : AlmanacText.authored(section.flavorKey(), section.flavorKey());
        return new RecordPlan(title, record.meta(), line, record.blocks(), record.hint());
    }

    /** A note: its heading, its paragraph and a bullet line per bullet. */
    @Nonnull
    private static NotePlan note(@Nonnull NoteSection note) {
        List<DetailLine> bullets = new ArrayList<>();
        for (AlmanacNoteAsset.Bullet bullet : note.bullets()) {
            bullets.add(DetailLine.bullet(AlmanacText.authored(bullet.titleKey(), bullet.titleKey()),
                    bullet.flavorKey() == null ? null : AlmanacText.authored(bullet.flavorKey(), bullet.flavorKey()))
                    .wrapped());
        }
        return new NotePlan(note.titleKey() == null ? null : AlmanacText.authored(note.titleKey(), note.titleKey()),
                note.flavorKey() == null ? null : AlmanacText.authored(note.flavorKey(), note.flavorKey()),
                List.copyOf(bullets));
    }

    /** A row of buttons, each its words and where it opens. */
    @Nonnull
    private static ActionsPlan actions(@Nonnull ActionsSection actions) {
        List<LinkButton> buttons = new ArrayList<>();
        for (AlmanacRecords.Action action : actions.buttons()) {
            buttons.add(new LinkButton(action.label(), action.destination()));
        }
        return new ActionsPlan(List.copyOf(buttons));
    }

    /** The button into the book: none without a destination; the library's words unless the page writes its own. */
    @Nullable
    private static LinkButton callToAction(@Nonnull AchievementsSection section) {
        if (section.destination() == null) {
            return null;
        }
        Message label = section.textKey() == null ? AlmanacText.line("achievements.cta")
                : AlmanacText.authored(section.textKey(), section.textKey());
        return new LinkButton(label, section.destination());
    }

    /**
     * An inline banner on its own plate: its art; else its composition (the gradient's bottom, else the background,
     * as the fill; the gradient's top as the sky; the glow fitted onto the banner's plate; the pictures where the
     * view placed them; the background texture on the art layer); its title, line and button.
     */
    @Nonnull
    private static BannerPlan banner(@Nonnull BannerSection banner) {
        int height = banner.height();
        Message title = banner.titleKey() == null ? null : AlmanacText.authored(banner.titleKey(), banner.titleKey());
        Message line = banner.flavorKey() == null ? null : AlmanacText.authored(banner.flavorKey(), banner.flavorKey());
        LinkButton button = linkButton(banner.button());
        HeroComposition composition = banner.composition();
        if (banner.art() != null || composition == null) {
            return new BannerPlan(banner.art(), null, null, null, List.of(), height, title, line, button);
        }
        String fill = composition.gradient() != null ? composition.gradient().bottomHex()
                : composition.backgroundHex();
        String sky = composition.gradient() == null ? null : composition.gradient().topHex();
        return new BannerPlan(composition.backgroundTexture(), hex(fill), hex(sky),
                light(composition.glow(), AlmanacLayout.PLATE_WIDTH, height), pictures(composition), height, title,
                line, button);
    }

    /**
     * The items grid: its heading (the library's "Event items" unless the page writes its own), "1 of 3 found" over
     * every item (a hidden one is counted: it can be found, and so is a locked one), its bar, its line, a slot per
     * item, and its button. A slot shows its item once owned; a hidden item not yet owned is the mystery, its words
     * "Not found yet"; any other shows the item's name, with where it comes from when the page writes that. A slot
     * whose own Requires shuts for the player, not yet owned, wears the lock, its words followed by what it needs.
     */
    @Nonnull
    private static CollectionPlan collection(@Nonnull CollectionSection collection) {
        List<CollectionItem> items = collection.items();
        int total = items.size();
        int owned = Math.min(collection.owned(), total);
        Message title = collection.titleKey() == null ? AlmanacText.line("collection.title")
                : AlmanacText.authored(collection.titleKey(), collection.titleKey());
        Message line = collection.flavorKey() == null ? null
                : AlmanacText.authored(collection.flavorKey(), collection.flavorKey());
        List<ItemSlotTile> slots = new ArrayList<>();
        for (CollectionItem item : items) {
            boolean mystery = item.hidden() && !item.owned();
            Message tooltip;
            if (mystery) {
                tooltip = AlmanacText.line("collection.hidden");
            } else if (item.sourceKey() == null) {
                tooltip = NativeNames.itemNameMsg(item.itemId());
            } else {
                tooltip = AlmanacText.line("collection.source", NativeNames.itemNameMsg(item.itemId()),
                        AlmanacText.authored(item.sourceKey(), item.sourceKey()));
            }
            boolean locked = item.lock() != null && !item.owned();
            if (locked) {
                tooltip = AlmanacText.line("collection.locked", tooltip, item.lock());
            }
            slots.add(new ItemSlotTile(item.itemId(), Picture.item(item.itemId()), item.owned(), mystery,
                    AlmanacText.line("collection.mystery"), tooltip, locked));
        }
        return new CollectionPlan(title, AlmanacText.line("collection.meta", (long) owned, (long) total),
                total == 0 ? 0f : (float) owned / total, line, List.copyOf(slots), linkButton(collection.button()));
    }

    /** An authored button as the plan's link, or null. */
    @Nullable
    private static LinkButton linkButton(@Nullable SeasonLink link) {
        return link == null ? null : new LinkButton(AlmanacText.authored(link.textKey(), link.textKey()),
                link.destination());
    }

    @Nonnull
    private static List<YearChoice> years(@Nonnull List<YearChip> chips, @Nonnull Scope scope) {
        if (chips.isEmpty()) {
            return List.of();
        }
        List<YearChoice> out = new ArrayList<>();
        for (YearChip chip : chips) {
            String year = String.valueOf(chip.year());
            // A year is a label, never a quantity: passed as text so no locale groups it. Two or more runs attended in
            // one year (an event that comes round several times a year) are counted on the chip.
            Message label = chip.runsAttended() >= 2
                    ? AlmanacText.line("year.runs", year, (long) chip.runsAttended())
                    : AlmanacText.line("year", year);
            out.add(new YearChoice(label, year,
                    !scope.every() && scope.year() == chip.year(), chip.tookPart(), chip.live()));
        }
        out.add(new YearChoice(AlmanacText.line("scope.every"), AlmanacEventData.EVERY, scope.every(), false, false));
        return List.copyOf(out);
    }

    @Nonnull
    private static List<StatTile> tiles(@Nonnull List<Tally> tallies) {
        List<StatTile> out = new ArrayList<>();
        for (Tally tally : tallies) {
            out.add(new StatTile(tally.statId(), Picture.item(tally.icon()), Msg.num(tally.figure()),
                    AlmanacText.authored(tally.textKey(), tally.statId()), AlmanacLines.tileCaption(tally),
                    AlmanacLines.tileServer(tally), tally.figure() == 0L));
        }
        return List.copyOf(out);
    }

    @Nullable
    private static KeepsakeShelf keepsakes(@Nullable List<YearKeepsake> keepsakes, @Nullable Integer liveYear) {
        if (keepsakes == null || keepsakes.isEmpty()) {
            return null;
        }
        List<KeepsakeTile> tiles = new ArrayList<>();
        long earned = 0L;
        for (YearKeepsake keepsake : keepsakes) {
            String id = keepsake.achievementId();
            Message stateLine = switch (keepsake.state()) {
                case EARNED -> id == null ? AlmanacText.line("keepsakes.title") : ProgressionTexts.titleOrUntitled(id);
                case TO_EARN -> AlmanacText.line("keepsake.to_earn");
                case MISSED -> AlmanacText.line("keepsake.missed");
            };
            if (keepsake.state() == KeepsakeState.EARNED) {
                earned++;
            }
            String year = String.valueOf(keepsake.year());
            tiles.add(new KeepsakeTile("k" + year, AlmanacText.line("year", year), stateLine,
                    Picture.item(keepsake.icon()), keepsake.state(),
                    liveYear != null && keepsake.year() == liveYear, id == null ? null : ProgressionTexts.flavor(id)));
        }
        return new KeepsakeShelf(AlmanacLines.keepsakesMeta(earned, tiles.size()), List.copyOf(tiles));
    }

    @Nullable
    private static AchievementShelf achievements(@Nullable SeasonAchievements achievements) {
        if (achievements == null) {
            return null;
        }
        List<Pill> feats = new ArrayList<>();
        for (Feat feat : achievements.feats()) {
            feats.add(Pill.of(ProgressionTexts.titleOrUntitled(feat.achievementId()), Tone.DONE));
        }
        int total = achievements.total();
        if (total <= 0) {
            return new AchievementShelf(null, null, List.copyOf(feats));
        }
        int earned = Math.min(achievements.earned(), total);
        return new AchievementShelf(AlmanacText.line("achievements.count", (long) earned, (long) total),
                (float) earned / total, List.copyOf(feats));
    }

    @Nonnull
    private static List<LinkButton> links(@Nonnull List<SeasonLink> links) {
        List<LinkButton> out = new ArrayList<>();
        for (SeasonLink link : links) {
            if (out.size() >= AlmanacLayout.LINK_SLOTS) {
                break;
            }
            out.add(new LinkButton(AlmanacText.authored(link.textKey(), link.textKey()), link.destination()));
        }
        return List.copyOf(out);
    }

    // ---- the hero ----

    /** The season's hero: its art; else its composition; else its own picture on the plate. */
    @Nonnull
    static HeroPlan hero(@Nonnull SeasonPage page) {
        Season season = page.season();
        Timing timing = page.timing();
        return hero(page.hero(), Pill.of(AlmanacLines.chip(timing), tone(timing)),
                AlmanacText.authored(season.titleKey(), season.eventId()), AlmanacLines.window(timing),
                AlmanacLines.next(timing), page.accentHex());
    }

    /**
     * A standing page's hero, drawn as a season's is but for its words: its chip says it is always open, and it has no
     * dates line.
     */
    @Nonnull
    static HeroPlan hero(@Nonnull StandingPage page) {
        Standing standing = page.standing();
        return hero(page.hero(), Pill.of(AlmanacText.line("chip.standing"), Tone.NEUTRAL),
                AlmanacText.authored(standing.titleKey(), standing.pageId()), null, null, page.accentHex());
    }

    /** A hero from its top, its chip, its name, its two dates lines (null hides each) and its authored accent. */
    @Nonnull
    private static HeroPlan hero(@Nonnull Hero hero, @Nonnull Pill chip, @Nonnull Message title,
            @Nullable Message dates, @Nullable Message next, @Nullable String accentHex) {
        String accent = ZigTokens.clampAccent(accentHex);
        if (hero.art() != null) {
            return new HeroPlan(HeroKind.ART, hero.art(), null, null, null, List.of(), null, chip, title, dates, next,
                    accent);
        }
        HeroComposition composition = hero.composition();
        if (composition != null) {
            String fill = composition.gradient() != null ? composition.gradient().bottomHex()
                    : composition.backgroundHex();
            String sky = composition.gradient() == null ? null : composition.gradient().topHex();
            return new HeroPlan(HeroKind.COMPOSED, composition.backgroundTexture(), hex(fill), hex(sky),
                    light(composition.glow(), AlmanacLayout.HERO_WIDTH, AlmanacLayout.HERO_HEIGHT),
                    pictures(composition), null, chip, title, dates, next, accent);
        }
        return new HeroPlan(HeroKind.PICTURE, null, null, null, null, List.of(), hero.iconPath(), chip, title, dates,
                next, accent);
    }

    /** A composition's pictures (items and NPC portraits), each placed and sized where the view put it on its plate. */
    @Nonnull
    private static List<HeroPicture> pictures(@Nonnull HeroComposition composition) {
        List<HeroPicture> pictures = new ArrayList<>();
        for (HeroItem item : composition.items()) {
            pictures.add(new HeroPicture(item.itemId(), item.iconPath(),
                    new HeroBox(item.x(), item.y(), item.size(), item.size()), item.portrait()));
        }
        return List.copyOf(pictures);
    }

    /** A composition's glow fitted onto a {@code plateWidth} x {@code plateHeight} plate, or null for none. */
    @Nullable
    private static HeroLight light(@Nullable HeroGlow glow, int plateWidth, int plateHeight) {
        if (glow == null || hex(glow.colorHex()) == null) {
            return null;
        }
        HeroBox box = fitGlow(glow, plateWidth, plateHeight);
        return box == null ? null : new HeroLight(glow.colorHex(), box);
    }

    /**
     * A glow fitted onto the hero plate by the kit's rule ({@link PlatePainter#fitGlow}): the largest box about its
     * authored centre that the plate holds, or null to draw nothing. Hallow's Eve's (514, -78, 400) becomes 400 x
     * 236 at (514, 4).
     */
    @Nullable
    static HeroBox fitGlow(@Nonnull HeroGlow glow) {
        return fitGlow(glow, AlmanacLayout.HERO_WIDTH, AlmanacLayout.HERO_HEIGHT);
    }

    /** {@link #fitGlow(HeroGlow)}'s rule on any plate: an inline banner's is {@link AlmanacLayout#PLATE_WIDTH} wide. */
    @Nullable
    static HeroBox fitGlow(@Nonnull HeroGlow glow, int plateWidth, int plateHeight) {
        return PlatePainter.fitGlow(glow.x(), glow.y(), glow.size(), plateWidth, plateHeight, HeroBox::new);
    }

    /** A {@code #rrggbb} data colour as the page pushes it, or null for anything else. */
    @Nullable
    private static String hex(@Nullable String colour) {
        return UiRetint.isSixDigitHex(colour) ? colour : null;
    }
}
