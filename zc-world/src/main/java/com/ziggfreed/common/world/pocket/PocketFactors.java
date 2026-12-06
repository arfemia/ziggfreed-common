package com.ziggfreed.common.world.pocket;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorContributions;

/**
 * {@value #OPENS}: 1 while the pocket its {@code Param} names would open for the subject now (whole, or for taking out),
 * else 0, by the one rule {@link Pockets#check} follows. A spell or item that opens a pocket writes it in its cast gate
 * ({@code "Min": 1}), as a recall writes {@code in_combat}, so a pocket that cannot open (its player's bag held for a
 * mode, nothing to take, no record) refuses the cast before anything is spent. Unanswerable with no live subject or no
 * {@code Param}. A reading of the moment, so its volatility is the default {@code Moment}.
 */
public final class PocketFactors {

    /** The reading's id; {@code Param} is the pocket's id. */
    public static final String OPENS = "ziggfreedcommon:pocket_opens";

    private PocketFactors() {
    }

    /** Claim {@value #OPENS} process-wide. Once, from setup. */
    public static void contribute() {
        FactorContributions.register(OPENS, "ziggfreedcommon", PocketFactors::opens);
    }

    @Nullable
    static Double opens(@Nonnull FactorContext ctx) {
        Store<EntityStore> store = ctx.store();
        Ref<EntityStore> subject = ctx.subject();
        String pocketId = ctx.param();
        if (store == null || subject == null || !subject.isValid() || pocketId == null || pocketId.isBlank()) {
            return null;
        }
        return Pockets.check(store, subject, pocketId.trim()).opens() ? 1.0 : 0.0;
    }
}
