package com.ziggfreed.common.objectives.title;

import java.util.Locale;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.feedback.moment.FeedbackEngine;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * What a mark is CALLED and how it LOOKS, the readings every mark surface shares, so the picker, every name, the reward
 * chip and the notice cannot disagree.
 *
 * <p><b>The name ladder</b> is the title's: the mark's {@code Text.TitleKey} (its slots filled from
 * {@code Text.TextArgs.Title}), else {@code mark.<id>.name} from whichever loaded lang file ships it, else its typed
 * {@code Text.DisplayName}, else the id spelled out. A name is for the picker, a chip and the notice, never beside a
 * player's name: beside a name a mark is its look alone ({@link #sign}, {@link #plate}), which needs no translation.
 */
@Internal
public final class MarkText {

    /** The key family the shipped {@code ziggfreedcommon.mark.lang} resolves under. */
    public static final String PREFIX = "ziggfreedcommon.mark.";

    /** The line a name and a mark sit in: {0} the name built so far, {1} the mark. */
    static final String NAME_KEY = PREFIX + "name";

    /** How a Mark reward reads on a chip: {0} the mark's name, {1} its sign. */
    static final String CHIP_KEY = PREFIX + "chip";

    /** How a Mark reward with no sign of its own reads on a chip: {0} the mark's name. */
    static final String CHIP_PLAIN_KEY = PREFIX + "chip.plain";

    /** The feedback moment fired for a NEW mark; the shipped default toasts its name and says where to choose it. */
    public static final String UNLOCKED_MOMENT = "Mark_Unlocked";

    /** The moment value carrying the mark's localized name. */
    static final String NAME_ARG = "name";

    /** The moment value carrying the mark's sign as it shows beside a name. */
    static final String SIGN_ARG = "sign";

    /** The moment value carrying the mark's id. */
    static final String MARK_ARG = "mark";

    private MarkText() {
    }

    /** The convention name key, without a namespace: {@code mark.<id>.name}. */
    @Nonnull
    public static String nameKey(@Nonnull String markId) {
        return "mark." + lower(markId) + ".name";
    }

    /** The convention flavor key: {@code mark.<id>.flavor}. */
    @Nonnull
    public static String flavorKey(@Nonnull String markId) {
        return "mark." + lower(markId) + ".flavor";
    }

    /** What the mark is called, reading its folded file when one is loaded. */
    @Nonnull
    public static Message nameOf(@Nonnull String markId) {
        return nameOf(markId, MarkConfig.getInstance().resolve(markId));
    }

    /** What the mark is called, by the ladder above. */
    @Nonnull
    public static Message nameOf(@Nonnull String markId, @Nullable MarkAsset mark) {
        return TitleText.named(mark == null ? null : mark.text(), nameKey(markId), markId);
    }

    /** How the mark was earned, reading its folded file; null when nothing describes it. */
    @Nullable
    public static Message flavorOf(@Nonnull String markId) {
        MarkAsset mark = MarkConfig.getInstance().resolve(markId);
        return TitleText.described(mark == null ? null : mark.text(), flavorKey(markId));
    }

    /**
     * The mark as it shows beside a name in a menu or a chat line: its {@code Symbol} in its {@code Colour} (the name's
     * own colour when it writes none), plain text and never translated; null for a mark with no symbol.
     */
    @Nullable
    public static Message sign(@Nullable MarkAsset mark) {
        MarkAsset.Look look = mark == null ? null : mark.look();
        String symbol = look == null ? null : look.symbol();
        if (symbol == null) {
            return null;
        }
        Message raw = Msg.raw(symbol);
        String colour = look.colour();
        return colour == null ? raw : Msg.color(raw, colour);
    }

    /** The mark above a head: its {@code Plate}, else its {@code Symbol}, plain text; null for none. */
    @Nullable
    public static String plate(@Nullable MarkAsset mark) {
        MarkAsset.Look look = mark == null ? null : mark.look();
        return look == null ? null : look.plate();
    }

    /** {@code name} with {@code sign} after it, through the shipped line (a translator may move the mark). */
    @Nonnull
    public static Message beside(@Nonnull Message name, @Nonnull Message sign) {
        return Msg.key(NAME_KEY, name, sign);
    }

    /**
     * How a Mark reward reads on a reward chip, every surface that lists one: its name and the sign it shows after the
     * player's name, or its name alone for a mark with no sign.
     */
    @Nonnull
    public static Message chip(@Nonnull String markId) {
        MarkAsset mark = MarkConfig.getInstance().resolve(markId);
        Message sign = sign(mark);
        Message name = nameOf(markId, mark);
        return sign == null ? Msg.key(CHIP_PLAIN_KEY, name) : Msg.key(CHIP_KEY, name, sign);
    }

    /** Tell {@code who} the mark is theirs now. Guarded whole: a notice must never undo the unlock. */
    static void announceUnlocked(@Nonnull Subject who, @Nonnull String markId) {
        try {
            if (!FeedbackEngine.answers(UNLOCKED_MOMENT)) {
                return;
            }
            MarkAsset mark = MarkConfig.getInstance().resolve(markId);
            Message sign = sign(mark);
            FeedbackEngine.fire(UNLOCKED_MOMENT, who, Map.of(MARK_ARG, markId, NAME_ARG, nameOf(markId, mark),
                    SIGN_ARG, sign == null ? Msg.raw("") : sign));
        } catch (Throwable t) {
            SafeLog.fine("[mark] the unlock notice for '" + markId + "' could not be drawn: " + t.getMessage());
        }
    }

    @Nonnull
    private static String lower(@Nonnull String markId) {
        return markId.trim().toLowerCase(Locale.ROOT);
    }
}
