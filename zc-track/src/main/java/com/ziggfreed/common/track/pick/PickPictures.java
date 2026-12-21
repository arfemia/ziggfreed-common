package com.ziggfreed.common.track.pick;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;

import com.ziggfreed.common.util.SafeLog;

/**
 * The seam a consumer fills so a talent whose file names no {@code Icon} still draws a picture of its own on every page
 * that draws a talent ({@link PickPicture}): each source names the items that stand for a pick from the consumer's own
 * assets (a mod with abilities: the ability the talent teaches or changes). The library asks every source and draws the
 * first item the server pictures, before its own fallbacks (the pick's branch, its track, its track's category). On a
 * server with no consumer filling it, those fallbacks alone answer. Any thread for a registration and for the reads.
 */
public final class PickPictures {

    /** What a consumer answers about a pick's picture. */
    @FunctionalInterface
    public interface Source {

        /**
         * The items standing for the pick {@code pickId} (lower-cased, the file's id), best first; empty for none. Read
         * at each paint of a talent: keep it to the folded assets, no store reads.
         */
        @Nonnull
        List<String> items(@Nonnull String pickId);
    }

    private static final Map<String, Source> SOURCES = new ConcurrentHashMap<>();

    private PickPictures() {
    }

    /** Fill the seam for {@code owner} (one source an owner; a second registration replaces the first). */
    public static void register(@Nonnull String owner, @Nonnull Source source) {
        SOURCES.put(owner.trim().toLowerCase(Locale.ROOT), source);
    }

    /** Take {@code owner}'s source out (a plugin shutting down). */
    public static void unregister(@Nonnull String owner) {
        SOURCES.remove(owner.trim().toLowerCase(Locale.ROOT));
    }

    /** The items the sources name for {@code pickId}, each source's best first, blanks left out; empty for none. */
    @Nonnull
    public static List<String> of(@Nonnull String pickId) {
        if (SOURCES.isEmpty()) {
            return List.of();
        }
        String id = pickId.trim().toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Source> entry : SOURCES.entrySet()) {
            try {
                for (String item : entry.getValue().items(id)) {
                    if (item != null && !item.isBlank()) {
                        out.add(item.trim());
                    }
                }
            } catch (Throwable t) {
                SafeLog.fine("[track] the picture source of '" + entry.getKey() + "' failed on the pick '" + id
                        + "': " + t.getMessage());
            }
        }
        return out;
    }
}
