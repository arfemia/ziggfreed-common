package com.ziggfreed.common.track.pick;

import java.util.ArrayList;
import java.util.HashSet;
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
import com.ziggfreed.common.asset.ModGateFold;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.commerce.fold.CommerceCatalogs;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.validation.Finding;

/**
 * The {@code defaults < pack < owner} fold of every {@link TrackPickAsset}. A file may gate on a mod through its
 * top-level {@code Requires} (the mod gate): the store's fold and its owner reader count what they leave out under
 * {@link #MOD_GATE_STORE}. Every merge drops the folded picks ({@link TrackPicks#invalidate}), so the next read folds
 * from what is here now. The rest of a file's {@code Requires} has applied per player since the store began, so it
 * names no widened files ({@code StoreGates.reportWidened} is for the older stores).
 *
 * <p><b>Generated picks.</b> The pack layer is the {@link TrackPickGeneratorAsset}s' picks
 * ({@link TrackPickGenerators}) with the hand-written files over them, so a file of a generated id replaces it, and
 * the owner layer reads over both like any pick. Either store's load rebuilds it from the other's last layer, so the
 * owner file is re-read after each ({@link TrackPickOwnerLayers#reload}). An id the mod gate refused is refused
 * whatever wrote it. A generator's axis that names a {@code Source} reads the one registered vocabulary the quest and
 * offer generators read ({@code CommerceCatalogs.axisValues}).
 *
 * <p>An owner entry keeps its pack file's lineage (its {@code Abstract} and its {@code Parent},
 * {@link TrackPickAsset#keepLineageOf}): an owner retunes a pick's leaves, never which skeleton it is. A generator's
 * bodies decode over their Base with the owner file's entry on that Base laid on ({@link #refoldOverOwnerBases}), so
 * an entry on a skeleton (a price tier) reaches every pick generated under it at the next fold.
 */
public final class TrackPickConfig extends AbstractKeyedAssetConfig<TrackPickAsset> {

    /** The store's mod-gate label, which its drop lines carry (a contract the season boot pair parses). */
    public static final String MOD_GATE_STORE = "TrackPicks";

    private static final TrackPickConfig INSTANCE = new TrackPickConfig();

    /** The owner file reads' log prefix, as {@link TrackPickOwnerLayers}'. */
    private static final String OWNER_LOG_TAG = "track";

    /** The hand-written files' last gated fold, which every generator merge folds under again. */
    @Nullable private ModGateFold<TrackPickAsset> authored;
    /** The generator files, by lower-cased id, as their store last loaded them. */
    @Nonnull private Map<String, TrackPickGeneratorAsset> generators = Map.of();
    /** What the last expansion of the generators found wrong (the track audit's to report). */
    @Nonnull private volatile List<Finding> generatorIssues = List.of();

    private TrackPickConfig() {
        super(MOD_GATE_STORE);
    }

    @Nonnull
    public static TrackPickConfig getInstance() {
        return INSTANCE;
    }

    /** The hand-written picks' gated fold, with the generated picks folded under them. */
    @Override
    public synchronized void mergePackLayer(@Nonnull ModGateFold<TrackPickAsset> fold) {
        authored = fold;
        super.mergePackLayer(composed(fold));
    }

    /**
     * The generator files as their store loaded them: the generated picks are written again under the hand-written
     * picks of the last fold. Re-read the owner file after it ({@link TrackPickOwnerLayers#reload}).
     */
    public synchronized void mergeGenerators(@Nonnull Map<String, TrackPickGeneratorAsset> layer) {
        Map<String, TrackPickGeneratorAsset> next = new LinkedHashMap<>();
        layer.forEach((id, generator) -> {
            if (id != null && generator != null) {
                next.put(id.toLowerCase(Locale.ROOT), generator);
            }
        });
        generators = Map.copyOf(next);
        ModGateFold<TrackPickAsset> last = authored;
        super.mergePackLayer(composed(last == null
                ? new ModGateFold<>(MOD_GATE_STORE, Map.of(), Map.of()) : last));
    }

    @Override
    public synchronized void mergePackLayer(@Nonnull Map<String, TrackPickAsset> layer) {
        super.mergePackLayer(layer);
        folded();
    }

    @Override
    public synchronized void mergeOwnerLayer(@Nonnull Map<String, TrackPickAsset> layer) {
        for (Map.Entry<String, TrackPickAsset> entry : layer.entrySet()) {
            TrackPickAsset below = entry.getKey() == null || entry.getValue() == null ? null
                    : resolveBelowOwner(entry.getKey());
            if (below != null) {
                entry.getValue().keepLineageOf(below);
            }
        }
        super.mergeOwnerLayer(layer);
        folded();
    }

    /**
     * Every layer as it stands now: the hand-written files' last fold, the generators, the owner entries and the ids
     * the owner's own gate took out. What a test or a tool that swaps the picks for a while hands to {@link #restore}.
     */
    public record Snapshot(@Nullable ModGateFold<TrackPickAsset> authored,
                           @Nonnull Map<String, TrackPickGeneratorAsset> generators,
                           @Nonnull Map<String, TrackPickAsset> owner, @Nonnull Map<String, String> ownerGatedOut) {
    }

    /** Every layer as it stands now ({@link Snapshot}). */
    @Nonnull
    public synchronized Snapshot snapshot() {
        return new Snapshot(authored, generators, ownerLayer(), ownerGatedOut());
    }

    /** Put every layer back as {@code snapshot} holds it, the generated picks written again under its files. */
    public synchronized void restore(@Nonnull Snapshot snapshot) {
        generators = Map.copyOf(snapshot.generators());
        mergePackLayer(snapshot.authored() == null
                ? new ModGateFold<>(MOD_GATE_STORE, Map.of(), Map.of()) : snapshot.authored());
        if (snapshot.authored() == null) {
            authored = null;
        }
        mergeOwnerLayer(snapshot.owner(), snapshot.ownerGatedOut());
    }

    /** What the last expansion of the generators found wrong; empty when none ran or all was well. */
    @Nonnull
    public List<Finding> generatorIssues() {
        return generatorIssues;
    }

    /** The generator files as last loaded, by lower-cased id. */
    @Nonnull
    public synchronized Map<String, TrackPickGeneratorAsset> generators() {
        return generators;
    }

    /**
     * Write the generated picks again over the owner file's word on their Bases ({@link #composed}), the hand-written
     * files' last fold folded over them as before. {@link TrackPickOwnerLayers#reload} runs it before it reads the
     * owner file, so an owner entry on a skeleton (a price tier every generated step sits under) reaches each pick a
     * generator writes under it at the next fold, the way a pack override's children are decoded again. Nothing to do
     * with no generator loaded.
     */
    public synchronized void refoldOverOwnerBases() {
        if (generators.isEmpty()) {
            return;
        }
        ModGateFold<TrackPickAsset> last = authored == null
                ? new ModGateFold<>(MOD_GATE_STORE, Map.of(), Map.of()) : authored;
        JsonObject root = OwnerLayerReader.readEntries(OWNER_LOG_TAG, TrackPickOwnerLayers.file());
        if (baseWords(root, last.layer()).equals(composedOverBases)) {
            return; // the owner's word on every Base reads as it did at the last expansion
        }
        super.mergePackLayer(composed(last));
    }

    /** The owner file's entries on hand-written picks, as last expanded over ({@link #baseWords}). */
    @Nonnull private String composedOverBases = "";

    /**
     * The hand-written picks a generator's bodies decode over: {@code fold}'s files, each with the owner file's entry
     * of its id decoded over it (its lineage kept, {@link TrackPickAsset#keepLineageOf}); the Bases a family over is
     * absent on purpose (the ones the mod gate refused, and the ones an owner entry gated on a missing mod takes out);
     * and those entries as written, to tell whether a later read changed them.
     */
    private record Bases(@Nonnull Map<String, TrackPickAsset> picks, @Nonnull Set<String> refused,
            @Nonnull String words) {
    }

    /** The owner file's entries for hand-written picks, as one string; empty with no file or no such entry. */
    @Nonnull
    private static String baseWords(@Nullable JsonObject root, @Nonnull Map<String, TrackPickAsset> files) {
        if (root == null) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
            if (files.containsKey(entry.getKey().trim().toLowerCase(Locale.ROOT))) {
                out.append(entry.getKey()).append('=').append(entry.getValue()).append('\n');
            }
        }
        return out.toString();
    }

    @Nonnull
    private static Bases ownerBases(@Nonnull ModGateFold<TrackPickAsset> fold) {
        JsonObject root = OwnerLayerReader.readEntries(OWNER_LOG_TAG, TrackPickOwnerLayers.file());
        Map<String, TrackPickAsset> files = fold.layer();
        String words = baseWords(root, files);
        if (root == null || words.isEmpty()) {
            return new Bases(files, fold.refusedIds(), words);
        }
        OwnerLayerReader.Layer<TrackPickAsset> owner = OwnerLayerReader.decodeEntries(OWNER_LOG_TAG, root,
                TrackPickOwnerLayers.file(), TrackPickAsset.class, TrackPickAsset.CODEC, files::get, fold.refused(),
                p -> GateSpec.missingMod(p.requires()), files::containsKey, "track pick");
        if (owner.entries().isEmpty() && owner.gatedOut().isEmpty()) {
            return new Bases(files, fold.refusedIds(), words);
        }
        Map<String, TrackPickAsset> picks = new LinkedHashMap<>(files);
        owner.entries().forEach((id, pick) -> {
            pick.keepLineageOf(files.get(id));
            picks.put(id, pick);
        });
        picks.keySet().removeAll(owner.gatedOut().keySet());
        Set<String> refused = new HashSet<>(fold.refusedIds());
        refused.addAll(owner.gatedOut().keySet());
        return new Bases(picks, refused, words);
    }

    /** {@code fold}'s files over what the generators write on them, and every refusal of either. */
    @Nonnull
    private ModGateFold<TrackPickAsset> composed(@Nonnull ModGateFold<TrackPickAsset> fold) {
        if (generators.isEmpty()) {
            generatorIssues = List.of();
            locks = Map.of();
            return fold;
        }
        Bases bases = ownerBases(fold);
        composedOverBases = bases.words();
        TrackPickGenerators.Expansion expansion = TrackPickGenerators.expand(bases.picks(), bases.refused(),
                generators.values(), CommerceCatalogs.axisValues());
        List<Finding> issues = new ArrayList<>(expansion.issues());
        Map<String, TrackPickAsset> layer = new LinkedHashMap<>(expansion.picks());
        for (String id : expansion.picks().keySet()) {
            if (fold.layer().containsKey(id)) {
                issues.add(TrackPickGenerators.shadowed(id));
            }
        }
        // A generated pick the mod gate refused is refused only where no hand-written file stands in its place.
        Map<String, String> refused = new LinkedHashMap<>();
        expansion.refused().forEach((id, mod) -> {
            if (!fold.layer().containsKey(id)) {
                refused.put(id, mod);
            }
        });
        refused.putAll(fold.refused());
        layer.keySet().removeAll(fold.refused().keySet());
        layer.putAll(fold.layer());
        TrackPickGenerators.Locks laid = TrackPickGenerators.locks(generators.values(), CommerceCatalogs.axisValues());
        issues.addAll(laid.issues());
        for (String pickId : laid.byPick().keySet()) {
            if (!layer.containsKey(pickId) && !refused.containsKey(pickId)) {
                issues.add(Finding.warning(TrackPicks.DOMAIN, LOCK_ON_NO_PICK, "a track pick generator locks '"
                        + pickId + "', which no TrackPicks file or generator writes, so the lock gates nothing; "
                        + "check its IdPattern", pickId));
            }
        }
        locks = laid.byPick();
        generatorIssues = List.copyOf(issues);
        return new ModGateFold<>(fold.store(), layer, refused);
    }

    /** A generator's {@code Lock} names a pick nobody ships (a WARNING; the pick of a mod not installed says nothing). */
    public static final String LOCK_ON_NO_PICK = "LOCK_ON_NO_PICK";

    /** The locks the generators lay, by the lower-cased id of the pick each gates, as last expanded. */
    @Nonnull private volatile Map<String, List<PickLock>> locks = Map.of();

    /**
     * The locks the generators' {@code Lock} groups lay on {@code pickId} (any case), in generator order; empty for a
     * pick no generator locks. Read by the pick fold, which hands them to each pick it folds.
     */
    @Nonnull
    public List<PickLock> locksOf(@Nullable String pickId) {
        if (pickId == null) {
            return List.of();
        }
        List<PickLock> laid = locks.get(pickId.trim().toLowerCase(Locale.ROOT));
        return laid == null ? List.of() : laid;
    }

    /**
     * Drop the folded picks. No {@code StoreGates.reportWidened} line: that line tells an owner which files of an
     * older store now apply more of their {@code Requires} than mod presence, and no version of this store ever read
     * less, so every row-gated node would be named for nothing.
     */
    private void folded() {
        TrackPicks.invalidate();
    }
}
