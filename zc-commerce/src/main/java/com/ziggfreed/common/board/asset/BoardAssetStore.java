package com.ziggfreed.common.board.asset;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;

import com.ziggfreed.common.asset.ModGateFold;
import com.ziggfreed.common.factor.ModGates;
import com.ziggfreed.common.progress.asset.ContentRewardsAsset;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.quest.asset.QuestDefinition;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.validation.Finding;
import com.ziggfreed.common.validation.ValidationReport;

/**
 * Holds the loaded contracts - every {@link BountyAsset} - and folds them into runnable definitions
 * on demand.
 *
 * <p>The layer is rebuilt WHOLESALE from each load event, so a hot re-import is idempotent. Folding
 * is a separate call because it is the moment the contract POLICY is stamped on, and a consumer wants
 * the folded set exactly once, when it hands its progression the whole catalogue.
 *
 * <pre>{@code
 * Map<String, QuestDefinition> contracts = BoardAssetStore.getInstance().resolveAll();
 * }</pre>
 *
 * <p>The store is process-wide because the ASSETS are: one folder, one set of files, however many
 * mods post them. Two FILES landing on one id is reported, naming the id, because in that case one of
 * them simply never exists - and an id is what a player's progress is filed under, so the loser takes
 * its progress with it.
 *
 * <p>Contracts are already whole when they arrive: the engine's own asset loading resolved their
 * {@code Parent} chains as the files were read, so a child that retunes one step is settled before
 * anything here sees it.
 */
@Internal
public final class BoardAssetStore {

    /** The store's mod-gate label, which its drop lines carry (a contract the season boot pair parses). */
    public static final String MOD_GATE_STORE = "Bounties";

    private static final BoardAssetStore INSTANCE = new BoardAssetStore();

    @Nonnull
    public static BoardAssetStore getInstance() {
        return INSTANCE;
    }

    /** What a fold produced, and everything worth reporting about it. */
    public record Resolution(@Nonnull Map<String, QuestDefinition> contracts,
                             @Nonnull List<Finding> issues) {

        public Resolution {
            contracts = Map.copyOf(contracts);
            issues = List.copyOf(issues);
        }
    }

    /** The packs' contracts. What is read and folded is {@link #inForce}: these under the owner's word. */
    private final Map<String, BountyAsset> bounties = new ConcurrentHashMap<>();
    /** The server owner's contracts ({@link BountyOwnerLayer}), each decoded over the pack's own, by id. */
    private final Map<String, BountyAsset> ownerBounties = new ConcurrentHashMap<>();
    /** The ids an owner entry gated on a missing mod took out whole, the pack's contract of that id included. */
    private volatile Set<String> ownerGatedOut = Set.of();
    /** The ids the last gated pack fold refused, each to its missing mod: an owner entry over one goes with it. */
    private volatile Map<String, String> packRefused = Map.of();
    /** The pack layer under the owner layer, rebuilt by {@link #merge} and {@link #applyOwnerLayer}. */
    private volatile Map<String, BountyAsset> inForce = Map.of();
    /** What the last {@link #merge} noticed about the layer itself, replayed by every fold. */
    private final List<Finding> layerFindings = new ArrayList<>();

    private BoardAssetStore() {
    }

    /**
     * {@link #merge(Map)} for a gated fold, which also keeps what the mod gate refused so the owner layer read after it
     * drops an override of a refused file along with that file.
     */
    public synchronized void merge(@Nonnull ModGateFold<BountyAsset> fold) {
        merge(fold.layer());
        packRefused = fold.refused();
    }

    /** The ids the last gated pack fold refused (lower-cased), each to its missing mod. */
    @Nonnull
    public Map<String, String> packRefused() {
        return packRefused;
    }

    /** The pack layer alone, keyed by id (skeletons included): what an owner entry is decoded over. */
    @Nonnull
    public Map<String, BountyAsset> packAssets() {
        return Collections.unmodifiableMap(bounties);
    }

    /** The owner layer alone, keyed by id. */
    @Nonnull
    public Map<String, BountyAsset> ownerAssets() {
        return Collections.unmodifiableMap(ownerBounties);
    }

    /**
     * Replace the owner layer ({@link BountyOwnerLayer} reads the file) and rebuild what is in force: each owner
     * contract over the pack's, an id only the owner's file holds standing as its own. Never compounds, since every
     * entry was decoded over the pack layer.
     */
    public synchronized void applyOwnerLayer(@Nonnull Map<String, BountyAsset> owner,
            @Nonnull Collection<String> gatedOut) {
        ownerBounties.clear();
        ownerBounties.putAll(owner);
        ownerGatedOut = Set.copyOf(gatedOut);
        rebuildInForce();
    }

    private void rebuildInForce() {
        Map<String, BountyAsset> merged = new TreeMap<>(bounties);
        merged.putAll(ownerBounties);
        merged.keySet().removeAll(ownerGatedOut);
        inForce = Map.copyOf(merged);
    }

    /** Rebuild the contract layer from a load event's decoded assets. Idempotent on re-import. */
    public synchronized void merge(@Nonnull Map<String, BountyAsset> layer) {
        bounties.clear();
        ownerBounties.clear();
        ownerGatedOut = Set.of();
        packRefused = Map.of();
        layerFindings.clear();
        for (Map.Entry<String, BountyAsset> e : layer.entrySet()) {
            BountyAsset asset = e.getValue();
            if (e.getKey() == null || asset == null) {
                continue;
            }
            String id = asset.getId() == null || asset.getId().isBlank()
                    ? e.getKey().toLowerCase(Locale.ROOT)
                    : asset.getId().toLowerCase(Locale.ROOT);
            BountyAsset clash = bounties.put(id, asset);
            if (clash != null) {
                layerFindings.add(Finding.error(BoardValidator.DOMAIN, "DUPLICATE_BOUNTY_ID",
                        "two files both resolve to the contract id '" + id + "', so only one of them exists. "
                                + "An id is what a player's progress is filed under, so rename one of them", id));
            }
        }
        rebuildInForce();
    }

    /** The contracts in force (the packs' under the owner's word), keyed by id (skeletons included). */
    @Nonnull
    public Map<String, BountyAsset> assets() {
        return inForce;
    }

    /** The folded contracts, findings logged. */
    @Nonnull
    public Map<String, QuestDefinition> resolveAll() {
        Resolution resolution = resolve();
        logIssues(resolution.issues());
        return resolution.contracts();
    }

    /**
     * Fold every postable contract, with the contract policy stamped on. Skeletons are left out:
     * they exist to be inherited from, never to be posted.
     *
     * <p>A reward row whose own {@code Requires} names a missing mod is absent from what its contract pays
     * ({@code RewardEntryAsset.toSpec}); this fold counts those rows across every contract it posts, in the
     * store's one row line per missing mod.
     */
    @Nonnull
    public Resolution resolve() {
        List<Finding> issues = new ArrayList<>(layerFindings);
        Map<String, QuestDefinition> out = new LinkedHashMap<>();
        List<String> gatedRows = new ArrayList<>();
        List<String> widened = new ArrayList<>();

        Map<String, BountyAsset> loaded = inForce;
        List<String> authoredIds = new ArrayList<>(loaded.keySet());
        Collections.sort(authoredIds);
        for (String id : authoredIds) {
            BountyAsset asset = loaded.get(id);
            if (asset == null || asset.isAbstract()) {
                continue;
            }
            out.put(id, asset.toDefinition(null));
            ContentRewardsAsset.collectMissingMods(asset.getRewards(), gatedRows);
            ContentRewardsAsset.collectWidened(asset.getRewards(), id, widened);
        }
        ModGates.reportRewardRows(MOD_GATE_STORE, gatedRows);
        StoreGates.reportWidened(MOD_GATE_STORE + " reward rows", widened);
        return new Resolution(out, issues);
    }

    /** Log a fold's findings: an error as a warning line, anything else at info. */
    public static void logIssues(@Nonnull List<Finding> issues) {
        ValidationReport.logAll("[commerce] board content", issues, SafeLog::warn, SafeLog::info);
    }
}
