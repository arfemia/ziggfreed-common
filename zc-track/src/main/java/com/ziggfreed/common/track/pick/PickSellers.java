package com.ziggfreed.common.track.pick;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.commerce.fold.AssetShopCatalog;
import com.ziggfreed.common.commerce.fold.ShopEntryOffer;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.progress.gate.ServerWideGates;
import com.ziggfreed.common.track.TrackKey;

/**
 * Which shop offers on this server sell a pick: an offer on sale (switched on, so not hidden by a feature, out of its
 * season or switched off by an owner, and its storefront's lock and its own not shut for everyone) that pays a Pick
 * reward teaching it. The shop part of where a pick is got ({@link PickSources}). Read off the shop catalogue each
 * time it is asked, so an owner's switch counts at once.
 */
public final class PickSellers {

    private PickSellers() {
    }

    /**
     * Does an offer on sale here teach {@code pickId} (any case) to {@code query}'s player (null for no live player:
     * then no lock is asked)? False for a blank id.
     */
    public static boolean sells(@Nullable String pickId, @Nullable GateQuery query) {
        return !offers(pickId, query).isEmpty();
    }

    /** The offers on sale here teaching {@code pickId}, as {@link #sells} asks; empty for a blank id. */
    @Nonnull
    static List<ShopEntryOffer> offers(@Nullable String pickId, @Nullable GateQuery query) {
        String id = TrackKey.normalize(pickId);
        List<ShopEntryOffer> out = new ArrayList<>();
        if (id.isEmpty()) {
            return out;
        }
        for (ShopEntryOffer offer : AssetShopCatalog.getInstance().offers()) {
            if (PickRewardKind.anyTeaches(offer.rewards(), id, query) && offer.enabled() && (query == null
                    || (!ServerWideGates.shuts(offer.storefrontRequires(), query)
                    && !ServerWideGates.shuts(offer.requires(), query)))) {
                out.add(offer);
            }
        }
        return out;
    }
}
