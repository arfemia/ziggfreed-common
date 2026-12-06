package com.ziggfreed.common.track.fusion;

import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.track.TrackKey;

/**
 * One fusion as it casts: its id, its two parts in cast order, the file that authored it (null for the plain chain of
 * a pair no file names), what it costs and waits ({@link FusionMath#compose}) and its chain's timeline
 * ({@link FusionMath#timeline}). Built by {@link Fusions#pair}; never stored, so a retuned file or setting reads at
 * once.
 *
 * <p>An authored fusion's id is its file's; a plain chain's is {@code fusion_<first>_with_<second>}
 * ({@link #plainId}), lower case, so a mod keeping it (a key the fused ability is bound to) reads the same pair back
 * after a restart.
 */
public record Fusion(@Nonnull String id, @Nonnull String first, @Nonnull String second,
                     @Nullable FusionAsset asset, @Nonnull FusionMath.Composed composed,
                     @Nonnull List<FusionMath.Step> steps) {

    /** The prefix of a plain chain's id. */
    public static final String PLAIN_PREFIX = "fusion_";

    /** What stands between a plain chain's two parts in its id. */
    public static final String PLAIN_JOIN = "_with_";

    /** Was this fusion authored by a file (its own name, timing and effect)? */
    public boolean authored() {
        return asset != null;
    }

    /** The localization key the fused ability is named by, or null (then it is named after its parts). */
    @Nullable
    public String titleKey() {
        return asset == null ? null : asset.titleKey();
    }

    /** The localization key of the line on what it does, or null. */
    @Nullable
    public String flavorKey() {
        return asset == null ? null : asset.flavorKey();
    }

    /** The item standing for it, or null (then its first part's). */
    @Nullable
    public String icon() {
        return asset == null ? null : asset.icon();
    }

    /** How long the chain runs from the press to its last step, in milliseconds. */
    public long lengthMs() {
        return FusionMath.lengthMs(steps);
    }

    /** The id of the plain chain of {@code first} then {@code second}: {@code fusion_<first>_with_<second>}. */
    @Nonnull
    public static String plainId(@Nonnull String first, @Nonnull String second) {
        return PLAIN_PREFIX + TrackKey.normalize(first) + PLAIN_JOIN + TrackKey.normalize(second);
    }

    /** Is {@code id} (any case) shaped like a plain chain's id? */
    public static boolean isPlainId(@Nullable String id) {
        String key = TrackKey.normalize(id);
        return key.startsWith(PLAIN_PREFIX) && key.indexOf(PLAIN_JOIN, PLAIN_PREFIX.length()) > PLAIN_PREFIX.length();
    }

    /**
     * The two parts a plain chain's {@code id} names, read with {@code isPart} (lower-case ids): the first split at
     * {@value #PLAIN_JOIN} whose two halves are both parts, so a part whose own id holds the word still reads. Null for
     * an id of another shape or one naming no two parts.
     */
    @Nullable
    public static String[] splitPlainId(@Nullable String id, @Nonnull Predicate<String> isPart) {
        if (!isPlainId(id)) {
            return null;
        }
        String body = TrackKey.normalize(id).substring(PLAIN_PREFIX.length());
        int from = 0;
        while (true) {
            int at = body.indexOf(PLAIN_JOIN, from);
            if (at <= 0) {
                return null;
            }
            String first = body.substring(0, at);
            String second = body.substring(at + PLAIN_JOIN.length());
            if (!second.isEmpty() && isPart.test(first) && isPart.test(second)) {
                return new String[] {first, second};
            }
            from = at + 1;
        }
    }

    @Nonnull
    @Override
    public String toString() {
        return String.format(Locale.ROOT, "Fusion[%s: %s then %s]", id, first, second);
    }
}
