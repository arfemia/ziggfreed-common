package com.ziggfreed.common.ui.kit;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiFunction;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;

import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.ui.UiRetint;
import com.ziggfreed.common.ui.icon.ItemQualityLook;
import com.ziggfreed.common.ui.menu.MenuPalette;

/**
 * Paints tile grids: category tiles ({@code Pages/ZigCollectionTile.ui}), keepsake shelves
 * ({@code Pages/ZigKeepsakeTile.ui}), statistic tiles ({@code Pages/ZigStatTile.ui}, the figure tile on the game's
 * panel patch), item slots, pay slots and chest slots (one template, {@code Pages/ZigItemSlotTile.ui}, each showing
 * one background layer), wares ({@code Pages/ZigWareTile.ui}) and reward cards
 * ({@code Pages/ZigRewardCard.ui}, with {@code Pages/ZigRewardDivider.ui} between a run that is not items and the
 * items), the last two under titled runs ({@code Pages/ZigTileSection.ui}, or {@code Pages/ZigTileSectionSide.ui} with
 * the heading at the side), and track tiles ({@code Pages/ZigTrackTile.ui}, a track on a menu of tracks, its strip of
 * ten levels painted by {@link StripPainter}; or {@code Pages/ZigTrackTileCompact.ui}, the same record at a glance).
 * Each tile call clears its grid and appends
 * one template per tile, so a grid is repainted whole (in a build, or a partial update that binds only the tiles it
 * appended).
 *
 * <p>Selectors: a category tile's button {@code grid[i] #Tile}, a keepsake {@code shelf[i] #Keep} (its three
 * background layers {@code #KeepEarned}, {@code #KeepToEarn}, {@code #KeepMissed}, exactly one shown), a statistic
 * {@code grid[i] #StatTile}, an item slot {@code grid[i] #Slot} (its three background layers {@code #SlotOwned},
 * {@code #SlotSeen}, {@code #SlotHidden}, exactly one shown), a ware's button {@code grid[i] #Ware}, a reward card's
 * two faces {@code grid[i] #ItemCard} and {@code grid[i] #PlainCard} (exactly one shown; a gold card's own size set on
 * {@code grid[i]}'s whole Anchor), a section's grid {@code list[i] #SecGrid}, a track tile's button {@code grid[i] #Tile}
 * (either size).
 */
public final class TilePainter {

    public static final String COLLECTION_TEMPLATE = "Pages/ZigCollectionTile.ui";
    public static final String KEEPSAKE_TEMPLATE = "Pages/ZigKeepsakeTile.ui";
    public static final String STAT_TEMPLATE = "Pages/ZigStatTile.ui";
    public static final String ITEM_SLOT_TEMPLATE = "Pages/ZigItemSlotTile.ui";
    public static final String WARE_TEMPLATE = "Pages/ZigWareTile.ui";
    public static final String SECTION_TEMPLATE = "Pages/ZigTileSection.ui";
    public static final String REWARD_CARD_TEMPLATE = "Pages/ZigRewardCard.ui";
    public static final String REWARD_DIVIDER_TEMPLATE = "Pages/ZigRewardDivider.ui";
    public static final String TRACK_TEMPLATE = "Pages/ZigTrackTile.ui";
    public static final String TRACK_COMPACT_TEMPLATE = "Pages/ZigTrackTileCompact.ui";
    public static final String SECTION_SIDE_TEMPLATE = "Pages/ZigTileSectionSide.ui";

    /**
     * A compact track tile's size, the gap under it and the gap to its right ({@code Pages/ZigTrackTileCompact.ui}'s
     * root Anchor), so a row of them is {@code TRACK_COMPACT_HEIGHT + TRACK_COMPACT_GAP} high (60 + 4 = 64) and five
     * take 5 x (210 + 8) = 1090 across. The gap between rows is the smaller, so a menu's every track fits one screen.
     */
    public static final int TRACK_COMPACT_WIDTH = 210;
    public static final int TRACK_COMPACT_HEIGHT = 60;
    public static final int TRACK_COMPACT_GAP = ZigTokens.SPACE_1;
    public static final int TRACK_COMPACT_RIGHT_GAP = ZigTokens.SPACE_2;

    /**
     * The least height of a run headed at the side ({@code Pages/ZigTileSectionSide.ui}): its heading column, the
     * padding over the heading, the heading and its two meta lines. The gap under a run is {@link #SIDE_RUN_GAP}.
     */
    public static final int SIDE_HEADING_HEIGHT = 64;
    public static final int SIDE_RUN_GAP = ZigTokens.SPACE_1;

    /**
     * A gold card's size (a reward card showing its gold face): five a row in a reward chest's 596px grid with the
     * template's 8px gaps, where an item's card keeps the template's own 140 x 172, four a row. The gold face's parts
     * ({@code #PlainBody} in {@code Pages/ZigRewardCard.ui}) are laid out for it: its height holds the reward's own
     * line on three lines.
     */
    public static final int GOLD_CARD_WIDTH = 110;
    public static final int GOLD_CARD_HEIGHT = 168;

    /**
     * The game's item qualities, by their own ids, a reward card wears the looping sheen ({@code #Shine}) between, both
     * in, by rank.
     */
    static final String SHINE_FROM = "Epic";
    static final String SHINE_TO = "Legendary";

    /** One reward card face's own ids for the parts both faces share ({@link #paintFace}). */
    private record FaceIds(@Nonnull String source, @Nonnull String slotBack, @Nonnull String shine,
            @Nonnull String word) {
    }

    private static final FaceIds ITEM_FACE = new FaceIds("#Source", "#SlotBack", "#Shine", "#Rarity");
    private static final FaceIds PLAIN_FACE = new FaceIds("#PlainSource", "#PlainSlotBack", "#PlainShine",
            "#PlainRarity");

    /**
     * Whether a category tile underway wears its completion ring ({@code #Ring}, vanilla's
     * {@code CircularProgressBar}) beside its bar. The one switch: false leaves the bar alone.
     */
    static final boolean RINGS = true;

    private TilePainter() {
    }

    /**
     * Category tiles into {@code grid}: picture, name, count, bar, the check and complete style when complete (the
     * completion ring while underway), the pill, the accent strip (clamped to the row contrast floor), the "new"
     * mark, the scrim over a dimmed picture, the count line in its tone's ink and the hover tooltip; each tile bound to
     * {@code binding}'s answer (null leaves it unbound).
     */
    public static void collection(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String grid,
            @Nonnull List<CollectionTile> tiles, @Nonnull Function<CollectionTile, EventData> binding) {
        cmd.clear(grid);
        for (int i = 0; i < tiles.size(); i++) {
            CollectionTile tile = tiles.get(i);
            cmd.append(grid, COLLECTION_TEMPLATE);
            String t = KitPaint.child(grid, i) + " #Tile";
            if (tile.complete()) {
                ZigStyles.apply(cmd, t + ".Style", ZigStyles.Name.TILE_COMPLETE, null);
            }
            KitPaint.picture(cmd, t + " #Pic", tile.picture());
            KitPaint.text(cmd, t + " #Name", tile.name());
            KitPaint.optional(cmd, t + " #Count", tile.count());
            Progress progress = tile.progress();
            cmd.set(t + " #BarTrack.Visible", progress != null);
            if (progress != null) {
                cmd.set(t + " #Bar.Value", progress.fraction());
            }
            cmd.set(t + " #Check.Visible", tile.complete());
            boolean ring = RINGS && progress != null && !tile.complete();
            cmd.set(t + " #Ring.Visible", ring);
            if (ring) {
                cmd.set(t + " #Ring.Value", progress.fraction());
            }
            Pill badge = tile.badge();
            cmd.set(t + " #Badge.Visible", badge != null);
            if (badge != null) {
                PillPainter.paint(cmd, t + " #Badge", badge);
            }
            String accent = tile.accentHex();
            cmd.set(t + " #AccentStrip.Visible", accent != null);
            if (accent != null) {
                UiRetint.fill(cmd, t + " #AccentStrip", ZigTokens.clampAccent(accent));
            }
            cmd.set(t + " #New.Visible", tile.unseen());
            cmd.set(t + " #Scrim.Visible", tile.dimmed());
            if (tile.countTone() != null) {
                cmd.set(t + " #Count.Style.TextColor", tile.countTone().textHex());
            }
            if (tile.tooltip() != null) {
                KitPaint.tooltip(cmd, t, tile.tooltip());
            }
            EventData data = binding.apply(tile);
            if (data != null) {
                events.addEventBinding(CustomUIEventBindingType.Activating, t, data);
            }
        }
    }

    /**
     * Track tiles into {@code grid} ({@code Pages/ZigTrackTile.ui}, 296 x 132, four a row in a 1220-wide grid): the
     * whole tile one button (the Memories tile, gold under the pointer), its picture, name, the line under it, its
     * level in gold, its bar (hidden without progress), its strip of ten levels ({@link StripPainter}, 16; no tooltips,
     * inside a button) and the span beside it, its state line in its tone's colour, a pill beside its level, and for a
     * track switched off for the player its veil and lock; each tile bound to {@code binding}'s answer (null leaves it
     * unbound).
     */
    public static void trackTiles(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String grid,
            @Nonnull List<TrackTile> tiles, @Nonnull Function<TrackTile, EventData> binding) {
        trackTiles(cmd, events, grid, tiles, binding, tile -> null);
    }

    /**
     * {@link #trackTiles(UICommandBuilder, UIEventBuilder, String, List, Function)} with each tile's tooltip, the whole
     * tile's (its one button holds it, so a hover anywhere shows it and a click still reaches the tile): {@code tooltip}'s
     * answer, null for none (what a track's next step does, read before the player goes to take it).
     */
    public static void trackTiles(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String grid,
            @Nonnull List<TrackTile> tiles, @Nonnull Function<TrackTile, EventData> binding,
            @Nonnull Function<TrackTile, Message> tooltip) {
        paintTracks(cmd, events, grid, tiles, binding, TRACK_TEMPLATE, TrackTile::badge, (t, tile) -> {
            KitPaint.optional(cmd, t + " #Sub", tile.sub());
            StripPainter.paintInButton(cmd, t + " #Strip", tile.strip());
            KitPaint.optional(cmd, t + " #Span", tile.span());
            KitPaint.optional(cmd, t + " #State", tile.state());
            if (tile.state() != null) {
                cmd.set(t + " #State.Style.TextColor", tile.stateTone().textHex());
            }
            return tooltip.apply(tile);
        });
    }

    /**
     * Compact track tiles into {@code grid} ({@code Pages/ZigTrackTileCompact.ui}, 210 x 60, five a row taking 1090 of a
     * 1118-wide grid, such as a {@link #sideSection}'s, room left for a shown scrollbar), from the same records the full
     * tile takes, for a menu that shows every track's level at once: the whole tile one button, its picture, name, its
     * level in gold, its bar (hidden without progress), a pill under its name (its short pill,
     * {@link TrackTile#compactPill}), the kit's gold edge when its state line is in the Collect tone (something waits,
     * {@link #waits}), and for a track switched off for the player its veil and lock. What it leaves out goes in the
     * button's tooltip, one line each: the line under the name, the state line, then {@code tooltip}'s answer (null for
     * none). Each tile bound to {@code binding}'s answer (null leaves it unbound).
     */
    public static void trackTilesCompact(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull String grid, @Nonnull List<TrackTile> tiles, @Nonnull Function<TrackTile, EventData> binding,
            @Nonnull Function<TrackTile, Message> tooltip) {
        paintTracks(cmd, events, grid, tiles, binding, TRACK_COMPACT_TEMPLATE, TrackTile::compactPill, (t, tile) -> {
            if (waits(tile)) {
                cmd.set(t + " #Mark.Visible", true);
            }
            List<Message> lines = new ArrayList<>(3);
            for (Message line : new Message[] {tile.sub(), tile.state(), tooltip.apply(tile)}) {
                if (line != null) {
                    lines.add(line);
                }
            }
            return lines.isEmpty() ? null : Msg.lines(lines);
        });
    }

    /** Does {@code tile}'s state line say something waits (it is in the Collect tone, drawn gold)? */
    static boolean waits(@Nonnull TrackTile tile) {
        return tile.state() != null && tile.stateTone() == Tone.COLLECT;
    }

    /**
     * What both track tiles share, appended from {@code template} into {@code grid} one per record: the picture, the
     * name, the level, the bar, the pill ({@code pill}'s answer for the record, null for none), the veil and the lock,
     * then the template's own parts ({@code own}, given the tile's button and its record, answering the button's tooltip
     * or null), the tooltip, and the binding. Each tile was appended just now, so each part still reads as its template
     * draws it (the bar shown; the pill, the veil, the lock and any mark hidden): only a part that differs from that is
     * written (PAGELAG).
     */
    private static void paintTracks(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull String grid, @Nonnull List<TrackTile> tiles, @Nonnull Function<TrackTile, EventData> binding,
            @Nonnull String template, @Nonnull Function<TrackTile, Pill> pill,
            @Nonnull BiFunction<String, TrackTile, Message> own) {
        cmd.clear(grid);
        for (int i = 0; i < tiles.size(); i++) {
            TrackTile tile = tiles.get(i);
            cmd.append(grid, template);
            String t = KitPaint.child(grid, i) + " #Tile";
            KitPaint.picture(cmd, t + " #Pic", tile.picture());
            KitPaint.text(cmd, t + " #Name", tile.name());
            KitPaint.text(cmd, t + " #Level", tile.level());
            Progress progress = tile.progress();
            if (progress != null) {
                cmd.set(t + " #Bar.Value", progress.fraction());
            } else {
                cmd.set(t + " #BarTrack.Visible", false);
            }
            Pill badge = pill.apply(tile);
            if (badge != null) {
                cmd.set(t + " #Badge.Visible", true);
                PillPainter.paint(cmd, t + " #Badge", badge);
            }
            if (tile.locked()) {
                cmd.set(t + " #Veil.Visible", true);
                cmd.set(t + " #Lock.Visible", true);
            }
            Message tip = own.apply(t, tile);
            if (tip != null) {
                KitPaint.tooltip(cmd, t, tip);
            }
            EventData data = binding.apply(tile);
            if (data != null) {
                events.addEventBinding(CustomUIEventBindingType.Activating, t, data);
            }
        }
    }

    /**
     * Keepsake tiles onto {@code shelf}: the layer for its state, the picture (dimmed by the scrim unless earned),
     * the year (gold when earned), the state line (green for the highlighted, live year), the tooltip.
     */
    public static void keepsakes(@Nonnull UICommandBuilder cmd, @Nonnull String shelf,
            @Nonnull List<KeepsakeTile> tiles) {
        cmd.clear(shelf);
        for (int i = 0; i < tiles.size(); i++) {
            KeepsakeTile tile = tiles.get(i);
            cmd.append(shelf, KEEPSAKE_TEMPLATE);
            String k = KitPaint.child(shelf, i) + " #Keep";
            KeepsakeState state = tile.state();
            cmd.set(k + " #KeepEarned.Visible", state == KeepsakeState.EARNED);
            cmd.set(k + " #KeepToEarn.Visible", state == KeepsakeState.TO_EARN);
            cmd.set(k + " #KeepMissed.Visible", state == KeepsakeState.MISSED);
            KitPaint.picture(cmd, k + " #Pic", tile.picture());
            cmd.set(k + " #Scrim.Visible", state != KeepsakeState.EARNED);
            KitPaint.text(cmd, k + " #Label", tile.label());
            if (state == KeepsakeState.EARNED) {
                cmd.set(k + " #Label.Style.TextColor", ZigTokens.ACCENT);
            }
            KitPaint.text(cmd, k + " #StateLine", tile.stateLine());
            if (tile.highlighted()) {
                cmd.set(k + " #StateLine.Style.TextColor", ZigTokens.TONE_LIVE_TEXT);
            }
            if (tile.tooltip() != null) {
                KitPaint.tooltip(cmd, k, tile.tooltip());
            }
        }
    }

    /**
     * Statistic tiles into {@code grid}: picture (its slot hidden with none, so the figure takes the whole head),
     * figure (faint when it is zero, else in its tone's colour when it has one, as a header {@link Stat}'s), name,
     * caption and server line.
     */
    public static void stats(@Nonnull UICommandBuilder cmd, @Nonnull String grid, @Nonnull List<StatTile> tiles) {
        cmd.clear(grid);
        for (int i = 0; i < tiles.size(); i++) {
            StatTile tile = tiles.get(i);
            cmd.append(grid, STAT_TEMPLATE);
            String s = KitPaint.child(grid, i) + " #StatTile";
            cmd.set(s + " #Pic.Visible", KitPaint.picture(cmd, s + " #Pic", tile.picture()));
            KitPaint.text(cmd, s + " #Figure", tile.figure());
            if (tile.zero()) {
                cmd.set(s + " #Figure.Style.TextColor", ZigTokens.INK_FAINT);
            } else if (tile.tone() != null) {
                cmd.set(s + " #Figure.Style.TextColor", StatPainter.figureColour(tile.tone()));
            }
            KitPaint.text(cmd, s + " #Name", tile.name());
            KitPaint.optional(cmd, s + " #Caption", tile.caption());
            KitPaint.optional(cmd, s + " #Server", tile.serverLine());
        }
    }

    /**
     * Item slots into {@code grid}, each showing exactly one of its three layers: owned (the complete tile, its check),
     * shown but not yet had (the default tile, the picture under the scrim), or a mystery (the empty tile, its glyph,
     * no picture); a locked one wears the lock glyph ({@code #Lock}) over whichever it shows. The tooltip sits on
     * {@code #Slot}.
     */
    public static void itemSlots(@Nonnull UICommandBuilder cmd, @Nonnull String grid, @Nonnull List<ItemSlotTile> tiles) {
        cmd.clear(grid);
        for (int i = 0; i < tiles.size(); i++) {
            ItemSlotTile tile = tiles.get(i);
            cmd.append(grid, ITEM_SLOT_TEMPLATE);
            String s = KitPaint.child(grid, i) + " #Slot";
            boolean seen = !tile.owned() && !tile.mystery();
            cmd.set(s + " #SlotOwned.Visible", tile.owned());
            cmd.set(s + " #SlotSeen.Visible", seen);
            cmd.set(s + " #SlotHidden.Visible", tile.mystery());
            KitPaint.picture(cmd, s + " #Pic", tile.mystery() ? Picture.NONE : tile.picture());
            cmd.set(s + " #Scrim.Visible", seen);
            cmd.set(s + " #Check.Visible", tile.owned());
            cmd.set(s + " #Lock.Visible", tile.locked());
            cmd.set(s + " #Mystery.Visible", tile.mystery() && tile.glyph() != null);
            if (tile.mystery() && tile.glyph() != null) {
                KitPaint.text(cmd, s + " #Mystery", tile.glyph());
            }
            if (tile.tooltip() != null) {
                KitPaint.tooltip(cmd, s, tile.tooltip());
            }
        }
    }

    /**
     * Pay slots into {@code grid} (a tier card's {@code #PayGrid}, {@link TierCardPainter}, or a page's own wrapping
     * grid), one {@code Pages/ZigItemSlotTile.ui} each: the quality's slot art ({@code #SlotArt}) under the picture
     * ({@code #Pic}), or a slot of choices ({@code #Choices}, up to four pictures two by two) over the Memories tile;
     * a slot with no slot art to read sits on the Memories tile ({@code #SlotSeen}). {@code dimmed} lays the scrim over
     * every picture (a locked card's). No tooltip is set, so a slot inside a card that is one button never takes its
     * click.
     */
    public static void paySlots(@Nonnull UICommandBuilder cmd, @Nonnull String grid, @Nonnull List<PaySlot> slots,
            boolean dimmed) {
        paySlots(cmd, grid, slots, dimmed, ItemQualityLook::of, ItemQualityLook::ofQuality);
    }

    /**
     * {@link #paySlots} over injected readings: an item's quality ({@code looks}, null for an item the server does not
     * ship) and a quality's by its id ({@code qualities}, null for one it does not ship).
     */
    static void paySlots(@Nonnull UICommandBuilder cmd, @Nonnull String grid, @Nonnull List<PaySlot> slots,
            boolean dimmed, @Nonnull Function<String, ItemQualityLook> looks,
            @Nonnull Function<String, ItemQualityLook> qualities) {
        cmd.clear(grid);
        for (int i = 0; i < slots.size(); i++) {
            PaySlot slot = slots.get(i);
            cmd.append(grid, ITEM_SLOT_TEMPLATE);
            String s = KitPaint.child(grid, i) + " #Slot";
            String art = KitPaint.slotArt(slot, looks, qualities);
            cmd.set(s + " #SlotSeen.Visible", art == null);
            cmd.set(s + " #SlotArt.Visible", art != null);
            if (art != null) {
                cmd.set(s + " #SlotArt.AssetPath", art);
            }
            if (slot.isChoice()) {
                cmd.set(s + " #Choices.Visible", true);
                List<Picture> choices = slot.choices();
                for (int c = 0; c < PaySlot.MAX_CHOICES; c++) {
                    KitPaint.picture(cmd, s + " #Choice" + c, c < choices.size() ? choices.get(c) : Picture.NONE);
                }
            } else {
                KitPaint.picture(cmd, s + " #Pic", slot.picture());
            }
            cmd.set(s + " #Scrim.Visible", dimmed);
        }
    }

    /**
     * Chest slots into {@code grid}, one {@code Pages/ZigItemSlotTile.ui} each: the game's panel patch
     * ({@code #SlotFrame}) under the chest's picture ({@code #Pic}), the game's gold check hanging under it once taken
     * ({@code #Taken}), and the tooltip on {@code #Slot}.
     */
    public static void chestSlots(@Nonnull UICommandBuilder cmd, @Nonnull String grid,
            @Nonnull List<ChestSlot> chests) {
        cmd.clear(grid);
        for (int i = 0; i < chests.size(); i++) {
            ChestSlot chest = chests.get(i);
            cmd.append(grid, ITEM_SLOT_TEMPLATE);
            String s = KitPaint.child(grid, i) + " #Slot";
            cmd.set(s + " #SlotSeen.Visible", false);
            cmd.set(s + " #SlotFrame.Visible", true);
            KitPaint.picture(cmd, s + " #Pic", chest.picture());
            cmd.set(s + " #Taken.Visible", chest.taken());
            if (chest.tooltip() != null) {
                KitPaint.tooltip(cmd, s, chest.tooltip());
            }
        }
    }

    /**
     * One titled run of tiles appended into {@code list} at {@code index} (how many sections were appended there since
     * it was last cleared): its heading, and its meta at the end ({@code null} hides it), such as a shelf's countdown.
     *
     * @return the selector of the grid the run's tiles go into ({@link #wares})
     */
    @Nonnull
    public static String section(@Nonnull UICommandBuilder cmd, @Nonnull String list, int index,
            @Nonnull Message heading, @Nullable Message meta) {
        cmd.append(list, SECTION_TEMPLATE);
        String s = KitPaint.child(list, index);
        KitPaint.text(cmd, s + " #SecHead #HeadLabel", heading);
        KitPaint.optional(cmd, s + " #SecHead #Meta", meta);
        return s + " #SecGrid";
    }

    /**
     * {@link #section} with its heading at the side ({@code Pages/ZigTileSectionSide.ui}): the heading over its meta in
     * a narrow column ({@code null} hides the meta), the grid beside it, so the run costs no height of its own. For a
     * list that shows every run at once, such as a menu of tracks in compact tiles ({@link #trackTilesCompact}). The run
     * is {@code height} tall (its tiles' rows, {@link #compactRunHeight}), set as its one whole Anchor with the gap under
     * it, so its height never rests on the client sizing a row to a wrapping grid.
     *
     * @return the selector of the grid the run's tiles go into
     */
    @Nonnull
    public static String sideSection(@Nonnull UICommandBuilder cmd, @Nonnull String list, int index,
            @Nonnull Message heading, @Nullable Message meta, int height) {
        cmd.append(list, SECTION_SIDE_TEMPLATE);
        String s = KitPaint.child(list, index);
        Anchor anchor = new Anchor();
        anchor.setHeight(Value.of(Math.max(SIDE_HEADING_HEIGHT, height)));
        anchor.setBottom(Value.of(SIDE_RUN_GAP));
        cmd.setObject(s + ".Anchor", anchor);
        KitPaint.text(cmd, s + " #SecSide #HeadLabel", heading);
        KitPaint.optional(cmd, s + " #SecSide #Meta", meta);
        return s + " #SecGrid";
    }

    /**
     * How tall a run of {@code tiles} compact track tiles is, {@code perRow} to a row: its rows, each a tile and the gap
     * under it (the last row's included), and never less than the side heading ({@link #SIDE_HEADING_HEIGHT}), which
     * one row (64) just meets. A list of runs is the sum of its runs and a {@link #SIDE_RUN_GAP} under each: nine rows
     * in six runs take 9 x 64 + 6 x 4 = 600.
     */
    public static int compactRunHeight(int tiles, int perRow) {
        int rows = (Math.max(0, tiles) + Math.max(1, perRow) - 1) / Math.max(1, perRow);
        return Math.max(SIDE_HEADING_HEIGHT, rows * (TRACK_COMPACT_HEIGHT + TRACK_COMPACT_GAP));
    }

    /**
     * Ware tiles into {@code grid}: the selected look on the ware being read, picture, name, the price line (its
     * picture hidden when there is none, the amount in the danger ink when short), the pill, the scrim over a ware out
     * of reach, the lock on one behind a requirement, the tooltip; each tile bound to {@code binding}'s answer (null
     * leaves it unbound) without locking the interface, since a ware's press answers with a partial update.
     *
     * @return each tile's button selector, in order: what {@link #selectWare} takes in a later partial update
     */
    @Nonnull
    public static List<String> wares(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull String grid, @Nonnull List<WareTile> tiles, @Nonnull Function<WareTile, EventData> binding) {
        cmd.clear(grid);
        List<String> selectors = new ArrayList<>(tiles.size());
        for (int i = 0; i < tiles.size(); i++) {
            WareTile tile = tiles.get(i);
            cmd.append(grid, WARE_TEMPLATE);
            String w = KitPaint.child(grid, i) + " #Ware";
            if (tile.selected()) {
                ZigStyles.apply(cmd, w + ".Style", ZigStyles.Name.TILE_SELECTED, null);
            }
            KitPaint.picture(cmd, w + " #Pic", tile.picture());
            KitPaint.text(cmd, w + " #Name", tile.name());
            // The ware was appended just now, so each part still reads as ZigWareTile.ui draws it (the price line
            // shown; the pill, the scrim and the lock hidden): only a part that differs from that is written (PAGELAG).
            Message cost = tile.cost();
            if (cost != null) {
                KitPaint.text(cmd, w + " #Cost", cost);
                if (tile.costShort()) {
                    cmd.set(w + " #Cost.Style.TextColor", ZigTokens.TONE_DANGER_TEXT);
                }
                cmd.set(w + " #CostPic.Visible", KitPaint.picture(cmd, w + " #CostPic", tile.costPicture()));
            } else {
                cmd.set(w + " #Foot.Visible", false);
            }
            Pill badge = tile.badge();
            if (badge != null) {
                cmd.set(w + " #Badge.Visible", true);
                PillPainter.paint(cmd, w + " #Badge", badge);
            }
            if (tile.dimmed()) {
                cmd.set(w + " #Scrim.Visible", true);
            }
            if (tile.locked()) {
                cmd.set(w + " #Lock.Visible", true);
            }
            if (tile.tooltip() != null) {
                KitPaint.tooltip(cmd, w, tile.tooltip());
            }
            EventData data = binding.apply(tile);
            if (data != null) {
                events.addEventBinding(CustomUIEventBindingType.Activating, w, data, false);
            }
            selectors.add(w);
        }
        return selectors;
    }

    /** Swap a painted ware (a selector {@link #wares} answered) between its resting and its selected look. */
    public static void selectWare(@Nonnull UICommandBuilder cmd, @Nonnull String wareSelector, boolean selected) {
        ZigStyles.apply(cmd, wareSelector + ".Style",
                selected ? ZigStyles.Name.TILE_SELECTED : ZigStyles.Name.TILE, null);
    }

    /**
     * The root of the titled run {@link #section} appended into {@code list} at {@code index}: what
     * {@link #setShown} takes to show or hide the whole run, its heading with it.
     */
    @Nonnull
    public static String sectionRoot(@Nonnull String list, int index) {
        return KitPaint.child(list, index);
    }

    /**
     * A run of titled runs that folds, appended into {@code list} at {@code index}: the kit list's own section
     * ({@link LedgerPainter#SECTION_TEMPLATE}: its head a button with the chevron, the label and the count), whose
     * rows host takes titled runs of tiles ({@link #section} into {@link #foldRows}) where a list takes its rows. The
     * head is bound to {@code toggle} without locking the interface (null leaves it unbound and shows no chevron, so
     * it never looks as if it folds); closed, its runs stay appended and hidden, so {@link #openFold} in a later
     * partial update shows them again with every binding they were painted with.
     *
     * @return the fold's root, what {@link #foldRows} and {@link #openFold} take
     */
    @Nonnull
    public static String fold(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String list,
            int index, @Nonnull Message label, long count, boolean open, @Nullable EventData toggle) {
        cmd.append(list, LedgerPainter.SECTION_TEMPLATE);
        String root = KitPaint.child(list, index);
        String head = root + " #Head";
        KitPaint.text(cmd, head + " #Label", label);
        KitPaint.text(cmd, head + " #Count", Msg.num(count));
        cmd.set(head + " #Chevron.Visible", toggle != null);
        if (toggle != null) {
            events.addEventBinding(CustomUIEventBindingType.Activating, head, toggle, false);
        }
        openFold(cmd, root, open);
        return root;
    }

    /** Where a fold's titled runs go: {@link #section}'s {@code list} for each of them. */
    @Nonnull
    public static String foldRows(@Nonnull String fold) {
        return fold + " #Rows";
    }

    /** Open or close a painted fold ({@link #fold}'s root), in a build or a partial update: its chevron and its runs. */
    public static void openFold(@Nonnull UICommandBuilder cmd, @Nonnull String fold, boolean open) {
        LedgerPainter.chevron(cmd, fold + " #Head", open);
        cmd.set(foldRows(fold) + ".Visible", open);
    }

    /**
     * The kit's "Show N more" row ({@link LedgerPainter#SHOW_MORE_TEMPLATE}) appended into {@code host} at
     * {@code index}, bound to {@code binding} without locking the interface (null leaves it unbound).
     *
     * @return the row's root, what {@link #setShown} takes to hide it once what it held is shown
     */
    @Nonnull
    public static String showMore(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String host,
            int index, long more, @Nullable EventData binding) {
        cmd.append(host, LedgerPainter.SHOW_MORE_TEMPLATE);
        String root = KitPaint.child(host, index);
        KitPaint.text(cmd, root + " #More #Label", KitText.showMore(more));
        if (binding != null) {
            events.addEventBinding(CustomUIEventBindingType.Activating, root + " #More", binding, false);
        }
        return root;
    }

    /** Show or hide a painted root this painter answered ({@link #sectionRoot}, {@link #showMore}), whole. */
    public static void setShown(@Nonnull UICommandBuilder cmd, @Nonnull String root, boolean shown) {
        cmd.set(root + ".Visible", shown);
    }

    /**
     * Reward cards into {@code grid} (a titled run's wrapping grid, {@link #section}), one per line in the order given,
     * in the style of vanilla's Memories page; the whole card is one button. A line whose picture keeps its item's
     * tooltip ({@link Picture#tooltipItem}) is an item: when this server ships it, the card shows its item face, the
     * item ({@code #Slot}, an {@code ItemSlot}, its {@code .ItemId} set as vanilla's barter page sets it, whose hover
     * shows the item's own tooltip) and its words, four cards a row. Every other line, and an item this server does not
     * ship, shows the gold face on the kit's warm plate, five a row (the card takes {@link #GOLD_CARD_WIDTH} x
     * {@link #GOLD_CARD_HEIGHT} as one whole Anchor): its picture, its words under it (a reward's own line carries its
     * amount), its tooltip on the card; a line's count is not shown.
     *
     * <p>Both faces read their rarity the one way: the quality the line names ({@link DetailLine#quality}), else for
     * an item its own, drawn as that quality's slot art behind the picture, its word in its colour
     * ({@link ItemQualityLook}; hidden where the quality shows none), and a looping sheen from the game's Epic quality
     * to its Legendary; a gold card whose line names no quality shows none of the three. Over the picture each
     * face names where the reward came from: the line's tag ({@link DetailLine#tag}), its word in its tone's colour,
     * hidden for a line with none. One divider row sits before the first item that follows a line that is not one. A
     * line whose select id is set is bound to {@code binding}'s answer (null leaves it unbound) on the face it shows.
     */
    public static void rewardCards(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull String grid, @Nonnull List<DetailLine> lines, @Nonnull Function<DetailLine, EventData> binding) {
        rewardCards(cmd, events, grid, lines, binding, ItemQualityLook::of);
    }

    /** {@link #rewardCards} over an injected item quality reading (null for an item the server does not ship). */
    static void rewardCards(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String grid,
            @Nonnull List<DetailLine> lines, @Nonnull Function<DetailLine, EventData> binding,
            @Nonnull Function<String, ItemQualityLook> looks) {
        rewardCards(cmd, events, grid, lines, binding, looks, ItemQualityLook::ofQuality);
    }

    /**
     * {@link #rewardCards} over injected readings: an item's quality ({@code looks}, null for an item the server does
     * not ship) and a quality's by its id ({@code qualities}, null for one it does not ship).
     */
    static void rewardCards(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String grid,
            @Nonnull List<DetailLine> lines, @Nonnull Function<DetailLine, EventData> binding,
            @Nonnull Function<String, ItemQualityLook> looks, @Nonnull Function<String, ItemQualityLook> qualities) {
        cmd.clear(grid);
        ShineRanks shine = ShineRanks.of(qualities);
        int child = 0;
        boolean plainBefore = false;
        boolean divided = false;
        for (DetailLine line : lines) {
            Picture picture = line.picture();
            boolean item = picture.tooltip() && picture.itemId() != null;
            if (item && plainBefore && !divided) {
                cmd.append(grid, REWARD_DIVIDER_TEMPLATE);
                child++;
                divided = true;
            }
            plainBefore |= !item;
            cmd.append(grid, REWARD_CARD_TEMPLATE);
            String card = KitPaint.child(grid, child++);
            ItemQualityLook named = line.quality() == null ? null : qualities.apply(line.quality());
            ItemQualityLook own = item ? looks.apply(picture.itemId()) : null;
            String face;
            if (own != null) {
                face = card + " #ItemCard";
                cmd.set(card + " #PlainCard.Visible", false);
                cmd.set(face + " #Slot.ItemId", picture.itemId());
                KitPaint.text(cmd, face + " #ItemName", line.text());
                paintFace(cmd, face, ITEM_FACE, line, named != null ? named : own, shine);
            } else {
                face = card + " #PlainCard";
                cmd.set(card + " #ItemCard.Visible", false);
                cmd.setObject(card + ".Anchor", goldCard());
                KitPaint.picture(cmd, face + " #Pic", line.picture());
                KitPaint.text(cmd, face + " #PlainName", line.text());
                KitPaint.tooltip(cmd, face, line.tooltip());
                paintFace(cmd, face, PLAIN_FACE, line, named, shine);
            }
            EventData data = line.selectId() == null ? null : binding.apply(line);
            if (data != null) {
                events.addEventBinding(CustomUIEventBindingType.Activating, face, data);
            }
        }
    }

    /**
     * What both faces of a reward card share, shown on the face at {@code face} through its own ids ({@code ids}):
     * where the reward came from (the line's tag), and its rarity ({@link #rarity}).
     */
    private static void paintFace(@Nonnull UICommandBuilder cmd, @Nonnull String face, @Nonnull FaceIds ids,
            @Nonnull DetailLine line, @Nullable ItemQualityLook look, @Nullable ShineRanks shine) {
        cmd.set(face + ".Visible", true);
        Pill tag = line.tag();
        KitPaint.optional(cmd, face + " " + ids.source(), tag == null ? null : tag.label());
        if (tag != null) {
            cmd.set(face + " " + ids.source() + ".Style.TextColor", tag.tone().textHex());
        }
        rarity(cmd, face, ids, look, shine);
    }

    /**
     * The one rarity reading both faces of a reward card share: {@code look}'s slot art behind the picture, its word in
     * its colour ({@link #qualityWord}), and the sheen when it ranks within {@code shine} ({@link #shines}); all three
     * hidden for no look.
     */
    private static void rarity(@Nonnull UICommandBuilder cmd, @Nonnull String face, @Nonnull FaceIds ids,
            @Nullable ItemQualityLook look, @Nullable ShineRanks shine) {
        String slot = look == null ? null : look.slotTexture();
        cmd.set(face + " " + ids.slotBack() + ".Visible", slot != null);
        if (slot != null) {
            cmd.set(face + " " + ids.slotBack() + ".AssetPath", slot);
        }
        qualityWord(cmd, face + " " + ids.word(), look);
        cmd.set(face + " " + ids.shine() + ".Visible", shines(look, shine));
    }

    /**
     * Whether a card of quality {@code look} wears the sheen: it ranks within {@code shine}, the game's Epic to its
     * Legendary (a technical quality ranked above every rarity, such as a tool's, never does).
     */
    static boolean shines(@Nullable ItemQualityLook look, @Nullable ShineRanks shine) {
        return look != null && shine != null && look.rank() >= shine.from() && look.rank() <= shine.to();
    }

    /** The quality ranks a card wears the sheen between, both in; null where the game ships either end. */
    record ShineRanks(int from, int to) {

        @Nullable
        static ShineRanks of(@Nonnull Function<String, ItemQualityLook> qualities) {
            ItemQualityLook from = qualities.apply(SHINE_FROM);
            ItemQualityLook to = qualities.apply(SHINE_TO);
            return from == null || to == null ? null : new ShineRanks(from.rank(), to.rank());
        }
    }

    /** A gold card's size and gaps, the template's own gaps kept, as the one whole Anchor the client takes. */
    @Nonnull
    private static Anchor goldCard() {
        Anchor anchor = new Anchor();
        anchor.setWidth(Value.of(GOLD_CARD_WIDTH));
        anchor.setHeight(Value.of(GOLD_CARD_HEIGHT));
        anchor.setRight(Value.of(ZigTokens.SPACE_2));
        anchor.setBottom(Value.of(ZigTokens.SPACE_2));
        return anchor;
    }

    /** {@code look}'s word on the label at {@code label} in its colour ({@link #qualityInk}); hidden with none. */
    private static void qualityWord(@Nonnull UICommandBuilder cmd, @Nonnull String label,
            @Nullable ItemQualityLook look) {
        Message word = look == null ? null : look.word();
        cmd.set(label + ".Visible", word != null);
        if (word != null) {
            KitPaint.text(cmd, label, word);
            cmd.set(label + ".Style.TextColor", qualityInk(look.colour()));
        }
    }

    /**
     * A quality's word colour as painted: its own {@code TextColor} where it keeps the mark floor over the row (the
     * game colours the word the same way in its tooltip), else the body ink, never the kit's gold, which would read as
     * a better tier than it is.
     */
    @Nonnull
    static String qualityInk(@Nullable String colour) {
        if (colour == null || !UiRetint.isSixDigitHex(colour)) {
            return ZigTokens.INK_BODY;
        }
        String hex = colour.toLowerCase(Locale.ROOT);
        return MenuPalette.contrast(hex, ZigTokens.rowSeen()) >= ZigTokens.MARK_FLOOR ? hex : ZigTokens.INK_BODY;
    }
}
