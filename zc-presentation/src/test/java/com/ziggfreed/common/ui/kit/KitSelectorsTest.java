package com.ziggfreed.common.ui.kit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bson.BsonDocument;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBinding;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.ui.DropdownEntryInfo;
import com.hypixel.hytale.server.core.ui.LocalizableString;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerFileBindings;
import com.ziggfreed.common.ui.form.OwnerFormAsset;
import com.ziggfreed.common.ui.form.OwnerFormEntries;
import com.ziggfreed.common.ui.form.OwnerFormPaint;
import com.ziggfreed.common.ui.form.OwnerFormPlan;
import com.ziggfreed.common.ui.icon.ItemQualityLook;
import com.ziggfreed.common.ui.owner.OwnerHelp;
import com.ziggfreed.common.ui.owner.OwnerHelpPaint;
import com.ziggfreed.common.ui.owner.OwnerMenu;
import com.ziggfreed.common.ui.owner.OwnerMenuPaint;
import com.ziggfreed.common.ui.owner.OwnerTile;

/**
 * Every selector a painter sends or binds names only ids its target document declares, because a command against
 * an element the page lacks disconnects the player ("Selected element in CustomUI command was not found"). Each
 * painter runs against recording builders; each selector is then walked the way the client resolves it, under the
 * kit's root convention: the page's own host (a list it owns, or an inline kit template it instantiated), then
 * {@code host[i]} as the root of the template appended there ({@code Pages/*.ui}, read from the recorded appends in
 * order, a clear starting the count again), then each {@code #Id} declared inside the scope before it, an inline
 * template instance ({@code $ZW.@ZigPicture #Pic}) opening that template's body from the kit's shared documents
 * ({@link #TEMPLATE_DOCUMENTS}). A page the kit ships itself (the kit gallery) is walked against its own document and
 * the frame it sits on: its first segment must be an id that document or that frame declares. A renamed template id or
 * a mistyped painter selector fails here, not on a player's screen. Tagged {@code engine-items}: a
 * {@link UICommandBuilder}'s static init reaches the engine's item codec.
 */
@Tag("engine-items")
class KitSelectorsTest {

    /** The kit's shared documents whose templates a scope may instance, each template name defined once among them. */
    private static final List<String> TEMPLATE_DOCUMENTS = List.of("Common/ZigKit.ui", "Common/ZigButtons.ui",
            "Common/ZigCards.ui", "Common/ZigForm.ui", "Common/ZigFrames.ui");

    private static final String TEXTURE = "UI/Custom/Pages/Memories/MissingIcon.png";

    /** Vanilla quality slot art, as each quality's {@code SlotTexture} names it. */
    private static final String SLOT_RARE = "UI/ItemQualities/Slots/SlotRare.png";
    private static final String SLOT_EPIC = "UI/ItemQualities/Slots/SlotEpic.png";
    private static final String SLOT_LEGENDARY = "UI/ItemQualities/Slots/SlotLegendary.png";

    /** One selector segment: an id, any indexes, and (on the last) the property path. */
    private static final Pattern SEGMENT = Pattern.compile("#([A-Za-z][A-Za-z0-9]*)((?:\\[\\d+])*)(\\..*)?");

    /** An inline kit template instance inside a scope, whose body the scope then holds too. */
    private static final Pattern INSTANCE =
            Pattern.compile("(?:\\$[A-Za-z]+\\.)?@(Zig[A-Za-z0-9]*)\\s+#[A-Za-z][A-Za-z0-9]*\\s*\\{");

    /** A scope inside a vanilla template ({@code $C.@CircularProgressBar #Ring}): the kit never reaches into one. */
    private static final String VANILLA = "\u0000vanilla";

    @Test
    void theLedgerPainterAddressesOnlyDeclaredIds() throws IOException {
        for (RowSize size : RowSize.values()) {
            Recorder r = new Recorder(Map.of());
            LedgerSection open = new LedgerSection("open", Message.raw("Open"), List.of(full("a", Mark.PINNED),
                    full("b", Mark.TRACKED)), true);
            List<LedgerRow> many = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                many.add(full("m" + i, Mark.NONE));
            }
            LedgerSection capped = new LedgerSection("capped", Message.raw("Capped"), many, false, 5);
            LedgerModel model = new LedgerModel(List.of(open, capped), "a");
            LedgerIndex index = LedgerPainter.paint(r.cmd(), r.events(), "#List", model, Set.of(), "a",
                    ledgerBindings(), size, null);
            r.record();
            LedgerPainter.select(r.cmd(), index, "a", "b", null);
            r.record();
            LedgerPainter.openSection(r.cmd(), r.events(), index, capped, ledgerBindings());
            r.record();
            LedgerPainter.select(r.cmd(), index, "b", "m1", null);
            r.record();
            LedgerPainter.closeSection(r.cmd(), index, "capped");
            r.record();
            r.assertDeclared("LedgerPainter " + size);
        }
    }

    @Test
    void theDetailPainterAddressesOnlyDeclaredIds() throws IOException {
        Recorder r = new Recorder(Map.of("#Page", "@ZigDetailPage"));
        DetailPainter.bindActionsOnce(r.events(), "#Page", slot -> EventData.of("Slot", slot.name()),
                EventData.of("Action", "toggle"));
        DetailPainter.paint(r.cmd(), r.events(), "#Page", fullView(), detailBindings(), null);
        r.record();
        DetailPainter.paint(r.cmd(), r.events(), "#Page", fullView(), detailBindings(), null, false);
        r.record();
        DetailPainter.paint(r.cmd(), r.events(), "#Page", new DetailView(Picture.NONE, Message.raw("Bare"), null,
                null, List.of(), null, null, null, null, List.of(), List.of(), null), detailBindings(), null);
        r.record();
        r.assertDeclared("DetailPainter");
    }

    @Test
    void theTilePaintersAddressOnlyDeclaredIds() throws IOException {
        Recorder r = new Recorder(Map.of());
        TilePainter.collection(r.cmd(), r.events(), "#Grid", List.of(
                new CollectionTile("c", Message.raw("C"), Message.raw("1 / 2"), Picture.texture(TEXTURE),
                        new Progress(1, 2), true, Pill.of(Message.raw("On now"), Tone.LIVE), "#e05a2a", true),
                new CollectionTile("d", Message.raw("D"), null, Picture.NONE, null, false, null, null, false),
                new CollectionTile("e", Message.raw("E"), Message.raw("Where"), Picture.NONE, null, false, null, null,
                        false).withDimmed(true).withCountTone(Tone.AVAILABLE).withTooltip(Message.raw("Tip"))),
                t -> EventData.of("Category", t.id()));
        TilePainter.keepsakes(r.cmd(), "#Shelf", List.of(
                new KeepsakeTile("1", Message.raw("2026"), Message.raw("Earned"), Picture.texture(TEXTURE),
                        KeepsakeState.EARNED, true, Message.raw("Tip")),
                new KeepsakeTile("2", Message.raw("2025"), Message.raw("Missed"), Picture.NONE,
                        KeepsakeState.MISSED, false, null),
                new KeepsakeTile("3", Message.raw("2027"), Message.raw("To earn"), Picture.NONE,
                        KeepsakeState.TO_EARN, false, null)));
        TilePainter.stats(r.cmd(), "#Stats", List.of(
                new StatTile("s", Picture.texture(TEXTURE), Message.raw("3"), Message.raw("Bombs"),
                        Message.raw("9 in all"), Message.raw("40 here"), false),
                new StatTile("z", Picture.NONE, Message.raw("0"), Message.raw("None"), null, null, true)));
        TilePainter.itemSlots(r.cmd(), "#Items", List.of(
                new ItemSlotTile("a", Picture.texture(TEXTURE), true, false, Message.raw("?"), Message.raw("Tip")),
                new ItemSlotTile("b", Picture.NONE, false, true, Message.raw("?"), null)));
        r.cmd().clear("#Runs");
        TilePainter.section(r.cmd(), "#Runs", 0, Message.raw("Shelf"), Message.raw("Refreshes in 2h"));
        String grid = TilePainter.section(r.cmd(), "#Runs", 1, Message.raw("Catalogue"), null);
        List<String> wares = TilePainter.wares(r.cmd(), r.events(), grid, List.of(
                new WareTile("w", Message.raw("W"), Picture.texture(TEXTURE), Picture.texture(TEXTURE),
                        Message.raw("12"), true, Pill.of(Message.raw("3 left"), Tone.AVAILABLE), false, true,
                        Message.raw("Locked"), true),
                new WareTile("x", Message.raw("X"), Picture.NONE, Picture.NONE, null, false, null, false, false, null,
                        false)), t -> EventData.of("OfferId", t.id()));
        r.record();
        TilePainter.selectWare(r.cmd(), wares.get(0), false);
        TilePainter.selectWare(r.cmd(), wares.get(1), true);
        r.record();
        // A fold after the two runs, holding two runs of its own and the "Show N more" row; then the partial
        // updates that open it, show its hidden run and hide the row.
        String fold = TilePainter.fold(r.cmd(), r.events(), "#Runs", 2, Message.raw("Locked"), 3, false,
                EventData.of("Action", "fold"));
        String rows = TilePainter.foldRows(fold);
        String first = TilePainter.section(r.cmd(), rows, 0, Message.raw("Requires A"), Message.raw("2 / 3"));
        TilePainter.wares(r.cmd(), r.events(), first, List.of(new WareTile("y", Message.raw("Y"), Picture.NONE,
                Picture.NONE, null, false, null, false, true, null, false)), t -> EventData.of("OfferId", t.id()));
        TilePainter.section(r.cmd(), rows, 1, Message.raw("Requires B"), null);
        TilePainter.setShown(r.cmd(), TilePainter.sectionRoot(rows, 1), false);
        String more = TilePainter.showMore(r.cmd(), r.events(), rows, 2, 2, EventData.of("Action", "more"));
        r.record();
        TilePainter.openFold(r.cmd(), fold, true);
        TilePainter.setShown(r.cmd(), TilePainter.sectionRoot(rows, 1), true);
        TilePainter.setShown(r.cmd(), more, false);
        r.record();
        r.assertDeclared("TilePainter");
    }

    @Test
    void thePickTilePainterAddressesOnlyDeclaredIds() throws IOException {
        List<PickTile> tiles = List.of(
                new PickTile("a", Message.raw("A: 1"), Picture.texture(TEXTURE), Message.raw("At its cap"), Tone.COLLECT,
                        false, true),
                new PickTile("b", Message.raw("B: 0"), Picture.NONE, null, Tone.NEUTRAL, true, false));
        Recorder r = new Recorder(Map.of());
        PickTilePainter.grid(r.cmd(), r.events(), "#Grid", tiles, t -> EventData.of("Pick", t.id()));
        PickTilePainter.large(r.cmd(), r.events(), "#Row", tiles, t -> EventData.of("Pick", t.id()));
        r.record();
        PickTilePainter.repaintLarge(r.cmd(), "#Row", tiles);
        r.record();
        r.assertDeclared("PickTilePainter");
    }

    @Test
    void theRewardCardPainterAddressesOnlyDeclaredIds() throws IOException {
        // Both faces, a plain card naming a rarity and one naming none, the divider between the two runs (which shifts
        // every later card's index), an item on its own quality's slot art, one on the quality its line names, one
        // with no quality word or slot art, and an item the server does not ship, which takes the plain face.
        List<DetailLine> lines = List.of(
                new DetailLine(Picture.item("Coin"), Message.raw("+50 Sweets"), null, null, Tick.NONE,
                        "claim\nreward", false, Message.raw("Sweets")),
                new DetailLine(Picture.item("Coin"), Message.raw("+500 Sweets"), null, null, Tick.NONE,
                        "claim\njackpot", false, Message.raw("Sweets"), "Epic"),
                new DetailLine(Picture.NONE, Message.raw("A title"), null, null, Tick.NONE, null, false),
                new DetailLine(Picture.tooltipItem("Rare_Sword"), Message.raw("Sword"), null, null, Tick.NONE,
                        "claim\nsword", false),
                new DetailLine(Picture.tooltipItem("Rare_Sword"), Message.raw("Sword"), null, null, Tick.NONE,
                        "claim\nlucky", false, null, "Legendary"),
                new DetailLine(Picture.tooltipItem("Plain_Rock"), Message.raw("Rock"), null, null, Tick.NONE,
                        "claim\nrock", false),
                new DetailLine(Picture.tooltipItem("No_Such_Item"), Message.raw("Gone"), null, null, Tick.NONE,
                        "claim\ngone", false, null, "Rare"));
        Recorder r = new Recorder(Map.of());
        r.cmd().clear("#Runs");
        String grid = TilePainter.section(r.cmd(), "#Runs", 0, Message.raw("Rewards"), null);
        TilePainter.rewardCards(r.cmd(), r.events(), grid, lines, l -> EventData.of("Take", l.selectId()),
                id -> switch (id) {
                    case "Rare_Sword" -> new ItemQualityLook(3, Message.raw("Rare"), "#2770b7", SLOT_RARE);
                    case "Plain_Rock" -> new ItemQualityLook(1, null, null);
                    default -> null;
                },
                quality -> switch (quality) {
                    case "Epic" -> new ItemQualityLook(4, Message.raw("Epic"), "#8b339e", SLOT_EPIC);
                    case "Legendary" -> new ItemQualityLook(5, Message.raw("Legendary"), "#bb8a2c", SLOT_LEGENDARY);
                    case "Rare" -> new ItemQualityLook(3, Message.raw("Rare"), "#2770b7", SLOT_RARE);
                    default -> null;
                });
        r.record();

        // The same block painted by the detail page, through the engine's own quality reading.
        Recorder d = new Recorder(Map.of("#Page", "@ZigDetailPage"));
        DetailPainter.paint(d.cmd(), d.events(), "#Page", new DetailView(Picture.NONE, Message.raw("Chest"), null,
                null, List.of(), null, null, null, null, List.of(new DetailBlock("cards", Message.raw("Rewards"), null,
                        lines, true)), List.of(), null), detailBindings(), null);
        d.record();
        r.assertDeclared("TilePainter.rewardCards");
        d.assertDeclared("DetailPainter's cards block");
    }

    @Test
    void theSmallPaintersAddressOnlyDeclaredIds() throws IOException {
        Recorder r = new Recorder(Map.of("#Stat0", "@ZigStat", "#Chip", "@ZigPill", "#Own", "@ZigPill",
                "#ViewBrowse", "@ZigSegment", "#Empty", "@ZigEmptyState", "#Picture", "@ZigPicture"));
        StatPainter.paint(r.cmd(), "#Stat0", new Stat(Message.raw("830"), Message.raw("Points"), Tone.COLLECT));
        PillPainter.paint(r.cmd(), "#Chip", Pill.of(Message.raw("On now"), Tone.LIVE));
        PillPainter.paint(r.cmd(), "#Own", new Pill(Message.raw("Hallow's Eve"), Tone.LIVE, "#c0582a"));
        SegmentPainter.set(r.cmd(), "#ViewBrowse", Message.raw("Browse"), true, null);
        r.cmd().clear("#Years");
        SegmentPainter.append(r.cmd(), r.events(), "#Years", Message.raw("2026"), true, true, true,
                EventData.of("Year", "2026"));
        SegmentPainter.append(r.cmd(), r.events(), "#Years", Message.raw("All"), false, false, false,
                EventData.of("Year", "all"));
        SegmentPainter.lock(r.cmd(), "#Years[1] #Seg");
        SegmentPainter.tooltip(r.cmd(), "#Years[1] #Seg", Message.raw("Build 2: locked"));
        SegmentPainter.appendNarrow(r.cmd(), r.events(), "#Years", Message.raw("2025"), false, true, false,
                EventData.of("Year", "2025"));
        r.cmd().clear("#Views");
        ViewTabPainter.append(r.cmd(), r.events(), "#Views", Message.raw("Overview"), Picture.texture(TEXTURE), true,
                EventData.of("View", "overview"));
        ViewTabPainter.append(r.cmd(), r.events(), "#Views", Message.raw("Browse"), Picture.NONE, false,
                EventData.of("View", "browse"));
        DetailAction clear = new DetailAction(ActionSlot.PRIMARY, KitText.clearFilters(), ActionLook.NORMAL, "clear",
                null, true, null);
        EmptyStatePainter.paint(r.cmd(), r.events(), "#Empty", new EmptyState(Picture.texture(TEXTURE),
                KitText.nothingMatches(), KitText.nothingMatchesLine(), clear), EventData.of("Action", "clear"));
        KitPaint.picture(r.cmd(), "#Picture", Picture.texture(TEXTURE));
        KitPaint.tooltip(r.cmd(), "#Empty #EAction", Message.raw("Tip"));
        KitPaint.optional(r.cmd(), "#Empty #ELine", null);
        r.record();
        r.assertDeclared("the small painters");
    }

    /** The hero painter fills the band frame's own hero, with an emblem and every line and with its headline alone. */
    @Test
    void theHeroPainterAddressesOnlyTheFramesHeroIds() throws IOException {
        String frames = KitDocs.document("Common/ZigFrames.ui");
        Recorder r = new Recorder(Map.of(), KitDocs.template(frames, "@ZigDecoratedFrame") + "\n"
                + KitDocs.template(frames, "@ZigBand"));
        HeroPainter.paint(r.cmd(), new Hero("UI/Custom/Pages/Memories/categories/VoidspawnComplete.png",
                Message.raw("A Dungeon"), Message.raw("Your party is in Depth 2"),
                Message.raw("Pick it to join them.")));
        r.record();
        HeroPainter.paint(r.cmd(), Hero.of(Message.raw("A Dungeon")));
        r.record();
        r.assertDeclared("HeroPainter");
    }

    /**
     * Tier cards (open with every part, locked, and bare, which has no go-in word and so is shown only to be read, its
     * style swapped to the read one), their pay slots in each card's grid and their marks; a pay mark painted into an
     * inline {@code @ZigPayMark} and one appended on its own.
     */
    @Test
    void theTierCardAndPayMarkPaintersAddressOnlyDeclaredIds() throws IOException {
        Recorder r = new Recorder(Map.of("#Mark", "@ZigPayMark"));
        Picture picture = Picture.texture(TEXTURE);
        List<PaySlot> pays = List.of(PaySlot.of(picture).withQuality("Rare"), PaySlot.of(Picture.item("No_Such_Item")),
                PaySlot.oneOf(List.of(picture, picture, picture)), PaySlot.of(picture), PaySlot.of(picture));
        PayMark full = new PayMark(Message.raw("Next clear"), Message.raw("Full pay"), PayMark.PIPS);
        TierCard open = new TierCard("open", Message.raw("Today's daily"), Message.raw("Depth 1"),
                Message.raw("Inside now"), Message.raw("This week"), Message.raw("Pays"), pays,
                Message.raw("Sometimes a gem"), full, Message.raw("Go in"), Message.raw("Pays: all of it"), null);
        TierCard locked = new TierCard("locked", null, Message.raw("Depth 3"), null, Message.raw("This week"),
                Message.raw("Pays"), pays, Message.raw("Sometimes a gem"), full, Message.raw("Go in"),
                Message.raw("Pays: all of it"), new TierCard.Lock(Message.raw("Not open"), Message.raw("Clear 2")));
        TierCard bare = new TierCard("bare", null, Message.raw("Depth 4"), null, null, null, List.of(), null, null,
                null, null, null);
        TierCardPainter.paint(r.cmd(), r.events(), "#Cards", List.of(open, locked, bare),
                card -> EventData.of("Dungeon", card.id()));
        assertTrue(Arrays.stream(r.cmd().getCommands()).anyMatch(command -> command.selector != null
                && command.selector.startsWith("#Cards[1] #Card.TooltipText")),
                "a locked card, whose week the card may cut short, still reads it whole on hover");
        PayMarkPainter.paint(r.cmd(), "#Mark", new PayMark(null, Message.raw("No pay"), 0));
        r.cmd().clear("#Marks");
        PayMarkPainter.append(r.cmd(), "#Marks", full);
        r.record();
        r.assertDeclared("TierCardPainter and PayMarkPainter");
    }

    /** Pay slots (on slot art, on the Memories tile, a slot of choices, dimmed) and chest slots (waiting, taken). */
    @Test
    void thePayAndChestSlotPaintersAddressOnlyDeclaredIds() throws IOException {
        Recorder r = new Recorder(Map.of());
        Picture picture = Picture.texture(TEXTURE);
        TilePainter.paySlots(r.cmd(), "#Pays", List.of(PaySlot.of(Picture.item("Rare_Sword")),
                PaySlot.of(picture).withQuality("Epic"), PaySlot.of(picture),
                PaySlot.oneOf(List.of(picture, picture, picture, picture, picture))), true,
                id -> "Rare_Sword".equals(id)
                        ? new ItemQualityLook(3, Message.raw("Rare"), "#2770b7", SLOT_RARE) : null,
                quality -> new ItemQualityLook(4, Message.raw("Epic"), "#8b339e", SLOT_EPIC));
        TilePainter.chestSlots(r.cmd(), "#Chests", List.of(new ChestSlot("waiting", picture, false,
                Message.raw("Waiting")), new ChestSlot("taken", picture, true, null)));
        r.record();
        r.assertDeclared("TilePainter.paySlots and chestSlots");
    }

    /**
     * A row's one action (ready and switched off, bound and moved by a selection, which also paints the selected row's
     * gold edge) in every row size; and bullet lines, with and without the line under their name.
     */
    @Test
    void aRowsActionAndABulletLineAddressOnlyDeclaredIds() throws IOException {
        LedgerBindings bindings = new LedgerBindings() {
            @Override
            public EventData row(LedgerSection s, LedgerRow r) {
                return EventData.of("Row", r.id());
            }

            @Override
            public EventData section(LedgerSection s) {
                return null;
            }

            @Override
            public EventData showMore(LedgerSection s) {
                return null;
            }

            @Override
            public EventData action(LedgerSection s, LedgerRow r) {
                return EventData.of("Ask", r.id());
            }
        };
        for (RowSize size : RowSize.values()) {
            Recorder r = new Recorder(Map.of());
            LedgerRow ready = full("ready", Mark.NONE).withAction(new DetailAction(ActionSlot.SECONDARY,
                    Message.raw("Ask to join"), ActionLook.NORMAL, "ask", null, true, Message.raw("Tip")));
            LedgerRow asked = full("asked", Mark.NONE).withAction(new DetailAction(ActionSlot.SECONDARY,
                    Message.raw("Asked"), ActionLook.NORMAL, "asked", null, false, null));
            LedgerSection notices = new LedgerSection("notices", Message.raw("Notices"), List.of(ready, asked), true);
            LedgerIndex index = LedgerPainter.paint(r.cmd(), r.events(), "#List",
                    new LedgerModel(List.of(notices), "ready"), Set.of(), "ready", bindings, size, null);
            r.record();
            LedgerPainter.select(r.cmd(), index, "ready", "asked", null);
            r.record();
            r.assertDeclared("LedgerPainter's row action, " + size);
        }

        Recorder d = new Recorder(Map.of());
        DetailPainter.lines(d.cmd(), d.events(), "#Omens", List.of(
                DetailLine.bullet(Message.raw("Tough Foes"), Message.raw("Foes take less damage.")),
                DetailLine.bullet(Message.raw("A name alone"), null),
                DetailLine.of(Picture.texture(TEXTURE), Message.raw("Plain")).withSub(Message.raw("Under it"))),
                line -> null);
        d.record();
        d.assertDeclared("DetailPainter's bullet lines");

        Recorder w = new Recorder(Map.of());
        List<DetailLine> sentences = new ArrayList<>(List.of(
                DetailLine.bullet(Message.raw("A sentence"), Message.raw("Under it")),
                DetailLine.of(Picture.NONE, Message.raw("Words alone"))));
        for (Tick tick : Tick.values()) {
            sentences.add(new DetailLine(Picture.NONE, Message.raw("A step"), null, null, tick, null, true)
                    .withSub(Message.raw("Under it")));
        }
        DetailPainter.lines(w.cmd(), w.events(), "#Steps", sentences, line -> null);
        w.record();
        w.assertDeclared("DetailPainter's ticked lines");
    }

    /**
     * The kit gallery's band view: its bindings, the frame's hero it fills by {@code ZigFrame}'s ids, and every kit
     * painter it runs, walked against its own document and the band frame it sits on; then its panel view's bindings
     * against the panel document and the panel frame. A gallery that addresses an id its documents lack would
     * disconnect the owner who opens it.
     */
    @Test
    void theGalleryAddressesOnlyIdsItsDocumentsDeclare() throws IOException {
        String frames = KitDocs.document("Common/ZigFrames.ui");
        Recorder band = new Recorder(Map.of(), KitDocs.document(KitGallery.PAGE_TEMPLATE) + "\n"
                + KitDocs.template(frames, "@ZigDecoratedFrame") + "\n" + KitDocs.template(frames, "@ZigBand"));
        KitGallery.bindBand(band.events());
        KitGallery.paint(band.cmd(), band.events(), null);
        band.record();
        band.assertDeclared("the kit gallery's band view");

        Recorder panel = new Recorder(Map.of(), KitDocs.document(KitGallery.PANEL_TEMPLATE) + "\n"
                + KitDocs.template(frames, "@ZigPanelFrame"));
        KitGallery.bindPanel(panel.events());
        panel.record();
        panel.assertDeclared("the kit gallery's panel view");
    }

    /**
     * The tree board at both sizes (three branches and four, a basics row and none, every node state, a plan and the
     * read node, rows open, next and locked with the gate line), a node appended on its own and one repainted in place.
     */
    @Test
    void theTreeBoardPainterAddressesOnlyDeclaredIds() throws IOException {
        for (TreeBoardPainter.Size size : TreeBoardPainter.Size.values()) {
            Recorder r = new Recorder(Map.of());
            TreeBoard board = KitGalleryTrack.sampleBoard();
            TreeBoardPainter.paint(r.cmd(), r.events(), "#BoardHost", board, size,
                    (column, node) -> EventData.of("Node", node.id()), null, quality -> slotLook());
            r.record();
            List<BoardColumn> four = new ArrayList<>(board.columns());
            four.add(board.columns().get(0));
            TreeBoardPainter.paint(r.cmd(), r.events(), "#BoardHost", new TreeBoard(null, List.of(), null, four), size,
                    TreeBoardPainter.READ_ONLY, null, quality -> null);
            r.record();
            String node = TreeBoardPainter.appendNode(r.cmd(), r.events(), "#Nodes",
                    KitGalleryTrack.sampleNode(2, 0), size, EventData.of("Node", "x"), null);
            r.record();
            TreeBoardPainter.paintNode(r.cmd(), node, KitGalleryTrack.sampleNode(2, 4).withPlan(Message.raw("3")),
                    size, null);
            r.record();
            r.assertDeclared("TreeBoardPainter " + size);
        }
    }

    /**
     * A board repainted in place (a partial update after a press): every node, gate, gate line and column head the
     * update touches is one the full paint drew; a board of another shape is refused, sending nothing.
     */
    @Test
    void theTreeBoardsInPlaceRepaintAddressesOnlyDeclaredIds() throws IOException {
        Recorder r = new Recorder(Map.of());
        TreeBoard board = KitGalleryTrack.sampleBoard();
        TreeBoardPainter.paint(r.cmd(), r.events(), "#BoardHost", board, TreeBoardPainter.Size.BOARD,
                (column, node) -> EventData.of("Node", node.id()), null, quality -> slotLook());
        r.record();
        TreeBoard moved = moved(board);
        assertTrue(TreeBoardPainter.repaint(r.cmd(), "#BoardHost", board, moved, TreeBoardPainter.Size.BOARD, null,
                quality -> slotLook()), "the same shape repaints in place");
        assertFalse(r.cmd().getCommands().length == 0, "the moved nodes, gates and heads are sent");
        r.record();
        List<BoardColumn> fewer = new ArrayList<>(board.columns());
        fewer.remove(0);
        assertFalse(TreeBoardPainter.repaint(r.cmd(), "#BoardHost", board,
                new TreeBoard(null, board.basics(), null, fewer), TreeBoardPainter.Size.BOARD, null),
                "another shape is refused");
        assertEquals(0, r.cmd().getCommands().length, "a refused repaint sends nothing");
        r.record();
        r.assertDeclared("TreeBoardPainter.repaint");
    }

    /** {@code board} with every node read, every row a step further open, and every column's words new. */
    @Nonnull
    private static TreeBoard moved(@Nonnull TreeBoard board) {
        List<BoardNode> basics = new ArrayList<>();
        for (BoardNode node : board.basics()) {
            basics.add(node.withSelected(!node.selected()));
        }
        List<BoardColumn> columns = new ArrayList<>();
        for (BoardColumn column : board.columns()) {
            List<BoardRow> rows = new ArrayList<>();
            for (BoardRow row : column.rows()) {
                List<BoardNode> nodes = new ArrayList<>();
                for (BoardNode node : row.nodes()) {
                    nodes.add(node.withSelected(!node.selected()));
                }
                rows.add(new BoardRow(row.gate(), row.state() == BoardRow.State.OPEN ? BoardRow.State.OPEN
                        : BoardRow.State.NEXT, nodes));
            }
            columns.add(new BoardColumn(column.id(), Message.raw("Renamed"), "#9a7bc8", Message.raw("1 point"),
                    Message.raw("Next"), rows));
        }
        return new TreeBoard(null, basics, Message.raw("Line"), columns);
    }

    /** The banner in a full paint (layers, way back, picture, badge, line, bar, figures) and a repaint; the accent bar. */
    @Test
    void theBannerAndTheAccentBarPaintersAddressOnlyDeclaredIds() throws IOException {
        Recorder r = new Recorder(Map.of("#Banner", "@ZigBannerPlate", "#Bar", "@ZigAccentBar"));
        Stat figure = new Stat(Message.raw("3"), Message.raw("Points"), Tone.COLLECT);
        Plate.Layers layers = new Plate.Layers() {
            @Override
            public String artTexture() {
                return TEXTURE;
            }

            @Override
            public String fillHex() {
                return "#0a1119";
            }

            @Override
            public String skyHex() {
                return "#1a2a4a";
            }

            @Override
            public Plate.Light glow() {
                return new Plate.Light() {
                    @Override
                    public String colorHex() {
                        return "#e8a93b";
                    }

                    @Override
                    public Plate.Box box() {
                        return new MedallionPainter.Box(10, 0, 100, 100);
                    }
                };
            }

            @Override
            public List<? extends Plate.Picture> pictures() {
                return List.of();
            }
        };
        Banner full = new Banner(Message.raw("Back"), Picture.texture(TEXTURE), "Rare", Message.raw("Swords"),
                Pill.of(Message.raw("Prestige I"), Tone.DONE), Message.raw("Level 52"), new Progress(3, 10),
                List.of(figure, figure, figure, figure), layers);
        BannerPainter.paint(r.cmd(), r.events(), "#Banner", full, EventData.of("Action", "back"), quality -> slotLook());
        r.record();
        BannerPainter.paint(r.cmd(), r.events(), "#Banner", new Banner(null, Picture.NONE, null, Message.raw("Bare"),
                null, null, null, List.of(), null), null);
        r.record();
        BannerPainter.repaint(r.cmd(), "#Banner", full);
        r.record();
        AccentBarPainter.paint(r.cmd(), "#Bar", new Progress(3, 10), "#d08a4a", 430);
        AccentBarPainter.paint(r.cmd(), "#Bar", null, null, 430);
        r.record();
        r.assertDeclared("BannerPainter and AccentBarPainter");
    }

    /** A medallion inline in every state at both faces, its sheen played, and one appended on its own. */
    @Test
    void theMedallionPainterAddressesOnlyDeclaredIds() throws IOException {
        Recorder r = new Recorder(Map.of("#Med", "@ZigMedallion"));
        Picture picture = Picture.texture(TEXTURE);
        for (NodeState state : NodeState.values()) {
            for (int taken = 0; taken <= 3; taken++) {
                MedallionView view = new MedallionView(picture, "Rare", Message.raw("Lunge"), Message.raw("Row 5"),
                        null, taken, 3, state, taken == 0 ? Message.raw("2") : null, taken == 3, MedallionPainter.FACE);
                MedallionPainter.paint(r.cmd(), "#Med", view, quality -> slotLook());
                MedallionPainter.paint(r.cmd(), "#Med", view.withFace(MedallionPainter.FACE_SMALL));
            }
        }
        MedallionPainter.paint(r.cmd(), "#Med", MedallionView.of(picture, null, Message.raw("Many"), null, 2, 7,
                NodeState.CAN_TAKE));
        r.cmd().clear("#Meds");
        MedallionPainter.append(r.cmd(), "#Meds", MedallionView.of(picture, "Epic", Message.raw("Flow"), null, 1, 1,
                NodeState.NO_POINTS));
        r.record();
        r.assertDeclared("MedallionPainter");
    }

    /**
     * Every strip cell kind at 16 and 22 (with and without a tooltip), a ladder, a road of every marker with pays, an
     * action and a decade, and track tiles (at rest, waiting, switched off).
     */
    @Test
    void theStripRoadAndTrackTilePaintersAddressOnlyDeclaredIds() throws IOException {
        Recorder r = new Recorder(Map.of("#Ladder", "@ZigStripLadder"));
        List<StripCell> cells = new ArrayList<>();
        for (StripCell.Kind kind : StripCell.Kind.values()) {
            cells.add(new StripCell(kind, "#d08a4a", Message.raw("Tip"), null, null, false));
        }
        StripPainter.paint(r.cmd(), "#Strip", cells, false);
        StripPainter.paint(r.cmd(), "#Large", cells, true);
        List<StripCell> rungs = new ArrayList<>();
        for (StripCell.Kind kind : StripCell.Kind.values()) {
            rungs.add(StripCell.rung(kind, Message.raw("50"), Message.raw("A title"), kind == StripCell.Kind.AHEAD));
        }
        StripPainter.ladder(r.cmd(), "#Ladder", rungs);
        List<RoadEntry> entries = new ArrayList<>();
        entries.add(new RoadEntry.Head(Message.raw("Coming up")));
        DetailAction spend = new DetailAction(ActionSlot.PRIMARY, Message.raw("Spend"), ActionLook.COLLECT, "spend",
                null, true, Message.raw("Tip"));
        for (RoadEntry.Marker marker : RoadEntry.Marker.values()) {
            entries.add(new RoadEntry.Level(marker.name(), marker, "#5e93c8", Message.raw("52"), Message.raw("Tag"),
                    Message.raw("Title"), Message.raw("Meta"), List.of(PaySlot.of(Picture.item("Rare_Sword")),
                            PaySlot.of(Picture.texture(TEXTURE)).withQuality("Epic"),
                            PaySlot.oneOf(List.of(Picture.texture(TEXTURE)))), spend,
                    marker == RoadEntry.Marker.HERE, marker == RoadEntry.Marker.AHEAD));
        }
        entries.add(RoadEntry.Level.of("rank", RoadEntry.Marker.TAKEN, null, Message.raw("Friendly"), null));
        entries.add(new RoadEntry.Decade("21", Message.raw("Levels 21 to 30"), cells, Message.raw("Ten points")));
        RoadPainter.paint(r.cmd(), r.events(), "#Road", new RoadModel(entries), new RoadBindings() {
            @Override
            public EventData action(RoadEntry.Level row) {
                return EventData.of("Row", row.id());
            }

            @Override
            public EventData decade(RoadEntry.Decade decade) {
                return EventData.of("Decade", decade.id());
            }
        }, null, id -> "Rare_Sword".equals(id) ? new ItemQualityLook(3, Message.raw("Rare"), "#2770b7", SLOT_RARE)
                : null, quality -> new ItemQualityLook(4, Message.raw("Epic"), "#8b339e", SLOT_EPIC));
        TilePainter.trackTiles(r.cmd(), r.events(), "#Tiles", List.of(
                new TrackTile("a", Picture.texture(TEXTURE), Message.raw("Swords"), Message.raw("38%"),
                        Message.raw("52"), new Progress(38, 100), cells, Message.raw("51 to 60"),
                        Message.raw("3 points"), Tone.COLLECT, Pill.of(Message.raw("P1"), Tone.DONE), false),
                new TrackTile("b", Picture.NONE, Message.raw("Axes"), null, Message.raw("1"), null, List.of(), null,
                        null, Tone.NEUTRAL, null, true)), tile -> EventData.of("Track", tile.id()));
        String run = TilePainter.sideSection(r.cmd(), "#Runs", 0, Message.raw("Combat"), Message.raw("2 skills"));
        TilePainter.trackTilesCompact(r.cmd(), r.events(), run, List.of(
                new TrackTile("a", Picture.texture(TEXTURE), Message.raw("Swords"), Message.raw("38%"),
                        Message.raw("52"), new Progress(38, 100), cells, Message.raw("51 to 60"),
                        Message.raw("3 points"), Tone.COLLECT, Pill.of(Message.raw("P1"), Tone.DONE), false,
                        Pill.of(Message.raw("I"), Tone.DONE)),
                new TrackTile("b", Picture.NONE, Message.raw("Axes"), null, Message.raw("1"), null, List.of(), null,
                        null, Tone.NEUTRAL, null, true)), tile -> EventData.of("Track", tile.id()),
                tile -> Message.raw("Next"));
        r.record();
        r.assertDeclared("StripPainter, RoadPainter, TilePainter.trackTiles, sideSection and trackTilesCompact");
    }

    /**
     * Step tiles (selected, waiting, with and without every optional part) and detail cards (every part of a view, a
     * disabled and a danger button, a bare view with no button and no hint), each in a list the page owns, and a repaint
     * of both.
     */
    @Test
    void theStepTileAndDetailCardPaintersAddressOnlyDeclaredIds() throws IOException {
        Recorder r = new Recorder(Map.of());
        List<StripCell> cells = new ArrayList<>();
        for (StripCell.Kind kind : StripCell.Kind.values()) {
            cells.add(StripCell.of(kind));
        }
        List<StepTile> tiles = List.of(
                new StepTile("a", Picture.texture(TEXTURE), Message.raw("Mining"), Message.raw("2 of 4"),
                        Message.raw("54"), cells, Message.raw("+3"), Message.raw("1 ready"), Tone.AVAILABLE, true,
                        true, Message.raw("Tip")),
                new StepTile("b", Picture.NONE, Message.raw("Quests"), null, null, List.of(), null, null,
                        Tone.NEUTRAL, false, false, null));
        StepTilePainter.paint(r.cmd(), r.events(), "#Grid", tiles, tile -> EventData.of("Tile", tile.id()));
        DetailView danger = new DetailView(Picture.NONE, Message.raw("Reset"), null, null, List.of(), null, null,
                null, null, List.of(), List.of(new DetailAction(ActionSlot.PRIMARY, Message.raw("Reset"),
                        ActionLook.DANGER, "r", null, false, Message.raw("Tip"))), null);
        DetailView bare = new DetailView(Picture.NONE, Message.raw("Bare"), null, null, List.of(), null, null, null,
                null, List.of(), List.of(), null);
        DetailCardPainter.paint(r.cmd(), r.events(), "#Cards", List.of(fullView(), danger, bare),
                i -> EventData.of("Card", String.valueOf(i)), detailBindings(), null);
        r.record();
        StepTilePainter.paint(r.cmd(), r.events(), "#Grid", tiles.subList(1, 2), tile -> null);
        DetailCardPainter.paint(r.cmd(), r.events(), "#Cards", List.of(bare), i -> null, detailBindings(), null);
        r.record();
        r.assertDeclared("StepTilePainter and DetailCardPainter");
    }

    /**
     * The kit gallery's third view: its bindings, the frame's hero, and every new painter it runs, walked against its own
     * document and the band frame it sits on.
     */
    @Test
    void theGallerysNewPiecesAddressOnlyIdsItsDocumentsDeclare() throws IOException {
        String frames = KitDocs.document("Common/ZigFrames.ui");
        Recorder track = new Recorder(Map.of(), KitDocs.document(KitGalleryTrack.TEMPLATE) + "\n"
                + KitDocs.template(frames, "@ZigDecoratedFrame") + "\n" + KitDocs.template(frames, "@ZigBand"));
        KitGalleryTrack.bind(track.events());
        KitGalleryTrack.paint(track.cmd(), track.events(), null);
        track.record();
        track.assertDeclared("the kit gallery's new pieces");
    }

    @Nonnull
    private static ItemQualityLook slotLook() {
        return new ItemQualityLook(3, Message.raw("Rare"), "#2770b7", SLOT_RARE);
    }

    /**
     * The owner leaf row (an owner form's setting): a typed setting with a hint and a switch picked from a dropdown,
     * each appended and bound, then repainted in place as a save or a reset repaints them.
     */
    @Test
    void theFormLeafPainterAddressesOnlyDeclaredIds() throws IOException {
        Recorder r = new Recorder(Map.of());
        r.cmd().clear("#Fields");
        FormLeaf typed = new FormLeaf(Message.raw("Cap"), Message.raw("The most a boost adds"), FormLeaf.Control.FIELD,
                "200", List.of(), Message.raw("Without your setting: 200"), false, Message.raw("Default"),
                Message.raw("Reset"));
        FormLeaf picked = new FormLeaf(Message.raw("Strongest only"), null, FormLeaf.Control.CHOICE, "on",
                List.of(new DropdownEntryInfo(LocalizableString.fromString("On"), "on"),
                        new DropdownEntryInfo(LocalizableString.fromString("Off"), "off")),
                Message.raw("Without your setting: Off"), true, Message.raw("Set here"), Message.raw("Reset"));
        String first = FormLeafPainter.append(r.cmd(), r.events(), "#Fields", 0, typed,
                EventData.of("Action", "field").append("Field", "0"), EventData.of("Action", "reset"), null);
        String second = FormLeafPainter.append(r.cmd(), r.events(), "#Fields", 1, picked,
                EventData.of("Action", "field").append("Field", "1"), EventData.of("Action", "reset"), null);
        r.record();
        FormLeafPainter.paint(r.cmd(), first, typed.with("300", true, Message.raw("Set here")), null);
        FormLeafPainter.paint(r.cmd(), second, picked.with("", false, Message.raw("Default")), null);
        r.record();
        r.assertDeclared("FormLeafPainter");
    }

    /**
     * The owner menu, walked against its own document and the band frame: two sections of tiles (with a line and an
     * item, and with neither), the same menu repainted in place after a tile acted, a status line, an empty menu and a
     * refused one; then the owner form from a form file with a heading, a note and a setting of every kind, the same
     * form repainted in place, a status line, its audit's count and its preview, and a refusal.
     */
    @Test
    void theOwnerMenuAndTheOwnerFormAddressOnlyIdsTheirDocumentsDeclare() throws IOException {
        String frames = KitDocs.document("Common/ZigFrames.ui");
        String band = KitDocs.template(frames, "@ZigDecoratedFrame") + "\n" + KitDocs.template(frames, "@ZigBand");

        Recorder menu = new Recorder(Map.of(), KitDocs.document(OwnerMenuPaint.PAGE_TEMPLATE) + "\n" + band);
        OwnerMenuPaint.bind(menu.events());
        OwnerTile full = OwnerTile.screen("ziggfreedcommon", "a", Message.raw("A"), viewer -> true)
                .line(Message.raw("A line")).icon("Coin");
        OwnerTile bare = OwnerTile.action("ziggfreedcommon", "b", Message.raw("B"), viewer -> null);
        OwnerMenuPaint.paint(menu.cmd(), menu.events(), List.of(
                new OwnerMenu.Section("ziggfreedcommon", Message.raw("CommonLib"), List.of(full, bare)),
                new OwnerMenu.Section("yourmod", Message.raw("Your Mod"), List.of(full))),
                Message.raw("Reloaded"), false);
        menu.record();
        OwnerMenuPaint.clearForRepaint(menu.cmd());
        OwnerMenuPaint.paint(menu.cmd(), menu.events(), List.of(
                new OwnerMenu.Section("ziggfreedcommon", Message.raw("CommonLib"), List.of(bare, full))),
                Message.raw("Reloaded again"), false, OwnerMenuPaint.HelpButton.OFFERED);
        menu.record();
        OwnerMenuPaint.paint(menu.cmd(), menu.events(), List.of(), null, false);
        OwnerMenuPaint.refused(menu.cmd());
        OwnerMenuPaint.status(menu.cmd(), Message.raw("That screen did not open"), true);
        menu.record();
        menu.assertDeclared("the owner menu");

        Recorder form = new Recorder(Map.of(), KitDocs.document(OwnerFormPaint.PAGE_TEMPLATE) + "\n" + band);
        OwnerFormPaint.bind(form.events());
        OwnerFormPlan plan = OwnerFormPlan.read(ownerForm());
        List<String> rows = OwnerFormPaint.paint(form.cmd(), form.events(), plan, null);
        form.record();
        assertTrue(rows.size() == 7, "every setting of every kind is a row: " + rows);
        // A write that moved other rows: the same form again, in place.
        OwnerFormPaint.clearForRepaint(form.cmd());
        OwnerFormPaint.paint(form.cmd(), form.events(), plan, null);
        form.record();
        FormLeafPainter.paint(form.cmd(), rows.get(0), OwnerFormPaint.leaf(plan.settings().get(0), "5", true), null);
        OwnerFormPaint.status(form.cmd(), Message.raw("Saved"), false);
        OwnerFormPaint.audit(form.cmd(), 2);
        OwnerFormPaint.audit(form.cmd(), 0);
        OwnerFormPaint.audit(form.cmd(), null);
        OwnerFormPaint.preview(form.cmd(), Message.raw("Level 10 at 14k"));
        OwnerFormPaint.preview(form.cmd(), null);
        OwnerFormPaint.refused(form.cmd(), Message.raw("Gone"));
        form.record();
        form.assertDeclared("the owner form");
    }

    /**
     * The owner menu's Help, walked against the menu's document and the band: the button offering Help, then the menu
     * showing it (and an empty one); then a tile's help page with two topics and its Open, one with no Open, its status
     * line and a refusal.
     */
    @Test
    void theOwnerMenusHelpAndAHelpPageAddressOnlyIdsTheirDocumentsDeclare() throws IOException {
        String frames = KitDocs.document("Common/ZigFrames.ui");
        String band = KitDocs.template(frames, "@ZigDecoratedFrame") + "\n" + KitDocs.template(frames, "@ZigBand");

        Recorder menu = new Recorder(Map.of(), KitDocs.document(OwnerMenuPaint.PAGE_TEMPLATE) + "\n" + band);
        OwnerMenuPaint.bind(menu.events());
        OwnerTile helped = OwnerTile.screen("ziggfreedcommon", "a", Message.raw("A"), viewer -> true)
                .help(OwnerHelp.topic("yourmod.help.a"));
        OwnerMenuPaint.paint(menu.cmd(), menu.events(), List.of(
                new OwnerMenu.Section("ziggfreedcommon", Message.raw("CommonLib"), List.of(helped))),
                null, false, OwnerMenuPaint.HelpButton.OFFERED);
        menu.record();
        OwnerMenuPaint.paint(menu.cmd(), menu.events(), List.of(
                new OwnerMenu.Section("ziggfreedcommon", Message.raw("CommonLib"), List.of(helped))),
                null, false, OwnerMenuPaint.HelpButton.SHOWING);
        menu.record();
        OwnerMenuPaint.paint(menu.cmd(), menu.events(), List.of(), null, false, OwnerMenuPaint.HelpButton.SHOWING);
        OwnerMenuPaint.refused(menu.cmd());
        menu.record();
        menu.assertDeclared("the owner menu's Help");

        Recorder help = new Recorder(Map.of(), KitDocs.document(OwnerHelpPaint.PAGE_TEMPLATE) + "\n" + band);
        OwnerHelpPaint.bind(help.events());
        OwnerHelpPaint.paint(help.cmd(), Message.raw("A"), Message.raw("A line"),
                List.of(OwnerHelp.topic("yourmod.help.a"), OwnerHelp.topic("yourmod.help.b")), true);
        help.record();
        OwnerHelpPaint.status(help.cmd(), Message.raw("That screen did not open"), true);
        OwnerHelpPaint.refused(help.cmd(), Message.raw("Gone"));
        help.record();
        Recorder bare = new Recorder(Map.of(), KitDocs.document(OwnerHelpPaint.PAGE_TEMPLATE) + "\n" + band);
        OwnerHelpPaint.paint(bare.cmd(), Message.raw("B"), null, List.of(OwnerHelp.topic("yourmod.help.b")), false);
        bare.record();
        help.assertDeclared("a tile's help page");
        bare.assertDeclared("a tile's help page with no Open");
    }

    /**
     * A form of the Entries shape, walked against the form's document and the band: its list (a named entry the owner's
     * file sets, one only the owner's file holds, one at its default; an entry without the Having path left off), the
     * add line, the empty list, then one entry's settings under their hero line.
     */
    @Test
    void theOwnerFormsEntriesListAddressesOnlyIdsItsDocumentsDeclare() throws IOException {
        String frames = KitDocs.document("Common/ZigFrames.ui");
        String band = KitDocs.template(frames, "@ZigDecoratedFrame") + "\n" + KitDocs.template(frames, "@ZigBand");
        Path file = Files.createTempFile("owner-entries", ".json");
        Files.writeString(file, "{ \"Named_One\": { \"Percent\": 75.0 }, \"Owners_Own\": { \"Reusable\": {} } }",
                StandardCharsets.UTF_8);
        Map<String, BsonDocument> docs = new LinkedHashMap<>();
        docs.put("Named_One", BsonDocument.parse("{ \"Reusable\": {}, \"Text\": { \"TitleKey\": \"yourmod.named\" } }"));
        docs.put("Owners_Own", BsonDocument.parse("{ \"Reusable\": {} }"));
        docs.put("Plain_One", BsonDocument.parse("{ \"Reusable\": {}, \"Percent\": 50.0 }"));
        docs.put("Not_Listed", BsonDocument.parse("{ \"Percent\": 1.0 }"));
        OwnerFileBindings.register(OwnerFileBinding.builder("yourmod/entries.json", () -> file)
                .entries(new OwnerFileBinding.Entries() {
                    @Override
                    @Nonnull
                    public List<String> ids() {
                        return List.copyOf(docs.keySet());
                    }

                    @Override
                    public boolean hasBelow(@Nonnull String id) {
                        return !"Owners_Own".equals(id);
                    }

                    @Override
                    @Nullable
                    public BsonDocument resolved(@Nonnull String id) {
                        return docs.get(id);
                    }

                    @Override
                    public boolean accepts(@Nullable String id) {
                        return AbstractKeyedAssetConfig.isOwnerEntryId(id);
                    }

                    @Override
                    public boolean put(@Nonnull Path at, @Nonnull String id, @Nonnull Map<String, Object> leaves) {
                        return false;
                    }

                    @Override
                    public boolean remove(@Nonnull Path at, @Nonnull String id) {
                        return false;
                    }
                }).reserved("$Enabled").build());
        try {
            Recorder list = new Recorder(Map.of(), KitDocs.document(OwnerFormPaint.PAGE_TEMPLATE) + "\n" + band);
            OwnerFormPaint.bind(list.events());
            OwnerFormAsset form = entriesForm("Reusable");
            OwnerFormEntries read = OwnerFormEntries.read(form);
            assertTrue(read.rows().size() == 3, "every entry holding the Having path is a row: " + read.rows());
            OwnerFormPaint.paintEntries(list.cmd(), list.events(), read, null);
            list.record();
            OwnerFormPaint.status(list.cmd(), Message.raw("Added"), false);
            list.record();
            // A row's Reset or Remove: the list again, in place.
            OwnerFormPaint.clearForRepaint(list.cmd());
            OwnerFormPaint.paintEntries(list.cmd(), list.events(), read, null);
            OwnerFormPaint.status(list.cmd(), Message.raw("Removed"), false);
            list.record();
            list.assertDeclared("the owner form's entries list");

            Recorder empty = new Recorder(Map.of(), KitDocs.document(OwnerFormPaint.PAGE_TEMPLATE) + "\n" + band);
            OwnerFormEntries none = OwnerFormEntries.read(entriesForm("Nothing"));
            assertTrue(none.rows().isEmpty(), "no entry holds the path");
            OwnerFormPaint.paintEntries(empty.cmd(), empty.events(), none, null);
            empty.record();
            empty.assertDeclared("the owner form's empty entries list");

            Recorder entry = new Recorder(Map.of(), KitDocs.document(OwnerFormPaint.PAGE_TEMPLATE) + "\n" + band);
            OwnerFormPaint.bind(entry.events());
            OwnerFormPlan plan = OwnerFormPlan.read(form, "Named_One");
            List<String> rows = OwnerFormPaint.paint(entry.cmd(), entry.events(), plan, null, Message.raw("Editing"));
            entry.record();
            assertTrue(rows.size() == 1 && "Named_One".equals(plan.entryId())
                    && "Percent".equals(plan.settings().get(0).field().writePath()),
                    "one entry's settings write inside the entry: " + plan.settings());
            entry.assertDeclared("one entry's settings");

            // The file's own reserved setting (a switch for every entry at once) above the list, with Save.
            OwnerFormAsset switched = entriesForm("Reusable", true);
            OwnerFormPlan fileOwn = OwnerFormPlan.read(switched, null, setting -> true);
            assertTrue(fileOwn.settings().size() == 1
                    && "$Enabled".equals(fileOwn.settings().get(0).field().writePath()),
                    "the list carries the file's own reserved setting alone: " + fileOwn.settings());
            assertTrue(OwnerFormPlan.read(switched, "Named_One").settings().stream()
                    .noneMatch(setting -> setting.field().writePath().startsWith("$")),
                    "one entry's settings never carry the file's own");
            Recorder above = new Recorder(Map.of(), KitDocs.document(OwnerFormPaint.PAGE_TEMPLATE) + "\n" + band);
            OwnerFormPaint.bind(above.events());
            List<String> own = OwnerFormPaint.paintEntries(above.cmd(), above.events(), OwnerFormEntries.read(switched),
                    fileOwn, null);
            above.record();
            assertTrue(own.size() == 1, "the switch is one row above the entries: " + own);
            FormLeafPainter.paint(above.cmd(), own.get(0), OwnerFormPaint.leaf(fileOwn.settings().get(0), "off", true),
                    null);
            OwnerFormPaint.status(above.cmd(), Message.raw("Saved"), false);
            above.record();
            above.assertDeclared("the owner form's entries list with the file's own setting above it");
        } finally {
            OwnerFileBindings.clearForTests();
            Files.deleteIfExists(file);
        }
    }

    @Nonnull
    private static OwnerFormAsset entriesForm(@Nonnull String having) throws IOException {
        return entriesForm(having, false);
    }

    /** {@link #entriesForm(String)}, with a section holding the file's own reserved switch first when {@code own}. */
    @Nonnull
    private static OwnerFormAsset entriesForm(@Nonnull String having, boolean own) throws IOException {
        String json = """
                { "Title": "yourmod.form", "File": "yourmod/entries.json",
                  "Entries": { "Having": "HAVING", "Gate": "Reusable.Requires", "Name": "Text.TitleKey", "Remove": true,
                               "Add": true },
                  "Sections": [ OWN{ "Fields": [ { "Path": "Percent", "Kind": "Number", "Label": "yourmod.percent" } ] } ]
                }
                """.replace("HAVING", having).replace("OWN", own ? "{ \"Heading\": \"yourmod.all\", \"Fields\": [ "
                + "{ \"Path\": \"$Enabled\", \"Kind\": \"Switch\", \"Label\": \"yourmod.all\" } ] }, " : "");
        AssetExtraInfo.Data data = new AssetExtraInfo.Data(OwnerFormAsset.class, "Your_Entries", null);
        return OwnerFormAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), null,
                new AssetExtraInfo<>(data));
    }

    @Nonnull
    private static OwnerFormAsset ownerForm() throws IOException {
        String json = """
                { "Title": "yourmod.form", "Description": "yourmod.form.line", "File": "yourmod/none.json",
                  "Entry": "Default",
                  "Sections": [
                    { "Heading": "yourmod.head", "Note": "yourmod.note",
                      "Fields": [ { "Path": "Cap", "Kind": "Number", "Label": "yourmod.cap", "Hint": "yourmod.hint" },
                                  { "Path": "Limits.Max", "Kind": "Whole", "Min": 0, "Max": 5 },
                                  { "Path": "Share", "Kind": "Chance" },
                                  { "Path": "Name", "Kind": "Text" },
                                  { "Path": "Ids", "Kind": "List" } ] },
                    { "Fields": [ { "Path": "On", "Kind": "Switch" },
                                  { "Path": "Mode", "Kind": "Choice",
                                    "Choices": [ { "Value": "Fast", "Label": "yourmod.fast" }, { "Value": "Slow" } ] } ] }
                  ] }
                """;
        AssetExtraInfo.Data data = new AssetExtraInfo.Data(OwnerFormAsset.class, "Your_Form", null);
        return OwnerFormAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), null,
                new AssetExtraInfo<>(data));
    }

    @Test
    void aPageScopeRefusesAnIdItsDocumentLacks() throws IOException {
        Recorder r = new Recorder(Map.of(), KitDocs.document(KitGallery.PANEL_TEMPLATE));
        r.cmd().set("#GalleryBandButon.Visible", true);
        r.record();
        assertTrue(r.failures().size() == 1, "a typo in a page's own id fails: " + r.failures());
    }

    @Test
    void theAuditCatchesAnUndeclaredId() throws IOException {
        Recorder r = new Recorder(Map.of("#Page", "@ZigDetailPage"));
        r.cmd().set("#Page #DTitel.TextSpans", Message.raw("typo"));
        r.cmd().append("#List", RowSize.STANDARD.template());
        r.cmd().set("#List[0] #Select #Subtitle.Visible", true);
        r.record();
        List<String> failures = r.failures();
        assertTrue(failures.size() == 2, "a typo and an id the row never declares both fail: " + failures);
    }

    // ---------------------------------------------------------------------------------------------

    /**
     * Records commands and bindings across several builders (a paint, then its partial updates) and walks every
     * selector against the documents.
     */
    private static final class Recorder {

        private final Map<String, String> inline;
        private final Map<String, List<String>> appended = new HashMap<>();
        private final List<String> failures = new ArrayList<>();
        private UICommandBuilder cmd = new UICommandBuilder();
        private UIEventBuilder events = new UIEventBuilder();
        private final String kit;
        /** The page's own document (and its frame), when the page is one the kit ships; null for a painter alone. */
        @Nullable
        private final String page;

        Recorder(@Nonnull Map<String, String> inline) throws IOException {
            this(inline, null);
        }

        Recorder(@Nonnull Map<String, String> inline, @Nullable String page) throws IOException {
            this.inline = inline;
            this.page = page;
            StringBuilder templates = new StringBuilder();
            for (String document : TEMPLATE_DOCUMENTS) {
                templates.append(KitDocs.document(document)).append('\n');
            }
            this.kit = templates.toString();
        }

        UICommandBuilder cmd() {
            return cmd;
        }

        UIEventBuilder events() {
            return events;
        }

        /** Walk what the current builders hold, in order, and start fresh ones for the next update. */
        void record() throws IOException {
            for (CustomUICommand command : cmd.getCommands()) {
                if (command.type == CustomUICommandType.Clear) {
                    check(command.selector);
                    appended.put(command.selector, new ArrayList<>());
                } else if (command.type == CustomUICommandType.Append) {
                    check(command.selector);
                    appended.computeIfAbsent(command.selector, s -> new ArrayList<>()).add(command.text);
                } else {
                    check(command.selector);
                }
            }
            // A binding targets the document as this update leaves it (a later repaint may clear what it bound).
            for (CustomUIEventBinding binding : events.getEvents()) {
                check(binding.selector);
            }
            cmd = new UICommandBuilder();
            events = new UIEventBuilder();
        }

        List<String> failures() {
            return failures;
        }

        void assertDeclared(@Nonnull String what) {
            List<String> all = failures();
            assertTrue(all.isEmpty(), what + " addresses ids its documents do not declare:\n" + String.join("\n", all));
        }

        private void check(@Nonnull String selector) throws IOException {
            String why = resolve(selector);
            if (why != null) {
                failures.add(selector + "  <-  " + why);
            }
        }

        /** Why {@code selector} names something its document does not declare, or null when it all resolves. */
        @Nullable
        private String resolve(@Nonnull String selector) throws IOException {
            String[] tokens = selector.trim().split(" +");
            String prefix = "";
            String scope = null;
            for (int i = 0; i < tokens.length; i++) {
                Matcher m = SEGMENT.matcher(tokens[i]);
                if (!m.matches()) {
                    return "unreadable segment " + tokens[i];
                }
                if (m.group(3) != null && i < tokens.length - 1) {
                    return "a property before the last segment";
                }
                String id = "#" + m.group(1);
                if (i == 0) {
                    String template = inline.get(id);
                    if (template != null) {
                        scope = expand(KitDocs.template(kit, template));
                    } else if (page != null) {
                        if (!KitDocs.declares(page, id)) {
                            return id + " is not declared in the page's document or its frame";
                        }
                        scope = scopeOf(page, id);
                    } else {
                        scope = null;
                    }
                } else {
                    if (scope == null) {
                        return id + " would sit in the page's own document, which no painter addresses";
                    }
                    if (VANILLA.equals(scope)) {
                        return id + " reaches inside a vanilla template";
                    }
                    if (!KitDocs.declares(scope, id)) {
                        return id + " is not declared there";
                    }
                    scope = scopeOf(scope, id);
                }
                prefix = prefix.isEmpty() ? id : prefix + " " + id;
                String indexes = m.group(2);
                if (!indexes.isEmpty()) {
                    int index = Integer.parseInt(indexes.substring(1, indexes.indexOf(']')));
                    List<String> templates = appended.get(prefix);
                    if (templates == null || index >= templates.size()) {
                        return prefix + "[" + index + "] was never appended";
                    }
                    scope = expand(KitDocs.document(templates.get(index)));
                    prefix = prefix + indexes;
                }
            }
            return null;
        }

        /**
         * The scope {@code id} opens inside {@code in}: a vanilla template's (never reached into), a kit template's
         * body with the instance's own block, or its own block.
         */
        @Nonnull
        private String scopeOf(@Nonnull String in, @Nonnull String id) {
            String type = KitDocs.type(in, id);
            String block = KitDocs.block(in, id);
            if (type.startsWith("$C.")) {
                return VANILLA;
            }
            if (type.contains("@")) {
                return expand(KitDocs.template(kit, type.substring(type.indexOf('@'))) + block);
            }
            return expand(block);
        }

        /** {@code scope} with the body of every inline kit template instantiated in it, recursively. */
        @Nonnull
        private String expand(@Nonnull String scope) {
            StringBuilder out = new StringBuilder(scope);
            Set<String> seen = new HashSet<>();
            int from = 0;
            while (true) {
                Matcher m = INSTANCE.matcher(out);
                if (!m.find(from)) {
                    return out.toString();
                }
                from = m.end();
                String name = "@" + m.group(1);
                if (seen.add(name) && KitDocs.defines(kit, name)) {
                    out.append('\n').append(KitDocs.template(kit, name));
                }
            }
        }
    }

    @Nonnull
    private static LedgerRow full(@Nonnull String id, @Nonnull Mark mark) {
        // A meta glyph walks every #Kind child; the featured accent paints the bar.
        return new LedgerRow(id, Message.raw(id), Message.raw("meta"), Picture.texture(TEXTURE), Tone.ACTIVE,
                Message.raw("In progress"), Message.raw("10"), new Progress(1, 4), mark, true, MetaGlyph.CLOCK,
                RowAccent.FEATURED);
    }

    @Nonnull
    private static DetailView fullView() {
        List<DetailLine> lines = new ArrayList<>();
        for (Tick tick : Tick.values()) {
            lines.add(new DetailLine(Picture.texture(TEXTURE), Message.raw(tick.name()), Message.raw("1 / 2"),
                    Pill.of(Message.raw("Waiting"), Tone.COLLECT), tick, "line" + tick.ordinal(), tick == Tick.CURRENT));
        }
        lines.add(DetailLine.of(Picture.tooltipItem("No_Such_Item").or(Picture.texture(TEXTURE)),
                Message.raw("Reward")));
        lines.add(DetailLine.of(Picture.NONE, Message.raw("Waiting")).withCount(Message.raw("+5")).withDimmed(true));
        DetailBlock block = new DetailBlock("b", Message.raw("Objectives"), Message.raw("In order"), lines);
        List<DetailAction> actions = List.of(
                new DetailAction(ActionSlot.PRIMARY, Message.raw("Collect"), ActionLook.COLLECT, "c", null, true, null),
                new DetailAction(ActionSlot.SECONDARY, Message.raw("Track"), ActionLook.NORMAL, "t", null, true,
                        Message.raw("Tip")),
                new DetailAction(ActionSlot.DANGER, Message.raw("Abandon"), ActionLook.DANGER, "a", null, false, null));
        return new DetailView(Picture.texture(TEXTURE), Message.raw("Title"), Message.raw("Meta"),
                Message.raw("Sub"), List.of(Pill.of(Message.raw("Feat"), Tone.DONE),
                        new Pill(Message.raw("Season"), Tone.LIVE, "#c0582a")),
                new DetailToggle(Message.raw("Pin"), false, "pin", Message.raw("Tip")), new Progress(1, 3),
                null, Message.raw("Lead"), List.of(block), actions, Message.raw("Hint"));
    }

    @Nonnull
    private static LedgerBindings ledgerBindings() {
        return new LedgerBindings() {
            @Override
            public EventData row(LedgerSection s, LedgerRow r) {
                return EventData.of("Row", r.id());
            }

            @Override
            public EventData section(LedgerSection s) {
                return EventData.of("Section", s.id());
            }

            @Override
            public EventData showMore(LedgerSection s) {
                return EventData.of("More", s.id());
            }
        };
    }

    @Nonnull
    private static DetailBindings detailBindings() {
        return new DetailBindings() {
            @Override
            public EventData line(DetailBlock b, DetailLine l) {
                return EventData.of("Open", l.selectId());
            }

            @Override
            public EventData toggle(DetailToggle t) {
                return EventData.of("Action", t.actionId());
            }
        };
    }
}
