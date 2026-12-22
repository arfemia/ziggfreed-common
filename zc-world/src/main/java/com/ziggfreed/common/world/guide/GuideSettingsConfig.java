package com.ziggfreed.common.world.guide;

import java.nio.file.Path;

import javax.annotation.Nonnull;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The {@code defaults < pack < owner} fold of {@link GuideSettingsAsset}, keyed by record id. The library ships
 * {@code Default.json} in its own jar's asset pack, so it rides the pack layer; the owner layer, from
 * {@code mods/ziggfreedcommon/}{@value #OWNER_FILE}, wins over both, and the Ground Guides screen on {@code /zigadmin}
 * writes it ({@link #BINDING}). A server with no record at all reads every default ({@link #settings}).
 */
@Internal
public final class GuideSettingsConfig extends AbstractKeyedAssetConfig<GuideSettingsAsset> {

    /** The owner file over the settings. */
    public static final String OWNER_FILE = "guide-settings.json";

    /** The file's id as an owner form names it: its path under {@code mods/}. */
    public static final String BINDING = "ziggfreedcommon/" + OWNER_FILE;

    private static final GuideSettingsConfig INSTANCE = new GuideSettingsConfig();

    /** What a server with no record reads: every leaf unauthored. */
    private static final GuideSettingsAsset DEFAULTS = new GuideSettingsAsset();

    @Nonnull
    private static volatile Path directory = OwnerFiles.DIRECTORY;

    private GuideSettingsConfig() {
    }

    @Nonnull
    public static GuideSettingsConfig getInstance() {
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
        OwnerLayerReader.apply("guidesettings", file(), GuideSettingsAsset.class, GuideSettingsAsset.CODEC, INSTANCE,
                "ground guide settings");
    }

    /** The folded record every guide and cache reads, or the defaults when no layer authored one. */
    @Nonnull
    public GuideSettingsAsset settings() {
        return resolveOrDefault(GuideSettingsAsset.SHARED_ID, DEFAULTS);
    }
}
