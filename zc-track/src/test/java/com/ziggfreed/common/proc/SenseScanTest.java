package com.ziggfreed.common.proc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;

/**
 * The pure part of a sense's block read: the cell filter a sense's {@code Where} group becomes asks each cell that
 * already matched by block id, before it counts toward a find or the cap. The world reads behind the filter (the
 * placed-block ledger, a farming block's stage) are the engine's and are not tested here.
 */
class SenseScanTest {

    private static final SenseScan.Blocks SOLID = (x, y, z) -> 7;

    @Test
    void aFilterKeepsOnlyTheCellsItAccepts() {
        Set<Long> accepted = Set.of(key(1, 0, 0), key(0, 0, 3));
        List<SenseScan.Cell> cells = SenseScan.cells(SOLID, new Vector3d(0.5, 0.5, 0.5), 5.0, id -> id == 7,
                (x, y, z) -> accepted.contains(key(x, y, z)), 16);
        assertEquals(2, cells.size());
        assertTrue(cells.stream().allMatch(c -> accepted.contains(key(c.x(), c.y(), c.z()))));
    }

    @Test
    void aFilterThatRefusesEverythingFindsNothingAndTheOldFormStillFindsThemAll() {
        assertTrue(SenseScan.cells(SOLID, new Vector3d(0.5, 0.5, 0.5), 3.0, id -> id == 7, (x, y, z) -> false, 16)
                .isEmpty());
        assertTrue(!SenseScan.cells(SOLID, new Vector3d(0.5, 0.5, 0.5), 3.0, id -> id == 7, 16).isEmpty());
    }

    @Test
    void anEmptyCellIsNeverAskedOfTheFilter() {
        SenseScan.Blocks air = (x, y, z) -> BlockType.EMPTY_ID;
        assertTrue(SenseScan.cells(air, new Vector3d(0.5, 0.5, 0.5), 3.0, id -> true, (x, y, z) -> {
            throw new AssertionError("an empty cell was asked");
        }, 16).isEmpty());
    }

    @Test
    void aWhereNamesTheStageItReadsAndNarrowsOnlyWhenWritten() {
        SenseAsset.Where none = new SenseAsset.Where();
        assertTrue(!none.narrows());
        assertEquals(null, none.stage());
    }

    private static long key(int x, int y, int z) {
        return ((long) x & 0x1FFFFF) << 42 | ((long) y & 0x1FFFFF) << 21 | ((long) z & 0x1FFFFF);
    }
}
