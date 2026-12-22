package com.ziggfreed.common.i18n;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.protocol.FormattedMessage;
import com.hypixel.hytale.server.core.Message;

/**
 * A minimal, mod-agnostic factory for building Hytale {@link Message} values that the
 * <b>client</b> resolves against the locale the player picked in-game - the same
 * client-side-localization model the MMO Skill Tree's own {@code i18n.Msg} pioneered,
 * lifted here (namespace-parameterized) so any consumer mod builds localized Messages
 * without re-deriving the arg-binding rules. The server never reads, caches, or persists
 * a player's locale; it emits keys + params and the client renders them.
 *
 * <p>Unlike a per-mod {@code Msg}, {@link #tr} takes the caller's OWN key prefix (e.g.
 * {@code "rpgstations."}) as an explicit argument - this class carries no fixed
 * namespace of its own, so several consumer mods can share one implementation. A
 * consumer that wants a prefix-free call site wraps this with its own tiny facade
 * (mirroring the MMO's {@code i18n.Msg}, which stays untouched and does NOT route
 * through here - no churn for an existing, working call site).
 *
 * <p><b>The arg distinction is the whole correctness story</b> (the invariant carried
 * over from the MMO): an arg that is itself localized (a name, a nested template) MUST
 * be passed as a nested {@link Message} so it renders in the <i>client's</i> locale;
 * pre-resolving it to a String would freeze it in one language. Anything that is
 * genuinely data (a formatted number, a raw asset id, a player name) is passed as a
 * String / scalar and becomes a flat param. {@link #tr}/{@link #key} bind
 * {@code {0},{1},...} placeholders to params {@code "0","1",...}: a {@link Message} arg
 * becomes a nested param, a number becomes a scalar param, anything else a raw string
 * param.
 */
public final class Msg {

    /**
     * The locale-neutral glue key ({@code "{0}{1}"}) backing {@link #cat}, shipped by this
     * jar in every locale it carries (identical value everywhere - it is punctuation-free
     * concatenation, not content). The FULL registered id: {@code I18nModule} derives a
     * pack key's prefix from the lang FILENAME, and dots in that filename are preserved
     * verbatim, so {@code ziggfreedcommon.fmt.lang} registers
     * {@code ziggfreedcommon.fmt.*} and the authored entry is simply {@code cat}. This
     * constant carries the whole resolved id explicitly - the old un-prefixed
     * {@code "common.fmt.cat"} id never resolved on any client (it rendered as the
     * literal key the first time a consumer's composite reached a screen).
     */
    private static final String CAT_KEY = "ziggfreedcommon.fmt.cat";

    /**
     * The locale-neutral number key ({@code "{0, number}"}) backing {@link #num}, shipped by
     * this jar in every locale it carries (identical value everywhere - it is a bare grouped
     * number, not content). Same full-registered-id rule as {@link #CAT_KEY}.
     */
    private static final String NUM_KEY = "ziggfreedcommon.fmt.num";

    /**
     * A fraction's shape ({@code "{0, number}.{1}"}: the whole part grouped by the client, the locale's decimal mark,
     * the fraction's digits), and its negative twin. Every double and float an arg carries binds through them
     * ({@link #bindNumber}), never as the engine's double param, which the client prints with three decimals whatever
     * the value ({@code 8.0} as {@code 8.000}, {@code 2.5} as {@code 2.500}): its double formatting is a fixed
     * {@code "N"} of the culture's three fraction digits, and the lang formatter has no pattern to trim them.
     */
    private static final String DECIMAL_KEY = "ziggfreedcommon.fmt.decimal";
    private static final String DECIMAL_NEGATIVE_KEY = "ziggfreedcommon.fmt.decimal.negative";

    /** The most fraction digits a number shows: the client's own most, so nothing it ever showed is lost. */
    private static final int FRACTION_DIGITS = 3;

    /** Past this a double holds no fraction worth showing and no long holds it: it binds as the engine's double. */
    private static final double WHOLE_LIMIT = 1e15;

    /**
     * The count-beside-a-name key ({@code "{0, number} {1}"}) backing {@link #amount}, translated in every locale
     * this jar carries (a language that reads name-first reorders its blanks). Same full-registered-id rule as
     * {@link #CAT_KEY}.
     */
    private static final String AMOUNT_KEY = "ziggfreedcommon.fmt.amount";

    private Msg() {
    }

    /**
     * A translation {@link Message} for {@code prefix + key} (the caller supplies its own
     * namespace prefix, e.g. {@code "rpgstations."}), with {@code {0},{1},...} bound from
     * {@code args}. A {@link Message} arg becomes a nested param (resolved client-side in
     * its own locale); a number becomes a scalar param; anything else becomes a raw string
     * param.
     */
    @Nonnull
    public static Message tr(@Nonnull String prefix, @Nonnull String key, @Nonnull Object... args) {
        return key(prefix + key, args);
    }

    /**
     * A translation {@link Message} for a fully-qualified key (no prefix applied) - used
     * for another mod's / the game's own native namespaces so a name resolves in the
     * client's locale natively.
     */
    @Nonnull
    public static Message key(@Nonnull String fullKey, @Nonnull Object... args) {
        Message m = Message.translation(fullKey);
        bindAll(m, args);
        return m;
    }

    /** Raw, untranslated text - asset ids, player names. Never a localized name, and never a server-formatted number (see {@link #num}). */
    @Nonnull
    public static Message raw(@Nullable String text) {
        return Message.raw(text != null ? text : "");
    }

    /**
     * A bare display NUMBER, grouped by the player's own client. Binds {@code value} as a typed
     * numeric param on the shared {@code "{0, number}"} key, so the digit grouping (comma, dot,
     * space) is the client locale's decision - never {@code raw(NumberFormatter.grouped(...))},
     * which bakes one server-side grouping into every player's screen. This is the one right way
     * to paint a balance, a price component, or any other standalone figure.
     */
    @Nonnull
    public static Message num(long value) {
        return key(NUM_KEY, value);
    }

    /** {@link #num(long)} for a number that may hold a fraction ({@code 12.5}), a whole one shown whole. */
    @Nonnull
    public static Message num(double value) {
        return key(NUM_KEY, value);
    }

    /**
     * A count beside what it counts ("40 Bounty Tokens", "3 Iron Ore", "12 Stamina"): {@code count} a typed numeric
     * param, so the player's own client groups its digits, and {@code name} a nested {@link Message}. The library's
     * one reading of an amount and its name: a price's part, a part of a price still missing ({@link NeedText}) and a
     * cost a cast lacks all read through it, so a translator writes the order once.
     */
    @Nonnull
    public static Message amount(long count, @Nonnull Message name) {
        return key(AMOUNT_KEY, count, name);
    }

    /**
     * {@link #tr} using NAMED params ({@code {name}} tokens) instead of positional
     * {@code {0},{1},...} - for a lang value authored with named placeholders. Same
     * per-arg binding as {@link #tr}.
     */
    @Nonnull
    public static Message trNamed(@Nonnull String prefix, @Nonnull String key, @Nonnull Map<String, Object> namedArgs) {
        return keyNamed(prefix + key, namedArgs);
    }

    /** {@link #key} with NAMED params instead of positional ones, for a fully-qualified key. */
    @Nonnull
    public static Message keyNamed(@Nonnull String fullKey, @Nonnull Map<String, Object> namedArgs) {
        Message m = Message.translation(fullKey);
        for (Map.Entry<String, Object> e : namedArgs.entrySet()) {
            bind(m, e.getKey(), e.getValue());
        }
        return m;
    }

    /**
     * Concatenate parts in order (locale-neutral glue: punctuation, spacing, lists).
     *
     * <p><b>Never pass a {@code join} result as a {@link #tr} param</b> (it carries
     * neither {@code rawText} nor {@code messageId} so it renders blank when nested);
     * compose it at the outer level, or use {@link #cat} when the composite itself must
     * flow into a param position.
     */
    @Nonnull
    public static Message join(@Nonnull Message... parts) {
        return Message.join(parts);
    }

    /**
     * {@code lines}, one under the other, as one message (a tooltip of several lines): a {@link #join}
     * with a line break between each, so it is placed directly, never nested as a param. One line comes
     * back unchanged, none as an empty raw message.
     */
    @Nonnull
    public static Message lines(@Nonnull List<Message> lines) {
        if (lines.isEmpty()) {
            return Message.raw("");
        }
        if (lines.size() == 1) {
            return lines.get(0);
        }
        Message[] parts = new Message[lines.size() * 2 - 1];
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) {
                parts[i * 2 - 1] = Message.raw("\n");
            }
            parts[i * 2] = lines.get(i);
        }
        return Message.join(parts);
    }

    /**
     * Concatenate parts in order, like {@link #join}, but the result renders correctly
     * BOTH placed directly in a message tree AND nested as a {@link #tr}/{@link #key}
     * param. Left-folds the parts pairwise into nested {@link #key}({@link #CAT_KEY}, a, b)
     * nodes, so every fold node carries a {@code messageId} and resolves per the engine's
     * recursive param-substitution contract (unlike a bare {@link #join} result, which
     * carries neither and renders empty as a nested param).
     *
     * <p>Zero parts return an empty raw {@link Message}; one part is returned unchanged.
     */
    @Nonnull
    public static Message cat(@Nonnull Message... parts) {
        if (parts.length == 0) {
            return Message.raw("");
        }
        Message acc = parts[0];
        for (int i = 1; i < parts.length; i++) {
            acc = key(CAT_KEY, acc, parts[i]);
        }
        return acc;
    }

    /** Bold wrapper (fluent; a call site need not import the engine {@link Message} type just for style). */
    @Nonnull
    public static Message bold(@Nonnull Message m) {
        return m.bold(true);
    }

    /** Italic wrapper, on the same terms as {@link #bold}. */
    @Nonnull
    public static Message italic(@Nonnull Message m) {
        return m.italic(true);
    }

    /** Color wrapper for a hex string (e.g. {@code "#FFAA00"}). */
    @Nonnull
    public static Message color(@Nonnull Message m, @Nonnull String hex) {
        return m.color(hex);
    }

    private static void bindAll(@Nonnull Message m, @Nonnull Object... args) {
        for (int i = 0; i < args.length; i++) {
            bind(m, Integer.toString(i), args[i]);
        }
    }

    private static void bind(@Nonnull Message m, @Nonnull String key, @Nullable Object arg) {
        switch (arg) {
            case null -> m.param(key, Message.raw(""));
            case Message msg -> m.param(key, msg);
            case Integer i -> m.param(key, (int) i);
            case Long l -> m.param(key, (long) l);
            case Double d -> bindNumber(m, key, d);
            case Float f -> bindNumber(m, key, f);
            case Boolean b -> m.param(key, (boolean) b);
            // A String (or any other) arg is wrapped as a NESTED raw Message via the
            // param(key, Message) overload, NOT the bare param(key, String) overload -
            // the bare String overload emits a StringParamValue the client cannot
            // deserialize when the host property is a plain-String sink; a nested raw
            // Message routes through messageParams and always resolves.
            default -> m.param(key, Message.raw(arg.toString()));
        }
    }

    /**
     * A double or float arg, the one place every such number binds: rounded to {@link #FRACTION_DIGITS} places, a
     * whole value as a long (the client groups it, {@code 8} and {@code 15,000}), a fraction as {@link #decimal} (only
     * the digits it needs, {@code 2.5}, {@code 0.25}). Every slot shape reads it right on the client (release 0.8.3):
     * the client's formatter holds each param as one value, a nested message as its plain text, so {@code {0}} and
     * {@code {0, number}} print that text, and {@code {0, plural, ...}} parses it as a whole number, a fraction failing
     * to 0, and prints only the chosen option: {@code other} where 0 takes it (English and most), as the engine's
     * double did, since its text fails the same parse. Under French, Portuguese and Russian rules 0 takes {@code one}
     * or {@code many}, for this shape and the double alike; no single param can do better. A message param printing
     * over a plural's option is the SERVER's formatter ({@code MessageUtil.formatText}: logs, kick reasons), never a
     * player's screen. Not finite or past {@link #WHOLE_LIMIT}: the engine's double, as before.
     */
    private static void bindNumber(@Nonnull Message m, @Nonnull String key, double value) {
        if (!Double.isFinite(value) || Math.abs(value) >= WHOLE_LIMIT) {
            m.param(key, value);
            return;
        }
        BigDecimal shown = BigDecimal.valueOf(value).setScale(FRACTION_DIGITS, RoundingMode.HALF_UP)
                .stripTrailingZeros();
        if (shown.scale() <= 0) {
            m.param(key, shown.longValueExact());
            return;
        }
        m.param(key, decimal(shown));
    }

    /**
     * Is this bound message a number, not words: a bare {@link #num}, or the shape a fraction binds in
     * ({@link #bindNumber})? For a reader comparing what two lines say apart from their numbers.
     */
    public static boolean isNumber(@Nonnull FormattedMessage message) {
        String key = message.messageId;
        return NUM_KEY.equals(key) || DECIMAL_KEY.equals(key) || DECIMAL_NEGATIVE_KEY.equals(key);
    }

    /**
     * A number with a fraction, as the client's own grouping of its whole part, the locale's decimal mark (the lang
     * value's) and its fraction digits ({@code 1234.05} reads {@code 1,234.05}); a negative one through the negative
     * shape, so {@code -0.5} keeps its sign.
     */
    @Nonnull
    private static Message decimal(@Nonnull BigDecimal shown) {
        BigDecimal size = shown.abs();
        String plain = size.toPlainString();
        String digits = plain.substring(plain.indexOf('.') + 1);
        long whole = size.longValue();
        return key(shown.signum() < 0 ? DECIMAL_NEGATIVE_KEY : DECIMAL_KEY, whole, raw(digits));
    }
}
