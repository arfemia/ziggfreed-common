package com.ziggfreed.common.instance.dungeon.layout;

import com.ziggfreed.common.util.Internal;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** The block cells a room covers, both corners in: {@code min} holds the least of each axis, {@code max} the most. */
@Internal
public record Box(@Nonnull Cell min, @Nonnull Cell max) {

    public Box {
        Cell lo = new Cell(Math.min(min.x(), max.x()), Math.min(min.y(), max.y()), Math.min(min.z(), max.z()));
        Cell hi = new Cell(Math.max(min.x(), max.x()), Math.max(min.y(), max.y()), Math.max(min.z(), max.z()));
        min = lo;
        max = hi;
    }

    /** The box from the origin cell to {@code size} less one on each axis: a layout's bounds. */
    @Nonnull
    public static Box ofSize(@Nonnull Cell size) {
        return new Box(Cell.ZERO, new Cell(Math.max(0, size.x() - 1), Math.max(0, size.y() - 1),
                Math.max(0, size.z() - 1)));
    }

    /** This box after {@code turns} quarter turns about the anchor. */
    @Nonnull
    public Box turned(int turns) {
        return new Box(min.turned(turns), max.turned(turns));
    }

    @Nonnull
    public Box shifted(@Nonnull Cell by) {
        return new Box(min.plus(by), max.plus(by));
    }

    public boolean contains(@Nonnull Cell cell) {
        return cell.x() >= min.x() && cell.x() <= max.x()
                && cell.y() >= min.y() && cell.y() <= max.y()
                && cell.z() >= min.z() && cell.z() <= max.z();
    }

    /** Whether the two share a cell. */
    public boolean overlaps(@Nonnull Box other) {
        return min.x() <= other.max.x() && max.x() >= other.min.x()
                && min.y() <= other.max.y() && max.y() >= other.min.y()
                && min.z() <= other.max.z() && max.z() >= other.min.z();
    }

    /**
     * How far apart the nearest cells of the two boxes stand, centre to centre, in blocks: 0 when they share a cell,
     * so every cell of one stands at least this far from every cell of the other.
     */
    public double distanceTo(@Nonnull Box other) {
        long dx = Math.max(0, Math.max(other.min.x() - max.x(), min.x() - other.max.x()));
        long dy = Math.max(0, Math.max(other.min.y() - max.y(), min.y() - other.max.y()));
        long dz = Math.max(0, Math.max(other.min.z() - max.z(), min.z() - other.max.z()));
        return Math.sqrt((double) (dx * dx + dy * dy + dz * dz));
    }

    /** Whether every cell of this box lies in {@code outer}. */
    public boolean within(@Nonnull Box outer) {
        return outer.contains(min) && outer.contains(max);
    }

    /** The cells the two share, or null when they share none. */
    @Nullable
    public Box intersection(@Nonnull Box other) {
        if (!overlaps(other)) {
            return null;
        }
        return new Box(new Cell(Math.max(min.x(), other.min.x()), Math.max(min.y(), other.min.y()),
                Math.max(min.z(), other.min.z())), new Cell(Math.min(max.x(), other.max.x()),
                Math.min(max.y(), other.max.y()), Math.min(max.z(), other.max.z())));
    }

    /** The least box holding every cell of both. */
    @Nonnull
    public Box union(@Nonnull Box other) {
        return new Box(new Cell(Math.min(min.x(), other.min.x()), Math.min(min.y(), other.min.y()),
                Math.min(min.z(), other.min.z())), new Cell(Math.max(max.x(), other.max.x()),
                Math.max(max.y(), other.max.y()), Math.max(max.z(), other.max.z())));
    }

    /** This box grown by {@code by} cells on every side of each axis. */
    @Nonnull
    public Box grown(int by) {
        return new Box(new Cell(min.x() - by, min.y() - by, min.z() - by),
                new Cell(max.x() + by, max.y() + by, max.z() + by));
    }

    public long volume() {
        return (long) (max.x() - min.x() + 1) * (max.y() - min.y() + 1) * (max.z() - min.z() + 1);
    }
}
