package com.ziggfreed.common.world.temp;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nonnull;

/**
 * The pure core of {@link TempBlocks#supported}: the game's support test over plain inputs, so a test needs no engine.
 * The game's physics (BlockPhysicsUtil.testBlockPhysics) walks every cell a block's box covers; a cell none of whose
 * support faces reaches outside the box is not tested; with {@code All} (the default) every tested cell needs one of
 * its faces met, with {@code Any} one tested cell does; a face is met by the cell beside it. This reading is stricter
 * than the game's where it cannot tell (an edge or corner face is counted as tested and never met).
 *
 * <p>Cells are relative to the block's origin. The box is the half-open range {@code [min, max)} of whole cells the
 * block's hitbox covers (the unit cell when it stays inside it).
 */
final class SupportRead {

    private SupportRead() {
    }

    /** The cells a block covers, relative to its origin, as a half-open box. */
    record Box(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {

        /** The unit cell: a block whose hitbox stays inside its own cell. */
        static final Box UNIT = new Box(0, 0, 0, 1, 1, 1);

        boolean contains(int x, int y, int z) {
            return x >= minX && x < maxX && y >= minY && y < maxY && z >= minZ && z < maxZ;
        }

        /** Every cell of the box, relative to the origin. */
        @Nonnull
        List<int[]> cells() {
            List<int[]> out = new ArrayList<>();
            for (int x = minX; x < maxX; x++) {
                for (int y = minY; y < maxY; y++) {
                    for (int z = minZ; z < maxZ; z++) {
                        out.add(new int[] {x, y, z});
                    }
                }
            }
            return out;
        }
    }

    /**
     * One support face the block names: the direction of the face and whether its rules, read together, are a plain
     * requirement a whole block beside it meets ({@link TempBlocks}'s {@code plainFull}).
     */
    record Face(int dx, int dy, int dz, boolean plain) {
    }

    /** Is the cell at this offset from the block's origin a whole, fully supportive block? */
    @FunctionalInterface
    interface Whole {
        boolean at(int dx, int dy, int dz);
    }

    /** Would the block stand: the support test over {@code faces} and the cells around the box. */
    static boolean standing(@Nonnull Box box, boolean all, @Nonnull List<Face> faces, @Nonnull Whole whole) {
        boolean anyTested = false;
        boolean anyMet = false;
        for (int[] cell : box.cells()) {
            boolean tested = false;
            boolean met = false;
            for (Face face : faces) {
                if (Math.abs(face.dx()) + Math.abs(face.dy()) + Math.abs(face.dz()) != 1) {
                    // An edge or a corner: never read here, so it never vouches for the block.
                    tested = true;
                    continue;
                }
                int nx = cell[0] + face.dx();
                int ny = cell[1] + face.dy();
                int nz = cell[2] + face.dz();
                if (box.contains(nx, ny, nz)) {
                    continue;
                }
                tested = true;
                met = met || (face.plain() && whole.at(nx, ny, nz));
            }
            if (!tested) {
                continue;
            }
            anyTested = true;
            anyMet = anyMet || met;
            if (all && !met) {
                return false;
            }
        }
        return !anyTested || all || anyMet;
    }
}
