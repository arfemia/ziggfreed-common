package com.ziggfreed.common.objectives.duel;

import java.nio.file.Path;

import javax.annotation.Nonnull;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The {@code defaults < pack < owner} fold of every {@link DuelAsset} (looked up by id without regard to case). The
 * owner layer, from {@code mods/ziggfreedcommon/}{@value #OWNER_FILE}, wins over the packs, and the Duels screen
 * writes it ({@link #BINDING}).
 *
 * <pre>{@code
 * // mods/ziggfreedcommon/duels.json
 * { "My_Fist_Duel": { "Seconds": 120 } }
 * }</pre>
 */
@Internal
public final class DuelConfig extends AbstractKeyedAssetConfig<DuelAsset> {

    /** The store's mod-gate label, which its drop lines carry. */
    public static final String MOD_GATE_STORE = "Duels";

    /** The owner file over the folded duels. */
    public static final String OWNER_FILE = "duels.json";

    /** The Duels screen's binding id: the file's path under {@code mods/}, as its form names it. */
    public static final String BINDING = "ziggfreedcommon/" + OWNER_FILE;

    private static final DuelConfig INSTANCE = new DuelConfig();

    @Nonnull
    private static volatile Path directory = OwnerFiles.DIRECTORY;

    private DuelConfig() {
        super(MOD_GATE_STORE);
    }

    @Nonnull
    public static DuelConfig getInstance() {
        return INSTANCE;
    }

    /** Point the owner file at a different directory (a test, or a consumer with its own data dir). */
    public static void setDirectory(@Nonnull Path dir) {
        directory = dir;
    }

    /** The owner file, where it is read from now. */
    @Nonnull
    public static Path file() {
        return directory.resolve(OWNER_FILE);
    }

    /** (Re)read the owner file into the owner layer. From the store's own load event, after the packs. */
    public static void reloadOwner() {
        OwnerLayerReader.apply("duel", file(), DuelAsset.class, DuelAsset.CODEC, INSTANCE, "duel",
                duel -> GateSpec.missingMod(duel.requires()));
    }
}
