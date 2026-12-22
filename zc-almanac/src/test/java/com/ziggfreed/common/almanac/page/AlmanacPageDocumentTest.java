package com.ziggfreed.common.almanac.page;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.MonthDay;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBinding;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.ziggfreed.common.almanac.AlmanacText;
import com.ziggfreed.common.almanac.page.AlmanacDestinations.Almanac;
import com.ziggfreed.common.almanac.view.AlmanacView;
import com.ziggfreed.common.almanac.view.AlmanacView.AchievementsSection;
import com.ziggfreed.common.almanac.view.AlmanacView.Banner;
import com.ziggfreed.common.almanac.view.AlmanacView.BannerSection;
import com.ziggfreed.common.almanac.view.AlmanacView.CollectionItem;
import com.ziggfreed.common.almanac.view.AlmanacView.CollectionSection;
import com.ziggfreed.common.almanac.view.AlmanacView.Feat;
import com.ziggfreed.common.almanac.view.AlmanacView.Hero;
import com.ziggfreed.common.almanac.view.AlmanacView.HeroComposition;
import com.ziggfreed.common.almanac.view.AlmanacView.HeroGlow;
import com.ziggfreed.common.almanac.view.AlmanacView.HeroGradient;
import com.ziggfreed.common.almanac.view.AlmanacView.HeroItem;
import com.ziggfreed.common.almanac.view.AlmanacView.KeepsakesSection;
import com.ziggfreed.common.almanac.view.AlmanacView.LinksSection;
import com.ziggfreed.common.almanac.view.AlmanacView.MonthMarks;
import com.ziggfreed.common.almanac.view.AlmanacView.Record;
import com.ziggfreed.common.almanac.view.AlmanacView.Recurring;
import com.ziggfreed.common.almanac.view.AlmanacView.Scope;
import com.ziggfreed.common.almanac.view.AlmanacView.Season;
import com.ziggfreed.common.almanac.view.AlmanacView.SeasonAchievements;
import com.ziggfreed.common.almanac.view.AlmanacView.SeasonLink;
import com.ziggfreed.common.almanac.view.AlmanacView.SeasonPage;
import com.ziggfreed.common.almanac.view.AlmanacView.Section;
import com.ziggfreed.common.almanac.view.AlmanacView.TalliesSection;
import com.ziggfreed.common.almanac.view.AlmanacView.Tally;
import com.ziggfreed.common.almanac.view.AlmanacView.Timing;
import com.ziggfreed.common.almanac.view.AlmanacView.YearChip;
import com.ziggfreed.common.almanac.view.AlmanacView.YearKeepsake;
import com.ziggfreed.common.icon.Portraits;
import com.ziggfreed.common.occurrence.Recurrence;
import com.ziggfreed.common.ui.icon.IconRenderer;
import com.ziggfreed.common.ui.kit.KeepsakeState;
import com.ziggfreed.common.ui.kit.RowSize;
import com.ziggfreed.common.ui.kit.TilePainter;
import com.ziggfreed.common.ui.kit.ZigTokens;
import com.ziggfreed.common.ui.menu.MenuFrame;

/**
 * The page document against the Java that paints it. The page cannot run in a unit JVM (its build reaches the
 * player's store), but what it paints can: {@link AlmanacPage#paint} is driven here with full plans (under the
 * engine's log manager, in {@code engineItemTest}) and every selector it sends is held to the documents it lands
 * in, id by id through the templates it enters, since a command against an id a document lacks disconnects the
 * player. The season's body is one host, {@code #Sections}, where the page appends one template per part: a selector
 * {@code #Sections[i] #Id} resolves inside the template appended at {@code i}. Beside the ids: every picture slot is
 * an {@code AssetImage} (the season list's row included), every text size is a {@code Common/ZigType.ui} step at the
 * floor or above, every colour is a token, and {@link AlmanacLayout} is the documents' geometry.
 */
class AlmanacPageDocumentTest {

    private static final String KIT = "Common/ZigKit.ui";
    private static final String FRAMES = "Common/ZigFrames.ui";

    /** A selector into one of the body's parts: the host, then the part's index. */
    private static final Pattern PART = Pattern.compile(Pattern.quote(AlmanacPage.SECTIONS) + "\\[(\\d+)]");

    private static final Pattern FONT_SIZE = Pattern.compile("(?:MinShrinkTextToFitFontSize|FontSize)\\s*:\\s*([^,;)]+)");
    private static final Set<String> STEPS = Set.of("Caption", "Section", "Body", "Emphasis", "Heading", "Subtitle",
            "Title", "Display", "DisplayLarge", "Hero");

    /** A colour written as a literal ({@code #rgb}, {@code #rrggbb}, {@code #rrggbbaa}), not as a token. */
    private static final Pattern COLOUR_LITERAL = Pattern.compile("#(?:[0-9a-fA-F]{8}|[0-9a-fA-F]{6}|[0-9a-fA-F]{3})\\b");

    // ---- every id the page addresses exists ----

    /**
     * Every selector the page sends resolves id by id where it lands: its first id is declared in the page document
     * or in the frame it sits in, and each id after it is declared inside the element the path has reached so far,
     * that element's template included ({@code #Hero #HeroItems} inside {@code @ZigHeroPlate}). A selector into one
     * of the body's parts, {@code #Sections[i] ...}, resolves its ids (up to the next index) inside the template
     * the paint appended to {@code #Sections} at {@code i}, that template's own templates and the kit's entered. An
     * id that exists only somewhere else in the kit does not count.
     *
     * <p>Tagged {@code engine-items}: a {@link UICommandBuilder}'s static init reaches the engine's item codec.
     */
    @Test
    @Tag("engine-items")
    void everyIdThePageAddressesIsDeclaredWhereItLands() throws IOException {
        UiTree tree = new UiTree();
        List<String> missing = new ArrayList<>();
        int checked = 0;
        int intoParts = 0;
        for (AlmanacPagePlan plan : List.of(fullPlan(composedHero()), fullPlan(artHero()), fullPlan(pictureHero()),
                fullPlan(pictureHero(), monthly()), composedPlan(), emptyPlan())) {
            UICommandBuilder cmd = new UICommandBuilder();
            UIEventBuilder events = new UIEventBuilder();
            AlmanacPage.paint(cmd, events, plan, null);
            List<String> parts = appendedTo(cmd, AlmanacPage.SECTIONS);
            List<String> selectors = new ArrayList<>();
            for (CustomUICommand command : cmd.getCommands()) {
                if (command.selector != null) {
                    selectors.add(command.selector);
                }
            }
            for (CustomUIEventBinding binding : events.getEvents()) {
                if (binding.selector != null) {
                    selectors.add(binding.selector);
                }
            }
            for (String selector : selectors) {
                String wrong = unresolved(tree, selector, parts);
                if (wrong != null) {
                    missing.add(selector + " (" + wrong + ")");
                }
                if (PART.matcher(selector).lookingAt()) {
                    intoParts++;
                }
                checked++;
            }
        }
        assertTrue(checked > 0, "the plans paint something to check");
        assertTrue(intoParts > 0, "the plans paint into the body's parts");
        assertTrue(missing.isEmpty(), "the page sends commands to ids not declared where they land: " + missing);
    }

    /** The resolver itself: a kit id in the wrong template, or a template id as a first id, does not resolve. */
    @Test
    void anIdDeclaredOnlyElsewhereInTheKitDoesNotResolve() throws IOException {
        UiTree tree = new UiTree();
        String page = AlmanacPage.PAGE_TEMPLATE;
        assertEquals(null, tree.unresolved(page, FRAMES, path("#Hero #HeroItems")), "the hero plate's own child");
        assertEquals(null, tree.unresolved(page, FRAMES, path("#Hero #HeroChip #Label.TextSpans")),
                "a pill inside the plate, through two templates");
        assertEquals(null, tree.unresolved(page, FRAMES, path("#Month3 #Marks")), "a page template's child");
        assertEquals(null, tree.unresolved(page, FRAMES, path("#Content #LeftColumn")),
                "the page's own columns, added to the frame's #Content");
        assertEquals(null, tree.unresolved(page, FRAMES, path("#MenuList")), "the frame's own ids");
        assertEquals(null, tree.unresolved(page, FRAMES, path("#SeasonList[0] #Anything")),
                "what follows an index is an appended template's");

        assertEquals("#DActions is not declared inside #Hero", tree.unresolved(page, FRAMES,
                path("#Hero #DActions")), "a detail page's id is not the hero plate's");
        assertEquals("#HeroItems is not declared inside #BannerPic", tree.unresolved(page, FRAMES,
                path("#BannerPic #HeroItems")));
        assertEquals("#HeroTitle is not declared in the page or its frame", tree.unresolved(page, FRAMES,
                path("#HeroTitle.TextSpans")), "a template's child is reached through its instance");
        assertEquals("#Marks is not declared in the page or its frame", tree.unresolved(page, FRAMES,
                path("#Marks")), "twelve months declare one: a first id is the page's own");

        assertEquals(null, tree.unresolvedIn(AlmanacPage.BANNER_TEMPLATE, path("#PlateTitle")),
                "a part's id, inside the template appended for it");
        assertEquals(null, tree.unresolvedIn(AlmanacPage.COLLECTION_TEMPLATE, path("#ColHeader #HeadLabel")),
                "a kit template entered inside a part");
        assertEquals("#PlateTitle is not declared in " + AlmanacPage.TALLIES_TEMPLATE,
                tree.unresolvedIn(AlmanacPage.TALLIES_TEMPLATE, path("#PlateTitle")),
                "a banner's id is not the tallies'");
        assertEquals("#Sections[2] was never appended", unresolved(tree, "#Sections[2] #PlateTitle.Visible",
                List.of(AlmanacPage.BANNER_TEMPLATE)), "an index the paint never appended");
    }

    // ---- the in-place answer ----

    /**
     * A page picked in the list is answered by {@link AlmanacPage#repaint} over the live document, in a partial update,
     * so the list keeps its scroll. Every selector it sends resolves where it lands, as a build's does; it appends only
     * into a host it cleared earlier in the same update, or inside an element appended under one, so nothing a former
     * paint appended stays and every index counts from 0; and it binds only elements appended under a host it cleared,
     * so no live element (a month of the year at a glance, the close button, the rail) is bound a second time.
     *
     * <p>Tagged {@code engine-items}: a {@link UICommandBuilder}'s static init reaches the engine's item codec.
     */
    @Test
    @Tag("engine-items")
    void theInPlaceRepaintAppendsOnlyIntoWhatItClearsAndBindsOnlyWhatItAppends() throws IOException {
        UiTree tree = new UiTree();
        List<String> problems = new ArrayList<>();
        int appends = 0;
        int bindings = 0;
        for (AlmanacPagePlan plan : List.of(fullPlan(composedHero()), fullPlan(artHero()), fullPlan(pictureHero()),
                fullPlan(pictureHero(), monthly()), composedPlan())) {
            UICommandBuilder cmd = new UICommandBuilder();
            UIEventBuilder events = new UIEventBuilder();
            AlmanacPage.repaint(cmd, events, plan, null);
            List<String> parts = appendedTo(cmd, AlmanacPage.SECTIONS);
            Set<String> cleared = new HashSet<>();
            for (CustomUICommand command : cmd.getCommands()) {
                if (command.selector == null) {
                    problems.add("a " + command.type + " on the document's root");
                    continue;
                }
                String wrong = unresolved(tree, command.selector, parts);
                if (wrong != null) {
                    problems.add(command.selector + " (" + wrong + ")");
                }
                if (command.type == CustomUICommandType.Clear) {
                    cleared.add(command.selector);
                } else if (command.type == CustomUICommandType.Append
                        || command.type == CustomUICommandType.AppendInline) {
                    appends++;
                    if (!cleared.contains(hostRoot(command.selector))) {
                        problems.add("appends into the live " + command.selector + " without clearing it first");
                    }
                }
            }
            for (CustomUIEventBinding binding : events.getEvents()) {
                bindings++;
                if (binding.selector == null || binding.selector.indexOf('[') < 0
                        || !cleared.contains(hostRoot(binding.selector))) {
                    problems.add("binds " + binding.selector + ", an element this update did not append");
                    continue;
                }
                String wrong = unresolved(tree, binding.selector, parts);
                if (wrong != null) {
                    problems.add(binding.selector + " (" + wrong + ")");
                }
            }
        }
        assertTrue(appends > 0 && bindings > 0, "the plans repaint the list and the body");
        assertTrue(problems.isEmpty(), "the in-place repaint: " + problems);
    }

    /**
     * A pick the live document cannot show by a repaint reopens the page instead: nothing whole to paint over (the
     * empty state) or nothing to read after it, or a hero whose flat fill would go away (the fill replaces the plate's
     * authored texture, which no Java form sets back). A fill that comes, or stays, repaints.
     *
     * <p>Tagged {@code engine-items}: reading {@link AlmanacPage} initialises the page class, which reaches the engine's
     * log manager.
     */
    @Test
    @Tag("engine-items")
    void aPickTheLiveDocumentCannotShowReopensInstead() {
        assertTrue(AlmanacPage.repaintable(fullPlan(composedHero()), composedPlan()), "a composed hero to another");
        assertTrue(AlmanacPage.repaintable(fullPlan(pictureHero()), fullPlan(composedHero())), "a fill that comes");
        assertTrue(AlmanacPage.repaintable(fullPlan(artHero()), fullPlan(pictureHero())), "no fill either side");
        assertFalse(AlmanacPage.repaintable(fullPlan(composedHero()), fullPlan(pictureHero())),
                "a fill that would go away stays on the plate, so the page reopens");
        assertFalse(AlmanacPage.repaintable(emptyPlan(), fullPlan(pictureHero())), "nothing whole to paint over");
        assertFalse(AlmanacPage.repaintable(fullPlan(pictureHero()), emptyPlan()), "nothing left to read");
    }

    /** The host part of an appended-into or bound selector: everything before its first index, or all of it. */
    @Nonnull
    private static String hostRoot(@Nonnull String selector) {
        int index = selector.indexOf('[');
        return index < 0 ? selector : selector.substring(0, index);
    }

    // ---- the body's parts ----

    /**
     * The body is one host the page appends a template into per part, in the plan's order; the page document keeps
     * only the flavor before it, and each part's template is rooted at its own named group.
     *
     * <p>Tagged {@code engine-items}: a {@link UICommandBuilder}'s static init reaches the engine's item codec.
     */
    @Test
    @Tag("engine-items")
    void eachPartIsATemplateTheBodyAppendsInPlanOrder() throws IOException {
        String ui = document(AlmanacPage.PAGE_TEMPLATE);
        String body = block(ui, "#SeasonBody");
        int flavor = body.indexOf("#Flavor");
        int sections = body.indexOf(AlmanacPage.SECTIONS);
        assertTrue(flavor > 0 && sections > flavor, "#SeasonBody holds #Sections after #Flavor");
        assertEquals("Top", property(block(ui, AlmanacPage.SECTIONS), "LayoutMode"));
        for (String gone : List.of("#YearChips", "#StatGrid", "#KeepsakeShelf", "#AchHeader", "#FeatList", "#Links")) {
            assertFalse(Pattern.compile(Pattern.quote(gone) + "\\b").matcher(ui).find(),
                    "the page document no longer declares " + gone + ": it is a part's template's");
        }
        assertFalse(ui.contains("@AlmanacLink"), "the link button moved with the links");

        UiTree tree = new UiTree();
        assertEquals(6, AlmanacPage.SECTION_TEMPLATES.size(), "one template per part");
        assertEquals(PART_TEMPLATES, AlmanacPage.SECTION_TEMPLATES, "the documents the untagged checks read");
        for (String template : AlmanacPage.SECTION_TEMPLATES) {
            String name = template.substring(template.lastIndexOf('/') + 1, template.length() - ".ui".length());
            assertTrue(template.startsWith("Pages/ZigAlmanac"), template);
            assertEquals(List.of("Group #" + name), tree.roots(template),
                    template + " is rooted at one group named after its file");
        }

        UICommandBuilder cmd = new UICommandBuilder();
        AlmanacPage.paint(cmd, new UIEventBuilder(), composedPlan(), null);
        assertEquals(List.of(AlmanacPage.BANNER_TEMPLATE, AlmanacPage.BANNER_TEMPLATE, AlmanacPage.COLLECTION_TEMPLATE,
                AlmanacPage.ACHIEVEMENTS_TEMPLATE, AlmanacPage.TALLIES_TEMPLATE, AlmanacPage.KEEPSAKES_TEMPLATE,
                AlmanacPage.LINKS_TEMPLATE), appendedTo(cmd, AlmanacPage.SECTIONS),
                "the parts in the order the season's page writes them");
    }

    /**
     * A part's button binds the section action with its own index, so a click is answered from the plan the last
     * build painted; a banner with no button binds nothing.
     *
     * <p>Tagged {@code engine-items}: a {@link UICommandBuilder}'s static init reaches the engine's item codec.
     */
    @Test
    @Tag("engine-items")
    void everySectionButtonCarriesItsIndex() {
        UIEventBuilder events = new UIEventBuilder();
        AlmanacPage.paint(new UICommandBuilder(), events, composedPlan(), null);
        Map<String, String> bound = new HashMap<>();
        for (CustomUIEventBinding binding : events.getEvents()) {
            if (binding.selector != null) {
                bound.put(binding.selector, binding.data);
            }
        }
        Map<String, String> buttons = Map.of("#Sections[1] #PlateButton", "1", "#Sections[2] #ColButton", "2",
                "#Sections[3] #AchCta", "3");
        for (Map.Entry<String, String> button : buttons.entrySet()) {
            String data = bound.get(button.getKey());
            assertNotNull(data, button.getKey() + " is bound: " + bound.keySet());
            JsonObject json = JsonParser.parseString(data).getAsJsonObject();
            assertEquals("section", json.get("Action").getAsString(), button.getKey());
            assertEquals(button.getValue(), json.get("Section").getAsString(), button.getKey() + " carries its index");
        }
        assertTrue(bound.keySet().stream().noneMatch(s -> s.startsWith("#Sections[0]")),
                "the art banner has no button, so nothing is bound on it: " + bound.keySet());
    }

    @Test
    void theHerosPicturesHangUnderItsFadeAndEachIsAnAssetImage() throws IOException {
        String plate = template(document(KIT), "@ZigHeroPlate");
        int glow = plate.indexOf("#HeroGlow");
        int items = plate.indexOf("#HeroItems");
        int fade = plate.indexOf("#HeroFade");
        assertTrue(glow > 0 && items > glow && fade > items,
                "@ZigHeroPlate holds #HeroItems between its glow and its fade, so the fade draws over the pictures");
        assertTrue(document(AlmanacPage.PAGE_TEMPLATE).contains("$ZW.@ZigHeroPlate #Hero"));
        assertTrue(AlmanacPage.HERO_PICTURE.contains("AssetImage " + IconRenderer.TEXTURE_ICON_ID),
                "a composed hero's picture is the one plain picture slot: no tooltip, no rarity square");
        assertFalse(AlmanacPage.HERO_PICTURE.contains("ItemGrid") || AlmanacPage.HERO_PICTURE.contains("ItemIcon"));
    }

    /**
     * A composed picture that is an NPC's portrait is the same plain slot, falling back to the shared missing-picture
     * icon; an item's picture keeps its own slot, and both are placed and painted alike.
     *
     * <p>Tagged {@code engine-items}: a {@link UICommandBuilder}'s static init reaches the engine's item codec.
     */
    @Test
    @Tag("engine-items")
    void anNpcsPortraitIsThePlainSlotThatFallsBackToTheMissingPicture() {
        assertTrue(AlmanacPage.HERO_PORTRAIT.contains("AssetImage " + IconRenderer.TEXTURE_ICON_ID));
        assertTrue(AlmanacPage.HERO_PORTRAIT.contains("FallbackTexturePath: \"" + Portraits.MISSING_TEXTURE + "\""),
                AlmanacPage.HERO_PORTRAIT);
        HeroComposition band = new HeroComposition(null, null, new HeroGradient("#0a0f1e", "#2a1a2c"), null,
                List.of(new HeroItem("Lantern", "Icons/ItemsGenerated/Lantern.png", 600, 12, 64),
                        new HeroItem(null, "Icons/ModelsGenerated/Rider.png", 680, 6, 128, "Rider")));
        UICommandBuilder cmd = new UICommandBuilder();
        AlmanacPage.paint(cmd, new UIEventBuilder(), fullPlan(composedHero(),
                List.of(new BannerSection(null, band, 140, "almanac.test.band", null, null))), null);

        String host = AlmanacPage.SECTIONS + "[0] #Plate #PlateItems";
        List<String> slots = new ArrayList<>();
        for (CustomUICommand command : cmd.getCommands()) {
            if (command.type == CustomUICommandType.AppendInline && host.equals(command.selector)) {
                slots.add(command.text);
            }
        }
        assertEquals(List.of(AlmanacPage.HERO_PICTURE, AlmanacPage.HERO_PORTRAIT), slots);
        Map<String, String> sent = new HashMap<>();
        for (CustomUICommand command : cmd.getCommands()) {
            if (command.selector != null) {
                sent.put(command.selector, String.valueOf(command.data));
            }
        }
        assertTrue(sent.get(host + "[1] #IcoTex.AssetPath").contains("Icons/ModelsGenerated/Rider.png"),
                sent.get(host + "[1] #IcoTex.AssetPath"));
    }

    // ---- the hero's dates lines ----

    /**
     * A season that comes round monthly or weekly says its rule on the hero's dates line and its next run on the line
     * under it, each a label of its own, so the next run's days are never what a one-line label cuts off; a season
     * with no next run sets that line hidden, so nothing the kit ships shows by accident.
     *
     * <p>Tagged {@code engine-items}: a {@link UICommandBuilder}'s static init reaches the engine's item codec.
     */
    @Test
    @Tag("engine-items")
    void aMonthlySeasonsNextRunIsPaintedOnTheHerosSecondLine() {
        Map<String, String> monthly = sent(fullPlan(pictureHero(), monthly()));
        String dates = monthly.get("#Hero #HeroDates.TextSpans");
        assertNotNull(dates, "the dates line is painted");
        assertTrue(dates.contains(AlmanacText.PREFIX + "recur"), "it says the rule: " + dates);
        assertFalse(dates.contains(AlmanacText.PREFIX + "next"), "and nothing of the next run: " + dates);
        String next = monthly.get("#Hero #HeroNext.TextSpans");
        assertNotNull(next, "the next run is painted on a line of its own");
        assertTrue(next.contains(AlmanacText.PREFIX + "next"), next);
        assertTrue(monthly.get("#Hero #HeroNext.Visible").contains("true"), "and shown");

        Map<String, String> yearly = sent(fullPlan(pictureHero()));
        assertNotNull(yearly.get("#Hero #HeroNext.Visible"), "a once-a-year season sets the line too");
        assertTrue(yearly.get("#Hero #HeroNext.Visible").contains("false"), "hidden");
        assertFalse(yearly.containsKey("#Hero #HeroNext.TextSpans"), "with nothing in it");
    }

    // ---- pictures ----

    /**
     * The season list paints the kit's tall row (M369), so a season's meta line ("On now - 27 days left", "Starts in
     * 12 days", "Returns in 40 days") runs onto a second line instead of being cut off; every row the page appends
     * into a section of the list is that template.
     *
     * <p>Tagged {@code engine-items}: a {@link UICommandBuilder}'s static init reaches the engine's item codec.
     */
    @Test
    @Tag("engine-items")
    void theSeasonListPaintsTheTallRowSoAMetaLineRunsOntoASecond() {
        UICommandBuilder cmd = new UICommandBuilder();
        AlmanacPage.paint(cmd, new UIEventBuilder(), fullPlan(composedHero()), null);
        Pattern rowsHost = Pattern.compile("#SeasonList\\[\\d+] #Rows");
        List<String> rows = new ArrayList<>();
        for (CustomUICommand command : cmd.getCommands()) {
            if (command.type == CustomUICommandType.Append && command.selector != null
                    && rowsHost.matcher(command.selector).matches() && command.text.startsWith("Pages/ZigLedgerRow")) {
                rows.add(command.text);
            }
        }
        assertFalse(rows.isEmpty(), "the full plan lists seasons");
        for (String row : rows) {
            assertEquals(RowSize.TALL.template(), row, "each season's row is the kit's tall row");
        }
    }

    @Test
    void eachListedSeasonsRowHasThePictureSlotThePagePaintsItsPictureInto() throws IOException {
        assertEquals("Pages/ZigLedgerRowTall.ui", RowSize.TALL.template(), "the season list paints the kit's tall row");
        String row = document(RowSize.TALL.template());
        assertTrue(Pattern.compile("\\$ZW\\.@ZigPicture\\s+#Pic\\s*\\{").matcher(row).find(),
                "the row declares the kit's picture slot #Pic, which the painter draws each season's picture into");
        assertFalse(row.contains("ItemGrid") || row.contains("ItemIcon"),
                "a row's picture shows no item tooltip and no rarity square");
        String picture = template(document(KIT), "@ZigPicture");
        assertTrue(picture.contains("AssetImage " + IconRenderer.TEXTURE_ICON_ID),
                "the slot is the AssetImage IconRenderer.applyPlainIcon paints an item's own icon into");
    }

    @Test
    void everyPictureSlotIsAnAssetImage() throws IOException {
        for (String doc : pageDocuments()) {
            String ui = document(doc);
            assertFalse(ui.contains("ItemGrid"), doc + " draws no item grid: a picture here only displays");
            assertFalse(ui.contains("ItemIcon"), doc + " declares no ItemIcon (it drew blank in game)");
        }
        String page = document(AlmanacPage.PAGE_TEMPLATE);
        for (String slot : List.of("#BannerPic")) {
            assertTrue(Pattern.compile("\\$ZW\\.@ZigPicture\\s+" + slot + "\\s*\\{").matcher(page).find(),
                    slot + " is the kit's picture slot");
        }
        assertTrue(Pattern.compile("AssetImage\\s+#PlateArt\\s*\\{").matcher(document(AlmanacPage.BANNER_TEMPLATE))
                .find(), "a banner's art is an AssetImage, as the hero's is");
    }

    // ---- type and colour ----

    @Test
    void everyTextSizeIsATypeStepAtTheFloorOrAbove() throws IOException {
        for (String doc : pageDocuments()) {
            Matcher m = FONT_SIZE.matcher(document(doc));
            while (m.find()) {
                String value = m.group(1).trim();
                assertTrue(value.startsWith("$ZT.@ZigFont") && STEPS.contains(value.substring("$ZT.@ZigFont".length())),
                        doc + ": a size is a ZigType step of 13 or more, never a number: " + value);
            }
        }
    }

    @Test
    void everyColourIsAToken() throws IOException {
        for (String doc : pageDocuments()) {
            Matcher m = COLOUR_LITERAL.matcher(document(doc));
            String found = m.find() ? m.group() : null;
            assertEquals(null, found, doc + " spells a colour instead of naming a Common/ZigTokens.ui token");
        }
        for (String source : List.of("AlmanacPage.java", "AlmanacPagePlan.java")) {
            String java = Files.readString(Path.of("src", "main", "java", "com", "ziggfreed", "common", "almanac",
                    "page", source), StandardCharsets.UTF_8);
            Matcher m = Pattern.compile("\"#[0-9a-fA-F]{6}").matcher(java);
            assertFalse(m.find(), source + " pushes a hex literal; a colour is a ZigTokens constant or a clamped "
                    + "data accent");
        }
    }

    // ---- the layout ----

    @Test
    void theLayoutAddsUpAndTheDocumentSpellsIt() throws IOException {
        assertEquals(MenuFrame.BODY_WIDTH, AlmanacLayout.LEFT_WIDTH + AlmanacLayout.GAP + AlmanacLayout.RIGHT_WIDTH,
                "the two columns and the gap fill the frame's body");
        assertEquals(962, AlmanacLayout.RIGHT_WIDTH);
        assertEquals(AlmanacLayout.RIGHT_WIDTH, AlmanacLayout.HERO_WIDTH, "the hero spans the right column");
        assertEquals(276, AlmanacLayout.LEFT_INNER);
        assertEquals(906, AlmanacLayout.CONTENT_WIDTH, "the scrolling body's content");
        assertTrue(AlmanacLayout.STAT_TILES_PER_ROW * AlmanacLayout.STAT_TILE_STEP <= AlmanacLayout.CONTENT_WIDTH,
                "four stat tiles a row");
        assertTrue(AlmanacLayout.KEEPSAKES_PER_ROW * AlmanacLayout.KEEPSAKE_STEP <= AlmanacLayout.CONTENT_WIDTH,
                "seven keepsakes a row");
        assertTrue(AlmanacLayout.LINK_SLOTS * AlmanacLayout.LINK_STEP <= AlmanacLayout.CONTENT_WIDTH,
                "the links fit one line");
        assertTrue(AlmanacLayout.MONTH_MARKS_MAX * (AlmanacLayout.MONTH_MARK + 4) + 48 + 16 <= AlmanacLayout.LEFT_INNER,
                "a month row holds its label and its marks");
        int left = AlmanacLayout.BODY_HEIGHT - 2 * AlmanacLayout.LEFT_PADDING
                - (AlmanacLayout.TITLE_HEIGHT + AlmanacLayout.TITLE_GAP)
                - (AlmanacLayout.LEAD_HEIGHT + AlmanacLayout.LEAD_GAP)
                - (AlmanacLayout.BANNER_HEIGHT + AlmanacLayout.BANNER_GAP)
                - (AlmanacLayout.GLANCE_GAP + AlmanacLayout.GLANCE_HEIGHT)
                - (AlmanacLayout.RECORD_GAP + AlmanacLayout.RECORD_HEIGHT);
        assertTrue(left >= AlmanacLayout.LIST_MIN_HEIGHT, "the season list keeps room beside every fixed block: " + left);
        assertTrue(AlmanacLayout.LIST_MIN_HEIGHT >= ZigTokens.SECTION_HEAD_HEIGHT
                + 3 * (RowSize.TALL.height() + ZigTokens.SPACE_1),
                "the list's least room holds one section head and three of the tall rows it paints, each with the gap "
                        + "under it: " + AlmanacLayout.LIST_MIN_HEIGHT);

        String ui = document(AlmanacPage.PAGE_TEMPLATE);
        assertEquals(AlmanacLayout.LEFT_WIDTH, anchor(ui, "#LeftColumn", "Width"));
        assertEquals(AlmanacLayout.LEFT_PADDING, leaf(property(block(ui, "#LeftColumn"), "Padding"), "Full"));
        assertEquals(AlmanacLayout.RIGHT_WIDTH, anchor(ui, "#RightColumn", "Width"));
        assertEquals(AlmanacLayout.GAP, anchor(ui, "#RightColumn", "Left"));
        assertEquals(AlmanacLayout.TITLE_HEIGHT, anchor(ui, "#AlmanacTitle", "Height"));
        assertEquals(AlmanacLayout.LEAD_HEIGHT, anchor(ui, "#LeadStrut", "Height"));
        assertEquals(AlmanacLayout.BANNER_HEIGHT, anchor(ui, "#BannerStrut", "Height") + 2 * ZigTokens.SPACE_3);
        assertEquals(AlmanacLayout.GLANCE_HEIGHT, anchor(ui, "#Glance", "Height"));
        assertEquals(AlmanacLayout.GLANCE_TITLE_HEIGHT, anchor(ui, "#GlanceTitle", "Height"));
        assertEquals(AlmanacLayout.RECORD_HEIGHT, anchor(ui, "#RecordCard", "Height"));
        String body = property(block(ui, "#SeasonBody"), "Padding");
        assertEquals(AlmanacLayout.BODY_PAD_LEFT, leaf(body, "Left"));
        assertEquals(AlmanacLayout.BODY_PAD_RIGHT + AlmanacLayout.SCROLL_GUTTER, leaf(body, "Right"));
        assertEquals(AlmanacLayout.BODY_PAD_TOP, leaf(body, "Top"));
        String month = template(ui, "@AlmanacMonth");
        assertEquals(AlmanacLayout.MONTH_HEIGHT, leaf(property(month, "Anchor"), "Height"));
        String link = template(document(AlmanacPage.LINKS_TEMPLATE), "@AlmanacLink");
        assertEquals(AlmanacLayout.LINK_WIDTH, leaf(property(link, "Anchor"), "Width"));
        String mark = block(document(AlmanacPage.MARK_TEMPLATE), "#ZigAlmanacMonthMark");
        assertEquals(AlmanacLayout.MONTH_MARK, leaf(property(mark, "Anchor"), "Width"));
        assertEquals(AlmanacLayout.MONTH_MARK, leaf(property(mark, "Anchor"), "Height"));

        assertEquals(AlmanacLayout.CONTENT_WIDTH, AlmanacLayout.PLATE_WIDTH,
                "an inline banner spans the body's content");
        assertEquals(AlmanacView.BANNER_WIDTH, AlmanacLayout.PLATE_WIDTH, "the view composes on the plate drawn");
        String banner = document(AlmanacPage.BANNER_TEMPLATE);
        assertEquals(AlmanacLayout.PLATE_WIDTH, anchor(banner, "#Plate", "Width"));
        assertTrue(AlmanacLayout.ITEM_SLOTS_PER_ROW * AlmanacLayout.ITEM_SLOT_STEP <= AlmanacLayout.CONTENT_WIDTH,
                "nine items a row");
        assertEquals(AlmanacLayout.ITEM_SLOT_STEP - 8,
                anchor(document(TilePainter.ITEM_SLOT_TEMPLATE), "#ZigItemSlotTile", "Width"), "the kit's slot");

        // Nothing clips a child to a plate: on the least plate a banner draws, its words and its button stay inside.
        int words = anchor(banner, "#PlateText", "Top") + anchor(banner, "#PlateTitle", "Height")
                + anchor(banner, "#PlateLine", "Top") + BODY_LINE + anchor(banner, "#PlateLine", "Bottom")
                + anchor(banner, "#PlateText", "Bottom");
        assertTrue(words <= AlmanacView.BANNER_MIN, "a banner's title and a one-line line fit its least height: " + words);
        Matcher control = Pattern.compile("@ZigControlHeight\\s*=\\s*(\\d+)\\s*;").matcher(document("Common/ZigTokens.ui"));
        assertTrue(control.find(), "the kit spells a control's height");
        assertTrue(anchor(banner, "#PlateAction", "Top") + anchor(banner, "#PlateAction", "Bottom")
                + Integer.parseInt(control.group(1)) <= AlmanacView.BANNER_MIN, "its button fits its least height");
        assertTrue(anchor(banner, "#PlateText", "Left") + anchor(banner, "#PlateText", "Width")
                <= AlmanacLayout.PLATE_WIDTH - anchor(banner, "#PlateAction", "Right")
                        - anchor(banner, "#PlateAction", "Width"), "the words end before the button begins");
    }

    @Test
    void theYearAtAGlanceIsTwelveAuthoredMonthRowsEachAButtonWithItsMarks() throws IOException {
        String ui = document(AlmanacPage.PAGE_TEMPLATE);
        String month = template(ui, "@AlmanacMonth");
        assertTrue(month.trim().startsWith("Button"), "a month row is a button: a click selects its first season");
        assertTrue(month.contains("Label #Label"), "its label is the button's own #Label");
        assertTrue(month.contains("Group #Marks"), "its marks host");
        for (int m = 1; m <= AlmanacLayout.MONTHS; m++) {
            assertTrue(Pattern.compile("@AlmanacMonth\\s+#Month" + m + "\\s*\\{").matcher(ui).find(), "#Month" + m);
        }
        assertFalse(ui.contains("#Month13"));
        String links = document(AlmanacPage.LINKS_TEMPLATE);
        for (int i = 1; i <= AlmanacLayout.LINK_SLOTS; i++) {
            assertTrue(Pattern.compile("@AlmanacLink\\s+#Link" + i + "\\s*\\{").matcher(links).find(), "#Link" + i);
        }
    }

    @Test
    void everyWrappingGridIsAVanillaWrap() throws IOException {
        Map<String, List<String>> grids = Map.of(
                AlmanacPage.TALLIES_TEMPLATE, List.of("#YearChips", "#StatGrid"),
                AlmanacPage.KEEPSAKES_TEMPLATE, List.of("#KeepsakeShelf"),
                AlmanacPage.ACHIEVEMENTS_TEMPLATE, List.of("#FeatList"),
                AlmanacPage.COLLECTION_TEMPLATE, List.of("#ColGrid"));
        for (Map.Entry<String, List<String>> doc : grids.entrySet()) {
            String ui = document(doc.getKey());
            for (String grid : doc.getValue()) {
                assertEquals("LeftWrap", property(block(ui, grid), "LayoutMode"),
                        doc.getKey() + " " + grid + " wraps left to right (vanilla TriggerVolumeBrowseVolumeRow.ui)");
            }
        }
    }

    // ---- the handler ----

    @Test
    void theAlmanacSitsInTheSharedMenuAndAnswersTheRailFirst() throws IOException {
        String ui = document(AlmanacPage.PAGE_TEMPLATE);
        assertTrue(ui.contains("$F.@ZigMenuFrame"), "the Almanac carries the shared rail, so it is no dead end");
        assertFalse(ui.contains("@ZigDecoratedFrame"));

        String page = source();
        assertTrue(page.contains("ZigMenu.paint("), "the page paints the rail");
        int handler = page.indexOf("public void handleDataEvent(");
        int rail = page.indexOf("rail.handle(", handler);
        int action = page.indexOf("data.action", handler);
        assertTrue(handler > 0 && rail > handler && rail < action,
                "a rail click carries no Action, so the rail hears every event first");
    }

    /**
     * When the page reads a season, it first looks at the player's bag for the items that season's collections list,
     * so an item held before the owned marks existed shows on the first look.
     */
    @Test
    void theSeasonsBagIsLookedAtBeforeItsPageIsRead() throws IOException {
        String page = source().replace("\r\n", "\n");
        int plan = page.indexOf("private AlmanacPagePlan plan(");
        assertTrue(plan > 0, "the page reads its plan in one method");
        String reading = page.substring(plan, page.indexOf("\n    }\n", plan));
        int held = reading.indexOf("markHeld(");
        int read = reading.indexOf("AlmanacView.page(");
        assertTrue(held > 0 && read > held, "inside plan(, the bag is looked at before the season's page is read");
        int helper = page.indexOf("private static void markHeld(");
        assertTrue(helper > 0, "the look at the bag is one method");
        String look = page.substring(helper, page.indexOf("\n    }\n", helper));
        assertTrue(look.contains("AlmanacCollection.markHeld(") && look.contains("AlmanacCollection.itemsOf("),
                "it marks what the season's collections list: " + look);
        assertTrue(look.contains("InventoryUtil.has("), "by what the player holds now");
        assertTrue(look.contains("catch (Throwable"), "and never costs the page");
    }

    @Test
    void everyExitOfTheHandlerAnswersTheNullPlayerIncluded() throws IOException {
        String page = source();
        int handler = page.indexOf("public void handleDataEvent(");
        int none = page.indexOf("player == null", handler);
        assertTrue(none > handler, "the handler checks for a missing player");
        String branch = page.substring(none, page.indexOf('}', none));
        assertTrue(branch.contains("answer()"), "a missing player still gets an update, so the client never locks: "
                + branch);
    }

    // ---- fixtures ----

    /** A season in today's order: its tallies, keepsakes, achievements and links. */
    private static AlmanacPagePlan fullPlan(Hero hero) {
        return fullPlan(hero, onNow(), AlmanacView.TODAYS_ORDER);
    }

    /** Every section of the page filled, in today's order, the season read showing {@code hero} and {@code timing}. */
    private static AlmanacPagePlan fullPlan(Hero hero, Timing timing) {
        return fullPlan(hero, timing, AlmanacView.TODAYS_ORDER);
    }

    /**
     * A season whose page writes every part: a banner of art (a title, no button), a banner composed on its own 120
     * plate (a title, a line, a button), the items grid (one owned, one hidden and not found, one shown and not
     * found, and a button), the button into the book, then the built-in parts, with what {@link #fullPlan} carries.
     */
    private static AlmanacPagePlan composedPlan() {
        HeroComposition hero = composedHero().composition();
        HeroComposition band = new HeroComposition(hero.backgroundHex(), hero.backgroundTexture(), hero.gradient(),
                new HeroGlow("#a0501a", 600, -140, 400),
                List.of(new HeroItem("Lantern", "Icons/ItemsGenerated/Lantern.png", 760, 12, 96),
                        new HeroItem("Bomb", "Icons/ItemsGenerated/Bomb.png", 680, 28, 64)));
        SeasonLink stall = new SeasonLink("almanac.test.stall", Almanac.of("harvest_moon"));
        return fullPlan(composedHero(), List.of(
                new BannerSection("UI/Custom/Almanac/Band.png", null, 96, "almanac.test.band", null, null),
                new BannerSection(null, band, 120, "almanac.test.band", "almanac.test.line", stall),
                new CollectionSection(null, null, List.of(
                        new CollectionItem("Lantern", "Icons/ItemsGenerated/Lantern.png", true, true, null, null),
                        new CollectionItem("Pumpkin", "Icons/ItemsGenerated/Pumpkin.png", false, true, null, null),
                        new CollectionItem("Bomb", "Icons/ItemsGenerated/Bomb.png", false, false,
                                "almanac.test.source", null)), stall),
                new AchievementsSection(Almanac.of("harvest_moon"), null),
                new TalliesSection(), new KeepsakesSection(), new LinksSection()));
    }

    private static AlmanacPagePlan fullPlan(Hero hero, List<Section> sections) {
        return fullPlan(hero, onNow(), sections);
    }

    /** A season on now, 27 days left, its window October 1st to November 3rd. */
    private static Timing onNow() {
        return new Timing(true, 27, false, null, false, MonthDay.of(10, 1), MonthDay.of(11, 3),
                LocalDate.of(2027, 10, 1), false);
    }

    /**
     * Every section of the page filled, the season read showing {@code hero} and {@code timing}, its parts in the
     * order {@code sections} writes them.
     */
    private static AlmanacPagePlan fullPlan(Hero hero, Timing timing, List<Section> sections) {
        MonthDay oct1 = MonthDay.of(10, 1);
        MonthDay nov3 = MonthDay.of(11, 3);
        Season live = new Season("hallows_eve", "almanac.test.title", "almanac.test.flavor", "Test_Icon", true, 2026);
        Season later = new Season("harvest_moon", null, null, null, false, 0);
        Timing between = new Timing(false, null, false, 23, false, oct1, nov3, LocalDate.of(2026, 10, 29), false);
        List<YearChip> years = List.of(new YearChip(2025, false, true, true), new YearChip(2026, true, true, false));
        SeasonPage page = new SeasonPage(live, timing, years, new Scope(2026), true,
                List.of(new Tally("bombs_thrown", "almanac.test.bombs", "Test_Bomb", 5L, 12L, 40L)),
                List.of(new YearKeepsake(2025, KeepsakeState.EARNED, "Keepsake_2025", "Test_Keepsake"),
                        new YearKeepsake(2026, KeepsakeState.TO_EARN, "Keepsake_2026", "Test_Keepsake")),
                new SeasonAchievements(4, 9, List.of(new Feat("Feat_One", "Test_Icon"))), hero, "#E8752A",
                List.of(new SeasonLink("almanac.test.link", Almanac.of("harvest_moon"))), sections);
        List<MonthMarks> months = new ArrayList<>();
        for (int m = 1; m <= 12; m++) {
            months.add(new MonthMarks(m, m == 10 || m == 11 ? List.of("hallows_eve", "harvest_moon") : List.of()));
        }
        return AlmanacPagePlan.of(List.of(live, later), Map.of("hallows_eve", timing, "harvest_moon", between), page,
                new Record(2L, 1L), months, Map.of("hallows_eve", "#E8752A"), 10,
                new Banner("Seasons_Of_Orbis", false, 2, 4), "Deco_Scroll");
    }

    private static AlmanacPagePlan emptyPlan() {
        List<MonthMarks> months = new ArrayList<>();
        for (int m = 1; m <= 12; m++) {
            months.add(new MonthMarks(m, List.of()));
        }
        return AlmanacPagePlan.of(List.of(), Map.of(), null, new Record(0L, 0L), months, Map.of(), 10, null, null);
    }

    /**
     * A season between runs that comes round on the first Sunday of every month for seven days, its next run
     * October 4th to 10th.
     */
    private static Timing monthly() {
        Recurrence fair = Recurrence.Monthly.onWeekday(1, DayOfWeek.SUNDAY, 1, Set.of(), Recurrence.Length.days(7));
        return new Timing(false, null, false, 4, true, MonthDay.of(10, 4), MonthDay.of(10, 10),
                LocalDate.of(2026, 10, 4), false, 2026, new Recurring(fair, LocalDateTime.of(2026, 10, 4, 0, 0),
                        LocalDateTime.of(2026, 10, 11, 0, 0)));
    }

    /** What painting {@code plan} sends, selector to its value as the client receives it (the last write wins). */
    private static Map<String, String> sent(AlmanacPagePlan plan) {
        UICommandBuilder cmd = new UICommandBuilder();
        AlmanacPage.paint(cmd, new UIEventBuilder(), plan, null);
        Map<String, String> out = new HashMap<>();
        for (CustomUICommand command : cmd.getCommands()) {
            if (command.selector != null) {
                out.put(command.selector, String.valueOf(command.data));
            }
        }
        return out;
    }

    private static Hero composedHero() {
        return new Hero(null, new HeroComposition("#121a2e", "UI/Custom/Almanac/Sky.png",
                new HeroGradient("#0a0f1e", "#2a1a2c"), new HeroGlow("#a0501a", 514, -78, 400),
                List.of(new HeroItem("Lantern", "Icons/ItemsGenerated/Lantern.png", 650, 58, 128),
                        new HeroItem("Bomb", "Icons/ItemsGenerated/Bomb.png", 562, 14, 64))), "Icons/ItemsGenerated/X.png");
    }

    private static Hero artHero() {
        return new Hero("UI/Custom/Almanac/Hallows_Eve.png", null, "Icons/ItemsGenerated/X.png");
    }

    private static Hero pictureHero() {
        return new Hero(null, null, "Icons/ItemsGenerated/X.png");
    }

    /**
     * Every part's template, spelt from the page's string constants: reading the list
     * {@link AlmanacPage#SECTION_TEMPLATES} initialises the page class, which reaches the engine's log manager, so an
     * untagged test reads these instead and {@link #eachPartIsATemplateTheBodyAppendsInPlanOrder} holds the two equal.
     */
    private static final List<String> PART_TEMPLATES = List.of(AlmanacPage.TALLIES_TEMPLATE,
            AlmanacPage.KEEPSAKES_TEMPLATE, AlmanacPage.ACHIEVEMENTS_TEMPLATE, AlmanacPage.LINKS_TEMPLATE,
            AlmanacPage.BANNER_TEMPLATE, AlmanacPage.COLLECTION_TEMPLATE);

    /** The page document, its month mark, and every part's template: the documents the page appends. */
    private static List<String> pageDocuments() {
        List<String> docs = new ArrayList<>(List.of(AlmanacPage.PAGE_TEMPLATE, AlmanacPage.MARK_TEMPLATE));
        docs.addAll(PART_TEMPLATES);
        return docs;
    }

    /** The documents appended to {@code host}, in order. */
    @Nonnull
    private static List<String> appendedTo(@Nonnull UICommandBuilder cmd, @Nonnull String host) {
        List<String> out = new ArrayList<>();
        for (CustomUICommand command : cmd.getCommands()) {
            if (command.type == CustomUICommandType.Append && host.equals(command.selector)) {
                out.add(command.text);
            }
        }
        return out;
    }

    /**
     * Why {@code selector} does not resolve where it lands, or null: one into a part ({@code #Sections[i] ...})
     * inside the template appended at {@code i} of {@code parts}, every other on the page.
     */
    @Nullable
    private static String unresolved(@Nonnull UiTree tree, @Nonnull String selector, @Nonnull List<String> parts)
            throws IOException {
        Matcher part = PART.matcher(selector);
        if (!part.lookingAt()) {
            return tree.unresolved(AlmanacPage.PAGE_TEMPLATE, FRAMES, path(selector));
        }
        int index = Integer.parseInt(part.group(1));
        if (index >= parts.size()) {
            return AlmanacPage.SECTIONS + "[" + index + "] was never appended";
        }
        return tree.unresolvedIn(parts.get(index), path(selector.substring(part.end())));
    }

    /**
     * The ids a selector names in documents the page declares, in order: everything before the first index (what
     * follows an index is an appended template's, which the kit's own tests pin), each property suffix dropped.
     */
    @Nonnull
    private static List<String> path(@Nonnull String selector) {
        int index = selector.indexOf('[');
        String head = index < 0 ? selector : selector.substring(0, index);
        List<String> ids = new ArrayList<>();
        for (String token : head.trim().split("\\s+")) {
            if (token.startsWith("#")) {
                ids.add(token.substring(1).split("\\.")[0]);
            }
        }
        return ids;
    }

    /**
     * The shipped documents as element trees, enough to follow a selector id by id: each element's type, id and
     * children, each document's imports and named templates. An element whose type names a template ({@code @Name}
     * from its own document, {@code $Alias.@Name} from an imported one) holds that template's children beside its
     * own, so a path that enters an instance finds what the template declares; a child written with no type
     * ({@code #Content { ... }}) is the instance adding to the template's child of that id. A document the classpath
     * does not ship (vanilla {@code Common.ui}) has no templates to enter.
     */
    private static final class UiTree {

        private static final Pattern IMPORT = Pattern.compile("\\$(\\w+)\\s*=\\s*\"([^\"]+)\"\\s*;");
        private static final Pattern TEMPLATE = Pattern.compile("@(\\w+)\\s*=\\s*([$\\w.@]+)");
        private static final Pattern STRING = Pattern.compile("\"[^\"\\n]*\"");

        /** One element, or a template's body: the document it is written in, its type, its id, its own children. */
        private record Node(@Nonnull String doc, @Nullable String type, @Nullable String id,
                @Nonnull List<Node> children) {
        }

        private record Doc(@Nonnull Map<String, String> imports, @Nonnull Map<String, Node> templates,
                @Nonnull List<Node> roots) {
        }

        private final Map<String, Doc> docs = new HashMap<>();
        private final Set<String> unshipped = new HashSet<>();

        /**
         * Why {@code ids} does not resolve on {@code page}, or null when it does: the first id among the page's own
         * elements and the frame's ({@code frames}' templates entered, no other), each next id inside the elements
         * the path has reached, every template entered.
         */
        @Nullable
        String unresolved(@Nonnull String page, @Nonnull String frames, @Nonnull List<String> ids) throws IOException {
            if (ids.isEmpty()) {
                return null;
            }
            Doc doc = doc(page);
            assertNotNull(doc, "the classpath ships " + page);
            List<Node> reached = under(List.of(new Node(page, null, null, doc.roots())), ids.get(0), frames);
            if (reached.isEmpty()) {
                return "#" + ids.get(0) + " is not declared in the page or its frame";
            }
            return follow(reached, ids);
        }

        /**
         * Why {@code ids} does not resolve inside the appended {@code document}, or null when it does: the first id
         * among that document's elements, its own templates and the kit's entered, each next id inside the elements
         * the path has reached.
         */
        @Nullable
        String unresolvedIn(@Nonnull String document, @Nonnull List<String> ids) throws IOException {
            if (ids.isEmpty()) {
                return null;
            }
            Doc doc = doc(document);
            assertNotNull(doc, "the classpath ships " + document);
            List<Node> reached = under(List.of(new Node(document, null, null, doc.roots())), ids.get(0), null);
            if (reached.isEmpty()) {
                return "#" + ids.get(0) + " is not declared in " + document;
            }
            return follow(reached, ids);
        }

        /** The elements {@code document} is rooted at, each as {@code Type #Id}. */
        @Nonnull
        List<String> roots(@Nonnull String document) throws IOException {
            Doc doc = doc(document);
            assertNotNull(doc, "the classpath ships " + document);
            List<String> out = new ArrayList<>();
            for (Node root : doc.roots()) {
                out.add(root.type() + " #" + root.id());
            }
            return out;
        }

        /** Each id after the first, inside the elements the path has reached. */
        @Nullable
        private String follow(@Nonnull List<Node> reached, @Nonnull List<String> ids) throws IOException {
            for (int i = 1; i < ids.size(); i++) {
                List<Node> next = under(reached, ids.get(i), null);
                if (next.isEmpty()) {
                    return "#" + ids.get(i) + " is not declared inside #" + ids.get(i - 1);
                }
                reached = next;
            }
            return null;
        }

        /** Every element with {@code id} below {@code from}, entering the templates of {@code onlyDoc} (all if null). */
        @Nonnull
        private List<Node> under(@Nonnull List<Node> from, @Nonnull String id, @Nullable String onlyDoc)
                throws IOException {
            List<Node> found = new ArrayList<>();
            Set<Node> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            Deque<Node> todo = new ArrayDeque<>();
            for (Node node : from) {
                todo.addAll(children(node, onlyDoc));
            }
            while (!todo.isEmpty()) {
                Node node = todo.pop();
                if (!seen.add(node)) {
                    continue;
                }
                if (id.equals(node.id())) {
                    found.add(node);
                }
                todo.addAll(children(node, onlyDoc));
            }
            return found;
        }

        /** An element's own children, then its template's (and that template's own template's). */
        @Nonnull
        private List<Node> children(@Nonnull Node node, @Nullable String onlyDoc) throws IOException {
            List<Node> out = new ArrayList<>(node.children());
            Node template = node;
            for (int depth = 0; depth < 8; depth++) {
                template = template(template);
                if (template == null || (onlyDoc != null && !onlyDoc.equals(template.doc()))) {
                    break;
                }
                out.addAll(template.children());
            }
            return out;
        }

        /** The template {@code node}'s type names, or null for a plain element or one the classpath lacks. */
        @Nullable
        private Node template(@Nonnull Node node) throws IOException {
            String type = node.type();
            int at = type == null ? -1 : type.indexOf('@');
            if (at < 0) {
                return null;
            }
            String where = node.doc();
            if (at > 0) {
                Doc from = doc(node.doc());
                where = from == null || !type.startsWith("$") ? null : from.imports().get(type.substring(1, at - 1));
            }
            Doc doc = where == null ? null : doc(where);
            return doc == null ? null : doc.templates().get(type.substring(at + 1));
        }

        /** {@code path} parsed, or null when the classpath does not ship it. */
        @Nullable
        private Doc doc(@Nonnull String path) throws IOException {
            if (unshipped.contains(path)) {
                return null;
            }
            Doc cached = docs.get(path);
            if (cached != null) {
                return cached;
            }
            String text;
            try (InputStream in = AlmanacPageDocumentTest.class.getResourceAsStream("/Common/UI/Custom/" + path)) {
                if (in == null) {
                    unshipped.add(path);
                    return null;
                }
                text = withoutComments(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
            Map<String, String> imports = new HashMap<>();
            Matcher imported = IMPORT.matcher(text);
            while (imported.find()) {
                imports.put(imported.group(1), resolve(path, imported.group(2)));
            }
            Doc doc = parse(path, STRING.matcher(text).replaceAll("\"\""), imports);
            docs.put(path, doc);
            return doc;
        }

        /**
         * The document's element tree: at each opening brace, the text since the last {@code ;}, <code>{</code> or
         * <code>}</code> is the header, {@code @Name = Type} a template, {@code Type #Id}, {@code #Id} or
         * {@code Type} an element.
         */
        @Nonnull
        private static Doc parse(@Nonnull String path, @Nonnull String text, @Nonnull Map<String, String> imports) {
            List<Node> roots = new ArrayList<>();
            Map<String, Node> templates = new HashMap<>();
            Deque<List<Node>> open = new ArrayDeque<>();
            open.push(roots);
            int header = 0;
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c == ';') {
                    header = i + 1;
                } else if (c == '{') {
                    String head = text.substring(header, i).trim();
                    List<Node> children = new ArrayList<>();
                    Matcher template = TEMPLATE.matcher(head);
                    if (template.matches()) {
                        templates.put(template.group(1), new Node(path, template.group(2), null, children));
                    } else {
                        String[] tokens = head.isEmpty() ? new String[0] : head.split("\\s+");
                        String last = tokens.length == 0 ? null : tokens[tokens.length - 1];
                        boolean named = last != null && last.startsWith("#");
                        String type = named ? (tokens.length > 1 ? tokens[0] : null) : last;
                        open.peek().add(new Node(path, type, named ? last.substring(1) : null, children));
                    }
                    open.push(children);
                    header = i + 1;
                } else if (c == '}') {
                    assertFalse(open.size() <= 1, path + " closes a block it never opened at " + i);
                    open.pop();
                    header = i + 1;
                }
            }
            assertEquals(1, open.size(), path + " leaves a block open");
            return new Doc(imports, templates, roots);
        }

        /** An import's path, relative to the document importing it, as the classpath names it. */
        @Nonnull
        private static String resolve(@Nonnull String from, @Nonnull String relative) {
            Deque<String> parts = new ArrayDeque<>(List.of(from.split("/")));
            parts.removeLast();
            for (String part : relative.split("/")) {
                if (part.equals("..")) {
                    if (!parts.isEmpty()) {
                        parts.removeLast();
                    }
                } else if (!part.isEmpty() && !part.equals(".")) {
                    parts.addLast(part);
                }
            }
            return String.join("/", parts);
        }
    }

    @Nonnull
    private static String source() throws IOException {
        return Files.readString(Path.of("src", "main", "java", "com", "ziggfreed", "common", "almanac", "page",
                "AlmanacPage.java"), StandardCharsets.UTF_8);
    }

    /** The shipped document with every {@code //} comment removed, so a sentence never satisfies a check. */
    @Nonnull
    private static String document(@Nonnull String template) throws IOException {
        try (InputStream in = AlmanacPageDocumentTest.class.getResourceAsStream("/Common/UI/Custom/" + template)) {
            assertNotNull(in, "the classpath ships " + template);
            return withoutComments(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    /** {@code ui} with every {@code //} comment removed. */
    @Nonnull
    private static String withoutComments(@Nonnull String ui) {
        StringBuilder out = new StringBuilder();
        for (String line : ui.split("\n")) {
            int at = line.indexOf("//");
            out.append(at < 0 ? line : line.substring(0, at)).append('\n');
        }
        return out.toString();
    }

    /** The block the element {@code id} declares, from its type to the brace that closes it; fails for none. */
    @Nonnull
    private static String block(@Nonnull String ui, @Nonnull String id) {
        Matcher declaration = Pattern.compile("[\\w@$.]+\\s+" + Pattern.quote(id) + "\\s*\\{").matcher(ui);
        assertTrue(declaration.find(), "the document declares " + id);
        return braces(ui, declaration.start(), declaration.end() - 1);
    }

    /** A named template's body, {@code @Name = Type { ... }}. */
    @Nonnull
    private static String template(@Nonnull String ui, @Nonnull String name) {
        Matcher declaration = Pattern.compile(Pattern.quote(name) + "\\s*=\\s*(\\w+)\\s*\\{").matcher(ui);
        assertTrue(declaration.find(), "the document defines " + name);
        return braces(ui, declaration.start(1), declaration.end() - 1);
    }

    @Nonnull
    private static String braces(@Nonnull String ui, int from, int open) {
        int depth = 0;
        for (int i = open; i < ui.length(); i++) {
            char c = ui.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return ui.substring(from, i + 1);
            }
        }
        throw new AssertionError("an unclosed block at " + from);
    }

    /** A property's value written on the block's own element (not in a nested block), or null. */
    @Nullable
    private static String property(@Nonnull String block, @Nonnull String name) {
        StringBuilder own = new StringBuilder();
        int depth = 0;
        for (int i = 0; i < block.length(); i++) {
            char c = block.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
            } else if (depth == 1) {
                own.append(c);
            }
        }
        Matcher m = Pattern.compile("(?<![\\w@])" + Pattern.quote(name) + "\\s*:\\s*([^;]+);").matcher(own);
        return m.find() ? m.group(1).trim() : null;
    }

    /** An integer leaf of a {@code (Key: value, ...)} object. */
    private static int leaf(@Nullable String object, @Nonnull String key) {
        assertNotNull(object, "no object holds " + key);
        Matcher m = Pattern.compile("\\b" + Pattern.quote(key) + "\\s*:\\s*(\\d+)").matcher(object);
        assertTrue(m.find(), object + " says " + key);
        return Integer.parseInt(m.group(1));
    }

    /** One line of the kit's body text at 14, as the client draws it. */
    private static final int BODY_LINE = 19;

    private static int anchor(@Nonnull String ui, @Nonnull String id, @Nonnull String key) {
        return leaf(property(block(ui, id), "Anchor"), key);
    }
}
