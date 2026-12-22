package com.ziggfreed.common.commerce.page;

import java.util.List;

import javax.annotation.Nonnull;

import com.ziggfreed.common.commerce.CommerceStores;
import com.ziggfreed.common.commerce.fold.ShopEntryOffer;
import com.ziggfreed.common.loot.reward.RewardGrants;
import com.ziggfreed.common.loot.reward.RewardKinds;
import com.ziggfreed.common.progress.gate.GateRefusal;
import com.ziggfreed.common.shop.PurchaseLimits;
import com.ziggfreed.common.shop.ShopEngine;
import com.ziggfreed.common.shop.ShopOffer;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.util.Internal;

/**
 * What stands between a buyer and one offer ({@link ShopPlan.Status}), read from the engine's purchase check: the one
 * reading the storefront page lists by and every other list of shop offers reads too (zc-objectives' trainer offer
 * list), so an offer kept off the page while it is locked ({@code Listing.RequirePrerequisites},
 * {@link ShopPlan.Status#hiddenUntilOpen}) is kept off every list by the same rule.
 */
@Internal
public final class ShopStatuses {

    private ShopStatuses() {
    }

    /**
     * {@code offer} as {@code subject} stands with it, by {@code check} (the engine's {@code canPurchase} answer, asked
     * once by the caller): buyable now, out of reach for a reason that is no requirement (short, no room, a daily
     * limit), or behind a requirement, whether he owns it (a lifetime limit spent), whether its offer keeps it off a list
     * while it is locked, and every unmet requirement in the order the engine asks them (the check's own token when the
     * engine names none).
     */
    @Nonnull
    public static ShopPlan.Status of(@Nonnull ShopEngine engine, @Nonnull Subject subject, @Nonnull ShopOffer offer,
            @Nonnull ShopEngine.PurchaseCheck check) {
        if (check.ok()) {
            return ShopPlan.Status.READY;
        }
        GateRefusal token = GateRefusal.fromToken(check.reason());
        if (token == null) {
            return ShopPlan.Status.OUT_OF_REACH;
        }
        List<GateRefusal> refusals = engine.gateRefusals(subject, offer);
        boolean hides = offer instanceof ShopEntryOffer entry && entry.asset().hidesWhileLocked();
        return new ShopPlan.Status(false, ownsAll(offer, subject), true, hides,
                refusals.isEmpty() ? List.of(token) : refusals);
    }

    /**
     * Has {@code subject} bought {@code offer} as often as he ever may (its lifetime limit spent), or does he hold
     * already everything it pays ({@link RewardGrants#heldAll}: a pick he owns), so it is his? Read from the store as
     * the storefront tile's pill reads it, never through the engine's limit check, which warns on a store that keeps no
     * counts and would repeat that line for every locked row at every build; such a store owns nothing it was not given.
     * False with no such limit and nothing held.
     */
    public static boolean ownsAll(@Nonnull ShopOffer offer, @Nonnull Subject subject) {
        if (RewardGrants.heldAll(offer.rewards(), subject, RewardKinds.shared())) {
            return true;
        }
        PurchaseLimits limits = offer.limits();
        if (limits == null || limits.total() == null || !CommerceStores.get().recordsPurchases()) {
            return false;
        }
        return limits.totalReached(CommerceStores.get().purchasesTotal(subject, offer.offerId()));
    }
}
