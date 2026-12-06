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

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;

/**
 * One far-ground scan ({@link SenseFar}): a walk over the cells within {@code reach} of a centre that spends at most a
 * budget of cell reads each time it is asked to {@link #step}, and carries on where it stopped. Pure over a block-id
 * source, so the rules are tested without a world. A cell whose section is not loaded answers {@link #UNSEEN} and the
 * walk jumps the rest of that section's row at once, so unloaded ground costs one read a row.
 */
final class SenseFarScan {

    /** What a cell answers when its section is not in memory ({@code SectionBlockCursor.UNSEEN}). */
    static final int UNSEEN = Integer.MIN_VALUE;

    /** The most finds kept before the farthest are let go. */
    static final int KEEP_FINDS = 1024;

    /** A block id source by cell; {@link #UNSEEN} for a cell whose section is not loaded. */
    @FunctionalInterface
    interface Cells {
        int blockId(int x, int y, int z);
    }

    /** One block found: its cell and its squared distance from the centre. */
    record Found(int x, int y, int z, double distanceSq) {
    }

    private final Vector3d origin;
    private final int cx;
    private final int cy;
    private final int cz;
    private final int r;
    private final int stride;
    private final double reachSq;
    private int dy;
    private int dz;
    private int dx;
    private int rowMax;
    private boolean rowReady;
    private boolean done;
    private final List<Found> found = new ArrayList<>();
    private final Set<Long> cubes = new HashSet<>();
    private final Map<Integer, Boolean> matches = new HashMap<>();

    SenseFarScan(@Nonnull Vector3d centre, double reach, int stride) {
        this.origin = new Vector3d(centre);
        this.cx = (int) Math.floor(centre.x);
        this.cy = (int) Math.floor(centre.y);
        this.cz = (int) Math.floor(centre.z);
        this.stride = Math.max(1, stride);
        this.r = (int) Math.ceil(Math.max(0.0, reach));
        this.reachSq = reach * reach;
        this.dy = -(r / this.stride) * this.stride;
        this.dz = this.dy;
        this.done = !(reach > 0.0);
    }

    /** Where the scan began. */
    @Nonnull
    Vector3d origin() {
        return origin;
    }

    boolean done() {
        return done;
    }

    /** {@link #step(Cells, Predicate, SenseScan.CellFilter, int)} with every cell of a wanted block kept. */
    int step(@Nonnull Cells cells, @Nonnull Predicate<Integer> wanted, int budget) {
        return step(cells, wanted, (x, y, z) -> true, budget);
    }

    /**
     * Read up to {@code budget} cells more; every cell holding a block {@code wanted} accepts (asked once per block id)
     * that {@code keep} also accepts (the sense's {@code Where}: placed by the viewer, a growth stage) is a find, one per
     * two-block cube. Answers how many cells it read.
     */
    int step(@Nonnull Cells cells, @Nonnull Predicate<Integer> wanted, @Nonnull SenseScan.CellFilter keep,
            int budget) {
        int used = 0;
        while (!done && used < budget) {
            if (!rowReady) {
                double rem = reachSq - (double) dy * dy - (double) dz * dz;
                if (rem < 0.0) {
                    nextRow();
                    continue;
                }
                rowMax = (int) Math.floor(Math.sqrt(rem));
                dx = -(rowMax / stride) * stride;
                rowReady = true;
            }
            if (dx > rowMax) {
                rowReady = false;
                nextRow();
                continue;
            }
            int x = cx + dx;
            int y = cy + dy;
            int z = cz + dz;
            int id = cells.blockId(x, y, z);
            used++;
            if (id == UNSEEN) {
                int next = (Math.floorDiv(x, ChunkUtil.SIZE) + 1) * ChunkUtil.SIZE;
                int jump = Math.floorDiv(next - cx + stride - 1, stride) * stride;
                dx = Math.max(dx + stride, jump);
                continue;
            }
            if (id != BlockType.EMPTY_ID && matches.computeIfAbsent(id, wanted::test) && keep.accepts(x, y, z)) {
                if (cubes.add(cubeOf(x, y, z))) {
                    found.add(new Found(x, y, z, (double) dx * dx + (double) dy * dy + (double) dz * dz));
                    if (found.size() > KEEP_FINDS) {
                        found.sort(Comparator.comparingDouble(Found::distanceSq));
                        found.subList(KEEP_FINDS / 2, found.size()).clear();
                        cubes.clear();
                        for (Found kept : found) {
                            cubes.add(cubeOf(kept.x(), kept.y(), kept.z()));
                        }
                    }
                }
            }
            dx += stride;
        }
        return used;
    }

    /** The nearest {@code cap} finds so far, nearest first. */
    @Nonnull
    List<Found> result(int cap) {
        List<Found> out = new ArrayList<>(found);
        out.sort(Comparator.comparingDouble(Found::distanceSq));
        return cap > 0 && out.size() > cap ? new ArrayList<>(out.subList(0, cap)) : out;
    }

    /** The two-block cube a cell belongs to, as one key. */
    private static long cubeOf(int x, int y, int z) {
        return (((long) (x >> 1)) & 0x1FFFFFL) << 42 | (((long) (y >> 1)) & 0x1FFFFFL) << 21
                | (((long) (z >> 1)) & 0x1FFFFFL);
    }

    private void nextRow() {
        dz += stride;
        if (dz > r) {
            dz = -(r / stride) * stride;
            dy += stride;
            if (dy > r) {
                done = true;
            }
        }
    }
}
