package com.ziggfreed.common.shop.asset;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.OwnerEntryStore;
import com.ziggfreed.common.commerce.asset.CommerceRowLifts;
import com.ziggfreed.common.commerce.asset.CostLifts;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerLift;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The server owner's word on offers, at {@code mods/ziggfreedcommon/shop-entries.json}: a map from an offer id to the
 * leaves that offer should read differently, decoded against what the packs and the generators already say about it
 * through the offer's own codec, so one leaf keeps the rest; an id nothing else holds is an offer of the owner's own.
 *
 * <pre>{@code
 * { "Your_Packet_Offer": { "Cost": { "Currencies": { "Your_Coin": 120 } } },   // a dearer packet
 *   "Your_Shelf_Base":   { "Limits": { "Daily": 1 } } }                        // every offer generated on it, once a day
 * }</pre>
 *
 * <p>Read afresh at every fold ({@link ShopAssetStore#resolve}): an entry over an authored offer (a skeleton included)
 * is laid on before the generators write, so a family generated on that Base follows it; an entry over a generated
 * offer is laid on after. An entry follows the mod gate as an offer file does. The owner form's binding
 * ({@link #binding}) lists and shows the last fold through this store ({@link OwnerEntryStore}), and its write is read
 * by folding the catalogue again (the caller's {@code reload}).
 */
@Internal
public final class ShopEntryOwnerLayer implements OwnerEntryStore<ShopEntryAsset> {

    /** The owner file. */
    public static final String FILE = "shop-entries.json";

    /** The owner file's id as an owner form names it (zc-core's {@code OwnerFileBindings}): its path under {@code mods/}. */
    public static final String BINDING = "ziggfreedcommon/" + FILE;

    private static final ShopEntryOwnerLayer INSTANCE = new ShopEntryOwnerLayer();

    @Nonnull
    private static volatile Path directory = OwnerFiles.DIRECTORY;

    private ShopEntryOwnerLayer() {
    }

    @Nonnull
    public static ShopEntryOwnerLayer getInstance() {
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

    /**
     * The owner file's binding, edited one offer at a time, its price read through {@link CostLifts}; {@code reload}
     * folds the catalogue again after a write (the commerce fold's {@code CommerceCatalogs.refreshShops}).
     */
    @Nonnull
    public static OwnerFileBinding binding(@Nonnull Runnable reload) {
        List<OwnerLift> lifts = new ArrayList<>(CostLifts.at("Cost"));
        lifts.add(CommerceRowLifts.dateWindow("Dates", "DatesWindow"));
        return OwnerFileBinding.keyedStore(BINDING, ShopEntryOwnerLayer::file, INSTANCE, ShopEntryAsset.CODEC, reload,
                lifts);
    }

    @Override
    @Nonnull
    public Map<String, ShopEntryAsset> all() {
        return new LinkedHashMap<>(ShopAssetStore.getInstance().lastFold().inForce());
    }

    @Override
    @Nullable
    public ShopEntryAsset resolve(@Nonnull String id) {
        return ShopAssetStore.getInstance().lastFold().inForce().get(id.trim().toLowerCase(Locale.ROOT));
    }

    @Override
    @Nullable
    public ShopEntryAsset resolveBelowOwner(@Nonnull String id) {
        return ShopAssetStore.getInstance().lastFold().below().get(id.trim().toLowerCase(Locale.ROOT));
    }

    @Override
    public boolean acceptsOwnerEntryId(@Nullable String id) {
        return AbstractKeyedAssetConfig.isOwnerEntryId(id);
    }

    @Override
    public boolean putOwnerLeaves(@Nonnull Path ownerFile, @Nonnull String id, @Nonnull Map<String, Object> leaves) {
        return AbstractKeyedAssetConfig.putOwnerLeavesIn(ownerFile, id, leaves);
    }

    @Override
    public boolean removeOwnerEntry(@Nonnull Path ownerFile, @Nonnull String id) {
        return AbstractKeyedAssetConfig.removeOwnerEntryIn(ownerFile, id);
    }
}
