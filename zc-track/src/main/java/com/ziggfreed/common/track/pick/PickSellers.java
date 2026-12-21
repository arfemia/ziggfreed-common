package com.ziggfreed.common.track.pick;

import javax.annotation.Nullable;

import com.ziggfreed.common.commerce.fold.AssetShopCatalog;
import com.ziggfreed.common.commerce.fold.ShopEntryOffer;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.progress.gate.ServerWideGates;
import com.ziggfreed.common.track.TrackKey;

/**
 * Whether a shop on this server still sells a pick a player cannot take on a page (a key: a saved build's, a stance
 * slot's): an offer on sale (switched on, so not hidden by a feature, out of its season or switched off by an owner,
 * and its storefront's lock and its own not shut for everyone) pays a Pick reward teaching it. What decides whether a
 * saved build not open yet is shown as locked ({@link LoadoutSlots#closed}), so a player is never told where to get a
 * build nothing here sells (a skill that never prestiges, an offer switched off or out of a skill's reach). Read off
 * the shop catalogue each time it is asked, so an owner's switch counts at once.
 */
public final class PickSellers {

    private PickSellers() {
    }

    /**
     * Does an offer on sale here teach {@code pickId} (any case) to {@code query}'s player (null for no live player:
     * then no lock is asked)? False for a blank id.
     */
    public static boolean sells(@Nullable String pickId, @Nullable GateQuery query) {
        String id = TrackKey.normalize(pickId);
        if (id.isEmpty()) {
            return false;
        }
        for (ShopEntryOffer offer : AssetShopCatalog.getInstance().offers()) {
            if (teaches(offer, id) && offer.enabled() && (query == null
                    || (!ServerWideGates.shuts(offer.storefrontRequires(), query)
                    && !ServerWideGates.shuts(offer.requires(), query)))) {
                return true;
            }
        }
        return false;
    }

    /** Does one of {@code offer}'s rewards teach the pick {@code id} (lower-cased)? */
    private static boolean teaches(ShopEntryOffer offer, String id) {
        for (RewardSpec reward : offer.rewards()) {
            if (reward != null && PickRewardKind.KIND.equalsIgnoreCase(reward.kind())
                    && id.equals(TrackKey.normalize(PickRewardKind.pickOf(reward)))) {
                return true;
            }
        }
        return false;
    }
}
