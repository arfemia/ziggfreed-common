package com.ziggfreed.common.quest.asset;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.progress.ConventionKeys;
import com.ziggfreed.common.progress.LocationTarget;
import com.ziggfreed.common.progress.ObjectiveDef;
import com.ziggfreed.common.progress.ObjectiveKindRegistry;
import com.ziggfreed.common.progress.ObjectiveWhile;
import com.ziggfreed.common.progress.asset.ContentListingAsset;
import com.ziggfreed.common.progress.gate.GateKindRegistry;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.GateValidator;
import com.ziggfreed.common.quest.Quest;
import com.ziggfreed.common.quest.QuestEngine;
import com.ziggfreed.common.quest.QuestEngine.ItemDropDue;
import com.ziggfreed.common.quest.QuestItemDrop;
import com.ziggfreed.common.quest.QuestProgressStore;
import com.ziggfreed.common.quest.QuestTurnInSite;
import com.ziggfreed.common.season.SeasonGate;
import com.ziggfreed.common.time.DurationGroup;
import com.ziggfreed.common.util.PeriodMath;
import com.ziggfreed.common.loot.reward.CollectingRewardKind;
import com.ziggfreed.common.loot.reward.RewardKindRegistry;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.validation.Finding;

/**
 * Audits folded quest content for the mistakes that produce NO error at runtime: a step listening
 * for a moment nothing ever fires, a reward nothing pays out, a prerequisite nothing can answer, an
 * id the progress format cannot store. Every one of them ships as a quest that quietly cannot be
 * finished, which is far harder to chase than a finding at load.
 *
 * <p>Findings are shared {@link Finding} values, so a consumer maps them into its own report
 * alongside every other validator's. Pair them with the findings {@link QuestAssetStore#resolve}
 * returns for the generators; together they cover the whole load.
 *
 * <p><b>An unknown kind is a WARNING, never an error.</b> Whichever mod owns a kind registers it at
 * its own setup, which may run after this audit and may be a mod the author expects some servers not
 * to install. A kind that IS registered and says it produces nothing is an error, because then
 * nobody is ever going to fire it.
 */
public final class QuestPoolValidator {

    /** The content family these findings belong to. */
    public static final String DOMAIN = "quest";

    /**
     * A {@code Repeat.PerRun} naming an event no loaded calendar file declares: a WARNING, as an unknown
     * {@code Season} is, since the quest simply stays hidden.
     */
    public static final String REPEAT_PER_RUN_UNKNOWN_EVENT = "REPEAT_PER_RUN_UNKNOWN_EVENT";

    /** What one piece of this content is CALLED in a message written for the author. */
    private static final String NOUN = "quest";

    /**
     * Does this server declare a character under this id? The audit cannot answer that itself - who
     * stands where is declared a layer above this module - so a caller that CAN answer supplies this
     * and gets the finding, while one that cannot passes null and the check is skipped.
     *
     * <p>It is deliberately consulted for a WARNING only. An id nothing declares may belong to a mod
     * the author expects some servers not to install, and a convention-named character need not be
     * enumerable at all, so a probe answering no is a reason to tell somebody, never to refuse
     * content.
     */
    @FunctionalInterface
    public interface NpcIdProbe {

        /** True when something on this server answers to {@code npcId}. */
        boolean declares(@Nonnull String npcId);
    }

    private QuestPoolValidator() {
    }

    /**
     * Audit {@code pool} against an engine's vocabularies and storage rules - the usual call, since
     * the engine already knows all three.
     */
    @Nonnull
    public static List<Finding> validate(@Nonnull QuestPool pool, @Nonnull QuestEngine engine,
            @Nullable GateKindRegistry gateKinds) {
        return validate(pool, engine, gateKinds, null);
    }

    /** {@link #validate(QuestPool, QuestEngine, GateKindRegistry)} plus the character-id probe. */
    @Nonnull
    public static List<Finding> validate(@Nonnull QuestPool pool, @Nonnull QuestEngine engine,
            @Nullable GateKindRegistry gateKinds, @Nullable NpcIdProbe npcIds) {
        return validate(pool, engine.objectiveKinds(), engine.rewardKinds(), engine.store(), gateKinds,
                npcIds);
    }

    /**
     * Audit {@code pool} against vocabularies supplied piecemeal, for a caller with no engine yet.
     * A null vocabulary means "nothing is known", and the checks that depend on it are skipped
     * rather than reporting everything as unknown.
     */
    @Nonnull
    public static List<Finding> validate(@Nonnull QuestPool pool,
            @Nullable ObjectiveKindRegistry objectiveKinds, @Nullable RewardKindRegistry rewardKinds,
            @Nullable QuestProgressStore store, @Nullable GateKindRegistry gateKinds) {
        return validate(pool, objectiveKinds, rewardKinds, store, gateKinds, null);
    }

    /** The piecemeal form plus the character-id probe; every other entry point lands here. */
    @Nonnull
    public static List<Finding> validate(@Nonnull QuestPool pool,
            @Nullable ObjectiveKindRegistry objectiveKinds, @Nullable RewardKindRegistry rewardKinds,
            @Nullable QuestProgressStore store, @Nullable GateKindRegistry gateKinds,
            @Nullable NpcIdProbe npcIds) {

        List<Finding> out = new ArrayList<>();
        for (Map.Entry<String, QuestDefinition> entry : pool.definitions().entrySet()) {
            QuestDefinition definition = entry.getValue();
            String id = entry.getKey();

            if (store != null && store.usesReservedDelimiter(id)) {
                out.add(Finding.error(DOMAIN, "RESERVED_ID",
                        "the quest id uses a character the progress format reserves, so a player's progress "
                                + "cannot be stored under it; rename it without any of "
                                + QuestProgressStore.DEFAULT_RESERVED_CHARACTERS, id));
            }

            validateObjectives(definition, objectiveKinds, store, out);
            validateRewards(definition, rewardKinds, out);
            validateRequires(definition, pool, gateKinds, out);
            validateShowWhen(definition, pool, gateKinds, out);
            validateStepConditions(definition, pool, gateKinds, out);
            validateTurnInAt(definition, npcIds, out);
            Finding unnamed = ConventionKeys.unresolvedTitle(DOMAIN, id, definition.quest().text());
            if (unnamed != null) {
                out.add(unnamed);
            }

            out.addAll(ContentListingAsset.chainFindings(definition.chains(), DOMAIN, id));

            for (String other : definition.resetsOnComplete()) {
                if (!resolves(pool, other)) {
                    out.add(Finding.warning(DOMAIN, "UNKNOWN_RESET_TARGET",
                            "ResetsOnComplete names '" + other + "', which is not a quest in this pool; nothing "
                                    + "is reset unless another mod supplies it", id));
                }
            }
        }
        return out;
    }

    /**
     * Audit ONE authored {@code Repeat} block, which only the ASSET carries: the folded rule has
     * already fallen back to a documented default for anything unparseable, and a fallback is
     * exactly what an author needs telling about. Called where the asset is still in hand (the
     * fold), so the finding names the file rather than the rule.
     *
     * <p>An unknown enum value is an ERROR because the fallback changes real behaviour - when the
     * clock starts, or which window is counted. A number outside its legal range is a WARNING,
     * because the clamp lands where anybody would guess.
     *
     * <p>Whether a {@code PerRun} event is one a loaded calendar declares is not asked here: that is
     * {@link #checkPerRunEvent}, which the fold asks once per authored file, as it asks the {@code Season}
     * leaf's check, so a generator's children never repeat their base's finding.
     *
     * @return the findings for this block, empty when there is nothing wrong or nothing authored
     */
    @Nonnull
    public static List<Finding> repeatFindings(@Nullable QuestAsset.Repeat repeat,
            @Nonnull String questId) {
        return repeatFindings(repeat, null, questId);
    }

    /**
     * {@link #repeatFindings(QuestAsset.Repeat, String)} for a quest the server owner's folder lays over, with
     * {@code below} the block as the layers under the owner's word write it (null for none, or a quest no owner file
     * touches): a window length the owner set ({@code Every}, the Quest Resets screen) over a {@code Period} the pack
     * wrote replaces that choice by design, so {@code REPEAT_EVERY_AND_PERIOD}, which tells an author to drop a
     * {@code Period} beside {@code Every}, is not said where the Period in force is the pack's own and the Every is not
     * ({@link #ownersWindowOverThePacksPeriod}); a pack writing both, or an owner file writing a Period of its own beside
     * its Every, is still told.
     */
    @Nonnull
    public static List<Finding> repeatFindings(@Nullable QuestAsset.Repeat repeat,
            @Nullable QuestAsset.Repeat below, @Nonnull String questId) {
        List<Finding> out = new ArrayList<>();
        if (repeat == null) {
            return out;
        }
        if (repeat.parsedCooldownFrom() == null) {
            out.add(Finding.error(DOMAIN, "REPEAT_UNKNOWN_COOLDOWN_FROM",
                    "Repeat.CooldownFrom is '" + repeat.getCooldownFrom() + "', which is neither "
                            + QuestAsset.Repeat.FROM_CLAIM + " nor " + QuestAsset.Repeat.FROM_COMPLETE
                            + "; the wait counts from " + QuestAsset.Repeat.FROM_CLAIM + " instead", questId));
        }
        DurationGroup cooldown = repeat.getCooldown();
        if (cooldown != null && cooldown.hasNegativeUnit()) {
            out.add(Finding.warning(DOMAIN, "REPEAT_NEGATIVE_COOLDOWN_UNIT",
                    "Repeat.Cooldown carries a negative unit, which adds nothing to the wait; write the "
                            + "units you want or leave the block out entirely", questId));
        }
        Integer maxCompletions = repeat.getMaxCompletions();
        if (maxCompletions != null && maxCompletions.intValue() < 0) {
            out.add(Finding.warning(DOMAIN, "REPEAT_NEGATIVE_MAX_COMPLETIONS",
                    "Repeat.MaxCompletions is negative, which reads as uncapped; use 0 to say uncapped",
                    questId));
        }
        QuestAsset.Repeat.PerRun perRun = repeat.getPerRun();
        if (perRun != null) {
            if (perRun.getEvent() == null || perRun.getEvent().isBlank()) {
                out.add(Finding.error(DOMAIN, "REPEAT_PER_RUN_NO_EVENT",
                        "Repeat.PerRun names no Event, so it is ignored and the quest comes round by its other "
                                + "Repeat leaves alone; name the calendar event whose runs it counts by", questId));
            }
            Integer times = perRun.getTimes();
            if (times != null && times.intValue() < 1) {
                out.add(Finding.warning(DOMAIN, "REPEAT_PER_RUN_TIMES_NON_POSITIVE",
                        "Repeat.PerRun.Times is " + times + ", which would allow nothing at all; it is treated "
                                + "as 1", questId));
            }
        }
        QuestAsset.Repeat.Reset reset = repeat.getReset();
        if (reset != null) {
            validateReset(reset, below == null ? null : below.getReset(), questId, out);
        }
        return out;
    }

    /**
     * Add the {@link #REPEAT_PER_RUN_UNKNOWN_EVENT} WARNING to {@code out} when {@code repeat}'s
     * {@code PerRun} names an event no loaded calendar file declares, read as the {@code Season} leaf's
     * check reads it: the same running switch hides the quest, so an id no calendar declares hides it for
     * good. Ask it once per authored file, a skeleton included, beside that check and after the calendar has
     * folded its events (before that, every event reads unknown); a generated child inherits its base's
     * event and is never asked again, so one typo is one line.
     */
    public static void checkPerRunEvent(@Nonnull List<Finding> out, @Nullable QuestAsset.Repeat repeat,
            @Nonnull String questId) {
        QuestAsset.Repeat.PerRun perRun = repeat == null ? null : repeat.getPerRun();
        String event = perRun == null ? null : perRun.getEvent();
        if (event == null || event.isBlank() || SeasonGate.known(event)) {
            return;
        }
        out.add(Finding.warning(DOMAIN, REPEAT_PER_RUN_UNKNOWN_EVENT,
                "Repeat.PerRun.Event names '" + event.trim() + "', which no calendar event on this server "
                        + "defines, so this quest is never offered. Add that event's calendar file, or correct "
                        + "the id.", questId));
    }

    /**
     * Is {@code reset}'s {@code Every} the owner's window over the {@code Period} the layers under the owner wrote
     * ({@code below} writing a Period and no Every, and the Period in force being that same one)? Then the Period is the
     * pack's, which the owner cannot drop, and the Every replaces it by design. An owner file writing a Period of its own
     * beside its Every is not this, and is told.
     */
    private static boolean ownersWindowOverThePacksPeriod(@Nonnull QuestAsset.Repeat.Reset reset,
            @Nullable QuestAsset.Repeat.Reset below) {
        if (below == null || below.getEvery() != null || below.getPeriod() == null || reset.getPeriod() == null) {
            return false;
        }
        return below.getPeriod().trim().equalsIgnoreCase(reset.getPeriod().trim());
    }

    private static void validateReset(@Nonnull QuestAsset.Repeat.Reset reset, @Nullable QuestAsset.Repeat.Reset below,
            @Nonnull String questId, @Nonnull List<Finding> out) {

        QuestAsset.Repeat.Reset.Period period = reset.parsedPeriod();
        if (period == null) {
            out.add(Finding.error(DOMAIN, "REPEAT_UNKNOWN_PERIOD",
                    "Repeat.Reset.Period is '" + reset.getPeriod() + "', which is neither "
                            + QuestAsset.Repeat.Reset.PERIOD_DAILY + " nor "
                            + QuestAsset.Repeat.Reset.PERIOD_WEEKLY + "; it is ignored, and the window is "
                            + "Every when that is authored, else one day", questId));
        }
        DurationGroup every = reset.getEvery();
        if (every != null) {
            if (every.hasNegativeUnit()) {
                out.add(Finding.warning(DOMAIN, "REPEAT_NEGATIVE_EVERY_UNIT",
                        "Repeat.Reset.Every carries a negative unit, which adds nothing to the window; write "
                                + "the units you want or leave the group out entirely", questId));
            }
            if (every.totalMs() <= 0L) {
                out.add(Finding.error(DOMAIN, "REPEAT_EVERY_EMPTY",
                        "Repeat.Reset.Every adds up to no time at all, so a daily window is used instead; "
                                + "write the units the window should last, or drop the group", questId));
            } else if (reset.getPeriod() != null && !ownersWindowOverThePacksPeriod(reset, below)) {
                out.add(Finding.warning(DOMAIN, "REPEAT_EVERY_AND_PERIOD",
                        "Repeat.Reset authors both Every and Period; Every wins, so drop Period", questId));
            }
        }
        if (reset.parsedWeekday() == null) {
            out.add(Finding.error(DOMAIN, "REPEAT_UNKNOWN_WEEKDAY",
                    "Repeat.Reset.Weekday is '" + reset.getWeekday() + "', which is not a day name; the "
                            + "window starts on Monday instead", questId));
        } else if (reset.getWeekday() != null && !reset.toReset().weekAligned()) {
            out.add(Finding.warning(DOMAIN, "REPEAT_WEEKDAY_ON_DAILY",
                    "Repeat.Reset.Weekday only takes part when the window is a whole number of weeks; either "
                            + "drop it or make the window Weekly (or Every {Weeks: N})", questId));
        }
        Integer times = reset.getTimes();
        if (times != null && times.intValue() < 1) {
            out.add(Finding.warning(DOMAIN, "REPEAT_TIMES_NON_POSITIVE",
                    "Repeat.Reset.Times is " + times + ", which would allow nothing at all; it is treated "
                            + "as 1", questId));
        }
        Integer atMinutes = reset.getAtMinutes();
        long windowMinutes = Math.max(1L, reset.periodMs() / PeriodMath.MINUTE_MS);
        if (atMinutes != null && (atMinutes.intValue() < 0 || atMinutes.intValue() >= windowMinutes)) {
            out.add(Finding.warning(DOMAIN, "REPEAT_AT_MINUTES_OUT_OF_RANGE",
                    "Repeat.Reset.AtMinutes is " + atMinutes + ", which is outside one window; it wraps "
                            + "round into the range 0.." + (windowMinutes - 1), questId));
        }
    }

    private static void validateObjectives(@Nonnull QuestDefinition definition,
            @Nullable ObjectiveKindRegistry objectiveKinds, @Nullable QuestProgressStore store,
            @Nonnull List<Finding> out) {

        String id = definition.id();
        Quest quest = definition.quest();
        if (quest.objectives().isEmpty()) {
            out.add(Finding.warning(DOMAIN, "NO_OBJECTIVES",
                    "the quest has no steps, so it counts as finished the instant it is taken", id));
            return;
        }

        for (ObjectiveDef objective : quest.objectives()) {
            String kind = objective.kind();
            if (kind.isBlank()) {
                out.add(Finding.error(DOMAIN, "MISSING_KIND",
                        "step '" + objective.id() + "' names no Kind, so nothing can ever progress it", id));
                continue;
            }
            if (store != null && store.usesReservedDelimiter(objective.id())) {
                out.add(Finding.error(DOMAIN, "RESERVED_ID",
                        "step id '" + objective.id() + "' uses a character the progress format reserves, so "
                                + "its progress cannot be stored; rename it without any of "
                                + QuestProgressStore.DEFAULT_RESERVED_CHARACTERS, id));
            }
            if (objective.amount() <= 0) {
                out.add(Finding.warning(DOMAIN, "NON_POSITIVE_AMOUNT",
                        "step '" + objective.id() + "' asks for " + objective.amount() + ", so it is already "
                                + "done the moment the quest starts", id));
            }
            if (objectiveKinds != null) {
                if (!objectiveKinds.isRegistered(kind)) {
                    out.add(Finding.warning(DOMAIN, "UNKNOWN_KIND",
                            "step '" + objective.id() + "' listens for '" + kind + "', which nothing registered; "
                                    + "it can never progress until whichever mod fires it is installed", id));
                } else if (!objectiveKinds.isProducible(kind)) {
                    out.add(Finding.error(DOMAIN, "UNPRODUCIBLE_KIND",
                            "step '" + objective.id() + "' listens for '" + kind + "', which is registered as "
                                    + "something nothing ever fires, so it can never progress", id));
                }
            }

            if (ObjectiveKindRegistry.STAT_THRESHOLD.equalsIgnoreCase(kind.trim())
                    && !objective.hasTarget()) {
                out.add(Finding.warning(DOMAIN, "STAT_THRESHOLD_WITHOUT_TARGET",
                        "step '" + objective.id() + "' listens for "
                                + ObjectiveKindRegistry.STAT_THRESHOLD + " but names no Target, so there "
                                + "is no stat channel to measure; give it the channel id the threshold is "
                                + "about", id));
            }
            if (LocationTarget.KIND.equalsIgnoreCase(kind.trim())
                    && LocationTarget.parse(objective.target()) == null) {
                out.add(Finding.warning(DOMAIN, "BAD_LOCATION_TARGET",
                        "step '" + objective.id() + "' listens for " + LocationTarget.KIND + " but its Target '"
                                + objective.target() + "' names no place, so it can never be reached; write "
                                + "x,y,z or x,y,z,radius, with world: in front to name the world", id));
            }

            // A hand-in with a BLANK target is the report-back shape the engine documents and
            // supports (canDeliverTurnInAt: nothing to hand over, so it completes on the
            // interaction), which is what "go and tell them you are done" is authored as. It is
            // therefore not a finding at all - reporting it would tell an author to break the very
            // shape the engine offers them.
            boolean turnIn = QuestObjectiveAsset.HAND_IN_KIND.equalsIgnoreCase(kind.trim());
            if (!turnIn && objective.turnInLockId() != null) {
                out.add(Finding.warning(DOMAIN, "TURN_IN_ON_OTHER_KIND",
                        "step '" + objective.id() + "' names a hand-in place but is not a "
                                + QuestObjectiveAsset.HAND_IN_KIND + " step, "
                                + "so the place is never consulted", id));
            }

            // Targets widens what a fired moment matches, and nothing else: where a place-targeted
            // step points and what a hand-in takes are each read off the one Target.
            boolean placeTargeted = objectiveKinds != null && objectiveKinds.isPlaceTargeted(kind);
            if (!objective.targets().isEmpty() && (turnIn || placeTargeted)) {
                out.add(Finding.warning(DOMAIN, "TARGETS_ON_SINGLE_TARGET_KIND",
                        "step '" + objective.id() + "' lists Targets on a " + kind + " step, which "
                                + (turnIn ? "takes only the item its Target names"
                                        : "reads only the place its Target names")
                                + "; Targets is read only by kinds that count moments, so name one "
                                + "target in Target", id));
            }

            QuestItemDrop drop = quest.stepDrop(objective.id());
            if (drop != null) {
                validateDrop(id, objective, drop, out);
            }
        }
    }

    /**
     * A step's {@code Drop} block, each way of writing one that never drops anything. Every finding is
     * a WARNING: the quest still loads and runs, it just never hands the item over.
     */
    private static void validateDrop(@Nonnull String id, @Nonnull ObjectiveDef objective,
            @Nonnull QuestItemDrop drop, @Nonnull List<Finding> out) {
        if (!drop.namesSource()) {
            out.add(Finding.warning(DOMAIN, "DROP_NO_SOURCE",
                    "step '" + objective.id() + "' has a Drop that names no Roles and no Encounters, so its "
                            + "item never drops; name the creatures or the boss fights it drops from", id));
        }
        if (objective.target().isBlank()) {
            out.add(Finding.warning(DOMAIN, "DROP_NO_ITEM",
                    "step '" + objective.id() + "' has a Drop but names no item in Target, so nothing can "
                            + "drop; the item that drops is the step's own Target", id));
        }
        if (!ItemDropDue.dropsOn(objective)) {
            out.add(Finding.warning(DOMAIN, "DROP_ON_NON_ITEM_STEP",
                    "step '" + objective.id() + "' is a " + objective.kind() + " step, and a Drop drops only "
                            + "on a TURN_IN or PICKUP_ITEM step, so this one never drops anything; put the Drop "
                            + "on the TURN_IN or PICKUP_ITEM step that asks for the item", id));
        }
    }

    /**
     * The collection site: both ways of naming one that nobody can ever be. Each is a WARNING, for
     * the same reason an unknown objective kind is - the character may belong to a mod this server
     * has not installed, and the audit cannot tell that apart from a typo.
     */
    private static void validateTurnInAt(@Nonnull QuestDefinition definition,
            @Nullable NpcIdProbe npcIds, @Nonnull List<Finding> out) {

        QuestTurnInSite site = definition.turnInAt();
        if (site == null || site.isAcceptSite()) {
            return;
        }
        String id = definition.id();
        String required = site.id();
        if (required == null) {
            out.add(Finding.warning(DOMAIN, "TURN_IN_AT_NO_GIVER",
                    "TurnInAt sends the player back to whoever offers this quest, but no Npc.ViewId says "
                            + "who that is, so the reward can never be collected; name the character or drop "
                            + "the leaf to collect it anywhere", id));
            return;
        }
        if (npcIds != null && !npcIds.declares(required)) {
            out.add(Finding.warning(DOMAIN, "UNKNOWN_TURN_IN_AT",
                    "TurnInAt names '" + required + "', which nothing on this server answers to; the reward "
                            + "cannot be collected until whichever mod stands that character up is installed",
                    id));
        }
    }

    private static void validateRewards(@Nonnull QuestDefinition definition,
            @Nullable RewardKindRegistry rewardKinds, @Nonnull List<Finding> out) {
        if (rewardKinds == null) {
            return;
        }
        for (RewardSpec reward : definition.quest().rewards()) {
            if (!rewardKinds.isRegistered(reward.kind())) {
                out.add(Finding.warning(DOMAIN, "UNKNOWN_REWARD_KIND",
                        "the reward '" + reward.kind() + "' has no handler registered, so finishing the quest "
                                + "pays out nothing for it", definition.id()));
                continue;
            }
            // Registered, yet it pays only into a pass a quest payout never carries.
            Finding passOnly = CollectingRewardKind.siteWarning(DOMAIN, rewardKinds, reward.kind(),
                    "Rewards", definition.id());
            if (passOnly != null) {
                out.add(passOnly);
            }
        }
    }

    /**
     * The {@code Requires} block, through the SHARED gate audit every domain carrying one uses, so a
     * lock is reported with the same code and the same wording wherever it was authored.
     */
    private static void validateRequires(@Nonnull QuestDefinition definition, @Nonnull QuestPool pool,
            @Nullable GateKindRegistry gateKinds, @Nonnull List<Finding> out) {
        out.addAll(GateValidator.validate(definition.requires(), DOMAIN, definition.id(), NOUN,
                gateKinds, null, prerequisite -> resolves(pool, prerequisite)));
    }

    /**
     * Each step's own {@code While} block, through the SAME gate audit as {@code Requires} with the same codes,
     * each message naming the step: a condition that can never hold or names a factor nothing on this server
     * answers leaves the step uncountable, which nothing at runtime says.
     */
    private static void validateStepConditions(@Nonnull QuestDefinition definition, @Nonnull QuestPool pool,
            @Nullable GateKindRegistry gateKinds, @Nonnull List<Finding> out) {
        for (ObjectiveDef objective : definition.quest().objectives()) {
            out.addAll(ObjectiveWhile.findings(objective, "step '" + objective.id() + "'", DOMAIN, definition.id(),
                    "step", gateKinds, prerequisite -> resolves(pool, prerequisite)));
        }
    }

    /**
     * Does a reference to {@code questId} resolve for this audit? The pool carries it, or the mod gate kept
     * it off this server on purpose ({@link QuestAssetStore#modGateRefused}), so no finding may name it.
     */
    private static boolean resolves(@Nonnull QuestPool pool, @Nonnull String questId) {
        return pool.definition(questId) != null || QuestAssetStore.getInstance().modGateRefused(questId);
    }

    /**
     * The {@code Listing.ShowWhen} block, through the SAME gate audit as {@code Requires} - it is
     * the same shape read by the same evaluator - with each finding's code prefixed
     * {@code SHOW_WHEN_} and its message saying which block, so an author told about an unknown
     * prerequisite looks in the block that names it.
     */
    private static void validateShowWhen(@Nonnull QuestDefinition definition, @Nonnull QuestPool pool,
            @Nullable GateKindRegistry gateKinds, @Nonnull List<Finding> out) {
        GateSpec showWhen = definition.quest().visibility().showWhen();
        if (showWhen == null) {
            return;
        }
        for (Finding finding : GateValidator.validate(showWhen, DOMAIN, definition.id(), NOUN,
                gateKinds, null, prerequisite -> resolves(pool, prerequisite))) {
            out.add(new Finding(finding.severity(), "SHOW_WHEN_" + finding.code(),
                    "in Listing.ShowWhen: " + finding.message(), finding.sourceId(), finding.domain()));
        }
    }
}
