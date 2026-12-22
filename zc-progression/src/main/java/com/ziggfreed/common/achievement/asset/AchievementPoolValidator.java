package com.ziggfreed.common.achievement.asset;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.achievement.Achievement;
import com.ziggfreed.common.achievement.AchievementEngine;
import com.ziggfreed.common.achievement.AchievementProgressStore;
import com.ziggfreed.common.factor.FactorCondition;
import com.ziggfreed.common.loot.reward.CollectingRewardKind;
import com.ziggfreed.common.loot.reward.RewardKindRegistry;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.progress.ConventionKeys;
import com.ziggfreed.common.progress.LocationTarget;
import com.ziggfreed.common.progress.ObjectiveDef;
import com.ziggfreed.common.progress.ObjectiveKindRegistry;
import com.ziggfreed.common.progress.ObjectiveWhile;
import com.ziggfreed.common.progress.asset.ContentListingAsset;
import com.ziggfreed.common.progress.gate.GateClause;
import com.ziggfreed.common.progress.gate.GateEvaluator;
import com.ziggfreed.common.progress.gate.GateKindRegistry;
import com.ziggfreed.common.progress.gate.GateRuntime;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.GateValidator;
import com.ziggfreed.common.validation.Finding;

/**
 * Audits folded achievement content for the mistakes that produce NO error at runtime: a criterion
 * listening for a moment nothing ever fires, a reward nothing pays out, a capstone over an
 * achievement nobody authored, an id the progress format cannot store. Every one of them ships as
 * something that quietly cannot be earned, which is far harder to chase than a finding at load.
 *
 * <p>Findings are shared {@link Finding} values, so a consumer maps them into its own report
 * alongside every other validator's. Pair them with the findings
 * {@link AchievementAssetStore#resolve} returns; together they cover the whole load.
 *
 * <p><b>An unknown kind is a WARNING, never an error.</b> Whichever mod owns a kind registers it at
 * its own setup, which may run after this audit and may be a mod the author expects some servers not
 * to install. A kind that IS registered and says it produces nothing is an error, because then
 * nobody is ever going to fire it.
 */
public final class AchievementPoolValidator {

    /** The content family these findings belong to. */
    public static final String DOMAIN = "achievement";

    /** The built-in kind whose target is a quest a player collected. */
    private static final String COMPLETE_QUEST = "COMPLETE_QUEST";

    private AchievementPoolValidator() {
    }

    /**
     * Audit {@code pool} against an engine's vocabularies and storage rules - the usual call, since
     * the engine already knows all three.
     */
    @Nonnull
    public static List<Finding> validate(@Nonnull AchievementPool pool, @Nonnull AchievementEngine engine,
            @Nullable GateKindRegistry gateKinds) {
        return validate(pool, engine.objectiveKinds(), engine.rewardKinds(), engine.store(), gateKinds);
    }

    /**
     * Audit {@code pool} against vocabularies supplied piecemeal, for a caller with no engine yet.
     * A null vocabulary means "nothing is known", and the checks that depend on it are skipped
     * rather than reporting everything as unknown.
     *
     * <p>A {@code Requires} block is read as its file wrote it, from the store's loaded files (the pool
     * every caller audits is the store's fold): the fold lifts a mod presence condition out of the
     * folded block, and a blank entry beside it goes too. An achievement whose file the store does not
     * hold is read by its folded block.
     */
    @Nonnull
    public static List<Finding> validate(@Nonnull AchievementPool pool,
            @Nullable ObjectiveKindRegistry objectiveKinds, @Nullable RewardKindRegistry rewardKinds,
            @Nullable AchievementProgressStore store, @Nullable GateKindRegistry gateKinds) {

        Map<String, AchievementAsset> files = AchievementAssetStore.getInstance().assets();
        List<Finding> out = new ArrayList<>();
        Set<String> unnamedBases = new HashSet<>();
        Set<String> badDayFiles = new HashSet<>();
        Set<String> strayGrantFiles = new HashSet<>();
        for (Map.Entry<String, AchievementDefinition> entry : pool.definitions().entrySet()) {
            AchievementDefinition definition = entry.getValue();
            String id = entry.getKey();

            if (store != null && store.usesReservedDelimiter(id)) {
                out.add(Finding.error(DOMAIN, "RESERVED_ID",
                        "the achievement id uses a character the progress format reserves, so a player's "
                                + "progress cannot be stored under it; rename it without any of "
                                + AchievementProgressStore.DEFAULT_RESERVED_CHARACTERS, id));
            }

            validateShape(definition, pool, out);
            validateName(definition, unnamedBases, out);
            validateClaimAddedOn(definition, files, badDayFiles, out);
            out.addAll(ContentListingAsset.chainFindings(definition.chains(), DOMAIN, id));

            validateCriteria(definition, objectiveKinds, store, out);
            for (ObjectiveDef criterion : definition.achievement().criteria()) {
                out.addAll(ObjectiveWhile.findings(criterion, "criterion '" + criterion.id() + "'", DOMAIN, id,
                        "criterion", gateKinds, null));
            }
            validateRewards(definition, rewardKinds, out);
            validateRequires(definition, authoredRequires(definition, files), gateKinds, out);
            validateGrantedBy(definition, files, strayGrantFiles, gateKinds, out);
        }
        return out;
    }

    /**
     * The {@code GrantedBy} block, through the SHARED gate audit, each finding's code prefixed
     * {@code GRANTED_BY_} and its message saying which block. A quest it names is never checked against
     * the loaded quests: a retired achievement names retired quests, which only a player's save still
     * holds. A block on an achievement that never reads one is said once per file, and so is one that
     * asks nothing ({@link GateEvaluator#asksNothing}), which the reader refuses.
     *
     * <p>A retired achievement with no block is given to nobody new, which is usually what its author
     * wants, so nothing is said of it. The one worth a note counted finished quests alone: a save still
     * holds those, so the players who finished them can be given it by naming them.
     */
    private static void validateGrantedBy(@Nonnull AchievementDefinition definition,
            @Nonnull Map<String, AchievementAsset> files, @Nonnull Set<String> reported,
            @Nullable GateKindRegistry gateKinds, @Nonnull List<Finding> out) {
        Achievement achievement = definition.achievement();
        String fileId = achievement.occurrence() != null ? achievement.occurrence().baseId() : definition.id();
        AchievementAsset file = files.get(fileId);
        if (file != null && file.getGrantedBy() != null
                && (!file.isRetired() || achievement.occurrence() != null) && reported.add(fileId)) {
            out.add(Finding.warning(DOMAIN, "GRANTED_BY_UNREAD",
                    "GrantedBy is read only on an achievement retired with Listing.LegacySince that carries no "
                            + "Occurrence, so here it gives the achievement to nobody", fileId));
        }
        if (achievement.grantedBy() != null && GateEvaluator.asksNothing(achievement.grantedBy())) {
            out.add(Finding.warning(DOMAIN, "GRANTED_BY_ASKS_NOTHING",
                    "GrantedBy names nothing a save could hold (it is empty, or an entry or an AnyOf route in it "
                            + "is blank), so it gives the achievement to nobody; name a quest in Quests or a "
                            + "reading in Factors, in every AnyOf route", definition.id()));
        }
        if (file != null && file.isRetired() && file.isEnabled() && file.getGrantedBy() == null
                && achievement.occurrence() == null && !achievement.isMeta() && countsQuestsAlone(achievement)) {
            out.add(Finding.info(DOMAIN, "RETIRED_QUESTS_WITHOUT_GRANTED_BY",
                    "it is retired and counted only finished quests, and a retired achievement's Criteria give it "
                            + "to nobody new; to give it to players whose save holds those quests, name them in "
                            + "GrantedBy.Quests", definition.id()));
        }
        for (Finding finding : GateValidator.validate(achievement.grantedBy(), DOMAIN, definition.id(),
                "achievement", gateKinds, GateRuntime.vocabulary()::isRegistered, null)) {
            out.add(new Finding(finding.severity(), "GRANTED_BY_" + finding.code(),
                    "in GrantedBy: " + finding.message(), finding.sourceId(), finding.domain()));
        }
    }

    /** Is finishing named quests all {@code achievement} ever counted? */
    private static boolean countsQuestsAlone(@Nonnull Achievement achievement) {
        for (ObjectiveDef criterion : achievement.criteria()) {
            if (!COMPLETE_QUEST.equalsIgnoreCase(criterion.kind().trim()) || !criterion.hasTarget()) {
                return false;
            }
        }
        return !achievement.criteria().isEmpty();
    }

    /**
     * The {@code Requires} block {@code definition}'s file wrote (a yearly copy's is its base file's), or
     * the folded block when {@code files} holds no such file or it writes none.
     */
    @Nonnull
    private static GateSpec authoredRequires(@Nonnull AchievementDefinition definition,
            @Nonnull Map<String, AchievementAsset> files) {
        Achievement.Occurrence occurrence = definition.achievement().occurrence();
        AchievementAsset file = files.get(occurrence != null ? occurrence.baseId() : definition.id());
        GateSpec authored = file == null ? null : file.getRequires();
        return authored != null ? authored : definition.requires();
    }

    /**
     * A {@code ClaimAddedOn} that is not a day reads as unauthored, so a player it was written for is never
     * offered what was added: said once per file (a yearly copy's is its base file's).
     */
    private static void validateClaimAddedOn(@Nonnull AchievementDefinition definition,
            @Nonnull Map<String, AchievementAsset> files, @Nonnull Set<String> reported, @Nonnull List<Finding> out) {
        Achievement.Occurrence occurrence = definition.achievement().occurrence();
        String fileId = occurrence != null ? occurrence.baseId() : definition.id();
        AchievementAsset file = files.get(fileId);
        if (file == null || file.getClaimAddedOn() == null || file.claimAddedOnDay() != null || !reported.add(fileId)) {
            return;
        }
        out.add(Finding.warning(DOMAIN, "BAD_CLAIM_ADDED_ON",
                "ClaimAddedOn '" + file.getClaimAddedOn() + "' is not a day written like 2026-10-13, so it is "
                        + "ignored and a player who earned this before its Claim rewards shipped is not offered them",
                fileId));
    }

    /** The whole-achievement checks: is there anything to earn, and does a capstone stand on anything? */
    private static void validateShape(@Nonnull AchievementDefinition definition,
            @Nonnull AchievementPool pool, @Nonnull List<Finding> out) {

        String id = definition.id();
        Achievement achievement = definition.achievement();

        // Nothing earns a retired achievement by design: it is kept, or given by its GrantedBy.
        if (achievement.criteria().isEmpty() && !achievement.isMeta() && achievement.legacySince() == null) {
            out.add(Finding.warning(DOMAIN, "NO_CRITERIA",
                    "it has neither Criteria nor MetaChildren, so nothing can ever earn it", id));
        }
        if (!achievement.criteria().isEmpty() && achievement.isMeta()) {
            out.add(Finding.warning(DOMAIN, "CRITERIA_AND_META",
                    "it authors both Criteria and MetaChildren; only the MetaChildren decide when it is "
                            + "earned, so the criteria never count for anything", id));
        }
        for (String child : achievement.metaChildren()) {
            if (child.equalsIgnoreCase(id)) {
                out.add(Finding.error(DOMAIN, "META_SELF_REFERENCE",
                        "MetaChildren names the achievement itself, which can never be satisfied", id));
            } else if (pool.definition(child) == null && !AchievementAssetStore.getInstance().modGateRefused(child)) {
                // A child the mod gate refused is absent by design and named nowhere; one nobody authored warns.
                out.add(Finding.warning(DOMAIN, "UNKNOWN_META_CHILD",
                        "MetaChildren names '" + child + "', which is not an achievement in this pool; "
                                + "nobody can ever earn it, so this one stays out of reach", id));
            }
        }
    }

    /**
     * A name that resolves in no loaded catalogue, once per base: every year's copy shares its base's
     * key. A year's own line names that year alone, so each copy is asked until one is unnamed, and
     * only then is its base reported and marked.
     */
    private static void validateName(@Nonnull AchievementDefinition definition, @Nonnull Set<String> reported,
            @Nonnull List<Finding> out) {
        String base = AchievementDefinition.conventionId(definition.achievement());
        if (reported.contains(base)) {
            return;
        }
        Finding unnamed = ConventionKeys.unresolvedTitle(DOMAIN, base, definition.achievement().text());
        if (unnamed != null) {
            reported.add(base);
            out.add(unnamed);
        }
    }

    private static void validateCriteria(@Nonnull AchievementDefinition definition,
            @Nullable ObjectiveKindRegistry objectiveKinds, @Nullable AchievementProgressStore store,
            @Nonnull List<Finding> out) {

        String id = definition.id();
        List<ObjectiveDef> criteria = definition.achievement().criteria();
        for (int i = 0; i < criteria.size(); i++) {
            ObjectiveDef criterion = criteria.get(i);
            String where = "criterion '" + criterion.id() + "'";
            String kind = criterion.kind();

            if (kind.isBlank()) {
                out.add(Finding.error(DOMAIN, "MISSING_KIND",
                        where + " names no Kind, so nothing can ever progress it", id));
                continue;
            }
            if (store != null && store.usesReservedDelimiter(criterion.id())) {
                out.add(Finding.error(DOMAIN, "RESERVED_ID",
                        where + " uses a character the progress format reserves, so its progress cannot be "
                                + "stored; rename it without any of "
                                + AchievementProgressStore.DEFAULT_RESERVED_CHARACTERS, id));
            }
            if (criterion.amount() <= 0) {
                out.add(Finding.warning(DOMAIN, "NON_POSITIVE_AMOUNT",
                        where + " asks for " + criterion.amount() + ", so it is already met before the "
                                + "player does anything", id));
            }
            if (ObjectiveKindRegistry.STAT_THRESHOLD.equalsIgnoreCase(kind.trim())
                    && !criterion.hasTarget()) {
                out.add(Finding.warning(DOMAIN, "STAT_THRESHOLD_WITHOUT_TARGET",
                        where + " listens for " + ObjectiveKindRegistry.STAT_THRESHOLD + " but names no "
                                + "Target, so there is no stat channel to measure; give it the channel id "
                                + "the threshold is about", id));
            }
            if (LocationTarget.KIND.equalsIgnoreCase(kind.trim())
                    && LocationTarget.parse(criterion.target()) == null) {
                out.add(Finding.warning(DOMAIN, "BAD_LOCATION_TARGET",
                        where + " listens for " + LocationTarget.KIND + " but its Target '" + criterion.target()
                                + "' names no place, so it can never be reached; write x,y,z or x,y,z,radius, "
                                + "with world: in front to name the world", id));
            }
            if (objectiveKinds == null) {
                continue;
            }
            if (!objectiveKinds.isRegistered(kind)) {
                out.add(Finding.warning(DOMAIN, "UNKNOWN_KIND",
                        where + " listens for '" + kind + "', which nothing registered; it can never "
                                + "progress until whichever mod fires it is installed", id));
            } else if (!objectiveKinds.isProducible(kind)) {
                out.add(Finding.error(DOMAIN, "UNPRODUCIBLE_KIND",
                        where + " listens for '" + kind + "', which is registered as something nothing ever "
                                + "fires, so it can never progress", id));
            }
            // Targets widens what a fired moment matches, and nothing else: a place-targeted kind's
            // place is read off the one Target (a producer that watches it, a marker that points at it).
            // The hand-in kind is the quest engine's alone, so an achievement has no hand-in to check.
            if (!criterion.targets().isEmpty() && objectiveKinds.isPlaceTargeted(kind)) {
                out.add(Finding.warning(DOMAIN, "TARGETS_ON_SINGLE_TARGET_KIND",
                        where + " lists Targets on a " + kind + " criterion, which reads only the place its "
                                + "Target names; Targets is read only by kinds that count moments, so name one "
                                + "target in Target", id));
            }
        }
    }

    private static void validateRewards(@Nonnull AchievementDefinition definition,
            @Nullable RewardKindRegistry rewardKinds, @Nonnull List<Finding> out) {
        if (rewardKinds == null) {
            return;
        }
        Achievement achievement = definition.achievement();
        reportUnknownKinds(achievement.autoRewards(), "Rewards.Auto", rewardKinds, definition.id(), out);
        reportUnknownKinds(achievement.claimRewards(), "Rewards.Claim", rewardKinds, definition.id(), out);
    }

    private static void reportUnknownKinds(@Nonnull List<RewardSpec> rewards, @Nonnull String where,
            @Nonnull RewardKindRegistry rewardKinds, @Nonnull String id, @Nonnull List<Finding> out) {
        for (RewardSpec reward : rewards) {
            if (!rewardKinds.isRegistered(reward.kind())) {
                out.add(Finding.warning(DOMAIN, "UNKNOWN_REWARD_KIND",
                        where + " names '" + reward.kind() + "', which has no handler registered, so earning "
                                + "this pays out nothing for it", id));
                continue;
            }
            // Registered, yet it pays only into a pass an achievement payout never carries.
            Finding passOnly = CollectingRewardKind.siteWarning(DOMAIN, rewardKinds, reward.kind(), where, id);
            if (passOnly != null) {
                out.add(passOnly);
            }
        }
    }

    private static void validateRequires(@Nonnull AchievementDefinition definition, @Nonnull GateSpec requires,
            @Nullable GateKindRegistry gateKinds, @Nonnull List<Finding> out) {

        String id = definition.id();
        List<GateClause> clauses = new ArrayList<>();
        clauses.add(requires);
        for (GateClause clause : requires.allOfOrEmpty()) {
            clauses.add(clause);
        }
        for (GateClause clause : requires.anyOfOrEmpty()) {
            clauses.add(clause);
        }

        for (GateClause clause : clauses) {
            if (clause == null) {
                continue;
            }
            for (FactorCondition condition : clause.factorsOrEmpty()) {
                if (condition == null || condition.isBlank()) {
                    out.add(Finding.warning(DOMAIN, "BLANK_REQUIREMENT",
                            "a Factors entry names no factor, so it is skipped and gates nothing", id));
                }
            }
            if (gateKinds == null) {
                continue;
            }
            for (String kindId : clause.customOrEmpty().keySet()) {
                if (!gateKinds.isRegistered(kindId)) {
                    out.add(Finding.warning(DOMAIN, "UNKNOWN_GATE_KIND",
                            "Requires.Custom names '" + kindId + "', which nothing registered; the "
                                    + "requirement refuses, so this stays out of reach until whichever mod "
                                    + "owns it is installed", id));
                }
            }
        }
    }
}
