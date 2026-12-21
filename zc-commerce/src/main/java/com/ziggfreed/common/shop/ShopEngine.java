package com.ziggfreed.common.shop;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.commerce.CommerceStore;
import com.ziggfreed.common.commerce.CommerceStores;
import com.ziggfreed.common.cost.Cost;
import com.ziggfreed.common.cost.CostEngine;
import com.ziggfreed.common.loot.reward.LootRewardKinds;
import com.ziggfreed.common.loot.reward.RewardGrants;
import com.ziggfreed.common.loot.reward.RewardKindRegistry;
import com.ziggfreed.common.loot.reward.RewardKinds;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.progress.gate.GateEvaluator;
import com.ziggfreed.common.progress.gate.GateRefusal;
import com.ziggfreed.common.rotation.PoolSeed;
import com.ziggfreed.common.rotation.RerollSpec;
import com.ziggfreed.common.rotation.SelectionStrategies;
import com.ziggfreed.common.rotation.SelectionStrategy;
import com.ziggfreed.common.rotation.SlotRerollEngine;
import com.ziggfreed.common.rotation.WeightedSlotDraw;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.util.PeriodMath;
import com.ziggfreed.common.util.SafeLog;

/**
 * Buying something: what stops it, and the one order it happens in.
 *
 * <p><b>The engine's whole job is ORDERING and transactionality.</b> Every step is somebody else's
 * authority, asked in the one sequence that cannot leave a buyer short:
 *
 * <ol>
 *   <li><b>gate</b> - the offer is enabled, and the shared {@link GateEvaluator} passes its
 *       storefront's lock ({@link ShopOffer#storefrontRequires()}) and then its own {@code Requires}
 *       block. Requirements are factors everywhere, evaluated by the same machinery a quest accept
 *       uses, so a shop lock and a quest lock mean the same thing. Then every reward row's own
 *       {@code Requires} ({@link RewardGrants#firstRowFailure}): the grant pays a row it refuses nothing, so
 *       a buyer one refuses is refused here, with that gate's token, before any price is taken.</li>
 *   <li><b>limits</b> - the commerce store's counts against the offer's own
 *       {@link PurchaseLimits}, using ONE day number threaded through the whole purchase; and an offer whose every
 *       reward the buyer holds already ({@link RewardGrants#heldAll}: a pick they own) reads as bought as often as
 *       it may be, so nothing is ever sold twice.</li>
 *   <li><b>afford</b> - {@link CostEngine#check}, naming the first shortfall.</li>
 *   <li><b>room</b> - ONE batch fit probe over the whole reward list
 *       ({@link LootRewardKinds#canAddAll}). Asking per reward asks each about the same last free
 *       slot; asking once is what makes "come back with room" honest.</li>
 *   <li><b>drain</b> - {@link CostEngine#drain}, which answers a receipt of what it took.</li>
 *   <li><b>grant</b> - ONE call to {@link RewardGrants#grantAll}, the library's single issuance
 *       pass over the shared kind table. There is no grant loop here and nothing switches on a
 *       reward kind.</li>
 *   <li><b>refund</b> - if NOTHING was deliverable, the receipt goes back and the purchase does not
 *       count. A buyer can never pay for zero value.</li>
 *   <li><b>record</b> - the purchase lands on the store against the same day number step two
 *       read.</li>
 * </ol>
 *
 * <p><b>A refusal is a TOKEN, never a sentence.</b> Turning {@code "limit:daily"} or
 * {@code "cost:currency:bounty_token"} into words a player reads is the consumer's job, because
 * only the consumer knows their language and its own wording. A gate refusal is passed through
 * exactly as the shared evaluator worded it.
 */
public final class ShopEngine {

    /** The offer is switched off. */
    public static final String REASON_DISABLED = "disabled";

    /** Nothing answers to that offer id. */
    public static final String REASON_UNKNOWN_OFFER = "unknown_offer";

    /** Already bought as many times today as the offer allows. */
    public static final String REASON_LIMIT_DAILY = "limit:daily";

    /** Already bought as many times as the offer will ever allow. */
    public static final String REASON_LIMIT_TOTAL = "limit:total";

    /** Prefix of the token naming the currency the buyer is short of. */
    public static final String REASON_SHORT_CURRENCY = "cost:currency:";

    /** Prefix of the token naming the item the buyer is short of. */
    public static final String REASON_SHORT_ITEM = "cost:item:";

    /** The rewards would not fit in the buyer's inventory. */
    public static final String REASON_NO_ROOM = "no_room";

    /** The price could not be taken after all, so nothing was bought. */
    public static final String REASON_CANNOT_PAY = "cannot_pay";

    /** Every reward failed and could not be queued, so the price was given back. */
    public static final String REASON_REFUNDED = "refunded";

    /** The shelf offers no reroll at all. */
    public static final String REASON_NO_REROLL = "no_reroll";

    /** Every reroll this period has been spent. */
    public static final String REASON_REROLL_CAP = "reroll:cap";

    /** There is nothing different to swap in, so nothing was charged. */
    public static final String REASON_NO_ALTERNATIVE = "reroll:no_alternative";

    /** The reroll price could not be paid. */
    public static final String REASON_REROLL_CANNOT_PAY = "reroll:cannot_pay";

    /** Whether a purchase may go ahead, and what stopped it if not. */
    public record PurchaseCheck(boolean ok, @Nullable String reason) {

        /** Nothing is in the way. */
        public static final PurchaseCheck OK = new PurchaseCheck(true, null);

        /** Refused, naming what refused it. */
        @Nonnull
        public static PurchaseCheck refused(@Nonnull String reason) {
            return new PurchaseCheck(false, reason);
        }
    }

    /**
     * What happened. {@code grants} is null when the purchase never got as far as paying out; when
     * it is not, its three counts are the only record of what reached the buyer, what is waiting
     * for their next connect, and what was lost, and its {@code receipt} is what the buyer was
     * actually handed - a rolled table as the items it produced - which is what a toast raised
     * after the purchase lists.
     */
    public record PurchaseOutcome(boolean ok, @Nullable String reason,
            @Nullable RewardGrants.GrantOutcome grants, @Nonnull Cost charged) {

        /** Refused before anything was charged. */
        @Nonnull
        public static PurchaseOutcome refused(@Nonnull String reason) {
            return new PurchaseOutcome(false, reason, null, Cost.FREE);
        }

        /** True when some rewards are waiting for the buyer's next connect. */
        public boolean anyQueued() {
            return grants != null && grants.queued() > 0;
        }
    }

    /** What a shelf reroll did: the position it changed, what left it, and what took its place. */
    public record RerollResult(boolean ok, @Nullable String reason, int position,
            @Nullable String replacedId, @Nullable String newId) {

        /** Refused, naming what refused it. Nothing was charged. */
        @Nonnull
        public static RerollResult refused(@Nonnull String reason, int position) {
            return new RerollResult(false, reason, position, null, null);
        }
    }

    private final ShopCatalog catalog;
    private final CostEngine costs;
    private final GateEvaluator gates;
    private final Supplier<RewardKindRegistry> kinds;
    private final Supplier<CommerceStore> store;
    @Nullable private final BiConsumer<Subject, String> retryQueue;
    private final Consumer<String> warn;
    private final Consumer<String> info;

    private ShopEngine(@Nonnull Builder b) {
        this.catalog = b.catalog;
        this.costs = b.costs;
        this.gates = b.gates;
        this.kinds = b.kinds;
        this.store = b.store;
        this.retryQueue = b.retryQueue;
        this.warn = b.warn;
        this.info = b.info;
    }

    /** The offers this engine sells. */
    @Nonnull
    public ShopCatalog catalog() {
        return catalog;
    }

    /** The price authority every purchase charges through. */
    @Nonnull
    public CostEngine costs() {
        return costs;
    }

    /** The day number an instant belongs to, which every limit is counted against. */
    public static long epochDay(long nowMs) {
        return Math.floorDiv(nowMs, PeriodMath.DAY_MS);
    }

    // ==================== Check ====================

    /**
     * May {@code subject} buy {@code offer} right now? Every step of the purchase that can refuse,
     * asked without charging or granting anything, in the same order the purchase asks them.
     *
     * @param nowMs the clock, injected so a check and the purchase that follows agree about which
     *              day it is
     */
    @Nonnull
    public PurchaseCheck canPurchase(@Nonnull Subject subject, @Nonnull ShopOffer offer, long nowMs) {
        if (!offer.enabled()) {
            return PurchaseCheck.refused(REASON_DISABLED);
        }
        String storefrontFailure = gates.firstFailure(subject, offer.storefrontRequires());
        if (storefrontFailure != null) {
            return PurchaseCheck.refused(storefrontFailure);
        }
        String gateFailure = gates.firstFailure(subject, offer.requires());
        if (gateFailure != null) {
            return PurchaseCheck.refused(gateFailure);
        }
        // A reward row's own Requires: the grant would pay a row it refuses nothing, so the price is never
        // taken for it. The purchase is refused with that gate's token.
        String rowFailure = RewardGrants.firstRowFailure(offer.rewards(), subject);
        if (rowFailure != null) {
            return PurchaseCheck.refused(rowFailure);
        }
        PurchaseCheck limits = checkLimits(subject, offer, epochDay(nowMs));
        if (!limits.ok()) {
            return limits;
        }
        // Every reward something the buyer holds already (a pick they own): the price would buy nothing, so it reads
        // as an offer bought as often as it may be, on every surface that sells it.
        if (RewardGrants.heldAll(offer.rewards(), subject, kinds.get())) {
            return PurchaseCheck.refused(REASON_LIMIT_TOTAL);
        }
        Cost price = priceFor(subject, offer);
        CostEngine.Affordability afford = costs.check(subject, price);
        if (!afford.ok()) {
            return PurchaseCheck.refused(shortfallReason(afford));
        }
        if (!LootRewardKinds.canAddAll(offer.rewards(), subject)) {
            return PurchaseCheck.refused(REASON_NO_ROOM);
        }
        return PurchaseCheck.OK;
    }

    /**
     * EVERY unmet gate requirement standing between {@code subject} and {@code offer}, as the shared
     * evaluator's structured records: the storefront's lock first, then the offer's own
     * {@code Requires}, the order {@link #canPurchase} asks them in. Empty when both gates pass, which
     * says nothing about the other checks ({@link #canPurchase} still owns the decision), so this is the
     * DETAIL read for a locked offer's lines, never a second purchase authority. Unlike the token
     * {@link #canPurchase} answers, a record keeps what the requirement asks for (a factor's
     * {@code Param} and bounds), so a reputation rank reads by its name.
     */
    @Nonnull
    public List<GateRefusal> gateRefusals(@Nonnull Subject subject, @Nonnull ShopOffer offer) {
        List<GateRefusal> refusals = new ArrayList<>(gates.allRefusals(subject, offer.storefrontRequires()));
        refusals.addAll(gates.allRefusals(subject, offer.requires()));
        return refusals;
    }

    /** The limits half on its own, for a listing that greys out what is already spent. */
    @Nonnull
    public PurchaseCheck checkLimits(@Nonnull Subject subject, @Nonnull ShopOffer offer, long epochDay) {
        PurchaseLimits limits = offer.limits();
        if (limits == null || limits.isOpen()) {
            return PurchaseCheck.OK;
        }
        CommerceStore state = store.get();
        if (!state.recordsPurchases()) {
            // The store cannot count, so the limits cannot hold. Say so rather than pretending.
            warn.accept("[shop] '" + offer.offerId() + "' authors purchase limits but this server's "
                    + "commerce store keeps no counts, so they do not apply");
            return PurchaseCheck.OK;
        }
        if (limits.totalReached(state.purchasesTotal(subject, offer.offerId()))) {
            return PurchaseCheck.refused(REASON_LIMIT_TOTAL);
        }
        if (limits.dailyReached(state.purchasesToday(subject, offer.offerId(), epochDay))) {
            return PurchaseCheck.refused(REASON_LIMIT_DAILY);
        }
        return PurchaseCheck.OK;
    }

    /**
     * What this subject would pay for this offer right now: the authored price grown by however
     * many they have already bought. The ONE place scaling is applied, so a chip a buyer reads and
     * the amount they are charged cannot differ.
     */
    @Nonnull
    public Cost priceFor(@Nonnull Subject subject, @Nonnull ShopOffer offer) {
        Cost authored = offer.cost();
        if (authored.scaling() == null) {
            return authored;
        }
        return authored.scaled(store.get().purchasesTotal(subject, offer.offerId()));
    }

    // ==================== Purchase ====================

    /** {@link #purchase(Subject, ShopOffer, long)} for an offer named by id. */
    @Nonnull
    public PurchaseOutcome purchase(@Nonnull Subject subject, @Nonnull String offerId, long nowMs) {
        ShopOffer offer = catalog.offer(offerId);
        if (offer == null) {
            return PurchaseOutcome.refused(REASON_UNKNOWN_OFFER);
        }
        return purchase(subject, offer, nowMs);
    }

    /**
     * Run the whole purchase. Charges nothing when it refuses, and gives back what it charged when
     * nothing at all could be delivered. A reward that waits (queued for the buyer's next connect,
     * or, its command missing on this server, kept as a Claim they collect) counts as delivered.
     *
     * @param nowMs the clock, injected: ONE day number is read from it and threaded through the
     *              limit check and the record, so a purchase spanning midnight cannot check
     *              yesterday's count and record against today's
     */
    @Nonnull
    public PurchaseOutcome purchase(@Nonnull Subject subject, @Nonnull ShopOffer offer, long nowMs) {
        long day = epochDay(nowMs);
        PurchaseCheck check = canPurchase(subject, offer, nowMs);
        if (!check.ok()) {
            return PurchaseOutcome.refused(check.reason() == null ? REASON_CANNOT_PAY : check.reason());
        }

        Cost price = priceFor(subject, offer);
        CostEngine.Receipt receipt = costs.drain(subject, price);
        if (!receipt.ok()) {
            return PurchaseOutcome.refused(REASON_CANNOT_PAY);
        }

        String sourceId = "shop:" + offer.offerId();
        List<RewardSpec> rewards = offer.rewards();
        RewardGrants.GrantOutcome grants =
                RewardGrants.grantAll(rewards, subject, sourceId, kinds.get(), retryQueue, warn);

        if (!rewards.isEmpty() && !grants.anyDelivered()) {
            costs.refund(subject, receipt);
            warn.accept("[shop] " + sourceId + ": every reward failed, so the price was refunded");
            return new PurchaseOutcome(false, REASON_REFUNDED, grants, Cost.FREE);
        }

        store.get().recordPurchase(subject, offer.offerId(), day);
        info.accept("[shop] " + sourceId + ": granted=" + grants.granted()
                + " queued=" + grants.queued() + " failed=" + grants.failed());
        return new PurchaseOutcome(true, null, grants, receipt.paid());
    }

    // ==================== The rotating shelf ====================

    /**
     * What {@code shelf} is showing at {@code nowMs}, the same for every buyer.
     *
     * <p>Pure: the candidates are drawn by the shelf's registered selection strategy against a seed
     * folded from the shelf id and the period, and answered in slot order. No state is read or
     * written, so every player sees the same shelf and a restart changes nothing.
     */
    @Nonnull
    public List<ShopOffer> activeShelf(@Nonnull ShopShelf shelf, long nowMs) {
        return drawShelf(shelf, nowMs).items();
    }

    /**
     * {@link #activeShelf} with the per-position slot that produced each entry, for a caller about to
     * reroll one of them.
     */
    @Nonnull
    public WeightedSlotDraw.DrawResult<ShopOffer> drawShelf(@Nonnull ShopShelf shelf, long nowMs) {
        SelectionStrategy strategy = SelectionStrategies.forSpec(shelf.selection());
        if (strategy == null) {
            warn.accept("[shop] shelf '" + shelf.shelfId() + "' asks for selection type '"
                    + shelf.selection().type() + "', which nothing registered, so it shows nothing");
            return WeightedSlotDraw.DrawResult.empty();
        }
        List<ShopOffer> candidates = shelfCandidates(shelf);
        long period = shelf.rotation().periodIndex(nowMs);
        long seed = PoolSeed.mix(shelf.shelfId(), period, 0);
        return strategy.draw(candidates, shelf.slots(), ShopOffer::offerId, ShopOffer::poolWeight,
                SHELF_MATCHER, seed, shelf.defaultCount());
    }

    /**
     * {@link #activeShelf} with this buyer's own re-rolled positions laid over it, which is what the
     * shelf actually shows THEM.
     */
    @Nonnull
    public List<ShopOffer> activeShelfFor(@Nonnull Subject subject, @Nonnull ShopShelf shelf,
            long nowMs) {
        WeightedSlotDraw.DrawResult<ShopOffer> base = drawShelf(shelf, nowMs);
        Map<Integer, String> overrides = store.get()
                .rerollOverrides(subject, shelf.shelfId(), shelf.rotation().periodIndex(nowMs));
        if (overrides.isEmpty()) {
            return base.items();
        }
        return SlotRerollEngine.applyOverrides(base, overrides, catalog::offer, SHELF_MATCHER);
    }

    /** Every enabled offer eligible for this shelf, which is what a draw picks from. */
    @Nonnull
    public List<ShopOffer> shelfCandidates(@Nonnull ShopShelf shelf) {
        List<ShopOffer> candidates = new ArrayList<>();
        for (ShopOffer offer : catalog.poolCandidates(shelf.shelfId())) {
            if (offer != null && offer.enabled()) {
                candidates.add(offer);
            }
        }
        return candidates;
    }

    /**
     * Could a reroll of {@code position} produce anything at all, and is one still allowed?
     *
     * <p><b>Asked BEFORE any price is drained</b>, which is what stops a buyer paying for a reroll
     * that visibly changes nothing. It does not check whether they can afford it; that is the
     * reroll's own next step.
     */
    @Nonnull
    public PurchaseCheck canRerollShelf(@Nonnull Subject subject, @Nonnull ShopShelf shelf,
            int position, long nowMs) {
        RerollSpec spec = shelf.reroll();
        if (spec == null) {
            return PurchaseCheck.refused(REASON_NO_REROLL);
        }
        CommerceStore state = store.get();
        long period = shelf.rotation().periodIndex(nowMs);
        if (!state.recordsRerolls()) {
            warn.accept("[shop] shelf '" + shelf.shelfId() + "' offers rerolls but this server's "
                    + "commerce store keeps none, so a paid reroll would not survive a relog");
        }
        if (!spec.allows(state.rerollsSpent(subject, shelf.shelfId(), period))) {
            return PurchaseCheck.refused(REASON_REROLL_CAP);
        }
        return shelfReplacementFor(subject, shelf, position, nowMs) == null
                ? PurchaseCheck.refused(REASON_NO_ALTERNATIVE)
                : PurchaseCheck.OK;
    }

    /**
     * Swap what sits at {@code position} for something different, charging the shelf's reroll price.
     *
     * <p>The order is the point: probe for an alternative, drain, commit, and give the price back if
     * the commit lost a race with the cap. Nothing is charged for a reroll that could not have
     * happened.
     */
    @Nonnull
    public RerollResult rerollShelf(@Nonnull Subject subject, @Nonnull ShopShelf shelf, int position,
            long nowMs) {
        RerollSpec spec = shelf.reroll();
        if (spec == null) {
            return RerollResult.refused(REASON_NO_REROLL, position);
        }
        PurchaseCheck probe = canRerollShelf(subject, shelf, position, nowMs);
        if (!probe.ok()) {
            return RerollResult.refused(probe.reason() == null ? REASON_NO_ALTERNATIVE : probe.reason(),
                    position);
        }
        ShopOffer replacement = shelfReplacementFor(subject, shelf, position, nowMs);
        if (replacement == null) {
            return RerollResult.refused(REASON_NO_ALTERNATIVE, position);
        }
        List<ShopOffer> shown = activeShelfFor(subject, shelf, nowMs);
        String replacedId = (position >= 0 && position < shown.size())
                ? shown.get(position).offerId() : null;

        Cost price = spec.cost();
        CostEngine.Receipt receipt = CostEngine.Receipt.FREE;
        if (!price.isFree()) {
            receipt = costs.drain(subject, price);
            if (!receipt.ok()) {
                return RerollResult.refused(REASON_REROLL_CANNOT_PAY, position);
            }
        }

        long period = shelf.rotation().periodIndex(nowMs);
        boolean committed = store.get().commitReroll(subject, shelf.shelfId(), period,
                spec.maxPerPeriod(), position, replacedId, replacement.offerId());
        if (!committed) {
            costs.refund(subject, receipt);
            return RerollResult.refused(REASON_REROLL_CAP, position);
        }
        return new RerollResult(true, null, position, replacedId, replacement.offerId());
    }

    /**
     * What a reroll of {@code position} would put there, or null when nothing different qualifies.
     *
     * <p>Excludes everything currently on show AND everything that has already sat at this position
     * this period, so a reroll can never hand back an offer the buyer has already turned down.
     */
    @Nullable
    public ShopOffer shelfReplacementFor(@Nonnull Subject subject, @Nonnull ShopShelf shelf,
            int position, long nowMs) {
        WeightedSlotDraw.DrawResult<ShopOffer> base = drawShelf(shelf, nowMs);
        if (position < 0 || position >= base.size()) {
            return null;
        }
        List<ShopOffer> shown = activeShelfFor(subject, shelf, nowMs);
        CommerceStore state = store.get();
        long period = shelf.rotation().periodIndex(nowMs);
        Set<String> seen = state.rerollSeenAt(subject, shelf.shelfId(), period, position);
        Set<String> exclude = SlotRerollEngine.excludeAll(shown, ShopOffer::offerId, seen);

        int nextCount = state.rerollNextCount(subject, shelf.shelfId(), period, position);
        long seed = PoolSeed.mix(shelf.shelfId(), period, position, nextCount);
        return WeightedSlotDraw.drawReplacement(shelfCandidates(shelf), base.slotAt(position),
                ShopOffer::offerId, ShopOffer::poolWeight, SHELF_MATCHER, exclude, seed);
    }

    /** A slot accepts an offer when the offer's own grade and tag are the ones the slot asks for. */
    private static final WeightedSlotDraw.SlotMatcher<ShopOffer> SHELF_MATCHER =
            (offer, slot) -> slot.accepts(offer.poolTier(), offer.poolTag());

    @Nonnull
    private static String shortfallReason(@Nonnull CostEngine.Affordability afford) {
        if (afford.shortCurrencyId() != null) {
            return REASON_SHORT_CURRENCY + afford.shortCurrencyId();
        }
        if (afford.shortItemId() != null) {
            return REASON_SHORT_ITEM + afford.shortItemId();
        }
        return REASON_CANNOT_PAY;
    }

    @Nonnull
    public static Builder builder(@Nonnull CostEngine costs, @Nonnull GateEvaluator gates) {
        return new Builder(costs, gates);
    }

    /** Assembles a {@link ShopEngine}; every seam but the price and gate authorities has a default. */
    public static final class Builder {

        private final CostEngine costs;
        private final GateEvaluator gates;
        private ShopCatalog catalog = ShopCatalog.EMPTY;
        private Supplier<RewardKindRegistry> kinds = RewardKinds::shared;
        private Supplier<CommerceStore> store = CommerceStores::get;
        @Nullable private BiConsumer<Subject, String> retryQueue;
        private Consumer<String> warn = SafeLog::warn;
        private Consumer<String> info = SafeLog::info;

        private Builder(@Nonnull CostEngine costs, @Nonnull GateEvaluator gates) {
            this.costs = costs;
            this.gates = gates;
        }

        /** Which offers exist. Unset means none. */
        @Nonnull
        public Builder catalog(@Nonnull ShopCatalog catalog) {
            this.catalog = catalog;
            return this;
        }

        /**
         * The reward vocabulary a payout is looked up in. Defaults to the shared table, which is
         * where a consumer registers its kinds, so most callers never set this.
         */
        @Nonnull
        public Builder kinds(@Nonnull Supplier<RewardKindRegistry> kinds) {
            this.kinds = kinds;
            return this;
        }

        /** A fixed reward vocabulary, for a test holding its own table. */
        @Nonnull
        public Builder kinds(@Nonnull RewardKindRegistry kinds) {
            this.kinds = () -> kinds;
            return this;
        }

        /** Where purchase counts live. Defaults to whatever is installed at call time. */
        @Nonnull
        public Builder store(@Nonnull Supplier<CommerceStore> store) {
            this.store = store;
            return this;
        }

        /** A fixed store, for a test that wants to hold the instance it drives. */
        @Nonnull
        public Builder store(@Nonnull CommerceStore store) {
            this.store = () -> store;
            return this;
        }

        /**
         * Where a reward that failed but is replayable is queued for the buyer's next connect.
         * Unset means there is nowhere to queue, so such a failure is reported and lost.
         */
        @Nonnull
        public Builder retryQueue(@Nullable BiConsumer<Subject, String> retryQueue) {
            this.retryQueue = retryQueue;
            return this;
        }

        /** Where a refund and a lost reward are reported. */
        @Nonnull
        public Builder warn(@Nonnull Consumer<String> warn) {
            this.warn = warn;
            return this;
        }

        /** Where a completed purchase is noted. */
        @Nonnull
        public Builder info(@Nonnull Consumer<String> info) {
            this.info = info;
            return this;
        }

        @Nonnull
        public ShopEngine build() {
            return new ShopEngine(this);
        }
    }
}
