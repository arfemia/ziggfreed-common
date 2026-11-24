package com.ziggfreed.common.ui.kit;

import static com.ziggfreed.common.ui.kit.KitDocs.block;
import static com.ziggfreed.common.ui.kit.KitDocs.document;
import static com.ziggfreed.common.ui.kit.KitDocs.leaf;
import static com.ziggfreed.common.ui.kit.KitDocs.property;
import static com.ziggfreed.common.ui.kit.KitDocs.size;
import static com.ziggfreed.common.ui.kit.KitDocs.template;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.Test;

/**
 * The pure layout arithmetic a track's page and its tiles stand on, which a wrong number would push off its piece (the
 * client clips nothing): a board's columns share its width and keep to it; the gate line sits under the last open row;
 * the medallion's parts at the panel's face are exactly where its template draws them, and at either face every part
 * stays on the medallion and centred on it; a ladder's line runs between its rungs' centres; and a composed picture is
 * kept on its plate, the one clamp every plate reads.
 */
class TrackPiecesLayoutTest {

    @Test
    void aBoardsColumnsShareItsWidthAndKeepToIt() {
        assertEquals(280, TreeBoardPainter.columnWidth(860, 3, TreeBoardPainter.COLUMN_GAP), "three on the board");
        assertEquals(207, TreeBoardPainter.columnWidth(860, 4, TreeBoardPainter.COLUMN_GAP), "a pack's fourth");
        assertEquals(138, TreeBoardPainter.columnWidth(434, 3, TreeBoardPainter.COLUMN_GAP), "three on the small one");
        assertEquals(860, TreeBoardPainter.columnWidth(860, 0, TreeBoardPainter.COLUMN_GAP), "none reads as one");
        for (TreeBoardPainter.Size size : TreeBoardPainter.Size.values()) {
            for (int n = 1; n <= TreeBoardPainter.MAX_COLUMNS; n++) {
                int width = TreeBoardPainter.columnWidth(size.width(), n, TreeBoardPainter.COLUMN_GAP);
                assertTrue(n * width + (n - 1) * TreeBoardPainter.COLUMN_GAP <= size.width(),
                        size + " with " + n + " columns keeps to its width");
            }
        }
    }

    @Test
    void theGateLineSitsUnderTheLastOpenRow() {
        BoardRow open = new BoardRow(0, BoardRow.State.OPEN, List.of());
        BoardRow next = new BoardRow(5, BoardRow.State.NEXT, List.of());
        BoardRow locked = new BoardRow(10, BoardRow.State.LOCKED, List.of());
        assertEquals(1, TreeBoardPainter.lastOpenRow(List.of(open, open, next, locked)));
        assertEquals(-1, TreeBoardPainter.lastOpenRow(List.of(open, open)), "every row open: no line");
        assertEquals(-1, TreeBoardPainter.lastOpenRow(List.of(next, locked)), "none open: no line");
        assertEquals(-1, TreeBoardPainter.lastOpenRow(List.of()));
    }

    @Test
    void theMedallionsPanelFaceIsWhereItsTemplateDrawsIt() throws IOException {
        String medallion = template(document("Common/ZigKit.ui"), "@ZigMedallion");
        MedallionPainter.Layout at = MedallionPainter.layout(MedallionPainter.FACE);
        Map<String, MedallionPainter.Box> parts = Map.ofEntries(Map.entry("#Edge", at.edge()),
                Map.entry("#Frame", at.frame()), Map.entry("#Shine", at.frame()), Map.entry("#Pic", at.pic()),
                Map.entry("#Veil", at.frame()), Map.entry("#Lock", at.lock()), Map.entry("#Check", at.check()),
                Map.entry("#Plan", at.plan()), Map.entry("#Pips", at.pips()), Map.entry("#NameRow", at.name()),
                Map.entry("#Tag", at.tag()), Map.entry("#Rank", at.rank()));
        for (Map.Entry<String, MedallionPainter.Box> part : parts.entrySet()) {
            String anchor = property(block(medallion, part.getKey()), "Anchor");
            MedallionPainter.Box box = part.getValue();
            assertEquals(box.x(), size(leaf(anchor, "Left")), part.getKey() + " Left");
            assertEquals(box.y(), size(leaf(anchor, "Top")), part.getKey() + " Top");
            assertEquals(box.width(), size(leaf(anchor, "Width")), part.getKey() + " Width");
            assertEquals(box.height(), size(leaf(anchor, "Height")), part.getKey() + " Height");
        }
    }

    @Test
    void everyMedallionPartStaysOnItAndCentredAtEitherFace() {
        for (int face : new int[] {MedallionPainter.FACE, MedallionPainter.FACE_SMALL}) {
            MedallionPainter.Layout at = MedallionPainter.layout(face);
            for (MedallionPainter.Box box : List.of(at.edge(), at.frame(), at.pic(), at.lock(), at.check(), at.plan(),
                    at.pips(), at.name(), at.tag(), at.rank())) {
                assertTrue(box.x() >= 0 && box.y() >= 0 && box.x() + box.width() <= MedallionPainter.WIDTH
                        && box.y() + box.height() <= MedallionPainter.HEIGHT, face + ": " + box + " on the medallion");
            }
            for (MedallionPainter.Box box : List.of(at.edge(), at.frame(), at.pic(), at.lock())) {
                assertTrue(Math.abs(2 * box.x() + box.width() - MedallionPainter.WIDTH) <= 1,
                        face + ": " + box + " centred");
            }
            assertEquals(face, at.frame().width());
            assertTrue(at.pips().y() >= at.edge().y() + at.edge().height(), face + ": the diamonds sit under the face");
        }
    }

    @Test
    void aLaddersLineRunsBetweenItsRungsCentres() {
        assertEquals(0, StripPainter.lineWidth(1));
        assertEquals(7 * StripPainter.RUNG_WIDTH, StripPainter.lineWidth(8));
        List<StripCell> rungs = List.of(rung(StripCell.Kind.OPENED), rung(StripCell.Kind.OPENED),
                rung(StripCell.Kind.OPENED), rung(StripCell.Kind.ROW_OPENS), rung(StripCell.Kind.ROW_OPENS));
        assertEquals(2 * StripPainter.RUNG_WIDTH, StripPainter.fillWidth(rungs), "lit up to the third rung's centre");
        assertEquals(0, StripPainter.fillWidth(List.of(rung(StripCell.Kind.OPENED), rung(StripCell.Kind.ROW_OPENS))),
                "one rung reached lights nothing");
        assertEquals(0, StripPainter.fillWidth(List.of(rung(StripCell.Kind.ROW_OPENS))));
    }

    /** The almanac's own cases, now through the kit's one clamp: the plate a picture lands on holds all of it. */
    @Test
    void aComposedPictureIsKeptOnItsPlate() {
        assertEquals(List.of(0, 0, 64, 64), place(null, null, null, 962, 240), "unplaced: the corner, an item's size");
        assertEquals(List.of(0, 0, 24, 24), place(-40, -40, 4, 962, 240), "a side under 24 is 24, the corner on");
        assertEquals(List.of(834, 112, 128, 128), place(2000, 900, 400, 962, 240), "128 at most, its corner pulled in");
        assertEquals(List.of(0, 0, 112, 112), place(0, 0, 400, 1250, 112), "never taller than its plate");
        assertEquals(List.of(600, 40, 96, 96), place(600, 40, 96, 962, 240), "a placement on the plate is kept");
    }

    @Nonnull
    private static List<Integer> place(Integer x, Integer y, Integer side, int width, int height) {
        return PlatePainter.placePicture(x, y, side, width, height, List::of);
    }

    @Nonnull
    private static StripCell rung(@Nonnull StripCell.Kind kind) {
        return StripCell.of(kind);
    }
}
