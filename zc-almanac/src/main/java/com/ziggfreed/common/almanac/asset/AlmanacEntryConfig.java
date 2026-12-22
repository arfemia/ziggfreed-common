package com.ziggfreed.common.almanac.asset;

import java.util.Map;

import javax.annotation.Nonnull;

import com.ziggfreed.common.almanac.AlmanacIndex;
import com.ziggfreed.common.almanac.AlmanacStatLines;
import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.validation.Finding;

/**
 * Every Almanac page (a season's, or a standing one), folded {@code defaults < pack < owner} with ids lower-cased, a
 * file whose top-level {@code Requires} names a missing mod left out at the pack fold and an owner entry gated the same
 * way taking its id out ({@link #MOD_GATE_STORE}), and the stat index, rebuilt on every layer change and handed to the
 * player stat store that counts the lines ({@link AlmanacStatLines}), so a hot reload is in force on the next moment.
 * Each layer's pages say what is wrong with them as they arrive ({@link AlmanacEntryAsset#findings}), once per load,
 * in the log.
 */
@Internal
public final class AlmanacEntryConfig extends AbstractKeyedAssetConfig<AlmanacEntryAsset> {

    /** The store's mod-gate label, which its drop lines carry. */
    public static final String MOD_GATE_STORE = "Almanac";

    private static final AlmanacEntryConfig INSTANCE = new AlmanacEntryConfig();

    private volatile AlmanacIndex index = AlmanacIndex.EMPTY;

    private AlmanacEntryConfig() {
        super(MOD_GATE_STORE);
    }

    @Nonnull
    public static AlmanacEntryConfig getInstance() {
        return INSTANCE;
    }

    @Override
    public synchronized void mergePackLayer(@Nonnull Map<String, AlmanacEntryAsset> layer) {
        super.mergePackLayer(layer);
        index = AlmanacIndex.of(all());
        report(layer);
        AlmanacStatLines.publish(all(), index);
    }

    @Override
    public synchronized void mergeOwnerLayer(@Nonnull Map<String, AlmanacEntryAsset> layer) {
        super.mergeOwnerLayer(layer);
        index = AlmanacIndex.of(all());
        report(layer);
        AlmanacStatLines.publish(all(), index);
    }

    /** The stat lines in force right now, filed by kind, and the items the collections list. */
    @Nonnull
    public AlmanacIndex index() {
        return index;
    }

    private static void report(@Nonnull Map<String, AlmanacEntryAsset> layer) {
        for (AlmanacEntryAsset page : layer.values()) {
            if (page == null) {
                continue;
            }
            for (Finding finding : page.findings()) {
                SafeLog.warn("[almanac] season '" + finding.sourceId() + "': " + finding.message());
            }
        }
    }
}
