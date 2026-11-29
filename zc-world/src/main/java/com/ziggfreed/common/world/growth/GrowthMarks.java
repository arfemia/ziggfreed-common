package com.ziggfreed.common.world.growth;

import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.ComponentRegistryProxy;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.ChunkSections;
import com.ziggfreed.common.world.record.BlockRecordSection;

/**
 * The growth pieces' per-block record ({@link GrowthMark}) on each chunk section, through zc-world's
 * {@link BlockRecordSection}. World thread only, like every chunk-store read; an unloaded section reads as nothing
 * recorded and takes no write.
 */
public final class GrowthMarks {

    /** The component's registry id; also its key in a saved chunk. */
    public static final String REGISTRY_ID = "ZigGrowthMarks";

    @Nullable
    private static volatile BlockRecordSection.Handle<GrowthMark> handle;

    private GrowthMarks() {
    }

    /** Register the record component. Once, at setup, before any world loads. */
    public static void register(@Nonnull ComponentRegistryProxy<ChunkStore> registry) {
        handle = BlockRecordSection.register(registry, REGISTRY_ID, GrowthMark.CODEC);
    }

    /** Read the record at the cell through {@code read}, or answer {@code fallback} when there is none. */
    @Nullable
    static <R> R read(@Nonnull ComponentAccessor<ChunkStore> chunks, @Nonnull Ref<ChunkStore> section, int x, int y,
            int z, @Nonnull Function<GrowthMark, R> read, @Nullable R fallback) {
        BlockRecordSection.Handle<GrowthMark> h = handle;
        if (h == null || !h.isRegistered()) {
            return fallback;
        }
        try {
            GrowthMark mark = h.get(chunks, section, x, y, z);
            return mark == null ? fallback : read.apply(mark);
        } catch (Throwable t) {
            return fallback;
        }
    }

    /** {@link #read} for a world and a world cell. */
    @Nullable
    static <R> R read(@Nullable World world, int x, int y, int z, @Nonnull Function<GrowthMark, R> read,
            @Nullable R fallback) {
        if (world == null) {
            return fallback;
        }
        try {
            ChunkStore chunks = world.getChunkStore();
            Ref<ChunkStore> section = ChunkSections.at(chunks, x, y, z);
            return section == null ? fallback : read(chunks.getStore(), section, x, y, z, read, fallback);
        } catch (Throwable t) {
            return fallback;
        }
    }

    /**
     * Change the record at the cell through {@code change} (minting it when absent), dropping it when nothing is left
     * in it, and flag the section for saving. False when the section is not loaded or the record cannot be written.
     */
    static boolean write(@Nonnull ComponentAccessor<ChunkStore> chunks, @Nonnull Ref<ChunkStore> section, int x, int y,
            int z, @Nonnull Consumer<GrowthMark> change) {
        BlockRecordSection.Handle<GrowthMark> h = handle;
        if (h == null || !h.isRegistered()) {
            return false;
        }
        try {
            GrowthMark mark = h.ensureAndGet(chunks, section, x, y, z);
            if (mark == null) {
                return false;
            }
            change.accept(mark);
            if (mark.isEmpty()) {
                h.remove(chunks, section, x, y, z);
            } else {
                h.markDirty(chunks, section);
            }
            return true;
        } catch (Throwable t) {
            SafeLog.fine("[growth] a growth mark at (" + x + ", " + y + ", " + z + ") could not be written: "
                    + t.getMessage());
            return false;
        }
    }

    /** {@link #write} for a world and a world cell. */
    static boolean write(@Nullable World world, int x, int y, int z, @Nonnull Consumer<GrowthMark> change) {
        if (world == null) {
            return false;
        }
        try {
            ChunkStore chunks = world.getChunkStore();
            Ref<ChunkStore> section = ChunkSections.at(chunks, x, y, z);
            return section != null && write(chunks.getStore(), section, x, y, z, change);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Whether the cell carries any record (a read that mints nothing). */
    static boolean has(@Nullable World world, int x, int y, int z) {
        return Boolean.TRUE.equals(read(world, x, y, z, mark -> Boolean.TRUE, Boolean.FALSE));
    }

    /** The uuid a record's string names, or null for none or a malformed one. */
    @Nullable
    static UUID uuid(@Nullable String written) {
        if (written == null || written.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(written.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
