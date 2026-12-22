package com.ziggfreed.common.instance.claims;

import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.ui.kit.ClaimPresses;
import com.ziggfreed.common.ui.toast.ToastSpec;
import com.ziggfreed.common.util.Internal;

/**
 * The Claims tab's one press, lent to a page that shows a waiting Claim beside what it pays (a track's road), through the
 * kit's {@link ClaimPresses} seam: the same take, bag guard and toast as a Collect on the tab itself, over the tab's own
 * deps ({@link ClaimsPageDeps#library()}), so a Claim collected on the road lands exactly as it would on the tab and what
 * a full bag keeps waits there. World thread.
 */
@Internal
public final class ClaimsInPlace {

    private ClaimsInPlace() {
    }

    /** Take {@code player}'s Claim {@code claimId} and hand it over; the toast for what landed, or null for nothing. */
    @Nullable
    public static ToastSpec collect(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull UUID player, @Nonnull String claimId) {
        ClaimsPageDeps deps = ClaimsPageDeps.library();
        ClaimGrants.Result result = ClaimGrants.claim(deps.claims(), player, claimId, ref, store, deps.sink());
        return ClaimsView.pressToast(result, deps.text(), false);
    }
}
