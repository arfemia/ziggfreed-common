package com.ziggfreed.common.world.gather;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntFunction;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.world.SectionBlockCursor;

/**
 * The tree a log belongs to: every log joined to it through logs of the same tree (the {@code Log} block family, and of
 * the same kind as the first: the same tree sapling where one is known, else the same block), corner to corner, inside
 * the gather walks' bounds ({@link ShapeWalks}, at most {@value #MAX_LOGS} logs). A finds row asks how big that tree is
 * and where the log stands in it; a grown tree's records are read along it. The first block counts whether it still
 * stands or was just broken, so a read made as the break lands and one made a moment after agree.
 *
 * <p>A read made for one break is kept {@value #KEEP_MS} ms per cell, so every row and gate asking about the same
 * break walks the tree once. Never loads a chunk: a cell it cannot see is no log.
 */
@Internal
public final class TreeReads {

    /** The most logs a tree read counts. */
    public static final int MAX_LOGS = ShapeWalks.MAX_COUNT;

    /** How long a read stays answered for the same cell, in milliseconds. */
    public static final long KEEP_MS = 1_000L;

    /** One tree: its logs (the first block first), and how far the first stands above the lowest. */
    public record Tree(@Nonnull List<int[]> logs, int height) {

        /** How many logs the tree holds, the first block among them. */
        public int size() {
            return logs.size();
        }
    }

    /** A tree's kind for a block index: the same kind joins one tree. Null for a block that is no log. */
    @FunctionalInterface
    public interface Kinds {
        @Nullable
        Object kindOf(int blockIndex);
    }

    private record Key(@Nonnull Object world, int x, int y, int z) {
    }

    private record Kept(@Nonnull Tree tree, long at) {
    }

    private static final Map<Key, Kept> KEPT = new ConcurrentHashMap<>();

    @Nonnull
    private static volatile Kinds kinds = TreeReads::sameBlock;

    private TreeReads() {
    }

    /**
     * Tell the reads how to name a log's tree kind (zc-world's growth fills it with the tree's sapling, so two woods
     * of one tree stay one tree and two trees side by side stay two). Until then a tree is one block id.
     */
    public static void kinds(@Nonnull Kinds supplied) {
        kinds = supplied;
        KEPT.clear();
    }

    /**
     * The tree the log {@code blockId} at the cell belongs to, or null when {@code blockId} is no log. World thread (a
     * plain read of loaded sections).
     */
    @Nullable
    public static Tree of(@Nullable World world, int x, int y, int z, @Nullable String blockId) {
        if (world == null || blockId == null) {
            return null;
        }
        int originIndex = BlockType.getAssetMap().getIndex(blockId);
        if (originIndex == Integer.MIN_VALUE) {
            return null;
        }
        long now = System.currentTimeMillis();
        Key key = new Key(world, x, y, z);
        Kept kept = KEPT.get(key);
        if (kept != null && now - kept.at() <= KEEP_MS) {
            return kept.tree();
        }
        if (KEPT.size() > 512) {
            KEPT.entrySet().removeIf(e -> now - e.getValue().at() > KEEP_MS);
        }
        Kinds reader = kinds;
        Object kind = isLog(originIndex) ? reader.kindOf(originIndex) : null;
        if (kind == null) {
            return null;
        }
        SectionBlockCursor cursor = SectionBlockCursor.of(world);
        Map<Integer, Object> seen = new HashMap<>();
        IntFunction<Object> kindAt = index -> seen.computeIfAbsent(index,
                i -> isLog(i) ? Objects.requireNonNullElse(reader.kindOf(i), NONE) : NONE);
        Tree tree = walk(x, y, z, kind, (cx, cy, cz) -> kind.equals(kindAt.apply(cursor.blockId(cx, cy, cz))));
        KEPT.put(key, new Kept(tree, now));
        return tree;
    }

    /** The tree from the first block at the cell over a cell test, the first block counted. Pure over the test. */
    @Nonnull
    static Tree walk(int x, int y, int z, @Nonnull Object kind, @Nonnull ShapeWalks.Cells sameTree) {
        List<int[]> logs = new ArrayList<>();
        logs.add(new int[] {x, y, z});
        logs.addAll(ShapeWalks.connected(x, y, z, MAX_LOGS - 1, sameTree));
        int lowest = y;
        for (int[] log : logs) {
            lowest = Math.min(lowest, log[1]);
        }
        return new Tree(List.copyOf(logs), y - lowest);
    }

    /** Forget every kept read (a test, or a block family fold). */
    public static void forget() {
        KEPT.clear();
    }

    private static final Object NONE = new Object();

    private static boolean isLog(int blockIndex) {
        BlockType type = BlockType.getAssetMap().getAsset(blockIndex);
        String id = type == null ? null : type.getId();
        return id != null && BlockFamilyConfig.getInstance().familiesOf(id).contains(LOG_KEY);
    }

    private static final String LOG_KEY = GatherSpeedSystem.LOG_FAMILY.toLowerCase(Locale.ROOT);

    @Nullable
    private static Object sameBlock(int blockIndex) {
        return blockIndex;
    }
}
