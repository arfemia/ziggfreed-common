package com.ziggfreed.common.world.near;

import java.util.HashSet;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The bounded flood fill {@link ZigRoomCondition} makes: from one open cell through every open cell it touches by a
 * face, reading each neighbour as open, solid or unseen. The room is closed when the fill ends with no neighbour past
 * {@code reach} blocks of the start on any axis, none unseen (a section not in memory), and no more than
 * {@code maxCells} open cells; a fill that meets any of those is open, and stops there, so the work is never more
 * than {@code maxCells} cells and six reads each, whatever the world around is. The solid cells it met are the
 * room's shell (the walls and the roof, and the floor kept apart). Pure over the reader it is handed.
 */
final class RoomScan {

    /** What a cell is, as the world reads it. */
    static final int OPEN = 0;
    static final int SOLID = 1;
    static final int UNSEEN = 2;

    /** A cell's state, one of {@link #OPEN}, {@link #SOLID} and {@link #UNSEEN}. */
    @FunctionalInterface
    interface Cells {
        int at(int x, int y, int z);
    }

    /** What a fill found: whether it closed, the open cells and the shell it counted, and how many of those the owner placed. */
    record Result(boolean closed, int cells, int shell, int shellOwned) {

        static Result open(int cells) {
            return new Result(false, cells, 0, 0);
        }
    }

    /** The hardest bounds anything may ask for: a fill of more cells, or one reaching further, is not made. */
    static final int HARD_MAX_CELLS = 2000;
    static final int HARD_MAX_REACH = 16;

    private RoomScan() {
    }

    /**
     * Fill from {@code (sx, sy, sz)}, which must be open. {@code owned}, when given, is asked of each shell cell that is
     * not the floor (a cell met only from above).
     */
    @Nonnull
    static Result fill(int sx, int sy, int sz, int reach, int maxCells, @Nonnull Cells cells,
            @Nullable BlockScan.Cells owned) {
        int bound = Math.max(1, Math.min(HARD_MAX_REACH, reach));
        int cap = Math.max(1, Math.min(HARD_MAX_CELLS, maxCells));
        int[] queue = new int[cap * 3];
        Set<Long> seen = new HashSet<>();
        Set<Long> shell = new HashSet<>();
        int head = 0;
        int tail = 0;
        queue[tail++] = sx;
        queue[tail++] = sy;
        queue[tail++] = sz;
        seen.add(key(0, 0, 0));
        int count = 1;
        int[][] faces = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0}};
        while (head < tail) {
            int x = queue[head++];
            int y = queue[head++];
            int z = queue[head++];
            for (int[] face : faces) {
                int nx = x + face[0];
                int ny = y + face[1];
                int nz = z + face[2];
                if (Math.abs(nx - sx) > bound || Math.abs(ny - sy) > bound || Math.abs(nz - sz) > bound) {
                    return Result.open(count);
                }
                int state = cells.at(nx, ny, nz);
                if (state == UNSEEN) {
                    return Result.open(count);
                }
                long at = key(nx - sx, ny - sy, nz - sz);
                if (state == SOLID) {
                    if (face[1] != -1) {
                        shell.add(at);
                    }
                    continue;
                }
                if (seen.add(at)) {
                    if (count >= cap) {
                        return Result.open(count);
                    }
                    count++;
                    queue[tail++] = nx;
                    queue[tail++] = ny;
                    queue[tail++] = nz;
                }
            }
        }
        int owns = 0;
        if (owned != null) {
            for (long packed : shell) {
                if (owned.test(sx + dx(packed), sy + dy(packed), sz + dz(packed))) {
                    owns++;
                }
            }
        }
        return new Result(true, count, shell.size(), owns);
    }

    /** Is {@code owns} of {@code shell} at least {@code percent} percent? A shell of nothing never is. */
    static boolean builtShare(int owns, int shell, double percent) {
        return shell > 0 && owns * 100.0 >= percent * shell;
    }

    // Offsets from the start sit within +-HARD_MAX_REACH+1, so 6 bits each (offset by 32) pack losslessly.
    private static long key(int dx, int dy, int dz) {
        return ((long) (dx + 32) << 16) | ((long) (dy + 32) << 8) | (dz + 32);
    }

    private static int dx(long packed) {
        return (int) ((packed >> 16) & 0xFF) - 32;
    }

    private static int dy(long packed) {
        return (int) ((packed >> 8) & 0xFF) - 32;
    }

    private static int dz(long packed) {
        return (int) (packed & 0xFF) - 32;
    }
}
