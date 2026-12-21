package com.ziggfreed.common.achievement.asset;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.asset.ModGateFold;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.factor.ModGates;
import com.ziggfreed.common.progress.asset.ContentRewardsAsset;
import com.ziggfreed.common.progress.asset.GeneratedBody;
import com.ziggfreed.common.progress.asset.GeneratorCore;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.validation.Finding;
import com.ziggfreed.common.validation.ValidationReport;

/**
 * Holds the loaded achievement content and folds it into an {@link AchievementPool} on demand.
 *
 * <p>The layer is rebuilt WHOLESALE from each load event, so a hot re-import is idempotent, and
 * folding is deferred to {@link #resolveAll}: a consumer loads, then asks once and hands the result
 * to its engine.
 *
 * <pre>{@code
 * AchievementPool pool = AchievementAssetStore.getInstance().resolveAll();
 * engine.setAchievements(pool.achievements());
 * }</pre>
 *
 * <p>The store is process-wide because the ASSETS are: one folder, one set of files, however many
 * games read them. Every reader resolves the WHOLE store, so an achievement is written once and
 * whoever runs progression on this server picks it up. Two readers publishing the same id is
 * settled by rank where the content layers meet, and two FILES landing on one id is reported here,
 * naming both, because in that case one of them simply never exists.
 *
 * <p>Assets arrive already whole: the engine's own asset loading resolved their {@code Parent}
 * chains as the files were read.
 */
public final class AchievementAssetStore {

    /** The store's mod-gate label, which its drop lines carry (a contract the season boot pair parses). */
    public static final String MOD_GATE_STORE = "Achievements";

    private static final AchievementAssetStore INSTANCE = new AchievementAssetStore();

    @Nonnull
    public static AchievementAssetStore getInstance() {
        return INSTANCE;
    }

    /** What a fold produced, and everything worth reporting about it. */
    public record Resolution(@Nonnull AchievementPool pool, @Nonnull List<Finding> issues) {

        public Resolution {
            issues = List.copyOf(issues);
        }
    }

    private final Map<String, AchievementAsset> achievements = new ConcurrentHashMap<>();
    /** The loaded generators ({@link AchievementGeneratorAsset}), by lower-cased id, expanded at every fold. */
    private final Map<String, AchievementGeneratorAsset> generators = new ConcurrentHashMap<>();
    /** What the last {@link #merge} noticed about the layer itself, replayed by every fold. */
    private final List<Finding> layerFindings = new ArrayList<>();
    /**
     * Achievement ids the mod gate refused at load (zc-core {@code ModGates}, through the registrar),
     * lower-cased, each to the missing mod that refused it: a reference to one is absent by design
     * ({@link #modGateRefused}).
     */
    @Nonnull
    private volatile Map<String, String> gatedOut = Map.of();

    private AchievementAssetStore() {
    }

    /**
     * Rebuild the layer from the load handler's gated fold ({@code AssetMergeAdapter.gate}): its layer, and
     * each refused id with the mod that refused it, so a reference to one reads as refused, never as
     * unknown ({@link #modGateRefused}). Idempotent on re-import.
     */
    public synchronized void merge(@Nonnull ModGateFold<AchievementAsset> fold) {
        merge(fold.layer());
        Map<String, String> refused = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : fold.refused().entrySet()) {
            if (e.getKey() != null && !e.getKey().isBlank()) {
                refused.put(e.getKey().trim().toLowerCase(Locale.ROOT), e.getValue());
            }
        }
        gatedOut = Collections.unmodifiableMap(refused);
    }

    /**
     * Did the mod gate keep the achievement {@code achievementId} off this server on purpose (its file gates
     * on a mod this server does not run)? A yearly copy's id ({@code <base>_<year>}) answers for its base.
     * Matched trimmed and case-folded, as achievement ids are.
     *
     * <p>A validator reads such an id as absent by design: a reference to it (a capstone's
     * {@code MetaChildren}, an earned-achievement requirement) reports nothing, while an id nobody
     * authored still reports as unknown. Ask it for an id the pool lacks.
     */
    public boolean modGateRefused(@Nullable String achievementId) {
        if (achievementId == null || achievementId.isBlank()) {
            return false;
        }
        String id = achievementId.trim().toLowerCase(Locale.ROOT);
        if (gatedOut.containsKey(id) || ownerGatedOut.containsKey(id)) {
            return true;
        }
        int cut = id.lastIndexOf('_');
        return cut > 0 && isYear(id.substring(cut + 1))
                && (gatedOut.containsKey(id.substring(0, cut)) || ownerGatedOut.containsKey(id.substring(0, cut)));
    }

    /** The ids the owner's own entries took out whole at the last fold, each to its missing mod (M295). */
    @Nonnull
    private volatile Map<String, String> ownerGatedOut = Map.of();

    /** Is {@code text} a four-digit year, the tail a yearly copy's id carries? */
    private static boolean isYear(@Nonnull String text) {
        if (text.length() != 4) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            if (!Character.isDigit(text.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Rebuild the layer from a load event's decoded assets, refusing nothing. Idempotent on re-import.
     *
     * <p>Each is filed under its OWN id rather than the key the event carries, because a
     * {@code _}-marked folder folds into that id ({@code asset/NestedAssetId}) and the event key is
     * only ever the bare filename. Two files landing on one id is reported rather than silently
     * letting the later one win, since the loser simply never appears.
     */
    public synchronized void merge(@Nonnull Map<String, AchievementAsset> layer) {
        achievements.clear();
        layerFindings.clear();
        gatedOut = Map.of();
        for (Map.Entry<String, AchievementAsset> e : layer.entrySet()) {
            AchievementAsset asset = e.getValue();
            if (e.getKey() == null || asset == null) {
                continue;
            }
            String id = asset.getId() == null || asset.getId().isBlank()
                    ? e.getKey().toLowerCase(Locale.ROOT)
                    : asset.getId().toLowerCase(Locale.ROOT);
            AchievementAsset clash = achievements.put(id, asset);
            if (clash != null) {
                layerFindings.add(Finding.error(AchievementPoolValidator.DOMAIN, "DUPLICATE_ACHIEVEMENT_ID",
                        "two files both resolve to the achievement id '" + id + "' (" + describe(clash)
                                + " and " + describe(asset) + "), so only one of them exists. Rename one, "
                                + "or put them under differently named _-marked folders", id));
            }
        }
    }

    /** Where an asset came from, for a finding that has to tell two files apart. */
    @Nonnull
    private static String describe(@Nonnull AchievementAsset asset) {
        String path = asset.getSourcePath();
        return path == null || path.isBlank() ? "<unknown source>" : path;
    }

    /** Unmodifiable view of the loaded assets, keyed by id. */
    @Nonnull
    public Map<String, AchievementAsset> assets() {
        return Collections.unmodifiableMap(achievements);
    }

    /** Rebuild the generator layer from a load event's decoded generators. Idempotent on re-import. */
    public synchronized void mergeGenerators(@Nonnull Map<String, AchievementGeneratorAsset> layer) {
        generators.clear();
        for (Map.Entry<String, AchievementGeneratorAsset> e : layer.entrySet()) {
            if (e.getKey() != null && e.getValue() != null) {
                generators.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue());
            }
        }
    }

    /** Unmodifiable view of the loaded generators, keyed by lower-cased id. */
    @Nonnull
    public Map<String, AchievementGeneratorAsset> generators() {
        return Collections.unmodifiableMap(generators);
    }

    /** The folded pool, findings logged. */
    @Nonnull
    public AchievementPool resolveAll() {
        Resolution resolution = resolve();
        logIssues(resolution.issues());
        return resolution.pool();
    }

    /**
     * Fold every loaded achievement into one pool, skipping the skeletons that exist only to be
     * inherited from. A file naming an {@code Occurrence} folds as its yearly copies, read through
     * zc-core's occurrence slot ({@code OccurrenceReader}).
     *
     * <p>A skeleton is skipped because it is not a thing anybody can earn: a shared base, or a
     * STENCIL whose id is a pattern a consumer stamps out against its own runtime roster. A
     * consumer that knows how to expand one reads it off {@link #assets()} and expands it there;
     * nothing unearnable ever reaches a pool.
     *
     * <p>A reward row whose own {@code Requires} names a missing mod is absent from what the pool pays
     * ({@code RewardEntryAsset.toSpec}); this fold counts those rows once per file that folds, whatever its
     * yearly copies (a skeleton's only through the files that inherit them), in the store's one row line
     * per missing mod.
     */
    @Nonnull
    public Resolution resolve() {
        Map<String, AchievementAsset> folded = withOwnerWord();
        List<Finding> findings = new ArrayList<>(layerFindings);
        findings.addAll(generatorFindings);
        Resolution resolution = resolve(folded, findings, OccurrenceReader.LIVE, this::modGateRefused);
        ModGates.reportRewardRows(MOD_GATE_STORE, gatedRows(folded));
        List<String> widened = new ArrayList<>();
        for (Map.Entry<String, AchievementAsset> entry : folded.entrySet()) {
            if (entry.getValue() != null && !entry.getValue().isAbstract()) {
                ContentRewardsAsset.collectWidened(entry.getValue().getRewards(), entry.getKey(), widened);
            }
        }
        StoreGates.reportWidened(MOD_GATE_STORE + " reward rows", widened);
        return resolution;
    }

    /**
     * The loaded achievements, over what the generators write ({@link #generated}: a file of a generated id wins), with
     * the server owner's word laid over them ({@link AchievementOwnerLayer}, read afresh at every fold): each entry
     * decoded over the file of its id (a skeleton stays a skeleton, so every file under it that the engine resolves at
     * load keeps what it resolved, while a yearly base's copies follow it), an id only the owner's file holds standing
     * on its own, and an entry gated on a missing mod taking its whole id out (M295), counted in the store's owner drop
     * line. Kept for the owner form's binding ({@link #ownerFold}). The generators' findings are kept for the fold
     * ({@link #generatorFindings}).
     */
    @Nonnull
    private Map<String, AchievementAsset> withOwnerWord() {
        List<Finding> issues = new ArrayList<>();
        Map<String, AchievementAsset> below = new LinkedHashMap<>(generated(issues));
        generatorFindings = List.copyOf(issues);
        below.putAll(achievements);
        Map<String, AchievementAsset> folded = new LinkedHashMap<>(below);
        OwnerLayerReader.Layer<AchievementAsset> owner = OwnerLayerReader.read("achievement",
                AchievementOwnerLayer.file(), AchievementAsset.class, AchievementAsset.CODEC, below::get, gatedOut,
                a -> GateSpec.missingMod(a.getRequires()), "achievement");
        if (owner != null) {
            owner.entries().forEach((id, asset) -> {
                AchievementAsset under = below.get(id);
                if (under != null) {
                    asset.keepSkeletonOf(under);
                }
                folded.put(id, asset);
            });
            folded.keySet().removeAll(owner.gatedOut().keySet());
            ModGates.reportOwnerOverrides(MOD_GATE_STORE, owner.dropped());
        }
        ownerGatedOut = owner == null ? Map.of() : Map.copyOf(owner.gatedOut());
        ownerFold = new OwnerFold(Collections.unmodifiableMap(folded), Collections.unmodifiableMap(below));
        return folded;
    }

    /** Where a generator's axis naming a registered {@code Source} reads its rows; none until the wiring root fills it. */
    @Nullable
    private volatile Supplier<GeneratorCore.AxisValueSource> axisValues;

    /** Fill where a generator's registered axis sources come from (the wiring root, at setup). */
    public void axisValues(@Nullable Supplier<GeneratorCore.AxisValueSource> source) {
        axisValues = source;
    }

    /**
     * What the generators write, in generator id order, by lower-cased id: each body through the shared
     * {@link GeneratorCore}, decoded against its Base out of the loaded files by the codec a hand-written child goes
     * through. A family over a Base the mod gate refused is absent and says nothing; one over a Base nobody ships, an id
     * two generators write, and a body that does not read are WARNINGs on {@code issues}; a generated achievement whose
     * own {@code Requires} names a missing mod is left out, as its file would be. A file of a generated id wins in the
     * fold above ({@link #withOwnerWord}) and is named here as an INFO line.
     */
    @Nonnull
    private Map<String, AchievementAsset> generated(@Nonnull List<Finding> issues) {
        if (generators.isEmpty()) {
            lastGenerated = List.of();
            return Map.of();
        }
        GeneratorCore.AxisValueSource values = null;
        Supplier<GeneratorCore.AxisValueSource> source = axisValues;
        if (source != null) {
            try {
                values = source.get();
            } catch (Throwable t) {
                SafeLog.warn("[achievement] the generator value source could not be read, so a family naming one "
                        + "writes nothing this fold", t);
            }
        }
        List<String> ids = new ArrayList<>(generators.keySet());
        Collections.sort(ids);
        Map<String, AchievementAsset> out = new LinkedHashMap<>();
        for (String generatorId : ids) {
            AchievementGeneratorAsset generator = generators.get(generatorId);
            if (generator == null) {
                continue;
            }
            GeneratorCore.Expansion expansion = GeneratorCore.expand(generator, AchievementPoolValidator.DOMAIN,
                    "achievement", values);
            issues.addAll(expansion.issues());
            for (GeneratedBody body : expansion.bodies()) {
                String baseId = body.baseId().toLowerCase(Locale.ROOT);
                AchievementAsset base = achievements.get(baseId);
                if (base == null && gatedOut.containsKey(baseId)) {
                    continue; // the base belongs to a mod this server lacks, so the family is absent on purpose
                }
                if (base == null) {
                    issues.add(Finding.warning(AchievementPoolValidator.DOMAIN, "UNKNOWN_GENERATOR_BASE",
                            "achievement generator '" + generatorId + "' writes '" + body.id() + "' under the Base '"
                                    + body.baseId() + "', which no loaded achievement file is, so it is not written",
                            generatorId));
                    continue;
                }
                if (out.containsKey(body.id())) {
                    issues.add(Finding.warning(AchievementPoolValidator.DOMAIN, "GENERATED_ID_TAKEN",
                            "achievement generator '" + generatorId + "' writes '" + body.id() + "', which an "
                                    + "earlier generator already wrote, so only the first one exists; widen IdPattern",
                            generatorId));
                    continue;
                }
                if (achievements.containsKey(body.id())) {
                    issues.add(Finding.info(AchievementPoolValidator.DOMAIN, "GENERATED_ID_SHADOWED",
                            "achievement '" + body.id() + "' is written by a generator and by its own file, which "
                                    + "replaces the generated one", body.id()));
                    continue;
                }
                AchievementAsset decoded = decodeGenerated(body, base, generatorId, issues);
                if (decoded == null || GateSpec.missingMod(decoded.getRequires()) != null) {
                    continue; // gated on an absent mod, a generated achievement is not here, as its file would not be
                }
                out.put(body.id(), decoded);
            }
        }
        List<String> written = new ArrayList<>(out.keySet());
        if (!written.equals(lastGenerated)) {
            lastGenerated = List.copyOf(written);
            SafeLog.info("[achievement] " + generators.size() + " achievement generator(s) wrote " + written.size()
                    + " achievement(s)" + (written.isEmpty() ? "" : " (" + String.join(", ", written) + ")"));
        }
        return out;
    }

    /** The ids the generators wrote at the last fold, so a fold that writes the same family says nothing again. */
    @Nonnull
    private volatile List<String> lastGenerated = List.of();

    /**
     * The ids, lower-cased, the generators wrote at the last fold: a family that is written again whenever its rows
     * move, with no asset load, so a consumer that copies the pool into a model of its own leaves these to this store.
     */
    @Nonnull
    public Set<String> generatedIds() {
        return Set.copyOf(lastGenerated);
    }

    /** What the generators' expansion found at the last fold, which that fold reports with its own findings. */
    @Nonnull
    private volatile List<Finding> generatorFindings = List.of();

    /** One generated body decoded against {@code base} as a hand-written child is, or null (reported). */
    @Nullable
    private static AchievementAsset decodeGenerated(@Nonnull GeneratedBody body, @Nonnull AchievementAsset base,
            @Nonnull String generatorId, @Nonnull List<Finding> issues) {
        try {
            AssetExtraInfo.Data data = new AssetExtraInfo.Data(AchievementAsset.class, body.id(), body.baseId());
            AchievementAsset decoded = AchievementAsset.CODEC.decodeAndInheritJsonAsset(
                    RawJsonReader.fromJsonString(body.body().toString()), base, new AssetExtraInfo<>(data));
            if (decoded == null) {
                issues.add(Finding.warning(AchievementPoolValidator.DOMAIN, "GENERATED_ACHIEVEMENT_UNREADABLE",
                        "achievement generator '" + generatorId + "' wrote '" + body.id() + "', which reads as no "
                                + "achievement; check its Child against the achievement schema", generatorId));
            }
            return decoded;
        } catch (Exception e) {
            issues.add(Finding.warning(AchievementPoolValidator.DOMAIN, "GENERATED_ACHIEVEMENT_UNREADABLE",
                    "achievement generator '" + generatorId + "' wrote '" + body.id() + "', which does not read as an "
                            + "achievement: " + e.getMessage(), generatorId));
            return null;
        }
    }

    /**
     * The last fold's achievements as files, by lower-cased id (skeletons and yearly bases included, never a minted
     * copy): with the server owner's word ({@code inForce}) and without it ({@code below}).
     */
    record OwnerFold(@Nonnull Map<String, AchievementAsset> inForce, @Nonnull Map<String, AchievementAsset> below) {

        static final OwnerFold EMPTY = new OwnerFold(Map.of(), Map.of());
    }

    @Nonnull
    private volatile OwnerFold ownerFold = OwnerFold.EMPTY;

    /** The last fold's achievement files with and without the owner's word; before any fold, the loaded files alone. */
    @Nonnull
    OwnerFold ownerFold() {
        OwnerFold held = ownerFold;
        if (held == OwnerFold.EMPTY && !achievements.isEmpty()) {
            Map<String, AchievementAsset> loaded = Collections.unmodifiableMap(new LinkedHashMap<>(achievements));
            return new OwnerFold(loaded, loaded);
        }
        return held;
    }

    /** One entry per reward row the mod gate leaves out of the files that fold, naming its missing mod. */
    @Nonnull
    private static List<String> gatedRows(@Nonnull Map<String, AchievementAsset> assets) {
        List<String> out = new ArrayList<>();
        for (AchievementAsset asset : assets.values()) {
            if (asset != null && !asset.isAbstract()) {
                ContentRewardsAsset.collectMissingMods(asset.getRewards(), out);
            }
        }
        return out;
    }

    /**
     * Fold {@code assets} into one pool: every ordinary file as itself, every file naming an
     * {@code Occurrence} as one copy per year ({@link OccurrenceMinting}), and no skeleton at all.
     * Pure over its arguments, so the whole fold is pinned with no store and no calendar behind it.
     */
    @Nonnull
    static Resolution resolve(@Nonnull Map<String, AchievementAsset> assets,
            @Nonnull List<Finding> layerFindings, @Nonnull OccurrenceReader calendar) {
        return resolve(assets, layerFindings, calendar, id -> false);
    }

    /**
     * {@link #resolve(Map, List, OccurrenceReader)}, with {@code gateRefused} naming the ids the mod gate kept
     * out: a {@code Parent} naming one is absent by design, so no finding names it.
     */
    @Nonnull
    static Resolution resolve(@Nonnull Map<String, AchievementAsset> assets,
            @Nonnull List<Finding> layerFindings, @Nonnull OccurrenceReader calendar,
            @Nonnull Predicate<String> gateRefused) {
        List<Finding> issues = new ArrayList<>(layerFindings);
        Map<String, AchievementDefinition> out = new LinkedHashMap<>();

        Map<String, AchievementAsset.MetaSelector> selectors = new LinkedHashMap<>();
        List<String> ids = new ArrayList<>(assets.keySet());
        Collections.sort(ids);
        for (String id : ids) {
            AchievementAsset asset = assets.get(id);
            if (asset == null) {
                continue;
            }
            reportUnknownParent(asset, id, assets, gateRefused, issues);
            if (asset.isAbstract()) {
                continue;
            }
            AchievementAsset.MetaSelector selector = asset.getMetaSelector();
            AchievementAsset.Occurrence occurrence = asset.getOccurrence();
            if (occurrence == null) {
                out.put(id, asset.toDefinition());
                if (selector != null) {
                    selectors.put(id, selector);
                }
                continue;
            }
            for (AchievementDefinition copy
                    : OccurrenceMinting.mintAll(asset, id, occurrence, assets, calendar, issues)) {
                out.put(copy.id(), copy);
                if (selector != null) {
                    selectors.put(copy.id(), selector);
                }
            }
        }
        MetaSelection.apply(out, selectors, calendar, issues);
        return new Resolution(new AchievementPool(out), issues);
    }

    /**
     * Report a file naming a {@code Parent} nothing in the folded layer carries. It is a WARNING rather
     * than an error because the parent may be shipped by a pack a given server does not install; the
     * effect is that the file inherited nothing, which is worth saying out loud either way. A parent the
     * mod gate refused is absent by design and named nowhere.
     */
    private static void reportUnknownParent(@Nonnull AchievementAsset asset, @Nonnull String id,
            @Nonnull Map<String, AchievementAsset> assets, @Nonnull Predicate<String> gateRefused,
            @Nonnull List<Finding> issues) {
        String parentId = asset.getParentId();
        if (parentId != null && !assets.containsKey(parentId) && !gateRefused.test(parentId)) {
            issues.add(Finding.warning(AchievementPoolValidator.DOMAIN, "UNKNOWN_PARENT",
                    "Parent names '" + parentId + "', which no loaded file provides, so this inherited "
                            + "nothing and carries only what it authored itself", id));
        }
    }

    /** Log a fold's findings: an error as a warning line, anything else at info. */
    public static void logIssues(@Nonnull List<Finding> issues) {
        ValidationReport.logAll("[achievement] achievement content", issues, SafeLog::warn, SafeLog::info);
    }
}
