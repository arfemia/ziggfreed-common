package com.ziggfreed.common.shop.asset;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonObject;
import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.asset.ModGateFold;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.factor.ModGates;
import com.ziggfreed.common.progress.asset.GeneratedBody;
import com.ziggfreed.common.progress.asset.GeneratorCore;
import com.ziggfreed.common.progress.asset.RewardEntryAsset;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.validation.Finding;
import com.ziggfreed.common.validation.ValidationReport;

/**
 * Holds the loaded offers - the authored {@link ShopEntryAsset}s and the
 * {@link ShopEntryGeneratorAsset}s - and folds them into ONE catalogue on demand.
 *
 * <p>Both layers are rebuilt WHOLESALE from each load event, so a hot re-import is idempotent, and
 * folding is deferred to {@link #resolveAll}: the value sources register first, then the
 * library asks once.
 *
 * <pre>{@code
 * Map<String, ShopEntryAsset> catalogue = ShopAssetStore.getInstance().resolveAll(mySources);
 * }</pre>
 *
 * <p>The store is process-wide because the ASSETS are: one folder, one set of files, however many
 * mods sell out of them. Two FILES landing on one id is reported here, naming both, because in that
 * case one of them simply never exists.
 *
 * <p>Authored offers are already whole when they arrive: the engine's own asset loading resolved
 * their {@code Parent} chains as the files were read. Only GENERATED bodies are decoded here, and
 * they go through the identical codec against the identical parent, so nothing about a generated
 * offer is a special case.
 */
@Internal
public final class ShopAssetStore {

    /** The store's mod-gate label, which its drop lines carry (a contract the season boot pair parses). */
    public static final String MOD_GATE_STORE = "ShopEntries";

    /** What one produced entry is called in a message written for the author. */
    private static final String NOUN = "offer";

    private static final ShopAssetStore INSTANCE = new ShopAssetStore();

    @Nonnull
    public static ShopAssetStore getInstance() {
        return INSTANCE;
    }

    /** What a fold produced, and everything worth reporting about it. */
    public record Resolution(@Nonnull Map<String, ShopEntryAsset> entries, @Nonnull List<Finding> issues) {

        public Resolution {
            entries = Map.copyOf(entries);
            issues = List.copyOf(issues);
        }
    }

    /** The owner reads' log prefix. */
    private static final String OWNER_LOG_TAG = "commerce";

    /**
     * One fold's offers as the server owner's entries leave them ({@code inForce}) and as each reads without its own
     * entry ({@code below}), by lower-cased id, skeletons and generated offers included: what the owner file's binding
     * lists and shows ({@link ShopEntryOwnerLayer}).
     */
    record OwnerFold(@Nonnull Map<String, ShopEntryAsset> inForce, @Nonnull Map<String, ShopEntryAsset> below) {

        static final OwnerFold EMPTY = new OwnerFold(Map.of(), Map.of());
    }

    @Nonnull
    private volatile OwnerFold lastFold = OwnerFold.EMPTY;

    private final Map<String, ShopEntryAsset> entries = new ConcurrentHashMap<>();
    private final Map<String, ShopEntryGeneratorAsset> generators = new ConcurrentHashMap<>();
    /** What the last {@link #mergeEntries} noticed about the layer itself, replayed by every fold. */
    private final List<Finding> layerFindings = new ArrayList<>();
    /** Offer ids the mod gate refused at load: a generator over one writes nothing and reports nothing. */
    private final Set<String> gatedOut = ConcurrentHashMap.newKeySet();

    private ShopAssetStore() {
    }

    /** Rebuild the offer layer from a load event's decoded assets, refusing nothing. Idempotent on re-import. */
    public synchronized void mergeEntries(@Nonnull Map<String, ShopEntryAsset> layer) {
        mergeEntries(layer, Set.of());
    }

    /**
     * Rebuild the offer layer from the load handler's gated fold ({@code AssetMergeAdapter.gate}): its
     * layer, and the ids it refused, so a family over one stays silent. Idempotent on re-import.
     */
    public synchronized void mergeEntries(@Nonnull ModGateFold<ShopEntryAsset> fold) {
        mergeEntries(fold.layer(), fold.refusedIds());
        Map<String, String> mods = new LinkedHashMap<>();
        fold.refused().forEach((id, mod) -> mods.put(id.trim().toLowerCase(Locale.ROOT), mod));
        refusedMods = Collections.unmodifiableMap(mods);
    }

    /** Each offer id the mod gate refused at load, to the mod it waited for: what an owner entry over one counts as. */
    @Nonnull
    private volatile Map<String, String> refusedMods = Map.of();

    /**
     * Rebuild the offer layer from a load event's decoded assets, remembering the ids the mod gate left
     * out ({@code AssetMergeAdapter.refused}). Idempotent on re-import.
     */
    public synchronized void mergeEntries(@Nonnull Map<String, ShopEntryAsset> layer, @Nonnull Set<String> refusedIds) {
        entries.clear();
        layerFindings.clear();
        gatedOut.clear();
        refusedMods = Map.of();
        for (String refused : refusedIds) {
            if (refused != null && !refused.isBlank()) {
                gatedOut.add(refused.trim().toLowerCase(Locale.ROOT));
            }
        }
        for (Map.Entry<String, ShopEntryAsset> e : layer.entrySet()) {
            ShopEntryAsset asset = e.getValue();
            if (e.getKey() == null || asset == null) {
                continue;
            }
            String id = asset.getId() == null || asset.getId().isBlank()
                    ? e.getKey().toLowerCase(Locale.ROOT)
                    : asset.getId().toLowerCase(Locale.ROOT);
            ShopEntryAsset clash = entries.put(id, asset);
            if (clash != null) {
                layerFindings.add(Finding.error(ShopValidator.DOMAIN, "DUPLICATE_ENTRY_ID",
                        "two files both resolve to the offer id '" + id + "', so only one of them is ever on "
                                + "sale. Rename one of them", id));
            }
        }
    }

    /** Rebuild the generator layer from a load event's decoded assets. Idempotent on re-import. */
    public synchronized void mergeGenerators(@Nonnull Map<String, ShopEntryGeneratorAsset> layer) {
        generators.clear();
        for (Map.Entry<String, ShopEntryGeneratorAsset> e : layer.entrySet()) {
            if (e.getKey() != null && e.getValue() != null) {
                generators.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue());
            }
        }
    }

    /** Unmodifiable view of the loaded offer assets, keyed by id (skeletons included). */
    @Nonnull
    public Map<String, ShopEntryAsset> assets() {
        return Collections.unmodifiableMap(entries);
    }

    /** Unmodifiable view of the loaded generators, keyed by id. */
    @Nonnull
    public Map<String, ShopEntryGeneratorAsset> generators() {
        return Collections.unmodifiableMap(generators);
    }

    /** The folded catalogue, findings logged. */
    @Nonnull
    public Map<String, ShopEntryAsset> resolveAll(@Nullable GeneratorCore.AxisValueSource values) {
        Resolution resolution = resolve(values);
        logIssues(resolution.issues());
        return resolution.entries();
    }

    /**
     * Fold every authored offer plus everything the generators write into one catalogue.
     *
     * <p>An authored file always beats a generated offer of the same id, so a family member that
     * needs to be special is made special by writing the file - and the collision is reported, since
     * the other possibility is that a generator's {@code IdPattern} is too coarse.
     *
     * <p>A reward row whose own {@code Requires} names a missing mod is absent from what its offer hands
     * over ({@code RewardEntryAsset.toSpec}); this fold counts those rows across every offer it keeps, in
     * the store's one row line per missing mod.
     *
     * @param values where an axis naming a {@code Source} gets its rows; null means none are
     *               registered, which the findings say rather than silently writing nothing
     */
    @Nonnull
    public Resolution resolve(@Nullable GeneratorCore.AxisValueSource values) {
        List<Finding> issues = new ArrayList<>(layerFindings);
        Map<String, ShopEntryAsset> out = new LinkedHashMap<>();

        // The server owner's word (ShopEntryOwnerLayer, read afresh at every fold): first each entry over an authored
        // offer, a skeleton included, so a generated family follows what the owner wrote on its Base; then, once the
        // generators have written, each entry over a generated offer and each only the owner's file holds.
        JsonObject ownerFile = OwnerLayerReader.readEntries(OWNER_LOG_TAG, ShopEntryOwnerLayer.file());
        Map<String, String> refused = new LinkedHashMap<>();
        Map<String, String> mods = refusedMods;
        gatedOut.forEach(id -> refused.put(id, mods.get(id)));
        Function<ShopEntryAsset, String> gate = offer -> GateSpec.missingMod(offer.getRequires());
        Map<String, ShopEntryAsset> bases = new LinkedHashMap<>(entries);
        OwnerLayerReader.Layer<ShopEntryAsset> overAuthored = ownerFile == null ? null
                : OwnerLayerReader.decodeEntries(OWNER_LOG_TAG, ownerFile, ShopEntryOwnerLayer.file(),
                        ShopEntryAsset.class, ShopEntryAsset.CODEC, entries::get, refused, gate,
                        entries::containsKey, NOUN);
        if (overAuthored != null) {
            bases.putAll(overAuthored.entries());
            // A Base the owner's entry gates on a missing mod is gone whole, and its family with it, silently.
            bases.keySet().removeAll(overAuthored.gatedOut().keySet());
        }
        Map<String, ShopEntryAsset> generatedBelow = new LinkedHashMap<>();

        List<String> authoredIds = new ArrayList<>(entries.keySet());
        Collections.sort(authoredIds);
        for (String id : authoredIds) {
            ShopEntryAsset asset = entries.get(id);
            ShopEntryAsset retuned = bases.get(id);
            if (asset == null || asset.isAbstract() || retuned == null) {
                continue;
            }
            out.put(id, retuned);
        }

        List<String> generatorIds = new ArrayList<>(generators.keySet());
        Collections.sort(generatorIds);
        for (String generatorId : generatorIds) {
            ShopEntryGeneratorAsset generator = generators.get(generatorId);
            if (generator == null) {
                continue;
            }
            GeneratorCore.Expansion expansion =
                    GeneratorCore.expand(generator, ShopValidator.DOMAIN, NOUN, values);
            issues.addAll(expansion.issues());
            for (GeneratedBody body : expansion.bodies()) {
                ShopEntryAsset base = bases.get(body.baseId());
                if (base == null && (gatedOut.contains(body.baseId())
                        || (overAuthored != null && overAuthored.gatedOut().containsKey(body.baseId())))) {
                    continue; // the base belongs to a mod this server lacks, so the family is absent on purpose
                }
                if (base == null) {
                    issues.add(Finding.error(ShopValidator.DOMAIN, "UNKNOWN_BASE",
                            "Base '" + body.baseId() + "' is not an offer anybody authored, so '" + body.id()
                                    + "' inherits nothing and is skipped", generatorId));
                    continue;
                }
                if (entries.containsKey(body.id())) {
                    issues.add(Finding.error(ShopValidator.DOMAIN, "ID_COLLISION",
                            "'" + body.id() + "' is also authored as its own offer file, which wins; either "
                                    + "delete the file or widen IdPattern so the two stop colliding",
                            generatorId));
                    continue;
                }
                if (out.containsKey(body.id())) {
                    issues.add(Finding.error(ShopValidator.DOMAIN, "ID_COLLISION",
                            "two generators both produce '" + body.id() + "', so only the first one exists",
                            generatorId));
                    continue;
                }
                ShopEntryAsset decoded = decodeGenerated(body, base, generatorId, issues);
                if (decoded == null || decoded.isAbstract() || !GateSpec.passesModGate(decoded.getRequires())) {
                    continue; // a generated offer obeys the file rule: gated on an absent mod, it is not here
                }
                out.put(body.id(), decoded);
                generatedBelow.put(body.id(), decoded);
            }
        }
        Map<String, ShopEntryAsset> below = new LinkedHashMap<>(entries);
        below.putAll(generatedBelow);
        Map<String, ShopEntryAsset> inForce = new LinkedHashMap<>(bases);
        inForce.putAll(generatedBelow);
        List<String> dropped = new ArrayList<>();
        Map<String, String> takenOut = new LinkedHashMap<>();
        if (overAuthored != null) {
            dropped.addAll(overAuthored.dropped());
            takenOut.putAll(overAuthored.gatedOut());
            OwnerLayerReader.Layer<ShopEntryAsset> overRest = OwnerLayerReader.decodeEntries(OWNER_LOG_TAG, ownerFile,
                    ShopEntryOwnerLayer.file(), ShopEntryAsset.class, ShopEntryAsset.CODEC, generatedBelow::get,
                    refused, gate, id -> !entries.containsKey(id), NOUN);
            dropped.addAll(overRest.dropped());
            takenOut.putAll(overRest.gatedOut());
            overRest.entries().forEach((id, asset) -> {
                inForce.put(id, asset);
                if (generatedBelow.containsKey(id) || !asset.isAbstract()) {
                    out.put(id, asset); // over a generated offer, or an offer only the owner's file holds
                }
            });
            int written = overAuthored.entries().size() + overRest.entries().size();
            if (written > 0) {
                SafeLog.info("[" + OWNER_LOG_TAG + "] " + ShopEntryOwnerLayer.file() + ": " + written + " " + NOUN
                        + " override(s) in force");
            }
        }
        // An entry gated on a missing mod takes its whole id out, as a gated offer file would.
        for (String id : takenOut.keySet()) {
            out.remove(id);
            inForce.remove(id);
        }
        ModGates.reportOwnerOverrides(MOD_GATE_STORE, dropped);
        lastFold = new OwnerFold(Collections.unmodifiableMap(inForce), Collections.unmodifiableMap(below));
        List<String> gatedRows = new ArrayList<>();
        List<String> widened = new ArrayList<>();
        for (Map.Entry<String, ShopEntryAsset> offer : out.entrySet()) {
            RewardEntryAsset.collectMissingMods(offer.getValue().rewardsOrEmpty(), gatedRows);
            if (RewardEntryAsset.anyWidened(offer.getValue().rewardsOrEmpty())) {
                widened.add(offer.getKey());
            }
        }
        ModGates.reportRewardRows(MOD_GATE_STORE, gatedRows);
        StoreGates.reportWidened(MOD_GATE_STORE + " reward rows", widened);
        return new Resolution(out, issues);
    }

    /**
     * Decode one generated body against its base through the SAME codec path the asset store uses
     * for a hand-written child, so inheritance behaves identically. A body that fails to decode is
     * reported and skipped rather than taking the whole fold down.
     */
    @Nullable
    private static ShopEntryAsset decodeGenerated(@Nonnull GeneratedBody body,
            @Nonnull ShopEntryAsset base, @Nonnull String generatorId, @Nonnull List<Finding> issues) {
        try {
            AssetExtraInfo.Data data =
                    new AssetExtraInfo.Data(ShopEntryAsset.class, body.id(), body.baseId());
            ShopEntryAsset decoded = ShopEntryAsset.CODEC.decodeAndInheritJsonAsset(
                    RawJsonReader.fromJsonString(body.body().toString()), base, new AssetExtraInfo<>(data));
            if (decoded == null) {
                issues.add(Finding.error(ShopValidator.DOMAIN, "DECODE_FAILED",
                        "'" + body.id() + "' produced no offer at all; check the Child body against the offer "
                                + "schema", generatorId));
            }
            return decoded;
        } catch (Exception e) {
            issues.add(Finding.error(ShopValidator.DOMAIN, "DECODE_FAILED",
                    "'" + body.id() + "' could not be read as an offer: " + e.getMessage(), generatorId));
            return null;
        }
    }

    /** The last fold's offers with and without the owner's word ({@link OwnerFold}); empty before the first fold. */
    @Nonnull
    OwnerFold lastFold() {
        return lastFold;
    }

    /** Log a fold's findings: an error as a warning line, anything else at info. */
    public static void logIssues(@Nonnull List<Finding> issues) {
        ValidationReport.logAll("[commerce] shop content", issues, SafeLog::warn, SafeLog::info);
    }
}
