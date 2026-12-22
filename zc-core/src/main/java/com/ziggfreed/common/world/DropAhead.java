package com.ziggfreed.common.world;

import java.util.function.IntPredicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.ziggfreed.common.util.Internal;

/**
 * The one read of "does the ground fall away ahead of me?": a walk from the feet along a level facing, a column at a
 * time, that follows the ground the way a walker would (a step up of one block, a step down shallower than the drop
 * asked about) and answers the first column whose open cells below the walker's level reach {@code min}, or null.
 * zc-entity's {@code ZigDropAhead} condition and zc-cast's ground guide read it, so a talent's "a drop ahead" means
 * the same edge to the condition that opens it and to the mark that shows it.
 *
 * <p><b>What stops the walk.</b> A column whose cell at head height is solid (a wall, a ceiling too low to pass), or
 * a step up of more than one block, ends it with no drop: the ground past a wall is not ahead of anyone. Only a
 * {@link BlockMaterial#Solid} block is ground; water, plants and air are open, so a lake below a cliff reads as the
 * drop it is.
 *
 * <p><b>It never loads a chunk.</b> It reads through {@link SectionBlockCursor}, so a cell whose section is not in
 * memory reads open; within the few blocks a probe walks, the ground a player stands near is always loaded.
 *
 * <p>The walk sits behind a {@link Cells} source and a solid test, so it is tested without a world. World thread for
 * the {@link World} form.
 */
@Internal
public final class DropAhead {

    /** How far apart the walk's samples lie along the facing, in blocks. */
    static final double STEP = 0.4;

    /** The farthest a probe walks, in blocks, whatever its reach asks. */
    public static final double MAX_REACH = 32.0;

    /** The deepest drop a probe asks about, in blocks, whatever its minimum asks. */
    public static final int MAX_DEPTH = 64;

    private DropAhead() {
    }

    /** The block id at a world cell, {@link BlockType#EMPTY_ID} for air and for a cell the read cannot see. */
    @FunctionalInterface
    public interface Cells {
        int blockId(int x, int y, int z);
    }

    /**
     * A drop found ahead: the rim cell {@code (x, y, z)} (the open cell at the walker's level over the fall), how many
     * open cells fall below it ({@code depth}, at least the minimum asked, at most {@link #MAX_DEPTH}) and how far
     * ahead of the feet it lies, in blocks.
     */
    public record Drop(int x, int y, int z, int depth, double distance) {

        /** The rim as a point: the middle of the rim cell's floor, where a mark over the edge stands. */
        @Nonnull
        public Vector3d rim() {
            return new Vector3d(x + 0.5, y + 0.05, z + 0.5);
        }
    }

    /**
     * The first drop of at least {@code min} blocks within {@code reach} blocks of {@code feet} along the level facing
     * {@code (dirX, dirZ)} (any length; a zero facing finds nothing), in {@code world}; null when none.
     */
    @Nullable
    public static Drop find(@Nonnull World world, @Nonnull Vector3d feet, double dirX, double dirZ, double reach,
            int min) {
        SectionBlockCursor cursor = SectionBlockCursor.of(world);
        return find(cursor::blockId, DropAhead::isSolid, feet.x, feet.y, feet.z, dirX, dirZ, reach, min);
    }

    /**
     * {@link #find(World, Vector3d, double, double, double, int)} over a block-id source and a solid test. Pure.
     */
    @Nullable
    public static Drop find(@Nonnull Cells cells, @Nonnull IntPredicate solid, double x, double y, double z,
            double dirX, double dirZ, double reach, int min) {
        double length = Math.sqrt(dirX * dirX + dirZ * dirZ);
        if (!(length > 1.0E-6) || !(reach > 0.0) || !Double.isFinite(x + y + z)) {
            return null;
        }
        double dx = dirX / length;
        double dz = dirZ / length;
        int depthAsked = Math.max(1, Math.min(MAX_DEPTH, min));
        double far = Math.min(MAX_REACH, reach);
        int level = (int) Math.floor(y);
        int lastX = (int) Math.floor(x);
        int lastZ = (int) Math.floor(z);
        for (double t = STEP; t <= far + 1.0E-9; t += STEP) {
            int cx = (int) Math.floor(x + dx * t);
            int cz = (int) Math.floor(z + dz * t);
            if (cx == lastX && cz == lastZ) {
                continue;
            }
            lastX = cx;
            lastZ = cz;
            if (solidAt(cells, solid, cx, level + 1, cz)) {
                return null; // a wall, or a ceiling too low to walk under
            }
            if (solidAt(cells, solid, cx, level, cz)) {
                if (solidAt(cells, solid, cx, level + 2, cz)) {
                    return null; // a step up with no room above it
                }
                level++;
                continue;
            }
            int open = 0;
            while (open < depthAsked && !solidAt(cells, solid, cx, level - 1 - open, cz)) {
                open++;
            }
            if (open >= depthAsked) {
                return new Drop(cx, level, cz, deepest(cells, solid, cx, level, cz, open), t);
            }
            level -= open; // a step down shallower than the drop asked about: the walker follows it
        }
        return null;
    }

    /** How far the fall under rim {@code (x, level, z)} really goes, counting on from {@code known}, at most {@link #MAX_DEPTH}. */
    private static int deepest(@Nonnull Cells cells, @Nonnull IntPredicate solid, int x, int level, int z, int known) {
        int open = known;
        while (open < MAX_DEPTH && !solidAt(cells, solid, x, level - 1 - open, z)) {
            open++;
        }
        return open;
    }

    private static boolean solidAt(@Nonnull Cells cells, @Nonnull IntPredicate solid, int x, int y, int z) {
        int id = cells.blockId(x, y, z);
        return id != BlockType.EMPTY_ID && solid.test(id);
    }

    /**
     * How many open cells lie straight under {@code feet} in {@code world}, counted down from the cell below the one
     * the feet stand in, stopping at the first solid one or at {@code max} (held to {@link #MAX_DEPTH}): 0 for one
     * standing on the ground. zc-entity's {@code ZigAirBelow} condition reads it. World thread.
     */
    public static int openBelow(@Nonnull World world, @Nonnull Vector3d feet, int max) {
        SectionBlockCursor cursor = SectionBlockCursor.of(world);
        return openBelow(cursor::blockId, DropAhead::isSolid, feet.x, feet.y, feet.z, max);
    }

    /** {@link #openBelow(World, Vector3d, int)} over a block-id source and a solid test. Pure. */
    public static int openBelow(@Nonnull Cells cells, @Nonnull IntPredicate solid, double x, double y, double z,
            int max) {
        if (!Double.isFinite(x + y + z)) {
            return 0;
        }
        int cap = Math.max(0, Math.min(MAX_DEPTH, max));
        int cx = (int) Math.floor(x);
        int cz = (int) Math.floor(z);
        int level = (int) Math.floor(y + 1.0E-6);
        int open = 0;
        while (open < cap && !solidAt(cells, solid, cx, level - 1 - open, cz)) {
            open++;
        }
        return open;
    }

    /** A loaded block type whose material is {@link BlockMaterial#Solid}; an id no block answers is open. */
    public static boolean isSolid(int blockId) {
        try {
            BlockType type = BlockType.getAssetMap().getAsset(blockId);
            return type != null && type.getMaterial() == BlockMaterial.Solid;
        } catch (Throwable t) {
            return false;
        }
    }
}
