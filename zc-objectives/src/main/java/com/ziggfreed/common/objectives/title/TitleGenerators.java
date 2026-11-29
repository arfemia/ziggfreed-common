package com.ziggfreed.common.objectives.title;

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
import com.ziggfreed.common.progress.asset.GeneratedBody;
import com.ziggfreed.common.progress.asset.GeneratorCore;
import com.ziggfreed.common.validation.Finding;

/**
 * Turns the {@link TitleGeneratorAsset}s into the titles they write (pure but for the decode): each generated body
 * through zc-progression's {@link GeneratorCore} (the one substitution contract), then decoded against its own
 * {@code Base}, a hand-written skeleton title, by the very codec a hand-written child goes through, so a generated title
 * is indistinguishable from an authored one. {@link TitleConfig} folds the result under the title files: a file of a
 * generated id replaces it ({@link #GENERATED_TITLE_SHADOWED}, an INFO line).
 *
 * <p>A body over a {@code Base} no title file is ({@link #UNKNOWN_TITLE_BASE}), a second generator writing an id
 * already written ({@link #GENERATED_TITLE_TAKEN}) and a body that does not decode ({@link #GENERATED_TITLE_UNREADABLE})
 * are WARNINGs beside the core's own findings, logged at each fold.
 */
public final class TitleGenerators {

    /** The audit domain the findings are filed under (the title audit's). */
    static final String DOMAIN = "title";

    /** What one generated title is called in a finding written for the author. */
    private static final String NOUN = "title";

    public static final String UNKNOWN_TITLE_BASE = "UNKNOWN_TITLE_BASE";
    public static final String GENERATED_TITLE_TAKEN = "GENERATED_TITLE_TAKEN";
    public static final String GENERATED_TITLE_UNREADABLE = "GENERATED_TITLE_UNREADABLE";
    public static final String GENERATED_TITLE_SHADOWED = "GENERATED_TITLE_SHADOWED";

    /** What the generators wrote: the titles by lower-cased id, and what the expansion found wrong. */
    public record Expansion(@Nonnull Map<String, TitleAsset> titles, @Nonnull List<Finding> issues) {

        public static final Expansion EMPTY = new Expansion(Map.of(), List.of());

        public Expansion {
            titles = Collections.unmodifiableMap(new LinkedHashMap<>(titles));
            issues = List.copyOf(issues);
        }
    }

    private TitleGenerators() {
    }

    /**
     * Expand {@code generators}, in id order, over the title files {@code files} (by id, any case: each body's Base is
     * one of them).
     *
     * @param values where an axis naming a registered {@code Source} reads its rows; null for none
     */
    @Nonnull
    public static Expansion expand(@Nonnull Map<String, TitleAsset> files,
            @Nonnull Collection<TitleGeneratorAsset> generators, @Nullable GeneratorCore.AxisValueSource values) {
        if (generators.isEmpty()) {
            return Expansion.EMPTY;
        }
        List<TitleGeneratorAsset> sorted = new ArrayList<>();
        for (TitleGeneratorAsset generator : generators) {
            if (generator != null && generator.getId() != null) {
                sorted.add(generator);
            }
        }
        sorted.sort(Comparator.comparing(TitleGeneratorAsset::generatorId));
        Map<String, TitleAsset> byLowerId = new LinkedHashMap<>();
        files.forEach((id, title) -> {
            if (id != null && title != null) {
                byLowerId.put(id.toLowerCase(Locale.ROOT), title);
            }
        });
        Map<String, TitleAsset> titles = new LinkedHashMap<>();
        List<Finding> issues = new ArrayList<>();
        for (TitleGeneratorAsset generator : sorted) {
            String generatorId = generator.generatorId();
            GeneratorCore.Expansion expansion = GeneratorCore.expand(generator, DOMAIN, NOUN, values);
            issues.addAll(expansion.issues());
            for (GeneratedBody body : expansion.bodies()) {
                TitleAsset base = byLowerId.get(body.baseId().toLowerCase(Locale.ROOT));
                if (base == null) {
                    issues.add(Finding.warning(DOMAIN, UNKNOWN_TITLE_BASE, "title generator '" + generatorId
                            + "' writes '" + body.id() + "' under the Base '" + body.baseId() + "', which no loaded "
                            + "Titles file is, so that title is not written", generatorId));
                    continue;
                }
                if (titles.containsKey(body.id())) {
                    issues.add(Finding.warning(DOMAIN, GENERATED_TITLE_TAKEN, "title generator '" + generatorId
                            + "' writes '" + body.id() + "', which an earlier generator already wrote, so only the "
                            + "first one exists; widen IdPattern", generatorId));
                    continue;
                }
                if (byLowerId.containsKey(body.id())) {
                    issues.add(Finding.info(DOMAIN, GENERATED_TITLE_SHADOWED, "the title '" + body.id() + "' is "
                            + "written by a title generator and by its own file, which replaces the generated title",
                            body.id()));
                    continue;
                }
                TitleAsset decoded = decode(body, base, generatorId, issues);
                if (decoded != null && !decoded.isAbstract()) {
                    titles.put(body.id(), decoded);
                }
            }
        }
        return new Expansion(titles, issues);
    }

    /** One generated body decoded against {@code base} as a hand-written child is, or null (reported). */
    @Nullable
    private static TitleAsset decode(@Nonnull GeneratedBody body, @Nonnull TitleAsset base,
            @Nonnull String generatorId, @Nonnull List<Finding> issues) {
        try {
            AssetExtraInfo.Data data = new AssetExtraInfo.Data(TitleAsset.class, body.id(), body.baseId());
            TitleAsset decoded = TitleAsset.CODEC.decodeAndInheritJsonAsset(
                    RawJsonReader.fromJsonString(body.body().toString()), base, new AssetExtraInfo<>(data));
            if (decoded == null) {
                issues.add(Finding.warning(DOMAIN, GENERATED_TITLE_UNREADABLE, "title generator '" + generatorId
                        + "' wrote '" + body.id() + "', which reads as no title; check its Child against the title "
                        + "schema", generatorId));
            }
            return decoded;
        } catch (Exception e) {
            issues.add(Finding.warning(DOMAIN, GENERATED_TITLE_UNREADABLE, "title generator '" + generatorId
                    + "' wrote '" + body.id() + "', which does not read as a title: " + e.getMessage(), generatorId));
            return null;
        }
    }
}
