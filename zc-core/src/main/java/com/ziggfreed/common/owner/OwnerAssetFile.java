package com.ziggfreed.common.owner;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.JsonAsset;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.OwnerLayerReader;

/**
 * One id-keyed owner file of a mod, beside its other owner files ({@code mods/YourMod/widgets.json}): a map from an id
 * to the leaves that id should read differently, each decoded leaf by leaf against the pack's own asset through the
 * asset's own codec ({@link OwnerLayerReader}), so a file holding only what it changes keeps the rest:
 *
 * <pre>{@code
 * { "Big_Widget": { "Limits": { "Max": 4 } } }
 * }</pre>
 *
 * <p>The one definition of where such a file lives ({@link Folder}), how an owner form's binding writes it
 * ({@link #binding}, with the form paths a form reads in place of a leaf it cannot address, {@link OwnerLift}), how it
 * is read back ({@link #reload}, over the packs' layer after {@link #mergePackLayer}) and which spelling of an id an
 * entry keeps ({@link #spelling}); what each kind rebuilds from the folded assets is its caller's {@code refold}, run
 * after every read. The file is read when the packs' assets land (the kind's load event: at start and on every asset
 * reload) and again after an owner form saves it.
 *
 * @param <A> the asset kind the file's entries are
 */
public final class OwnerAssetFile<A extends JsonAsset<String>> {

    /**
     * Where one mod keeps its id-keyed owner files, and how a form names them: the folder's own name under {@code mods/}
     * (the prefix of every binding id, {@code YourMod/widgets.json}), the tag its read lines carry, and where the folder
     * is: the mod's data folder once setup hands it over ({@link #use}), else what {@code where} answers (a folder
     * beside the mod's settings file), else {@code mods/<name>}. One per mod, shared by its files.
     */
    public static final class Folder {

        private final String name;
        private final String logTag;
        @Nullable private final Supplier<Path> where;
        @Nullable private volatile Path used;

        public Folder(@Nonnull String name, @Nonnull String logTag) {
            this(name, logTag, null);
        }

        /** @param where the folder while setup has handed none over; answering null falls to {@code mods/<name>} */
        public Folder(@Nonnull String name, @Nonnull String logTag, @Nullable Supplier<Path> where) {
            this.name = name.trim();
            this.logTag = logTag.trim();
            this.where = where;
            if (this.name.isEmpty()) {
                throw new IllegalArgumentException("an owner folder needs a name");
            }
        }

        /** The mod's data folder, which every file of this folder reads from now on. Call once from setup. */
        public void use(@Nonnull Path dataFolder) {
            used = dataFolder;
        }

        /** The binding id of the file called {@code fileName}, as an owner form's {@code File} names it. */
        @Nonnull
        public String bindingId(@Nonnull String fileName) {
            return name + "/" + fileName;
        }

        /** Where the file called {@code fileName} lives now. */
        @Nonnull
        public Path resolve(@Nonnull String fileName) {
            Path dir = used;
            if (dir == null && where != null) {
                try {
                    dir = where.get();
                } catch (RuntimeException ignored) {
                    dir = null;
                }
            }
            return (dir != null ? dir : Paths.get("mods", name)).resolve(fileName);
        }

        /** The tag the files' read lines carry. */
        @Nonnull
        public String logTag() {
            return logTag;
        }
    }

    /**
     * The plain {@code pack < owner} fold of a kind whose runtime keeps its own view (rebuilt by the file's
     * {@code refold}), keyed by lower-case id: the packs' files as the pack layer, the owner's file as the owner layer.
     *
     * @param <T> the asset kind
     */
    public static final class Fold<T> extends AbstractKeyedAssetConfig<T> {

        public Fold() {
            super();
        }
    }

    private final Folder folder;
    private final String fileName;
    private final String noun;
    private final Class<A> assetClass;
    private final AssetBuilderCodec<String, A> codec;
    private final AbstractKeyedAssetConfig<A> assets;
    private final Runnable refold;
    private final List<OwnerLift> lifts;

    /**
     * @param fileName the file's name in {@code folder}
     * @param noun     what one entry is called in a log line ({@code widget})
     * @param assets   the kind's fold, whose owner layer the file is
     * @param refold   rebuilds the runtime view from the folded assets, run after every read
     */
    public OwnerAssetFile(@Nonnull Folder folder, @Nonnull String fileName, @Nonnull String noun,
            @Nonnull Class<A> assetClass, @Nonnull AssetBuilderCodec<String, A> codec,
            @Nonnull AbstractKeyedAssetConfig<A> assets, @Nonnull Runnable refold) {
        this(folder, fileName, noun, assetClass, codec, assets, refold, List.of());
    }

    /**
     * @param lifts the form paths a form reads in place of a leaf it cannot address as the file spells it (a map of
     *              numbers, a list of rows), each read and written back in the file's own shape ({@link OwnerLift})
     */
    public OwnerAssetFile(@Nonnull Folder folder, @Nonnull String fileName, @Nonnull String noun,
            @Nonnull Class<A> assetClass, @Nonnull AssetBuilderCodec<String, A> codec,
            @Nonnull AbstractKeyedAssetConfig<A> assets, @Nonnull Runnable refold, @Nonnull List<OwnerLift> lifts) {
        this.folder = folder;
        this.fileName = fileName;
        this.noun = noun;
        this.assetClass = assetClass;
        this.codec = codec;
        this.assets = assets;
        this.refold = refold;
        this.lifts = List.copyOf(lifts);
    }

    /** The owner file's id as an owner form names it ({@code YourMod/widgets.json}). */
    @Nonnull
    public String bindingId() {
        return folder.bindingId(fileName);
    }

    /** Where the owner file lives now. */
    @Nonnull
    public Path file() {
        return folder.resolve(fileName);
    }

    /** The binding an owner form writes through (registered once at setup). */
    @Nonnull
    public OwnerFileBinding binding() {
        return OwnerFileBinding.keyedStore(bindingId(), this::file, assets, codec, this::reload, lifts);
    }

    /** (Re)read the owner file into the owner layer, then rebuild the runtime view. */
    public void reload() {
        OwnerLayerReader.apply(folder.logTag(), file(), assetClass, codec, assets, noun);
        refold.run();
    }

    /** The packs' assets landed: fold them as the pack layer, then read the owner file over them. */
    public void mergePackLayer(@Nonnull Map<String, A> layer) {
        assets.mergePackLayer(layer);
        reload();
    }

    /**
     * The id an entry keeps whoever last wrote it: the pack file's own spelling ({@code Big_Widget}), never the
     * lower-cased key an owner entry is filed under, so an id reads the same with or without the owner's file; the
     * entry's own id, then the key, for an entry only the owner's file holds.
     */
    @Nonnull
    public String spelling(@Nonnull String key, @Nonnull A asset) {
        A shipped = assets.resolveBelowOwner(key);
        if (shipped != null && shipped.getId() != null && !shipped.getId().isBlank()) {
            return shipped.getId();
        }
        return asset.getId() != null && !asset.getId().isBlank() ? asset.getId() : key;
    }
}
