package com.ziggfreed.common.world.near;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

class RoomScanTest {

    /** A hollow box: solid on every cell of the outer shell of [0, size] on each axis, open inside. */
    private static RoomScan.Cells box(int size, int doorX, int doorY, int doorZ, AtomicInteger reads) {
        return (x, y, z) -> {
            reads.incrementAndGet();
            if (x == doorX && y == doorY && z == doorZ) {
                return RoomScan.OPEN;
            }
            boolean inside = x >= 0 && y >= 0 && z >= 0 && x <= size && y <= size && z <= size;
            boolean shell = inside && (x == 0 || y == 0 || z == 0 || x == size || y == size || z == size);
            return shell ? RoomScan.SOLID : RoomScan.OPEN;
        };
    }

    @Test
    void aClosedBoxIsARoomWithItsCellsAndShellCounted() {
        RoomScan.Result room = RoomScan.fill(2, 1, 2, 10, 700, box(4, -9, -9, -9, new AtomicInteger()), null);
        assertTrue(room.closed());
        assertEquals(27, room.cells());
        assertTrue(room.shell() > 0);
    }

    @Test
    void anOpenDoorwayLeaksTheFill() {
        RoomScan.Result room = RoomScan.fill(2, 1, 2, 10, 700, box(4, 0, 1, 2, new AtomicInteger()), null);
        assertFalse(room.closed());
    }

    @Test
    void aSpaceBiggerThanTheCapIsNoRoomAndTheWorkIsBounded() {
        AtomicInteger reads = new AtomicInteger();
        RoomScan.Result room = RoomScan.fill(10, 10, 10, 16, 50, box(30, -9, -9, -9, reads), null);
        assertFalse(room.closed());
        assertTrue(reads.get() <= 50 * 6 + 6, "reads stay within the cell cap: " + reads.get());
    }

    @Test
    void anUnseenCellLeaksAndNothingIsAssumed() {
        RoomScan.Result room = RoomScan.fill(0, 0, 0, 10, 700, (x, y, z) -> RoomScan.UNSEEN, null);
        assertFalse(room.closed());
    }

    @Test
    void theShellsOwnedShareIsCountedWithoutTheFloor() {
        RoomScan.Result room = RoomScan.fill(2, 1, 2, 10, 700, box(4, -9, -9, -9, new AtomicInteger()),
                (x, y, z) -> y > 0);
        assertTrue(room.closed());
        assertEquals(room.shell(), room.shellOwned());
        assertTrue(RoomScan.builtShare(room.shellOwned(), room.shell(), 100.0));
        assertFalse(RoomScan.builtShare(0, room.shell(), 50.0));
    }
}
