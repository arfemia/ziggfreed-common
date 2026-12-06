package com.ziggfreed.common.objectives.duel;

import java.util.concurrent.CompletableFuture;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;

/** {@code decline}: turn down the challenge the caller holds; the challenger is told by {@link Duels}. */
final class DuelDeclineCommand extends AbstractAsyncCommand {

    DuelDeclineCommand() {
        super("decline", DuelCommandMessages.desc("decline"));
    }

    @Override
    @Nonnull
    protected CompletableFuture<Void> executeAsync(@Nonnull CommandContext ctx) {
        PlayerRef self = ctx.isPlayer() ? Universe.get().getPlayer(ctx.sender().getUuid()) : null;
        if (self == null) {
            DuelCommandMessages.refused(ctx, "needs_player");
        } else if (Duels.decline(self)) {
            DuelCommandMessages.said(ctx, "decline.done");
        } else {
            DuelCommandMessages.refused(ctx, "accept.none");
        }
        return CompletableFuture.completedFuture(null);
    }
}
