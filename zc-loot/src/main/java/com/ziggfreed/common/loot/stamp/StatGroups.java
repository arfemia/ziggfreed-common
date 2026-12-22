package com.ziggfreed.common.loot.stamp;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.i18n.LangCatalog;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.util.Internal;

/**
 * Which group a page lists a stat under ("Attack", "Defense"), asked here once as {@link StatPictures} is asked for its
 * picture. A stat says its own group in its own file, as a native tag holding one word:
 *
 * <pre>{@code
 * "Tags": { "ZigStatGroup": [ "Attack" ] }
 * }</pre>
 *
 * <p>A stat whose file is not one's own (the game's, another mod's) takes it from a {@code StatDisplays} file's
 * {@code Group} ({@link StatDisplayAsset}), which wins over the tag as its {@code Icon} does.
 *
 * <p><b>A word is a group once it has a title</b>: the lang line {@value #TITLE}{@code <word, lower case>}. So a mod or a
 * pack adds a group with the word in its stats' files and that one line, and no list here knows it. A stat that names no
 * word, or one nobody titled, is in {@link #OTHER}, never hidden. It is not the family a grant is priced by
 * ({@code ZigGrantFamily}).
 */
@Internal
public final class StatGroups {

    /** The stat tag naming its group. */
    public static final String TAG = "ZigStatGroup";

    /** The group of every stat that names none. Always the last. */
    public static final String OTHER = "other";

    /** A group's title, its word appended in lower case ({@code ziggfreedcommon.statgroup.lang}). */
    static final String TITLE = "ziggfreedcommon.statgroup.";

    /** What a page lists first, in this order; any other group follows by its word, then {@link #OTHER}. */
    private static final List<String> FIRST = List.of("attack", "defense", "body", "gathering");

    /** The order a page lists groups in. */
    public static final Comparator<String> ORDER = Comparator.comparingInt(StatGroups::rank)
            .thenComparing(Comparator.naturalOrder());

    private StatGroups() {
    }

    /** {@code statId}'s group, a word in lower case; {@link #OTHER} for one naming none, or one nobody titled. */
    @Nonnull
    public static String of(@Nullable String statId) {
        if (statId == null || statId.isBlank()) {
            return OTHER;
        }
        String id = statId.trim();
        return pick(StatDeclarations.authored(id, StatDisplayAsset::getGroup), StatDeclarations.tag(id, TAG),
                StatGroups::isTitled);
    }

    /** What a page calls {@code group} (any case). */
    @Nonnull
    public static Message title(@Nonnull String group) {
        return Msg.key(TITLE + known(group, StatGroups::isTitled));
    }

    /** The first of the two that names a titled group, else {@link #OTHER} (pure: the seam a unit test drives). */
    @Nonnull
    static String pick(@Nullable String authored, @Nullable String tagged, @Nonnull Predicate<String> titled) {
        String first = known(authored, titled);
        return first.equals(OTHER) ? known(tagged, titled) : first;
    }

    @Nonnull
    private static String known(@Nullable String word, @Nonnull Predicate<String> titled) {
        String group = word == null ? "" : word.trim().toLowerCase(Locale.ROOT);
        return !group.isEmpty() && titled.test(group) ? group : OTHER;
    }

    private static boolean isTitled(@Nonnull String group) {
        return LangCatalog.has(TITLE + group);
    }

    private static int rank(@Nonnull String group) {
        int first = FIRST.indexOf(group);
        return first >= 0 ? first : group.equals(OTHER) ? FIRST.size() + 1 : FIRST.size();
    }
}
