package com.ziggfreed.common.world.building;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import javax.annotation.Nonnull;

import org.joml.Vector3i;

/**
 * The cells a shaped placement lays beyond the block placed, in the order they go down: pure geometry over the
 * walk, the block placed, the player's level facing and the shape's size and width. Every walk is capped at
 * {@link #MAX_CELLS} cells, so no rule can ask for a wall of a thousand blocks.
 */
public final class ShapeCells {

    /** The most cells one shaped placement lays. */
    public static final int MAX_CELLS = 64;

    /** The longest a walk may be, in blocks. */
    public static final int MAX_SIZE = 16;

    private ShapeCells() {
    }

    /**
     * The level facing, as a unit step on X or Z, from the player at {@code (px, pz)} toward the block centre
     * {@code (bx + 0.5, bz + 0.5)}: the axis that moved most, +Z when the player stands on the block.
     */
    @Nonnull
    public static Vector3i facing(double px, double pz, int bx, int bz) {
        double dx = bx + 0.5 - px;
        double dz = bz + 0.5 - pz;
        if (Math.abs(dx) < 1.0e-6 && Math.abs(dz) < 1.0e-6) {
            return new Vector3i(0, 0, 1);
        }
        return Math.abs(dx) >= Math.abs(dz) ? new Vector3i(dx > 0 ? 1 : -1, 0, 0) : new Vector3i(0, 0, dz > 0 ? 1 : -1);
    }

    /**
     * The cells of {@code walk} from {@code origin}, the block placed left out. {@code size} is the walk's length with
     * the block placed counted (an arch's height), {@code width} a floor's side or an arch's span, {@code facing} a
     * unit step on X or Z, {@code down} a stair going down instead of up.
     */
    @Nonnull
    public static List<Vector3i> cells(@Nonnull BuildRuleAsset.Walk walk, @Nonnull Vector3i origin,
            @Nonnull Vector3i facing, boolean down, int size, int width) {
        int length = Math.max(1, Math.min(MAX_SIZE, size));
        int span = Math.max(1, Math.min(MAX_SIZE, width));
        List<Vector3i> out = new ArrayList<>();
        switch (walk) {
            case LINE -> {
                for (int i = 1; i < length; i++) {
                    out.add(new Vector3i(origin.x + facing.x * i, origin.y, origin.z + facing.z * i));
                }
            }
            case STAIR -> {
                int step = down ? -1 : 1;
                for (int i = 1; i < length; i++) {
                    out.add(new Vector3i(origin.x + facing.x * i, origin.y + step * i, origin.z + facing.z * i));
                }
            }
            case COLUMN -> {
                for (int i = 1; i < length; i++) {
                    out.add(new Vector3i(origin.x, origin.y + i, origin.z));
                }
            }
            case HANG -> {
                for (int i = 1; i < length; i++) {
                    out.add(new Vector3i(origin.x, origin.y - i, origin.z));
                }
            }
            case FLOOR -> {
                int back = (span - 1) / 2;
                int ahead = span - 1 - back;
                for (int a = -back; a <= ahead; a++) {
                    for (int b = -back; b <= ahead; b++) {
                        if (a != 0 || b != 0) {
                            out.add(new Vector3i(origin.x + a, origin.y, origin.z + b));
                        }
                    }
                }
                out.sort(Comparator.comparingInt((Vector3i c) -> Math.abs(c.x - origin.x) + Math.abs(c.z - origin.z)));
            }
            case ARCH -> {
                // Across the facing: the block placed is the left leg's foot, the span runs to the right.
                int sx = -facing.z;
                int sz = facing.x;
                int top = length - 1;
                for (int y = 1; y <= top; y++) {
                    out.add(new Vector3i(origin.x, origin.y + y, origin.z));
                }
                for (int s = 1; s < span; s++) {
                    out.add(new Vector3i(origin.x + sx * s, origin.y + top, origin.z + sz * s));
                }
                int far = span - 1;
                if (far > 0) {
                    for (int y = top - 1; y >= 0; y--) {
                        out.add(new Vector3i(origin.x + sx * far, origin.y + y, origin.z + sz * far));
                    }
                }
            }
            default -> {
            }
        }
        return out.size() > MAX_CELLS ? List.copyOf(out.subList(0, MAX_CELLS)) : out;
    }
}
