package com.ziggfreed.common.track.pick;

import java.nio.file.Path;

import javax.annotation.Nonnull;

import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The server owner's word on picks and their options, at {@code mods/ziggfreedcommon/track-picks.json} and
 * {@code mods/ziggfreedcommon/track-pick-options.json}: each a map from an id to the leaves that file should read
 * differently, decoded against the packs' own answer through the same codec.
 *
 * <pre>{@code
 * track-picks.json:        { "Your_Swords_Lines":                             // keep a choice two levels apart
 *                                { "Groups": [ { "From": 2, "Every": 2, "Options": [ "Your_Edge", "Your_Keen" ] } ] },
 *                            "Your_Trainer_Whirlwind":                        // or take a trainer's pick at home
 *                                { "Where": { "Placements": [] } } }
 * track-pick-options.json: { "Your_Edge": { "Enabled": false } }              // or keep an option out of every offer
 * }</pre>
 *
 * <p>Read from each store's own load event, after the packs have landed. A pick entry follows the mod gate as a pick
 * file does: one gated on a missing mod, or retuning a pick the gate kept out, is dropped.
 */
@Internal
public final class TrackPickOwnerLayers {

    /** Where a server owner's files live. */
    public static final Path DEFAULT_DIRECTORY = OwnerFiles.DIRECTORY;

    /** The owner file for picks. */
    public static final String FILE = "track-picks.json";

    /**
     * The picks' owner file's id as an owner form names it (zc-core's {@code OwnerFileBindings}): its path under
     * {@code mods/}. A pick's price reads at {@code Cost.Price.Currencies.<currency id without underscores>} and
     * {@code Cost.Price.ItemList} (zc-commerce's {@code CostLifts}).
     */
    public static final String BINDING = "ziggfreedcommon/" + FILE;

    /** The owner file for options. */
    public static final String OPTIONS_FILE = "track-pick-options.json";

    private static final String LOG_TAG = "track";

    @Nonnull
    private static volatile Path directory = DEFAULT_DIRECTORY;

    private TrackPickOwnerLayers() {
    }

    /** Point the owner files at another directory (a test, or a consumer with its own data dir). */
    public static void setDirectory(@Nonnull Path dir) {
        directory = dir;
    }

    /**
     * The owner file over the picks ({@value #FILE}), for a consumer's owner form binding over it (its entries through
     * the pick store) or a page that writes it, then {@link #reload}s.
     */
    @Nonnull
    public static Path file() {
        return directory.resolve(FILE);
    }

    /**
     * (Re)read {@code track-picks.json} into the picks' owner layer. The generated picks are written again first
     * ({@link TrackPickConfig#refoldOverOwnerBases}), so an entry on a Base (a skeleton such as a price tier) reaches
     * every pick a generator writes under it, and an entry on a generated pick reads over what that wrote.
     */
    public static void reload() {
        TrackPickConfig.getInstance().refoldOverOwnerBases();
        OwnerLayerReader.apply(LOG_TAG, file(), TrackPickAsset.class, TrackPickAsset.CODEC,
                TrackPickConfig.getInstance(), "track pick", p -> GateSpec.missingMod(p.requires()));
    }

    /** (Re)read {@code track-pick-options.json} into the options' owner layer. */
    public static void reloadOptions() {
        OwnerLayerReader.apply(LOG_TAG, directory.resolve(OPTIONS_FILE), PickOptionAsset.class,
                PickOptionAsset.CODEC, PickOptionConfig.getInstance(), "track pick option");
    }
}
