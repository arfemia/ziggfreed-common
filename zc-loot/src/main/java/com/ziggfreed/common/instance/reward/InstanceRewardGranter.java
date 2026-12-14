package com.ziggfreed.common.instance.reward;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import com.ziggfreed.common.command.MissingCommandException;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.loot.GroundSpillSinks;
import com.ziggfreed.common.loot.reward.RewardHandler;
import com.ziggfreed.common.loot.reward.RewardKindRegistry;
import com.ziggfreed.common.loot.reward.RewardKinds;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.subject.PlayerRefSubjectHandle;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.util.CommandExecutor;
import com.ziggfreed.common.util.SafeLog;

/**
 * Grants a list of {@link InstanceReward}s to one player with the BLOCK-FIRST
 * full-inventory guard (the user's "players cannot claim rewards with a full inventory"
 * rule, mirroring hyMMO's paradigm): an {@code ITEM} reward is granted ONLY if it all
 * fits, and lands the way the engine gives a picked-up item ({@link GroundSpillSinks#pickupFits},
 * then {@link GroundSpillSinks#pickupRouted}: the hotbar, storage and backpack, never an armor
 * or utility slot); otherwise it is NOT delivered and is returned in
 * {@link GrantOutcome#pending()} for the caller to hold / re-claim. Currency and command
 * rewards have no space guard and run through the consumer-supplied {@link Sink} (so
 * common imports no currency engine). Non-throwing, isolate-each.
 *
 * <p>A command row deferred from a registered reward kind ({@link InstanceReward#spec}) pays through that
 * kind's own handler on the shared vocabulary ({@link RewardKinds#shared()}) first, at the share the row
 * shows ({@code DeferredRewards.payableSpec}), so it does everything the kind does beside its line (a
 * reputation's worn gain, Cap, bar and rank notice). Its line runs through the sink only when the kind
 * cannot pay it: no live claimer, a handler that throws, or a row the kind does not pay
 * ({@code payableSpec} answers null); never after the kind threw because no command on this server answers to
 * the line ({@link MissingCommandException}), which would only fail the same way twice. Nothing registers for
 * it. What the kind reports handing over (its receipt: a reputation's gain after the worn gear and the Cap)
 * reaches the caller of {@link #grantAllLanded} beside the row, so a toast raised after the press says what
 * really landed. Such a row that did not land because this server has no command its line names is in
 * {@link GrantOutcome#unpaid()}, still owed; one that failed for any other reason is lost, as it always was.
 *
 * <p><b>World thread only</b> (item grants touch the {@link Store}). Each reward is
 * guarded; one failing reward never aborts the rest.
 */
public final class InstanceRewardGranter {

    /** What a payout is labelled with for a kind's handler when its caller names none. */
    private static final String DEFAULT_SOURCE = "claim";

    /**
     * The consumer's executor for the non-item reward kinds (common knows no currency/command engine). A command
     * row a reward kind pays at the press never reaches it.
     */
    public interface Sink {
        /** Grant a currency/token reward. Return true if granted. */
        boolean grantCurrency(@Nonnull String currencyId, int amount,
                              @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store);

        /**
         * Run a console command reward. The granter has already substituted the {@code {amount}}
         * placeholder from the reward quantity; the consumer substitutes any {@code {player}} placeholder
         * (the sink reads the player off the ref it is handed). Return true if run.
         */
        boolean runCommand(@Nonnull String command,
                           @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store);
    }

    /**
     * One reward a grant handed over, and what it landed as. {@code receipt} is what the reward kind that paid
     * the row reported handing over ({@link RewardHandler#grant(RewardSpec, Subject, String, Consumer)}): a
     * reputation's gain after the worn gear and the Cap, and empty when the kind moved nothing (a gain the Cap cut
     * to nothing). It is null when the row paid by itself (an item into the bag, a currency through the sink, a
     * line run), which then landed as the row reads, at its own quantity.
     */
    public record Landed(@Nonnull InstanceReward row, @Nullable List<RewardSpec> receipt) {

        public Landed {
            receipt = receipt == null ? null : List.copyOf(receipt);
        }

        /** True when the row's kind paid it, so {@link #receipt} says what landed. */
        public boolean receipted() {
            return receipt != null;
        }
    }

    private InstanceRewardGranter() {
    }

    /**
     * Grant {@code rewards} to the player behind {@code ref}. Item rewards that do not fit are skipped
     * and collected into {@link GrantOutcome#pending()} (never partially delivered).
     *
     * @param sink the consumer executor for currency/command rewards, or {@code null}
     *             (then those kinds count as failed)
     */
    @Nonnull
    public static GrantOutcome grantAll(@Nonnull List<InstanceReward> rewards,
                                        @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
                                        @Nullable Sink sink) {
        return grantAll(rewards, ref, store, sink, granted -> { });
    }

    /**
     * {@link #grantAll(List, Ref, Store, Sink)}, telling {@code onGranted} each reward as it is handed over (an
     * item that fit, a currency paid, a command run), so a caller knows exactly what reached the player.
     */
    @Nonnull
    public static GrantOutcome grantAll(@Nonnull List<InstanceReward> rewards,
                                        @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
                                        @Nullable Sink sink, @Nonnull Consumer<InstanceReward> onGranted) {
        return grantAll(rewards, ref, store, sink, DEFAULT_SOURCE, onGranted);
    }

    /**
     * {@link #grantAll(List, Ref, Store, Sink, Consumer)}, telling a kind that pays a deferred row
     * ({@link InstanceReward#spec}) that {@code sourceId} paid it: what the payout came from, conventionally
     * the Claim's own {@code source}, as the deferral named it.
     */
    @Nonnull
    public static GrantOutcome grantAll(@Nonnull List<InstanceReward> rewards,
                                        @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
                                        @Nullable Sink sink, @Nonnull String sourceId,
                                        @Nonnull Consumer<InstanceReward> onGranted) {
        return grantAllLanded(rewards, ref, store, sink, sourceId, landed -> onGranted.accept(landed.row()));
    }

    /**
     * {@link #grantAll(List, Ref, Store, Sink, String, Consumer)}, telling {@code onLanded} each reward as it is
     * handed over together with what it landed as ({@link Landed}): the receipt of the kind that paid a deferred
     * row, so a press's toast names the amount that really landed (a reputation's worn gain, its Cap) rather than
     * the row's.
     */
    @Nonnull
    public static GrantOutcome grantAllLanded(@Nonnull List<InstanceReward> rewards,
                                              @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
                                              @Nullable Sink sink, @Nonnull String sourceId,
                                              @Nonnull Consumer<Landed> onLanded) {
        int granted = 0;
        int blocked = 0;
        int failed = 0;
        List<InstanceReward> pending = new ArrayList<>();
        List<InstanceReward> unpaid = new ArrayList<>(0);

        for (InstanceReward r : rewards) {
            try {
                switch (r.kind()) {
                    case ITEM -> {
                        if (handOverWhole(r, ref, store)) {
                            granted++;
                            onLanded.accept(new Landed(r, null));
                        } else {
                            blocked++;
                            pending.add(r);
                        }
                    }
                    case CURRENCY -> {
                        if (sink != null && sink.grantCurrency(r.id(), r.quantity(), ref, store)) {
                            granted++;
                            onLanded.accept(new Landed(r, null));
                        } else {
                            failed++;
                        }
                    }
                    case COMMAND -> {
                        // Substitute the {amount} placeholder from the reward quantity before the sink
                        // runs; the consumer's sink substitutes {player}. Common stays currency/XP-agnostic.
                        String command = r.id().replace(InstanceReward.AMOUNT_PLACEHOLDER,
                                Integer.toString(r.quantity()));
                        List<RewardSpec> receipt = new ArrayList<>();
                        KindPaid byKind = paidThroughKind(r, command, ref, store, sourceId, receipt::add);
                        if (byKind == KindPaid.PAID) {
                            granted++;
                            onLanded.accept(new Landed(r, receipt));
                        } else if (byKind != KindPaid.MISSING && sink != null && sink.runCommand(command, ref, store)) {
                            granted++;
                            onLanded.accept(new Landed(r, null));
                        } else {
                            failed++;
                            if (owed(r, byKind, sink != null, command)) {
                                unpaid.add(r);
                            }
                        }
                    }
                    default -> failed++;
                }
            } catch (Throwable t) {
                failed++;
            }
        }
        return new GrantOutcome(granted, blocked, failed, pending, unpaid);
    }

    /** What paying a deferred row through its kind came to. */
    private enum KindPaid {
        /** The kind paid it. */
        PAID,
        /** The kind has nothing to say about it (no spec, no live claimer, no handler, a row it does not pay). */
        NOT_ITS_OWN,
        /** The kind's handler threw: it could not hand the reward over, and the row's line runs instead. */
        THREW,
        /**
         * The kind's handler threw because this server has no command its line names ({@link MissingCommandException}):
         * the line is not run, since it would only fail the same way and be warned of twice.
         */
        MISSING
    }

    /**
     * Whether the deferred command row {@code r} that did not land is still owed: only when what failed it is that this
     * server has no command its {@code line} names, by name or alias (the kind said so, or the line ran through the
     * sink, {@code lineRan}, and found none, each attempt warned of by the console executor), so a Claim press puts it
     * back for when the command exists. Any other row that did not land is lost, as it always was.
     */
    private static boolean owed(@Nonnull InstanceReward r, @Nonnull KindPaid byKind, boolean lineRan,
            @Nonnull String line) {
        return r.spec() != null
                && (byKind == KindPaid.MISSING || (lineRan && CommandExecutor.missingCommand(line) != null));
    }

    /**
     * Hand the item reward {@code r} over whole, the way the engine gives a picked-up item: only when all of it fits
     * the bag ({@link GroundSpillSinks#pickupFits}: the hotbar, storage and backpack), then into the container the
     * player's own pickup settings choose ({@link GroundSpillSinks#pickupRouted}, the engine's
     * {@code Player.giveItem}). Never an armor or utility slot, which the engine's pickup never fills either: zc-core's
     * combined view ({@code InventoryUtil.give}) runs armor, hotbar, utility, storage, backpack slot by slot, so a
     * reward taken with a full hotbar landed worn, or as a shield in a utility slot the player never looks at.
     *
     * <p>True when all of it went in, and for a row of no quantity (nothing to move, as the combined give answered).
     * False when it would not all fit, the give took less than all of it (raced full between the check and the give:
     * read as not handed over, the whole reward waiting, as the combined give was), or anything threw. Never throws.
     */
    private static boolean handOverWhole(@Nonnull InstanceReward r, @Nonnull Ref<EntityStore> ref,
            @Nonnull Store<EntityStore> store) {
        if (r.quantity() <= 0) {
            return true;
        }
        try {
            if (!GroundSpillSinks.pickupFits(ref, store, List.of(new ItemStack(r.id(), r.quantity())))) {
                return false;
            }
            return GroundSpillSinks.pickupRouted(ref, store).accept(new ItemStack(r.id(), r.quantity()));
        } catch (Throwable t) {
            SafeLog.fine("[claims] the item '" + r.id() + "' could not be handed over, so it waits: " + t.getMessage());
            return false;
        }
    }

    /**
     * Pay the deferred row {@code r} through its kind for the live player at {@code ref}, telling {@code receipt}
     * what it landed as (the kind's receipt, nothing when it moved nothing) once it paid.
     */
    @Nonnull
    private static KindPaid paidThroughKind(@Nonnull InstanceReward r, @Nonnull String line,
            @Nullable Ref<EntityStore> ref, @Nullable Store<EntityStore> store, @Nonnull String sourceId,
            @Nonnull Consumer<RewardSpec> receipt) {
        if (r.spec() == null || ref == null || store == null) {
            return KindPaid.NOT_ITS_OWN;
        }
        Subject claimant = claimant(ref, store);
        if (claimant == null) {
            return KindPaid.NOT_ITS_OWN;
        }
        return payThroughKindAnswer(r, line, RewardKinds.shared(), claimant, sourceId, receipt);
    }

    /** {@link #payThroughKind(InstanceReward, String, RewardKindRegistry, Subject, String, Consumer)}, keeping no receipt. */
    static boolean payThroughKind(@Nonnull InstanceReward r, @Nonnull String line, @Nonnull RewardKindRegistry kinds,
            @Nonnull Subject claimant, @Nonnull String sourceId) {
        return payThroughKind(r, line, kinds, claimant, sourceId, landed -> { });
    }

    /**
     * Pay {@code r} through its kind's handler in {@code kinds}, at the share it shows
     * ({@link DeferredRewards#payableSpec}); true when the handler paid it, and then {@code receipt} hears what it
     * reported handing over, once it returned (a handler that throws has its receipt discarded, as
     * {@link RewardHandler} says). False, and the row's {@code line} then runs, when no handler is registered, the
     * kind does not pay the row, or the handler threw (a reward it could not hand over, so the line still has it to
     * pay, unless the throw was that no command answers to the line).
     */
    static boolean payThroughKind(@Nonnull InstanceReward r, @Nonnull String line, @Nonnull RewardKindRegistry kinds,
            @Nonnull Subject claimant, @Nonnull String sourceId, @Nonnull Consumer<RewardSpec> receipt) {
        return payThroughKindAnswer(r, line, kinds, claimant, sourceId, receipt) == KindPaid.PAID;
    }

    /**
     * {@link #payThroughKind(InstanceReward, String, RewardKindRegistry, Subject, String, Consumer)}, telling a
     * handler that threw apart from a kind with nothing to say about the row, and a throw over a command its line
     * names that this server does not have ({@link KindPaid#MISSING}) apart from any other. A throw is a WARN, except
     * one over a missing command, which is noted at INFO: the console executor's own WARN already named that command
     * for this attempt.
     */
    @Nonnull
    private static KindPaid payThroughKindAnswer(@Nonnull InstanceReward r, @Nonnull String line,
            @Nonnull RewardKindRegistry kinds, @Nonnull Subject claimant, @Nonnull String sourceId,
            @Nonnull Consumer<RewardSpec> receipt) {
        RewardSpec spec = r.spec();
        RewardHandler handler = spec == null ? null : kinds.handler(spec.kind());
        RewardSpec payable = handler == null ? null
                : DeferredRewards.payableSpec(r, handler, claimant.id(), sourceId, line);
        if (payable == null) {
            return KindPaid.NOT_ITS_OWN;
        }
        List<RewardSpec> landed = new ArrayList<>();
        try {
            handler.grant(payable, claimant, sourceId, each -> {
                if (each != null) {
                    landed.add(each);
                }
            });
        } catch (Throwable t) {
            String missing = MissingCommandException.of(t);
            if (missing == null) {
                SafeLog.warn("[claims] a '" + payable.kind() + "' reward from " + sourceId
                        + " could not be paid through its kind, so its line runs instead: " + t.getMessage());
                return KindPaid.THREW;
            }
            SafeLog.info("[claims] a '" + payable.kind() + "' reward from " + sourceId
                    + " could not be paid through its kind: " + t.getMessage());
            return missing.equalsIgnoreCase(CommandExecutor.commandName(line)) ? KindPaid.MISSING : KindPaid.THREW;
        }
        landed.forEach(receipt);
        return KindPaid.PAID;
    }

    /**
     * The live player at {@code ref} as a kind's handler reads one, or null when there is none to pay (the line
     * then runs, so a read that throws costs the kind's pay, never the reward).
     */
    @Nullable
    private static Subject claimant(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        try {
            if (!ref.isValid()) {
                return null;
            }
            PlayerRef player = PlayerAccess.playerRef(store, ref);
            if (player == null || player.getUuid() == null) {
                return null;
            }
            String name = player.getUsername();
            return PlayerRefSubjectHandle.subjectFor(player, name == null ? "" : name);
        } catch (Throwable t) {
            SafeLog.warn("[claims] could not read the claiming player, so a reward kind's row runs its line instead: "
                    + t.getMessage());
            return null;
        }
    }
}
