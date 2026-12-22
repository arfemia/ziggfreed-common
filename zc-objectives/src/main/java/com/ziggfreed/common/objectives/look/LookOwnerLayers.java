package com.ziggfreed.common.objectives.look;

import java.nio.file.Path;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonObject;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The SERVER OWNER's last word on looks, at {@code mods/ziggfreedcommon/looks.json}: the {@value #AUTO_WEAR_KEY} switch,
 * plus a map from a look id to the leaves it should read differently, decoded against the packs' own answer through the
 * same codec, like every owner file this library reads.
 *
 * <pre>{@code
 * { "$AutoWear": true,
 *   "Example_Glow": { "Enabled": false, "Order": 15 } }
 * }</pre>
 *
 * <p>{@value #AUTO_WEAR_KEY} (on unless written false) says whether a look a player gets is worn at once while they wear
 * none. A missing file, a file that is not JSON, a switch that is not true or false, and a file from a newer schema all
 * leave it on. It is the file's one reserved setting, the one {@code $} key the Looks screen writes ({@link #binding}).
 * Read from the store's own load event and after every save on that screen; the switch is then a volatile read.
 */
@Internal
public final class LookOwnerLayers {

    /** Where a server owner's files live. */
    public static final Path DEFAULT_DIRECTORY = OwnerFiles.DIRECTORY;

    /** The owner file over the looks. */
    public static final String FILE = "looks.json";

    /** The owner form's handle on the file ({@code File} in {@code OwnerForms/Looks.json}). */
    public static final String BINDING = "ziggfreedcommon/" + FILE;

    /** The file-level switch for a new look being worn at once. */
    public static final String AUTO_WEAR_KEY = "$AutoWear";

    private static final String LOG_TAG = "look";

    @Nonnull
    private static volatile Path directory = DEFAULT_DIRECTORY;

    private static volatile boolean autoWear = true;

    private LookOwnerLayers() {
    }

    /** Point the owner file at another directory (a test, or a consumer with its own data dir). */
    public static void setDirectory(@Nonnull Path dir) {
        directory = dir;
    }

    /** Where the owner file is read from. */
    @Nonnull
    public static Path directory() {
        return directory;
    }

    /** Whether a new look is worn at once for a player wearing none ({@value #AUTO_WEAR_KEY}); on by default. */
    public static boolean autoWear() {
        return autoWear;
    }

    /** (Re)read {@code looks.json}: the switch, then the fold's owner layer. */
    public static void reload() {
        Path file = directory.resolve(FILE);
        applySwitch(OwnerLayerReader.readObject(LOG_TAG, file), file);
        OwnerLayerReader.apply(LOG_TAG, file, LookAsset.class, LookAsset.CODEC, LookConfig.getInstance(), "look",
                l -> GateSpec.missingMod(l.requires()));
    }

    /** Take {@value #AUTO_WEAR_KEY} from {@code root} (the file as read, or null for none): on unless it says false. */
    static void applySwitch(@Nullable JsonObject root, @Nonnull Path file) {
        autoWear = OwnerFiles.flag(root, AUTO_WEAR_KEY, file, LOG_TAG,
                "must be true or false, so a new look is still worn at once", null);
    }

    /**
     * The Looks screen's handle on {@code looks.json}: each look's leaves through the store's own entry writer, the
     * Default under the owner's word the packs' answer, and {@value #AUTO_WEAR_KEY} the one reserved setting, its Default
     * on.
     */
    @Nonnull
    public static OwnerFileBinding binding() {
        OwnerFileBinding.Below looks = OwnerFileBinding.belowFrom(LookConfig.getInstance(), LookAsset.CODEC);
        return OwnerFileBinding.builder(BINDING, () -> directory.resolve(FILE))
                .reserved(AUTO_WEAR_KEY)
                .below((entry, path) -> entry != null ? looks.read(entry, path) : switchDefault(path))
                .entries(OwnerFileBinding.entriesOf(LookConfig.getInstance(), LookAsset.CODEC))
                .reload(LookOwnerLayers::reload)
                .build();
    }

    /** The reserved switch's value unwritten (on), or null for any other file-level path. */
    @Nullable
    static Boolean switchDefault(@Nonnull String path) {
        return AUTO_WEAR_KEY.equals(path) ? Boolean.TRUE : null;
    }
}
