package com.ziggfreed.common.achievement;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.achievement.event.AchievementEvents;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorRegistry;
import com.ziggfreed.common.loot.reward.RewardGrants;
import com.ziggfreed.common.loot.reward.RewardKindRegistry;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.progress.ClaimAttempt;
import com.ziggfreed.common.progress.DispatchOptions;
import com.ziggfreed.common.progress.ObjectiveArithmetic;
import com.ziggfreed.common.progress.ObjectiveDef;
import com.ziggfreed.common.progress.ObjectiveIndex;
import com.ziggfreed.common.progress.ObjectiveKind;
import com.ziggfreed.common.progress.ObjectiveKindRegistry;
import com.ziggfreed.common.progress.ObjectiveProgressState;
import com.ziggfreed.common.progress.ObjectiveWhile;
import com.ziggfreed.common.progress.ProgressDispatchTap;
import com.ziggfreed.common.progress.StatThresholdProbe;
import com.ziggfreed.common.progress.ZoneRef;
import com.ziggfreed.common.progress.runtime.MomentPayload;
import com.ziggfreed.common.progress.runtime.ProgressionFeedbackHook;
import com.ziggfreed.common.progress.runtime.ProgressionSystem;
import com.ziggfreed.common.progress.runtime.ProgressionSystemGate;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.util.SafeLog;

/**
 * A self-contained, per-consumer achievement runtime, and the PEER of the quest engine over the same
 * shared cores. Built once through {@link #builder()}, it holds the catalogue, the vocabularies it
 * is authored against, and the seams it reaches the outside world through - then answers every
 * question and performs every mutation.
 *
 * <p><b>Always on, which is the whole difference from a quest.</b> Nothing is accepted, nothing is
 * abandoned, nothing comes back around on a cooldown: every criterion of every catalogued
 * achievement is listening from the first event, and an achievement earns itself the moment its
 * criteria are all met. That is why the two engines are peers rather than one engine with a mode -
 * the lifecycle differences would otherwise thread through every method both would share.
 *
 * <p><b>The engine owns mechanics; the consumer owns everything else.</b> It knows about matching,
 * counting, earning, paying, points, milestones, and pins. It knows nothing about where state lives
 * ({@link AchievementProgressStore}), who is allowed what ({@link AchievementGates}), what a reward
 * is ({@link RewardKindRegistry}), or what any of it should be CALLED.
 *
 * <p><b>Matching is forgiving, and it is the same rule the quest engine runs</b>: an empty target
 * means match-all ("break 1000 blocks of anything") and comparison ignores case. The comparisons
 * live in {@link ObjectiveDef#matches}.
 *
 * <p><b>Threading:</b> the engine holds no per-subject state of its own, so it is as thread-safe as
 * the store behind it. Call it from whichever thread owns the subject - typically the world thread,
 * which is also where the outbound events must be fired from.
 */
public final class AchievementEngine {

    /** How many of an achievement's criteria are met, out of how many there are. */
    public record CriterionTally(int completed, int total) {

        /** Completion as a 0..1 fraction, safe when the achievement has no criteria. */
        public double fraction() {
            return total <= 0 ? 0d : (double) completed / total;
        }
    }

    private final ObjectiveKindRegistry objectiveKinds;
    private final RewardKindRegistry rewardKinds;
    private final AchievementProgressStore store;
    private final AchievementGates gates;
    /** Is the achievement system switched on for this player at all - the owner's switch, composed. */
    private final ProgressionSystemGate systemGate;
    private final ProgressDispatchTap tap;
    private final ProgressionFeedbackHook feedbackHook;
    /** Null when no factor vocabulary was wired, which switches the threshold re-check off. */
    @Nullable private final StatThresholdProbe statProbe;
    @Nullable private final BiConsumer<Subject, String> rewardRetryQueue;
    private final Consumer<String> warn;
    private final LongSupplier clock;
    private final int maxPinned;
    private final boolean nativeEvents;

    /** How many achievements a subject may pin at once when no owner or consumer registers another number. */
    public static final int DEFAULT_MAX_PINNED = 5;

    /** Swapped whole by {@link #setMilestones}, exactly as the catalogue is by {@link #setAchievements}. */
    private volatile List<AchievementMilestone> milestones;

    /** The catalogue and its index, replaced together so a dispatch never sees a half-loaded pair. */
    private volatile Map<String, Achievement> achievements = Map.of();
    private volatile ObjectiveIndex index = ObjectiveIndex.EMPTY;
    /** child id -> the meta achievements waiting on it, so a cascade is a lookup rather than a scan. */
    private volatile Map<String, List<String>> metaParents = Map.of();

    /** Authoring mistakes that would otherwise repeat on every event, reported once per case. */
    private final Set<String> warnedOnce = ConcurrentHashMap.newKeySet();

    private AchievementEngine(@Nonnull Builder b) {
        this.objectiveKinds = b.objectiveKinds != null ? b.objectiveKinds : new ObjectiveKindRegistry();
        this.rewardKinds = b.rewardKinds != null ? b.rewardKinds : new RewardKindRegistry();
        this.store = b.store != null ? b.store : new InMemoryAchievementProgressStore();
        this.gates = b.gates;
        this.systemGate = b.systemGate;
        this.tap = b.tap;
        this.feedbackHook = b.feedbackHook;
        this.statProbe = StatThresholdProbe.of(b.factors, b.factorContext, b.warn);
        this.rewardRetryQueue = b.rewardRetryQueue;
        this.warn = b.warn;
        this.clock = b.clock;
        this.maxPinned = b.maxPinned;
        this.nativeEvents = b.nativeEvents;
        this.milestones = List.copyOf(b.milestones);
    }

    @Nonnull
    public static Builder builder() {
        return new Builder();
    }

    // ==================== Wiring accessors ====================

    /** The objective vocabulary this engine was built with (a validator reads it). */
    @Nonnull
    public ObjectiveKindRegistry objectiveKinds() {
        return objectiveKinds;
    }

    /** The reward vocabulary this engine was built with (a validator reads it). */
    @Nonnull
    public RewardKindRegistry rewardKinds() {
        return rewardKinds;
    }

    /** The persistence seam, for a consumer that needs to reach it directly. */
    @Nonnull
    public AchievementProgressStore store() {
        return store;
    }

    /** How many achievements a subject may pin at once. */
    public int maxPinned() {
        return maxPinned;
    }

    /** The points milestones this engine is running, lowest threshold first. */
    @Nonnull
    public List<AchievementMilestone> milestones() {
        return milestones;
    }

    /**
     * Replace the points milestones, sorted lowest threshold first. The exact peer of
     * {@link #setAchievements}: a consumer whose milestones arrive with its content publishes them
     * here rather than rebuilding the engine, which would orphan every reference anybody is holding.
     */
    public void setMilestones(@Nonnull List<AchievementMilestone> replacement) {
        List<AchievementMilestone> sorted = new ArrayList<>(replacement);
        sorted.sort(Comparator.comparingInt(AchievementMilestone::threshold));
        this.milestones = List.copyOf(sorted);
    }

    /** The engine's clock, in epoch milliseconds. Injected, so unlock instants are testable. */
    public long now() {
        return clock.getAsLong();
    }

    // ==================== Content ====================

    /**
     * Replace the whole catalogue and rebuild the dispatch index. All three views are swapped
     * together, so a dispatch running concurrently sees either the old set or the new one.
     */
    public void setAchievements(@Nonnull Collection<Achievement> catalogue) {
        Map<String, Achievement> byId = new LinkedHashMap<>();
        for (Achievement achievement : catalogue) {
            byId.put(achievement.id(), achievement);
        }
        Map<String, Achievement> frozen = Map.copyOf(byId);

        Map<String, List<String>> parents = new LinkedHashMap<>();
        for (Achievement achievement : frozen.values()) {
            for (String child : achievement.metaChildren()) {
                parents.computeIfAbsent(child, key -> new ArrayList<>()).add(achievement.id());
            }
        }
        Map<String, List<String>> frozenParents = new LinkedHashMap<>();
        parents.forEach((child, list) -> frozenParents.put(child, List.copyOf(list)));

        this.achievements = frozen;
        this.index = ObjectiveIndex.of(frozen.values(), Achievement::id, Achievement::criteria);
        this.metaParents = Map.copyOf(frozenParents);
        this.warnedOnce.clear();
    }

    /** The achievement with this id, or null. */
    @Nullable
    public Achievement achievement(@Nullable String achievementId) {
        return achievementId == null ? null : achievements.get(achievementId);
    }

    /** The whole catalogue. */
    @Nonnull
    public Collection<Achievement> achievements() {
        return achievements.values();
    }

    /** The kind-to-criteria index a dispatch walks; a producer can ask what is worth firing. */
    @Nonnull
    public ObjectiveIndex index() {
        return index;
    }

    // ==================== Status ====================

    /** Where this achievement stands for this subject. An unknown id reads LOCKED. */
    @Nonnull
    public AchievementStatus status(@Nonnull Subject subject, @Nonnull String achievementId) {
        return store.status(subject, achievementId);
    }

    /** Has this subject earned it (whether or not they have collected)? */
    public boolean isUnlocked(@Nonnull Subject subject, @Nonnull String achievementId) {
        return store.status(subject, achievementId).isUnlocked();
    }

    /** Has this subject earned it AND taken everything it pays? */
    public boolean isClaimed(@Nonnull Subject subject, @Nonnull String achievementId) {
        return store.status(subject, achievementId).isClaimed();
    }

    /** When this subject earned it, in epoch milliseconds, or {@code 0}. */
    public long unlockedAt(@Nonnull Subject subject, @Nonnull String achievementId) {
        return store.unlockedAt(subject, achievementId);
    }

    /**
     * Should this achievement be listed for this subject? One already earned always is - somebody
     * must be able to see what they have. Otherwise it must be in circulation, not hidden, and past
     * whatever the consumer gates the sight of it behind.
     */
    public boolean isVisible(@Nonnull Subject subject, @Nonnull Achievement achievement) {
        if (store.status(subject, achievement.id()).isUnlocked()) {
            return true;
        }
        if (!achievement.available() || achievement.hidden()) {
            return false;
        }
        // Hidden-until-qualified: canProgress IS the Requires answer, so the two can never drift.
        if (achievement.requirePrerequisites()
                && !safeGate(() -> gates.canProgress(subject, achievement), "canProgress", achievement)) {
            return false;
        }
        return safeGate(() -> gates.visible(subject, achievement), "visible", achievement);
    }

    // ==================== Progress ====================

    /** This subject's progress on one criterion, by its position in the achievement's list. */
    @Nonnull
    public ObjectiveProgressState progressOf(@Nonnull Subject subject, @Nonnull Achievement achievement,
                                             int criterionIndex) {
        ObjectiveDef criterion = achievement.criterion(criterionIndex);
        if (criterion == null) {
            return new ObjectiveProgressState(0, 1);
        }
        return progressOf(subject, achievement, criterion);
    }

    /** This subject's progress on one criterion; progress is stored under the criterion's id. */
    @Nonnull
    public ObjectiveProgressState progressOf(@Nonnull Subject subject, @Nonnull Achievement achievement,
                                             @Nonnull ObjectiveDef criterion) {
        long current = store.criterionProgress(subject, achievement.id(), criterion.id());
        return ObjectiveArithmetic.stored(objectiveKinds.kind(criterion.kind()), criterion, current);
    }

    /** This subject's progress on every criterion, in criterion order. */
    @Nonnull
    public List<ObjectiveProgressState> progressOf(@Nonnull Subject subject,
                                                   @Nonnull Achievement achievement) {
        List<ObjectiveProgressState> out = new ArrayList<>(achievement.criteria().size());
        for (int i = 0; i < achievement.criteria().size(); i++) {
            out.add(progressOf(subject, achievement, i));
        }
        return out;
    }

    /** Are all of this achievement's criteria met for this subject? */
    public boolean allCriteriaComplete(@Nonnull Subject subject, @Nonnull Achievement achievement) {
        if (achievement.isMeta()) {
            return metaChildrenComplete(subject, achievement);
        }
        if (achievement.criteria().isEmpty()) {
            return false;
        }
        for (int i = 0; i < achievement.criteria().size(); i++) {
            if (!progressOf(subject, achievement, i).isCompleted()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Is a meta achievement's set met? A plain capstone needs every child. A grouped one needs
     * {@link Achievement#metaNeeds()} of its counted groups (every counted group when null), never
     * fewer than {@link Achievement#metaAtLeast()}, each holding one earned child; with no group in
     * the count there is nothing to stand on.
     *
     * <p>Asked only to EARN (a cascade, self-heal), never of an achievement already earned, so a
     * count that grows later never takes an earned capstone back.
     */
    private boolean metaChildrenComplete(@Nonnull Subject subject, @Nonnull Achievement achievement) {
        if (!achievement.metaGroups().isEmpty()) {
            MetaCount count = metaCount(subject, achievement);
            return count.needed() > 0 && count.earned() >= count.needed();
        }
        for (String child : achievement.metaChildren()) {
            if (!store.status(subject, child).isUnlocked()) {
                return false;
            }
        }
        return !achievement.metaChildren().isEmpty();
    }

    /** A grouped capstone's reading: counted groups holding an earned child, and how many must. */
    private record MetaCount(int earned, int needed) {
    }

    @Nonnull
    private MetaCount metaCount(@Nonnull Subject subject, @Nonnull Achievement achievement) {
        int counted = 0;
        int earned = 0;
        for (Achievement.MetaGroup group : achievement.metaGroups()) {
            if (!group.isCounted()) {
                continue;
            }
            counted++;
            for (String child : group.children()) {
                if (store.status(subject, child).isUnlocked()) {
                    earned++;
                    break;
                }
            }
        }
        Integer needs = achievement.metaNeeds();
        int needed = needs == null ? counted : needs;
        Integer atLeast = achievement.metaAtLeast();
        if (atLeast != null) {
            needed = Math.max(needed, atLeast);
        }
        return new MetaCount(earned, needed);
    }

    /**
     * How many criteria are met. Total is at least 1, so a bar can divide by it. A grouped capstone
     * counts GROUPS, never the children standing for them, and never reads past full.
     */
    @Nonnull
    public CriterionTally tally(@Nonnull Subject subject, @Nonnull Achievement achievement) {
        if (achievement.isMeta()) {
            if (!achievement.metaGroups().isEmpty()) {
                MetaCount count = metaCount(subject, achievement);
                int total = Math.max(1, count.needed());
                return new CriterionTally(Math.min(count.earned(), total), total);
            }
            int done = 0;
            for (String child : achievement.metaChildren()) {
                if (store.status(subject, child).isUnlocked()) {
                    done++;
                }
            }
            return new CriterionTally(done, Math.max(1, achievement.metaChildren().size()));
        }
        int completed = 0;
        for (int i = 0; i < achievement.criteria().size(); i++) {
            if (progressOf(subject, achievement, i).isCompleted()) {
                completed++;
            }
        }
        return new CriterionTally(completed, Math.max(1, achievement.criteria().size()));
    }

    // ==================== Dispatch ====================

    /** {@link #dispatch} with {@link DispatchOptions#FULL} and no zone. */
    public void dispatch(@Nonnull Subject subject, @Nonnull String kindId, @Nonnull String target,
                         @Nullable String qualifier, long amount) {
        dispatch(subject, kindId, target, qualifier, amount, null, DispatchOptions.FULL);
    }

    /** The full {@code dispatch} for an event whose producer has no record of its own to hand over. */
    public void dispatch(@Nonnull Subject subject, @Nonnull String kindId, @Nonnull String target,
                         @Nullable String qualifier, long amount, @Nullable ZoneRef zone,
                         @Nonnull DispatchOptions options) {
        dispatch(subject, kindId, target, qualifier, amount, zone, options, null);
    }

    /**
     * Feed one progress event to this subject's achievements: advance every matching criterion of
     * every achievement they have not earned yet, and earn any whose criteria that completes.
     *
     * <p>Order of business, and each step is there for a reason:
     * <ol>
     *   <li>the tap fires FIRST, before any criterion is touched, so a counter records the action
     *   even when nothing was listening for it;
     *   <li>the index narrows the work to criteria authored against this kind;
     *   <li>an achievement out of circulation is skipped;
     *   <li>target, qualifier, and zone must all match, before the store is asked anything;
     *   <li>an achievement already earned, or gated shut, is skipped;
     *   <li>an outstanding criterion's own {@code While} must hold ({@link ObjectiveWhile#holds}, asked only
     *   of a criterion that writes one, and with what {@code payload} knows of the moment);
     *   <li>the registered kind decides whether the amount is added or treated as a current value.
     * </ol>
     *
     * @param payload the producer's own record of the moment, read by a criterion's {@code While} and nothing
     *                else here; null when it has none
     */
    public void dispatch(@Nonnull Subject subject, @Nonnull String kindId, @Nonnull String target,
                         @Nullable String qualifier, long amount, @Nullable ZoneRef zone,
                         @Nonnull DispatchOptions options, @Nullable MomentPayload payload) {
        if (options.tapObservers()) {
            try {
                tap.observe(subject, kindId, target, qualifier, amount, zone);
            } catch (Throwable t) {
                warn.accept("progress tap failed for '" + kindId + "': " + t.getMessage());
            }
        }

        List<ObjectiveIndex.Entry> entries = index.forKind(kindId);
        if (entries.isEmpty()) {
            return;
        }
        ObjectiveKind kind = objectiveKinds.kind(kindId);
        if (kind == null) {
            warnOnce("kind:" + kindId, "Objective kind '" + kindId + "' is authored as a criterion but is"
                    + " not part of this engine's vocabulary - those criteria can never progress");
            return;
        }

        boolean changed = false;
        List<Achievement> earned = new ArrayList<>();
        for (ObjectiveIndex.Entry entry : entries) {
            ObjectiveDef criterion = entry.objective();
            // A follow-up fire under an additional id must not re-count a match-all criterion.
            if (options.targetedOnly() && !criterion.hasTarget()) {
                continue;
            }
            Achievement achievement = achievements.get(entry.ownerId());
            if (achievement == null || !achievement.available()) {
                continue;
            }
            // The match first: both are reads, and most criteria of a kind name another target, so the store is
            // asked only about the few this event is for.
            if (!criterion.matches(target, qualifier) || !criterion.matchesZone(zone)) {
                continue;
            }
            if (store.status(subject, achievement.id()).isUnlocked()) {
                continue;
            }
            if (!safeGate(() -> gates.canProgress(subject, achievement), "canProgress", achievement)) {
                continue;
            }

            ObjectiveProgressState state = progressOf(subject, achievement, criterion);
            if (state.isCompleted()) {
                continue;
            }
            // The criterion's own condition, last so a criterion that cannot move asks nothing.
            if (!ObjectiveWhile.holds(subject, criterion, payload)) {
                continue;
            }
            int before = state.current();
            boolean justCompleted = ObjectiveArithmetic.apply(kind, criterion, state, amount);
            if (state.current() == before && !justCompleted) {
                continue;
            }
            store.setCriterionProgress(subject, achievement.id(), criterion.id(), state.current());
            changed = true;
            fireProgressed(achievement, criterion.id(), subject, state, justCompleted);
            if (justCompleted && allCriteriaComplete(subject, achievement)) {
                earned.add(achievement);
            }
        }
        if (changed) {
            store.markDirty(subject);
        }
        for (Achievement achievement : earned) {
            unlock(subject, achievement, UnlockOccasion.JUST_MET);
        }
    }

    // ==================== Earning and collecting ====================

    /**
     * Earn an achievement for this subject: record it, pay whatever lands immediately, cascade to any
     * meta achievement now complete, and re-check the points milestones.
     *
     * <p>Does NOT check the criteria - a caller that wants that calls {@link #allCriteriaComplete}
     * first, and a scripted grant deliberately does not. It DOES ask the consumer's
     * {@link AchievementGates#canUnlock}, which is where a claim only one subject can win is settled.
     *
     * <p>Earned on a {@link UnlockOccasion#STANDING} occasion, which is what a caller outside the
     * engine's own dispatch is doing: the criteria are already met and something is acting on that.
     *
     * @return true when this call earned it
     */
    public boolean unlock(@Nonnull Subject subject, @Nonnull Achievement achievement) {
        return unlock(subject, achievement, UnlockOccasion.STANDING);
    }

    /**
     * Earn it, saying whether the criteria were met in this very moment or whether a standing state
     * is being acted on. The gates see the occasion and the decision is theirs either way; what it
     * buys is a refusal that knows whether it is news (see {@link UnlockOccasion}).
     *
     * @return true when this call earned it
     */
    public boolean unlock(@Nonnull Subject subject, @Nonnull Achievement achievement,
            @Nonnull UnlockOccasion occasion) {
        if (store.status(subject, achievement.id()).isUnlocked()) {
            return false;
        }
        if (!safeGate(() -> gates.canUnlock(subject, achievement, occasion), "canUnlock", achievement)) {
            return false;
        }
        store.setStatus(subject, achievement.id(), AchievementStatus.UNLOCKED);
        store.setUnlockedAt(subject, achievement.id(), now());
        // A pin marks something being worked toward, so an earned achievement gives its slot back.
        store.clearPin(subject, achievement.id());

        // Paid FIRST, announced second: the earn moment lists what the immediate rewards actually
        // handed over, so a rolled table reads as the items it produced rather than its name.
        RewardGrants.GrantOutcome outcome = grant(subject, achievement, achievement.autoRewards());
        fireUnlocked(achievement, subject, achievement.requiresClaim(),
                earnedRows(achievement, outcome));
        if (!achievement.requiresClaim()) {
            store.setStatus(subject, achievement.id(), AchievementStatus.CLAIMED);
            // Settled with no Claim row at all, noted as such: a row added later is then provably owed.
            noteSettled(subject, achievement);
            fireClaimed(achievement, subject, outcome, false);
        }
        // Reported as a change, NOT committed. Earning is something the engine decides rather than
        // something the subject asked for, and it arrives in bulk: a self-heal walks the whole
        // catalogue, cascadeMeta walks a chain of metas off one earn, and a dispatch can earn
        // several at once. A commit per earn turns a login into one write per achievement the
        // subject already has. Collecting is the boundary, and it commits.
        store.markDirty(subject);

        cascadeMeta(subject, achievement.id(), occasion);
        checkMilestones(subject);
        return true;
    }

    /**
     * Collect what an earned achievement still owes. Refuses unless it really is waiting and the
     * consumer says the subject can receive them.
     *
     * @return true when the rewards were paid
     */
    public boolean claim(@Nonnull Subject subject, @Nonnull Achievement achievement) {
        return tryClaim(subject, achievement) != null;
    }

    /**
     * {@link #claim} answering WHAT it paid: the payout's outcome, whose
     * {@link RewardGrants.GrantOutcome#receipt() receipt} is what actually reached the subject - a
     * rolled table as the items it produced - so a surface that presses Collect can list it rather
     * than the authored promise. Null when the claim was refused, on exactly the rules
     * {@code claim} refuses on.
     *
     * <p>It pays {@link #claimRewardsOwed}: every Claim row on a first collect, and only the rows added since
     * on one {@link #offerAddedClaimRewards} reopened. Either way it adds every current row to the record's
     * note of settled rows, which never drops one.
     */
    @Nullable
    public RewardGrants.GrantOutcome tryClaim(@Nonnull Subject subject, @Nonnull Achievement achievement) {
        return attemptClaim(subject, achievement).paid();
    }

    /**
     * {@link #tryClaim} answering WHY when it pays nothing, off the same checks in the same order:
     * {@link ClaimAttempt.Refusal#NOT_WAITING} unless it waits to be collected, and
     * {@link ClaimAttempt.Refusal#NO_ROOM} when the gate says what this collect owes cannot reach the subject now
     * ({@link AchievementGates#canReceiveRewards}; a gate that throws refuses the same way). A surface reads the
     * refusal here rather than asking the bag again, so the line it shows is the reason the payout stopped. A
     * refused press changes nothing.
     */
    @Nonnull
    public ClaimAttempt attemptClaim(@Nonnull Subject subject, @Nonnull Achievement achievement) {
        if (store.status(subject, achievement.id()) != AchievementStatus.UNLOCKED) {
            return ClaimAttempt.refused(ClaimAttempt.Refusal.NOT_WAITING);
        }
        List<RewardSpec> owed = claimRewardsOwed(subject, achievement);
        // The gate weighs what THIS collect pays: on one reopened for added rows, never the rows already paid.
        Achievement asked = owed.size() == achievement.claimRewards().size()
                ? achievement : achievement.withClaimRewards(owed);
        if (!safeGate(() -> gates.canReceiveRewards(subject, asked), "canReceiveRewards", achievement)) {
            return ClaimAttempt.refused(ClaimAttempt.Refusal.NO_ROOM);
        }
        RewardGrants.GrantOutcome outcome = grant(subject, achievement, owed);
        store.setStatus(subject, achievement.id(), AchievementStatus.CLAIMED);
        noteSettled(subject, achievement);
        // Collecting is a subject-owned transaction boundary, so the writes are committed here.
        store.markDirty(subject);
        store.flush(subject);
        fireClaimed(achievement, subject, outcome, true);
        return ClaimAttempt.collected(outcome);
    }

    /**
     * What collecting this achievement would pay this subject now: nothing unless it waits to be collected;
     * every Claim row when its record notes no earlier settle (the first collect); otherwise only rows no
     * settle ever covered, at most as many as the list now holds beyond the most rows one settle covered (the
     * last such rows, since rows are appended), which is what an achievement {@link #offerAddedClaimRewards}
     * reopened holds. A surface listing what Collect pays, or checking the room it needs, reads this.
     */
    @Nonnull
    public List<RewardSpec> claimRewardsOwed(@Nonnull Subject subject, @Nonnull Achievement achievement) {
        if (store.status(subject, achievement.id()) != AchievementStatus.UNLOCKED) {
            return List.of();
        }
        List<String> settled = store.claimRowsSettled(subject, achievement.id());
        return settled == null ? achievement.claimRewards() : ClaimRows.uncovered(achievement.claimRewards(), settled);
    }

    /**
     * Offer this subject the {@code Claim} rows added to an achievement after they settled it: each one their
     * record covers fewer rows than its list now holds goes back to waiting ({@link AchievementStatus#UNLOCKED}),
     * so the achievements page shows Collect and counts it as ready, and {@link #tryClaim} pays only the rows
     * added. Nothing is paid here, nothing is announced, and points, milestones and titles do not move: the
     * achievement stays earned.
     *
     * <p>A record the engine has not noted yet (settled before it noted what each collect paid) is noted here
     * by what it can prove. One earned before its achievement's {@link Achievement#claimAddedOn()} settled on
     * the spot with nothing to collect, so it is noted as covering no row and every row is offered. Any other
     * was collected by hand under rows nobody can know now, so it is noted as covering the list as it stands
     * and nothing is offered; a row added after that is. An achievement no longer catalogued is left alone,
     * and a store that keeps no such note ({@link AchievementProgressStore#claimRowsSettled}) offers nothing.
     *
     * <p>The note never drops a row: a row that leaves the list (its mod missing, an owner override, a reload)
     * and comes back is still covered. One reopened whose added rows have gone again before a collect settles
     * back, and a settled one owing nothing takes the list's retuned rows into its note, so a row appended
     * later is told apart. Reported as a change, never committed: it runs inside {@link #selfHeal}.
     *
     * @return how many achievements it put back to waiting
     */
    public int offerAddedClaimRewards(@Nonnull Subject subject) {
        int reopened = 0;
        boolean wrote = false;
        for (String achievementId : List.copyOf(store.knownAchievementIds(subject))) {
            AchievementStatus status = store.status(subject, achievementId);
            Achievement achievement = achievements.get(achievementId);
            if (!status.isUnlocked() || achievement == null) {
                continue;
            }
            List<RewardSpec> rows = achievement.claimRewards();
            List<String> note = store.claimRowsSettled(subject, achievementId);
            if (note == null) {
                if (status != AchievementStatus.CLAIMED) {
                    continue; // waiting for its first collect, which settles every row
                }
                store.setClaimRowsSettled(subject, achievementId, settledWithNothingToCollect(subject, achievement)
                        ? ClaimRows.none() : ClaimRows.settle(null, rows));
                note = store.claimRowsSettled(subject, achievementId);
                if (note == null) {
                    continue; // a store that cannot keep the note must never reopen: it would at every login
                }
                wrote = true;
            }
            boolean owes = !ClaimRows.uncovered(rows, note).isEmpty();
            if (status == AchievementStatus.CLAIMED && owes) {
                store.setStatus(subject, achievementId, AchievementStatus.UNLOCKED);
                reopened++;
                continue;
            }
            if (owes) {
                continue; // reopened and still waiting to be collected
            }
            if (status == AchievementStatus.UNLOCKED) {
                store.setStatus(subject, achievementId, AchievementStatus.CLAIMED);
                wrote = true;
            }
            List<String> merged = ClaimRows.settle(note, rows);
            if (!merged.equals(note)) {
                store.setClaimRowsSettled(subject, achievementId, merged);
                wrote = true;
            }
        }
        if (wrote || reopened > 0) {
            store.markDirty(subject);
        }
        return reopened;
    }

    /** Add every current Claim row to this record's note of settled rows, which never drops one. */
    private void noteSettled(@Nonnull Subject subject, @Nonnull Achievement achievement) {
        store.setClaimRowsSettled(subject, achievement.id(),
                ClaimRows.settle(store.claimRowsSettled(subject, achievement.id()), achievement.claimRewards()));
    }

    /**
     * Does an unnoted settled record prove nothing was collected? Only when it was earned before its
     * achievement's Claim rows first shipped: it had none then, so it settled on the spot.
     */
    private boolean settledWithNothingToCollect(@Nonnull Subject subject, @Nonnull Achievement achievement) {
        LocalDate since = achievement.claimAddedOn();
        long earnedAt = store.unlockedAt(subject, achievement.id());
        return since != null && earnedAt > 0L
                && earnedAt < since.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
    }

    /**
     * Take an achievement back off a subject: its state, progress, unlock instant, and pin all go,
     * and any meta achievement that no longer stands without it is taken back too.
     *
     * @return true when there was something to take back
     */
    public boolean revoke(@Nonnull Subject subject, @Nonnull String achievementId) {
        if (!store.status(subject, achievementId).isUnlocked()
                && !hasAnyCriterionProgress(subject, achievementId)) {
            return false;
        }
        store.clearAchievement(subject, achievementId);
        for (String parentId : metaParents.getOrDefault(achievementId, List.of())) {
            Achievement parent = achievements.get(parentId);
            // A grouped parent whose every group holding the child still holds an earned one (another year's
            // copy) lost nothing it stands on, so it keeps its earn without asking today's count, which a
            // season added since may have raised: earned stays earned. Any other parent still standing keeps
            // its earn; a plain parent always falls, since it needed the child just taken.
            if (store.status(subject, parentId).isUnlocked() && (parent == null
                    || !(groupsStillHeld(subject, parent, achievementId) || metaChildrenComplete(subject, parent)))) {
                store.clearAchievement(subject, parentId);
            }
        }
        store.markDirty(subject);
        return true;
    }

    /**
     * Does every group of {@code parent} holding {@code revokedId} still hold another earned child? False
     * for a plain capstone, and for a child in none of its groups.
     */
    private boolean groupsStillHeld(@Nonnull Subject subject, @Nonnull Achievement parent,
            @Nonnull String revokedId) {
        boolean inAny = false;
        for (Achievement.MetaGroup group : parent.metaGroups()) {
            if (!group.children().contains(revokedId)) {
                continue;
            }
            inAny = true;
            boolean held = false;
            for (String child : group.children()) {
                if (!child.equals(revokedId) && store.status(subject, child).isUnlocked()) {
                    held = true;
                    break;
                }
            }
            if (!held) {
                return false;
            }
        }
        return inAny;
    }

    /** Any recorded progress on any criterion of this achievement (or its bare legacy key)? */
    private boolean hasAnyCriterionProgress(@Nonnull Subject subject, @Nonnull String achievementId) {
        String prefix = achievementId + AchievementProgressStore.CRITERION_SEPARATOR;
        for (String key : store.progressKeys(subject)) {
            if (key.equals(achievementId) || key.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Take EVERYTHING back off a subject: every achievement's state, progress, unlock instant and
     * pin, and every points milestone. For a tester re-running a session end to end, or an
     * administrator starting somebody over. Reported as one change; nothing here is a payout, so
     * nothing commits.
     *
     * <p>Whether a {@link Achievement#serverFirst() server-first} claim this subject WON is released
     * is not decided here. The {@link FirstClaimStore} seam records who won and offers no release,
     * so whoever installed a durable table releases what it recorded, on its own terms; the
     * library's boot-lifetime default forgets everything at restart anyway.
     *
     * @return how many achievement ids and milestones had a record to wipe
     */
    public int resetAll(@Nonnull Subject subject) {
        int wiped = store.knownAchievementIds(subject).size() + store.knownMilestones(subject).size();
        store.clearAll(subject);
        store.markDirty(subject);
        return wiped;
    }

    /**
     * Earn every meta achievement that was waiting on {@code childId} and is now complete, then keep
     * going for a meta standing on that meta. Bounded by the catalogue size, so a cycle in authored
     * content cannot spin here.
     *
     * <p>Carries the occasion of the earn that set it off: a meta completed by a child earned in
     * this very moment is itself being met in this very moment, and one picked up by a sweep is not.
     */
    private void cascadeMeta(@Nonnull Subject subject, @Nonnull String childId,
            @Nonnull UnlockOccasion occasion) {
        List<String> queue = new ArrayList<>(metaParents.getOrDefault(childId, List.of()));
        int guard = achievements.size() + 1;
        while (!queue.isEmpty() && guard-- > 0) {
            String parentId = queue.remove(0);
            Achievement parent = achievements.get(parentId);
            if (parent == null || !parent.available()) {
                continue;
            }
            if (store.status(subject, parentId).isUnlocked() || !metaChildrenComplete(subject, parent)) {
                continue;
            }
            if (unlock(subject, parent, occasion)) {
                queue.addAll(metaParents.getOrDefault(parentId, List.of()));
            }
        }
    }

    // ==================== Points and milestones ====================

    /** This subject's points total: every earned achievement whose points count. */
    public int points(@Nonnull Subject subject) {
        int total = 0;
        for (Achievement achievement : achievements.values()) {
            if (achievement.countsTowardTotal() && store.status(subject, achievement.id()).isUnlocked()) {
                total += achievement.points();
            }
        }
        return total;
    }

    /** Every point this subject could still earn: what is in circulation and not yet theirs. */
    public int pointsAvailable(@Nonnull Subject subject) {
        int total = 0;
        for (Achievement achievement : achievements.values()) {
            if (achievement.countsTowardTotal() && achievement.available()
                    && !store.status(subject, achievement.id()).isUnlocked()) {
                total += achievement.points();
            }
        }
        return total;
    }

    /**
     * Reach every milestone this subject's total now covers. Idempotent: a milestone already reached
     * is left alone, so calling it after any change (or on login) is safe.
     *
     * @return how many milestones this call reached
     */
    public int checkMilestones(@Nonnull Subject subject) {
        if (milestones.isEmpty()) {
            return 0;
        }
        int total = points(subject);
        int reached = 0;
        for (AchievementMilestone milestone : milestones) {
            if (milestone.threshold() > total
                    || store.milestoneStatus(subject, milestone.threshold()).isUnlocked()) {
                continue;
            }
            store.setMilestoneStatus(subject, milestone.threshold(), AchievementStatus.UNLOCKED);
            grantMilestone(subject, milestone, milestone.autoRewards());
            if (!milestone.requiresClaim()) {
                store.setMilestoneStatus(subject, milestone.threshold(), AchievementStatus.CLAIMED);
            }
            reached++;
        }
        if (reached > 0) {
            // Reported, not committed, for the same reason earning is: this is idempotent
            // maintenance that runs on login and after every earn, so a commit here rides along
            // with each of those. Collecting a milestone is the boundary.
            store.markDirty(subject);
        }
        return reached;
    }

    /** Where a milestone stands for this subject. */
    @Nonnull
    public AchievementStatus milestoneStatus(@Nonnull Subject subject, int threshold) {
        return store.milestoneStatus(subject, threshold);
    }

    /**
     * Collect what a reached milestone still owes.
     *
     * @return true when the rewards were paid
     */
    public boolean claimMilestone(@Nonnull Subject subject, int threshold) {
        return tryClaimMilestone(subject, threshold) != null;
    }

    /**
     * {@link #claimMilestone} answering WHAT it paid: the payout's outcome, whose
     * {@link RewardGrants.GrantOutcome#receipt() receipt} is what actually reached the subject - a
     * rolled table as the items it produced - so a surface that presses Collect on a rung can list
     * it rather than the rung as authored. Null when the claim was refused, on exactly the rules
     * {@link #attemptClaimMilestone} refuses on.
     */
    @Nullable
    public RewardGrants.GrantOutcome tryClaimMilestone(@Nonnull Subject subject, int threshold) {
        return attemptClaimMilestone(subject, threshold).paid();
    }

    /**
     * {@link #tryClaimMilestone} answering WHY when it pays nothing, off the same checks in the same order as
     * {@link #attemptClaim}: {@link ClaimAttempt.Refusal#NOT_WAITING} unless the rung exists and waits to be
     * collected, and {@link ClaimAttempt.Refusal#NO_ROOM} when the gate says its waiting rewards cannot reach the
     * subject now ({@link AchievementGates#canReceiveMilestoneRewards}; a gate that throws refuses the same way). A
     * surface reads the refusal here rather than asking the bag again, so the line it shows is the reason the
     * payout stopped. A refused press changes nothing.
     */
    @Nonnull
    public ClaimAttempt attemptClaimMilestone(@Nonnull Subject subject, int threshold) {
        AchievementMilestone milestone = milestone(threshold);
        if (milestone == null || store.milestoneStatus(subject, threshold) != AchievementStatus.UNLOCKED) {
            return ClaimAttempt.refused(ClaimAttempt.Refusal.NOT_WAITING);
        }
        if (!milestoneFits(subject, milestone)) {
            return ClaimAttempt.refused(ClaimAttempt.Refusal.NO_ROOM);
        }
        RewardGrants.GrantOutcome outcome = grantMilestone(subject, milestone, milestone.claimRewards());
        store.setMilestoneStatus(subject, threshold, AchievementStatus.CLAIMED);
        // Collecting is a subject-owned transaction boundary, so the writes are committed here.
        store.markDirty(subject);
        store.flush(subject);
        return ClaimAttempt.collected(outcome);
    }

    /** The milestone room gate, guarded like every other gate here: a gate that throws is a refusal. */
    private boolean milestoneFits(@Nonnull Subject subject, @Nonnull AchievementMilestone milestone) {
        try {
            return gates.canReceiveMilestoneRewards(subject, milestone);
        } catch (Throwable t) {
            warnOnce("gate:canReceiveMilestoneRewards:" + milestone.threshold(),
                    "the canReceiveMilestoneRewards gate failed for the " + milestone.threshold()
                            + " milestone, so it is treated as a refusal: " + t.getMessage());
            return false;
        }
    }

    /** The milestone at this exact threshold, or null. */
    @Nullable
    public AchievementMilestone milestone(int threshold) {
        for (AchievementMilestone milestone : milestones) {
            if (milestone.threshold() == threshold) {
                return milestone;
            }
        }
        return null;
    }

    // ==================== Pinning ====================

    /**
     * Pin an achievement to the subject's tracker. Dead pins are reclaimed first, so the cap is
     * measured against live ones and a subject looking at two pins is never told they are full.
     *
     * @return false when the id is unknown, out of circulation, already earned, or they are at the cap
     */
    public boolean pin(@Nonnull Subject subject, @Nonnull String achievementId) {
        if (!pinnable(subject, achievementId)) {
            return false;
        }
        prunePins(subject);
        Map<String, Long> pins = store.pins(subject);
        if (!pins.containsKey(achievementId) && pins.size() >= maxPinned) {
            return false;
        }
        store.setPin(subject, achievementId, now());
        store.markDirty(subject);
        return true;
    }

    /**
     * Could this subject pin this achievement, short of the cap? True when it is catalogued, in
     * circulation and not yet earned. {@link #pin} asks it before it counts slots and
     * {@link #prunePins} reclaims every pin it says no to, so the three never drift. A surface that
     * offers Pin only where this answers true (or where a pin is already held, to take off) never
     * offers one {@code pin} refuses for any reason but the cap.
     *
     * <p>It ignores the cap on purpose. A surface at the cap keeps its offer, so the refusal it then
     * shows (the cap) is the true one; and counting slots truly means reclaiming dead pins first,
     * which writes, while this is a read a surface may ask on every paint.
     */
    public boolean pinnable(@Nonnull Subject subject, @Nonnull String achievementId) {
        Achievement achievement = achievements.get(achievementId);
        return achievement != null && achievement.available()
                && !store.status(subject, achievementId).isUnlocked();
    }

    /**
     * Unpin. Returns true when a pin was actually there.
     *
     * <p>Marked dirty exactly as {@link #pin} is: a pin is a display preference rather than
     * progress, but it is SAVED state, and a store that persists one half of a pair and not the
     * other hands the player back a pin they took off.
     */
    public boolean unpin(@Nonnull Subject subject, @Nonnull String achievementId) {
        if (!store.clearPin(subject, achievementId)) {
            return false;
        }
        store.markDirty(subject);
        return true;
    }

    /** The subject's pinned ids, oldest pin first, capped at {@link #maxPinned()}. */
    @Nonnull
    public List<String> pinned(@Nonnull Subject subject) {
        List<Map.Entry<String, Long>> pins = new ArrayList<>(store.pins(subject).entrySet());
        pins.sort(Comparator.comparingLong(Map.Entry::getValue));
        List<String> out = new ArrayList<>(pins.size());
        for (Map.Entry<String, Long> pin : pins) {
            out.add(pin.getKey());
            if (out.size() >= maxPinned) {
                break;
            }
        }
        return out;
    }

    /**
     * Drop pins for achievements that are earned, out of circulation, or no longer catalogued. A pin
     * marks something being worked toward, so one that no longer can be is dead weight - and enough
     * of them fill every slot while the tracker looks empty.
     *
     * @return how many were dropped
     */
    public int prunePins(@Nonnull Subject subject) {
        int dropped = 0;
        for (String achievementId : store.pins(subject).keySet()) {
            if (!pinnable(subject, achievementId) && store.clearPin(subject, achievementId)) {
                dropped++;
            }
        }
        if (dropped > 0) {
            store.markDirty(subject);
        }
        return dropped;
    }

    // ==================== Maintenance ====================

    /**
     * Idempotent per-subject maintenance, safe to run on login and whenever an achievement surface
     * opens: dead pins are reclaimed, anything whose criteria are already met but which was never
     * earned is earned, and the milestones are re-checked.
     *
     * <p>It is also where every outstanding threshold criterion is re-read (see
     * {@link #refreshStatThresholds}), which runs FIRST so anything it completes is earned by the
     * sweep below in the same pass.
     *
     * <p><b>And it is where a RETIRED achievement is given to whoever did the deed before it was
     * retired</b> ({@link Achievement#grantedBy()}, {@link #grantRetired}): one place for every such
     * achievement, asked of the saved records every time, so it does not matter whether the player
     * first logs in on the day of the update or a year after it.
     *
     * <p>Deliberately non-destructive: an achievement whose definition has gone is LEFT alone (it may
     * come back), and nothing already earned is ever taken back. The one thing it revisits on an earned
     * achievement is what is left to collect: {@link #offerAddedClaimRewards} puts one whose Claim list
     * grew since it was settled back to waiting, paying and announcing nothing.
     *
     * <p><b>Skipped outright for a player the owner's system switch has achievements OFF for.</b>
     * The threshold re-read below reads live standing values and the sweep after it EARNS, so on a
     * server with achievements switched off a login would otherwise hand out every level-shaped
     * achievement the player already qualifies for, rewards and all - progress the switch exists to
     * refuse, arriving by the one path a produced moment never takes.
     *
     * @return how many entries changed
     */
    public int selfHeal(@Nonnull Subject subject) {
        if (!systemGate.enabled(ProgressionSystem.ACHIEVEMENT, subject)) {
            return 0;
        }
        int changed = prunePins(subject);
        changed += refreshStatThresholds(subject);
        for (Achievement achievement : List.copyOf(achievements.values())) {
            if (store.status(subject, achievement.id()).isUnlocked()) {
                continue;
            }
            boolean earned = achievement.available()
                    ? allCriteriaComplete(subject, achievement) && unlock(subject, achievement)
                    : grantRetired(subject, achievement);
            if (earned) {
                changed++;
            }
        }
        changed += offerAddedClaimRewards(subject);
        changed += checkMilestones(subject);
        if (changed > 0) {
            store.markDirty(subject);
        }
        return changed;
    }

    /**
     * Give this subject a retired achievement their saved records prove
     * ({@link AchievementGates#grantsRetired}), or do nothing. It goes through {@link #unlock} like
     * any other earn, so it is recorded once, told to the player once, and pays and waits by the same
     * rules. Once it is theirs its criteria are written as met: the moments they counted are gone, and
     * a feat a player holds must not read "0 of 3" where its steps are listed.
     *
     * <p>{@link AchievementGates#canProgress} is asked too, so a {@code Requires} beside the proof (a
     * feature an owner switched off) holds a retired achievement back as it holds a live one, until
     * the self-heal after it opens again.
     */
    private boolean grantRetired(@Nonnull Subject subject, @Nonnull Achievement achievement) {
        if (achievement.grantedBy() == null
                || !safeGate(() -> gates.canProgress(subject, achievement), "canProgress", achievement)
                || !safeGate(() -> gates.grantsRetired(subject, achievement), "grantsRetired", achievement)
                || !unlock(subject, achievement)) {
            return false;
        }
        for (ObjectiveDef criterion : achievement.criteria()) {
            store.setCriterionProgress(subject, achievement.id(), criterion.id(), criterion.amount());
        }
        return true;
    }

    // ==================== Standing-value criteria ====================

    /**
     * Re-read every outstanding {@link ObjectiveKindRegistry#STAT_THRESHOLD} criterion in the
     * catalogue for this subject and apply each reading as a high-water value. A no-op when no
     * factor vocabulary was wired, which leaves the kind purely consumer-fired.
     *
     * <p>A threshold criterion describes a state rather than a moment, so nothing may ever fire to
     * say it was met - hence the engine asking for itself.
     *
     * <p><b>Why this runs at self-heal ONLY, unlike the quest engine's</b>, which also re-reads off
     * the back of a dispatch that moved the same quest. A quest engine's re-check is bounded by the
     * handful of quests one player is CARRYING; here nothing is accepted, so the equivalent
     * piggyback would re-read part of the WHOLE catalogue on every progressing event of every
     * player, forever, to catch a value that will still be there at the next self-heal. Self-heal
     * runs on login and whenever an achievement surface opens, which is every moment the answer is
     * about to be looked at. A consumer that wants it sooner fires the kind itself, exactly as it
     * would for any other.
     *
     * @return how many criteria this call advanced
     */
    public int refreshStatThresholds(@Nonnull Subject subject) {
        if (statProbe == null) {
            return 0;
        }
        int advanced = 0;
        for (Achievement achievement : List.copyOf(achievements.values())) {
            if (!achievement.available() || store.status(subject, achievement.id()).isUnlocked()
                    || !hasStatThreshold(achievement)) {
                continue;
            }
            if (!safeGate(() -> gates.canProgress(subject, achievement), "canProgress", achievement)) {
                continue;
            }
            advanced += refreshStatThresholds(subject, achievement);
        }
        if (advanced > 0) {
            store.markDirty(subject);
        }
        return advanced;
    }

    /** One achievement's threshold criteria. Only ever reached with the probe wired and the gate open. */
    private int refreshStatThresholds(@Nonnull Subject subject, @Nonnull Achievement achievement) {
        int advanced = 0;
        for (ObjectiveDef criterion : achievement.criteria()) {
            if (!StatThresholdProbe.isStatThreshold(criterion)) {
                continue;
            }
            ObjectiveProgressState state = progressOf(subject, achievement, criterion);
            if (state.isCompleted() || !ObjectiveWhile.holds(subject, criterion)) {
                continue;
            }
            int before = state.current();
            boolean justCompleted = ObjectiveArithmetic.applyStanding(objectiveKinds.kind(criterion.kind()),
                    criterion, state, statProbe.valueFor(subject, criterion));
            if (state.current() == before && !justCompleted) {
                continue;
            }
            store.setCriterionProgress(subject, achievement.id(), criterion.id(), state.current());
            advanced++;
            fireProgressed(achievement, criterion.id(), subject, state, justCompleted);
        }
        return advanced;
    }

    /** Does anything here need a stat channel read at all? Answered before the gate is asked. */
    private static boolean hasStatThreshold(@Nonnull Achievement achievement) {
        for (ObjectiveDef criterion : achievement.criteria()) {
            if (StatThresholdProbe.isStatThreshold(criterion)) {
                return true;
            }
        }
        return false;
    }

    // ==================== Internals ====================

    @Nonnull
    private RewardGrants.GrantOutcome grant(@Nonnull Subject subject, @Nonnull Achievement achievement,
                                            @Nonnull List<RewardSpec> rewards) {
        return RewardGrants.grantAll(rewards, subject, "achievement:" + achievement.id(), rewardKinds,
                rewardRetryQueue, warn);
    }

    @Nonnull
    private RewardGrants.GrantOutcome grantMilestone(@Nonnull Subject subject,
                                                     @Nonnull AchievementMilestone milestone,
                                                     @Nonnull List<RewardSpec> rewards) {
        return RewardGrants.grantAll(rewards, subject, "milestone:" + milestone.threshold(), rewardKinds,
                rewardRetryQueue, warn);
    }

    /** Ask a consumer gate, treating a throw as a refusal so a broken gate cannot open one. */
    private boolean safeGate(@Nonnull BooleanSupplier gate, @Nonnull String name,
                             @Nonnull Achievement achievement) {
        try {
            return gate.getAsBoolean();
        } catch (Throwable t) {
            warnOnce("gate:" + name + ":" + achievement.id(), "the " + name + " gate failed for '"
                    + achievement.id() + "', so it is treated as a refusal: " + t.getMessage());
            return false;
        }
    }

    private void fireProgressed(@Nonnull Achievement achievement, @Nonnull String criterionId,
                                @Nonnull Subject subject, @Nonnull ObjectiveProgressState state,
                                boolean justCompleted) {
        if (nativeEvents) {
            AchievementEvents.fireProgressed(achievement.id(), criterionId, subject.id(),
                    state.current(), state.required(), justCompleted, achievement.tags());
        }
    }

    /**
     * What the earn moment lists: everything the immediate rewards actually handed over, plus, for
     * an achievement whose payout WAITS to be collected, what is waiting.
     *
     * <p>An achievement that pays on the spot is a payout, so it lists its receipt and nothing
     * else. One that has to be collected is the same shape as a quest that parks: it is finished,
     * nothing has been handed over yet, and the notice announcing it is the one place a player is
     * told what they have earned. Listing nothing there would announce a reward-bearing
     * achievement as worth only its points, which is what a catalogue of collect-later content
     * reads as when the earn moment can only speak for an empty grant.
     *
     * <p>The two never double up: the collect fires {@code Achievement_Claimed} with its own
     * receipt, so what was promised here is named again as what actually arrived, exactly as a
     * quest reads across {@code Quest_Parked} and {@code Quest_Claimed}.
     */
    @Nonnull
    private static List<RewardSpec> earnedRows(@Nonnull Achievement achievement,
                                               @Nonnull RewardGrants.GrantOutcome outcome) {
        if (!achievement.requiresClaim()) {
            return outcome.receipt();
        }
        List<RewardSpec> waiting = achievement.claimRewards();
        if (waiting.isEmpty()) {
            return outcome.receipt();
        }
        if (outcome.receipt().isEmpty()) {
            return waiting;
        }
        List<RewardSpec> both = new ArrayList<>(outcome.receipt().size() + waiting.size());
        both.addAll(outcome.receipt());
        both.addAll(waiting);
        return both;
    }

    /**
     * It is EARNED, and its immediate rewards are already paid. The icon travels with the moment
     * under the fixed key {@code icon}, because it is the achievement's own - written onto the
     * definition when the catalogue was folded, so nothing downstream has to go looking for one -
     * and so does everything else the fold attached under {@link Achievement#momentArgs()}, beneath
     * the engine's own names. What the earn is worth rides under {@code rewards}, as
     * {@link #earnedRows} composes it: the immediate grant's receipt (a rolled table as the items
     * it produced, an empty roll as no row), and after it whatever still waits to be collected.
     * It is fired AFTER that grant for exactly that reason.
     */
    private void fireUnlocked(@Nonnull Achievement achievement, @Nonnull Subject subject,
                              boolean awaitingClaim, @Nonnull List<RewardSpec> receipt) {
        if (nativeEvents) {
            AchievementEvents.fireUnlocked(achievement.id(), subject.id(), achievement.points(),
                    awaitingClaim, achievement.tags());
        }
        ProgressionFeedbackHook.fire(feedbackHook, warn, "Achievement_Unlocked", subject,
                achievement.momentArgs(),
                "achievement", achievement.id(), "title", achievement.text().titleOr(achievement.id()),
                "icon", achievement.icon(),
                "points", Integer.valueOf(achievement.points()),
                "awaiting_claim", Boolean.valueOf(awaitingClaim),
                "rewards", receipt);
    }

    /**
     * The rewards were paid, either as it was earned or when the subject came to collect them;
     * {@code collected} tells the two apart, so a jingle authored for collecting does not also
     * play over the unlock jingle of one that settled in the same breath. What this grant actually
     * handed over rides under {@code rewards} - the outcome's receipt, whether it was the auto
     * rewards settling as it was earned or the claim rewards the subject came to collect - so a
     * rolled table reads as what it rolled.
     */
    private void fireClaimed(@Nonnull Achievement achievement, @Nonnull Subject subject,
                             @Nonnull RewardGrants.GrantOutcome outcome, boolean collected) {
        if (nativeEvents) {
            AchievementEvents.fireClaimed(achievement.id(), subject.id(), outcome.granted(),
                    outcome.queued(), outcome.failed(), achievement.tags());
        }
        ProgressionFeedbackHook.fire(feedbackHook, warn, "Achievement_Claimed", subject,
                achievement.momentArgs(),
                "achievement", achievement.id(), "title", achievement.text().titleOr(achievement.id()),
                "icon", achievement.icon(),
                "points", Integer.valueOf(achievement.points()),
                "collected", Boolean.valueOf(collected),
                "granted", Integer.valueOf(outcome.granted()),
                "queued", Integer.valueOf(outcome.queued()),
                "failed", Integer.valueOf(outcome.failed()),
                "rewards", outcome.receipt());
    }

    /** Report an authoring mistake that would otherwise repeat on every event exactly once. */
    private void warnOnce(@Nonnull String key, @Nonnull String message) {
        if (warnedOnce.add(key)) {
            warn.accept(message);
        }
    }

    // ==================== Builder ====================

    /**
     * Assembles an {@link AchievementEngine}. Every seam has a working default, so the smallest
     * useful engine is {@code AchievementEngine.builder().build()} - an in-memory store, the built-in
     * objective vocabulary, no rewards, no gates, no milestones.
     */
    public static final class Builder {

        @Nullable private ObjectiveKindRegistry objectiveKinds;
        @Nullable private RewardKindRegistry rewardKinds;
        @Nullable private AchievementProgressStore store;
        private AchievementGates gates = AchievementGates.OPEN;
        private ProgressionSystemGate systemGate = ProgressionSystemGate.OPEN;
        private ProgressDispatchTap tap = ProgressDispatchTap.NONE;
        @Nullable private FactorRegistry factors;
        @Nullable private Function<Subject, FactorContext> factorContext;
        @Nullable private BiConsumer<Subject, String> rewardRetryQueue;
        private ProgressionFeedbackHook feedbackHook = ProgressionFeedbackHook.NONE;
        private Consumer<String> warn = DEFAULT_WARN;
        private LongSupplier clock = System::currentTimeMillis;
        private int maxPinned = DEFAULT_MAX_PINNED;
        private boolean nativeEvents = true;
        private final List<AchievementMilestone> milestones = new ArrayList<>();

        Builder() {
        }

        /** The objective vocabulary content is authored against. Defaults to the built-ins alone. */
        @Nonnull
        public Builder objectiveKinds(@Nullable ObjectiveKindRegistry objectiveKinds) {
            this.objectiveKinds = objectiveKinds;
            return this;
        }

        /** The reward vocabulary. Defaults to empty, which pays nothing and says so. */
        @Nonnull
        public Builder rewardKinds(@Nullable RewardKindRegistry rewardKinds) {
            this.rewardKinds = rewardKinds;
            return this;
        }

        /** Where per-subject state lives. Defaults to an in-memory store that dies with the process. */
        @Nonnull
        public Builder store(@Nullable AchievementProgressStore store) {
            this.store = store;
            return this;
        }

        /** The consumer's say on progressing, earning, being paid, and being seen. Defaults to open. */
        @Nonnull
        public Builder gates(@Nonnull AchievementGates gates) {
            this.gates = gates;
            return this;
        }

        /**
         * The owner's "achievements are switched off for this player" switch, asked before the
         * maintenance pass earns anything on its own. The shared runtime hands in its COMPOSED gate
         * (every registered owner switch, ANDed) so a self-heal and a produced moment are refused
         * by the same answer. Defaults to {@link ProgressionSystemGate#OPEN}: an engine nobody
         * switched off.
         */
        @Nonnull
        public Builder systemGate(@Nonnull ProgressionSystemGate systemGate) {
            this.systemGate = systemGate;
            return this;
        }

        /** A side-channel seeing every tapped progress event. Defaults to nothing watching. */
        @Nonnull
        public Builder dispatchTap(@Nonnull ProgressDispatchTap tap) {
            this.tap = tap;
            return this;
        }

        /**
         * The factor vocabulary the engine reads a standing value through, which is what lets
         * {@link #selfHeal} settle a {@link ObjectiveKindRegistry#STAT_THRESHOLD} criterion for
         * itself rather than waiting for a producer to fire one. Unset leaves that kind purely
         * consumer-fired, exactly like every other kind in the vocabulary.
         *
         * <p>Pair it with {@link #factorContext}: the portable stat reading needs the entity it is
         * being asked about, so a registry with no way to reach one resolves nothing and writes
         * nothing. The same two knobs the quest engine takes, wired with the same two values.
         */
        @Nonnull
        public Builder factors(@Nullable FactorRegistry factors) {
            this.factors = factors;
            return this;
        }

        /**
         * How a subject becomes the context a factor provider reads (the entity, the store, the
         * world). Unset builds an empty context, which is enough for a provider that only needs the
         * authored argument and not enough for one that reads the subject.
         */
        @Nonnull
        public Builder factorContext(@Nullable Function<Subject, FactorContext> factorContext) {
            this.factorContext = factorContext;
            return this;
        }

        /**
         * Where a failed reward's replayable command goes for a later attempt. Leaving it unset means
         * a failed reward is reported and lost rather than queued.
         */
        @Nonnull
        public Builder rewardRetryQueue(@Nullable BiConsumer<Subject, String> rewardRetryQueue) {
            this.rewardRetryQueue = rewardRetryQueue;
            return this;
        }

        /** Where warnings go. Defaults to the library logger, guarded for a log-manager-less test JVM. */
        @Nonnull
        public Builder warn(@Nonnull Consumer<String> warn) {
            this.warn = warn;
            return this;
        }

        /**
         * Where a lifecycle MOMENT goes, for whatever reacts to one. Unlike the outbound native
         * events this is not switchable: a server that suppressed the cross-mod event bus still
         * wants its own toasts and jingles, which are what this carries.
         */
        @Nonnull
        public Builder feedbackHook(@Nonnull ProgressionFeedbackHook feedbackHook) {
            this.feedbackHook = feedbackHook;
            return this;
        }

        /** The clock, in epoch milliseconds. Inject one to exercise unlock instants. */
        @Nonnull
        public Builder clock(@Nonnull LongSupplier clock) {
            this.clock = clock;
            return this;
        }

        /** How many achievements a subject may pin. Defaults to 5; values below 1 are raised to 1. */
        @Nonnull
        public Builder maxPinned(int maxPinned) {
            this.maxPinned = Math.max(1, maxPinned);
            return this;
        }

        /**
         * Whether achievement moments are published on the shared engine event bus. On by default;
         * turn it off for an engine whose moments are nobody else's business.
         */
        @Nonnull
        public Builder nativeEvents(boolean nativeEvents) {
            this.nativeEvents = nativeEvents;
            return this;
        }

        /** Add a points milestone. They are checked lowest threshold first. */
        @Nonnull
        public Builder milestone(@Nonnull AchievementMilestone milestone) {
            milestones.add(milestone);
            milestones.sort(Comparator.comparingInt(AchievementMilestone::threshold));
            return this;
        }

        /** Add several points milestones. */
        @Nonnull
        public Builder milestones(@Nonnull List<AchievementMilestone> milestones) {
            this.milestones.addAll(milestones);
            this.milestones.sort(Comparator.comparingInt(AchievementMilestone::threshold));
            return this;
        }

        @Nonnull
        public AchievementEngine build() {
            return new AchievementEngine(this);
        }
    }

    /** Default warn sink: the library logger, guarded so a log-manager-less test JVM cannot crash. */
    private static final Consumer<String> DEFAULT_WARN =
            message -> SafeLog.warn("[achievement] " + message);
}
