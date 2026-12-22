package com.ziggfreed.common.commerce.page;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;

import com.ziggfreed.common.board.BoardEngine;
import com.ziggfreed.common.cost.Cost;
import com.ziggfreed.common.cost.CostEngine;
import com.ziggfreed.common.currency.CurrencyEngine;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.i18n.NeedText;
import com.ziggfreed.common.progress.gate.GateRefusal;
import com.ziggfreed.common.quest.LockReasons;
import com.ziggfreed.common.shop.ShopEngine;
import com.ziggfreed.common.shop.ShopOffer;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.ui.kit.DetailLine;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * A refusal TOKEN, turned into a line a player reads.
 *
 * <p>The engines answer in tokens on purpose - {@code "limit:daily"}, {@code "cost:currency:coin"} -
 * because only the surface knows the player's language and its own wording. This is that surface's
 * half, and it lives here rather than inside either page because both pages refuse for the same
 * reasons and a second wording for one sentence is how two screens start disagreeing.
 *
 * <p><b>What this class OWNS is the commerce vocabulary and nothing else.</b> Every token an engine
 * here defines is something the player can act on - buy fewer, come back tomorrow, earn more, free
 * a slot - so each has its own key. Everything else - a gate refusal ({@code factor:}/
 * {@code quest:}/{@code permission}), and any token this library has never heard of - DELEGATES to
 * the shared {@link LockReasons} mapping the objective book and every other locked surface read,
 * so a gate shut here reads with exactly the words it reads with everywhere else (a prerequisite
 * quest named, a factor's own asset-given name). {@link #KEY_LOCKED} survives only as the true
 * last resort, for a refusal with no token at all.
 *
 * <p>The mapping ({@link #of}, {@link #keyOf}) is pure: strings in, keys (or the shared mapping's line)
 * out, no engine and no page, which is what lets it be checked against the engines' own constants with
 * no server standing. {@link #lines} and {@link #line} are the words every page shows on top of it (the
 * storefront, a trainer's offer list, a board), so they read one wording and a new page gets it for free.
 */
@Internal
public final class CommerceRefusals {

    /** Shown for a gate refusal, and for any token this library does not recognise. */
    public static final String KEY_LOCKED = "refuse.locked";

    /** The commerce chrome every refusal line is a key of ({@code ziggfreedcommon.commerce.lang}). */
    private static final String CHROME_PREFIX = "ziggfreedcommon.commerce.";

    // Shop tokens.
    private static final String KEY_DISABLED = "refuse.disabled";
    private static final String KEY_UNKNOWN_OFFER = "refuse.unknown_offer";
    private static final String KEY_LIMIT_DAILY = "refuse.limit_daily";
    private static final String KEY_LIMIT_TOTAL = "refuse.limit_total";
    private static final String KEY_NO_ROOM = "refuse.no_room";
    private static final String KEY_CANNOT_PAY = "refuse.cannot_pay";
    private static final String KEY_REFUNDED = "refuse.refunded";

    // Board tokens.
    private static final String KEY_NOT_ON_BOARD = "refuse.not_on_board";
    private static final String KEY_ALREADY_CARRIED = "refuse.already_carried";
    private static final String KEY_SPENT_THIS_PERIOD = "refuse.spent_this_period";
    private static final String KEY_QUEST_REFUSED = "refuse.quest_refused";

    // Reroll tokens, shared by both: the two engines spell them identically, so does this.
    private static final String KEY_NO_REROLL = "refuse.no_reroll";
    private static final String KEY_REROLL_CAP = "refuse.reroll_cap";
    private static final String KEY_REROLL_NO_ALTERNATIVE = "refuse.reroll_no_alternative";

    /**
     * One refusal as a surface renders it: which line, the thing it is about when the token named
     * one, and - for a token the shared lock-reason mapping owns - the finished {@code line} to
     * paint verbatim.
     *
     * <p>The two ids say which part of the price an engine found short first. What the player reads
     * names every part still missing ({@link #need}), weighed against the whole price, so the ids are
     * only what the token carried. The {@code line} is non-null exactly when
     * the token was DELEGATED (a gate refusal, or something unrecognised): the page renders it as-is
     * instead of resolving {@code key} in its own domain, so a gate here reads with the same words as
     * everywhere else.
     */
    public record Refusal(@Nonnull String key, @Nullable String currencyId, @Nullable String itemId,
                          @Nullable Message line) {

        /** A line with nothing to name. */
        @Nonnull
        static Refusal plain(@Nonnull String key) {
            return new Refusal(key, null, null, null);
        }

        /** True when this is the generic locked line rather than a refusal of its own. */
        public boolean isGeneric() {
            return KEY_LOCKED.equals(key) && line == null;
        }

        /** True when the shared lock-reason mapping owns this token and {@link #line} is the answer. */
        public boolean isDelegated() {
            return line != null;
        }

        /** True when the payer cannot cover a price, so the line wants the price to say what is missing. */
        public boolean isUnpaid() {
            return KEY_CANNOT_PAY.equals(key);
        }
    }

    private CommerceRefusals() {
    }

    /** The line {@code token} reads as, and whatever it named. A null or blank token reads locked. */
    @Nonnull
    public static Refusal of(@Nullable String token) {
        if (token == null || token.isBlank()) {
            return Refusal.plain(KEY_LOCKED);
        }
        String t = token.trim();
        if (t.startsWith(ShopEngine.REASON_SHORT_CURRENCY)) {
            return new Refusal(KEY_CANNOT_PAY,
                    trimToNull(t.substring(ShopEngine.REASON_SHORT_CURRENCY.length())), null, null);
        }
        if (t.startsWith(ShopEngine.REASON_SHORT_ITEM)) {
            return new Refusal(KEY_CANNOT_PAY, null,
                    trimToNull(t.substring(ShopEngine.REASON_SHORT_ITEM.length())), null);
        }
        String key = keyOf(t);
        if (KEY_LOCKED.equals(key)) {
            // Not this vocabulary's token: the shared mapping answers, with the same line every
            // other locked surface shows for it.
            return new Refusal(KEY_LOCKED, null, null, LockReasons.line(t));
        }
        return Refusal.plain(key);
    }

    /** Just the line, for a caller with nothing to name. */
    @Nonnull
    public static String keyOf(@Nullable String token) {
        if (token == null || token.isBlank()) {
            return KEY_LOCKED;
        }
        String t = token.trim();
        if (t.startsWith(ShopEngine.REASON_SHORT_CURRENCY) || t.startsWith(ShopEngine.REASON_SHORT_ITEM)) {
            return KEY_CANNOT_PAY;
        }
        return switch (t) {
            case ShopEngine.REASON_DISABLED -> KEY_DISABLED;
            case ShopEngine.REASON_UNKNOWN_OFFER -> KEY_UNKNOWN_OFFER;
            case ShopEngine.REASON_LIMIT_DAILY -> KEY_LIMIT_DAILY;
            case ShopEngine.REASON_LIMIT_TOTAL -> KEY_LIMIT_TOTAL;
            case ShopEngine.REASON_NO_ROOM -> KEY_NO_ROOM;
            case ShopEngine.REASON_CANNOT_PAY -> KEY_CANNOT_PAY;
            case ShopEngine.REASON_REFUNDED -> KEY_REFUNDED;
            case BoardEngine.REASON_NOT_ON_BOARD -> KEY_NOT_ON_BOARD;
            case BoardEngine.REASON_ALREADY_CARRIED -> KEY_ALREADY_CARRIED;
            case BoardEngine.REASON_SPENT_THIS_PERIOD -> KEY_SPENT_THIS_PERIOD;
            case BoardEngine.REASON_REFUSED -> KEY_QUEST_REFUSED;
            case ShopEngine.REASON_NO_REROLL -> KEY_NO_REROLL;
            case ShopEngine.REASON_REROLL_CAP -> KEY_REROLL_CAP;
            case ShopEngine.REASON_NO_ALTERNATIVE -> KEY_REROLL_NO_ALTERNATIVE;
            case ShopEngine.REASON_REROLL_CANNOT_PAY -> KEY_CANNOT_PAY;
            // Anything else is not this vocabulary's token. This key-only view can only answer the
            // generic locked key for it; {@link #of} is the full read, which hands such a token to
            // the shared lock-reason mapping so a gate refusal renders its real ask.
            default -> KEY_LOCKED;
        };
    }

    /**
     * Why {@code subject} cannot buy {@code offer}, as the lines every page that sells through the shop
     * engine shows (the storefront, a trainer's offer list). Never empty.
     *
     * <p>A gate refusal names every unmet requirement from the evaluator's records through the shared
     * lock-reason mapping, as the board's locked contract does; a gate whose records name nothing falls
     * back to its token. A price the buyer cannot cover says every part still missing ({@link #need}),
     * weighed against the price the engine quotes this buyer. Any other refusal is its one sentence.
     */
    @Nonnull
    public static List<Message> lines(@Nonnull ShopEngine engine, @Nonnull Subject subject,
            @Nonnull ShopOffer offer, @Nullable String reason, @Nullable CurrencyText.Source names) {
        if (GateRefusal.fromToken(reason) != null) {
            List<Message> lines = LockReasons.linesOf(engine.gateRefusals(subject, offer));
            if (!lines.isEmpty()) {
                return lines;
            }
        }
        Refusal refusal = of(reason);
        if (refusal.isUnpaid()) {
            return List.of(need(engine.costs(), subject, engine.priceFor(subject, offer), names));
        }
        return List.of(lineOf(refusal));
    }

    /**
     * One refusal token as its sentence, for a caller with no price in hand (a storefront that closed,
     * a board's take). A price that could not be paid says only that here; a caller holding the price
     * reads {@link #line(String, CostEngine, Subject, Cost, CurrencyText.Source)}, which says what is
     * missing.
     */
    @Nonnull
    public static Message line(@Nullable String reason) {
        return lineOf(of(reason));
    }

    /**
     * One refusal token as its sentence, for a caller holding the price it refused ({@code price}, a
     * reroll's): a price {@code subject} could not cover says what is still missing ({@link #need}),
     * any other refusal reads as {@link #line(String)}.
     */
    @Nonnull
    public static Message line(@Nullable String reason, @Nonnull CostEngine costs, @Nonnull Subject subject,
            @Nonnull Cost price, @Nullable CurrencyText.Source names) {
        Refusal refusal = of(reason);
        return refusal.isUnpaid() ? need(costs, subject, price, names) : lineOf(refusal);
    }

    /**
     * The one line for a price {@code subject} cannot pay: every part still missing, each at the amount
     * it lacks ("You still need 3 Mastery Points and 250 Essence of Life."), an either-or price by what
     * either way still needs. Every surface that refuses a {@link Cost} says this, so a new priced thing
     * gets it by handing over the price. The plain cannot-pay line when nothing is missing any more (a
     * balance that moved since the check) or the wallets cannot be read.
     */
    @Nonnull
    public static Message need(@Nonnull CostEngine costs, @Nonnull Subject subject, @Nonnull Cost price,
            @Nullable CurrencyText.Source names) {
        try {
            return need(costs.currencies(), costs.unpaid(subject, price), names, null);
        } catch (Throwable t) {
            SafeLog.fine("[commerce] what a price still lacks could not be weighed: " + t.getMessage());
            return chrome(KEY_CANNOT_PAY);
        }
    }

    /**
     * {@link #need} for what is already known to be missing ({@link CostEngine#unpaid}, weighed by the installed
     * engine, which names its wallets): each part in the reading the price itself lists with
     * ({@link CommerceChips#priceLines}), so a refusal and the price above it never word one amount two ways. The
     * plain cannot-pay line for a free {@code unpaid}.
     */
    @Nonnull
    public static Message need(@Nonnull Cost unpaid, @Nullable CurrencyText.Source names) {
        return need(unpaid, names, null);
    }

    /**
     * {@link #need(Cost, CurrencyText.Source)} said of {@code who} ("Mira still needs ..."), for a line an operator
     * reads about another player; of the reader when null.
     */
    @Nonnull
    public static Message need(@Nonnull Cost unpaid, @Nullable CurrencyText.Source names, @Nullable Message who) {
        return need(CommerceChips.installedCurrencies(), unpaid, names, who);
    }

    /** The need line with each wallet named by {@code currencies}, the engine that weighed {@code unpaid}. */
    @Nonnull
    private static Message need(@Nullable CurrencyEngine currencies, @Nonnull Cost unpaid,
            @Nullable CurrencyText.Source names, @Nullable Message who) {
        List<Message> parts = new ArrayList<>();
        for (DetailLine part : CommerceChips.priceLines(currencies, unpaid, null, names)) {
            parts.add(part.text());
        }
        Message line = unpaid.combine() == Cost.Combine.ANY ? NeedText.either(parts, who) : NeedText.all(parts, who);
        return line != null ? line : chrome(KEY_CANNOT_PAY);
    }

    @Nonnull
    private static Message lineOf(@Nonnull Refusal refusal) {
        return refusal.line() != null ? refusal.line() : chrome(refusal.key());
    }

    @Nonnull
    private static Message chrome(@Nonnull String key, @Nonnull Object... args) {
        return Msg.key(CHROME_PREFIX + key, args);
    }

    @Nullable
    private static String trimToNull(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
