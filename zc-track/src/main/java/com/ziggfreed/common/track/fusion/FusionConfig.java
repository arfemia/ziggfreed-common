package com.ziggfreed.common.track.fusion;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.progress.gate.GateEpochs;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The {@code defaults < pack < owner} fold of every {@link FusionAsset}, and its owner file
 * {@code mods/ziggfreedcommon/fusions.json}: an id to the leaves that fusion should read differently, decoded against
 * the packs' own answer through the same codec, so an owner switches one off or retimes it leaf by leaf.
 *
 * <pre>{@code
 * { "Your_Fusion": { "Enabled": false } }
 * }</pre>
 *
 * <p>Read from the store's own load event, after the packs have landed; every merge moves the server's gate epoch, since
 * a fused ability's use reads it. An owner form edits the file through its keyed binding ({@link #BINDING}).
 */
public final class FusionConfig extends AbstractKeyedAssetConfig<FusionAsset> {

    /** The owner file. */
    public static final String FILE = "fusions.json";

    /** The owner file's id as an owner form names it: its path under {@code mods/}. */
    public static final String BINDING = "ziggfreedcommon/" + FILE;

    private static final String LOG_TAG = "track";

    private static final FusionConfig INSTANCE = new FusionConfig();

    @Nonnull
    private static volatile Path directory = OwnerFiles.DIRECTORY;

    private FusionConfig() {
    }

    @Nonnull
    public static FusionConfig getInstance() {
        return INSTANCE;
    }

    /** Point the owner file at another directory (a test, or a consumer with its own data dir). */
    public static void setDirectory(@Nonnull Path dir) {
        directory = dir;
    }

    /** The owner file ({@value #FILE}). */
    @Nonnull
    public static Path file() {
        return directory.resolve(FILE);
    }

    /** (Re)read {@value #FILE} into the owner layer. */
    public static void reloadOwnerLayer() {
        OwnerLayerReader.apply(LOG_TAG, file(), FusionAsset.class, FusionAsset.CODEC, INSTANCE, "fusion");
    }

    @Override
    public synchronized void mergePackLayer(@Nonnull Map<String, FusionAsset> layer) {
        super.mergePackLayer(layer);
        GateEpochs.bumpServer();
    }

    @Override
    public synchronized void mergeOwnerLayer(@Nonnull Map<String, FusionAsset> layer) {
        super.mergeOwnerLayer(layer);
        GateEpochs.bumpServer();
    }

    /** The switched-on fusion {@code id} names (any case) that names a pair, or null. */
    @Nullable
    public FusionAsset live(@Nullable String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        FusionAsset fusion = resolve(id.trim());
        return fusion == null || !fusion.isEnabled() || !fusion.hasPair() ? null : fusion;
    }

    /** Every switched-on fusion that names a pair, by Order then id. */
    @Nonnull
    public List<FusionAsset> liveFusions() {
        List<FusionAsset> out = new ArrayList<>();
        for (FusionAsset fusion : all().values()) {
            if (fusion != null && fusion.isEnabled() && fusion.hasPair()) {
                out.add(fusion);
            }
        }
        out.sort(Comparator.comparingInt(FusionAsset::order).thenComparing(FusionAsset::getId,
                String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(out);
    }

    /**
     * The switched-on fusion naming {@code first} then {@code second} (lower case), the first by Order then id when two
     * do; null when none does. The order counts: the pair the other way round is another fusion.
     */
    @Nullable
    public FusionAsset forPair(@Nonnull String first, @Nonnull String second) {
        for (FusionAsset fusion : liveFusions()) {
            if (first.equals(fusion.first()) && second.equals(fusion.second())) {
                return fusion;
            }
        }
        return null;
    }
}
