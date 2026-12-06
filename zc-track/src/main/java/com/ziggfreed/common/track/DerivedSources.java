package com.ziggfreed.common.track;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.util.SafeLog;

/**
 * Which of a derived track's usable sources count on this server now ({@link TrackDerivation#counted}): every one, by
 * default, and so on a server running the library alone (M513). A consumer that keeps its own on and off word for its
 * tracks outside the track files (a mod whose owner switches a skill off in that mod's own file, or whose skill needs a
 * server feature) registers one rule naming which of its tracks count; a source counts only while every registered rule
 * keeps it. A rule answers for the server, never a player, so it is no gate on anybody (a gate is a {@code Requires}
 * block): it only mirrors the consumer's own switches into the readings. It is asked live at every reading, so a switch
 * the consumer flips moves the reading at once; keep it cheap. A rule that throws keeps the source, warned once until
 * it is registered again.
 */
public final class DerivedSources {

    /** One consumer's word on which of its tracks count as a derived track's source here. */
    @FunctionalInterface
    public interface Rule {

        /** Does {@code source}, a usable track a derived track reads, count on this server now? */
        boolean counts(@Nonnull TrackAsset source);
    }

    /** Each consumer's rule, by its owner id (lower-cased). */
    private static final Map<String, Rule> RULES = new ConcurrentHashMap<>();

    /** The owners whose rule threw, warned once until registered again. */
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    private DerivedSources() {
    }

    /** Register {@code owner}'s rule, replacing any it held; null takes it out. */
    public static void register(@Nonnull String owner, @Nullable Rule rule) {
        String key = owner.trim().toLowerCase(Locale.ROOT);
        WARNED.remove(key);
        if (rule == null) {
            RULES.remove(key);
        } else {
            RULES.put(key, rule);
        }
    }

    /** Does {@code source} count: kept by every registered rule (true with none)? */
    public static boolean counts(@Nonnull TrackAsset source) {
        if (RULES.isEmpty()) {
            return true;
        }
        for (Map.Entry<String, Rule> rule : RULES.entrySet()) {
            try {
                if (!rule.getValue().counts(source)) {
                    return false;
                }
            } catch (Throwable t) {
                if (WARNED.add(rule.getKey())) {
                    SafeLog.warn("[track] the derived-source rule of '" + rule.getKey() + "' failed, so its sources "
                            + "count: " + t.getMessage());
                }
            }
        }
        return true;
    }
}
