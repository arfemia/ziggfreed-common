package com.ziggfreed.common.objectives.duel;

import java.util.concurrent.CompletableFuture;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;

/** {@code yield}: give up the duel the caller fights, the other the winner; both are told by {@link Duels}. */
final class DuelYieldCommand extends AbstractAsyncCommand {

    DuelYieldCommand() {
        super("yield", DuelCommandMessages.desc("yield"));
    }

    @Override
    @Nonnull
    protected CompletableFuture<Void> executeAsync(@Nonnull CommandContext ctx) {
        PlayerRef self = ctx.isPlayer() ? Universe.get().getPlayer(ctx.sender().getUuid()) : null;
        if (self == null) {
            DuelCommandMessages.refused(ctx, "needs_player");
        } else if (!Duels.yield(self)) {
            DuelCommandMessages.refused(ctx, "yield.none");
        }
        return CompletableFuture.completedFuture(null);
    }
}
