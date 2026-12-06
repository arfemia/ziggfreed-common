package com.ziggfreed.common.achievement.asset;

import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.ziggfreed.common.achievement.Achievement;
import com.ziggfreed.common.progress.ContentText;
import com.ziggfreed.common.progress.ConventionKeys;
import com.ziggfreed.common.progress.ObjectiveComposer;
import com.ziggfreed.common.progress.ObjectiveDef;
import com.ziggfreed.common.progress.asset.ContentListingAsset.ChainMembership;
import com.ziggfreed.common.progress.asset.ContentMeta;
import com.ziggfreed.common.progress.gate.GateSpec;

/**
 * A folded achievement: the {@link Achievement} the engine runs, plus everything an authoring layer
 * carries that the engine deliberately has no opinion about - what the player reads, where it is
 * listed, what illustrates it, and what has to be true before it can progress.
 *
 * <p>Splitting it this way is what keeps the engine free of presentation and free of any gate
 * vocabulary: it is handed {@link #achievement()} and nothing else, while a consumer's UI reads the
 * keys here and the shared {@code RequiresGates} reads {@link #requires()}.
 *
 * @param id               the achievement id, lower-cased (the asset filename, folders folded in)
 * @param achievement      the engine's runnable definition
 * @param titleKey         localization key for the name, or null
 * @param flavorKey        localization key for the description, or null
 * @param displayName      a plain fallback name for one whose key is not written yet, or null
 * @param titleArgs        what fills the title key's numbered slots, in order
 * @param flavorArgs       what fills the flavor key's numbered slots, in order
 * @param category         free grouping label, or null
 * @param subcategory      a second level of grouping inside the category, or null
 * @param sortOrder        lower sorts first within a category
 * @param chains           the ladders this is a rung of, in authored order; the first is primary
 * @param icon             an item id to illustrate it with, or null
 * @param requires         what must be true first; never null, {@link GateSpec#OPEN} when open
 * @param criterionTextKeys criterion id to its localization key, for the ones that carry one
 * @param meta             per-namespace extra facts, verbatim; see {@link ContentMeta}
 */
public record AchievementDefinition(@Nonnull String id, @Nonnull Achievement achievement,
                                    @Nullable String titleKey, @Nullable String flavorKey,
                                    @Nullable String displayName,
                                    @Nonnull List<String> titleArgs, @Nonnull List<String> flavorArgs,
                                    @Nullable String category,
                                    @Nullable String subcategory, int sortOrder,
                                    @Nonnull List<ChainMembership> chains, @Nullable String icon,
                                    @Nonnull GateSpec requires,
                                    @Nonnull Map<String, String> criterionTextKeys,
                                    @Nonnull Map<String, JsonElement> meta) {

    public AchievementDefinition {
        titleArgs = List.copyOf(titleArgs);
        flavorArgs = List.copyOf(flavorArgs);
        chains = List.copyOf(chains);
        criterionTextKeys = Map.copyOf(criterionTextKeys);
        meta = Map.copyOf(meta);
        // The engine object carries what the SHARED parts need to answer for this achievement
        // without ever seeing this record: one gate reads the requirement block off it, one text
        // source reads the words, and a feedback moment paints the picture. Stamped at the one place
        // every folded definition passes through.
        achievement = achievement.withAuthoring(requires,
                textOf(achievement, titleKey, flavorKey, displayName, titleArgs, flavorArgs,
                        criterionTextKeys),
                achievement.serverFirst(), icon);
        // The LISTING facts ride the runtime object too, so a shared browsing surface can group,
        // sort and collapse a merged catalogue without a per-consumer definition lookup.
        achievement = achievement.withListing(category, subcategory, sortOrder, chains);
    }

    /** The words this achievement carries, as the shared runtime object holds them. */
    @Nonnull
    private static ContentText textOf(@Nonnull Achievement achievement, @Nullable String titleKey,
            @Nullable String flavorKey, @Nullable String displayName,
            @Nonnull List<String> titleArgs, @Nonnull List<String> flavorArgs,
            @Nonnull Map<String, String> criterionTextKeys) {
        long amount = achievement.criteria().isEmpty() ? 0L : achievement.criteria().get(0).amount();
        // The convention rungs: a file that writes no key is still named, every yearly copy by its base.
        String conventionId = conventionId(achievement);
        ContentText.Builder text = ContentText.builder()
                .titleKey(titleKey)
                // A yearly copy may be named for its own year, by its own id's line, once a pack ships it.
                .titleOwnKey(achievement.occurrence() == null ? null
                        : ConventionKeys.achievementTitle(achievement.id()))
                .titleConventionKey(ConventionKeys.achievementTitle(conventionId))
                .displayName(displayName)
                .titleArgsLater(ContentText.lazyArgs(titleArgs, amount))
                .flavorKey(flavorKey)
                .flavorConventionKey(ConventionKeys.achievementDescription(conventionId))
                .flavorArgsLater(ContentText.lazyArgs(flavorArgs, amount));
        // A criterion is addressed by its authored KEY, which is the id the engine gives it and
        // therefore the id a surface asks about.
        for (Map.Entry<String, String> entry : criterionTextKeys.entrySet()) {
            text.objectiveKey(entry.getKey(), entry.getValue());
        }
        // EVERY criterion also carries a composed line, stamped LAZILY for the same reason the
        // quest fold stamps one: a consumer's composer is installed during its startup, possibly
        // after this fold, and the neutral sentence family answers where nothing richer is. The
        // authored key stays above as the fallback rung and is handed to the composer, so an
        // author's own line resolves WITH its arguments.
        for (ObjectiveDef criterion : achievement.criteria()) {
            String authoredKey = criterionTextKeys.get(criterion.id());
            text.objectiveLine(criterion.id(), () -> ObjectiveComposer.line(criterion, authoredKey));
        }
        return text.build();
    }

    /**
     * The id an achievement's convention keys are built from: a yearly copy's BASE id, so one line
     * names every year's copy, else the achievement's own id.
     */
    @Nonnull
    public static String conventionId(@Nonnull Achievement achievement) {
        Achievement.Occurrence occurrence = achievement.occurrence();
        return occurrence != null ? occurrence.baseId() : achievement.id();
    }

    /**
     * The block one namespace authored under {@code Meta}, exactly as written, or null when this
     * achievement carries none for it.
     */
    @Nullable
    public JsonElement meta(@Nonnull String namespace) {
        return ContentMeta.block(meta, namespace);
    }

    /** The localization key for one criterion's line, by its id, or null when it authored none. */
    @Nullable
    public String criterionTextKey(@Nonnull String criterionId) {
        return criterionTextKeys.get(criterionId);
    }

    /**
     * This definition standing on {@code children} instead, everything else unchanged: for a fold
     * that works out a capstone's children once the whole pool is folded. The compact constructor
     * re-stamps the runtime object's authoring and listing facts exactly as it did the first time.
     */
    @Nonnull
    public AchievementDefinition withMetaChildren(@Nonnull List<String> children) {
        return new AchievementDefinition(id, achievement.withMetaChildren(children), titleKey, flavorKey,
                displayName, titleArgs, flavorArgs, category, subcategory, sortOrder, chains, icon,
                requires, criterionTextKeys, meta);
    }

    /**
     * This definition counting {@code groups} instead (see {@link Achievement.MetaGroup}), {@code needs}
     * of them earned (null: every counted group), everything else unchanged; its meta children become
     * the groups' union. The compact constructor re-stamps the authoring and listing facts as before.
     */
    @Nonnull
    public AchievementDefinition withMetaGroups(@Nonnull List<Achievement.MetaGroup> groups,
            @Nullable Integer needs) {
        return withMetaGroups(groups, needs, null);
    }

    /**
     * {@link #withMetaGroups(List, Integer)} with a floor under what the groups need, never fewer than
     * {@code atLeast} (null: no floor); see {@link Achievement#metaAtLeast()}.
     */
    @Nonnull
    public AchievementDefinition withMetaGroups(@Nonnull List<Achievement.MetaGroup> groups,
            @Nullable Integer needs, @Nullable Integer atLeast) {
        return new AchievementDefinition(id, achievement.withMetaGroups(groups, needs, atLeast), titleKey,
                flavorKey, displayName, titleArgs, flavorArgs, category, subcategory, sortOrder, chains, icon,
                requires, criterionTextKeys, meta);
    }
}
