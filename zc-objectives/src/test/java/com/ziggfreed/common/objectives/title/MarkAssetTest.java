package com.ziggfreed.common.objectives.title;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;

/**
 * The mark codec and its fold: a file decodes its look, order, secrecy and switch under its lower-cased file name; a
 * child takes its parent's look; an Abstract file is a look for others and never on offer; and the glyph rule a
 * nameplate needs holds the characters every client font draws, and nothing else.
 */
class MarkAssetTest {

    /** A mark decoded from {@code json} under the file name {@code id}. */
    static MarkAsset mark(String json, String id) throws IOException {
        return mark(json, id, null);
    }

    /** A mark decoded OVER {@code parent}, the way a child file or an owner entry is. */
    static MarkAsset mark(String json, String id, MarkAsset parent) throws IOException {
        AssetExtraInfo.Data data = new AssetExtraInfo.Data(MarkAsset.class, id, parent == null ? null : parent.getId());
        return MarkAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), parent,
                new AssetExtraInfo<>(data));
    }

    @AfterEach
    void clearFold() {
        MarkConfig.getInstance().mergePackLayer(Map.of());
        MarkConfig.getInstance().mergeOwnerLayer(Map.of());
        MarkConfig.getInstance().provide("test", Map.of());
    }

    @Test
    void aFileDecodesItsLookOrderSecrecyAndSwitch() throws Exception {
        MarkAsset mark = mark("{ \"Order\": 15, \"Hidden\": true, \"Enabled\": false,"
                + " \"Look\": { \"Symbol\": \"«¤»\", \"Colour\": \"#ffd700\", \"Plate\": \"<*>\" } }", "Gold_Mark");

        assertEquals("gold_mark", mark.getId());
        assertEquals(15, mark.order());
        assertTrue(mark.hidden());
        assertFalse(mark.enabled());
        assertFalse(mark.isAbstract());
        assertNotNull(mark.look());
        assertEquals("«¤»", mark.look().symbol());
        assertEquals("#ffd700", mark.look().colour());
        assertEquals("<*>", mark.look().plate());
    }

    @Test
    void anEmptyFileIsOnOfferWithNoSignAndAPlateFollowsTheSymbol() throws Exception {
        MarkAsset bare = mark("{}", "Bare");
        assertTrue(bare.enabled());
        assertFalse(bare.hidden());
        assertEquals(0, bare.order());
        assertNull(bare.look(), "nothing to show beside a name");

        MarkAsset symbolOnly = mark("{ \"Look\": { \"Symbol\": \" § \" } }", "Symbol_Only");
        assertEquals("§", symbolOnly.look().symbol(), "trimmed");
        assertEquals("§", symbolOnly.look().plate(), "the nameplate shows the symbol when no Plate is written");
        assertNull(symbolOnly.look().plateAsWritten());
    }

    @Test
    void aChildTakesItsParentsLookAndAbstractIsNeverInherited() throws Exception {
        MarkAsset template = mark("{ \"Abstract\": true, \"Order\": 6000,"
                + " \"Look\": { \"Symbol\": \"¤\", \"Colour\": \"#b57edc\" } }", "Template");
        MarkAsset child = mark("{ \"Hidden\": true }", "Child", template);

        assertTrue(template.isAbstract());
        assertFalse(child.isAbstract(), "Abstract is never inherited");
        assertEquals("¤", child.look().symbol());
        assertEquals(6000, child.order());
    }

    @Test
    void theFoldOffersNoAbstractNoSwitchedOffAndNoUnknownMark() throws Exception {
        MarkConfig marks = MarkConfig.getInstance();
        marks.mergePackLayer(Map.of(
                "template", mark("{ \"Abstract\": true, \"Look\": { \"Symbol\": \"¤\" } }", "Template"),
                "off", mark("{ \"Enabled\": false, \"Look\": { \"Symbol\": \"¤\" } }", "Off"),
                "on", mark("{ \"Order\": 20, \"Look\": { \"Symbol\": \"¤\" } }", "On"),
                "first", mark("{ \"Order\": 10, \"Hidden\": true, \"Look\": { \"Symbol\": \"§\" } }", "First")));

        assertNull(marks.shown("template"), "a look for others is never on offer");
        assertNull(marks.shown("off"));
        assertNull(marks.shown("never_defined"));
        assertNotNull(marks.shown("ON"), "matched without regard to case");
        assertEquals(List.of("first", "on"), marks.listing(List.of("on", "first", "off", "template", "on")),
                "Order, then id; unknown, switched-off and repeated ids left out");

        TitleConfig.Tally none = marks.tally(List.of());
        assertEquals(List.of("on"), none.toEarn(), "a Hidden mark stays off the list to earn");
        assertEquals(1, none.secret());
        TitleConfig.Tally held = marks.tally(List.of("first"));
        assertEquals(List.of("first"), held.earned(), "a Hidden mark counts once held");
        assertEquals(2, held.total());
    }

    @Test
    void aProvidedMarkIsUnderEveryPackFile() throws Exception {
        MarkConfig marks = MarkConfig.getInstance();
        marks.provide("test", Map.of("derived", MarkAsset.of("derived", null, MarkAsset.Look.of("¤", null, null),
                40, true)));
        assertNotNull(marks.shown("derived"));
        marks.mergePackLayer(Map.of("derived", mark("{ \"Enabled\": false }", "Derived")));
        assertNull(marks.shown("derived"), "a pack file of the same id wins over the provided one");
    }

    @Test
    void theNameplateGlyphsAreTheOnesEveryClientFontDraws() {
        for (String drawn : List.of("¤", "«¤»", "§", "°", "•", "×××", "† ‡", "‹›", "[III]", "<*>")) {
            assertTrue(MarkAsset.drawable(drawn), drawn + " draws in every Latin font the client ships");
        }
        for (String undrawn : List.of("★", "◆", "⚔", "∞", "→", "", " ", "­")) {
            assertFalse(MarkAsset.drawable(undrawn), undrawn + " draws as an empty box in at least one client font");
        }
    }
}
