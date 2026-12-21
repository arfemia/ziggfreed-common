package com.ziggfreed.common.loot.reward;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.command.MissingCommandException;
import com.ziggfreed.common.instance.reward.DeferredRewards;
import com.ziggfreed.common.instance.reward.InstanceReward;
import com.ziggfreed.common.loot.claim.Claim;
import com.ziggfreed.common.loot.claim.ClaimStore;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.progress.gate.GateRuntime;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.util.CommandExecutor;
import com.ziggfreed.common.util.SafeLog;

/**
 * Pays out a list of rewards without ever throwing, and without letting one bad reward cost the
 * player the rest.
 *
 * <p>The rule is per-reward isolation with a fallback. Each reward is attempted on its own; if its
 * handler throws, the engine asks that handler for a replayable console command and hands it to the
 * consumer's retry queue for next connect. A reward that could not be queued (no queue, or the queue
 * failed) counts as lost, with one exception: a reward whose failure is that this server does not have
 * its line's command ({@link MissingCommandException}) is kept for its player as a Claim they collect
 * ({@link #KEPT_PREFIX}, M428), tried again at each press until it lands. That Claim is bounded (one row
 * per distinct line, at most {@link #KEPT_MAX_ROWS}), and a reward it has no room for is lost as any
 * other. The caller sees exactly which happened in the returned {@link GrantOutcome}.
 *
 * <p>That distinction matters more than it looks. Without it, a payout loop aborts at the first
 * failure and every reward after it silently disappears - the player finishes whatever earned the
 * payout and gets part of it, with nothing anywhere saying so.
 *
 * <p>A queued reward is reported on {@code warn}, as is a lost one. A reward that waits because its
 * command is missing is noted at INFO, since the console executor's own WARN already names the missing
 * command for that attempt.
 */
public final class RewardGrants {

    /**
     * What starts the id of the Claim a reward is kept in when its command is missing on this server and
     * it could not be queued ({@code kept:<source>}): one Claim per payout source and player, a second
     * reward kept from the same source joining it ({@link ClaimStore#awardOrTopUp}). Saved data: never
     * respelled.
     */
    public static final String KEPT_PREFIX = "kept:";

    /**
     * The most rows one {@code kept:<source>} Claim holds. A per-kill or per-gather row naming a missing
     * command would otherwise grow it, and rewrite the Claims file, at every roll; a row already held, or
     * one past this many, is kept nowhere and reported lost.
     */
    public static final int KEPT_MAX_ROWS = 32;

    /** The name a kept reward's line is resolved for, filled with the claimer's own at the press. */
    private static final String CLAIMANT = "{player}";

    /**
     * The parameter naming what paid a reward out. Every kind reads the same one - it is what a
     * {@code {source}} placeholder in a command line resolves to, and what a log line names - so it
     * is written once here rather than spelled separately by each payout site.
     */
    public static final String P_SOURCE = "source";

    /**
     * The parameter saying whether a reward is worth waiting for. A reward authored
     * {@code queueifoffline: false} is only worth anything in the moment - a celebration effect, a
     * command that positions the player - so it is dropped rather than parked when nobody is there
     * to receive it. Absent reads as false.
     */
    public static final String P_QUEUE_IF_OFFLINE = "queueifoffline";

    /**
     * What became of a payout pass. {@code granted} reached the player now, {@code queued} will later
     * (on their next connect through the retry queue, or, its command missing on this server, as a Claim
     * they collect, {@link #KEPT_PREFIX}), {@code failed} did not and will not.
     *
     * <p>{@code receipt} is what the {@code granted} rewards ACTUALLY handed over, one spec per
     * thing, as each handler reported it through
     * {@link RewardHandler#grant(RewardSpec, Subject, String, java.util.function.Consumer)}: a kind
     * that pays exactly what it said reports the spec itself, a kind that rolls reports what landed.
     * A toast raised after the payout lists this rather than the authored list, so a rolled table
     * reads as the items it produced and an empty roll adds no row. A queued or failed reward is not
     * in it, because it was not handed over now.
     *
     * <p>{@code unpaid} is each reward counted in {@code failed}, the very spec the pass was handed, in
     * order: what a caller able to ask for it again (a track level's {@code Auto} rewards, re-read from
     * their file at the next pass) remembers as still owed, so the rewards beside it are not paid twice.
     */
    public record GrantOutcome(int granted, int queued, int failed, @Nonnull List<RewardSpec> receipt,
                               @Nonnull List<RewardSpec> unpaid) {

        /** Nothing to pay out. */
        public static final GrantOutcome EMPTY = new GrantOutcome(0, 0, 0);

        public GrantOutcome {
            receipt = List.copyOf(receipt);
            unpaid = List.copyOf(unpaid);
        }

        /** The counts and the receipt, naming no unpaid reward. */
        public GrantOutcome(int granted, int queued, int failed, @Nonnull List<RewardSpec> receipt) {
            this(granted, queued, failed, receipt, List.of());
        }

        /** The three counts with nothing reported handed over, for an outcome that carries no receipt. */
        public GrantOutcome(int granted, int queued, int failed) {
            this(granted, queued, failed, List.of());
        }

        /** True when at least one reward reached the player or is waiting to. */
        public boolean anyDelivered() {
            return granted > 0 || queued > 0;
        }

        /** True when every reward was delivered or queued - nothing was lost. */
        public boolean complete() {
            return failed == 0;
        }

        /**
         * What a toast raised after a payout lists: {@code paid}'s receipt, or nothing at all when
         * there was no payout ({@code paid} null). A hand-in or accept that parks a quest, a
         * refused claim, a settle that never ran - none of them handed anything over, and a toast
         * listing the authored rewards under a gold "complete" headline shows a player things they
         * were not given. The one rule every completion toast reads its rows through.
         */
        @Nonnull
        public static List<RewardSpec> receiptOf(@Nullable GrantOutcome paid) {
            return paid == null ? List.of() : paid.receipt();
        }
    }

    private RewardGrants() {
    }

    /**
     * Grant every reward in {@code rewards} to {@code subject}.
     *
     * <p>Once the OUTERMOST payout on this thread settles, it announces every item its receipt
     * handed over as a {@link LootReceivedEvent} ({@link RewardDeliveries}); a payout nested inside a
     * reward announces nothing of its own.
     *
     * @param sourceId   labels the payout in logs and in any retry command, conventionally
     *                   {@code "<what paid out>:<its id>"}
     * @param kinds      the vocabulary each spec's kind is looked up in
     * @param retryQueue persists a replayable console command for a failed reward; null means there
     *                   is nowhere to queue, so a failure is reported and lost, unless its command is
     *                   missing on this server, when it waits as a bounded Claim ({@link #KEPT_PREFIX})
     * @param warn       where failure reports go
     */
    @Nonnull
    public static GrantOutcome grantAll(@Nonnull List<RewardSpec> rewards, @Nonnull Subject subject,
                                        @Nonnull String sourceId, @Nonnull RewardKindRegistry kinds,
                                        @Nullable BiConsumer<Subject, String> retryQueue,
                                        @Nonnull Consumer<String> warn) {
        if (rewards.isEmpty()) {
            return GrantOutcome.EMPTY;
        }
        RewardDeliveries.enter();
        GrantOutcome outcome = GrantOutcome.EMPTY;
        try {
            outcome = grantEach(rewards, subject, sourceId, kinds, retryQueue, warn);
            return outcome;
        } finally {
            if (RewardDeliveries.leave()) {
                RewardDeliveries.announce(subject, sourceId, outcome.receipt());
            }
        }
    }

    /** The per-reward pass {@link #grantAll} wraps: isolation, the retry fallback, the receipt. */
    @Nonnull
    private static GrantOutcome grantEach(@Nonnull List<RewardSpec> rewards, @Nonnull Subject subject,
                                          @Nonnull String sourceId, @Nonnull RewardKindRegistry kinds,
                                          @Nullable BiConsumer<Subject, String> retryQueue,
                                          @Nonnull Consumer<String> warn) {
        int granted = 0;
        int queued = 0;
        int failed = 0;
        List<RewardSpec> receipt = new ArrayList<>(rewards.size());
        List<RewardSpec> unpaid = new ArrayList<>(0);
        GateQuery query = GateQuery.of(subject);
        for (RewardSpec spec : rewards) {
            // A row's own Requires: a player it refuses is paid nothing for it, which is neither a grant
            // nor a loss.
            if (!pays(spec, query)) {
                continue;
            }
            RewardHandler handler = kinds.handler(spec.kind());
            if (handler == null) {
                failed++;
                unpaid.add(spec);
                warn.accept("[grant] " + sourceId + ": no handler registered for reward kind '"
                        + spec.kind() + "' - nothing was paid out for it");
                continue;
            }
            // The handler writes onto a receipt of its own, kept only once the grant has returned:
            // a reward that throws half-way is queued or reported lost, and whatever it had
            // reported before the throw must not read as handed over.
            List<RewardSpec> handedOver = new ArrayList<>(1);
            try {
                handler.grant(spec, subject, sourceId, handedOver::add);
                granted++;
                receipt.addAll(handedOver);
            } catch (Throwable t) {
                kinds.recordFailure(spec.kind(), t.getMessage());
                // Only a command this server does not have is worth keeping as a Claim: it may yet be
                // installed. Any other failure is queued or lost exactly as before.
                String missing = MissingCommandException.of(t);
                if (queueRetry(spec, subject, sourceId, handler, retryQueue, missing != null, warn)
                        || (missing != null && keepAsClaim(spec, subject, sourceId, kinds, missing))) {
                    queued++;
                    continue;
                }
                failed++;
                unpaid.add(spec);
                warn.accept("[grant] " + sourceId + ": reward lost (" + spec.kind() + "): " + t.getMessage());
            }
        }
        return new GrantOutcome(granted, queued, failed, receipt, unpaid);
    }

    /**
     * Does {@code spec}'s own {@code Requires} ({@link RewardSpec#requires()}) let the player {@code query} asks about be
     * paid for it? A row writing none pays everyone. The one question {@link #grantAll} asks of each row and every
     * listing asks through {@link #payableTo}, so a page never shows a row the payout would refuse.
     */
    public static boolean pays(@Nonnull RewardSpec spec, @Nonnull GateQuery query) {
        return StoreGates.passes(spec.requires(), query);
    }

    /**
     * The rows of {@code rewards} that would pay {@code viewer} now, in order: each row whose own {@code Requires}
     * refuses them left out, exactly as {@link #grantAll} pays it nothing (and as the fold already leaves out a row whose
     * mod is missing). What a surface listing rewards before payment shows (a quest, a task, a board's contract, an
     * achievement), so nothing is listed that Collect will not pay and a row that would pay is listed as before.
     * The list itself when no row writes a gate.
     */
    @Nonnull
    public static List<RewardSpec> payableTo(@Nonnull List<RewardSpec> rewards, @Nonnull Subject viewer) {
        GateQuery query = null;
        List<RewardSpec> out = null;
        for (int i = 0; i < rewards.size(); i++) {
            RewardSpec spec = rewards.get(i);
            if (spec == null || spec.requires() == null) {
                if (out != null) {
                    out.add(spec);
                }
                continue;
            }
            if (query == null) {
                query = GateQuery.of(viewer);
            }
            if (pays(spec, query)) {
                if (out != null) {
                    out.add(spec);
                }
            } else if (out == null) {
                out = new ArrayList<>(rewards.subList(0, i));
            }
        }
        return out == null ? rewards : out;
    }

    /**
     * Does {@code subject} hold already everything {@code rewards} would give ({@link RewardHandler#held}, each asked of
     * its kind's handler in {@code kinds})? What a payout that charges first asks, so a price is never taken for
     * nothing: false for an empty list, a kind nothing handles, or any one reward that would give something.
     */
    public static boolean heldAll(@Nonnull List<RewardSpec> rewards, @Nonnull Subject subject,
            @Nonnull RewardKindRegistry kinds) {
        if (rewards.isEmpty()) {
            return false;
        }
        for (RewardSpec spec : rewards) {
            RewardHandler handler = spec == null ? null : kinds.handler(spec.kind());
            if (handler == null) {
                return false;
            }
            try {
                if (!handler.held(spec, subject)) {
                    return false;
                }
            } catch (RuntimeException | LinkageError e) {
                return false; // a kind that cannot tell sells as before
            }
        }
        return true;
    }

    /**
     * The gate's reason token for the first of {@code rewards} whose own {@code Requires}
     * ({@link RewardSpec#requires()}) refuses {@code subject}, or null when every reward would pay them: what a
     * payout that charges first asks before it charges, since {@link #grantAll} pays a refused reward nothing.
     * Asked as {@link #grantAll} asks it.
     */
    @Nullable
    public static String firstRowFailure(@Nonnull List<RewardSpec> rewards, @Nonnull Subject subject) {
        GateQuery query = null;
        for (RewardSpec spec : rewards) {
            if (spec == null || spec.requires() == null) {
                continue;
            }
            if (query == null) {
                query = GateQuery.of(subject);
            }
            String failed = GateRuntime.evaluator().check(spec.requires(), query).firstFailure();
            if (failed != null) {
                return failed;
            }
        }
        return null;
    }

    /**
     * The same pass with the two questions every payout site was asking in front of it folded in:
     * whether a reward should even be attempted with nobody there to receive it, and what it should
     * say paid it out.
     *
     * <p>Both are statements about the REWARD rather than about whoever is granting it, so asking
     * them here is what keeps them meaning one thing. The alternative is each payout site (or worse,
     * each handler) remembering to ask, which is how one of them stops asking and a flag quietly
     * means nothing on that path.
     *
     * @param playerOnline whether the receiving player is here right now; false drops the rewards
     *                     authored {@link #P_QUEUE_IF_OFFLINE} false before any handler sees them
     */
    @Nonnull
    public static GrantOutcome grantAll(@Nonnull List<RewardSpec> rewards, @Nonnull Subject subject,
                                        @Nonnull String sourceId, @Nonnull RewardKindRegistry kinds,
                                        boolean playerOnline,
                                        @Nullable BiConsumer<Subject, String> retryQueue,
                                        @Nonnull Consumer<String> warn) {
        return grantAll(stamped(deliverable(rewards, playerOnline, sourceId, warn), sourceId),
                subject, sourceId, kinds, retryQueue, warn);
    }

    /**
     * The rewards a pass should even attempt. Everything, when the player is here; when they are
     * not, everything EXCEPT the ones authored {@link #P_QUEUE_IF_OFFLINE} false, each dropped with
     * one warning naming what was skipped and why.
     *
     * <p>Package-private: the only caller is the {@code playerOnline} {@link #grantAll} overload
     * above, which folds it in front of {@link #stamped}. {@code stamped} stays public - a test
     * exercises it on its own to pin the source-stamping rule in isolation - but this one has no
     * caller that needs to ask the question by itself.
     */
    @Nonnull
    static List<RewardSpec> deliverable(@Nonnull List<RewardSpec> rewards, boolean playerOnline,
                                        @Nonnull String sourceId, @Nonnull Consumer<String> warn) {
        if (playerOnline) {
            return rewards;
        }
        List<RewardSpec> out = new ArrayList<>(rewards.size());
        for (RewardSpec spec : rewards) {
            if (spec == null) {
                continue;
            }
            if (spec.flagParam(P_QUEUE_IF_OFFLINE, false)) {
                out.add(spec);
            } else {
                warn.accept("[grant] " + sourceId + ": skipping a '" + spec.kind()
                        + "' reward, because the player is offline and it is authored"
                        + " queueIfOffline: false");
            }
        }
        return out;
    }

    /**
     * The rewards with the real payout source written onto them, so a log line and a
     * {@code {source}} placeholder name what actually paid out rather than the word the handler was
     * registered under. A reward that already names its own source keeps it.
     */
    @Nonnull
    public static List<RewardSpec> stamped(@Nonnull List<RewardSpec> rewards, @Nonnull String sourceId) {
        List<RewardSpec> out = new ArrayList<>(rewards.size());
        for (RewardSpec spec : rewards) {
            if (spec == null) {
                continue;
            }
            out.add(spec.param(P_SOURCE) == null ? spec.with(P_SOURCE, sourceId) : spec);
        }
        return out;
    }

    /**
     * Try to turn a failed reward into a queued retry. False when the handler offers no replayable
     * form, there is nowhere to queue it, or the queue itself failed - all three mean the reward is
     * lost, and all three are reported, unless its command is missing ({@code commandMissing}), when it
     * then tries {@link #keepAsClaim}. A queued reward is reported on {@code warn}, or at INFO when its
     * command is missing, since the console executor's WARN already named that command for this attempt.
     */
    private static boolean queueRetry(@Nonnull RewardSpec spec, @Nonnull Subject subject,
                                      @Nonnull String sourceId, @Nonnull RewardHandler handler,
                                      @Nullable BiConsumer<Subject, String> retryQueue,
                                      boolean commandMissing, @Nonnull Consumer<String> warn) {
        if (retryQueue == null) {
            return false;
        }
        String command;
        try {
            command = handler.retryCommand(spec, subject, sourceId);
        } catch (Throwable t) {
            warn.accept("[grant] " + sourceId + ": could not build a retry for '" + spec.kind()
                    + "': " + t.getMessage());
            return false;
        }
        if (command == null || command.isBlank()) {
            return false;
        }
        try {
            retryQueue.accept(subject, command);
            String queued = "[grant] " + sourceId + ": reward '" + spec.kind()
                    + "' failed and was queued for next connect: " + command;
            if (commandMissing) {
                SafeLog.info(queued);
            } else {
                warn.accept(queued);
            }
            return true;
        } catch (Throwable t) {
            warn.accept("[grant] " + sourceId + ": retry queue also failed: " + t.getMessage());
            return false;
        }
    }

    /**
     * Keep a reward whose command this server does not have ({@code missing}), and which could not be
     * queued, for its player as a Claim they collect ({@code kept:<source>}, {@link #KEPT_PREFIX}): the
     * reward deferred as every Claim defers one ({@link DeferredRewards#fromSpecs}, its kind's replayable
     * line with the spec kept for the press to pay through), so the Claims press tries it again and puts it
     * back while it still does not land. What a server with no retry queue (one running the library alone)
     * does instead of losing it.
     *
     * <p>False, with nothing written, when the kind has no replayable form, its line names another command
     * than the missing one, the player's {@code kept:<source>} Claim already holds that very row or
     * {@link #KEPT_MAX_ROWS} rows, or the Claim could not be written; the reward is then lost, and the caller
     * reports it. So a per-kill row naming a missing command keeps one row and rewrites the Claims file once,
     * not at every kill. Never throws.
     */
    private static boolean keepAsClaim(@Nonnull RewardSpec spec, @Nonnull Subject subject,
                                       @Nonnull String sourceId, @Nonnull RewardKindRegistry kinds,
                                       @Nonnull String missing) {
        try {
            List<InstanceReward> rows = DeferredRewards.fromSpecs(List.of(spec), kinds,
                    Subject.of(subject.id(), CLAIMANT), sourceId, null);
            if (rows.isEmpty() || !missing.equalsIgnoreCase(CommandExecutor.commandName(rows.get(0).id()))) {
                return false;
            }
            String id = KEPT_PREFIX + sourceId;
            for (Claim held : ClaimStore.shared().list(subject.id())) {
                if (held.is(id) && (held.rewards().size() >= KEPT_MAX_ROWS
                        || held.rewards().containsAll(rows))) {
                    return false;
                }
            }
            long now = System.currentTimeMillis();
            Claim claim = new Claim(id, sourceId, null, List.of(), null, rows, now);
            if (!ClaimStore.shared().awardOrTopUp(subject.id(), claim, null, claim.id(), now)) {
                return false;
            }
            SafeLog.info("[grant] " + sourceId + ": reward '" + spec.kind() + "' did not land (no command '"
                    + missing + "' on this server), so it waits as a Claim for the player to collect");
            return true;
        } catch (Throwable t) {
            SafeLog.fine("[grant] " + sourceId + ": reward '" + spec.kind() + "' could not wait as a Claim: "
                    + t.getMessage());
            return false;
        }
    }
}
