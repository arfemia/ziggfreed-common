package com.ziggfreed.common.cast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.universe.world.World;

/**
 * Where something that travels along the ground gets to: a row of spikes, a wave. It keeps to the ground, up and
 * down a rise of about a block at a time, and ends at the first wall. A wall is what it cannot run across:
 *
 * <ul>
 *   <li>any solid shape that stands taller than a step ({@link #STEP}) over the ground it is on, or leaves less
 *       than that much room under it: two blocks, a closed door, a window over a block;</li>
 *   <li>a shape under that height that stands up from side to side of its cell and is no deeper than a body
 *       ({@link #BODY}), with bare ground left in the cell beside it: a fence, a garden wall, a low pane, a half block
 *       on its edge. A full block, a half block lying flat and a stair cover their cell: they are steps, and it goes
 *       over them.</li>
 * </ul>
 *
 * <p>What a body would walk round inside one cell is neither step nor wall, and it runs past as if it were not
 * there: a thin shape that reaches no two sides of its cell ({@link #standsClear}), whatever its height. A torch, a
 * post, a chair back stand clear; a fence, a pane and a ladder run from one side to the other, and a fence's corner
 * from one side to the next, so a run of them has no gap at its corners either.
 *
 * <p>Both are {@link BlockShapeRay}'s test, made level from one point to the next a quarter of a block on, never
 * along an aim. Where the ground falls away by more than a step it runs on level, as over a ditch, until ground
 * comes back within a step.
 *
 * <p>Reached through {@link RaycastTargeting#groundRow} and {@link RaycastTargeting#groundReaches}; tested over a
 * fake cell source, without a world.
 */
final class GroundWalk {

    /** The tallest rise it climbs and the deepest drop it follows: one block, and a little for uneven ground. */
    static final double STEP = 1.25;

    /** Over a half block: the height the test for a low wall is made at. */
    private static final double LOW = 0.6;

    /** The least depth, both ways, of a part it can stand on in a shape that covers its cell: a stair's upper half. */
    private static final double TREAD = 0.5;

    /** How deep a player's own body is: one on top of a wall no deeper than this overhangs both of its faces. */
    private static final double BODY = 0.65;

    /** How far apart two readings of the ground are, so a slope that rises both ways is read a step at a time. */
    private static final double STRIDE = 0.25;

    /** How far under a body in the air (a jump) its ground is looked for, and how high in the body the look starts. */
    private static final double SETTLE_DOWN = 2.5;
    private static final double SETTLE_FROM = 0.5;

    /** Half the width of the body's footing, so one on a ledge with its middle past the edge still stands on it. */
    private static final double FOOTING = 0.25;

    /** How near a wall it comes, and so how far off it the row's last point stands. */
    private static final double OFF_THE_WALL = 0.05;

    /** How near a side of its cell a shape comes and still counts as reaching it. */
    private static final double AT_A_SIDE = 0.02;

    private static final double NOTHING = 1.0e-9;

    private static final Vector3d DOWN = new Vector3d(0, -1, 0);
    private static final Vector3d UP = new Vector3d(0, 1, 0);

    private final BlockShapeRay.Cells cells;
    private final BlockShapeRay.SolidBoxes solid;
    private final BlockShapeRay.SolidBoxes low;

    GroundWalk(@Nonnull BlockShapeRay.Cells cells, @Nonnull BlockShapeRay.SolidBoxes solid) {
        this.cells = cells;
        this.solid = (blockId, rotationIndex) -> inTheWay(solid.of(blockId, rotationIndex));
        this.low = (blockId, rotationIndex) -> lowWallsOf(this.solid.of(blockId, rotationIndex));
    }

    /** Over the world's loaded blocks. World-thread only. */
    @Nonnull
    static GroundWalk in(@Nonnull World world) {
        return new GroundWalk(BlockShapeRay.cellsOf(world), BlockShapeRay::solidBoxes);
    }

    /**
     * The points of a row that starts under {@code feet} and runs along {@code heading} (flat, a unit vector):
     * {@code count} of them, {@code spacing} blocks apart along the ground plan, each on the ground, as far as the
     * first wall. A row a wall cuts short ends with a point at the wall's foot when it has none yet or got at least
     * half a spacing past the last one. A {@code count} of 0 is one point under {@code feet}.
     */
    @Nonnull
    List<Vector3d> row(@Nonnull Vector3d feet, @Nonnull Vector3d heading, double spacing, int count) {
        List<Vector3d> points = new ArrayList<>();
        Vector3d at = settled(feet);
        if (count <= 0) {
            points.add(at);
            return points;
        }
        for (int i = 0; i < count; i++) {
            double ran = run(at, heading, spacing);
            if (ran < spacing) {
                if (points.isEmpty() || ran >= spacing / 2.0) {
                    points.add(new Vector3d(at));
                }
                return points;
            }
            points.add(new Vector3d(at));
        }
        return points;
    }

    /** Whether it gets from {@code from}, a point on the ground, {@code distance} blocks along {@code heading}. */
    boolean reaches(@Nonnull Vector3d from, @Nonnull Vector3d heading, double distance) {
        return run(new Vector3d(from), heading, distance) >= distance;
    }

    /**
     * Move {@code at} up to {@code distance} along {@code heading}; how far it got, {@code distance} when no wall
     * stood in the way of it. It never stands closer than {@link #OFF_THE_WALL} to a wall: from the wall's own face
     * the ground under it reads as the wall's top.
     */
    private double run(@Nonnull Vector3d at, @Nonnull Vector3d heading, double distance) {
        double ran = 0.0;
        while (distance - ran > NOTHING) {
            double ahead = Math.min(STRIDE, distance - ran) + OFF_THE_WALL;
            double open = Math.min(clear(solid, at, STEP, heading, ahead), clear(low, at, LOW, heading, ahead));
            double stride = open - OFF_THE_WALL;
            if (stride <= NOTHING) {
                return ran + open >= distance - NOTHING ? distance : ran;
            }
            Vector3d next = new Vector3d(at.x + heading.x * stride, at.y, at.z + heading.z * stride);
            double down = clear(solid, next, STEP, DOWN, 2.0 * STEP);
            if (down < 2.0 * STEP) {
                double rise = STEP - down;
                if (rise > NOTHING && clear(solid, next, STEP, UP, rise) < rise) {
                    // A step under a ceiling too low to pass over it.
                    return ran;
                }
                next.y += rise;
            }
            at.set(next);
            ran += stride;
        }
        return distance;
    }

    /** {@code feet} on the ground its body stands on or hangs over; itself when there is none near. */
    @Nonnull
    private Vector3d settled(@Nonnull Vector3d feet) {
        double reach = SETTLE_FROM + SETTLE_DOWN;
        double nearest = reach;
        for (int corner = 0; corner <= 4; corner++) {
            double x = corner == 0 ? 0.0 : (corner & 1) == 0 ? FOOTING : -FOOTING;
            double z = corner == 0 ? 0.0 : corner <= 2 ? FOOTING : -FOOTING;
            nearest = Math.min(nearest,
                    clear(solid, new Vector3d(feet.x + x, feet.y, feet.z + z), SETTLE_FROM, DOWN, reach));
        }
        return new Vector3d(feet.x, nearest < reach ? feet.y + SETTLE_FROM - nearest : feet.y, feet.z);
    }

    private double clear(@Nonnull BlockShapeRay.SolidBoxes shapes, @Nonnull Vector3d at, double height,
                         @Nonnull Vector3d direction, double distance) {
        return BlockShapeRay.clearDistanceAlong(cells, shapes, new Vector3d(at.x, at.y + height, at.z), direction,
                distance);
    }

    /** {@code shape} without what is stepped past: its thin boxes, when it stands clear. Null when nothing is left. */
    @Nullable
    private static Box[] inTheWay(@Nullable Box[] shape) {
        return shape == null || !standsClear(shape) ? shape : only(shape, box -> !isThin(box));
    }

    /**
     * The boxes of {@code shape} a row cannot run over though it is no taller than a step; null when it has none. A
     * thin one always is. In a shape that runs from side to side and leaves its cell bare beside it, so is one no
     * deeper than a body.
     */
    @Nullable
    private static Box[] lowWallsOf(@Nullable Box[] shape) {
        if (shape == null) {
            return null;
        }
        boolean bareBeside = !standsClear(shape) && !coversItsCell(shape);
        return only(shape, box -> isThin(box) || (bareBeside && depth(box) <= BODY + NOTHING));
    }

    private static boolean isThin(@Nonnull Box box) {
        return depth(box) < TREAD - NOTHING;
    }

    private static double depth(@Nonnull Box box) {
        return Math.min(box.max.x - box.min.x, box.max.z - box.min.z);
    }

    /** Whether {@code shape} leaves a way round it: taken whole, it reaches one side of a cell at the most. */
    private static boolean standsClear(@Nonnull Box[] shape) {
        double[] sides = sidesReached(shape);
        return sides[0] + sides[1] < 2.0;
    }

    /** Whether {@code shape}, taken whole, reaches all four sides of a cell, as a block, a stair and a flat half do. */
    private static boolean coversItsCell(@Nonnull Box[] shape) {
        double[] sides = sidesReached(shape);
        return sides[0] >= 2.0 && sides[1] >= 2.0;
    }

    /**
     * How many sides of a cell {@code shape} reaches along X and along Z: the whole numbers its reach takes in, so a
     * block several cells wide reaches each side it crosses too.
     */
    @Nonnull
    private static double[] sidesReached(@Nonnull Box[] shape) {
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY;
        double maxZ = Double.NEGATIVE_INFINITY;
        for (Box box : shape) {
            minX = Math.min(minX, box.min.x);
            maxX = Math.max(maxX, box.max.x);
            minZ = Math.min(minZ, box.min.z);
            maxZ = Math.max(maxZ, box.max.z);
        }
        return new double[] {sidesBetween(minX, maxX), sidesBetween(minZ, maxZ)};
    }

    private static double sidesBetween(double min, double max) {
        return Math.floor(max + AT_A_SIDE) - Math.ceil(min - AT_A_SIDE) + 1.0;
    }

    @Nullable
    private static Box[] only(@Nonnull Box[] shape, @Nonnull Predicate<Box> kept) {
        Box[] found = Arrays.stream(shape).filter(kept).toArray(Box[]::new);
        return found.length == 0 ? null : found;
    }
}
