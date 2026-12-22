package com.ziggfreed.common.world.growth;

import java.nio.file.Path;

import javax.annotation.Nonnull;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The {@code defaults < pack < owner} fold of {@link RegrowthAsset}, keyed by rule id. The owner layer, from
 * {@code mods/ziggfreedcommon/}{@value #OWNER_FILE}, wins over the packs, and the Regrowth screen on {@code /zigadmin}
 * writes it ({@link #BINDING}). A top-level {@code Requires} naming a missing mod keeps a pack's rule out
 * ({@link #MOD_GATE_STORE}).
 */
@Internal
public final class RegrowthConfig extends AbstractKeyedAssetConfig<RegrowthAsset> {

    /** The owner file over the rules. */
    public static final String OWNER_FILE = "regrowth.json";

    /** The file's id as an owner form names it: its path under {@code mods/}. */
    public static final String BINDING = "ziggfreedcommon/" + OWNER_FILE;

    /** The store's name in the mod gate's drop lines. */
    public static final String MOD_GATE_STORE = "regrowth";

    private static final RegrowthConfig INSTANCE = new RegrowthConfig();

    @Nonnull
    private static volatile Path directory = OwnerFiles.DIRECTORY;

    private RegrowthConfig() {
    }

    @Nonnull
    public static RegrowthConfig getInstance() {
        return INSTANCE;
    }

    /** Point the owner file at another directory (a test, or a consumer with its own data dir). */
    public static void setDirectory(@Nonnull Path dir) {
        directory = dir;
    }

    /** The owner file, for the binding that writes it. */
    @Nonnull
    public static Path file() {
        return directory.resolve(OWNER_FILE);
    }

    /** (Re)read the owner file into the owner layer. From the store's own load event, after the packs. */
    public static void reloadOwner() {
        OwnerLayerReader.apply("regrowth", file(), RegrowthAsset.class, RegrowthAsset.CODEC, INSTANCE,
                "regrowth rules");
    }
}
