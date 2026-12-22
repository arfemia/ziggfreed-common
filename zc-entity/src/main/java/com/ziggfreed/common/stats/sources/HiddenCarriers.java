package com.ziggfreed.common.stats.sources;

import java.util.Map;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.WarnOnce;

/**
 * The effects that only carry a stat into the game's own step (a resistance stat's hidden effect, a damage bonus's), so
 * a reader of who gives what never counts the stat and its carrier both. Whoever writes such effects says which are its
 * own ({@link #register}: zc-effects does for every family of its one stat-to-effect pass, as it registers it); none
 * registered, every effect is a giver. Registered at setup, read on any thread.
 */
@Internal
public final class HiddenCarriers {

    /** By owner. */
    private static final Map<String, Predicate<String>> OWNERS = new ConcurrentSkipListMap<>();

    private static final WarnOnce FAILURES = new WarnOnce();

    private HiddenCarriers() {
    }

    /**
     * Say that every effect whose id {@code owns} accepts only carries a stat, as {@code owner} (a family of such effects,
     * by the prefix its ids share, say); the same owner again replaces it. Set at setup.
     */
    public static void register(@Nonnull String owner, @Nonnull Predicate<String> owns) {
        OWNERS.put(owner, owns);
        FAILURES.forget(owner);
    }

    /** Does the effect {@code effectId} only carry a stat? Never throws: an owner that does claims nothing, named once. */
    public static boolean isHidden(@Nullable String effectId) {
        if (effectId == null) {
            return false;
        }
        for (Map.Entry<String, Predicate<String>> one : OWNERS.entrySet()) {
            try {
                if (one.getValue().test(effectId)) {
                    return true;
                }
            } catch (Throwable t) {
                FAILURES.warn(one.getKey(), "[stats] whether '" + effectId + "' only carries a stat could not be asked "
                        + "of '" + one.getKey() + "', so a stat sheet lists it as a giver", t);
            }
        }
        return false;
    }
}
