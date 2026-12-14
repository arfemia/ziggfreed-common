package com.ziggfreed.common.util;

import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.command.system.CommandSender;
import com.hypixel.hytale.server.core.console.ConsoleSender;
import com.hypixel.hytale.server.core.universe.PlayerRef;

/**
 * Executes commands programmatically as the server console or as a player, via the
 * engine {@code CommandManager}. The config-free, mod-agnostic execute core (the MMO
 * placeholder substitution that coupled to skill/i18n is intentionally NOT lifted -
 * a consumer builds its own command string before calling here).
 *
 * <p>The engine runs a handed-over line on its own pool and completes the future it answers
 * normally even when no command answers to the line, so the line's first word is resolved first,
 * the way the engine picks the command it runs ({@link #commandName}, {@link #answersTo}). A line
 * whose command this server does not have logs one WARN naming the line and who ran it, and answers
 * false; it is still handed over, so whoever ran it gets the engine's own not-found reply as before.
 * A command that throws while it runs is logged from its future, which is never waited on (a world
 * thread must not block on the engine's pool). A parse failure or a permission refusal still
 * completes normally and is not seen here.
 */
public final class CommandExecutor {

    /** What became of one line handed to the engine. */
    public enum Dispatch {

        /** Handed to the engine, and a command answers to its first word. */
        HANDED_OVER,

        /**
         * Handed to the engine, but no command answers to its first word on this server, by name or by
         * alias; one WARN named it.
         */
        UNKNOWN_COMMAND,

        /** Not handed over at all: no command manager, or the hand-over threw; one WARN named it. */
        NOT_HANDED_OVER
    }

    private CommandExecutor() {
    }

    /**
     * Execute a command as the server console.
     *
     * @param command the command to execute (with or without a leading slash)
     * @return true when a command answers to it and it was handed over, false otherwise
     */
    public static boolean executeAsConsole(@Nonnull String command) {
        return executeAsConsole(command, null);
    }

    /**
     * Execute a command as the server console with a target username for logging.
     * The username is for logging context only; the command should already have any
     * player references substituted by the caller.
     *
     * @param command  the command to execute (with or without a leading slash)
     * @param username the target player's username (logging context only), or null
     * @return true when a command answers to it and it was handed over, false otherwise
     */
    public static boolean executeAsConsole(@Nonnull String command, @Nullable String username) {
        return dispatchAsConsole(command, username) == Dispatch.HANDED_OVER;
    }

    /**
     * {@link #executeAsConsole(String, String)}, answering what became of the line rather than only whether
     * it ran, for a caller whose answer to a line its server has no command for differs from its answer to
     * one that never reached the engine.
     */
    @Nonnull
    public static Dispatch dispatchAsConsole(@Nonnull String command, @Nullable String username) {
        String context = username != null ? " (for: " + username + ")" : "";
        return dispatch(ConsoleSender.INSTANCE, command, "[Console Command] ", context,
                "Console command execution failed: ");
    }

    /**
     * Execute a command as a specific player.
     *
     * @param playerRef the player to execute the command as; null = no-op false
     * @param command   the command to execute (with or without a leading slash)
     * @return true when a command answers to it and it was handed over, false otherwise
     */
    public static boolean executeAsPlayer(@Nullable PlayerRef playerRef, @Nonnull String command) {
        return dispatchAsPlayer(playerRef, command) == Dispatch.HANDED_OVER;
    }

    /** {@link #executeAsPlayer}, answering what became of the line ({@link #dispatchAsConsole}). */
    @Nonnull
    public static Dispatch dispatchAsPlayer(@Nullable PlayerRef playerRef, @Nonnull String command) {
        if (playerRef == null) {
            logWarning("Cannot execute player command - playerRef is null");
            return Dispatch.NOT_HANDED_OVER;
        }
        return dispatch(playerRef, command, "[Player Command: " + playerRef.getUsername() + "] ", "",
                "Player command execution failed: ");
    }

    /**
     * The name the engine reads off a command line to pick the command it runs: the line up to its first
     * space, lower-cased ({@code CommandManager.handleCommand}). A leading slash is dropped first, as this
     * class drops it before handing a line over.
     */
    @Nonnull
    public static String commandName(@Nonnull String command) {
        String line = withoutSlash(command);
        int end = line.indexOf(' ');
        return (end < 0 ? line : line.substring(0, end)).toLowerCase(Locale.ROOT);
    }

    /**
     * Whether a command answers to {@code name} on this server, by its name or by an alias, as the engine
     * resolves one ({@code CommandManager.resolveCommand}, which expects the lower-cased name
     * {@link #commandName} gives). False when no command manager is up or it cannot answer.
     */
    public static boolean answersTo(@Nonnull String name) {
        try {
            CommandManager manager = CommandManager.get();
            return manager != null && manager.resolveCommand(name) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * The name of the command {@code line} runs ({@link #commandName}), when a command manager is up and no command
     * answers to it by name or alias; null when one does, or when nothing can say (no command manager yet, a unit
     * JVM), so a line is called missing only when that is known.
     */
    @Nullable
    public static String missingCommand(@Nonnull String line) {
        String name = commandName(line);
        if (name.isEmpty()) {
            return null;
        }
        try {
            CommandManager manager = CommandManager.get();
            return manager != null && manager.resolveCommand(name) == null ? name : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Hand {@code command} to the engine as {@code sender}: resolve its command first, hand it over, watch its
     * future for a throw, and log one line saying which of the three it was.
     */
    @Nonnull
    private static Dispatch dispatch(@Nonnull CommandSender sender, @Nonnull String command,
            @Nonnull String prefix, @Nonnull String context, @Nonnull String failedPrefix) {
        try {
            String line = withoutSlash(command);
            String name = commandName(command);
            boolean known = answersTo(name);
            CompletableFuture<Void> run = CommandManager.get().handleCommand(sender, line);
            watch(run, prefix + "'" + line + "'" + context);
            if (!known) {
                logWarning(prefix + "no command answers to '" + name + "' on this server, so '" + line
                        + "' did not run" + context);
                return Dispatch.UNKNOWN_COMMAND;
            }
            logInfo(prefix + line + context);
            return Dispatch.HANDED_OVER;
        } catch (Exception e) {
            logWarning(failedPrefix + e.getMessage());
            return Dispatch.NOT_HANDED_OVER;
        }
    }

    /**
     * Log a command that threw while it ran, once its future says so. Never waits on it: the engine runs the
     * line on its own pool, and a world thread that joined it would stall its world.
     */
    private static void watch(@Nullable CompletableFuture<Void> run, @Nonnull String what) {
        if (run == null) {
            return;
        }
        run.whenComplete((ignored, thrown) -> {
            if (thrown == null) {
                return;
            }
            Throwable cause = thrown instanceof CompletionException && thrown.getCause() != null
                    ? thrown.getCause() : thrown;
            logWarning(what + " failed while it ran: " + cause);
        });
    }

    @Nonnull
    private static String withoutSlash(@Nonnull String command) {
        return command.startsWith("/") ? command.substring(1) : command;
    }

    // Through SafeLog, so a test that reaches this util cannot crash with a logging Error.
    private static void logInfo(@Nonnull String msg) {
        SafeLog.info(msg);
    }

    private static void logWarning(@Nonnull String msg) {
        SafeLog.warn(msg);
    }
}
