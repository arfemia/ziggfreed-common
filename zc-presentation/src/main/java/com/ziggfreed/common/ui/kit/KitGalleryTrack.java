package com.ziggfreed.common.ui.kit;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.inventory.ItemIds;
import com.ziggfreed.common.ui.ZigFrame;
import com.ziggfreed.common.ui.page.ComposedPlate;

/**
 * The kit gallery's third view ({@link KitGalleryPage}, {@code /zigkit gallery}, the band view's "Show the new pieces"):
 * the pieces a track's page and a menu of tracks are built from, each in every state it can be shown in, on the band
 * ({@code Pages/ZigKitGalleryTrack.ui}): the tree node in its five frames by its eight states at 46, and at 26; the
 * medallion able to take, partway, at its top rank (its sheen played once), locked, planned, switched off and at 96;
 * the strip's
 * eleven cells at 22, a tile's strip at 16 and a ladder; track tiles at rest, with points waiting and switched off,
 * full and compact (the compact ones in a run headed at the side); road
 * rows of every marker, a folded decade and a rank road's row; a whole board and Compare's small board; the banner plate
 * plain and composed; the accent bar in each branch colour; and the tree shapes no mock drew (four branches with a wide
 * row and a branch switched off, no basics, a long basics row, a long tree in a shorter host). Painted by the
 * kit's own painters, on the gallery's own sample words ({@code gallery.track.*} in {@code ziggfreedcommon.ui.lang}), the
 * game's own item pictures; nothing is bound but the page's close and its way back to the kit.
 */
final class KitGalleryTrack {

    static final String TEMPLATE = "Pages/ZigKitGalleryTrack.ui";

    /** The way back to the band view. */
    static final String BACK_BUTTON = "#GalleryKitButton";

    /** The new pieces' sample words. */
    static final String PREFIX = KitGallery.PREFIX + "track.";

    /** A node's five frames by its weight, and the pictures standing for each, as the approved mocks draw them. */
    private static final String[] FRAMES = {"Common", "Uncommon", "Rare", "Epic", "Legendary"};
    private static final String[] PICTURES = {"Weapon_Sword_Steel", "Rock_Gem_Topaz", "Weapon_Sword_Bone",
            "Weapon_Sword_Steel_Incandescent", "Weapon_Sword_Adamantite"};
    private static final List<Picture> CHOICE_FACES = List.of(Picture.item("Potion_Health"),
            Picture.item("Weapon_Sword_Bone"));

    /** The eight states the node grid shows, left to right. */
    static final int STATES = 8;

    /** The three sample branches' colours, by place (no branch of the sample writes its own). */
    private static final List<String> SAMPLE_BRANCHES = List.of("first", "second", "third");

    private KitGalleryTrack() {
    }

    /** The view's bindings: the frame's close and the way back to the kit. */
    static void bind(@Nonnull UIEventBuilder events) {
        events.addEventBinding(CustomUIEventBindingType.Activating, ZigFrame.CLOSE,
                EventData.of(KitGallery.ACTION, KitGallery.CLOSE));
        events.addEventBinding(CustomUIEventBindingType.Activating, BACK_BUTTON,
                EventData.of(KitGallery.ACTION, KitGallery.BAND));
    }

    /** Paint the view, appended already. */
    static void paint(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nullable PlayerRef viewer) {
        HeroPainter.paint(cmd, new Hero(null, text("title"), text("tagline"), null));
        nodes(cmd, events, viewer);
        medallions(cmd);
        strips(cmd);
        tiles(cmd, events);
        road(cmd, events, viewer);
        boards(cmd, events, viewer);
        banners(cmd, events);
        bars(cmd);
        shapes(cmd, events, viewer);
    }

    /**
     * Two banners: the plain plate with no way back, at the top level, and a composed plate (a sky, a glow and three
     * pictures kept on it) with its way back, a prestige pill, the bar and three figures.
     */
    private static void banners(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events) {
        BannerPainter.paint(cmd, events, "#GalBannerPlain", new Banner(null, Picture.item("Weapon_Axe_Copper"), null,
                text("tile.locked"), null, Msg.key(PREFIX + "banner.top", 100), null,
                List.of(new Stat(Msg.num(0), text("banner.left"), Tone.NEUTRAL)), null), null);
        List<ComposedPlate.Placed> pictures = new ArrayList<>();
        int[][] places = {{760, 18, 72}, {840, 8, 96}, {940, 24, 64}};
        String[] items = {"Weapon_Sword_Steel", "Weapon_Shield_Iron", "Weapon_Sword_Bone"};
        for (int i = 0; i < items.length; i++) {
            String icon = iconOf(items[i]);
            if (icon != null) {
                pictures.add(PlatePainter.placePicture(places[i][0], places[i][1], places[i][2], BannerPainter.WIDTH,
                        BannerPainter.HEIGHT, (x, y, w, h) -> new ComposedPlate.Placed(icon,
                                new ComposedPlate.Box(x, y, w, h), false)));
            }
        }
        ComposedPlate.Box glow = PlatePainter.fitGlow(800, -60, 240, BannerPainter.WIDTH, BannerPainter.HEIGHT,
                ComposedPlate.Box::new);
        ComposedPlate plate = new ComposedPlate(null, "#0a1119", "#1a2a4a",
                glow == null ? null : new ComposedPlate.Light("#e8a93b", glow), pictures);
        BannerPainter.paint(cmd, events, "#GalBannerComposed", new Banner(text("banner.back"),
                Picture.item("Weapon_Sword_Iron"), null, text("tile.second"),
                new Pill(text("banner.badge"), Tone.DONE, null), Msg.key(PREFIX + "banner.line", 52, 41200, 53),
                new Progress(38, 100), List.of(new Stat(Msg.num(3), text("banner.left"), Tone.COLLECT),
                        new Stat(Msg.num(48), text("banner.spent"), Tone.NEUTRAL),
                        new Stat(Msg.key(PREFIX + "banner.givesvalue", 12), text("banner.gives"), Tone.NEUTRAL)),
                plate), null);
    }

    /** An item's own picture path for a composed plate, or null where none reads (a JVM with no item store). */
    @Nullable
    private static String iconOf(@Nonnull String itemId) {
        try {
            return ItemIds.iconPath(itemId);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Accent bars in each branch colour: empty, a third, two thirds and full. */
    private static void bars(@Nonnull UICommandBuilder cmd) {
        long[] filled = {0, 19, 37, 56};
        for (int i = 0; i < filled.length; i++) {
            AccentBarPainter.paint(cmd, "#GalBar" + i, new Progress(filled[i], 56), ZigTokens.BRANCHES.get(i),
                    BAR_WIDTH);
        }
    }

    /** The accent bars' width in the gallery's document. */
    static final int BAR_WIDTH = 430;

    /**
     * Tree shapes the approved mocks did not draw, each inside its host: four branches (a row of five laid on two rows
     * of its gate, and a branch switched off entirely), a board with no basics row, a basics row longer than a line, and
     * a tree of sixteen rows scrolling in a host shorter than it.
     */
    private static void shapes(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nullable PlayerRef viewer) {
        TreeBoardPainter.Size size = TreeBoardPainter.Size.BOARD;
        int perRow = TreeBoardPainter.nodesPerRow(size, 4);
        List<BoardColumn> four = new ArrayList<>();
        four.add(shapeColumn("first", 0, 3, perRow, 5, NodeState.CAN_TAKE));
        four.add(shapeColumn("second", 1, 3, perRow, 2, NodeState.NO_POINTS));
        four.add(shapeColumn("fourth", 3, 3, perRow, 3, NodeState.LOCKED));
        four.add(shapeColumn("off", 2, 3, perRow, 2, NodeState.OFF));
        TreeBoardPainter.paint(cmd, events, "#GalShapeFour", new TreeBoard(null, sampleBoard().basics(),
                text("board.basicsline"), four), size, TreeBoardPainter.READ_ONLY, viewer);
        TreeBoardPainter.paint(cmd, events, "#GalShapeNoBasics", new TreeBoard(null, List.of(), null,
                sampleBoard().columns()), size, TreeBoardPainter.READ_ONLY, viewer);
        List<BoardNode> many = new ArrayList<>();
        for (int i = 0; i < 14; i++) {
            many.add(BoardNode.of("basics/" + i, Picture.item(PICTURES[i % 2]), FRAMES[i % 2], i % 3, 2,
                    i % 4 == 0 ? NodeState.CAN_TAKE : NodeState.NO_POINTS, null));
        }
        TreeBoardPainter.paint(cmd, events, "#GalShapeBasics", new TreeBoard(null, many, text("board.basicsline"),
                List.of()), size, TreeBoardPainter.READ_ONLY, viewer);
        TreeBoardPainter.paint(cmd, events, "#GalShapeLong", new TreeBoard(null, List.of(), null,
                List.of(shapeColumn("first", 0, 16, TreeBoardPainter.nodesPerRow(size, 1), 2, NodeState.LOCKED))),
                size, TreeBoardPainter.READ_ONLY, viewer);
    }

    /**
     * A sample branch of {@code rows} rows, its first row holding {@code wide} talents laid on as many rows of its gate
     * as {@code perRow} needs, each later row two; every node in {@code state}.
     */
    @Nonnull
    private static BoardColumn shapeColumn(@Nonnull String id, int place, int rows, int perRow, int wide,
            @Nonnull NodeState state) {
        List<BoardRow> out = new ArrayList<>();
        for (int r = 0; r < rows; r++) {
            int count = r == 0 ? wide : 2;
            List<BoardNode> nodes = new ArrayList<>();
            for (int n = 0; n < count; n++) {
                nodes.add(BoardNode.of(id + "/" + r + "/" + n, Picture.item(PICTURES[(r + n) % 2]),
                        FRAMES[(r + n) % 2], 0, 3, state, Msg.key(PREFIX + (state == NodeState.OFF ? "node.offtip"
                                : "node.tip"))));
            }
            BoardRow.State rowState = r == 0 ? BoardRow.State.OPEN : r == 1 ? BoardRow.State.NEXT
                    : BoardRow.State.LOCKED;
            for (int at = 0; at < nodes.size(); at += perRow) {
                out.add(new BoardRow(r * 5, rowState, nodes.subList(at, Math.min(at + perRow, nodes.size()))));
            }
        }
        return new BoardColumn(id, text("branch." + id), ZigTokens.branchAccent(null, place),
                Msg.key(PREFIX + "branch.points", 0), null, out);
    }

    /** The node grid: each frame in each of the seven states at 46, then one of each frame at 26. */
    private static void nodes(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nullable PlayerRef viewer) {
        for (int kind = 0; kind < FRAMES.length; kind++) {
            for (int state = 0; state < STATES; state++) {
                String host = "#GalNode" + kind + state;
                cmd.clear(host);
                TreeBoardPainter.appendNode(cmd, events, host, sampleNode(kind, state), TreeBoardPainter.Size.BOARD,
                        null, viewer);
            }
        }
        cmd.clear("#GalNodesSmall");
        for (int kind = 0; kind < FRAMES.length; kind++) {
            TreeBoardPainter.appendNode(cmd, events, "#GalNodesSmall", sampleNode(kind, 4),
                    TreeBoardPainter.Size.SMALL, null, viewer);
        }
    }

    /**
     * A sample node of {@code kind} (0 a number, 1 a knack, 2 a choice, 3 a Specialty, 4 the Mastery) in the grid's
     * {@code state} column: locked, no points, can take, partway, top rank, selected, planned, switched off.
     */
    @Nonnull
    static BoardNode sampleNode(int kind, int state) {
        int ranks = kind < 2 ? 3 : 1;
        List<Picture> faces = kind == 2 ? CHOICE_FACES : List.of();
        Picture picture = Picture.item(PICTURES[kind]);
        Message tip = Msg.key(PREFIX + "node.tip");
        BoardNode node = switch (state) {
            case 0 -> node(kind, picture, 0, ranks, NodeState.LOCKED, tip);
            case 1 -> node(kind, picture, 0, ranks, NodeState.NO_POINTS, tip);
            case 2 -> node(kind, picture, 0, ranks, NodeState.CAN_TAKE, tip);
            case 3 -> node(kind, picture, Math.min(1, ranks), ranks, NodeState.CAN_TAKE, tip);
            case 4 -> node(kind, picture, ranks, ranks, NodeState.NO_POINTS, tip);
            case 5 -> node(kind, picture, Math.min(1, ranks), ranks, NodeState.CAN_TAKE, tip).withSelected(true);
            case 6 -> node(kind, picture, 0, ranks, NodeState.NO_POINTS, tip).withPlan(Msg.num(2));
            default -> node(kind, picture, 0, ranks, NodeState.OFF, Msg.key(PREFIX + "node.offtip"));
        };
        return node.withFaces(faces);
    }

    @Nonnull
    private static BoardNode node(int kind, @Nonnull Picture picture, int taken, int ranks, @Nonnull NodeState state,
            @Nonnull Message tip) {
        return BoardNode.of("gallery/" + kind, picture, FRAMES[kind], taken, ranks, state, tip);
    }

    /**
     * Medallions: one that can be taken, one partway, one at its top rank (its sheen played once as the page opens),
     * one locked, one planned, and one at the Choose screen's 96.
     */
    private static void medallions(@Nonnull UICommandBuilder cmd) {
        Message first = text("talent.first");
        Message tag = text("talent.tag");
        Picture spear = Picture.item("Weapon_Spear_Cobalt");
        MedallionPainter.paint(cmd, "#GalMedCanTake",
                MedallionView.of(spear, "Uncommon", first, tag, 0, 2, NodeState.CAN_TAKE));
        MedallionPainter.paint(cmd, "#GalMedPartway",
                MedallionView.of(spear, "Uncommon", first, tag, 1, 2, NodeState.CAN_TAKE));
        MedallionPainter.paint(cmd, "#GalMedTop", MedallionView.of(Picture.item(PICTURES[3]), "Epic",
                text("talent.second"), tag, 1, 1, NodeState.NO_POINTS).withShine(true));
        MedallionPainter.paint(cmd, "#GalMedLocked", MedallionView.of(Picture.item("Weapon_Longsword_Adamantite"),
                "Legendary", text("talent.third"), tag, 0, 1, NodeState.LOCKED));
        MedallionPainter.paint(cmd, "#GalMedPlanned", MedallionView.of(Picture.item(PICTURES[0]), "Common",
                text("talent.fourth"), tag, 0, 3, NodeState.NO_POINTS).withPlan(Msg.num(2)));
        MedallionPainter.paint(cmd, "#GalMedSmall", MedallionView.of(Picture.item(PICTURES[2]), "Rare",
                text("talent.fifth"), tag, 0, 1, NodeState.CAN_TAKE).withFace(MedallionPainter.FACE_SMALL));
        MedallionPainter.paint(cmd, "#GalMedOff", MedallionView.of(Picture.item(PICTURES[1]), "Uncommon",
                text("talent.fourth"), tag, 0, 2, NodeState.OFF));
    }

    /** The strip's eleven cells at 22, a tile's ten levels at 16, and a ladder of levels with what each pays. */
    private static void strips(@Nonnull UICommandBuilder cmd) {
        StripCell.Kind[] kinds = StripCell.Kind.values();
        for (int i = 0; i < kinds.length; i++) {
            String host = "#GalCell" + i;
            cmd.clear(host);
            StripCell cell = kinds[i] == StripCell.Kind.SPENT || kinds[i] == StripCell.Kind.HERE
                    ? new StripCell(kinds[i], ZigTokens.BRANCH_1, null, null, null, false)
                    : StripCell.of(kinds[i]);
            String word = kinds[i].name().toLowerCase(Locale.ROOT).replace("_", "");
            StripPainter.append(cmd, host, cell.withTooltip(text("cell." + word)), true);
        }
        StripPainter.paint(cmd, "#GalTileStrip", decade("ddgdgwwHaa"), false);
        List<StripCell> rungs = new ArrayList<>();
        int[] levels = {50, 100, 200, 350, 500, 750, 1000, 1500};
        for (int i = 0; i < levels.length; i++) {
            boolean reached = levels[i] <= 500;
            rungs.add(StripCell.rung(reached ? StripCell.Kind.OPENED : StripCell.Kind.ROW_OPENS,
                    Msg.num(levels[i]), i >= 4 ? text("rung." + levels[i]) : null, levels[i] == 750));
        }
        StripPainter.ladder(cmd, "#GalLadder", rungs);
    }

    /**
     * A tile's ten levels, spelled as the mocks spell them: d, g and r a point spent in the first, second and third
     * branch, w a point waiting, h and H the level the player stands on (spent, waiting), a ahead, G a row opening, L a
     * row opened, c a cache collected, C one waiting, k one ahead, x locked.
     */
    @Nonnull
    static List<StripCell> decade(@Nonnull String spec) {
        List<StripCell> cells = new ArrayList<>();
        for (char ch : spec.toCharArray()) {
            cells.add(switch (ch) {
                case 'd' -> StripCell.spent(ZigTokens.BRANCH_1);
                case 'g' -> StripCell.spent(ZigTokens.BRANCH_2);
                case 'r' -> StripCell.spent(ZigTokens.BRANCH_3);
                case 'w' -> StripCell.of(StripCell.Kind.WAITING);
                case 'h' -> new StripCell(StripCell.Kind.HERE, ZigTokens.BRANCH_1, null, null, null, false);
                case 'H' -> StripCell.of(StripCell.Kind.HERE_WAITING);
                case 'G' -> StripCell.of(StripCell.Kind.ROW_OPENS);
                case 'L' -> StripCell.of(StripCell.Kind.OPENED);
                case 'c' -> StripCell.of(StripCell.Kind.COLLECTED);
                case 'C' -> StripCell.of(StripCell.Kind.CACHE_WAITS);
                case 'k' -> StripCell.of(StripCell.Kind.CACHE_AHEAD);
                case 'x' -> StripCell.of(StripCell.Kind.LOCKED);
                default -> StripCell.of(StripCell.Kind.AHEAD);
            });
        }
        return cells;
    }

    /**
     * Track tiles: one at rest, one with points waiting (point at either to see it light up), one switched off; then
     * the same three as compact tiles in a run headed at the side, as a menu's Overview shows every track at once.
     */
    private static void tiles(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events) {
        List<TrackTile> tiles = sampleTiles();
        TilePainter.trackTiles(cmd, events, "#GalTrackTiles", tiles, tile -> null);
        cmd.clear("#GalTrackRuns");
        // The three fit one row of the gallery's width, so the run is one row tall.
        String run = TilePainter.sideSection(cmd, "#GalTrackRuns", 0, text("branch.first"),
                Msg.key(PREFIX + "branch.points", 48), TilePainter.compactRunHeight(tiles.size(), tiles.size()));
        TilePainter.trackTilesCompact(cmd, events, run, tiles, tile -> null, tile -> null);
    }

    /** The three sample track tiles. */
    @Nonnull
    private static List<TrackTile> sampleTiles() {
        return List.of(
                new TrackTile("first", Picture.item("Weapon_Daggers_Bronze"), text("tile.first"),
                        Msg.key(PREFIX + "tile.sub", 50, 19), Msg.num(18), new Progress(50, 100),
                        decade("dddddddhaa"), KitText.span(11, 20), text("tile.cache"), Tone.NEUTRAL, null, false),
                new TrackTile("second", Picture.item("Weapon_Sword_Iron"), text("tile.second"),
                        Msg.key(PREFIX + "tile.sub", 38, 53), Msg.num(52), new Progress(38, 100),
                        decade("ddgdgwwHaa"), KitText.span(51, 60), Msg.key(PREFIX + "tile.points", 3), Tone.COLLECT,
                        new Pill(text("banner.badge"), Tone.DONE, null), false,
                        // TEXT-OK: a numeral, the short pill a compact tile shows for the same rank
                        new Pill(Msg.raw("II"), Tone.DONE, null)),
                new TrackTile("locked", Picture.item("Weapon_Axe_Copper"), text("tile.locked"), text("tile.lockedsub"),
                        Msg.num(1), null, decade("xaaaaaaaaa"), KitText.span(1, 10), text("tile.lockedstate"),
                        Tone.BLOCKED, null, true));
    }

    /**
     * A road: the head, two levels ahead (faint), the level the player stands on with its point waiting, a point
     * waiting, a cache with its pay and Collect, a point taken in the second branch's colour, a trainer's ability ready,
     * talents opening, something further up and a cache still ahead, a folded decade, and a rank road's row (no number).
     */
    private static void road(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nullable PlayerRef viewer) {
        DetailAction spend = new DetailAction(ActionSlot.PRIMARY, text("road.spend"), ActionLook.COLLECT, "spend",
                null, true, null);
        DetailAction collect = new DetailAction(ActionSlot.PRIMARY, text("road.collect"), ActionLook.COLLECT,
                "collect", null, true, null);
        List<RoadEntry> entries = List.of(
                new RoadEntry.Head(KitText.comingUp()),
                faint("54", RoadEntry.Marker.AHEAD, Msg.num(54), text("road.point"), null),
                faint("53", RoadEntry.Marker.AHEAD, Msg.num(53), text("road.point"),
                        Msg.key(PREFIX + "road.togo", 41200)),
                new RoadEntry.Level("52", RoadEntry.Marker.HERE, null, Msg.num(52), null, text("road.waiting"),
                        Msg.key(PREFIX + "road.today", 52), List.of(), spend, true, false),
                new RoadEntry.Level("51", RoadEntry.Marker.WAITING, null, Msg.num(51), null, text("road.waiting"),
                        null, List.of(), spend, false, false),
                new RoadEntry.Level("cache50", RoadEntry.Marker.CACHE, null, null, null,
                        Msg.key(PREFIX + "road.cache", 50), text("road.cachemeta"),
                        List.of(PaySlot.of(Picture.item("Furniture_Desert_Lantern")).withQuality("Rare"),
                                PaySlot.of(Picture.item("Ingredient_Bar_Thorium"))), collect, false, false),
                new RoadEntry.Level("49", RoadEntry.Marker.TAKEN, ZigTokens.BRANCH_2, Msg.num(49), null,
                        text("road.taken"), text("road.takenmeta"), List.of(), null, false, false),
                RoadEntry.Level.of("40", RoadEntry.Marker.OPENS, Msg.num(40), text("road.trainer"),
                        text("road.trainermeta")),
                RoadEntry.Level.of("30", RoadEntry.Marker.OPENS, Msg.num(30), text("road.opens"), null),
                faint("85", RoadEntry.Marker.OPENS_AHEAD, Msg.num(85), text("road.later"), null),
                faint("cache75", RoadEntry.Marker.CACHE_AHEAD, null, Msg.key(PREFIX + "road.cache", 75),
                        text("road.cachemeta")),
                new RoadEntry.Decade("21", KitText.decade(21, 30), decade("ddddddddcL"), text("road.decademeta")),
                RoadEntry.Level.of("friendly", RoadEntry.Marker.TAKEN, null, text("road.rank"),
                        text("road.rankmeta")));
        RoadPainter.paint(cmd, events, "#GalRoad", new RoadModel(entries), RoadBindings.READ_ONLY, viewer);
    }

    @Nonnull
    private static RoadEntry.Level faint(@Nonnull String id, @Nonnull RoadEntry.Marker marker,
            @Nullable Message number, @Nonnull Message title, @Nullable Message meta) {
        return new RoadEntry.Level(id, marker, null, number, null, title, meta, List.of(), null, false, true);
    }

    /** A whole board (three branches, a row of basics, a plan of three and the read talent) and the small board. */
    private static void boards(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nullable PlayerRef viewer) {
        TreeBoard board = sampleBoard();
        TreeBoardPainter.paint(cmd, events, "#GalBoard", board, TreeBoardPainter.Size.BOARD, TreeBoardPainter.READ_ONLY,
                viewer);
        TreeBoardPainter.paint(cmd, events, "#GalBoardSmall", board, TreeBoardPainter.Size.SMALL,
                TreeBoardPainter.READ_ONLY, viewer);
    }

    /** The sample tree: 30 points in the first branch, 15 in the second, none in the third. */
    @Nonnull
    static TreeBoard sampleBoard() {
        int[] spent = {30, 15, 0};
        int[] gates = {0, 5, 10, 15, 20, 25, 31, 36, 42};
        List<BoardColumn> columns = new ArrayList<>();
        for (int c = 0; c < SAMPLE_BRANCHES.size(); c++) {
            List<BoardRow> rows = new ArrayList<>();
            boolean nextMarked = false;
            for (int r = 0; r < gates.length; r++) {
                boolean open = spent[c] >= gates[r];
                BoardRow.State state = open ? BoardRow.State.OPEN
                        : !nextMarked ? BoardRow.State.NEXT : BoardRow.State.LOCKED;
                nextMarked |= !open;
                int kind = r == 5 ? 3 : r == gates.length - 1 ? 4 : r == 2 || r == 7 ? 2 : r % 2;
                List<BoardNode> nodes = new ArrayList<>();
                int count = kind >= 3 ? 1 : 2;
                for (int n = 0; n < count; n++) {
                    int ranks = kind < 2 ? 3 : 1;
                    int taken = open && spent[c] > gates[r] + 4 ? ranks : 0;
                    NodeState nodeState = !open ? NodeState.LOCKED : taken < ranks ? NodeState.CAN_TAKE
                            : NodeState.NO_POINTS;
                    BoardNode node = BoardNode.of(SAMPLE_BRANCHES.get(c) + "/" + r + "/" + n,
                            Picture.item(PICTURES[kind]), FRAMES[kind], taken, ranks, nodeState,
                            Msg.key(PREFIX + "node.tip")).withFaces(kind == 2 ? CHOICE_FACES : List.of());
                    if (c == 0 && r == 4 && n == 1) {
                        node = node.withSelected(true).withPlan(Msg.num(1));
                    }
                    nodes.add(node);
                }
                rows.add(new BoardRow(gates[r], state, nodes));
            }
            int next = nextGate(gates, spent[c]);
            columns.add(new BoardColumn(SAMPLE_BRANCHES.get(c), text("branch." + SAMPLE_BRANCHES.get(c)),
                    ZigTokens.branchAccent(null, c), Msg.key(PREFIX + "branch.points", spent[c]),
                    next < 0 ? null : Msg.key(PREFIX + "branch.next", next, next - spent[c]), rows));
        }
        List<BoardNode> basics = List.of(
                BoardNode.of("basics/0", Picture.item("Potion_Health"), FRAMES[0], 2, 2, NodeState.NO_POINTS, null),
                BoardNode.of("basics/1", Picture.item("Rock_Gem_Ruby"), FRAMES[1], 1, 3, NodeState.CAN_TAKE, null),
                BoardNode.of("basics/2", Picture.item("Weapon_Daggers_Bronze"), FRAMES[0], 1, 1, NodeState.NO_POINTS,
                        null));
        return new TreeBoard(null, basics, text("board.basicsline"), columns);
    }

    /** The first gate above {@code spent}, or -1 when every row is open. */
    private static int nextGate(@Nonnull int[] gates, int spent) {
        for (int gate : gates) {
            if (gate > spent) {
                return gate;
            }
        }
        return -1;
    }

    @Nonnull
    private static Message text(@Nonnull String key) {
        return Msg.key(PREFIX + key);
    }
}
