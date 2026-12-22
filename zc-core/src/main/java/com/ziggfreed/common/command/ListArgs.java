package com.ziggfreed.common.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.ParseResult;
import com.hypixel.hytale.server.core.command.system.ParserContext;
import com.hypixel.hytale.server.core.command.system.Tokenizer;
import com.hypixel.hytale.server.core.command.system.arguments.system.Argument;
import com.ziggfreed.common.util.Internal;

/**
 * The one reading of a command argument that takes a list, typed {@code --name=first,second}.
 *
 * <p>The engine's command parser cuts a line at every comma outside double quotes, and an argument declared with a
 * plain type is handed the first piece alone, the rest dropped without a word (a required one is refused as no list).
 * So a list argument is declared with the engine's own {@code withListOptionalArg} or {@code withListRequiredArg} over
 * {@code ArgTypes.STRING} and read through {@link #read}. A list the engine leaves whole reads the same: one in double
 * quotes, or one written with {@code +} or {@code |}.
 */
@Internal
public final class ListArgs {

    private static final Pattern SEPARATOR = Pattern.compile("[,+|]");

    private ListArgs() {
    }

    /**
     * What {@code arg} was given: its entries, an empty list when it was left out, or null when it was typed and
     * cannot be read (it names nothing, or {@link #cutsAnEntry} says a word was lost). Null is a refusal: a caller
     * answers with its usage and changes nothing, so a list that names nobody never widens to everybody.
     */
    @Nullable
    public static List<String> read(@Nonnull CommandContext ctx, @Nonnull Argument<?, List<String>> arg) {
        if (!ctx.provided(arg)) {
            return List.of();
        }
        List<String> items = items(ctx.get(arg));
        return items.isEmpty() || cutsAnEntry(ctx.getInputString()) ? null : items;
    }

    /** The entries in {@code given}, in order, trimmed, their double quotes taken off, blanks dropped. */
    @Nonnull
    static List<String> items(@Nullable List<String> given) {
        List<String> out = new ArrayList<>();
        if (given == null) {
            return out;
        }
        for (String piece : given) {
            // A trailing comma reaches here as a null piece.
            if (piece == null) {
                continue;
            }
            for (String item : SEPARATOR.split(unquoted(piece))) {
                String entry = unquoted(item);
                if (!entry.isEmpty()) {
                    out.add(entry);
                }
            }
        }
        return out;
    }

    /**
     * Does {@code line} hold a list with an entry of several words outside quotes ({@code --name=Dark Arts,Combat})?
     * The engine lays the pieces of such a list over each other and loses words, so what it hands over is not what
     * was typed. A line that cannot be read again (an escaped quote left a lone one in it) answers true too: a word
     * may be lost.
     */
    static boolean cutsAnEntry(@Nonnull String line) {
        ParseResult result = new ParseResult();
        List<String> tokens = Tokenizer.parseArguments(line, result);
        if (tokens == null || result.failed()) {
            return true;
        }
        ParserContext typed = ParserContext.of(tokens, line, result);
        return result.failed() || typed.getOptionalArgs().stream().map(arg -> arg.getValue())
                .anyMatch(entries -> entries.size() > 1 && entries.stream().anyMatch(words -> words.size() > 1));
    }

    /** {@code value} as a line we build writes it: in double quotes when it holds a space, so it arrives whole. */
    @Nonnull
    public static String quoted(@Nonnull String value) {
        return value.chars().anyMatch(Character::isWhitespace) ? '"' + value + '"' : value;
    }

    /**
     * The value as it was typed, for an argument that is a list under one verb and a single value under another; null
     * when it was left out.
     */
    @Nullable
    public static String text(@Nullable List<String> given) {
        return given == null ? null : given.stream().filter(Objects::nonNull).collect(Collectors.joining(","));
    }

    @Nonnull
    private static String unquoted(@Nonnull String value) {
        String text = value.trim();
        int from = text.startsWith("\"") ? 1 : 0;
        int to = text.length() > from && text.endsWith("\"") ? text.length() - 1 : text.length();
        return text.substring(from, to).trim();
    }
}
