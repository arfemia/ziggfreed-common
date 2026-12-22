package com.ziggfreed.common.objectives.held;

import java.nio.file.Path;
import java.util.Map;

import javax.annotation.Nonnull;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The {@code defaults < pack < owner} fold of every {@link HeldUnlockAsset} (looked up by id without regard to case).
 * The owner layer, from {@code mods/ziggfreedcommon/}{@value #OWNER_FILE}, wins over the packs, and the Held Unlocks
 * screen writes it ({@link #BINDING}). Every layer merge has each online player's held unlocks read again.
 *
 * <pre>{@code
 * // mods/ziggfreedcommon/held-unlocks.json
 * { "My_Fletching": { "Enabled": false } }
 * }</pre>
 */
@Internal
public final class HeldUnlockConfig extends AbstractKeyedAssetConfig<HeldUnlockAsset> {

    /** The store's mod-gate label, which its drop lines carry. */
    public static final String MOD_GATE_STORE = "HeldUnlocks";

    /** The owner file over the folded held unlocks. */
    public static final String OWNER_FILE = "held-unlocks.json";

    /** The Held Unlocks screen's binding id: the file's path under {@code mods/}, as its form names it. */
    public static final String BINDING = "ziggfreedcommon/" + OWNER_FILE;

    private static final HeldUnlockConfig INSTANCE = new HeldUnlockConfig();

    @Nonnull
    private static volatile Path directory = OwnerFiles.DIRECTORY;

    private HeldUnlockConfig() {
        super(MOD_GATE_STORE);
    }

    @Nonnull
    public static HeldUnlockConfig getInstance() {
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
        OwnerLayerReader.apply("held", file(), HeldUnlockAsset.class, HeldUnlockAsset.CODEC, INSTANCE,
                "held unlock", held -> GateSpec.missingMod(held.requires()));
    }

    @Override
    public synchronized void loadDefaults(@Nonnull Map<String, HeldUnlockAsset> jarDefaults) {
        super.loadDefaults(jarDefaults);
        HeldUnlocks.folded();
    }

    @Override
    public synchronized void mergePackLayer(@Nonnull Map<String, HeldUnlockAsset> layer) {
        super.mergePackLayer(layer);
        HeldUnlocks.folded();
    }

    @Override
    public synchronized void mergeOwnerLayer(@Nonnull Map<String, HeldUnlockAsset> layer) {
        super.mergeOwnerLayer(layer);
        HeldUnlocks.folded();
    }
}
