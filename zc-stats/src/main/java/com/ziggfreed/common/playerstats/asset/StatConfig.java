package com.ziggfreed.common.playerstats.asset;

import java.util.Map;

import javax.annotation.Nonnull;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.playerstats.StatIndex;
import com.ziggfreed.common.util.Internal;

/**
 * The runtime table of authored {@link StatAsset}s, folded {@code defaults < pack < owner} like every
 * other keyed type, with the {@link StatIndex} the counter and the board read rebuilt whole on every
 * load. The library's own stats ship as JSON in its jar and ride the pack layer, so a pack's same-id
 * file replaces one. A file's top-level {@code Requires} follows the mod gate ({@link #MOD_GATE_STORE}): one
 * gated on a mod this server lacks never reaches the table, and the rest of the block is asked of each player as
 * they count ({@link StatIndex#countsFor}). The store keeps no owner layer of its own: the owner file's top-level
 * entries belong to the stat board's periods.
 */
@Internal
public final class StatConfig extends AbstractKeyedAssetConfig<StatAsset> {

    /** The store's mod-gate label, which its drop lines carry. */
    public static final String MOD_GATE_STORE = "Stats";

    private static final StatConfig INSTANCE = new StatConfig();

    private volatile StatIndex index = StatIndex.EMPTY;

    @Nonnull
    public static StatConfig getInstance() {
        return INSTANCE;
    }

    private StatConfig() {
        super(MOD_GATE_STORE);
    }

    @Override
    public synchronized void mergePackLayer(@Nonnull Map<String, StatAsset> layer) {
        super.mergePackLayer(layer);
        index = StatIndex.of(all());
    }

    @Override
    public synchronized void mergeOwnerLayer(@Nonnull Map<String, StatAsset> layer) {
        super.mergeOwnerLayer(layer);
        index = StatIndex.of(all());
    }

    /** The stats in force right now, and their {@code From} entries filed by kind. */
    @Nonnull
    public StatIndex index() {
        return index;
    }
}
