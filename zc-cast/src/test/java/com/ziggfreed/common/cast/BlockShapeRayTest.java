package com.ziggfreed.common.cast;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashMap;
import java.util.Map;

import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;

/**
 * Where a shot meets a block's real shape, driven through the walk's package-private cell source and box
 * lookup, since a unit JVM holds no chunk sections and no block types. The shapes are plain numbers in the
 * proportions of a door, a ladder, a fence, a half block and a pane; what is held is which of them stop a
 * ray and where, never a distance anyone would tune.
 */
class BlockShapeRayTest {

    static final int STONE = 1;
    static final int DOOR = 2;
    private static final int DOOR_OPEN = 3;
    private static final int LADDER = 4;
    static final int FENCE = 5;
    static final int HALF = 6;
    static final int PANE = 7;
    private static final int LEAVES = 8;
    static final int POST = 9;
    static final int FENCE_CORNER = 10;
    static final int GARDEN_WALL = 11;
    static final int GARDEN_WALL_CORNER = 12;
    static final int STAIR = 13;

    /** How a door turned a quarter is told to the lookup; any index but 0 does. */
    private static final int QUARTER_TURN = 1;

    private static final Vector3d SOUTH = new Vector3d(0, 0, 1);
    private static final Vector3d NORTH = new Vector3d(0, 0, -1);
    private static final double FAR = 20.0;
    private static final double EXACT = 1.0e-9;

    private final World world = new World();

    // ==================== what stops a ray, and what lets it by ====================

    @Test
    void aFullBlockStopsTheRayAtItsFace() {
        world.put(0, 64, 5, STONE);

        assertEquals(4.5, world.clear(at(0.5, 64.5, 0.5), SOUTH, FAR), EXACT);
        assertEquals(FAR, world.clear(at(1.5, 64.5, 0.5), SOUTH, FAR), 0.0, "the cell beside it is open");
        assertEquals(3.0, world.clear(at(0.5, 64.5, 0.5), SOUTH, 3.0), 0.0, "a wall past the ray's end is not met");
    }

    @Test
    void aClosedDoorStopsTheRayAtEitherHalf() {
        world.putTall(0, 64, 5, DOOR, 0);

        assertEquals(4.9, world.clear(at(0.5, 64.5, 0.5), SOUTH, FAR), EXACT, "the lower half");
        assertEquals(4.9, world.clear(at(0.5, 65.6, 0.5), SOUTH, FAR), EXACT, "the upper half is a filler cell");
        assertEquals(FAR, world.clear(at(0.5, 66.5, 0.5), SOUTH, FAR), 0.0, "over the door is open");
    }

    @Test
    void anOpenDoorLetsTheRayThroughAtEitherHalf_andItsLeafStillStopsOne() {
        // The leaf swings into the next cell, so a door standing open fills four cells and only the first is its own.
        world.putTall(0, 64, 5, DOOR_OPEN, 0);
        world.put(0, 64, 6, DOOR_OPEN, 0, FillerBlockUtil.pack(0, 0, 1));
        world.put(0, 65, 6, DOOR_OPEN, 0, FillerBlockUtil.pack(0, 1, 1));

        assertEquals(FAR, world.clear(at(0.5, 64.5, 0.5), SOUTH, FAR), 0.0, "the lower half");
        assertEquals(FAR, world.clear(at(0.5, 65.6, 0.5), SOUTH, FAR), 0.0, "the upper half");
        assertEquals(5.0, world.clear(at(0.05, 65.6, 0.5), SOUTH, FAR), EXACT, "the leaf itself, edge on");
        assertEquals(3.5, world.clear(at(0.05, 65.6, 10.0), NORTH, FAR), EXACT, "and from the far side");
    }

    @Test
    void aBlockIsTestedAsItIsTurned() {
        world.putTall(0, 64, 5, DOOR, QUARTER_TURN);

        assertEquals(FAR, world.clear(at(0.2, 65.6, 0.5), SOUTH, FAR), 0.0, "the ray runs beside the turned door");
        assertEquals(4.5, world.clear(at(0.5, 65.6, 0.5), SOUTH, FAR), EXACT, "and meets its edge head on");
    }

    @Test
    void aHalfBlockLetsARayReachASmallFoeStandingOnIt() {
        world.put(0, 64, 5, HALF);
        Vector3d eye = at(0.5, 65.6, 0.5);
        Vector3d foe = at(0.5, 64.75, 5.5);
        double distance = eye.distance(foe);
        Vector3d toFoe = new Vector3d(foe).sub(eye).normalize();

        assertEquals(distance, world.clear(eye, toFoe, distance), 0.0, "over the half block, into the foe");
        assertEquals(4.5, world.clear(at(0.5, 64.25, 0.5), SOUTH, FAR), EXACT, "the half block itself still stops one");
    }

    @Test
    void aThinPaneStopsTheRayFromAnyAngle() {
        for (int x = -10; x <= 10; x++) {
            world.put(x, 64, 5, PANE);
        }

        assertEquals(4.99, world.clear(at(0.5, 64.5, 0.5), SOUTH, FAR), EXACT);
        Vector3d slant = new Vector3d(1, 0, 1).normalize();
        assertEquals(4.99 * Math.sqrt(2.0), world.clear(at(0.5, 64.5, 0.5), slant, FAR), EXACT);
    }

    @Test
    void aBlockThatIsNotSolidAndGroundNotInMemoryAreClear() {
        world.put(0, 64, 2, LEAVES);
        // Cells 3 to 7 read as the section read answers for ground it cannot see; the stone past them still counts.
        world.put(0, 64, 8, STONE);

        assertEquals(7.5, world.clear(at(0.5, 64.5, 0.5), SOUTH, FAR), EXACT);
        assertEquals(FAR, new World().clear(at(0.5, 64.5, 0.5), SOUTH, FAR), 0.0, "nothing in memory at all");
    }

    // ==================== the caster's own cell ====================

    @Test
    void aBlockTheCasterStandsInsideNeverStopsTheRay() {
        world.put(0, 64, 9, STONE);
        for (int inside : new int[] {LADDER, FENCE}) {
            world.put(0, 64, 0, inside);
            double z = inside == LADDER ? 0.1 : 0.5;
            assertEquals(9.0 - z, world.clear(at(0.5, 64.5, z), SOUTH, FAR), EXACT, "block " + inside);
        }
        world.put(0, 64, 0, LADDER);
        assertEquals(8.5, world.clear(at(0.5, 64.5, 0.5), SOUTH, FAR), EXACT, "a ladder at the caster's back");
    }

    @Test
    void aClosedDoorTheCasterIsPressedAgainstStillStopsTheRay() {
        world.putTall(0, 64, 5, DOOR, 0);

        assertEquals(0.1, world.clear(at(0.5, 65.6, 5.3), SOUTH, FAR), EXACT, "in the door's own cell");
        assertEquals(0.0, world.clear(at(0.5, 65.6, 5.4), SOUTH, FAR), 1.0e-6, "touching it");
        assertEquals(FAR, world.clear(at(0.5, 65.6, 5.4), NORTH, FAR), 0.0, "turned away from it");
    }

    // ==================== edges of the walk ====================

    @Test
    void aRayAlongTheSeamBetweenTwoBlocksDoesNotSlipThrough() {
        for (int x = -1; x <= 1; x++) {
            for (int y = 63; y <= 66; y++) {
                world.put(x, y, 5, STONE);
            }
        }
        assertEquals(4.5, world.clear(at(1.0, 65.0, 0.5), SOUTH, FAR), EXACT);
    }

    @Test
    void negativeGroundReadsTheCellTheRayIsIn() {
        world.put(-1, 64, -3, STONE);

        assertEquals(2.5, world.clear(at(-0.5, 64.5, 0.5), NORTH, FAR), EXACT);
    }

    @Test
    void aRayWithNoDirectionOrNoLengthReadsNoBlock() {
        world.put(0, 64, 0, STONE);
        Vector3d origin = at(0.5, 64.5, 0.5);

        assertEquals(FAR, world.clear(origin, new Vector3d(), FAR), 0.0);
        assertEquals(FAR, world.clear(origin, new Vector3d(Double.NaN, 0, 1), FAR), 0.0);
        assertEquals(0.0, world.clear(origin, SOUTH, 0.0), 0.0);
        assertEquals(FAR, BlockShapeRay.clearDistance(null, origin, SOUTH, FAR), 0.0, "and none without a world");
    }

    static Vector3d at(double x, double y, double z) {
        return new Vector3d(x, y, z);
    }

    /** The boxes of each fake block, as the block's own cell measures them; null for one that is not solid. */
    static Box[] shape(int blockId, int rotation) {
        return switch (blockId) {
            case STONE -> boxes(new Box(0, 0, 0, 1, 1, 1));
            case DOOR -> rotation == QUARTER_TURN
                    ? boxes(new Box(0.4, 0, 0, 0.6, 2, 1))
                    : boxes(new Box(0, 0, 0.4, 1, 2, 0.6));
            case DOOR_OPEN -> boxes(new Box(0, 0, 0.5, 0.1, 2, 1.5));
            case LADDER -> boxes(new Box(0, 0, 0, 1, 1, 0.15));
            case FENCE -> boxes(new Box(0, 0, 0.3, 1, 1, 0.7));
            case HALF -> boxes(new Box(0, 0, 0, 1, 0.5, 1));
            case POST -> boxes(new Box(0.35, 0, 0.35, 0.65, 1, 0.65));
            case FENCE_CORNER -> boxes(new Box(0, 0, 0.3, 0.7, 1, 0.7), new Box(0.3, 0, 0.7, 0.7, 1, 1));
            case GARDEN_WALL -> boxes(new Box(0, 0, 0.2, 1, 1, 0.8));
            case GARDEN_WALL_CORNER -> boxes(new Box(0, 0, 0.2, 0.8, 1, 0.8), new Box(0.2, 0, 0.8, 0.8, 1, 1));
            case STAIR -> boxes(new Box(0, 0, 0, 1, 0.5, 1), new Box(0, 0.5, 0.5, 1, 1, 1));
            case PANE -> boxes(new Box(0, 0, 0.49, 1, 1, 0.51));
            default -> null;
        };
    }

    private static Box[] boxes(Box... boxes) {
        return boxes;
    }

    /** A handful of placed cells; every other cell reads empty, as air and ground not in memory both do. */
    static final class World implements BlockShapeRay.Cells {

        private record Cell(int x, int y, int z) {}

        private record Placed(int blockId, int rotation, int filler) {}

        private static final Placed NOTHING = new Placed(BlockType.EMPTY_ID, 0, FillerBlockUtil.NO_FILLER);

        private final Map<Cell, Placed> cells = new HashMap<>();

        void put(int x, int y, int z, int blockId) {
            put(x, y, z, blockId, 0, FillerBlockUtil.NO_FILLER);
        }

        void put(int x, int y, int z, int blockId, int rotation, int filler) {
            cells.put(new Cell(x, y, z), new Placed(blockId, rotation, filler));
        }

        /** A block two cells tall: its own cell, and the filler cell over it. */
        void putTall(int x, int y, int z, int blockId, int rotation) {
            put(x, y, z, blockId, rotation, FillerBlockUtil.NO_FILLER);
            put(x, y + 1, z, blockId, rotation, FillerBlockUtil.pack(0, 1, 0));
        }

        double clear(Vector3d origin, Vector3d direction, double maxDistance) {
            return BlockShapeRay.clearDistanceAlong(this, BlockShapeRayTest::shape, origin, direction, maxDistance);
        }

        private Placed cell(int x, int y, int z) {
            return cells.getOrDefault(new Cell(x, y, z), NOTHING);
        }

        @Override
        public int blockId(int x, int y, int z) {
            return cell(x, y, z).blockId();
        }

        @Override
        public int rotationIndex(int x, int y, int z) {
            return cell(x, y, z).rotation();
        }

        @Override
        public int filler(int x, int y, int z) {
            return cell(x, y, z).filler();
        }
    }
}
