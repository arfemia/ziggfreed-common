package com.ziggfreed.common.objectives.look;

import java.util.Locale;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.feedback.moment.FeedbackEngine;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.objectives.title.TitleText;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * What a look is CALLED and the words every look surface says, so the picker, a reward chip, the command and the notice
 * cannot disagree.
 *
 * <p><b>The name ladder</b> is the title's ({@link TitleText#named}): the look's {@code Text.TitleKey} (its slots filled
 * from {@code Text.TextArgs.Title}), else {@code look.<id>.name} from whichever loaded lang file ships it, else its typed
 * {@code Text.DisplayName}, else the id spelled out. Its one line is {@code Text.FlavorKey}, else
 * {@code look.<id>.flavor}, else none.
 */
@Internal
public final class LookText {

    /** The key family the shipped {@code ziggfreedcommon.look.lang} resolves under. */
    public static final String PREFIX = "ziggfreedcommon.look.";

    /** How a Look reward reads on a chip: {0} the look's name. */
    static final String CHIP_KEY = PREFIX + "chip";

    /** The feedback moment fired for a NEW look the player does not wear yet: its name, and where to wear it. */
    public static final String UNLOCKED_MOMENT = "Look_Unlocked";

    /** The feedback moment fired for a NEW look worn at once (they wore none): its name, and where to switch. */
    public static final String UNLOCKED_WORN_MOMENT = "Look_Unlocked_Worn";

    /** The moment value carrying the look's localized name. */
    static final String NAME_ARG = "name";

    /** The moment value carrying the look's id. */
    static final String LOOK_ARG = "look";

    private LookText() {
    }

    /** The convention name key, without a namespace: {@code look.<id>.name}. */
    @Nonnull
    public static String nameKey(@Nonnull String lookId) {
        return "look." + lower(lookId) + ".name";
    }

    /** The convention line key: {@code look.<id>.flavor}. */
    @Nonnull
    public static String flavorKey(@Nonnull String lookId) {
        return "look." + lower(lookId) + ".flavor";
    }

    /** What the look is called, reading its folded file when one is loaded. */
    @Nonnull
    public static Message nameOf(@Nonnull String lookId) {
        return nameOf(lookId, LookConfig.getInstance().resolve(lookId));
    }

    /** What the look is called, by the ladder above. */
    @Nonnull
    public static Message nameOf(@Nonnull String lookId, @Nullable LookAsset look) {
        return TitleText.named(look == null ? null : look.text(), nameKey(lookId), lookId);
    }

    /** The look's one line, reading its folded file; null when nothing describes it. */
    @Nullable
    public static Message flavorOf(@Nonnull String lookId) {
        LookAsset look = LookConfig.getInstance().resolve(lookId);
        return TitleText.described(look == null ? null : look.text(), flavorKey(lookId));
    }

    /** How a Look reward reads on a reward chip: "Look:" and its name. */
    @Nonnull
    public static Message chip(@Nonnull String lookId) {
        return Msg.key(CHIP_KEY, nameOf(lookId));
    }

    /** A line of the looks on the title picker, from the shipped player-facing file: {@code picker.<key>}. */
    @Nonnull
    public static Message picker(@Nonnull String key, @Nonnull Object... args) {
        return Msg.key(PREFIX + "picker." + key, args);
    }

    /**
     * Tell {@code who} the look is theirs now, naming it and where to wear it ({@code wornNow}: it was put on at once,
     * so the line says where to switch instead). Guarded whole: a notice must never undo the unlock.
     */
    static void announceUnlocked(@Nonnull Subject who, @Nonnull String lookId, boolean wornNow) {
        String moment = wornNow ? UNLOCKED_WORN_MOMENT : UNLOCKED_MOMENT;
        try {
            if (!FeedbackEngine.answers(moment)) {
                return;
            }
            FeedbackEngine.fire(moment, who, Map.of(LOOK_ARG, lookId, NAME_ARG, nameOf(lookId)));
        } catch (Throwable t) {
            SafeLog.fine("[look] the notice for '" + lookId + "' could not be drawn: " + t.getMessage());
        }
    }

    @Nonnull
    private static String lower(@Nonnull String lookId) {
        return lookId.trim().toLowerCase(Locale.ROOT);
    }
}
