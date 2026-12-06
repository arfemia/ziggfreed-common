package com.ziggfreed.common.proc;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import javax.annotation.Nonnull;

import org.joml.Vector3d;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.ziggfreed.common.world.SectionBlockCursor;

/**
 * The world reads a sense makes that need no entity: the cells around a spot holding a block of a family, and where one
 * viewer sees a find through stone. Pure over a block-id source, so the rules are tested without a world.
 */
final class SenseScan {

    /** How far one step of a line of sight walks, in blocks. */
    static final double SIGHT_STEP = 0.25;

    /** One block found: its cell and the block id it held when found, and its squared distance from the centre. */
    record Cell(int x, int y, int z, int blockId, double distanceSq) {
    }

    /** A source of block ids by cell: a world's sections in play, or a test's map. Air is {@link BlockType#EMPTY_ID}. */
    @FunctionalInterface
    interface Blocks {
        int blockId(int x, int y, int z);

        @Nonnull
        static Blocks of(@Nonnull SectionBlockCursor cursor) {
            return cursor::blockId;
        }
    }

    private SenseScan() {
    }

    /**
     * Every cell within {@code reach} of {@code centre} whose block {@code wanted} accepts (asked once per block id),
     * one find per two-block cube (adjacent finds share one), nearest first, at most {@code cap}.
     */
    @Nonnull
    static List<Cell> cells(@Nonnull Blocks blocks, @Nonnull Vector3d centre, double reach,
            @Nonnull Predicate<Integer> wanted, int cap) {
        return cells(blocks, centre, reach, wanted, (x, y, z) -> true, cap);
    }

    /** A test of one cell that already matched by block id: its owner, its growth stage. */
    @FunctionalInterface
    interface CellFilter {
        boolean accepts(int x, int y, int z);
    }

    /**
     * {@link #cells(Blocks, Vector3d, double, Predicate, int)} that also asks {@code filter} of each cell whose block
     * matched, before the cell counts toward a find or the cap.
     */
    @Nonnull
    static List<Cell> cells(@Nonnull Blocks blocks, @Nonnull Vector3d centre, double reach,
            @Nonnull Predicate<Integer> wanted, @Nonnull CellFilter filter, int cap) {
        List<Cell> out = new ArrayList<>();
        if (!(reach > 0.0) || cap <= 0) {
            return out;
        }
        int cx = (int) Math.floor(centre.x);
        int cy = (int) Math.floor(centre.y);
        int cz = (int) Math.floor(centre.z);
        int r = (int) Math.ceil(reach);
        double reachSq = reach * reach;
        Map<Integer, Boolean> matches = new HashMap<>();
        Set<Long> cubes = new HashSet<>();
        for (int dy = -r; dy <= r; dy++) {
            for (int dz = -r; dz <= r; dz++) {
                for (int dx = -r; dx <= r; dx++) {
                    double dSq = (double) dx * dx + (double) dy * dy + (double) dz * dz;
                    if (dSq > reachSq) {
                        continue;
                    }
                    int x = cx + dx;
                    int y = cy + dy;
                    int z = cz + dz;
                    int id = blocks.blockId(x, y, z);
                    if (id == BlockType.EMPTY_ID) {
                        continue;
                    }
                    Boolean match = matches.computeIfAbsent(id, wanted::test);
                    if (!match || !filter.accepts(x, y, z)) {
                        continue;
                    }
                    long cube = (((long) (x >> 1)) & 0x1FFFFFL) << 42 | (((long) (y >> 1)) & 0x1FFFFFL) << 21
                            | (((long) (z >> 1)) & 0x1FFFFFL);
                    if (cubes.add(cube)) {
                        out.add(new Cell(x, y, z, id, dSq));
                    }
                }
            }
        }
        out.sort(Comparator.comparingDouble(Cell::distanceSq));
        return out.size() > cap ? new ArrayList<>(out.subList(0, cap)) : out;
    }

    /**
     * Where a viewer whose eye is at {@code eye} sees a block find at cell {@code (bx, by, bz)}: the last open point on
     * the line of sight before it first enters a solid cell (the find's own, when nothing stands between).
     */
    @Nonnull
    static Vector3d sightOfCell(@Nonnull Blocks blocks, @Nonnull Vector3d eye, int bx, int by, int bz) {
        return walk(blocks, eye, new Vector3d(bx + 0.5, by + 0.5, bz + 0.5), true, bx, by, bz);
    }

    /**
     * Where a viewer whose eye is at {@code eye} sees a point {@code target} (a creature's chest, a spot): the last open
     * point on the line of sight before a solid block, on the wall face the target lies behind, or the target itself in
     * plain view.
     */
    @Nonnull
    static Vector3d sightOf(@Nonnull Blocks blocks, @Nonnull Vector3d eye, @Nonnull Vector3d target) {
        return walk(blocks, eye, target, false, 0, 0, 0);
    }

    /**
     * {@code count} points two blocks apart from {@code from} toward {@code to} (a trail toward a far place), level with
     * {@code from}, never past {@code to}. Pure.
     */
    @Nonnull
    static List<Vector3d> trail(@Nonnull Vector3d from, @Nonnull Vector3d to, int count) {
        List<Vector3d> out = new ArrayList<>();
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        double length = Math.sqrt(dx * dx + dz * dz);
        if (count <= 0 || length < 1.0E-6) {
            return out;
        }
        for (int i = 1; i <= count; i++) {
            double t = 2.0 * i;
            if (t >= length) {
                break;
            }
            out.add(new Vector3d(from.x + dx / length * t, from.y, from.z + dz / length * t));
        }
        return out;
    }

    private static Vector3d walk(@Nonnull Blocks blocks, @Nonnull Vector3d eye, @Nonnull Vector3d target,
            boolean stopAtCell, int bx, int by, int bz) {
        Vector3d dir = new Vector3d(target).sub(eye);
        double length = dir.length();
        if (length < 1.0E-6) {
            return new Vector3d(target);
        }
        dir.div(length);
        Vector3d last = new Vector3d(eye);
        for (double t = SIGHT_STEP; t < length; t += SIGHT_STEP) {
            Vector3d p = new Vector3d(eye).add(dir.x * t, dir.y * t, dir.z * t);
            int x = (int) Math.floor(p.x);
            int y = (int) Math.floor(p.y);
            int z = (int) Math.floor(p.z);
            if ((stopAtCell && x == bx && y == by && z == bz) || blocks.blockId(x, y, z) != BlockType.EMPTY_ID) {
                return last;
            }
            last = p;
        }
        return stopAtCell ? last : new Vector3d(target);
    }
}
