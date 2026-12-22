package com.ziggfreed.common.proc;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.util.Internal;

/**
 * The {@code defaults < pack < owner} fold of every {@link SenseAsset}. A sense carries no gate of its own: the proc or
 * held effect that runs it is gated, so the store follows no mod gate. {@link #live} is the one read the runtime makes.
 */
@Internal
public final class SenseConfig extends AbstractKeyedAssetConfig<SenseAsset> {

    private static final SenseConfig INSTANCE = new SenseConfig();

    private SenseConfig() {
        super();
    }

    @Nonnull
    public static SenseConfig getInstance() {
        return INSTANCE;
    }

    /** The sense {@code id} names, folded, when it is no skeleton and is switched on; else null. */
    @Nullable
    public SenseAsset live(@Nullable String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        SenseAsset sense = resolve(id.trim());
        return sense == null || sense.isAbstract() || !sense.isEnabled() ? null : sense;
    }
}
