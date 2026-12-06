package com.ziggfreed.common.world.temp;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.ziggfreed.common.world.temp.SupportRead.Box;
import com.ziggfreed.common.world.temp.SupportRead.Face;
import com.ziggfreed.common.world.temp.SupportRead.Whole;

/**
 * The support rule that decides where a temporary bench, flag or banner may stand ({@code TempBlocks.supported}), over
 * plain inputs: a block that needs something solid under it or beside it is never put where the game's physics would
 * pop it off and drop its item. The rule bit twice (a banner in open ground, a bench on a grass tuft), so it is pinned
 * here, on a fake world of the cells that hold a whole block.
 */
class SupportReadTest {

    private static final Face DOWN = new Face(0, -1, 0, true);
    private static final Face WEST = new Face(-1, 0, 0, true);
    private static final Face EAST = new Face(1, 0, 0, true);

    /** A world whose only whole blocks are these cells (relative to the block's origin). */
    private static Whole solidAt(int[]... cells) {
        Set<List<Integer>> set = new HashSet<>();
        for (int[] c : cells) {
            set.add(List.of(c[0], c[1], c[2]));
        }
        return (x, y, z) -> set.contains(List.of(x, y, z));
    }

    @Test
    void aOneCellBlockStandsOnAWholeBlock() {
        assertTrue(SupportRead.standing(Box.UNIT, true, List.of(DOWN), solidAt(new int[] {0, -1, 0})));
    }

    @Test
    void aOneCellBlockNeedsAWholeBlockNotAPlantOrASlab() {
        // A plant, a slab and a stair are all "not a whole block": the cell below reads as not whole.
        assertFalse(SupportRead.standing(Box.UNIT, true, List.of(DOWN), solidAt()));
    }

    @Test
    void aTwoCellBoxNeedsEveryCellSupportedUnderAll() {
        Box wide = new Box(-1, 0, 0, 1, 1, 1);
        assertTrue(SupportRead.standing(wide, true, List.of(DOWN), solidAt(new int[] {-1, -1, 0}, new int[] {0, -1, 0})));
        assertFalse(SupportRead.standing(wide, true, List.of(DOWN), solidAt(new int[] {0, -1, 0})));
    }

    @Test
    void aTwoCellBoxNeedsOneCellSupportedUnderAny() {
        Box wide = new Box(-1, 0, 0, 1, 1, 1);
        assertTrue(SupportRead.standing(wide, false, List.of(DOWN), solidAt(new int[] {0, -1, 0})));
        assertFalse(SupportRead.standing(wide, false, List.of(DOWN), solidAt()));
    }

    @Test
    void aWallBannerNeedsAWholeBlockOnOneSide() {
        List<Face> banner = List.of(WEST, EAST);
        assertTrue(SupportRead.standing(Box.UNIT, true, banner, solidAt(new int[] {-1, 0, 0})));
        assertTrue(SupportRead.standing(Box.UNIT, true, banner, solidAt(new int[] {1, 0, 0})));
        // Beside a flower, or in open ground: nothing whole on either side.
        assertFalse(SupportRead.standing(Box.UNIT, true, banner, solidAt()));
    }

    @Test
    void aRuleThatIsNotPlainIsNeverMet() {
        // A SelfFaceType or MatchSelf, a block set or any other condition: the game asks it, this reading cannot say yes.
        Face notPlain = new Face(0, -1, 0, false);
        assertFalse(SupportRead.standing(Box.UNIT, true, List.of(notPlain), solidAt(new int[] {0, -1, 0})));
    }

    @Test
    void anEdgeFaceIsTestedAndNeverMet() {
        Face edge = new Face(1, -1, 0, true);
        assertFalse(SupportRead.standing(Box.UNIT, true, List.of(edge), solidAt(new int[] {1, -1, 0})));
    }

    @Test
    void aCellWhoseFaceLooksIntoItsOwnBoxIsNotTested() {
        Box tall = new Box(0, 0, 0, 1, 2, 1);
        // The upper cell's Down face points into the lower cell, so only the lower cell is tested, against the ground.
        assertTrue(SupportRead.standing(tall, true, List.of(DOWN), solidAt(new int[] {0, -1, 0})));
        assertFalse(SupportRead.standing(tall, true, List.of(DOWN), solidAt()));
        // A face that reaches outside no cell at all tests nothing, so the block stands.
        assertTrue(SupportRead.standing(Box.UNIT, true, List.of(), solidAt()));
    }
}
