package com.ziggfreed.common.command;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.util.Internal;

/**
 * A command line did not run because no command on this server answers to its name, by name or alias, while a
 * command manager was up to say so ({@code CommandExecutor.missingCommand}). A reward kind whose grant fails this way
 * throws it, so a payout can tell the one failure that keeps a reward owed until the command exists (zc-loot's
 * {@code RewardGrants} keeps it as a Claim, a Claims press puts it back) from every other failure, which is reported
 * and lost as it always was. The console executor has already logged its one WARN naming the command.
 */
@Internal
public final class MissingCommandException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    /** How deep {@link #of} looks through a throw's causes. */
    private static final int MAX_CAUSES = 8;

    @Nonnull
    private final String command;

    /**
     * @param command the missing command's name, lower case, as {@code CommandExecutor.commandName} spells it
     * @param message what the grant could not do
     */
    public MissingCommandException(@Nonnull String command, @Nonnull String message) {
        super(message);
        this.command = command;
    }

    /** The missing command's name, lower case. */
    @Nonnull
    public String command() {
        return command;
    }

    /** The command {@code thrown}, or a cause of it, says is missing; null when it is any other failure. */
    @Nullable
    public static String of(@Nullable Throwable thrown) {
        Throwable at = thrown;
        for (int depth = 0; at != null && depth < MAX_CAUSES; depth++) {
            if (at instanceof MissingCommandException missing) {
                return missing.command();
            }
            at = at.getCause();
        }
        return null;
    }
}
