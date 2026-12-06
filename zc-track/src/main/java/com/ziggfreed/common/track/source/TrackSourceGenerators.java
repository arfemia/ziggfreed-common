package com.ziggfreed.common.track.source;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonPrimitive;
import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.progress.asset.GeneratedBody;
import com.ziggfreed.common.progress.asset.GeneratorCore;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.validation.Finding;

/**
 * Turns the {@link TrackSourceGeneratorAsset}s into the sources they write (pure but for the decode): each generated
 * body through zc-progression's {@link GeneratorCore} (the one substitution contract), then decoded against its own
 * {@code Base}, a hand-written source, by the very codec a hand-written child goes through, so a generated source is
 * indistinguishable from an authored one. {@link TrackSourceConfig} folds the result under the hand-written files: a
 * file of a generated id replaces it.
 *
 * <p>A body over a {@code Base} the mod gate refused is absent on purpose and says nothing; one over a Base nobody
 * ships ({@link #UNKNOWN_SOURCE_BASE}), a second generator writing an id already written ({@link #GENERATED_SOURCE_TAKEN})
 * and a body that does not decode ({@link #GENERATED_SOURCE_UNREADABLE}) are WARNINGs, the core's own findings beside
 * them. A generated source whose own {@code Requires} names a mod this server lacks is left out and kept among the
 * store's refusals, so an owner entry on it goes with it (the store's drop line counts files alone); one a
 * hand-written file replaces is an INFO line ({@link #GENERATED_SOURCE_SHADOWED}, written by the config's fold).
 */
public final class TrackSourceGenerators {

    /** The audit domain the findings are filed under (the track audit's). */
    static final String DOMAIN = "track";

    /** What one generated source is called in a finding written for the author. */
    private static final String NOUN = "track source";

    public static final String UNKNOWN_SOURCE_BASE = "UNKNOWN_SOURCE_BASE";
    public static final String GENERATED_SOURCE_TAKEN = "GENERATED_SOURCE_TAKEN";
    public static final String GENERATED_SOURCE_UNREADABLE = "GENERATED_SOURCE_UNREADABLE";
    public static final String GENERATED_SOURCE_SHADOWED = "GENERATED_SOURCE_SHADOWED";

    /**
     * What the generators wrote: the sources by lower-cased id, the ids the mod gate refused (to the missing mod), and
     * what the expansion found wrong.
     */
    public record Expansion(@Nonnull Map<String, TrackSourceAsset> sources, @Nonnull Map<String, String> refused,
                            @Nonnull List<Finding> issues) {

        public static final Expansion EMPTY = new Expansion(Map.of(), Map.of(), List.of());

        public Expansion {
            sources = Collections.unmodifiableMap(new LinkedHashMap<>(sources));
            refused = Collections.unmodifiableMap(new LinkedHashMap<>(refused));
            issues = List.copyOf(issues);
        }
    }

    private TrackSourceGenerators() {
    }

    /**
     * The INFO line for a generated source a hand-written file of the same id replaces: an intended replacement shows
     * in the audit, and an accidental one can be caught there.
     */
    @Nonnull
    public static Finding shadowed(@Nonnull String id) {
        return Finding.info(DOMAIN, GENERATED_SOURCE_SHADOWED, "track source '" + id + "' is written by a source "
                + "generator and by its own file, which replaces the generated source", id);
    }

    /**
     * Expand {@code generators}, in id order, over the hand-written sources {@code authored} (by lower-cased id: each
     * body's Base is one of them), the rows source read off the loaded rows.
     *
     * @param refusedBases the ids the mod gate refused among the hand-written sources: a family over one says nothing
     * @param values       where an axis naming a {@code Source} reads its rows; null for none registered
     */
    @Nonnull
    public static Expansion expand(@Nonnull Map<String, TrackSourceAsset> authored, @Nonnull Set<String> refusedBases,
            @Nonnull Collection<TrackSourceGeneratorAsset> generators, @Nullable GeneratorCore.AxisValueSource values) {
        return expand(authored, refusedBases, generators, values, null);
    }

    /**
     * {@link #expand(Map, Set, Collection, GeneratorCore.AxisValueSource)}, the rows source's sets read through
     * {@code rows} ({@link GeneratorCore}'s overload taking a set's rows): what a consumer reading its own shipped
     * files before or without the stores expands with, the same walk, decode and findings. Null reads the loaded rows.
     */
    @Nonnull
    public static Expansion expand(@Nonnull Map<String, TrackSourceAsset> authored, @Nonnull Set<String> refusedBases,
            @Nonnull Collection<TrackSourceGeneratorAsset> generators, @Nullable GeneratorCore.AxisValueSource values,
            @Nullable Function<String, List<Map<String, JsonPrimitive>>> rows) {
        if (generators.isEmpty()) {
            return Expansion.EMPTY;
        }
        List<TrackSourceGeneratorAsset> sorted = new ArrayList<>();
        for (TrackSourceGeneratorAsset generator : generators) {
            if (generator != null && generator.getId() != null) {
                sorted.add(generator);
            }
        }
        sorted.sort(Comparator.comparing(TrackSourceGeneratorAsset::generatorId));
        Map<String, TrackSourceAsset> byLowerId = new LinkedHashMap<>();
        authored.forEach((id, source) -> {
            if (id != null && source != null) {
                byLowerId.put(id.toLowerCase(Locale.ROOT), source);
            }
        });
        Map<String, TrackSourceAsset> sources = new LinkedHashMap<>();
        Map<String, String> refused = new LinkedHashMap<>();
        List<Finding> issues = new ArrayList<>();
        for (TrackSourceGeneratorAsset generator : sorted) {
            String generatorId = generator.generatorId();
            GeneratorCore.Expansion expansion = GeneratorCore.expand(generator, DOMAIN, NOUN, values, rows);
            issues.addAll(expansion.issues());
            for (GeneratedBody body : expansion.bodies()) {
                String baseId = body.baseId().toLowerCase(Locale.ROOT);
                TrackSourceAsset base = byLowerId.get(baseId);
                if (base == null && refusedBases.contains(baseId)) {
                    continue; // the base belongs to a mod this server lacks, so the family is absent on purpose
                }
                if (base == null) {
                    issues.add(Finding.warning(DOMAIN, UNKNOWN_SOURCE_BASE, "track source generator '" + generatorId
                            + "' writes '" + body.id() + "' under the Base '" + body.baseId() + "', which no loaded "
                            + "TrackSources file is, so that source is not written", generatorId));
                    continue;
                }
                if (sources.containsKey(body.id()) || refused.containsKey(body.id())) {
                    issues.add(Finding.warning(DOMAIN, GENERATED_SOURCE_TAKEN, "track source generator '"
                            + generatorId + "' writes '" + body.id() + "', which an earlier generator already "
                            + "wrote, so only the first one exists; widen IdPattern", generatorId));
                    continue;
                }
                TrackSourceAsset decoded = decode(body, base, generatorId, issues);
                if (decoded == null) {
                    continue;
                }
                if (!GateSpec.passesModGate(decoded.requires())) {
                    refused.put(body.id(), GateSpec.missingMod(decoded.requires()));
                    continue;
                }
                sources.put(body.id(), decoded);
            }
        }
        return new Expansion(sources, refused, issues);
    }

    /**
     * One generated body decoded against {@code base} through the same codec path the asset store takes for a
     * hand-written child (its Parent the body's Base), or null (reported) when it does not read.
     */
    @Nullable
    private static TrackSourceAsset decode(@Nonnull GeneratedBody body, @Nonnull TrackSourceAsset base,
            @Nonnull String generatorId, @Nonnull List<Finding> issues) {
        try {
            AssetExtraInfo.Data data = new AssetExtraInfo.Data(TrackSourceAsset.class, body.id(), body.baseId());
            TrackSourceAsset decoded = TrackSourceAsset.CODEC.decodeAndInheritJsonAsset(
                    RawJsonReader.fromJsonString(body.body().toString()), base, new AssetExtraInfo<>(data));
            if (decoded == null) {
                issues.add(Finding.warning(DOMAIN, GENERATED_SOURCE_UNREADABLE, "track source generator '"
                        + generatorId + "' wrote '" + body.id() + "', which reads as no source; check its Child "
                        + "against the track source schema", generatorId));
            }
            return decoded;
        } catch (Exception e) {
            issues.add(Finding.warning(DOMAIN, GENERATED_SOURCE_UNREADABLE, "track source generator '" + generatorId
                    + "' wrote '" + body.id() + "', which does not read as a source: " + e.getMessage(),
                    generatorId));
            return null;
        }
    }
}
