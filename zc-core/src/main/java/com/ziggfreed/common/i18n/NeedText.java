package com.ziggfreed.common.i18n;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.util.Internal;

/**
 * What a player still lacks to pay for something, as the one line every refusal for a price says ("You still need
 * 3 Mastery Points and 250 Essence of Life."), from {@code ziggfreedcommon.need.lang}.
 *
 * <p>The library's one wording for "you cannot pay for this": a shop's purchase and reroll, a talent, a stance, a
 * saved build's swap, a fusion, a dungeon's entry and a consumer's own price all end here, so a new priced thing says
 * what is missing by building its parts and calling {@link #all} or {@link #either}. A price in {@code Cost} form
 * reaches it through the commerce refusal words, which build each part the way the price itself reads; a part
 * outside commerce (a stat a cast spends, an item a dungeon asks for) is {@link Msg#amount}. A part is a localized
 * {@link Message} with its count a typed number, so the count and its noun read right in every language; the parts
 * join through {@link ListText}. Said to someone about another player (an operator's command), the forms taking
 * {@code who} name that player ("Mira still needs ...").
 */
@Internal
public final class NeedText {

    /** The key family every line here resolves under ({@code ziggfreedcommon.need.lang}). */
    private static final String PREFIX = "ziggfreedcommon.need.";

    private NeedText() {
    }

    /**
     * "You still need A, B and C.": every part is missing (a price that wants all of them). Null for no parts, so a
     * caller with nothing to name keeps its own line.
     */
    @Nullable
    public static Message all(@Nonnull List<Message> parts) {
        return all(parts, null);
    }

    /** {@link #all(List)} said of {@code who} ("Mira still needs A and B."), or of the reader when null. */
    @Nullable
    public static Message all(@Nonnull List<Message> parts, @Nullable Message who) {
        return line(ListText.all(parts), who);
    }

    /**
     * "You still need A or B.": any one part would do (an either-or price, none of whose ways is met yet). Null for
     * no parts.
     */
    @Nullable
    public static Message either(@Nonnull List<Message> parts) {
        return either(parts, null);
    }

    /** {@link #either(List)} said of {@code who}, or of the reader when null. */
    @Nullable
    public static Message either(@Nonnull List<Message> parts, @Nullable Message who) {
        return line(ListText.any(parts), who);
    }

    @Nullable
    private static Message line(@Nullable Message missing, @Nullable Message who) {
        if (missing == null) {
            return null;
        }
        return who == null ? Msg.key(PREFIX + "line", missing) : Msg.key(PREFIX + "line.named", who, missing);
    }
}
