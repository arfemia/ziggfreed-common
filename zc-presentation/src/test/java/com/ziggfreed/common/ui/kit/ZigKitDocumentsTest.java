package com.ziggfreed.common.ui.kit;

import static com.ziggfreed.common.ui.kit.KitDocs.APPENDED;
import static com.ziggfreed.common.ui.kit.KitDocs.DOCUMENTS;
import static com.ziggfreed.common.ui.kit.KitDocs.block;
import static com.ziggfreed.common.ui.kit.KitDocs.declarations;
import static com.ziggfreed.common.ui.kit.KitDocs.declares;
import static com.ziggfreed.common.ui.kit.KitDocs.document;
import static com.ziggfreed.common.ui.kit.KitDocs.leaf;
import static com.ziggfreed.common.ui.kit.KitDocs.own;
import static com.ziggfreed.common.ui.kit.KitDocs.parameter;
import static com.ziggfreed.common.ui.kit.KitDocs.property;
import static com.ziggfreed.common.ui.kit.KitDocs.size;
import static com.ziggfreed.common.ui.kit.KitDocs.style;
import static com.ziggfreed.common.ui.kit.KitDocs.template;
import static com.ziggfreed.common.ui.kit.KitDocs.type;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nonnull;
import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

/**
 * The kit's documents (plan section 2.8) keep the ids and sizes its painters and every page build on: a command
 * against an id a template lacks disconnects the player, and no server-side check sees it. Beside the ids: every
 * picture slot is the one plain {@code AssetImage #IcoTex} ({@code ItemIcon} drew blank in game; an item grid in a
 * decorative slot shows a tooltip and a rarity square), every text size is a step of {@code Common/ZigType.ui} at
 * the floor or above, every button style clicks with a sound, every layout mode is one vanilla documents use, and
 * the generated glyphs and hero textures are the sizes the documents draw them at.
 */
class ZigKitDocumentsTest {

    /** The layout modes vanilla's own documents use (server assets and the client's interface). */
    private static final Set<String> LAYOUT_MODES = Set.of("Top", "Bottom", "Left", "Right", "Center", "Middle",
            "CenterMiddle", "MiddleCenter", "Full", "TopScrolling", "BottomScrolling", "LeftCenterWrap", "LeftWrap");

    /** The templates {@code Common/ZigKit.ui} defines. */
    private static final List<String> KIT_TEMPLATES = List.of("@ZigSegment", "@ZigStat",
            "@ZigStatTwoLine", "@ZigPill",
            "@ZigProgressBar", "@ZigProgressBlock", "@ZigSectionHeader", "@ZigPicture", "@ZigDetailPage",
            "@ZigActionBar", "@ZigEmptyState", "@ZigHeroPlate", "@ZigPayMark", "@ZigTreeNode", "@ZigTreeRow",
            "@ZigTreeColumn", "@ZigTreeBoard", "@ZigMedallion", "@ZigStripCell", "@ZigStrip", "@ZigStripLadder",
            "@ZigAccentBar", "@ZigBannerPlate");

    /**
     * The glyph set ({@code Common/Glyphs/}), white on transparent, the last six the kinds of screen a
     * conversation's answer opens (Pages/ZigDialogueOptionRow.ui).
     */
    private static final List<String> GLYPHS = List.of("Pin", "PinFilled", "Lock", "ChevronRight", "ChevronDown",
            "Dot", "Star", "Blank", "Talk", "Quest", "Bag", "Board", "Book", "Trophy");

    private static final Pattern FONT_SIZE = Pattern.compile("(?:MinShrinkTextToFitFontSize|FontSize)\\s*:\\s*([^,;)]+)");
    private static final Pattern STEP = Pattern.compile("\\$ZT\\.@ZigFont([A-Za-z]+)");

    // ---- the appended templates (each a Group root named after its file, the 2.8 ids inside it) ----

    @Test
    void everyAppendedTemplateIsAGroupNamedAfterItsFile() throws IOException {
        for (String path : APPENDED) {
            String ui = document(path);
            String root = "#" + path.substring(path.indexOf('/') + 1, path.length() - ".ui".length());
            assertEquals("Group", type(ui, root), path + " is rooted at Group " + root);
            assertEquals(1, declarations(ui, root), path + " declares its root once");
            List<Integer> tops = topLevelBraces(ui);
            assertEquals(1, tops.size(), path + " has one root element and no templates of its own");
            assertTrue(ui.substring(0, tops.get(0)).trim().endsWith("Group " + root),
                    path + ": everything sits inside " + root + ", so list[i] + \" #Id\" reaches each id");
        }
    }

    @Test
    void theLedgerRowCarriesTheSeamIdsInsideOneButton() throws IOException {
        String ui = document("Pages/ZigLedgerRow.ui");
        assertEquals(56, strut(block(ui, "#Select"), "#RowStrut", "the standard row"),
                "a row with a one-line title is 56 high");
        assertNull(leaf(property(block(ui, "#ZigLedgerRow"), "Anchor"), "Width"), "a row fills its parent's width");
        assertLedgerRow(ui, 32);
        String select = block(ui, "#Select");
        assertTrue(declares(select, "#Meta"), "the standard row's second line");
        assertEquals("$ZX.@ZigLedgerTitleStyle", property(block(ui, "#Title"), "Style"));
    }

    @Test
    void theCompactRowHasTheSameIdsWithoutAMetaLine() throws IOException {
        String ui = document("Pages/ZigLedgerRowCompact.ui");
        assertEquals(44, strut(block(ui, "#Select"), "#RowStrut", "the compact row"),
                "a compact row with a one-line title is 44 high");
        assertLedgerRow(ui, 28);
        assertFalse(declares(ui, "#Meta"), "a compact row has no second line");
    }

    /**
     * The tall row (M369): the standard row with its meta line let onto a second line, for a list whose meta runs
     * long ("On now - 27 days left"). Every id the standard row declares is declared here as often, so a painter
     * treats the two alike; the title is the standard row's; {@code #Meta} is the same caption, its least
     * height doubled; and the row's least height (its strut) grows by exactly that second line, a named
     * token.
     */
    @Test
    void theTallRowIsTheStandardRowWithRoomForATwoLineMeta() throws IOException {
        assertEquals("Pages/ZigLedgerRowTall.ui", RowSize.TALL.template());
        assertTrue(RowSize.TALL.hasMeta(), "the tall row is for its meta line");
        String standard = document(RowSize.STANDARD.template());
        String ui = document(RowSize.TALL.template());

        for (String id : declaredIds(standard)) {
            if (id.equals("#ZigLedgerRow")) {
                continue;
            }
            assertEquals(declarations(standard, id), declarations(ui, id), "the tall row declares " + id
                    + " as the standard row does");
            assertEquals(type(standard, id), type(ui, id), id + " is the same element in both rows");
        }
        assertLedgerRow(ui, 32);
        assertEquals(property(block(standard, "#Title"), "Style"), property(block(ui, "#Title"), "Style"),
                "the title is the standard row's, wrapping the same way");

        String meta = property(block(ui, "#Meta"), "Style");
        assertTrue(meta != null && meta.contains("$ZX.@ZigCaptionStyle") && meta.contains("Wrap: true")
                && !meta.contains("WrapMaxLines"), "the meta is the caption, wrapping onto as many lines as it needs: "
                + meta);
        assertEquals(2 * strut(standard, "#MetaStrut", "the standard row"), strut(ui, "#MetaStrut", "the tall row"),
                "the tall row's meta always keeps room for two lines");
        assertTrue(meta.contains("VerticalAlignment: Start"),
                "a one-line meta sits under the title, not centred in its two-line box: " + meta);
        String rowAnchor = property(block(ui, "#ZigLedgerRowTall"), "Anchor");
        assertEquals("$ZK.@ZigTallRowHeight", leaf(property(block(ui, "#RowStrut"), "Anchor"), "Height"),
                "the tall row's height is a named token");
        assertEquals(leaf(property(block(standard, "#ZigLedgerRow"), "Anchor"), "Bottom"), leaf(rowAnchor, "Bottom"),
                "the gap under a row is the standard row's");
        assertNull(leaf(rowAnchor, "Width"), "a row fills its parent's width");
        assertEquals(ZigTokens.TALL_ROW_HEIGHT, RowSize.TALL.height());
    }

    /**
     * Each row size is its template: the height a list can count on is the least the template's row keeps (its
     * strut's height, the row with a one-line title), and a size says it has a meta line exactly when its template
     * declares {@code #Meta} (a painter never addresses one that is not there).
     */
    @Test
    void everyRowSizeIsItsTemplatesHeightAndMetaLine() throws IOException {
        for (RowSize rowSize : RowSize.values()) {
            String path = rowSize.template();
            assertTrue(DOCUMENTS.contains(path), path + " is a kit document, so every generic kit check covers it");
            String ui = document(path);
            assertEquals(rowSize.height(), strut(block(ui, "#Select"), "#RowStrut", path),
                    rowSize + " is " + path + "'s height with a one-line title");
            assertEquals(rowSize.hasMeta(), declares(ui, "#Meta"), rowSize + " has a meta line iff " + path
                    + " declares one");
        }
    }

    /**
     * A row's title wraps onto a second line instead of ending in "..." (M515), and the row grows to fit it, in every
     * row size. No row fixes its height: the root and its button take none, so the row is as tall as its tallest part
     * (the client's own notification row, {@code Interface/InGame/Hud/Notification.ui}, and its map player row, a
     * Button with no Height, {@code Interface/InGame/Pages/MapPagePlayerListEntry.ui}), and an invisible strut,
     * {@code #RowStrut}, holds it at its size's height, so a title that fits one line looks as it did. The title is a
     * FlexWeight label with no Height (the client's report hint, {@code Interface/InGame/Overlays/OnlinePlaySettings.ui}),
     * capped at two lines. On a row with a meta line the title sits in {@code #TitleLine}, which grows the same way
     * over its own strut, so the meta stays under the title's last line. The badge and the pin keep their places: the
     * trail is last in the row and stacks from its top, and the mark follows the title, anchored to the top of its
     * line, never centred on a taller one.
     */
    @Test
    void everyRowGrowsToFitATitleOnTwoLines() throws IOException {
        Integer titleLine = null;
        for (RowSize rowSize : RowSize.values()) {
            String path = rowSize.template();
            String ui = document(path);
            String root = "#" + path.substring(path.indexOf('/') + 1, path.length() - ".ui".length());
            String rootAnchor = property(block(ui, root), "Anchor");
            assertNull(leaf(rootAnchor, "Height"), path + ": the row fixes no height, so it grows with its title");
            assertEquals("$ZK.@ZigSpace1", leaf(rootAnchor, "Bottom"), path + ": the gap under a row stays");
            String select = block(ui, "#Select");
            assertNull(leaf(property(select, "Anchor"), "Height"), path + ": the row's button grows with it");
            strut(select, "#RowStrut", path);
            for (String part : List.of("#Body", "#Trail")) {
                if (declares(select, part)) {
                    assertFalse(declares(block(select, part), "#RowStrut"),
                            path + ": the row's strut is the button's own child, not " + part + "'s");
                }
            }

            String title = block(ui, "#Title");
            assertEquals("Label", type(ui, "#Title"));
            assertEquals("1", property(title, "FlexWeight"), path + ": the title takes the row's free width");
            assertNull(leaf(property(title, "Anchor"), "Height"),
                    path + ": the title fixes no height, so its second line grows its line");
            assertEquals("$ZX.@ZigLedgerTitleStyle", property(title, "Style"),
                    path + ": the title is the kit's two-line list title");

            String titleHost = rowSize.hasMeta() ? block(ui, "#TitleLine") : select;
            assertTrue(at(titleHost, "#Title") < at(titleHost, "#Mark"), path + ": the pin follows the title");
            String mark = property(block(ui, "#Mark"), "Anchor");
            assertNotNull(leaf(mark, "Top"), path + ": the pin is anchored to the top of the title's line");
            assertNull(leaf(mark, "Bottom"), path + ": the pin is anchored to the top, never centred");

            String trail = block(select, "#Trail");
            assertEquals("Top", property(trail, "LayoutMode"), path + ": the badge stacks from the row's top");
            assertNull(leaf(property(trail, "Anchor"), "Height"), path + ": the trail fixes no height");
            assertNotNull(leaf(property(trail, "Padding"), "Top"), path + ": the badge keeps its offset from the top");
            assertTrue(at(select, "#Trail") > at(select, rowSize.hasMeta() ? "#Body" : "#Title"),
                    path + ": the badge stays at the row's end");

            if (rowSize.hasMeta()) {
                String line = block(ui, "#TitleLine");
                assertEquals("Left", property(line, "LayoutMode"), path + ": the pin sits beside the title");
                assertNull(leaf(property(line, "Anchor"), "Height"), path + ": the title's line grows with it");
                int oneLine = strut(line, "#TitleStrut", path + "'s title line");
                assertTrue(size(leaf(mark, "Top")) + size(leaf(mark, "Height")) <= oneLine,
                        path + ": the pin fits a one-line title's line");
                if (titleLine != null) {
                    assertEquals(titleLine.intValue(), oneLine, path + ": every row's title line is the same height");
                }
                titleLine = oneLine;
                String body = block(ui, "#Body");
                assertEquals("Top", property(body, "LayoutMode"));
                assertTrue(at(body, "#TitleLine") < at(body, "#Meta"), path + ": the meta stays under the title");
            }
        }
    }

    @Test
    void aSectionIsAHeadButtonOverItsRows() throws IOException {
        String ui = document("Pages/ZigLedgerSection.ui");
        String section = block(ui, "#Section");
        assertEquals("Group", type(ui, "#Section"));
        assertEquals("Button", type(section, "#Head"));
        String head = block(section, "#Head");
        assertEquals(32, size(leaf(property(head, "Anchor"), "Height")), "the head is 32 high");
        assertStyled(head);
        assertGlyphHolder(head, "#Chevron", 16, Map.of("#Open", "ChevronDown", "#Closed", "ChevronRight"));
        assertEquals("$ZX.@ZigSectionLabelStyle", property(block(head, "#Label"), "Style"));
        assertEquals("Label", type(head, "#Count"));
        assertEquals("Group", type(section, "#Rows"));
        assertEquals("Top", property(block(section, "#Rows"), "LayoutMode"), "rows stack under the head");
        assertTrue(section.indexOf("#Head") < section.indexOf("#Rows"), "the head sits above its rows");
    }

    @Test
    void showMoreIsOneLabelledButton() throws IOException {
        String ui = document("Pages/ZigShowMoreRow.ui");
        assertEquals(32, size(leaf(property(block(ui, "#ZigShowMoreRow"), "Anchor"), "Height")));
        assertEquals("Button", type(ui, "#More"));
        assertStyled(block(ui, "#More"));
        assertEquals("Label", type(block(ui, "#More"), "#Label"));
    }

    @Test
    void aDetailBlockIsASectionHeaderOverItsLines() throws IOException {
        String ui = document("Pages/ZigDetailBlock.ui");
        String blockGroup = block(ui, "#Block");
        assertEquals("$ZW.@ZigSectionHeader", type(blockGroup, "#Head"));
        assertEquals("Group", type(blockGroup, "#Lines"));
        assertEquals("Top", property(block(blockGroup, "#Lines"), "LayoutMode"));
        assertTrue(blockGroup.indexOf("#Head") < blockGroup.indexOf("#Lines"));
    }

    @Test
    void theDetailLineKeepsItsIdsAndGainsTheKitsSlots() throws IOException {
        String ui = document("Pages/ZigDetailLine.ui");
        String root = block(ui, "#ZigDetailLine");
        assertNull(leaf(property(root, "Anchor"), "Height"), "a line grows with its words");
        assertEquals("Full", property(root, "LayoutMode"), "the select button covers the grown line");
        String padding = property(block(ui, "#LineWords"), "Padding");
        assertEquals(ZigTokens.LINE_HEIGHT, size(leaf(padding, "Top")) + size(leaf(padding, "Bottom"))
                + size(leaf(property(block(ui, "#TextStrut"), "Anchor"), "Height")), "one line of words is a line high");
        for (String words : List.of("#LineText", "#LineSub")) {
            assertNull(property(block(ui, words), "Anchor"), words + " fixes no height");
            assertFalse(property(block(ui, words), "Style").contains("WrapMaxLines"), words + " is never cut short");
        }
        assertEquals(ZigTokens.LINE_HEIGHT, size(leaf(property(block(ui, "#Count"), "Anchor"), "Height")),
                "the count is level with the first line");
        // Today's callers address these, so they stay exactly as they are.
        assertEquals("Group", type(ui, "#LineIconSlot"));
        assertEquals("ItemGrid", type(ui, "#IcoItem"));
        assertEquals("AssetImage", type(ui, "#IcoTex"));
        assertEquals("Label", type(ui, "#LineText"));
        assertTrue(property(block(ui, "#LineText"), "Style").contains("FontSize: $ZT.@ZigFontHeading"),
                "reading lines stay at the heading step");
        assertTrue(property(block(ui, "#IcoItem"), "Style") != null, "a grid with no Style draws nothing");
        // The kit's additions, all hidden so a line that sets none of them reads as before.
        assertGlyphHolder(ui, "#Tick", 20, Map.of("#Done", "Checkmark", "#Current", "Dot", "#Ahead", "Dot",
                "#Locked", "Lock"));
        assertHidden(ui, "#Tick");
        assertEquals("Label", type(ui, "#Count"));
        assertEquals(96, size(leaf(property(block(ui, "#Count"), "Anchor"), "Width")));
        assertHidden(ui, "#Count");
        assertEquals("$ZW.@ZigPill", type(ui, "#Tag"));
        assertHidden(ui, "#Tag");
        assertEquals("Button", type(ui, "#LineSelect"));
        assertHidden(ui, "#LineSelect");
        assertStyled(block(ui, "#LineSelect"));
        assertEquals("(Full: 0)", property(block(ui, "#LineSelect"), "Anchor"), "the select button covers the line");
        assertTrue(root.indexOf("#LineSelect") < root.indexOf("#LineText"),
                "the select button sits behind the line's content, which draws over it");
    }

    @Test
    void theCollectionTileIsOneButtonOnTheMemoriesTiles() throws IOException {
        String ui = document("Pages/ZigCollectionTile.ui");
        String anchor = property(block(ui, "#ZigCollectionTile"), "Anchor");
        assertEquals(196, size(leaf(anchor, "Width")));
        assertEquals(128, size(leaf(anchor, "Height")));
        assertEquals("Button", type(ui, "#Tile"));
        assertEquals("$ZS.@ZigTileStyle", property(block(ui, "#Tile"), "Style"));
        String tile = block(ui, "#Tile");
        assertPicture(tile, "#Pic", 40);
        assertEquals("$ZX.@ZigTileNameStyle", property(block(tile, "#Name"), "Style"));
        assertEquals("Label", type(tile, "#Count"));
        assertBar(tile, 6);
        assertEquals("Group", type(tile, "#Check"));
        assertHidden(tile, "#Check");
        assertTrue(property(block(tile, "#Check"), "Background").contains("Pages/Memories/Checkmark.png"),
                "the Memories tile's own green check");
        assertEquals("$ZW.@ZigPill", type(tile, "#Badge"));
        assertHidden(tile, "#Badge");
        assertHidden(tile, "#New");
        assertTrue(property(block(tile, "#New"), "Background").contains("NewMemoryIndicator.png"));
        assertEquals("$C.@CircularProgressBar", type(tile, "#Ring"));
        assertHidden(tile, "#Ring");
        assertHidden(tile, "#AccentStrip");
        assertHidden(tile, "#Scrim");
        assertEquals(4, size(leaf(property(block(tile, "#AccentStrip"), "Anchor"), "Height")));
        assertEquals(1, count(ui, "\\bButton\\s+#"), "the tile is the one button");
    }

    @Test
    void theKeepsakeTileSwapsItsLayersNotAStyle() throws IOException {
        String ui = document("Pages/ZigKeepsakeTile.ui");
        String anchor = property(block(ui, "#ZigKeepsakeTile"), "Anchor");
        assertEquals(112, size(leaf(anchor, "Width")));
        assertEquals(148, size(leaf(anchor, "Height")));
        String keep = block(ui, "#Keep");
        assertEquals("Group", type(ui, "#Keep"));
        assertEquals("$C.@DefaultTextTooltipStyle", property(keep, "TextTooltipStyle"),
                "the tooltip Java sets on #Keep draws in the game's tooltip");
        Map<String, String> layers = Map.of("#KeepEarned", "TileComplete.png", "#KeepToEarn", "TileDefault.png",
                "#KeepMissed", "TileEmpty.png");
        for (Map.Entry<String, String> layer : layers.entrySet()) {
            assertTrue(property(block(keep, layer.getKey()), "Background").contains(layer.getValue()),
                    layer.getKey() + " is the Memories " + layer.getValue());
        }
        assertPicture(keep, "#Pic", 64);
        assertHidden(keep, "#Scrim");
        assertEquals("Label", type(keep, "#Label"));
        assertEquals("Label", type(keep, "#StateLine"));
    }

    @Test
    void theItemSlotTileSwapsItsLayersAndCentresItsMystery() throws IOException {
        String ui = document("Pages/ZigItemSlotTile.ui");
        String anchor = property(block(ui, "#ZigItemSlotTile"), "Anchor");
        assertEquals(88, size(leaf(anchor, "Width")));
        assertEquals(88, size(leaf(anchor, "Height")));
        String slot = block(ui, "#Slot");
        assertEquals("Group", type(ui, "#Slot"));
        assertEquals("$C.@DefaultTextTooltipStyle", property(slot, "TextTooltipStyle"),
                "the tooltip Java sets on #Slot draws in the game's tooltip");
        Map<String, String> layers = Map.of("#SlotOwned", "TileComplete.png", "#SlotSeen", "TileDefault.png",
                "#SlotHidden", "TileEmpty.png");
        for (Map.Entry<String, String> layer : layers.entrySet()) {
            assertTrue(property(block(slot, layer.getKey()), "Background").contains(layer.getValue()),
                    layer.getKey() + " is the Memories " + layer.getValue());
        }
        assertPicture(slot, "#Pic", 64);
        assertHidden(slot, "#Scrim");
        assertHidden(slot, "#Mystery");
        assertHidden(slot, "#Check");
        assertEquals("Label", type(slot, "#Mystery"));
        assertTrue(property(block(slot, "#Check"), "Background").contains("Pages/Memories/Checkmark.png"));
    }

    /**
     * A reward card (a reward chest's page) is one of two faces on the Memories tiles, four a row in the chest page's
     * 596px: an item on its quality's slot art (a picture under the item slot) inside an {@code ItemSlotButton}, as
     * vanilla's barter card is ({@code Pages/BarterTradeRow.ui}), or anything else on the tile warmed by the kit's gold,
     * its picture, its own line and a rarity word it may name. The divider between the two runs is as wide as four
     * cards less the last gap, so it takes a row of its own
     * and lines up with the cards.
     */
    @Test
    void theRewardCardIsAnItemFaceOrAPlainFaceOnTheMemoriesTiles() throws IOException {
        String ui = document(TilePainter.REWARD_CARD_TEMPLATE);
        String anchor = property(block(ui, "#ZigRewardCard"), "Anchor");
        assertEquals(140, size(leaf(anchor, "Width")));
        assertEquals(172, size(leaf(anchor, "Height")));
        int gap = size(leaf(anchor, "Right"));
        assertTrue(4 * (140 + gap) <= 596, "four cards a row in the chest page's 596px");
        assertTrue(5 * (TilePainter.GOLD_CARD_WIDTH + gap) <= 596, "five gold cards a row in the same 596px");

        assertEquals("ItemSlotButton", type(ui, "#ItemCard"), "an item's card is the item slot's own button");
        String item = block(ui, "#ItemCard");
        String itemStyle = property(item, "Style");
        assertTrue(itemStyle != null && itemStyle.startsWith("(") && itemStyle.contains("Memories/Tiles/TileDefault.png")
                && itemStyle.contains("Hovered: (Background: (TexturePath: \"../Pages/Memories/Tiles/TileHovered.png\"")
                && itemStyle.contains("Sounds: $C.@ButtonSounds"), "the Memories tile, lit under the cursor and "
                + "clicking, as an untyped tuple like vanilla's barter card, never a typed style: " + itemStyle);
        assertHidden(ui, "#ItemCard");
        String stack = block(item, "#SlotStack");
        assertEquals(64, size(leaf(property(stack, "Anchor"), "Width")), "an item icon at its native size");
        assertEquals(64, size(leaf(property(stack, "Anchor"), "Height")));
        assertEquals("AssetImage", type(stack, "#SlotBack"), "the slot art is a picture Java names");
        assertHidden(stack, "#SlotBack");
        assertEquals("(Full: 0)", property(block(stack, "#SlotBack"), "Anchor"));
        assertEquals("ItemSlot", type(stack, "#Slot"));
        assertTrue(stack.indexOf("#SlotBack") < stack.indexOf("#Slot "), "the slot art draws under the item");
        String slot = block(stack, "#Slot");
        assertEquals("false", property(slot, "ShowQualityBackground"),
                "the slot art is the quality the card shows, never a second one the client draws");
        assertEquals("(Full: 0)", property(slot, "Anchor"));
        assertEquals("Label", type(item, "#ItemName"));
        assertEquals("Label", type(item, "#Rarity"));
        assertHidden(item, "#Rarity");

        assertEquals("Button", type(ui, "#PlainCard"));
        String plain = block(ui, "#PlainCard");
        assertEquals("$ZS.@ZigTileWarmStyle", property(plain, "Style"), "what is not an item sits on the warm plate");
        assertHidden(ui, "#PlainCard");
        assertEquals("$C.@DefaultTextTooltipStyle", property(plain, "TextTooltipStyle"),
                "the tooltip Java sets on #PlainCard draws in the game's tooltip");
        assertPicture(plain, "#Pic", 64);
        assertEquals("Label", type(plain, "#PlainName"), "the reward's own line, which carries its amount");
        assertEquals("Label", type(plain, "#PlainRarity"), "the rarity a rare roll names");
        assertHidden(plain, "#PlainRarity");
        assertFalse(declares(plain, "#Amount"), "no amount of its own, so no number shows twice");
        assertEquals(1, count(ui, "\\bButton\\s+#"), "the plain face is the card's one Button");
        assertEquals(1, count(ui, "\\bItemSlotButton\\s+#"), "the item face is the card's one ItemSlotButton");

        String warm = style(document("Common/ZigStyles.ui"), "@ZigTileWarmStyle");
        assertTrue(warm.contains("Memories/Tiles/TileDefault.png") && warm.contains("Memories/Tiles/TileHovered.png")
                && warm.contains("Color: $ZK.@ZigAccent") && warm.contains("Sounds: $C.@"),
                "the warm plate is the Memories tiles tinted gold, lit under the cursor, with a sound: " + warm);

        String divider = document(TilePainter.REWARD_DIVIDER_TEMPLATE);
        String row = property(block(divider, "#ZigRewardDivider"), "Anchor");
        assertEquals(4 * (140 + gap) - gap, size(leaf(row, "Width")), "as wide as four cards less the last gap");
        assertEquals(gap, size(leaf(row, "Right")), "the cards' own gap, so it lines up with them");
        String rule = block(divider, "#DividerRule");
        assertEquals("(Color: $ZK.@ZigDivider)", property(rule, "Background"), "the kit's divider");
        assertEquals(1, size(leaf(property(rule, "Anchor"), "Height")), "1px");
    }

    @Test
    void theStatTileHoldsAFigureANameAndTwoLines() throws IOException {
        String ui = document("Pages/ZigStatTile.ui");
        String anchor = property(block(ui, "#ZigStatTile"), "Anchor");
        assertEquals(216, size(leaf(anchor, "Width")));
        assertEquals(128, size(leaf(anchor, "Height")));
        String tile = block(ui, "#StatTile");
        assertPicture(tile, "#Pic", 40);
        assertEquals("$ZX.@ZigFigureStyle", property(block(tile, "#Figure"), "Style"));
        assertTrue(property(block(tile, "#Name"), "Style").contains("WrapMaxLines: 2"), "the name takes two lines");
        assertEquals("Label", type(tile, "#Caption"));
        assertEquals("Label", type(tile, "#Server"));
        assertHidden(tile, "#Server");
    }

    @Test
    void theSegmentDocumentIsTheKitsSegment() throws IOException {
        String ui = document("Pages/ZigSegment.ui");
        assertEquals("$ZW.@ZigSegment", type(ui, "#Seg"));
        String segment = template(document("Common/ZigKit.ui"), "@ZigSegment");
        assertTrue(segment.startsWith("{") && document("Common/ZigKit.ui").contains("@ZigSegment = Button {"),
                "a segment is a Button with an inner #Label, never a TextButton");
        String anchor = property(segment, "Anchor");
        assertEquals("@Width", leaf(anchor, "Width"), "an instance may set the segment's width");
        assertEquals(132, size(parameter(segment, "Width")), "132 wide unless the instance says");
        assertNull(leaf(anchor, "Height"), "a segment grows with its words");
        assertEquals("@Least", leaf(property(block(segment, "#SegStrut"), "Anchor"), "Height"), "from a least height");
        assertEquals(32, size(parameter(segment, "Least")), "32 unless the instance says");
        assertNull(property(block(segment, "#Label"), "Anchor"), "the label fixes no height");
        assertEquals("$ZS.@ZigSegmentStyle", property(segment, "Style"));
        assertEquals("$ZX.@ZigChoiceLabelStyle", property(block(segment, "#Label"), "Style"));
        assertMark(segment, "#Check", 16, "Checkmark");
        assertMark(segment, "#Lock", 16, "Lock");
        assertMark(segment, "#Dot", 8, "Dot");
        String root = property(block(ui, "#ZigSegment"), "Anchor");
        assertEquals(SegmentPainter.WIDTH, size(leaf(root, "Width")));
        assertNull(parameter(block(ui, "#Seg"), "Width"), "the usual segment keeps the template's width");
        assertEquals(SegmentPainter.WIDTH, size(parameter(segment, "Width")), "the painter counts the template's width");
        assertNull(leaf(root, "Height"), "its root grows with it");
        assertEquals(SegmentPainter.GAP, size(leaf(root, "Right")));
    }

    /** The two-line segment is the same segment, wider and higher, its root as wide and growing with it. */
    @Test
    void theTwoLineSegmentIsTheKitsSegmentWithMoreAir() throws IOException {
        String ui = document(SegmentPainter.TEMPLATE_TWO_LINE);
        assertEquals("$ZW.@ZigSegment", type(ui, "#Seg"));
        String root = property(block(ui, "#ZigSegmentTwoLine"), "Anchor");
        assertEquals(size(parameter(block(ui, "#Seg"), "Width")), size(leaf(root, "Width")));
        assertEquals(44, size(parameter(block(ui, "#Seg"), "Least")));
        assertNull(leaf(root, "Height"), "its root grows with it");
    }

    /**
     * The narrow segment is the kit's segment at {@link SegmentPainter#NARROW_WIDTH}, its root as wide with the same gap,
     * so a row that counts in {@link SegmentPainter#fits} and the narrow width holds what it counted.
     */
    @Test
    void theNarrowSegmentIsTheKitsSegmentAtItsOwnWidth() throws IOException {
        String ui = document(SegmentPainter.TEMPLATE_NARROW);
        assertEquals("$ZW.@ZigSegment", type(ui, "#Seg"));
        assertEquals(SegmentPainter.NARROW_WIDTH, size(parameter(block(ui, "#Seg"), "Width")));
        String root = property(block(ui, "#ZigSegmentNarrow"), "Anchor");
        assertEquals(SegmentPainter.NARROW_WIDTH, size(leaf(root, "Width")));
        assertNull(leaf(root, "Height"), "its root grows with it");
        assertEquals(SegmentPainter.GAP, size(leaf(root, "Right")));
        assertTrue(SegmentPainter.NARROW_WIDTH < SegmentPainter.WIDTH, "narrower than the usual segment");
    }

    /**
     * A tile's name is never cut (a skill's name in any language, or one an owner wrote): the shared tile head's name
     * wraps with no line cap, alone on its line, and neither it, the tiles that hold it nor the side-headed run around
     * them fixes a height, each keeping its least height in a strut.
     */
    @Test
    void aTileGrowsWithItsName() throws IOException {
        String head = template(document("Common/ZigKit.ui"), "@ZigTileHead");
        String name = block(head, "#Name");
        assertTrue(property(name, "Style").contains("Wrap: true"), "the name wraps");
        assertFalse(property(name, "Style").contains("WrapMaxLines"), "with no line cap");
        assertNull(property(name, "Anchor"), "and no height or width of its own");
        assertFalse(block(head, "#LevelLine").contains("#Name"), "the number is on the line under the name");
        Map<String, String> struts = Map.of(TilePainter.TRACK_TEMPLATE, "#TileStrut",
                TilePainter.TRACK_COMPACT_TEMPLATE, "#TileStrut", StepTilePainter.TEMPLATE, "#TileStrut",
                TilePainter.SECTION_SIDE_TEMPLATE, "#RunStrut");
        for (Map.Entry<String, String> entry : struts.entrySet()) {
            String path = entry.getKey();
            String ui = document(path);
            String root = "#" + path.substring(path.indexOf('/') + 1, path.length() - ".ui".length());
            assertNull(leaf(property(block(ui, root), "Anchor"), "Height"), path + " fixes no height");
            strut(ui, entry.getValue(), path);
            if (!path.equals(TilePainter.SECTION_SIDE_TEMPLATE)) {
                assertEquals("$ZW.@ZigTileHead", type(ui, "#TileHead"), path + " takes the shared head");
            }
        }
    }

    @Test
    void theViewTabIsAPictureALabelAndAGoldBar() throws IOException {
        String ui = document("Pages/ZigViewTab.ui");
        String root = block(ui, "#ZigViewTab");
        assertEquals("Top", property(root, "LayoutMode"), "the tab over its bar");
        assertEquals(ViewTabPainter.WIDTH, size(leaf(property(root, "Anchor"), "Width")));
        assertEquals(ViewTabPainter.HEIGHT, size(leaf(property(root, "Anchor"), "Height")));
        assertEquals("Button", type(ui, "#Tab"), "a tab is a Button with an inner #Label, never a TextButton");
        String tab = block(ui, "#Tab");
        assertEquals("$ZS.@ZigViewTabStyle", property(tab, "Style"));
        assertEquals(ViewTabPainter.HEIGHT - ViewTabPainter.BAR, size(leaf(property(tab, "Anchor"), "Height")));
        assertEquals(ViewTabPainter.BAR, size(leaf(property(tab, "Anchor"), "Top")),
                "the tab's top margin takes the hidden bar's place, so the tab stands on the rule under the strip");
        assertEquals("$ZW.@ZigPicture", type(ui, "#Pic"), "the picture is the kit's plain slot");
        assertEquals("$ZK.@ZigPicLine", parameter(block(ui, "#Pic"), "Size"), "a 28px picture, as the rail's");
        assertEquals("$ZS.@ZigViewTabLabelStyle", property(block(ui, "#Label"), "Style"));
        String bar = block(ui, "#Bar");
        assertEquals(ViewTabPainter.BAR, size(leaf(property(bar, "Anchor"), "Height")));
        assertEquals("$ZK.@ZigAccent", leaf(property(bar, "Background"), "Color"), "the rail's gold");
        assertEquals("false", property(bar, "Visible"), "only the chosen tab shows its bar");
    }

    /**
     * A tier card is ONE button (R1180): its painter's numbers are its template's, the whole card is the one Button,
     * which carries the game's tooltip style for the pay line, its pay grid wraps two pay slots a row in two rows, and
     * its mark is the kit's pay mark, whose four diamonds each declare the tintable patch the painter pushes a colour
     * onto (a push onto an unset Background disconnects the player).
     */
    @Test
    void theTierCardIsOneButtonAndItsMarkFourTintableDiamonds() throws IOException {
        String ui = document(TierCardPainter.TEMPLATE);
        String anchor = property(block(ui, "#ZigTierCard"), "Anchor");
        assertEquals(TierCardPainter.WIDTH, size(leaf(anchor, "Width")));
        assertEquals(TierCardPainter.HEIGHT, size(leaf(anchor, "Height")));
        assertEquals(TierCardPainter.GAP, size(leaf(anchor, "Right")));
        assertEquals(1, count(ui, "\\bButton\\s+#"), "the whole card is one button");
        assertEquals("Button", type(ui, "#Card"));
        String card = block(ui, "#Card");
        assertEquals("$ZS.@ZigTierCardStyle", property(card, "Style"));
        assertEquals("$C.@DefaultTextTooltipStyle", property(card, "TextTooltipStyle"),
                "the pay line Java sets on #Card draws in the game's tooltip");
        assertTrue(property(block(card, "#Title"), "MaskTexturePath") != null, "the title is under the gold gradient");
        String grid = block(card, "#PayGrid");
        assertEquals("LeftCenterWrap", property(grid, "LayoutMode"));
        String slot = property(block(document(TilePainter.ITEM_SLOT_TEMPLATE), "#ZigItemSlotTile"), "Anchor");
        int step = size(leaf(slot, "Width")) + size(leaf(slot, "Right"));
        assertTrue(2 * step <= TierCardPainter.WIDTH - 2 * size(leaf(property(card, "Padding"), "Horizontal")),
                "two pay slots a row fit the card");
        assertEquals(TierCardPainter.PAYS_SHOWN / 2 * (size(leaf(slot, "Height")) + size(leaf(slot, "Bottom"))),
                size(leaf(property(grid, "Anchor"), "Height")), "the grid holds the slots a card shows, two rows");
        assertEquals("$ZW.@ZigPayMark", type(card, "#Mark"));
        assertHidden(card, "#Mark");
        assertHidden(card, "#LockBlock");

        assertEquals("$ZW.@ZigPayMark", type(document(PayMarkPainter.TEMPLATE), "#PayMark"));
        String mark = template(document("Common/ZigKit.ui"), "@ZigPayMark");
        assertEquals(PayMarkPainter.HEIGHT, size(leaf(property(mark, "Anchor"), "Height")));
        for (int i = 0; i < PayMark.PIPS; i++) {
            assertTintable("#Pip" + i, property(block(mark, "#Pip" + i), "Background"), "BulletIcon");
        }
    }

    @Test
    void thePillDocumentIsTheKitsPill() throws IOException {
        String ui = document("Pages/ZigPill.ui");
        assertEquals("$ZW.@ZigPill", type(ui, "#Pill"));
        String pill = template(document("Common/ZigKit.ui"), "@ZigPill");
        assertEquals(24, size(leaf(property(pill, "Anchor"), "Height")), "a pill is 24 high");
        assertNull(leaf(property(pill, "Anchor"), "Width"), "a pill is as wide as its words");
        assertEquals("(Color: $ZK.@ZigSurfaceScrim)", property(pill, "Background"));
        assertGlyph(pill, "#Dot", 8, "Dot");
        assertEquals("$ZS.@ZigStateStyle", property(block(pill, "#Label"), "Style"), "a pill's word is a state word");
    }

    // ---- the kit's own templates (Common/ZigKit.ui) ----

    @Test
    void theKitDefinesEveryTemplate() throws IOException {
        String kit = document("Common/ZigKit.ui");
        for (String name : KIT_TEMPLATES) {
            template(kit, name);
        }
    }

    @Test
    void thePictureIsOnePlainAssetImage() throws IOException {
        String picture = template(document("Common/ZigKit.ui"), "@ZigPicture");
        assertEquals("AssetImage", type(picture, "#IcoTex"));
        String image = block(picture, "#IcoTex");
        assertEquals("\"UI/Custom/Common/Glyphs/Blank.png\"", property(image, "FallbackTexturePath"),
                "an unknown picture draws nothing, not a red X");
        assertEquals("false", property(image, "Visible"), "a slot nothing painted shows nothing");
        assertFalse(picture.contains("ItemGrid") || picture.contains("ItemIcon"));
    }

    @Test
    void theStatAndTheSectionHeaderKeepTheirIds() throws IOException {
        String kit = document("Common/ZigKit.ui");
        String stat = template(kit, "@ZigStat");
        assertEquals(150, size(leaf(property(stat, "Anchor"), "Width")));
        assertEquals(60, size(leaf(property(stat, "Anchor"), "Height")));
        assertTrue(property(block(stat, "#Value"), "Style").contains("$ZX.@ZigFigureStyle"));
        assertTrue(property(block(stat, "#Label"), "Style").contains("$ZX.@ZigCaptionStyle"));

        String header = template(kit, "@ZigSectionHeader");
        assertEquals(32, size(leaf(property(header, "Anchor"), "Height")));
        assertEquals("Label", type(header, "#HeadLabel"));
        assertEquals("$ZX.@ZigSectionLabelStyle", property(block(header, "#HeadLabel"), "Style"));
        assertTrue(property(block(header, "#Meta"), "Style").contains("$ZX.@ZigCaptionStyle"));
        assertEquals("Button", type(header, "#Link"));
        assertHidden(header, "#Link");
        assertEquals("Label", type(block(header, "#Link"), "#Label"));
        assertEquals(1, declarations(header, "#Label"),
                "the link's label is the header's only #Label, so \"#Head #Label\" matches one element");
        assertEquals("(Color: $ZK.@ZigDivider)", property(block(header, "#Rule"), "Background"), "a divider rule");
        assertEquals(1, size(leaf(property(block(header, "#Rule"), "Anchor"), "Height")), "1px");
    }

    @Test
    void theProgressBarAndBlockComposeVanillasBar() throws IOException {
        String kit = document("Common/ZigKit.ui");
        String bar = template(kit, "@ZigProgressBar");
        assertNotNull(parameter(bar, "Height"), "the bar's height is a parameter (4, 6 or 8)");
        assertEquals("\"../Common/ProgressBar.png\"", property(bar, "Background"));
        assertEquals("ProgressBar", type(bar, "#Bar"));
        assertEquals("\"../Common/ProgressBarFill.png\"", property(block(bar, "#Bar"), "BarTexturePath"));

        String progress = template(kit, "@ZigProgressBlock");
        assertEquals("@ZigProgressBar", type(progress, "#BarTrack"));
        assertEquals(8, size(parameter(block(progress, "#BarTrack"), "Height")), "the page's bar is 8 high");
        assertTrue(property(block(progress, "#Count"), "Style").contains("RenderBold: true"));
        assertTrue(property(block(progress, "#Percent"), "Style").contains("$ZX.@ZigCaptionStyle"));
    }

    @Test
    void theDetailPageAndItsActionBarKeepTheirIds() throws IOException {
        String kit = document("Common/ZigKit.ui");
        String page = template(kit, "@ZigDetailPage");
        String header = block(page, "#DHeader");
        assertEquals("@ZigPicture", type(header, "#DPic"));
        assertEquals(48, size(parameter(block(header, "#DPic"), "Size")));
        assertTrue(property(block(header, "#DTitle"), "Style").contains("$ZX.@ZigTitleStyle"));
        assertEquals("Label", type(header, "#DMeta"));
        assertTrue(property(block(header, "#DSubMeta"), "Style").contains("$ZK.@ZigInkFaint"));
        assertEquals("Left", property(block(header, "#DBadges"), "LayoutMode"));
        assertEquals("Button", type(header, "#DToggle"));
        assertHidden(header, "#DToggle");
        assertEquals("Label", type(block(header, "#DToggle"), "#Label"));
        assertEquals("@ZigProgressBlock", type(page, "#DProgress"));
        assertEquals("$ZX.@ZigLeadStyle", property(block(page, "#DLead"), "Style"));
        assertEquals("TopScrolling", property(block(page, "#DBlocks"), "LayoutMode"));
        assertEquals("@ZigActionBar", type(page, "#DActions"));
        assertTrue(page.indexOf("#DHeader") < page.indexOf("#DProgress") && page.indexOf("#DProgress")
                < page.indexOf("#DLead") && page.indexOf("#DLead") < page.indexOf("#DBlocks")
                && page.indexOf("#DBlocks") < page.indexOf("#DActions"), "header, progress, lead, blocks, actions");

        String bar = template(kit, "@ZigActionBar");
        assertNull(leaf(property(bar, "Anchor"), "Height"), "the action bar grows with its hint");
        String rule = property(block(bar, "#ActionRule"), "Anchor");
        assertEquals(44, size(leaf(rule, "Height")) + size(leaf(rule, "Bottom")) + strut(bar, "#ActionStrut",
                "the action bar"), "the action bar is 44 high with a hint of up to two lines");
        assertTrue(bar.indexOf("#ActionRule") < bar.indexOf("#Hint"), "a rule above");
        String hint = property(block(bar, "#Hint"), "Style");
        assertTrue(hint.contains("Wrap: true") && !hint.contains("WrapMaxLines"), "a hint is never cut short");
        Map<String, Integer> widths = new LinkedHashMap<>();
        widths.put("#Danger", 120);
        widths.put("#Secondary", 140);
        widths.put("#Primary", 160);
        int last = -1;
        for (Map.Entry<String, Integer> button : widths.entrySet()) {
            String b = block(bar, button.getKey());
            assertEquals("Button", type(bar, button.getKey()));
            assertEquals(button.getValue(), size(leaf(property(b, "Anchor"), "Width")), button.getKey());
            assertEquals(40, size(leaf(property(b, "Anchor"), "Height")), button.getKey() + " is 40 high");
            assertEquals(0, size(leaf(property(b, "Anchor"), "Top")), button.getKey() + " stays level with the hint's "
                    + "first line");
            assertEquals("Label", type(b, "#Label"));
            assertEquals("$ZX.@ZigButtonLabelStyle", property(block(b, "#Label"), "Style"));
            assertHidden(bar, button.getKey());
            assertTrue(bar.indexOf(button.getKey() + " {") > last, "Danger, then Secondary, then Primary");
            last = bar.indexOf(button.getKey() + " {");
        }
        assertEquals("$ZS.@ZigButtonDangerStyle", property(block(bar, "#Danger"), "Style"));
        assertEquals("$ZS.@ZigButtonSecondaryStyle", property(block(bar, "#Secondary"), "Style"));
        assertEquals("$ZS.@ZigButtonPrimaryStyle", property(block(bar, "#Primary"), "Style"));
    }

    @Test
    void theEmptyStateCentresAPictureATitleALineAndAnAction() throws IOException {
        String empty = template(document("Common/ZigKit.ui"), "@ZigEmptyState");
        assertEquals("MiddleCenter", property(empty, "LayoutMode"));
        assertEquals("@ZigPicture", type(empty, "#EPic"));
        assertEquals(64, size(parameter(block(empty, "#EPic"), "Size")));
        assertTrue(property(block(empty, "#ETitle"), "Style").contains("$ZX.@ZigSubtitleStyle"));
        assertEquals(440, size(leaf(property(block(empty, "#ELine"), "Anchor"), "MaxWidth")));
        assertTrue(property(block(empty, "#ELine"), "Style").contains("Wrap: true"));
        assertEquals("Button", type(empty, "#EAction"));
        assertHidden(empty, "#EAction");
        assertEquals("Label", type(block(empty, "#EAction"), "#Label"));
    }

    @Test
    void theHeroPlateStacksArtFadeTextAndAccent() throws IOException {
        String hero = template(document("Common/ZigKit.ui"), "@ZigHeroPlate");
        assertEquals(962, size(leaf(property(hero, "Anchor"), "Width")));
        assertEquals(240, size(leaf(property(hero, "Anchor"), "Height")));
        assertEquals("Full", property(hero, "LayoutMode"), "its children stack, each placed by its own anchor");
        assertEquals("AssetImage", type(hero, "#HeroArt"));
        assertEquals("\"UI/Custom/Common/ZigHeroPlate.png\"", property(block(hero, "#HeroArt"), "FallbackTexturePath"),
                "no art draws the plate");
        String fade = property(block(hero, "#HeroFade"), "Anchor");
        assertEquals(140, size(leaf(fade, "Height")));
        assertEquals(0, size(leaf(fade, "Bottom")), "the fade sits on the plate's bottom edge");
        assertEquals("\"../Common/ZigHeroFade.png\"", property(block(hero, "#HeroFade"), "Background"));
        assertEquals("@ZigPicture", type(hero, "#HeroPic"));
        assertEquals(64, size(parameter(block(hero, "#HeroPic"), "Size")));
        assertHidden(hero, "#HeroPic");
        String text = property(block(hero, "#HeroText"), "Anchor");
        assertEquals(28, size(leaf(text, "Left")));
        assertEquals(24, size(leaf(text, "Bottom")));
        assertEquals("@ZigPill", type(hero, "#HeroChip"));
        assertEquals("$ZX.@ZigHeroTitleStyle", property(block(hero, "#HeroTitle"), "Style"));
        assertEquals("Label", type(hero, "#HeroDates"));
        assertEquals(4, size(leaf(property(block(hero, "#HeroAccent"), "Anchor"), "Height")));
        assertTrue(hero.indexOf("#HeroArt") < hero.indexOf("#HeroFade") && hero.indexOf("#HeroFade")
                < hero.indexOf("#HeroText"), "art, then the fade over it, then the words over both");
        // The composed hero's two tintable layers, over the plate and under the picture.
        Map<String, String> layers = Map.of("#HeroGradient", "Kit/HeroGradient.png", "#HeroGlow", "Kit/HeroGlow.png");
        for (Map.Entry<String, String> layer : layers.entrySet()) {
            String block = block(hero, layer.getKey());
            assertEquals("Group", type(hero, layer.getKey()));
            assertEquals("false", property(block, "Visible"), layer.getKey() + " ships hidden");
            assertTintable(layer.getKey(), property(block, "Background"),
                    layer.getValue().substring("Kit/".length(), layer.getValue().length() - ".png".length()));
            assertTrue(property(block, "Background").contains("\"../Common/" + layer.getValue() + "\""),
                    layer.getKey() + " draws " + layer.getValue());
            assertTrue(hero.indexOf("#HeroArt") < hero.indexOf(layer.getKey())
                    && hero.indexOf(layer.getKey()) < hero.indexOf("#HeroPic"), layer.getKey()
                    + " lies over the plate and under the picture");
        }
        String gradient = property(block(hero, "#HeroGradient"), "Anchor");
        assertEquals(962, size(leaf(gradient, "Width")), "the gradient spans the plate");
        assertEquals(240, size(leaf(gradient, "Height")), "the gradient spans the plate");
    }

    @Test
    void theHeroPlateDrawsItsOwnPlateAndHostsTheComposedItemsUnderTheFade() throws IOException {
        String hero = template(document("Common/ZigKit.ui"), "@ZigHeroPlate");
        assertEquals("\"../Common/ZigHeroPlate.png\"", property(hero, "Background"),
                "the plate is the hero's own background: an AssetImage with no path drew nothing in game (spike SP14)");
        assertHidden(hero, "#HeroArt");
        assertEquals("Group", type(hero, "#HeroItems"));
        String items = block(hero, "#HeroItems");
        assertEquals("Full", property(items, "LayoutMode"), "each composed item is placed by its own anchor");
        String anchor = property(items, "Anchor");
        assertEquals(962, size(leaf(anchor, "Width")), "the items' host spans the plate");
        assertEquals(240, size(leaf(anchor, "Height")), "the items' host spans the plate");
        assertTrue(hero.indexOf("#HeroGlow") < hero.indexOf("#HeroItems")
                && hero.indexOf("#HeroItems") < hero.indexOf("#HeroFade"), "the items lie over the glow, under the fade");
    }

    /**
     * The hero's words: the chip, the name, the dates line and, under it, a second line a page shows for what the
     * dates line cannot also hold (the Almanac's next run of a season that comes round monthly or weekly). Each line
     * is one line, so the box holds them all exactly, a flexing first child takes the room a hidden line leaves (the
     * words stay on the plate's bottom edge either way), and every line sits on the fade.
     */
    @Test
    void theHeroWordsHoldASecondDatesLineAndStayOnTheFade() throws IOException {
        String hero = template(document("Common/ZigKit.ui"), "@ZigHeroPlate");
        String text = block(hero, "#HeroText");
        assertEquals("Top", property(text, "LayoutMode"));
        assertEquals("Label", type(text, "#HeroNext"));
        assertHidden(text, "#HeroNext");
        assertOneLine(property(block(text, "#HeroNext"), "Style"), "$ZX.@ZigBodyStyle");
        assertTrue(text.indexOf("#HeroDates") < text.indexOf("#HeroNext"), "the second line reads under the dates");

        assertEquals("Group", type(text, "#HeroTextSpace"));
        assertEquals("1", property(block(text, "#HeroTextSpace"), "FlexWeight"));
        assertTrue(text.indexOf("#HeroTextSpace") < text.indexOf("#HeroChipRow"), "it comes first, above the chip");

        String chipRow = property(block(text, "#HeroChipRow"), "Anchor");
        int lines = size(leaf(chipRow, "Height")) + size(leaf(chipRow, "Bottom"))
                + size(leaf(property(block(text, "#HeroTitle"), "Anchor"), "Height"))
                + size(leaf(property(block(text, "#HeroDates"), "Anchor"), "Height"))
                + size(leaf(property(block(text, "#HeroNext"), "Anchor"), "Height"));
        String box = property(text, "Anchor");
        assertEquals(lines, size(leaf(box, "Height")), "the box holds the chip and three lines exactly");
        int fade = size(leaf(property(block(hero, "#HeroFade"), "Anchor"), "Height"));
        assertTrue(size(leaf(box, "Bottom")) + size(leaf(box, "Height")) <= fade, "every line sits on the fade");
    }

    /**
     * The banner plate is the size its painter places pictures on and keeps every id it spells, each figure the kit's
     * stat and its badge the kit's pill; the accent bar's fill carries a Background the painter recolours and an anchor
     * held between the bar's top and bottom, so its whole-Anchor width push never loses its height.
     */
    @Test
    void theBannerPlateAndTheAccentBarKeepTheirIdsAndSizes() throws IOException {
        String kit = document("Common/ZigKit.ui");
        String banner = template(kit, "@ZigBannerPlate");
        String anchor = property(banner, "Anchor");
        assertEquals(BannerPainter.WIDTH, size(leaf(anchor, "Width")), "the plate's width is the painter's");
        assertEquals(BannerPainter.HEIGHT, size(leaf(anchor, "Height")), "the plate's height is the painter's");
        assertNotNull(property(banner, "Background"), "the plate's own fill, which the painter recolours");
        for (String id : List.of("#BannerArt", "#BannerSky", "#BannerGlow", "#BannerItems", "#BannerBack",
                "#BannerFrame", "#BannerPic", "#BannerName", "#BannerLine", "#BannerBar", "#BannerBadge")) {
            assertEquals(1, declarations(banner, id), id);
        }
        for (int i = 0; i < BannerPainter.MAX_FIGURES; i++) {
            assertEquals("@ZigStat", type(banner, "#BannerFigure" + i), "figure " + i + " is the kit's stat");
        }
        assertEquals("@ZigPill", type(banner, "#BannerBadge"));
        String figures = property(block(banner, "#BannerFigures"), "Anchor");
        assertEquals(BannerPainter.FIGURES_TOP, size(leaf(figures, "Top")), "the figures' top the painter keeps");
        assertEquals(BannerPainter.FIGURE_HEIGHT, size(leaf(figures, "Height")), "the figures' height it keeps");
        assertEquals(BannerPainter.MAX_FIGURES * BannerPainter.FIGURE_WIDTH, size(leaf(figures, "Width")),
                "room for every figure until the painter sizes it to those shown");
        assertEquals(BannerPainter.FIGURE_WIDTH, size(leaf(property(template(kit, "@ZigStat"), "Anchor"), "Width")),
                "a figure is one kit stat wide");
        assertEquals("$C.@DefaultTextTooltipStyle", property(block(banner, "#BannerBack"), "TextTooltipStyle"));
        String bar = template(kit, "@ZigAccentBar");
        String fill = block(bar, "#Fill");
        assertNotNull(property(fill, "Background"), "a tint lands only on an element with a Background");
        String fillAnchor = property(fill, "Anchor");
        assertEquals(0, size(leaf(fillAnchor, "Top")));
        assertEquals(0, size(leaf(fillAnchor, "Bottom")), "held between the bar's top and bottom");
        assertNotNull(property(bar, "Background"), "the unlit line under the fill");
    }

    @Test
    void everyButtonAPainterGivesATooltipCarriesTheTooltipStyle() throws IOException {
        // A TooltipText with no TextTooltipStyle draws nothing, so the toggle and the action buttons carry vanilla's.
        String kit = document("Common/ZigKit.ui");
        assertEquals("$C.@DefaultTextTooltipStyle",
                property(block(template(kit, "@ZigDetailPage"), "#DToggle"), "TextTooltipStyle"), "#DToggle");
        String bar = template(kit, "@ZigActionBar");
        for (String button : List.of("#Danger", "#Secondary", "#Primary")) {
            assertEquals("$C.@DefaultTextTooltipStyle", property(block(bar, button), "TextTooltipStyle"), button);
        }
        assertEquals("$C.@DefaultTextTooltipStyle",
                property(block(document("Pages/ZigDetailLine.ui"), "#LineIconSlot"), "TextTooltipStyle"),
                "a detail line's picture carries a reward's own words on hover");
        assertEquals("$C.@DefaultTextTooltipStyle",
                property(block(template(kit, "@ZigSectionHeader"), "#HeadLabel"), "TextTooltipStyle"),
                "a section heading cut short reads whole on hover");
        assertEquals("$C.@DefaultTextTooltipStyle",
                property(block(document(TilePainter.SECTION_SIDE_TEMPLATE), "#HeadLabel"), "TextTooltipStyle"),
                "a side heading cut short reads whole on hover");
    }

    // ---- rules across every kit document ----

    @Test
    void everyPictureSlotIsAPlainAssetImage() throws IOException {
        for (String path : DOCUMENTS) {
            String ui = document(path);
            assertFalse(Pattern.compile("\\bItemIcon\\b").matcher(ui).find(), path + ": an ItemIcon draws blank in game");
            if (!path.equals("Pages/ZigDetailLine.ui")) {
                assertFalse(ui.contains("ItemGrid"), path + ": a decorative picture shows no tooltip and no rarity square");
            }
            Matcher instance = Pattern.compile("(\\$ZW\\.)?@ZigPicture\\s+(#[A-Za-z0-9]+)\\s*\\{").matcher(ui);
            while (instance.find()) {
                assertNotNull(parameter(block(ui, instance.group(2)), "Size"), path + " " + instance.group(2)
                        + " names its rung");
            }
        }
    }

    @Test
    void everyTextSizeIsATypeScaleStepAtTheFloorOrAbove() throws IOException {
        Map<String, Integer> steps = new LinkedHashMap<>();
        Matcher step = Pattern.compile("(?m)^@ZigFont([A-Za-z]+)\\s*=\\s*(\\d+)\\s*;").matcher(document("Common/ZigType.ui"));
        while (step.find()) {
            steps.put(step.group(1), Integer.parseInt(step.group(2)));
        }
        List<String> bad = new ArrayList<>();
        for (String path : DOCUMENTS) {
            Matcher size = FONT_SIZE.matcher(document(path));
            while (size.find()) {
                Matcher named = STEP.matcher(size.group(1).trim());
                if (!named.matches() || !steps.containsKey(named.group(1)) || steps.get(named.group(1)) < 13) {
                    bad.add(path + ": " + size.group());
                }
            }
        }
        assertTrue(bad.isEmpty(), "every size is a Common/ZigType.ui step of 13 or more (never a number, never "
                + "Micro): " + bad);
    }

    @Test
    void everyButtonStyleClicksWithASound() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String path : DOCUMENTS) {
            String ui = document(path);
            Matcher buttonStyle = Pattern.compile("(?m)^(@[A-Za-z0-9]+)\\s*=\\s*ButtonStyle\\(").matcher(ui);
            while (buttonStyle.find()) {
                if (!style(ui, buttonStyle.group(1)).contains("Sounds:")) {
                    bad.add(path + " " + buttonStyle.group(1));
                }
            }
            Matcher button = Pattern.compile("\\bButton\\s+(#[A-Za-z0-9]+)\\s*\\{").matcher(ui);
            while (button.find()) {
                String style = property(block(ui, button.group(1)), "Style");
                if (style == null || !style.startsWith("$ZS.@") && !style.startsWith("@")) {
                    bad.add(path + " " + button.group(1) + " (Style: " + style + ")");
                }
            }
        }
        assertTrue(bad.isEmpty(), "every custom button style carries Sounds and every button takes a named one, or it "
                + "clicks silently: " + bad);
        assertFalse(String.join("", documents()).contains("TextButton"), "a labelled button is a Button + #Label");
    }

    @Test
    void everyLayoutModeIsOneVanillaUses() throws IOException {
        for (String path : DOCUMENTS) {
            Matcher mode = Pattern.compile("LayoutMode\\s*:\\s*([A-Za-z]+)").matcher(document(path));
            while (mode.find()) {
                assertTrue(LAYOUT_MODES.contains(mode.group(1)), path + ": LayoutMode " + mode.group(1));
            }
        }
    }

    @Test
    void noLabelInTheKitCarriesATooltip() throws IOException {
        for (String path : DOCUMENTS) {
            String ui = document(path);
            Matcher label = Pattern.compile("\\bLabel\\s+(#[A-Za-z0-9]+)\\s*\\{").matcher(ui);
            while (label.find()) {
                assertNull(property(block(ui, label.group(1)), "TooltipText"),
                        path + " " + label.group(1) + ": a label with a tooltip swallows its button's click");
            }
        }
    }

    @Test
    void theGlyphsAndHeroTexturesAreTheSizesTheDocumentsDrawThemAt() throws IOException {
        for (String glyph : GLYPHS) {
            assertSize("Common/Glyphs/" + glyph + ".png", 20, 20);
            assertSize("Common/Glyphs/" + glyph + "@2x.png", 40, 40);
        }
        assertSize("Common/ZigHeroFade.png", 962, 140);
        assertSize("Common/ZigHeroFade@2x.png", 1924, 280);
        assertSize("Common/ZigHeroPlate.png", 962, 240);
        assertSize("Common/ZigHeroPlate@2x.png", 1924, 480);
        assertSize("Common/Kit/HeroGradient.png", 4, 240);
        assertSize("Common/Kit/HeroGradient@2x.png", 8, 480);
        assertSize("Common/Kit/HeroGlow.png", 256, 256);
        assertSize("Common/Kit/HeroGlow@2x.png", 512, 512);
        BufferedImage gradient = image("Common/Kit/HeroGradient.png");
        assertEquals(0xffffffff, gradient.getRGB(0, 0), "the gradient is opaque white at the top");
        assertEquals(0, gradient.getRGB(0, gradient.getHeight() - 1) >>> 24, "and transparent at the bottom");
        BufferedImage glow = image("Common/Kit/HeroGlow.png");
        assertEquals(0xffffff, glow.getRGB(128, 128) & 0xffffff, "the glow is white");
        assertTrue(glow.getRGB(128, 128) >>> 24 > 240, "the glow is opaque at its centre");
        assertEquals(0, glow.getRGB(0, 0) >>> 24, "and transparent at its edge");
        BufferedImage blank = image("Common/Glyphs/Blank.png");
        for (int x = 0; x < blank.getWidth(); x++) {
            for (int y = 0; y < blank.getHeight(); y++) {
                assertEquals(0, blank.getRGB(x, y) >>> 24, "Blank is transparent");
            }
        }
        BufferedImage dot = image("Common/Glyphs/Dot@2x.png");
        int centre = dot.getRGB(20, 20);
        assertEquals(0xffffff, centre & 0xffffff, "a glyph is white, so a Color tint takes it to any tone");
        assertTrue(centre >>> 24 > 200, "the dot is solid at its centre");
    }

    // ---- helpers ----

    /** The row ids every ledger row (standard and compact) shares, inside its one #Select button. */
    private static void assertLedgerRow(@Nonnull String ui, int picture) throws IOException {
        assertEquals("Button", type(ui, "#Select"));
        String select = block(ui, "#Select");
        assertEquals("$ZS.@ZigRowStyle", property(select, "Style"));
        assertEquals("Group", type(select, "#Accent"));
        assertEquals(4, size(leaf(property(block(select, "#Accent"), "Anchor"), "Width")), "a 4px tone bar");
        assertPicture(select, "#Pic", picture);
        assertEquals("Label", type(select, "#Title"));
        assertGlyphHolder(select, "#Mark", 16, Map.of("#Pinned", "PinFilled", "#Tracked", "Pin"));
        assertHidden(select, "#Mark");
        assertBar(select, 4);
        assertHidden(select, "#BarTrack");
        assertEquals("Group", type(select, "#Trail"));
        String trail = block(select, "#Trail");
        assertEquals("$ZX.@ZigCountStyle", property(block(trail, "#Value"), "Style"));
        assertEquals("Group", type(select, "#Edge"));
        assertNotNull(property(block(select, "#Edge"), "Background"),
                "the painter fills the selected row's edge, so it declares a Background");
        assertEquals("Button", type(select, "#Action"), "the row's one action is a Button with an inner #Label");
        assertHidden(select, "#Action");
        assertEquals("Label", type(block(select, "#Action"), "#Label"));
        assertEquals(2, count(ui, "\\bButton\\s+#"), "no other button in a row than the row and its one action");
        assertFalse(ui.contains("TooltipText"), "no tooltip in a row");
    }

    /**
     * {@code id} in {@code host} is a strut: an empty Group with no width and a fixed height, never hidden (a hidden
     * element takes no room) and drawing nothing. The least height its line or row keeps; returned.
     */
    private static int strut(@Nonnull String host, @Nonnull String id, @Nonnull String where) throws IOException {
        assertEquals("Group", type(host, id), where + ": " + id + " is a Group");
        String strut = block(host, id);
        assertFalse(strut.substring(1).contains("{"), where + ": " + id + " holds nothing");
        String anchor = property(strut, "Anchor");
        assertEquals(Integer.valueOf(0), size(leaf(anchor, "Width")), where + ": " + id + " takes no width");
        Integer height = size(leaf(anchor, "Height"));
        assertNotNull(height, where + ": " + id + " has a height");
        assertNull(property(strut, "Visible"), where + ": " + id + " is never hidden, or it would take no room");
        assertNull(property(strut, "Background"), where + ": " + id + " draws nothing");
        return height;
    }

    /** Where {@code host} declares {@code id} ({@code Type #Id {}}), so two ids' order can be compared. */
    private static int at(@Nonnull String host, @Nonnull String id) {
        Matcher m = Pattern.compile(Pattern.quote(id) + "\\s*\\{").matcher(host);
        assertTrue(m.find(), "declares " + id);
        return m.start();
    }

    /** {@code id} is a {@code @ZigPicture} instance at {@code rung} pixels. */
    private static void assertPicture(@Nonnull String ui, @Nonnull String id, int rung) throws IOException {
        assertTrue(type(ui, id).endsWith("@ZigPicture"), id + " is the kit's one picture slot");
        assertEquals(rung, size(parameter(block(ui, id), "Size")), id + " is the " + rung + "px rung");
    }

    /** A {@code @ZigProgressBar #BarTrack} of {@code height} (its {@code #Bar} comes from the template). */
    private static void assertBar(@Nonnull String ui, int height) throws IOException {
        assertTrue(type(ui, "#BarTrack").endsWith("@ZigProgressBar"), "#BarTrack is the kit's progress bar");
        assertEquals(height, size(parameter(block(ui, "#BarTrack"), "Height")), "a " + height + "px bar");
    }

    /** A hidden holder of one hidden glyph child per state, each a tintable patch of its glyph. */
    private static void assertGlyphHolder(@Nonnull String ui, @Nonnull String holder, int px,
            @Nonnull Map<String, String> children) throws IOException {
        String block = block(ui, holder);
        assertEquals("Group", type(ui, holder));
        String anchor = property(block, "Anchor");
        assertEquals(px, size(leaf(anchor, "Width")), holder + " is " + px + "px");
        assertEquals(px, size(leaf(anchor, "Height")), holder + " is " + px + "px");
        for (Map.Entry<String, String> child : children.entrySet()) {
            String glyph = block(block, child.getKey());
            assertEquals("false", property(glyph, "Visible"), child.getKey() + " ships hidden");
            assertTintable(child.getKey(), property(glyph, "Background"), child.getValue());
        }
    }

    /** A segment's hidden mark: a slot as wide as its glyph, the glyph centred on the segment's height. */
    private static void assertMark(@Nonnull String ui, @Nonnull String id, int px, @Nonnull String glyph)
            throws IOException {
        String slot = block(ui, id);
        assertEquals(px, size(leaf(property(slot, "Anchor"), "Width")), id + " is " + px + "px wide");
        assertNull(leaf(property(slot, "Anchor"), "Height"), id + " is as high as its segment");
        assertEquals("Middle", property(slot, "LayoutMode"), id + " centres its glyph");
        assertEquals("false", property(slot, "Visible"), id + " ships hidden");
        String mark = block(slot, id + "Glyph");
        assertEquals(px, size(leaf(property(mark, "Anchor"), "Width")), id + "'s glyph is " + px + "px");
        assertEquals(px, size(leaf(property(mark, "Anchor"), "Height")), id + "'s glyph is " + px + "px");
        assertTintable(id, property(mark, "Background"), glyph);
    }

    /** A hidden single glyph. */
    private static void assertGlyph(@Nonnull String ui, @Nonnull String id, int px, @Nonnull String glyph)
            throws IOException {
        String block = block(ui, id);
        assertEquals("Group", type(ui, id));
        assertEquals(px, size(leaf(property(block, "Anchor"), "Width")), id + " is " + px + "px");
        assertEquals(px, size(leaf(property(block, "Anchor"), "Height")), id + " is " + px + "px");
        assertEquals("false", property(block, "Visible"), id + " ships hidden");
        assertTintable(id, property(block, "Background"), glyph);
    }

    /**
     * A patch of the glyph's texture with a {@code Color} leaf Java retints, spelled as zc's dialogue row spells its
     * tinted glyphs ({@code Background: (TexturePath: ..., Color: ...)}).
     */
    private static void assertTintable(@Nonnull String id, String background, @Nonnull String glyph) {
        assertNotNull(background, id + " has a background");
        assertTrue(background.startsWith("(TexturePath: ") && background.contains("/" + glyph + ".png\"")
                && background.contains("Color: $ZK.@"), id + " is a tintable " + glyph + " patch: " + background);
    }

    private static void assertHidden(@Nonnull String ui, @Nonnull String id) {
        assertEquals("false", property(block(ui, id), "Visible"), id + " ships hidden");
    }

    private static void assertStyled(@Nonnull String button) {
        String style = property(button, "Style");
        assertTrue(style != null && style.startsWith("$ZS.@"), "a kit button takes a named style: " + style);
    }

    private static void assertOneLine(String style, @Nonnull String base) {
        assertTrue(style != null && style.contains(base) && style.contains("WrapMaxLines: 1"),
                "one line, ended with an ellipsis: " + style);
    }

    private static void assertNull(Object value, @Nonnull String message) {
        assertTrue(value == null, message + " (found " + value + ")");
    }

    private static void assertSize(@Nonnull String path, int width, int height) throws IOException {
        BufferedImage image = image(path);
        assertEquals(width, image.getWidth(), path + " width");
        assertEquals(height, image.getHeight(), path + " height");
    }

    @Nonnull
    private static BufferedImage image(@Nonnull String path) throws IOException {
        try (InputStream in = ZigKitDocumentsTest.class.getResourceAsStream("/Common/UI/Custom/" + path)) {
            assertNotNull(in, "the classpath ships " + path);
            BufferedImage image = ImageIO.read(in);
            assertNotNull(image, path + " is a PNG");
            return image;
        }
    }

    /** Every element id {@code ui} declares ({@code Type #Id {}} or a template instance), each once, in order. */
    @Nonnull
    private static List<String> declaredIds(@Nonnull String ui) {
        Matcher m = Pattern.compile("(?:[A-Za-z]+|\\$[A-Za-z]+\\.@[A-Za-z][A-Za-z0-9]*|@[A-Za-z][A-Za-z0-9]*)\\s+"
                + "(#[A-Za-z][A-Za-z0-9]*)\\s*\\{").matcher(ui);
        List<String> out = new ArrayList<>();
        while (m.find()) {
            if (!out.contains(m.group(1))) {
                out.add(m.group(1));
            }
        }
        return out;
    }

    /** The index of every brace that opens at the document's top level. */
    @Nonnull
    private static List<Integer> topLevelBraces(@Nonnull String ui) {
        List<Integer> out = new ArrayList<>();
        int depth = 0;
        for (int i = 0; i < ui.length(); i++) {
            char c = ui.charAt(i);
            if (c == '{') {
                if (depth == 0) {
                    out.add(i);
                }
                depth++;
            } else if (c == '}') {
                depth--;
            }
        }
        return out;
    }

    private static int count(@Nonnull String ui, @Nonnull String regex) {
        Matcher m = Pattern.compile(regex).matcher(ui);
        int n = 0;
        while (m.find()) {
            n++;
        }
        return n;
    }

    @Nonnull
    private static List<String> documents() throws IOException {
        List<String> out = new ArrayList<>();
        for (String path : DOCUMENTS) {
            out.add(document(path));
        }
        return out;
    }
}
