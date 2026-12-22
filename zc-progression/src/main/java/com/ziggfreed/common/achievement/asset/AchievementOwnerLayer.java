package com.ziggfreed.common.achievement.asset;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.OwnerEntryStore;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The server owner's word on achievements, at {@code mods/ziggfreedcommon/achievements.json}: a map from an achievement
 * id to the leaves that achievement should read differently, decoded against the file of that id through the same
 * codec, so one leaf keeps the rest (a criterion retuned by its key keeps the others, as under {@code Parent}); an id
 * no pack ships stands on its own as an achievement of the owner's own.
 *
 * <pre>{@code
 * { "Your_Slayer": { "Criteria": { "Kills": { "Amount": 250 } } },   // a longer road
 *   "Your_Feat":   { "Enabled": false } }                            // or out of circulation
 * }</pre>
 *
 * <p>Read afresh at every fold ({@link AchievementAssetStore#resolve}), so a yearly base's copies follow an entry on
 * the base; an entry follows the mod gate as an achievement file does. The owner form's binding ({@link #binding})
 * lists and shows the last fold through this store, and its write is read by publishing the catalogue again (the
 * caller's {@code reload}). Its criteria read as words ({@value #CRITERIA_LIST}, {@code key=amount}), and each
 * criterion's leaves at {@code Criteria.<key without underscores or hyphens>.<leaf>} for a form that names one.
 */
@Internal
public final class AchievementOwnerLayer implements OwnerEntryStore<AchievementAsset> {

    /** The owner file. */
    public static final String FILE = "achievements.json";

    /** The owner file's id as an owner form names it (zc-core's {@code OwnerFileBindings}): its path under {@code mods/}. */
    public static final String BINDING = "ziggfreedcommon/" + FILE;

    /** The list of words a form reads an achievement's criteria amounts as. */
    public static final String CRITERIA_LIST = "CriteriaList";

    private static final AchievementOwnerLayer INSTANCE = new AchievementOwnerLayer();

    @Nonnull
    private static volatile Path directory = OwnerFiles.DIRECTORY;

    private AchievementOwnerLayer() {
    }

    @Nonnull
    public static AchievementOwnerLayer getInstance() {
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
     * The owner file's binding, edited one achievement at a time; {@code reload} publishes the catalogue again after a
     * write (the shared runtime's republish).
     */
    @Nonnull
    public static OwnerFileBinding binding(@Nonnull Runnable reload) {
        return OwnerFileBinding.keyedStore(BINDING, AchievementOwnerLayer::file, INSTANCE, AchievementAsset.CODEC,
                reload, List.of(OwnerLifts.mapWords(CRITERIA_LIST, "Criteria", "Amount"),
                        OwnerLifts.respelled("Criteria", List::of)));
    }

    /**
     * Every achievement in force but a skeleton: an {@code Abstract} file only others inherit from, which the engine
     * resolves its children against at load, so no owner entry on it reaches them.
     */
    @Override
    @Nonnull
    public Map<String, AchievementAsset> all() {
        Map<String, AchievementAsset> out = new LinkedHashMap<>();
        AchievementAssetStore.getInstance().ownerFold().inForce().forEach((id, achievement) -> {
            if (achievement != null && !achievement.isAbstract()) {
                out.put(id, achievement);
            }
        });
        return out;
    }

    @Override
    @Nullable
    public AchievementAsset resolve(@Nonnull String id) {
        return AchievementAssetStore.getInstance().ownerFold().inForce().get(id.trim().toLowerCase(Locale.ROOT));
    }

    @Override
    @Nullable
    public AchievementAsset resolveBelowOwner(@Nonnull String id) {
        return AchievementAssetStore.getInstance().ownerFold().below().get(id.trim().toLowerCase(Locale.ROOT));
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
