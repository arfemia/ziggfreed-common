package com.ziggfreed.common.objectives.bonus;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.asset.ModGateFold;
import com.ziggfreed.common.commerce.fold.CommerceCatalogs;
import com.ziggfreed.common.loot.trigger.BonusRowAsset;
import com.ziggfreed.common.loot.trigger.BonusRowAudit;
import com.ziggfreed.common.loot.trigger.BonusRowConfig;
import com.ziggfreed.common.progress.asset.GeneratedBody;
import com.ziggfreed.common.progress.asset.GeneratorCore;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.validation.Finding;
import com.ziggfreed.common.validation.ValidationReport;

/**
 * Turns the {@link BonusRowGeneratorAsset}s into the bonus rows they write: each generated body through
 * zc-progression's {@link GeneratorCore} (the one substitution contract), then decoded against its own {@code Base}, a
 * hand-written row, by the very codec a hand-written child goes through, so a generated row is indistinguishable from
 * an authored one. {@link BonusRowConfig#writeUnder} folds the result under the row files: a file of a generated id
 * replaces it ({@link #GENERATED_BONUS_ROW_SHADOWED}, an INFO line).
 *
 * <p>A body over a {@code Base} the mod gate refused is absent on purpose and says nothing; one over a Base no row file
 * is ({@link #UNKNOWN_BONUS_ROW_BASE}), a second generator writing an id already written
 * ({@link #GENERATED_BONUS_ROW_TAKEN}) and a body that does not decode ({@link #GENERATED_BONUS_ROW_UNREADABLE}) are
 * WARNINGs beside the core's own findings. A generated row whose own {@code Requires} names a mod this server lacks is
 * refused like a file. The findings are logged when they change, not at every fold.
 */
@Internal
public final class BonusRowGenerators {

    /** What one generated row is called in a finding written for the author. */
    private static final String NOUN = "bonus row";

    public static final String UNKNOWN_BONUS_ROW_BASE = "UNKNOWN_BONUS_ROW_BASE";
    public static final String GENERATED_BONUS_ROW_TAKEN = "GENERATED_BONUS_ROW_TAKEN";
    public static final String GENERATED_BONUS_ROW_UNREADABLE = "GENERATED_BONUS_ROW_UNREADABLE";
    public static final String GENERATED_BONUS_ROW_SHADOWED = "GENERATED_BONUS_ROW_SHADOWED";

    /**
     * What the generators wrote: the rows by lower-cased id, the ids the mod gate refused (to the missing mod), and what
     * the expansion found wrong.
     */
    public record Expansion(@Nonnull Map<String, BonusRowAsset> rows, @Nonnull Map<String, String> refused,
                            @Nonnull List<Finding> issues) {

        public static final Expansion EMPTY = new Expansion(Map.of(), Map.of(), List.of());

        public Expansion {
            rows = Collections.unmodifiableMap(new LinkedHashMap<>(rows));
            refused = Collections.unmodifiableMap(new LinkedHashMap<>(refused));
            issues = List.copyOf(issues);
        }
    }

    /** The generator files, by lower-cased id, as their store last loaded them. */
    @Nonnull
    private static volatile Map<String, BonusRowGeneratorAsset> loaded = Map.of();

    /** The last expansion's ids and findings, so a fold that writes the same family says nothing again. */
    @Nonnull
    private static volatile List<Object> lastSaid = List.of();

    private BonusRowGenerators() {
    }

    /**
     * The generator files as their store loaded them: their rows are written under the row files, now and at every later
     * fold of either. Re-read the rows' owner file after it ({@code BonusRowOwnerLayers.reload}).
     */
    public static void load(@Nonnull Map<String, BonusRowGeneratorAsset> layer) {
        Map<String, BonusRowGeneratorAsset> next = new LinkedHashMap<>();
        layer.forEach((id, generator) -> {
            if (id != null && generator != null) {
                next.put(id.toLowerCase(Locale.ROOT), generator);
            }
        });
        loaded = Collections.unmodifiableMap(next);
        refold();
    }

    /** Write the loaded generators' rows again (a roster's rows moved), the owner file to be re-read after it. */
    public static void refold() {
        BonusRowConfig.getInstance().writeUnder(BonusRowGenerators::written);
    }

    /** What the loaded generators write over the row files {@code files}, its findings logged when they changed. */
    @Nonnull
    private static ModGateFold<BonusRowAsset> written(@Nonnull ModGateFold<BonusRowAsset> files) {
        Expansion expansion = expand(files, loaded.values(), CommerceCatalogs.axisValues());
        List<Object> saying = List.of(List.copyOf(expansion.rows().keySet()), expansion.issues());
        if (!loaded.isEmpty() && !saying.equals(lastSaid)) {
            ValidationReport.logAll("[loot] bonus row generators", expansion.issues(), SafeLog::warn, SafeLog::info);
            SafeLog.info("[loot] " + loaded.size() + " bonus row generator(s) wrote " + expansion.rows().size()
                    + " row(s)" + (expansion.rows().isEmpty() ? "" : " ("
                    + String.join(", ", expansion.rows().keySet()) + ")"));
        }
        lastSaid = saying;
        return new ModGateFold<>(files.store(), expansion.rows(), expansion.refused());
    }

    /**
     * Expand {@code generators}, in id order, over the hand-written rows {@code files} (each body's Base is one of them).
     *
     * @param values where an axis naming a registered {@code Source} reads its rows; null for none
     */
    @Nonnull
    public static Expansion expand(@Nonnull ModGateFold<BonusRowAsset> files,
            @Nonnull Collection<BonusRowGeneratorAsset> generators, @Nullable GeneratorCore.AxisValueSource values) {
        List<BonusRowGeneratorAsset> sorted = new ArrayList<>();
        for (BonusRowGeneratorAsset generator : generators) {
            if (generator != null && generator.getId() != null) {
                sorted.add(generator);
            }
        }
        if (sorted.isEmpty()) {
            return Expansion.EMPTY;
        }
        sorted.sort(Comparator.comparing(BonusRowGeneratorAsset::generatorId));
        Map<String, BonusRowAsset> rows = new LinkedHashMap<>();
        Map<String, String> refused = new LinkedHashMap<>();
        List<Finding> issues = new ArrayList<>();
        for (BonusRowGeneratorAsset generator : sorted) {
            String generatorId = generator.generatorId();
            GeneratorCore.Expansion expansion = GeneratorCore.expand(generator, BonusRowAudit.DOMAIN, NOUN, values);
            issues.addAll(expansion.issues());
            for (GeneratedBody body : expansion.bodies()) {
                String baseId = body.baseId().toLowerCase(Locale.ROOT);
                BonusRowAsset base = files.layer().get(baseId);
                if (base == null && files.refusedIds().contains(baseId)) {
                    continue; // the base belongs to a mod this server lacks, so the family is absent on purpose
                }
                if (base == null) {
                    issues.add(Finding.warning(BonusRowAudit.DOMAIN, UNKNOWN_BONUS_ROW_BASE, "bonus row generator '"
                            + generatorId + "' writes '" + body.id() + "' under the Base '" + body.baseId()
                            + "', which no loaded BonusRows file is, so that row is not written", generatorId));
                    continue;
                }
                if (rows.containsKey(body.id()) || refused.containsKey(body.id())) {
                    issues.add(Finding.warning(BonusRowAudit.DOMAIN, GENERATED_BONUS_ROW_TAKEN, "bonus row generator '"
                            + generatorId + "' writes '" + body.id() + "', which an earlier generator already wrote, "
                            + "so only the first one exists; widen IdPattern", generatorId));
                    continue;
                }
                if (files.layer().containsKey(body.id())) {
                    issues.add(Finding.info(BonusRowAudit.DOMAIN, GENERATED_BONUS_ROW_SHADOWED, "the bonus row '"
                            + body.id() + "' is written by a bonus row generator and by its own file, which replaces "
                            + "the generated row", body.id()));
                    continue;
                }
                BonusRowAsset decoded = decode(body, base, generatorId, issues);
                if (decoded == null) {
                    continue;
                }
                String missing = GateSpec.missingMod(decoded.requires());
                if (missing != null) {
                    refused.put(body.id(), missing);
                    continue;
                }
                rows.put(body.id(), decoded);
            }
        }
        return new Expansion(rows, refused, issues);
    }

    /** One generated body decoded against {@code base} as a hand-written child is, or null (reported). */
    @Nullable
    private static BonusRowAsset decode(@Nonnull GeneratedBody body, @Nonnull BonusRowAsset base,
            @Nonnull String generatorId, @Nonnull List<Finding> issues) {
        try {
            AssetExtraInfo.Data data = new AssetExtraInfo.Data(BonusRowAsset.class, body.id(), body.baseId());
            BonusRowAsset decoded = BonusRowAsset.CODEC.decodeAndInheritJsonAsset(
                    RawJsonReader.fromJsonString(body.body().toString()), base, new AssetExtraInfo<>(data));
            if (decoded == null) {
                issues.add(Finding.warning(BonusRowAudit.DOMAIN, GENERATED_BONUS_ROW_UNREADABLE, "bonus row generator '"
                        + generatorId + "' wrote '" + body.id() + "', which reads as no bonus row; check its Child "
                        + "against the bonus row schema", generatorId));
            }
            return decoded;
        } catch (Exception e) {
            issues.add(Finding.warning(BonusRowAudit.DOMAIN, GENERATED_BONUS_ROW_UNREADABLE, "bonus row generator '"
                    + generatorId + "' wrote '" + body.id() + "', which does not read as a bonus row: "
                    + e.getMessage(), generatorId));
            return null;
        }
    }
}
