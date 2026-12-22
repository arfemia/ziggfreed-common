package com.ziggfreed.common.cast;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector2d;
import org.joml.Vector3d;

import com.hypixel.hytale.math.iterator.BlockIterator;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.collision.CollisionMath;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.ziggfreed.common.world.SectionBlockCursor;

/**
 * How far a ray goes before it enters a solid block's real shape. Where {@link BlockRaystep} samples
 * whole cells (what a step or a landing wants), this tests the boxes the block is really made of, each
 * turned as the block is, so a ray passes over a half block or a fence and through an open doorway, and is
 * still stopped by a pane thinner than any step. The boxes are the collision shape, not the drawn one: a
 * fence and a ladder are each one panel the full width of the cell, so nothing passes between their bars.
 *
 * <p>Only a {@link BlockMaterial#Solid} block stops it. An unknown block and a cell whose section is not
 * in memory are clear, and no chunk is ever loaded. A box the ray starts inside never stops it, so a
 * caster whose eye is within a ladder's or a fence's panel shoots out of it; a box the ray starts against does.
 *
 * <p>Reached through {@link RaycastTargeting#clearDistance}, and through {@link GroundWalk} for what travels
 * along the ground. The walk sits behind a package-private cell
 * source and box lookup, so it is tested without a world.
 */
final class BlockShapeRay {

    /** How deep a start may sit in a box and still count as against its face, so rounding never lets a ray through. */
    private static final double AGAINST = 1.0e-6;

    private BlockShapeRay() {}

    /** What stands in a world cell: {@code SectionBlockCursor}'s three reads, with a fake in the test. */
    interface Cells {
        int blockId(int x, int y, int z);

        int rotationIndex(int x, int y, int z);

        int filler(int x, int y, int z);
    }

    /** A block's boxes, turned, measured from the block's own cell; null for a block that stops nothing. */
    @FunctionalInterface
    interface SolidBoxes {
        @Nullable
        Box[] of(int blockId, int rotationIndex);
    }

    /**
     * The distance along {@code direction} (a unit vector) at which the ray enters a solid block's shape,
     * or {@code maxDistance} when it meets none. With no world, and for a ray with no length or no
     * direction, {@code maxDistance} too. World-thread only.
     */
    static double clearDistance(@Nullable World world, @Nonnull Vector3d origin, @Nonnull Vector3d direction,
                                double maxDistance) {
        if (world == null) {
            return maxDistance;
        }
        return clearDistanceAlong(cellsOf(world), BlockShapeRay::solidBoxes, origin, direction, maxDistance);
    }

    /** {@link #clearDistance} over a cell source and a box lookup. */
    static double clearDistanceAlong(@Nonnull Cells cells, @Nonnull SolidBoxes boxes, @Nonnull Vector3d origin,
                                     @Nonnull Vector3d direction, double maxDistance) {
        double lengthSquared = direction.lengthSquared();
        if (!(maxDistance > 0.0) || !(lengthSquared > 0.0) || !origin.isFinite() || !direction.isFinite()
                || !Double.isFinite(maxDistance)) {
            return maxDistance;
        }
        double[] nearest = {maxDistance};
        Vector2d span = new Vector2d();
        BlockIterator.iterateFromTo(origin.x, origin.y, origin.z,
                origin.x + direction.x * maxDistance,
                origin.y + direction.y * maxDistance,
                origin.z + direction.z * maxDistance,
                (x, y, z, px, py, pz, qx, qy, qz) -> {
                    // A cell of a large block tests all of that block's boxes, so the walk goes on until the
                    // cells themselves lie past the nearest box found.
                    double cellAt = ((x + px - origin.x) * direction.x
                            + (y + py - origin.y) * direction.y
                            + (z + pz - origin.z) * direction.z) / lengthSquared;
                    if (cellAt > nearest[0]) {
                        return false;
                    }
                    int blockId = cells.blockId(x, y, z);
                    if (blockId == BlockType.EMPTY_ID) {
                        return true;
                    }
                    Box[] shape = boxes.of(blockId, cells.rotationIndex(x, y, z));
                    if (shape == null) {
                        return true;
                    }
                    int filler = cells.filler(x, y, z);
                    int blockX = x - FillerBlockUtil.unpackX(filler);
                    int blockY = y - FillerBlockUtil.unpackY(filler);
                    int blockZ = z - FillerBlockUtil.unpackZ(filler);
                    for (Box box : shape) {
                        nearest[0] = Math.min(nearest[0],
                                entry(origin, direction, blockX, blockY, blockZ, box, span));
                    }
                    return true;
                });
        return nearest[0];
    }

    /**
     * Where the ray enters {@code box} standing at the given cell, or infinity when it misses it, only
     * grazes an edge or a corner, has it behind, or starts inside it. The span starts unbounded, not at the
     * origin as {@code CollisionMath.intersectRayAABB} has it, since that is what tells a box the ray
     * starts inside from one it starts against.
     */
    private static double entry(@Nonnull Vector3d origin, @Nonnull Vector3d direction, int blockX, int blockY,
                                int blockZ, @Nonnull Box box, @Nonnull Vector2d span) {
        span.set(Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY);
        boolean met = CollisionMath.intersect1D(origin.x, direction.x, blockX + box.min.x, blockX + box.max.x, span)
                && CollisionMath.intersect1D(origin.y, direction.y, blockY + box.min.y, blockY + box.max.y, span)
                && CollisionMath.intersect1D(origin.z, direction.z, blockZ + box.min.z, blockZ + box.max.z, span);
        if (!met || span.x < -AGAINST || span.y <= Math.max(0.0, span.x)) {
            return Double.POSITIVE_INFINITY;
        }
        return Math.max(0.0, span.x);
    }

    /** The boxes of a loaded block whose material is Solid; null for any other, and for an id no block answers. */
    @Nullable
    static Box[] solidBoxes(int blockId, int rotationIndex) {
        BlockType type = BlockType.getAssetMap().getAsset(blockId);
        if (type == null || type.isUnknown() || type.getMaterial() != BlockMaterial.Solid) {
            return null;
        }
        BlockBoundingBoxes hitbox = BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        BlockBoundingBoxes.RotatedVariantBoxes turned = hitbox == null ? null : hitbox.get(rotationIndex);
        return turned == null ? null : turned.getDetailBoxes();
    }

    @Nonnull
    static Cells cellsOf(@Nonnull World world) {
        SectionBlockCursor cursor = SectionBlockCursor.of(world);
        return new Cells() {
            @Override
            public int blockId(int x, int y, int z) {
                return cursor.blockId(x, y, z);
            }

            @Override
            public int rotationIndex(int x, int y, int z) {
                return cursor.rotationIndex(x, y, z);
            }

            @Override
            public int filler(int x, int y, int z) {
                return cursor.filler(x, y, z);
            }
        };
    }
}
