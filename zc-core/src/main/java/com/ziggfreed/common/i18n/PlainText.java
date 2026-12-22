package com.ziggfreed.common.i18n;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.protocol.BoolParamValue;
import com.hypixel.hytale.protocol.DoubleParamValue;
import com.hypixel.hytale.protocol.FormattedMessage;
import com.hypixel.hytale.protocol.IntParamValue;
import com.hypixel.hytale.protocol.LongParamValue;
import com.hypixel.hytale.protocol.ParamValue;
import com.hypixel.hytale.protocol.StringParamValue;
import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.util.Internal;

/**
 * The plain characters behind a {@link Message}, for a sink that takes only a {@code String}.
 *
 * <p>Display text stays a client-resolved {@link Message} everywhere a sink can take one - that is
 * the localization model, and nothing here weakens it. But some engine sinks are {@code String}-only
 * (an item slot's hover name, a dropdown entry's label) and some server-side READS genuinely want
 * characters (a search haystack, an A-Z sort key), and a translation handed to those as its
 * registered id reads as the id: the player hovers an icon and sees {@code yourmod.thing.title},
 * a search for the title matches nothing, and A-Z sorts by key. So a translation part is resolved
 * HERE, against the same default-language catalogue the {@link ContentKeys} existence probes use
 * (the server never reads a viewer's locale; a one-string-for-everyone sink gets the probe
 * language's reading), with its {@code {0}}-style slots substituted - a nested message argument
 * recursively, a scalar as written.
 *
 * <p>A part whose id the catalogue does not carry still contributes the id itself, on purpose: a
 * missing translation shows up on screen as the key that needs writing, which somebody reading a
 * screenshot can trace to a file, where a blank cannot. A JVM with no catalogue at all (a unit
 * test, early boot) degrades every translation the same way and never throws.
 */
@Internal
public final class PlainText {

    private PlainText() {
        // static primitive
    }

    /** The plain reading of {@code value}; null reads as the empty string. */
    @Nonnull
    public static String of(@Nullable Message value) {
        if (value == null) {
            return "";
        }
        return render(value.getFormattedMessage(), LangCatalog::value);
    }

    /**
     * {@link #of} over an explicit catalogue (key to authored value, null for absent) - the
     * decision core. Public so a caller with its own catalogue can drive substitution without an
     * engine: a unit test asserting a composed sentence, a tool rendering against a fixed
     * language.
     */
    @Nonnull
    public static String render(@Nullable FormattedMessage value,
            @Nonnull Function<String, String> catalogue) {
        StringBuilder out = new StringBuilder();
        append(value, catalogue, out);
        return out.toString();
    }

    private static void append(@Nullable FormattedMessage value,
            @Nonnull Function<String, String> catalogue, @Nonnull StringBuilder out) {
        if (value == null) {
            return;
        }
        String raw = value.rawText;
        if (raw != null && !raw.isEmpty()) {
            out.append(raw);
        } else if (raw == null) {
            String messageId = value.messageId;
            if (messageId != null && !messageId.isEmpty()) {
                String authored = catalogue.apply(messageId);
                out.append(authored != null
                        ? substitute(authored, value, catalogue) : messageId);
            }
        }
        FormattedMessage[] children = value.children;
        if (children == null) {
            return;
        }
        for (FormattedMessage child : children) {
            append(child, catalogue, out);
        }
    }

    /**
     * The authored value with each bound slot filled the way the client's formatter fills it: every
     * param is first its text (a message param recursively rendered, which is what makes a
     * {@code Msg.cat} fold or a nested name read whole; a scalar as written; a message param over a
     * scalar of the same name), and the formatter sees only that text. So {@code {0}} and
     * {@code {0, number}} print it, and {@code {0, plural, ...}} picks its option by the text read as a
     * whole number ({@link #plural}), never printing the text itself. A fraction {@link Msg} binds as
     * {@code fmt.decimal} reads the same in every slot as it does on the client. A slot nothing bound,
     * or one in a format this reading does not model, stays literal, as it always has.
     */
    @Nonnull
    private static String substitute(@Nonnull String authored, @Nonnull FormattedMessage value,
            @Nonnull Function<String, String> catalogue) {
        Map<String, String> texts = new HashMap<>();
        Map<String, ParamValue> params = value.params;
        if (params != null) {
            for (Map.Entry<String, ParamValue> entry : params.entrySet()) {
                texts.put(entry.getKey(), scalarText(entry.getValue()));
            }
        }
        Map<String, FormattedMessage> messageParams = value.messageParams;
        if (messageParams != null) {
            for (Map.Entry<String, FormattedMessage> entry : messageParams.entrySet()) {
                texts.put(entry.getKey(), render(entry.getValue(), catalogue));
            }
        }
        return texts.isEmpty() ? authored : format(authored, texts);
    }

    /** {@code authored} with each slot it can fill from {@code texts} filled; everything else as written. */
    @Nonnull
    private static String format(@Nonnull String authored, @Nonnull Map<String, String> texts) {
        StringBuilder out = new StringBuilder(authored.length());
        int at = 0;
        while (at < authored.length()) {
            char c = authored.charAt(at);
            if (c == '{') {
                int end = closing(authored, at);
                String filled = end < 0 ? null : slot(authored.substring(at + 1, end), texts);
                if (filled != null) {
                    out.append(filled);
                    at = end + 1;
                    continue;
                }
            }
            out.append(c);
            at++;
        }
        return out.toString();
    }

    /** One slot's reading ({@code name}, {@code name, number, ...}, {@code name, plural, options}), or null. */
    @Nullable
    private static String slot(@Nonnull String inside, @Nonnull Map<String, String> texts) {
        String[] parts = inside.split(",", 3);
        String text = texts.get(parts[0].strip());
        if (text == null) {
            return null;
        }
        if (parts.length == 1) {
            return text;
        }
        String kind = parts[1].strip();
        if (kind.equals("number")) {
            return text;
        }
        if (kind.equals("plural") && parts.length == 3) {
            return plural(parts[2], text, texts);
        }
        return null;
    }

    /**
     * A plural's chosen option, filled: the client reads the param's text as a whole number (an optional sign and
     * digits; anything else, a fraction's mark included, reads as 0) and picks {@code one} for 1 and {@code other}
     * for the rest in the default language, then {@code other}, then the first option.
     */
    @Nonnull
    private static String plural(@Nonnull String options, @Nonnull String text, @Nonnull Map<String, String> texts) {
        Map<String, String> byKeyword = new LinkedHashMap<>();
        int at = 0;
        int open;
        while ((open = options.indexOf('{', at)) >= 0) {
            int end = closing(options, open);
            if (end < 0) {
                break;
            }
            byKeyword.putIfAbsent(options.substring(at, open).strip(), options.substring(open + 1, end));
            at = end + 1;
        }
        String chosen = byKeyword.get(wholeOf(text) == 1 ? "one" : "other");
        if (chosen == null) {
            chosen = byKeyword.getOrDefault("other", byKeyword.isEmpty() ? "" : byKeyword.values().iterator().next());
        }
        return format(chosen, texts);
    }

    /** {@code text} as the client's plural reads it: a whole number with an optional sign, else 0. */
    private static long wholeOf(@Nonnull String text) {
        String trimmed = text.strip();
        if (!trimmed.matches("[+-]?\\d{1,18}")) {
            return 0;
        }
        return Long.parseLong(trimmed);
    }

    /** The index of the brace closing the one at {@code open}, or -1. */
    private static int closing(@Nonnull String text, int open) {
        int depth = 0;
        for (int i = open; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return i;
            }
        }
        return -1;
    }

    /** A scalar param's characters; an unknown kind contributes nothing rather than a toString. */
    @Nonnull
    private static String scalarText(@Nullable ParamValue value) {
        return switch (value) {
            case null -> "";
            case StringParamValue s -> s.value == null ? "" : s.value;
            case IntParamValue i -> Integer.toString(i.value);
            case LongParamValue l -> Long.toString(l.value);
            case DoubleParamValue d -> Double.toString(d.value);
            case BoolParamValue b -> Boolean.toString(b.value);
            default -> "";
        };
    }
}
