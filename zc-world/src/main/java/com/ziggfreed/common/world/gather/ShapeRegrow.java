package com.ziggfreed.common.world.gather;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.BlockTurns;
import com.ziggfreed.common.world.SectionBlockCursor;

/**
 * A gather shape's {@code Regrow}: an Area walk that cut a column down, whose highest block was of the {@code Regrow}
 * families (grass), leaves the column's new top, the block just under the cut, as that same block, so ground cut flat
 * keeps its cover. The write is {@link BlockTurns#turnAt}: the one block turn, which asks the family's one check
 * ({@code BlockAsk}) for the cell before it writes, so a cell the Forgotten Temple or a claim refuses stays as the cut
 * left it. Nothing is added: the block under the cut was already there, and the cut drops what it dropped before.
 *
 * <p>A column is regrown only when it was cut whole, from its highest block down to the new top: the walk took every
 * block of it between, the cell above the highest was no block of the walk's own families (the walk did not stop short
 * of the column's top), and nothing stands in the cut cells now. Planted growth on the old top is not stood back.
 */
final class ShapeRegrow {

    private ShapeRegrow() {
    }

    /** A column the cut may regrow: its cut cells' lowest and highest y and the block that was highest. */
    record Column(int x, int z, int lowY, int topY, @Nonnull String top) {
    }

    /**
     * The columns {@code cells} cut that were topped by a {@code Regrow} family block, read before anything breaks.
     * {@code origin} is the block the player's own swing already took (empty now), counted with its known id.
     */
    @Nonnull
    static List<Column> plan(@Nonnull GatherShapeAsset shape, @Nonnull GatherShapes.Moment moment,
            @Nonnull List<int[]> cells, @Nonnull SectionBlockCursor cursor) {
        GatherShapeAsset.Shape walk = shape.shape();
        GatherShapeAsset.Regrow regrow = walk == null ? null : walk.regrow();
        if (regrow == null || walk.walk() != GatherShapeAsset.Walk.AREA || walk.families().length == 0
                || regrow.families().length == 0 || !GatherShapes.passes(regrow.liveRequires(), moment.context())) {
            return List.of();
        }
        Map<Long, int[]> bounds = new HashMap<>();
        Map<Long, String> highest = new HashMap<>();
        Map<Long, Integer> counts = new HashMap<>();
        Vector3i origin = moment.pos();
        boolean originEmpty = cursor.blockId(origin.x, origin.y, origin.z) == BlockType.EMPTY_ID;
        List<int[]> all = new ArrayList<>(cells);
        if (originEmpty) {
            all.add(new int[] {origin.x, origin.y, origin.z});
        }
        for (int[] cell : all) {
            long key = (((long) cell[0]) << 32) ^ (cell[2] & 0xffffffffL);
            int[] low = bounds.get(key);
            String id = cell[0] == origin.x && cell[1] == origin.y && cell[2] == origin.z && originEmpty
                    ? moment.blockId() : idAt(cursor, cell[0], cell[1], cell[2]);
            if (low == null) {
                bounds.put(key, new int[] {cell[0], cell[2], cell[1], cell[1]});
                highest.put(key, id == null ? "" : id);
            } else {
                low[2] = Math.min(low[2], cell[1]);
                if (cell[1] > low[3]) {
                    low[3] = cell[1];
                    highest.put(key, id == null ? "" : id);
                }
            }
            counts.merge(key, 1, Integer::sum);
        }
        List<Column> out = new ArrayList<>();
        for (Map.Entry<Long, int[]> entry : bounds.entrySet()) {
            int[] b = entry.getValue();
            String top = highest.get(entry.getKey());
            if (top == null || top.isEmpty() || counts.get(entry.getKey()) != b[3] - b[2] + 1
                    || !BlockFamilyConfig.getInstance().holdsAny(regrow.families(), top)) {
                continue;
            }
            int above = cursor.blockId(b[0], b[3] + 1, b[1]);
            if (above != BlockType.EMPTY_ID && GatherShapes.inFamilies(above, walk.families())) {
                continue;
            }
            out.add(new Column(b[0], b[1], b[2], b[3], top));
        }
        return out;
    }

    /** Regrow each planned column whose cut landed: its new top becomes the block that topped it. World thread. */
    static void apply(@Nonnull GatherShapeAsset shape, @Nonnull GatherShapes.Moment moment,
            @Nonnull List<Column> columns, @Nonnull SectionBlockCursor cursor) {
        World world = moment.world();
        if (world == null || columns.isEmpty() || shape.shape() == null) {
            return;
        }
        String[] families = shape.shape().families();
        for (Column column : columns) {
            try {
                if (!cutWhole(cursor, column)) {
                    continue;
                }
                BlockTurns.turnAt(world, moment.ref(), moment.store(),
                        new Vector3i(column.x(), column.lowY() - 1, column.z()), families, column.top(), false);
            } catch (Throwable t) {
                SafeLog.warn("[gather] a regrown column at (" + column.x() + ", " + column.z() + ") failed: "
                        + t.getMessage());
            }
        }
    }

    /** Is every cell the column's cut took empty now? */
    static boolean cutWhole(@Nonnull SectionBlockCursor cursor, @Nonnull Column column) {
        for (int y = column.lowY(); y <= column.topY(); y++) {
            if (cursor.blockId(column.x(), y, column.z()) != BlockType.EMPTY_ID) {
                return false;
            }
        }
        return true;
    }

    @Nullable
    private static String idAt(@Nonnull SectionBlockCursor cursor, int x, int y, int z) {
        int id = cursor.blockId(x, y, z);
        BlockType type = id == BlockType.EMPTY_ID ? null : BlockType.getAssetMap().getAsset(id);
        return type == null ? null : type.getId();
    }
}
