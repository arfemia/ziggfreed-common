package com.ziggfreed.common.objectives.duel;

import java.util.concurrent.CompletableFuture;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.permissions.provider.HytalePermissionsProvider;

/**
 * {@code /zigduel} - the library's duels, from the command line.
 *
 * <pre>
 * /zigduel challenge --player=&lt;name&gt; [--kind=&lt;duel id&gt;]   challenge a player near you
 * /zigduel accept                                         accept the challenge you hold
 * /zigduel decline                                        turn it down
 * /zigduel yield                                          give up the duel you fight
 * </pre>
 *
 * <p>A PLAYER's family: it only acts for the caller, so it sits in the engine's adventurer group, which its verbs
 * inherit, and every player holds it; who may challenge with which kind is each kind's own {@code Requires}. Bare,
 * it says how it is used.
 */
public final class ZigDuelCommand extends AbstractAsyncCommand {

    /** The command family every duel verb hangs off. */
    public static final String FAMILY = "zigduel";

    public ZigDuelCommand() {
        super(FAMILY, DuelCommandMessages.desc("family"));
        setPermissionGroups(HytalePermissionsProvider.GROUP_ADVENTURER);
        addSubCommand(new DuelChallengeCommand());
        addSubCommand(new DuelAcceptCommand());
        addSubCommand(new DuelDeclineCommand());
        addSubCommand(new DuelYieldCommand());
    }

    @Override
    @Nonnull
    protected CompletableFuture<Void> executeAsync(@Nonnull CommandContext ctx) {
        DuelCommandMessages.said(ctx, "usage");
        return CompletableFuture.completedFuture(null);
    }
}
