package com.ziggfreed.common.instance.hub;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.universe.world.worldgen.GeneratedChunk;
import com.hypixel.hytale.server.core.universe.world.worldgen.IWorldGen;
import com.hypixel.hytale.server.core.universe.world.worldgen.WorldGenTimingsCollector;
import com.hypixel.hytale.server.core.work.WorkItem;
import com.ziggfreed.common.instance.dungeon.gen.PrefabPaint;
import com.ziggfreed.common.instance.dungeon.layout.Box;

/**
 * One hub copy's world generator: vanilla's void in the copy's environment and tint (its template's
 * {@code Environment} and {@code Tint}, as vanilla's {@code Void} world reads them), with the hub's ground and its
 * surroundings written into every chunk they reach ({@link HubPlan#paint}), through the library's one generator route
 * ({@link PrefabPaint}), so no chunk is painted on a world thread. A chunk beyond them stays void. A clean chunk may
 * unload and generate again: the same plan paints it the same way every time.
 */
final class ZigHubWorldGen implements IWorldGen {

    private static final String LABEL = "[hub] a hub copy";

    private final ZigHubWorldGenProvider copy;
    private final int environmentId;
    private final int tint;
    private final Box reach;

    ZigHubWorldGen(@Nonnull ZigHubWorldGenProvider copy) {
        this.copy = copy;
        this.environmentId = copy.environmentId();
        this.tint = copy.tint();
        this.reach = copy.plan().reach();
    }

    @Nullable
    @Override
    public WorldGenTimingsCollector getTimings() {
        return null;
    }

    @Nonnull
    @Override
    // DEPRECATION-KEPT: IWorldGen declares this abstract, so every generator must implement it; no successor to implement instead
    public Transform[] getSpawnPoints(int seed) {
        return new Transform[]{new Transform(0.5, HubLots.FLOOR_Y + 1.0, 0.5)};
    }

    @Nonnull
    @Override
    public WorkItem<GeneratedChunk> generate(int seed, long index, int cx, int cz) {
        return PrefabPaint.generate(index, cx, cz, environmentId, tint, LABEL, this::paint);
    }

    /** The hub's ground and surroundings in the chunk starting at {@code (baseX, baseZ)}, when they reach that far. */
    private void paint(@Nonnull GeneratedChunk chunk, int baseX, int baseZ, boolean onCaller) {
        if (reach.max().x() < baseX || reach.min().x() >= baseX + ChunkUtil.SIZE
                || reach.max().z() < baseZ || reach.min().z() >= baseZ + ChunkUtil.SIZE) {
            return;
        }
        copy.plan().paint(chunk, baseX, baseZ, copy.pools());
    }
}
