package com.ziggfreed.common.cast;

import static com.ziggfreed.common.cast.BlockShapeRayTest.DOOR;
import static com.ziggfreed.common.cast.BlockShapeRayTest.FENCE;
import static com.ziggfreed.common.cast.BlockShapeRayTest.FENCE_CORNER;
import static com.ziggfreed.common.cast.BlockShapeRayTest.GARDEN_WALL;
import static com.ziggfreed.common.cast.BlockShapeRayTest.GARDEN_WALL_CORNER;
import static com.ziggfreed.common.cast.BlockShapeRayTest.HALF;
import static com.ziggfreed.common.cast.BlockShapeRayTest.PANE;
import static com.ziggfreed.common.cast.BlockShapeRayTest.POST;
import static com.ziggfreed.common.cast.BlockShapeRayTest.STAIR;
import static com.ziggfreed.common.cast.BlockShapeRayTest.STONE;
import static com.ziggfreed.common.cast.BlockShapeRayTest.at;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.joml.Vector3d;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * What a row that runs along the ground climbs and what ends it, over {@link BlockShapeRayTest}'s fake blocks. Held
 * here is which shapes are a step and which a wall, and that nothing stands past a wall; never how far a row goes.
 */
class GroundWalkTest {

    private static final Vector3d SOUTH = new Vector3d(0, 0, 1);
    private static final Vector3d FEET = at(0.5, 64, 0.5);
    private static final double EXACT = 1.0e-6;

    private final BlockShapeRayTest.World world = new BlockShapeRayTest.World();
    private final GroundWalk walk = new GroundWalk(world, BlockShapeRayTest::shape);

    /** A floor whose top is at 64, one lane wide, from behind the caster to well past every row here. */
    @BeforeEach
    void floor() {
        for (int z = -3; z <= 20; z++) {
            world.put(0, 63, z, STONE);
        }
    }

    @Test
    void onOpenGroundEveryPointStandsAtItsSpacing() {
        assertRow(row(4), 64, 1.5, 64, 2.5, 64, 3.5, 64, 4.5);
        assertRow(row(0), 64, 0.5);
    }

    @Test
    void aWallTwoBlocksHighEndsTheRowAtItsFoot() {
        world.put(0, 64, 4, STONE);
        world.put(0, 65, 4, STONE);

        assertRow(row(8), 64, 1.5, 64, 2.5, 64, 3.5);
        // From nearer, so the wall stands well past the third point: one more, at its foot and not in it or on it.
        List<Vector3d> points = walk.row(at(0.5, 64, 0.2), SOUTH, 1.0, 8);
        assertEquals(4, points.size());
        assertTrue(points.get(3).z > 3.5 && points.get(3).z < 4.0, "the last point's place: " + points.get(3));
        assertEquals(64.0, points.get(3).y, EXACT);
        assertTrue(walk.reaches(FEET, SOUTH, 3.5), "a foe in front of the wall, touching it");
        assertFalse(walk.reaches(FEET, SOUTH, 4.5), "a foe behind it");
    }

    @Test
    void aDoorAFenceAndAPaneEndTheRowThoughTheyAreLowOrThin() {
        for (int wall : new int[] {DOOR, FENCE, PANE}) {
            if (wall == DOOR) {
                world.putTall(0, 64, 4, wall, 0);
            } else {
                world.put(0, 65, 4, 0);
                world.put(0, 64, 4, wall);
            }
            for (Vector3d point : row(8)) {
                assertTrue(point.z < 4.5, "block " + wall + " let a point through at " + point.z);
            }
            assertFalse(walk.reaches(FEET, SOUTH, 5.0), "block " + wall);
        }
    }

    /** A thick wooden fence and a cobble garden wall are this one shape in the game, a corner of either the other. */
    @Test
    void aThickFenceOrGardenWallOneBlockHighEndsTheRow() {
        assertEndsAt(GARDEN_WALL);
    }

    @Test
    void theCornerOfAThickFenceOrGardenWallEndsTheRow() {
        assertEndsAt(GARDEN_WALL_CORNER);
    }

    @Test
    void aStairOneBlockHighIsStillAStep() {
        world.put(0, 64, 4, STAIR);

        assertTrue(walk.reaches(FEET, SOUTH, 6.0));
        assertTrue(walk.reaches(at(0.5, 64, 7.5), new Vector3d(0, 0, -1), 6.0), "and from its tall side");
    }

    private void assertEndsAt(int wall) {
        world.put(0, 64, 4, wall);

        for (Vector3d point : row(8)) {
            assertTrue(point.z < 4.5 && point.y == 64.0, "a point past the wall or on it: " + point);
        }
        assertFalse(walk.reaches(FEET, SOUTH, 5.0));
    }

    @Test
    void aLonePostIsRunPastAndAFenceRunIsNot_noneOfItsCornersEither() {
        world.put(0, 64, 3, POST);
        world.put(0, 65, 3, POST);

        assertRow(row(4), 64, 1.5, 64, 2.5, 64, 3.5, 64, 4.5);

        for (int wall : new int[] {FENCE, FENCE_CORNER}) {
            world.put(0, 64, 5, wall);
            assertFalse(walk.reaches(FEET, SOUTH, 6.0), "block " + wall);
        }
    }

    @Test
    void aSlantedRowGoesThroughADoorwayAndNotThroughACornerOfARoom() {
        wideFloor();
        for (int x = -3; x <= 9; x++) {
            for (int y = 64; x != 4 && y <= 65; y++) {
                world.put(x, y, 4, STONE);
            }
        }
        assertTrue(walk.reaches(at(2.5, 64, 0.5), slant(1, 2), 6.0), "through the doorway at x 4");
        assertFalse(walk.reaches(at(0.5, 64, 0.5), slant(1, 2), 6.0), "at the wall beside it");

        // A second wall makes a corner whose own cell stays empty: the two meet at an edge and still let nothing by.
        for (int y = 64; y <= 65; y++) {
            for (int z = -3; z <= 3; z++) {
                world.put(4, y, z, STONE);
            }
        }
        assertFalse(walk.reaches(at(0.5, 64, 0.5), slant(1, 1.02), 8.0), "a hair to one side of the corner");
        assertFalse(walk.reaches(at(0.5, 64, 0.5), slant(1.02, 1), 8.0), "a hair to the other");
    }

    @Test
    void anOpenDoorwayIsNoWall() {
        // The wall on both sides and over the opening, two blocks up.
        for (int y = 64; y <= 67; y++) {
            world.put(-1, y, 4, STONE);
            world.put(1, y, 4, STONE);
        }
        world.put(0, 66, 4, STONE);

        assertRow(row(5), 64, 1.5, 64, 2.5, 64, 3.5, 64, 4.5, 64, 5.5);
    }

    @Test
    void itFollowsHalfBlocksAndASlopeUpAndDownAgain() {
        world.put(0, 64, 2, HALF);
        world.put(0, 64, 3, STONE);
        world.put(0, 64, 4, STONE);
        world.put(0, 65, 4, STONE);
        world.put(0, 64, 5, STONE);

        assertRow(row(6), 64, 1.5, 64.5, 2.5, 65, 3.5, 66, 4.5, 65, 5.5, 64, 6.5);
        assertTrue(walk.reaches(FEET, SOUTH, 6.0));
    }

    @Test
    void aStepUnderACeilingTooLowEndsTheRow() {
        world.put(0, 64, 4, STONE);
        world.put(0, 66, 4, STONE);

        assertFalse(walk.reaches(FEET, SOUTH, 4.0));
        for (Vector3d point : row(8)) {
            assertTrue(point.z <= 4.0);
        }
    }

    @Test
    void itRunsDownIntoATrenchOneDeepAndOutAgain() {
        for (int z = 2; z <= 3; z++) {
            world.put(0, 63, z, 0);
            world.put(0, 62, z, STONE);
        }

        assertRow(row(4), 64, 1.5, 63, 2.5, 63, 3.5, 64, 4.5);
    }

    @Test
    void itRunsLevelOverADropTooDeepToFollow() {
        for (int z = 2; z <= 3; z++) {
            world.put(0, 63, z, 0);
            world.put(0, 61, z, STONE);
        }

        assertRow(row(4), 64, 1.5, 64, 2.5, 64, 3.5, 64, 4.5);
    }

    @Test
    void aRowCastFromTheAirOrFromALedgeStartsOnTheGroundItsCasterStandsOver() {
        assertRow(walk.row(at(0.5, 65.2, 0.5), SOUTH, 1.0, 1), 64, 1.5);

        // The middle of the caster a little past the edge, the ground beyond it two blocks down.
        for (int z = 1; z <= 20; z++) {
            world.put(0, 63, z, 0);
            world.put(0, 61, z, STONE);
        }
        assertRow(walk.row(at(0.5, 64, 1.1), SOUTH, 1.0, 0), 64, 1.1);
    }

    private void wideFloor() {
        for (int x = -3; x <= 9; x++) {
            for (int z = -3; z <= 9; z++) {
                world.put(x, 63, z, STONE);
            }
        }
    }

    private static Vector3d slant(double x, double z) {
        return new Vector3d(x, 0, z).normalize();
    }

    private List<Vector3d> row(int count) {
        return walk.row(FEET, SOUTH, 1.0, count);
    }

    /** {@code heightThenAhead} is each point's y and z in turn. */
    private static void assertRow(List<Vector3d> points, double... heightThenAhead) {
        assertEquals(heightThenAhead.length / 2, points.size(), "how many points: " + points);
        for (int i = 0; i < points.size(); i++) {
            assertEquals(heightThenAhead[2 * i], points.get(i).y, EXACT, "height of point " + i);
            assertEquals(heightThenAhead[2 * i + 1], points.get(i).z, EXACT, "point " + i + " ahead");
        }
    }
}
