package com.ziggfreed.common.world.near;

import java.util.HashSet;
import java.util.Set;
import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The walk {@link ZigBlocksNearCondition} makes over the cells around a point: a ball of a radius, or a box, counting
 * the cells whose block matches and, when asked, how many kinds of block they are, stopping as soon as the answer is
 * known. Pure over the readers it is handed, so it needs no world to test.
 */
final class BlockScan {

    /** A block id at a world cell (an index into the block type map). */
    @FunctionalInterface
    interface Blocks {
        int at(int x, int y, int z);
    }

    /** A further test of a matching cell (the holder placed it), asked only of cells whose block matched. */
    @FunctionalInterface
    interface Cells {
        boolean test(int x, int y, int z);
    }

    /** What a walk found: matching cells and distinct kinds among them, each as far as the walk needed to count. */
    record Found(int count, int kinds) {
    }

    /**
     * The cells to walk: a ball of {@code radius} round the centre, or, when {@code width} is above 0, a box of
     * {@code width} by {@code height} by {@code depth} cells centred on it (an even side reaching one further on its
     * positive half).
     */
    record Shape(double radius, int width, int height, int depth) {

        boolean isBox() {
            return width > 0;
        }
    }

    private BlockScan() {
    }

    /**
     * Walk {@code shape} round {@code cx, cy, cz}: count each cell whose block {@code matches} accepts and
     * {@code also} (when given) passes, and the distinct kinds among them ({@code kindOf}, when given). Stops once
     * {@code count} passes {@code stopAbove} (the most that still holds), or, with no such bound, once both
     * {@code needCount} and {@code needKinds} are met.
     */
    @Nonnull
    static Found walk(int cx, int cy, int cz, @Nonnull Shape shape, @Nonnull Blocks blocks,
            @Nonnull IntPredicate matches, @Nullable Cells also, @Nullable IntUnaryOperator kindOf, int needCount,
            int needKinds, @Nullable Integer stopAbove) {
        int count = 0;
        Set<Integer> kinds = kindOf == null ? null : new HashSet<>();
        int loX;
        int hiX;
        int loY;
        int hiY;
        int loZ;
        int hiZ;
        double r2 = 0.0;
        if (shape.isBox()) {
            loX = -(shape.width() - 1) / 2;
            hiX = shape.width() / 2;
            loY = -(shape.height() - 1) / 2;
            hiY = shape.height() / 2;
            loZ = -(shape.depth() - 1) / 2;
            hiZ = shape.depth() / 2;
        } else {
            int r = (int) Math.floor(shape.radius());
            loX = -r;
            hiX = r;
            loY = -r;
            hiY = r;
            loZ = -r;
            hiZ = r;
            r2 = shape.radius() * shape.radius();
        }
        for (int dy = loY; dy <= hiY; dy++) {
            for (int dx = loX; dx <= hiX; dx++) {
                for (int dz = loZ; dz <= hiZ; dz++) {
                    if (!shape.isBox() && (double) dx * dx + (double) dy * dy + (double) dz * dz > r2) {
                        continue;
                    }
                    int x = cx + dx;
                    int y = cy + dy;
                    int z = cz + dz;
                    int id = blocks.at(x, y, z);
                    if (!matches.test(id) || (also != null && !also.test(x, y, z))) {
                        continue;
                    }
                    count++;
                    if (kinds != null) {
                        kinds.add(kindOf.applyAsInt(id));
                    }
                    int kindCount = kinds == null ? 0 : kinds.size();
                    if (stopAbove != null) {
                        if (count > stopAbove) {
                            return new Found(count, kindCount);
                        }
                    } else if (count >= needCount && kindCount >= needKinds) {
                        return new Found(count, kindCount);
                    }
                }
            }
        }
        return new Found(count, kinds == null ? 0 : kinds.size());
    }
}
