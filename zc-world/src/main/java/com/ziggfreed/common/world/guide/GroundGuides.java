package com.ziggfreed.common.world.guide;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.ziggfreed.common.cast.BlockRaystep;
import com.ziggfreed.common.match.MatchKey;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.world.DropAhead;
import com.ziggfreed.common.world.SectionBlockCursor;

/**
 * What a ground guide ({@link ZigGroundGuideInteraction}) points to and where its marks go: the finders for each thing
 * a guide may point to (the nearest block a {@code MatchKey} names, the drop ahead, the ground looked at; the holder's
 * nearest buried cache is {@code world/cache/BuriedCaches}'), and the one planner that turns a holder's feet, a target
 * and the drawing knobs into the points one drawing marks ({@link #plan}, pure, its ground read through a
 * {@link Surface}).
 *
 * <p>Every block read goes through zc-core's {@link SectionBlockCursor}, so nothing loads a chunk: a cell whose section
 * is not in memory reads empty, never a find. World thread.
 */
@Internal
public final class GroundGuides {

    /** How far above the feet a plain line starts, in blocks: about the waist, where a player looking ahead sees it. */
    static final double LINE_LIFT = 1.0;

    /** How far above the ground a mark set on it, or held at the feet's level, stands, in blocks. */
    static final double GROUND_LIFT = 0.1;

    /** The closest two marks of a line stand, in blocks, whatever a file asks. */
    static final double MIN_SPACING = 0.25;

    /** How far above a point the ground under it is looked for, and how far below, in blocks. */
    static final int SURFACE_UP = 3;
    static final int SURFACE_DOWN = 12;

    /** How far ahead a look ray steps between samples, in blocks. */
    private static final double LOOK_STEP = 0.1;

    private GroundGuides() {
    }

    /** The ground under a point: the height of the top of the solid block at or below it, or NaN for none near. */
    @FunctionalInterface
    interface Surface {
        double topAt(double x, double y, double z);
    }

    /**
     * How one drawing marks a target, read off the file with its bounds applied: a dotted {@code line} from the holder
     * (marks {@code spacing} apart, running {@code extend} blocks on past the target), each mark set {@code onGround},
     * the target and the line held at the {@code feetLevel} of the holder, an upright {@code plumb} line joining that
     * level to the ground at the target, and the line turned {@code square} to the block grid.
     */
    record Draw(boolean line, double spacing, boolean onGround, boolean feetLevel, boolean plumb, boolean square,
            double extend) {
    }

    /**
     * The points one drawing marks, from a holder whose feet are at {@code feet} to {@code target}, at most
     * {@code maxPoints} (a line too long for them spreads its marks wider). The target's own mark always comes last.
     * Pure: the ground under a point is read through {@code surface}.
     */
    @Nonnull
    static List<Vector3d> plan(@Nonnull Vector3d feet, @Nonnull Vector3d target, @Nonnull Draw draw,
            @Nonnull Surface surface, int maxPoints) {
        List<Vector3d> out = new ArrayList<>();
        int budget = Math.max(1, maxPoints);
        Vector3d ground = new Vector3d(target);
        if (draw.square()) {
            if (Math.abs(ground.x - feet.x) >= Math.abs(ground.z - feet.z)) {
                ground.z = feet.z;
            } else {
                ground.x = feet.x;
            }
        }
        Vector3d mark = new Vector3d(ground);
        if (draw.feetLevel()) {
            mark.y = feet.y + GROUND_LIFT;
        } else if (draw.onGround()) {
            mark.y = onGround(surface, mark.x, mark.y, mark.z, mark.y);
        }
        double spacing = Math.max(MIN_SPACING, draw.spacing());
        if (draw.plumb() && Math.abs(mark.y - ground.y) > spacing) {
            double from = ground.y;
            double step = mark.y > from ? spacing : -spacing;
            int count = (int) Math.min(budget, Math.floor(Math.abs(mark.y - from) / spacing));
            for (int i = 0; i < count && out.size() < budget - 1; i++) {
                out.add(new Vector3d(mark.x, from + step * i, mark.z));
            }
        }
        if (draw.line()) {
            double lift = draw.feetLevel() || draw.onGround() ? GROUND_LIFT : LINE_LIFT;
            Vector3d start = new Vector3d(feet.x, feet.y + lift, feet.z);
            Vector3d end = draw.feetLevel() ? new Vector3d(mark.x, start.y, mark.z) : new Vector3d(mark);
            Vector3d dir = new Vector3d(end).sub(start);
            double length = dir.length();
            if (length > 1.0E-6) {
                dir.div(length);
                double total = length + Math.max(0.0, draw.extend());
                int room = Math.max(1, budget - 1 - out.size());
                double step = total / spacing > room ? total / room : spacing;
                for (double t = step; t < total - 1.0E-6 && out.size() < budget - 1; t += step) {
                    if (Math.abs(t - length) < step * 0.5) {
                        continue; // the target's own mark stands there
                    }
                    Vector3d p = new Vector3d(start).add(dir.x * t, dir.y * t, dir.z * t);
                    if (draw.onGround() && !draw.feetLevel()) {
                        p.y = onGround(surface, p.x, p.y, p.z, p.y);
                    }
                    out.add(p);
                }
            }
        }
        out.add(mark);
        return out;
    }

    /** {@code y} moved onto the ground under {@code (x, z)} near it, or kept when no ground is near. */
    private static double onGround(@Nonnull Surface surface, double x, double y, double z, double keep) {
        double top = surface.topAt(x, y, z);
        return Double.isFinite(top) ? top + GROUND_LIFT : keep;
    }

    // ==================== finders (world thread) ====================

    /** The ground read off loaded sections: the top of the first solid block at or under a point, near it. */
    @Nonnull
    static Surface surfaceOf(@Nonnull SectionBlockCursor cursor) {
        return (x, y, z) -> {
            int bx = (int) Math.floor(x);
            int bz = (int) Math.floor(z);
            int start = (int) Math.floor(y) + SURFACE_UP;
            for (int by = start; by >= start - SURFACE_UP - SURFACE_DOWN; by--) {
                int id = cursor.blockId(bx, by, bz);
                if (id != BlockType.EMPTY_ID && DropAhead.isSolid(id)) {
                    return by + 1.0;
                }
            }
            return Double.NaN;
        };
    }

    /**
     * The middle of the nearest cell within {@code radius} of {@code from} holding a block one of {@code keys} covers,
     * or null. Each block kind is asked once a scan.
     */
    @Nullable
    static Vector3d nearestBlock(@Nonnull SectionBlockCursor cursor, @Nonnull Vector3d from, double radius,
            @Nonnull List<MatchKey> keys) {
        if (keys.isEmpty() || !(radius > 0.0)) {
            return null;
        }
        int cx = (int) Math.floor(from.x);
        int cy = (int) Math.floor(from.y);
        int cz = (int) Math.floor(from.z);
        int r = (int) Math.ceil(radius);
        double reachSq = radius * radius;
        Map<Integer, Boolean> matches = new HashMap<>();
        double best = Double.MAX_VALUE;
        Vector3d found = null;
        for (int dy = -r; dy <= r; dy++) {
            for (int dz = -r; dz <= r; dz++) {
                for (int dx = -r; dx <= r; dx++) {
                    double dSq = (double) dx * dx + (double) dy * dy + (double) dz * dz;
                    if (dSq > reachSq || dSq >= best) {
                        continue;
                    }
                    int id = cursor.blockId(cx + dx, cy + dy, cz + dz);
                    if (id == BlockType.EMPTY_ID || !matches.computeIfAbsent(id, k -> covers(k, keys))) {
                        continue;
                    }
                    best = dSq;
                    found = new Vector3d(cx + dx + 0.5, cy + dy + 0.5, cz + dz + 0.5);
                }
            }
        }
        return found;
    }

    /** Does a key of {@code keys} cover the block kind at {@code blockIndex}? */
    public static boolean covers(int blockIndex, @Nonnull List<MatchKey> keys) {
        BlockType type = BlockType.getAssetMap().getAsset(blockIndex);
        String id = type == null ? null : type.getId();
        if (id == null) {
            return false;
        }
        String lower = id.toLowerCase(Locale.ROOT);
        for (MatchKey key : keys) {
            if (key.matches(id, lower)) {
                return true;
            }
        }
        return false;
    }

    /** Is the cell holding {@code point} still a block one of {@code keys} covers? */
    static boolean stillThere(@Nonnull SectionBlockCursor cursor, @Nonnull Vector3d point, @Nonnull List<MatchKey> keys) {
        int id = cursor.blockId((int) Math.floor(point.x), (int) Math.floor(point.y), (int) Math.floor(point.z));
        return id != BlockType.EMPTY_ID && covers(id, keys);
    }

    /**
     * The top of the block the holder looks at within {@code reach} (the middle of its upper face), or null when the
     * look meets nothing solid that near.
     */
    @Nullable
    static Vector3d lookedAt(@Nonnull World world, @Nonnull Vector3d eye, @Nonnull Vector3d look, double reach) {
        double length = look.length();
        if (!(length > 1.0E-6) || !(reach > 0.0)) {
            return null;
        }
        Vector3d dir = new Vector3d(look).div(length);
        double clear = BlockRaystep.clearDistance(world, eye, dir, reach, LOOK_STEP, 0.0);
        if (clear >= reach - 1.0E-6) {
            return null;
        }
        double into = clear + 1.0E-4; // the sample that met the solid block lies inside it
        int bx = (int) Math.floor(eye.x + dir.x * into);
        int by = (int) Math.floor(eye.y + dir.y * into);
        int bz = (int) Math.floor(eye.z + dir.z * into);
        return new Vector3d(bx + 0.5, by + 1.0, bz + 0.5);
    }

    /** The rim of the first drop of at least {@code min} blocks within {@code reach} ahead of the feet, or null. */
    @Nullable
    static Vector3d dropAhead(@Nonnull World world, @Nonnull Vector3d feet, @Nonnull Vector3d look, double reach,
            int min) {
        DropAhead.Drop drop = DropAhead.find(world, feet, look.x, look.z, reach, min);
        return drop == null ? null : drop.rim();
    }
}
