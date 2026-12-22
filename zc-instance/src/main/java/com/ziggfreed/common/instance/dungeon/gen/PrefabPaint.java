package com.ziggfreed.common.instance.dungeon.gen;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.map.AssetMapWithIndexes;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.Color;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.environment.config.Environment;
import com.hypixel.hytale.server.core.asset.util.ColorParseUtil;
import com.hypixel.hytale.server.core.blocktype.component.BlockPhysics;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.worldgen.GeneratedBlockChunk;
import com.hypixel.hytale.server.core.universe.world.worldgen.GeneratedChunk;
import com.hypixel.hytale.server.core.universe.world.worldgen.GeneratedEntityChunk;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hypixel.hytale.server.core.work.WorkItem;
import com.ziggfreed.common.instance.dungeon.layout.Box;
import com.ziggfreed.common.instance.dungeon.layout.asset.PrefabPoolIndex;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * The library's one route for a world generator of its own: every chunk the engine asks for is a work item the engine
 * runs on its own work pool (Update 8), starts as vanilla's void (in the generator's environment and tint, as vanilla's
 * {@code Void} provider sets them), and comes
 * back through the engine's own chunk load once its pieces are written ({@link #paint}, vanilla's prefab write, the
 * way {@code ChunkGeneratorExecution.setBlock} writes one). The generated dungeon's {@code ZigDungeon} Type and the
 * hub's {@code ZigHub} Type both go through it, so a change in how the engine asks for a chunk (Update 8's cubic
 * generator) is made here once.
 */
@Internal
public final class PrefabPaint {

    /**
     * The lowest row a generated world holds: a world generator's chunk is the engine's legacy column (its section
     * array's first section starts here), whatever the world's own grid allows elsewhere since Update 8. The one
     * read of it for every generator, paste and wake in this module.
     */
    // DEPRECATION-KEPT: Update 8 deprecates the column band for everything but legacy storage and column generators; a GeneratedChunk is one (the engine's own users list names it), and nothing else names its floor
    public static final int FLOOR_Y = ChunkUtil.MIN_Y;

    /** What a generator writes into one chunk of the void, on one of the engine's work pool workers. */
    @FunctionalInterface
    public interface ChunkPaint {

        /**
         * Write into {@code chunk}, whose first block is {@code (baseX, baseZ)}. {@code onCaller} is true when this
         * runs on the asking thread (never since Update 8 runs every chunk on its pool). Nothing here may touch a
         * store or a world.
         */
        void paint(@Nonnull GeneratedChunk chunk, int baseX, int baseZ, boolean onCaller);
    }

    private PrefabPaint() {
    }

    /**
     * The chunk at {@code (cx, cz)}: void in {@code environmentId} and {@code tint} ({@link #empty}), then whatever
     * {@code paint} writes, as the engine's own work item (Update 8: the engine submits it to its work pool and runs it
     * on a pool worker, never the asking thread, so the paint runs right there and needs no hop of its own). A paint
     * that throws is warned about as {@code label} plus the chunk ({@code "[dungeon] a generated dungeon copy"}), and
     * the chunk comes back empty, so a world never waits on it.
     */
    @Nonnull
    public static WorkItem<GeneratedChunk> generate(long index, int cx, int cz, int environmentId, int tint,
            @Nonnull String label, @Nonnull ChunkPaint paint) {
        return new WorkItem<>() {
            @Override
            protected GeneratedChunk run() {
                try {
                    GeneratedChunk chunk = empty(index, cx, cz, environmentId, tint);
                    paint.paint(chunk, cx << ChunkUtil.BITS, cz << ChunkUtil.BITS, false);
                    return chunk;
                } catch (Throwable t) {
                    SafeLog.warn(label + " could not paint the chunk " + cx + " " + cz, t);
                    return empty(index, cx, cz, environmentId, tint);
                }
            }
        };
    }

    /** Paint every piece of {@code job} that reaches into the chunk starting at {@code (baseX, baseZ)}. */
    public static void paint(@Nonnull GeneratedChunk chunk, int baseX, int baseZ, @Nonnull PaintJob job,
            @Nonnull PrefabPoolIndex pools) {
        RoomPainter.paint(chunk, baseX, baseZ, job, pools);
    }

    /**
     * Lay {@code blockId} in every cell of {@code box} that lies in the chunk starting at {@code (baseX, baseZ)}, over
     * whatever stands there, its support set the way a painted block's is: a floor under a hub's lots.
     */
    public static void fillBox(@Nonnull GeneratedChunk chunk, int baseX, int baseZ, @Nonnull Box box, int blockId) {
        int minX = Math.max(box.min().x(), baseX);
        int maxX = Math.min(box.max().x(), baseX + ChunkUtil.SIZE - 1);
        int minZ = Math.max(box.min().z(), baseZ);
        int maxZ = Math.min(box.max().z(), baseZ + ChunkUtil.SIZE - 1);
        Holder<ChunkStore>[] sections = chunk.getSections();
        int minY = Math.max(box.min().y(), FLOOR_Y);
        int maxY = Math.min(box.max().y(), sections.length * ChunkUtil.SIZE - 1);
        if (minX > maxX || minZ > maxZ || minY > maxY) {
            return;
        }
        GeneratedBlockChunk blocks = chunk.getBlockChunk();
        BlockType type = BlockType.getAssetMap().getAsset(blockId);
        boolean supported = type != null && type.hasSupport();
        for (int y = minY; y <= maxY; y++) {
            Holder<ChunkStore> section = sections[ChunkUtil.indexSection(y)];
            for (int z = minZ; z <= maxZ; z++) {
                for (int x = minX; x <= maxX; x++) {
                    int lx = x - baseX;
                    int lz = z - baseZ;
                    blocks.setBlock(lx, y, lz, blockId, RotationTuple.NONE_INDEX, FillerBlockUtil.NO_FILLER);
                    if (supported) {
                        BlockPhysics.reset(section, lx, y, lz);
                    } else {
                        BlockPhysics.clear(section, lx, y, lz);
                    }
                }
            }
        }
    }

    /** The {@code Default} environment's id, or 0 when it is not loaded. */
    public static int defaultEnvironment() {
        return Math.max(environment("Default"), 0);
    }

    /**
     * The id of the environment {@code key} names, as vanilla's {@code Void} provider reads its {@code Environment}, or
     * -1 when no loaded pack ships one by that name.
     */
    public static int environment(@Nonnull String key) {
        int id = Environment.getAssetMap().getIndex(key);
        return id == AssetMapWithIndexes.NOT_FOUND ? -1 : id;
    }

    /** {@code color} as the packed tint a chunk column holds, or 0 (untinted) for none, as vanilla's void reads it. */
    public static int tint(@Nullable Color color) {
        return color == null ? 0 : ColorParseUtil.colorToARGBInt(color);
    }

    /**
     * An empty chunk in {@code environmentId} with every column tinted {@code tint} (0 for none), as vanilla's void
     * generator makes one.
     */
    @Nonnull
    public static GeneratedChunk empty(long index, int cx, int cz, int environmentId, int tint) {
        GeneratedBlockChunk blocks = new GeneratedBlockChunk(index, cx, cz);
        for (int x = 0; x < ChunkUtil.SIZE; x++) {
            for (int z = 0; z < ChunkUtil.SIZE; z++) {
                if (environmentId != 0) {
                    blocks.setEnvironmentColumn(x, z, environmentId);
                }
                blocks.setTint(x, z, tint);
            }
        }
        Holder<ChunkStore>[] sections = GeneratedChunk.makeSections();
        return new GeneratedChunk(blocks, new GeneratedEntityChunk(), sections);
    }
}
