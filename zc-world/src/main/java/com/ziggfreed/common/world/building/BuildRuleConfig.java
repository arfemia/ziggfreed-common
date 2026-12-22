package com.ziggfreed.common.world.building;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nonnull;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The {@code defaults < pack < owner} fold of every {@link BuildRuleAsset}, and the live rules in the order they are
 * weighed (highest {@code Priority} first, then id), rebuilt on the first read after any layer merges. Files may gate
 * on a mod through their top-level {@code Requires} (its plain mod presence decided at the fold, the rest asked of the
 * player). The owner layer is {@code mods/ziggfreedcommon/}{@value #OWNER_FILE}, which the Building Rules screen on
 * {@code /zigadmin} writes ({@link #BINDING}).
 */
@Internal
public final class BuildRuleConfig extends AbstractKeyedAssetConfig<BuildRuleAsset> {

    /** The store's mod-gate label, which its drop lines carry. */
    public static final String MOD_GATE_STORE = "BuildRules";

    /** The owner file over the rule files. */
    public static final String OWNER_FILE = "build-rules.json";

    /** The file's id as an owner form names it: its path under {@code mods/}. */
    public static final String BINDING = "ziggfreedcommon/" + OWNER_FILE;

    private static final BuildRuleConfig INSTANCE = new BuildRuleConfig();

    @Nonnull
    private static volatile Path directory = OwnerFiles.DIRECTORY;

    private volatile List<BuildRuleAsset> ordered;
    private volatile long generation;

    private BuildRuleConfig() {
        super(MOD_GATE_STORE);
    }

    @Nonnull
    public static BuildRuleConfig getInstance() {
        return INSTANCE;
    }

    /** Point the owner file at another directory (a test, or a consumer with its own data dir). */
    public static void setDirectory(@Nonnull Path dir) {
        directory = dir;
    }

    /** The owner file, for the binding that writes it. */
    @Nonnull
    public static Path file() {
        return directory.resolve(OWNER_FILE);
    }

    /** (Re)read the owner file into the owner layer. From the store's own load event, after the packs. */
    public static void reloadOwner() {
        OwnerLayerReader.apply("build", file(), BuildRuleAsset.class, BuildRuleAsset.CODEC, INSTANCE, "building rule",
                r -> GateSpec.missingMod(r.requires()));
    }

    @Override
    public synchronized void loadDefaults(@Nonnull Map<String, BuildRuleAsset> jarDefaults) {
        super.loadDefaults(jarDefaults);
        invalidate();
    }

    @Override
    public synchronized void mergePackLayer(@Nonnull Map<String, BuildRuleAsset> layer) {
        super.mergePackLayer(layer);
        invalidate();
    }

    @Override
    public synchronized void mergeOwnerLayer(@Nonnull Map<String, BuildRuleAsset> layer) {
        super.mergeOwnerLayer(layer);
        invalidate();
    }

    /** The live rules, highest priority first, then by id lower-cased. Never null. */
    @Nonnull
    public List<BuildRuleAsset> ordered() {
        List<BuildRuleAsset> local = ordered;
        if (local == null) {
            local = order(all());
            ordered = local;
        }
        return local;
    }

    /** Moves on every fold, for a reader caching what a player holds. */
    public long generation() {
        return generation;
    }

    /** The switched-on rules of {@code all} in weighing order. Pure. */
    @Nonnull
    static List<BuildRuleAsset> order(@Nonnull Map<String, BuildRuleAsset> all) {
        List<BuildRuleAsset> out = new ArrayList<>();
        for (BuildRuleAsset rule : all.values()) {
            if (rule != null && rule.isEnabled() && rule.getId() != null) {
                out.add(rule);
            }
        }
        out.sort(Comparator.comparingInt(BuildRuleAsset::priority).reversed()
                .thenComparing(r -> r.getId().toLowerCase(Locale.ROOT)));
        return List.copyOf(out);
    }

    private void invalidate() {
        ordered = null;
        generation++;
    }
}
