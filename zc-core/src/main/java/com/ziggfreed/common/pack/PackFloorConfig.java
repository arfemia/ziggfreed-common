package com.ziggfreed.common.pack;

import java.nio.file.Path;

import javax.annotation.Nonnull;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The {@code defaults < pack < owner} fold of every {@link PackFloorAsset}, keyed by id, and its owner file
 * {@code mods/ziggfreedcommon/pack-floors.json} (a map from a floor's id to the leaves it should read differently,
 * decoded against the packs' answer through the same codec; the owner menu's Pack Floors screen writes it).
 * {@code PackFloors} folds it once from the packs' own files as the server starts, before any pack loads, and the
 * store folds it again on its load event, so the screen shows what the files say now.
 */
@Internal
public final class PackFloorConfig extends AbstractKeyedAssetConfig<PackFloorAsset> {

    /** The owner file. */
    public static final String FILE = "pack-floors.json";

    /** The file's id as an owner form names it: its path under {@code mods/}. */
    public static final String BINDING = "ziggfreedcommon/" + FILE;

    private static final PackFloorConfig INSTANCE = new PackFloorConfig();

    @Nonnull
    private static volatile Path directory = OwnerFiles.DIRECTORY;

    private PackFloorConfig() {
    }

    @Nonnull
    public static PackFloorConfig getInstance() {
        return INSTANCE;
    }

    /** Point the owner file at another directory (a test, or a consumer with its own data dir). */
    public static void setDirectory(@Nonnull Path dir) {
        directory = dir;
    }

    /** Where the owner's file lives right now. */
    @Nonnull
    public static Path file() {
        return directory.resolve(FILE);
    }

    /** (Re)read {@code pack-floors.json} into the fold's owner layer. */
    public static void reloadOwnerLayer() {
        OwnerLayerReader.apply("packs", file(), PackFloorAsset.class, PackFloorAsset.CODEC, INSTANCE, "pack floor");
    }
}
