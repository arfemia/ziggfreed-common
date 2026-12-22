package com.ziggfreed.common.world.pocket;

import java.nio.file.Path;
import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The {@code defaults < pack < owner} fold of {@link PocketAsset}, keyed by pocket id. The owner layer, from {@code
 * mods/ziggfreedcommon/}{@value #OWNER_FILE}, wins over the packs, and the Pockets screen on {@code /zigadmin} writes it
 * ({@link #BINDING}). A top-level {@code Requires} naming a missing mod keeps a pack's pocket out ({@link
 * #MOD_GATE_STORE}); a player's saved items under that id stay in their record, untouched, for when it is back.
 */
@Internal
public final class PocketConfig extends AbstractKeyedAssetConfig<PocketAsset> {

    /** The owner file over the pockets. */
    public static final String OWNER_FILE = "pockets.json";

    /** The file's id as an owner form names it: its path under {@code mods/}. */
    public static final String BINDING = "ziggfreedcommon/" + OWNER_FILE;

    /** The store's name in the mod gate's drop lines. */
    public static final String MOD_GATE_STORE = "Pockets";

    private static final PocketConfig INSTANCE = new PocketConfig();

    @Nonnull
    private static volatile Path directory = OwnerFiles.DIRECTORY;

    private PocketConfig() {
        super(MOD_GATE_STORE);
    }

    @Nonnull
    public static PocketConfig getInstance() {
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
        OwnerLayerReader.apply("pocket", file(), PocketAsset.class, PocketAsset.CODEC, INSTANCE, "pocket",
                p -> GateSpec.missingMod(p.requires()));
    }

    /** The pocket {@code id} names (any case), or null when none is loaded under it. */
    @Nullable
    public PocketAsset get(@Nullable String id) {
        return id == null || id.isBlank() ? null : resolve(id.trim().toLowerCase(Locale.ROOT));
    }
}
