package com.ziggfreed.common.track.tree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.Test;

import com.ziggfreed.common.ui.kit.TierCardPainter;
import com.ziggfreed.common.ui.kit.TreeBoardPainter;
import com.ziggfreed.common.ui.kit.ViewTabPainter;

/**
 * The tree page's document and the Java that drives it, held together: a command against an id a document lacks
 * disconnects the player, so every id the page's Java spells is declared in the page's document or by the frame; a
 * kit template's child ids are the kit painters' to spell, never the page's.
 */
class TreePageDocumentTest {

    private static final Path PAGES = Path.of("src", "main", "resources", "Common", "UI", "Custom", "Pages");

    private static final Path SOURCES = Path.of("src", "main", "java", "com", "ziggfreed", "common", "track", "tree");

    /** The Java that addresses the document: the page and its plan. */
    private static final List<String> DRIVERS = List.of("TreePage.java", "TreePagePlan.java");

    private static final Path FRAMES = Path.of("..", "zc-presentation", "src", "main", "resources", "Common", "UI",
            "Custom", "Common", "ZigFrames.ui");

    private static final Pattern STRING_LITERAL = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"");
    private static final Pattern ID = Pattern.compile("#([A-Za-z][A-Za-z0-9]*)");
    private static final Pattern HEX = Pattern.compile("#[0-9a-fA-F]{6}(?:[0-9a-fA-F]{2})?(?![0-9A-Za-z])");

    /** The page's document and the two templates it appends itself (a build's branch, a consumer's button). */
    private static final List<String> DOCUMENTS = List.of("ZigTrackTreePage.ui", "ZigTrackBuildBranch.ui",
            "ZigTrackPageButton.ui");

    @Test
    void everyIdThePageAddressesIsDeclaredInItsDocument() throws IOException {
        everyIdDeclared(DRIVERS, DOCUMENTS);
    }

    /** The Choose screen and Compare, each against its own document and the frame. */
    @Test
    void everyIdChooseAndCompareAddressIsDeclaredInTheirDocuments() throws IOException {
        everyIdDeclared(List.of("TrackChoosePage.java"), List.of("ZigTrackChoosePage.ui"));
        everyIdDeclared(List.of("TrackComparePage.java"), List.of("ZigTrackComparePage.ui"));
        String choose = code(PAGES.resolve("ZigTrackChoosePage.ui"));
        assertTrue(choose.contains("$ZW.@ZigMedallion #Medallion"), "the Choose screen's medallion is the kit's");
        assertTrue(choose.contains("Height: 920") && choose.contains("Width: 1180"), "the box is 1180 x 920");
        assertTrue(Pattern.compile("#ChooseCards\\s*\\{[^}]*Height:\\s*" + TierCardPainter.HEIGHT).matcher(choose)
                .find(), "the cards' row is a kit card high");
        String compare = code(PAGES.resolve("ZigTrackComparePage.ui"));
        assertTrue(Pattern.compile("#LeftBoard\\s*\\{[^}]*Width:\\s*" + TreeBoardPainter.Size.SMALL.width())
                .matcher(compare).find() && Pattern.compile("#RightBoard\\s*\\{[^}]*Width:\\s*"
                        + TreeBoardPainter.Size.SMALL.width()).matcher(compare).find(),
                "each board's host is the kit's small board's width");
        for (String document : List.of("ZigTrackChoosePage.ui", "ZigTrackComparePage.ui")) {
            String ui = code(PAGES.resolve(document));
            assertTrue(ui.contains("$F.@ZigDecoratedFrame"), document + " sits on the band frame");
            assertFalse(ui.contains("TextButton"), document + ": a button is the kit's or a rich button");
            assertFalse(Pattern.compile("FontSize:\\s*\\d").matcher(ui).find(), document + ": every size is a step");
        }
    }

    private static void everyIdDeclared(@Nonnull List<String> drivers, @Nonnull List<String> documents)
            throws IOException {
        StringBuilder all = new StringBuilder(code(FRAMES));
        for (String document : documents) {
            all.append(code(PAGES.resolve(document)));
        }
        String declared = all.toString();
        Set<String> spelled = new TreeSet<>();
        for (String driver : drivers) {
            Matcher literal = STRING_LITERAL.matcher(stripComments(
                    Files.readString(SOURCES.resolve(driver), StandardCharsets.UTF_8)));
            while (literal.find()) {
                Matcher id = ID.matcher(literal.group(1));
                while (id.find()) {
                    if (!HEX.matcher(id.group()).matches()) {
                        spelled.add(id.group());
                    }
                }
            }
        }
        assertFalse(spelled.isEmpty(), "the page addresses its document");
        List<String> missing = new ArrayList<>();
        for (String id : spelled) {
            if (!Pattern.compile("(?m)(^|\\s)(?:[A-Z][A-Za-z]*|\\$[A-Za-z]+\\.@[A-Za-z0-9]+)\\s+"
                    + Pattern.quote(id) + "\\s*\\{").matcher(declared).find()
                    && !Pattern.compile("(?m)^\\s*" + Pattern.quote(id) + "\\s*\\{").matcher(declared).find()) {
                missing.add(id);
            }
        }
        assertEquals(List.of(), missing, "ids " + drivers + " sets that " + documents + " does not declare");
    }

    /**
     * The track page is the shared menu's page (the menu frame, 920 high: 920 + 156 within a 1080 screen) built on the
     * kit: its banner, medallion and empty state are the kit's templates, its boards are the kit board's width, the
     * templates it appends are the ones its plan names, and nothing on it is a TextButton or a size that is no type step.
     */
    @Test
    void theDocumentIsTheMenusPageBuiltOnTheKit() throws IOException {
        assertTrue(Files.exists(PAGES.resolve(TreePagePlan.DOCUMENT.substring("Pages/".length()))),
                TreePagePlan.DOCUMENT + " ships");
        assertTrue(Files.exists(PAGES.resolve(TreePagePlan.BRANCH_TEMPLATE.substring("Pages/".length()))));
        assertTrue(Files.exists(PAGES.resolve(TreePagePlan.BUTTON_TEMPLATE.substring("Pages/".length()))));
        String page = code(PAGES.resolve("ZigTrackTreePage.ui"));
        assertTrue(page.contains("$F.@ZigMenuFrame"), "the page sits in the shared menu's frame");
        assertTrue(page.contains("$ZW.@ZigBannerPlate #Banner"), "the banner is the kit's");
        assertTrue(page.contains("$ZW.@ZigMedallion #Medallion"), "the panel's medallion is the kit's");
        assertTrue(page.contains("$ZW.@ZigEmptyState #PageEmpty"), "the empty state is the kit's");
        assertTrue(Pattern.compile("#Board\\s*\\{[^}]*Width:\\s*860").matcher(page).find(),
                "the board's host is the kit board's width");
        assertTrue(code(PAGES.resolve("ZigTrackBuildBranch.ui")).contains("$ZW.@ZigAccentBar #BranchBar"),
                "a branch's bar is the kit's accent bar");
        // The row of views sizes its hosts: room for both tabs, and the buttons' room the page pushes per button.
        assertTrue(Pattern.compile("#ViewTabs\\s*\\{[^}]*Width:\\s*" + 2 * ViewTabPainter.STEP).matcher(page).find(),
                "the view tabs' host holds both tabs");
        assertTrue(Pattern.compile("#ZigTrackPageButton\\s*\\{[^}]*Width:\\s*" + TreePagePlan.BUTTON_STEP)
                .matcher(code(PAGES.resolve("ZigTrackPageButton.ui"))).find(), "a consumer button is one step wide");
        assertTrue(Pattern.compile("#ViewRow\\s*\\{[^}]*Height:\\s*" + TreePagePlan.VIEW_ROW_HEIGHT)
                .matcher(page).find(), "the buttons' pushed height is the row's");
        for (String document : DOCUMENTS) {
            String ui = code(PAGES.resolve(document));
            assertFalse(ui.contains("TextButton"), document + ": a button is the kit's or a rich button");
            assertFalse(Pattern.compile("FontSize:\\s*\\d").matcher(ui).find(), document + ": every size is a step");
        }
    }

    /** Java with its comments removed, so an id named in prose is not taken for one the page sets. */
    @Nonnull
    private static String stripComments(@Nonnull String java) {
        String noBlocks = java.replaceAll("(?s)/\\*.*?\\*/", "");
        StringBuilder out = new StringBuilder();
        for (String line : noBlocks.split("\n", -1)) {
            int at = line.indexOf("//");
            out.append(at < 0 || line.substring(0, at).chars().filter(c -> c == '"').count() % 2 == 1 ? line
                    : line.substring(0, at)).append('\n');
        }
        return out.toString();
    }

    /** A document with every {@code //} comment removed. */
    @Nonnull
    private static String code(@Nonnull Path file) throws IOException {
        StringBuilder out = new StringBuilder();
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            int at = line.indexOf("//");
            out.append(at < 0 ? line : line.substring(0, at)).append('\n');
        }
        return out.toString();
    }
}
