package com.ziggfreed.common.loot.stamp;

import java.nio.file.Path;

import javax.annotation.Nonnull;

import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The server owner's last word on the roll pools (the stat rolls a stamp draws from), at
 * {@code mods/ziggfreedcommon/roll-pools.json}: a bare map from a pool's id to the leaves that pool should read
 * differently, decoded against the packs' own answer through the pool's own codec.
 *
 * <p>{@code Entries} replaces whole, so an entry that writes it carries every row: the Roll Pool Entries owner screen
 * writes the whole list back with only the changed entry different (zc-core's rows kind, {@code OwnerRows}). Read from
 * the store's own load event.
 */
@Internal
public final class RollPoolOwnerLayers {

    /** The owner file over the pools. */
    public static final String FILE = "roll-pools.json";

    /** The file's id among the owner files an in-game editor may write ({@code OwnerFileBindings}). */
    public static final String BINDING = "ziggfreedcommon/" + FILE;

    private static final String LOG_TAG = "stamp";

    @Nonnull
    private static volatile Path directory = OwnerFiles.DIRECTORY;

    private RollPoolOwnerLayers() {
    }

    /** Point the owner file at a different directory (a test, or a consumer with its own data dir). */
    public static void setDirectory(@Nonnull Path dir) {
        directory = dir;
    }

    /** The owner file being read. */
    @Nonnull
    public static Path file() {
        return directory.resolve(FILE);
    }

    /** (Re)read {@code roll-pools.json} into the pool fold's owner layer. */
    public static void reload() {
        OwnerLayerReader.apply(LOG_TAG, file(), RollPoolAsset.class, RollPoolAsset.CODEC,
                RollPoolConfig.getInstance(), "roll pool");
    }
}
