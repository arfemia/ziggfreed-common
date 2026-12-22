package com.ziggfreed.common.i18n;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BinaryOperator;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.util.Internal;

/**
 * A list read as one phrase in the reader's own words ({@code ziggfreedcommon.fmt.lang}'s {@code list.*}): "A, B and
 * C" when every part counts, "A, B or C" when any one would do. The library's one list joiner: the parts of a price
 * still missing ({@link NeedText}), the targets an act's words name (zc-entity's {@code ActWords}) and what a rank
 * opens all join through it, so a translator writes "and", "or" and the comma once.
 */
@Internal
public final class ListText {

    /** The key family the joiners resolve under ({@code ziggfreedcommon.fmt.lang}). */
    private static final String PREFIX = "ziggfreedcommon.fmt.list.";

    private ListText() {
    }

    /** Two parts, both of them ("A and B"). */
    @Nonnull
    public static Message and(@Nonnull Message first, @Nonnull Message second) {
        return Msg.key(PREFIX + "and", first, second);
    }

    /** Two parts, either of them ("A or B"). */
    @Nonnull
    public static Message or(@Nonnull Message first, @Nonnull Message second) {
        return Msg.key(PREFIX + "or", first, second);
    }

    /** Every part, commas between and "and" before the last ("A, B and C"); null parts left out, null for none. */
    @Nullable
    public static Message all(@Nonnull List<Message> parts) {
        return joined(parts, ListText::and);
    }

    /** Any one part, commas between and "or" before the last ("A, B or C"); null parts left out, null for none. */
    @Nullable
    public static Message any(@Nonnull List<Message> parts) {
        return joined(parts, ListText::or);
    }

    @Nullable
    private static Message joined(@Nonnull List<Message> parts, @Nonnull BinaryOperator<Message> last) {
        List<Message> named = new ArrayList<>();
        for (Message part : parts) {
            if (part != null) {
                named.add(part);
            }
        }
        if (named.isEmpty()) {
            return null;
        }
        Message out = named.get(0);
        for (int i = 1; i < named.size(); i++) {
            out = i == named.size() - 1 ? last.apply(out, named.get(i))
                    : Msg.key(PREFIX + "comma", out, named.get(i));
        }
        return out;
    }
}
