package com.ziggfreed.common.objectives.duel;

import java.util.concurrent.CompletableFuture;

import javax.annotation.Nonnull;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * {@code accept}: accept the challenge the caller holds, starting the duel. The start is told to both fighters by
 * {@link Duels}; only a refusal is answered here. Runs on the caller's world thread.
 */
final class DuelAcceptCommand extends AbstractAsyncCommand {

    DuelAcceptCommand() {
        super("accept", DuelCommandMessages.desc("accept"));
    }

    @Override
    @Nonnull
    protected CompletableFuture<Void> executeAsync(@Nonnull CommandContext ctx) {
        Ref<EntityStore> ref = ctx.isPlayer() ? ctx.senderAsPlayerRef() : null;
        if (ref == null || !ref.isValid()) {
            DuelCommandMessages.refused(ctx, "needs_player");
            return CompletableFuture.completedFuture(null);
        }
        Store<EntityStore> store = ref.getStore();
        World world = store.getExternalData().getWorld();
        return runAsync(ctx, () -> accept(ctx, store, ref), world);
    }

    private static void accept(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
            @Nonnull Ref<EntityStore> ref) {
        PlayerRef self = store.getComponent(ref, PlayerRef.getComponentType());
        if (self == null) {
            DuelCommandMessages.refused(ctx, "needs_player");
            return;
        }
        switch (Duels.accept(store, ref, self)) {
            case STARTED -> {
                // Duels tells both fighters.
            }
            case NONE -> DuelCommandMessages.refused(ctx, "accept.none");
            case EXPIRED -> DuelCommandMessages.refused(ctx, "accept.expired");
            case BUSY -> DuelCommandMessages.refused(ctx, "accept.busy");
            case TOO_FAR -> DuelCommandMessages.refused(ctx, "accept.far");
            case IN_HUB -> DuelCommandMessages.refused(ctx, "hub");
            case GONE -> DuelCommandMessages.refused(ctx, "accept.gone");
        }
    }
}
