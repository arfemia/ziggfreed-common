package com.ziggfreed.common.world.growth;

import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.SectionBlockCursor;
import com.ziggfreed.common.world.gather.TreeReads;

/**
 * Who a tree grew for: a sapling a player planted (its placer in the placed-block ledger) remembers them through its
 * growth, each log of the tree it grows into carrying a {@link GrowthMark} naming them and the log, written after every
 * stage that pastes a tree ({@link FarmGrowthWatch}). A wild tree carries none. A log a player sets in the cell later,
 * or any other block, never reads as grown, since the mark holds only while its own log stands there.
 */
final class GrownTrees {

    private GrownTrees() {
    }

    /**
     * Mark every log of the tree standing at or just above the sapling's cell as grown for {@code grower}. World task,
     * after the engine's paste of the stage (queued before this).
     */
    static void record(@Nonnull World world, int x, int y, int z, @Nonnull UUID grower) {
        try {
            SectionBlockCursor cursor = SectionBlockCursor.of(world);
            for (int dy = 0; dy <= 2; dy++) {
                String log = blockAt(cursor, x, y + dy, z);
                TreeReads.forget();
                TreeReads.Tree tree = log == null ? null : TreeReads.of(world, x, y + dy, z, log);
                if (tree == null) {
                    continue;
                }
                String who = grower.toString();
                for (int[] cell : tree.logs()) {
                    String id = blockAt(cursor, cell[0], cell[1], cell[2]);
                    if (id != null) {
                        GrowthMarks.write(world, cell[0], cell[1], cell[2], mark -> mark.setGrown(who, id));
                    }
                }
                return;
            }
        } catch (Throwable t) {
            SafeLog.fine("[growth] a grown tree could not be marked: " + t.getMessage());
        }
    }

    /**
     * Who the tree the log {@code blockId} at the cell belongs to grew for: the grower its logs' marks name, or null
     * for a wild tree (or no log). World thread.
     */
    @Nullable
    static UUID grower(@Nullable World world, int x, int y, int z, @Nullable String blockId) {
        TreeReads.Tree tree = TreeReads.of(world, x, y, z, blockId);
        if (tree == null || world == null) {
            return null;
        }
        SectionBlockCursor cursor = SectionBlockCursor.of(world);
        boolean first = true;
        for (int[] cell : tree.logs()) {
            String id = first && blockId != null ? blockId : blockAt(cursor, cell[0], cell[1], cell[2]);
            first = false;
            if (id == null) {
                continue;
            }
            String named = GrowthMarks.read(world, cell[0], cell[1], cell[2], mark -> mark.grownByFor(id), null);
            UUID grower = GrowthMarks.uuid(named);
            if (grower != null) {
                return grower;
            }
        }
        return null;
    }

    @Nullable
    private static String blockAt(@Nonnull SectionBlockCursor cursor, int x, int y, int z) {
        int index = cursor.blockId(x, y, z);
        if (index == BlockType.EMPTY_ID) {
            return null;
        }
        BlockType type = BlockType.getAssetMap().getAsset(index);
        return type == null ? null : type.getId();
    }
}
