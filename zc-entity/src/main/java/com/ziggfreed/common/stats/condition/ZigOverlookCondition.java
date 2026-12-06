package com.ziggfreed.common.stats.condition;

import java.time.Instant;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.heightmap.HeightmapColumn;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;

/**
 * An entity condition: does the entity stand high above the ground around it, on a lookout (a tower's top, a cliff's
 * edge, a tall tree)? Holds while at least half of the eight columns {@code Reach} blocks around it top out (their
 * highest block, off each chunk's own heightmap) at least {@code Drop} blocks below its feet. {@link ZigHeightCondition}
 * reads the world's height instead, which says nothing of the ground nearby. A column in a chunk that is not loaded
 * does not count toward the half. Registered into the engine's entity condition map as {@value #TYPE_NAME} (R700).
 *
 * <pre>{@code
 * { "Id": "ZigOverlook", "Drop": 10 }              // ten blocks above the ground around
 * { "Id": "ZigOverlook", "Drop": 6, "Reach": 3 }   // a lower perch, read closer in
 * }</pre>
 */
public final class ZigOverlookCondition extends Condition {

    /** The authored {@code "Id"} name. */
    public static final String TYPE_NAME = "ZigOverlook";

    /** The drop, in blocks, when unauthored. */
    static final double DEFAULT_DROP = 10.0;

    /** How far out the ring of columns is read, in blocks, when unauthored. */
    static final double DEFAULT_REACH = 4.0;

    /** The farthest out the ring is read, whatever {@code Reach} says. */
    static final double REACH_CAP = 16.0;

    /** The eight directions the ring reads, as unit steps {x, z}. */
    private static final double[][] RING = {
            {1, 0}, {-1, 0}, {0, 1}, {0, -1},
            {0.7071, 0.7071}, {0.7071, -0.7071}, {-0.7071, 0.7071}, {-0.7071, -0.7071}};

    @Nullable
    private Double drop;
    @Nullable
    private Double reach;

    private static final class Holder {
        static final BuilderCodec<ZigOverlookCondition> CODEC = BuilderCodec.builder(
                        ZigOverlookCondition.class, ZigOverlookCondition::new, Condition.BASE_CODEC)
                .documentation("Holds while the entity stands high above the ground around it: at least half of "
                        + "the columns around it top out Drop blocks or more below its feet.")
                .append(new KeyedCodec<>("Drop", Codec.DOUBLE, false), (c, v) -> c.drop = v, c -> c.drop)
                .metadata(EditorSchema.defaultValue(DEFAULT_DROP))
                .documentation("How far below the feet, in blocks, the ground around must lie. 10 when unauthored.")
                .add()
                .append(new KeyedCodec<>("Reach", Codec.DOUBLE, false), (c, v) -> c.reach = v, c -> c.reach)
                .metadata(EditorSchema.defaultValue(DEFAULT_REACH))
                .documentation("How far from the entity, in blocks, the ring of columns is read, never past 16. 4 "
                        + "when unauthored.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigOverlookCondition> codec() {
        return Holder.CODEC;
    }

    /** The drop in blocks, 0 or more. */
    double drop() {
        return drop == null || !Double.isFinite(drop) ? DEFAULT_DROP : Math.max(0.0, drop);
    }

    /** The ring's reach in blocks, held to [1, {@value #REACH_CAP}]. */
    double reach() {
        return reach == null || !Double.isFinite(reach) ? DEFAULT_REACH : Math.max(1.0, Math.min(REACH_CAP, reach));
    }

    /**
     * Do enough of {@code tops} (each column's highest block, {@link HeightmapColumn#NO_HEIGHT} for an empty column,
     * {@code null} for one not loaded) lie {@code drop} or more below feet at {@code feetY}: at least half of the
     * columns read? Pure.
     */
    static boolean overlooks(@Nonnull Integer[] tops, double feetY, double drop) {
        int below = 0;
        for (Integer top : tops) {
            if (top != null && (top == HeightmapColumn.NO_HEIGHT || top + 1 <= Math.floor(feetY) - drop)) {
                below++;
            }
        }
        return below * 2 >= tops.length;
    }

    @Override
    public boolean eval0(@Nonnull ComponentAccessor<EntityStore> componentAccessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        try {
            Vector3d at = Nearby.positionOf(componentAccessor, ref);
            if (at == null) {
                return false;
            }
            World world = componentAccessor.getExternalData().getWorld();
            ChunkStore chunks = world.getChunkStore();
            double out = reach();
            Integer[] tops = new Integer[RING.length];
            for (int i = 0; i < RING.length; i++) {
                int x = (int) Math.floor(at.x + RING[i][0] * out);
                int z = (int) Math.floor(at.z + RING[i][1] * out);
                Ref<ChunkStore> chunk = chunks.getChunkReference(ChunkUtil.indexChunkFromBlock(x, z));
                if (chunk == null || !chunk.isValid()) {
                    continue;
                }
                HeightmapColumn column = chunks.getStore().getComponent(chunk, HeightmapColumn.getComponentType());
                tops[i] = column == null ? null : column.getHeight(x, z);
            }
            return overlooks(tops, at.y, drop());
        } catch (Throwable t) {
            return false;
        }
    }
}
