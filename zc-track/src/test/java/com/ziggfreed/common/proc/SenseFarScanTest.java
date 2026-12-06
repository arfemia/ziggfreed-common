package com.ziggfreed.common.proc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;

/** The far scan's budget, its skip over unloaded ground, and the lines the shapes work out. */
class SenseFarScanTest {

    private static final int VOID = 7;

    @Test
    void aPassNeverReadsMoreThanItsBudget() {
        SenseFarScan scan = new SenseFarScan(new Vector3d(0.5, 64, 0.5), 128.0, 1);
        int[] reads = {0};
        int used = scan.step((x, y, z) -> {
            reads[0]++;
            return BlockType.EMPTY_ID;
        }, id -> false, 5000);
        assertEquals(used, reads[0]);
        assertTrue(used <= 5000);
        assertFalse(scan.done());
    }

    @Test
    void aSmallScanFindsTheNearestBlockAndFinishes() {
        SenseFarScan scan = new SenseFarScan(new Vector3d(0.5, 64, 0.5), 10.0, 1);
        SenseFarScan.Cells cells = (x, y, z) -> (x == 5 && y == 64 && z == 0) || (x == -8 && y == 64 && z == 0)
                ? VOID : BlockType.EMPTY_ID;
        while (!scan.done()) {
            scan.step(cells, id -> id == VOID, 4096);
        }
        List<SenseFarScan.Found> found = scan.result(1);
        assertEquals(1, found.size());
        assertEquals(5, found.get(0).x());
    }

    @Test
    void anUnloadedSectionCostsOneReadARow() {
        SenseFarScan scan = new SenseFarScan(new Vector3d(0.5, 64, 0.5), 20.0, 1);
        int[] reads = {0};
        while (!scan.done()) {
            scan.step((x, y, z) -> {
                reads[0]++;
                return SenseFarScan.UNSEEN;
            }, id -> true, 100000);
        }
        // 41 by 41 rows at most, a few jumps each, nowhere near the 33,000 cells of the sphere
        assertTrue(reads[0] < 41 * 41 * 3, "read " + reads[0]);
    }

    @Test
    void aStrideReadsAnEighthOfTheCells() {
        int[] one = {0};
        int[] two = {0};
        SenseFarScan a = new SenseFarScan(new Vector3d(0.5, 64, 0.5), 16.0, 1);
        SenseFarScan b = new SenseFarScan(new Vector3d(0.5, 64, 0.5), 16.0, 2);
        while (!a.done()) {
            one[0] += a.step((x, y, z) -> BlockType.EMPTY_ID, id -> false, 100000);
        }
        while (!b.done()) {
            two[0] += b.step((x, y, z) -> BlockType.EMPTY_ID, id -> false, 100000);
        }
        assertTrue(two[0] * 6 < one[0], one[0] + " vs " + two[0]);
        assertNotNull(a.origin());
    }

    @Test
    void aBoxDrawsAllTwelveDistinctEdges() {
        List<SenseShapes.Shape> box = List.of(SenseShapes.box(new Vector3d(0, 0, 0), new Vector3d(3, 4, 5)));
        List<Vector3d> points = SenseShapes.pointsOf(box, 0.25);
        java.util.Set<String> posts = new java.util.HashSet<>();
        for (Vector3d p : points) {
            if ((p.x == 0 || p.x == 3) && (p.z == 0 || p.z == 5) && p.y > 0 && p.y < 4) {
                posts.add(p.x + "," + p.z);
            }
        }
        assertEquals(4, posts.size(), "the four upright edges");
    }

    @Test
    void aLineToSolidStopsAtTheGround() {
        SenseScan.Blocks ground = (x, y, z) -> y <= 60 ? 1 : BlockType.EMPTY_ID;
        Vector3d end = SenseShapes.end(ground, new Vector3d(0.5, 70.5, 0.5), new Vector3d(0, -1, 0), 64.0,
                id -> id != BlockType.EMPTY_ID);
        assertTrue(end.y > 60.9 && end.y < 62.0, "ended at " + end.y);
        Vector3d free = SenseShapes.end(ground, new Vector3d(0.5, 70.5, 0.5), new Vector3d(1, 0, 0), 8.0,
                id -> id != BlockType.EMPTY_ID);
        assertEquals(8.5, free.x, 1.0E-9);
        List<SenseShapes.Shape> shapes = List.of(
                SenseShapes.segment(new Vector3d(0, 0, 0), new Vector3d(0, 0, 200), 0.05),
                SenseShapes.box(new Vector3d(0, 0, 0), new Vector3d(40, 40, 40)));
        assertTrue(SenseShapes.pointsOf(shapes, 1.0).size() <= SenseDraw.MAX_POINTS);
        assertTrue(SenseShapes.segment(new Vector3d(0, 0, 0), new Vector3d(0, 0.01, 0), 0.05) == null);
    }
}
