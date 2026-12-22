package com.ziggfreed.common.board.asset;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.OwnerEntryStore;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.commerce.asset.CommerceRowLifts;
import com.ziggfreed.common.factor.ModGates;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerLift;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.OwnerFiles;
import com.ziggfreed.common.util.SafeLog;

/**
 * The server owner's word on contracts, at {@code mods/ziggfreedcommon/bounties.json}: a map from a contract id to the
 * leaves that contract should read differently, decoded against what the packs say about it through the contract's own
 * codec, so one leaf keeps the rest.
 *
 * <pre>{@code
 * { "Bounty_Hunt_Trork": { "Objectives": { "main": { "Amount": 12 } },     // twelve instead of eight
 *                          "Boards": [ { "Board": "Daily", "Difficulty": "Hard", "Weight": 2 } ] },
 *   "Bounty_Fish":       { "Enabled": false } }                           // out of circulation
 * }</pre>
 *
 * <p>Read at every pack load ({@link BoardAssetStore#merge}, then {@link #reload}) and again after an owner form's
 * write, laid over the packs' contracts as the store's one answer ({@link BoardAssetStore#assets}), which
 * {@link BoardAssetStore#resolve} folds and the boards draw from; there is no second path. A skeleton ({@code Abstract})
 * is not retuned here, since its children were settled from it when the packs loaded: an entry naming one is skipped
 * with a line. An entry follows the mod gate as a contract file does. A contract the owner's file alone names stands on
 * its own, which is only worth writing when it is whole.
 */
@Internal
public final class BountyOwnerLayer implements OwnerEntryStore<BountyAsset> {

    /** The owner file. */
    public static final String FILE = "bounties.json";

    /** The owner file's id as an owner form names it: its path under {@code mods/}. */
    public static final String BINDING = "ziggfreedcommon/" + FILE;

    private static final String LOG_TAG = "commerce";

    private static final BountyOwnerLayer INSTANCE = new BountyOwnerLayer();

    @Nonnull
    private static volatile Path directory = OwnerFiles.DIRECTORY;

    private BountyOwnerLayer() {
    }

    @Nonnull
    public static BountyOwnerLayer getInstance() {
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
     * The owner file's binding, edited one contract at a time; {@code reload} runs after a write (this layer read
     * again and the contracts published again, the commerce fold's {@code CommerceCatalogs.publishBounties}).
     */
    @Nonnull
    public static OwnerFileBinding binding(@Nonnull Runnable reload) {
        List<OwnerLift> lifts = CommerceRowLifts.bountyLifts();
        return OwnerFileBinding.keyedStore(BINDING, BountyOwnerLayer::file, INSTANCE, BountyAsset.CODEC,
                reload, lifts);
    }

    /**
     * Read the owner file into the store's owner layer: each entry decoded over the pack's contract of that id.
     * Called after the packs have landed; a missing file is the common case and says nothing.
     */
    public static void reload() {
        BoardAssetStore store = BoardAssetStore.getInstance();
        JsonObject root = OwnerLayerReader.readEntries(LOG_TAG, file());
        if (root == null) {
            store.applyOwnerLayer(Map.of(), Set.of());
            return;
        }
        Map<String, BountyAsset> pack = store.packAssets();
        JsonObject kept = new JsonObject();
        for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
            String id = entry.getKey().trim().toLowerCase(Locale.ROOT);
            BountyAsset base = pack.get(id);
            if (!OwnerFiles.isReservedKey(entry.getKey()) && base != null && base.isAbstract()) {
                SafeLog.warn("[" + LOG_TAG + "] " + file() + ": '" + entry.getKey() + "' is a skeleton the packs "
                        + "inherit from, so it cannot be retuned here and was skipped");
                continue;
            }
            kept.add(entry.getKey(), entry.getValue());
        }
        OwnerLayerReader.Layer<BountyAsset> layer = OwnerLayerReader.decodeEntries(LOG_TAG, kept, file(),
                BountyAsset.class, BountyAsset.CODEC, pack::get, store.packRefused(),
                b -> GateSpec.missingMod(b.getRequires()), id -> true, "contract");
        if (!layer.entries().isEmpty()) {
            SafeLog.info("[" + LOG_TAG + "] " + file() + ": " + layer.entries().size()
                    + " contract override(s) in force");
        }
        Map<String, BountyAsset> out = new LinkedHashMap<>(layer.entries());
        ModGates.reportOwnerOverrides(BoardAssetStore.MOD_GATE_STORE, layer.dropped());
        store.applyOwnerLayer(out, layer.gatedOut().keySet());
    }

    @Override
    @Nonnull
    public Map<String, BountyAsset> all() {
        Map<String, BountyAsset> out = new LinkedHashMap<>();
        BoardAssetStore.getInstance().assets().forEach((id, bounty) -> {
            if (!bounty.isAbstract()) {
                out.put(id, bounty);
            }
        });
        return out;
    }

    @Override
    @Nullable
    public BountyAsset resolve(@Nonnull String id) {
        BountyAsset found = BoardAssetStore.getInstance().assets().get(id.trim().toLowerCase(Locale.ROOT));
        return found == null || found.isAbstract() ? null : found;
    }

    @Override
    @Nullable
    public BountyAsset resolveBelowOwner(@Nonnull String id) {
        BountyAsset found = BoardAssetStore.getInstance().packAssets().get(id.trim().toLowerCase(Locale.ROOT));
        return found == null || found.isAbstract() ? null : found;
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
