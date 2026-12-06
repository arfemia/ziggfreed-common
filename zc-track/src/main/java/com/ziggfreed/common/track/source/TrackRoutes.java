package com.ziggfreed.common.track.source;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.progress.runtime.Moment;
import com.ziggfreed.common.util.SafeLog;

/**
 * The routes a source may pay through in place of one {@code Track} ({@link TrackSourceAsset#route()}): a mod that
 * decides which of its tracks a moment trains (the skill the weapon that landed a kill trains, every skill an
 * ability's hit names) registers a route by id, and every source naming that id pays its matched row onto each track
 * the route answers, at the share it gives, through the source's own knobs (its soft gate per track, its spawner
 * switch and live {@code Requires}, its diminishing returns counted once for the moment). The library registers none
 * (M513): a source naming a route nobody registered pays nothing, as one naming a missing track does.
 *
 * <p>Registered at setup; a re-registration replaces the route of that id. A route is asked on the world thread,
 * inside the moment's reaction, once per moment its table covers.
 */
public final class TrackRoutes {

    /** One track a route pays and the share of the row it takes (1 the whole row). */
    public record Routed(@Nonnull String trackId, double share) {

        /** A whole row onto {@code trackId}. */
        @Nonnull
        public static Routed whole(@Nonnull String trackId) {
            return new Routed(trackId, 1.0);
        }
    }

    /** What a route answers for one moment. */
    @FunctionalInterface
    public interface TrackRoute {

        /**
         * The tracks {@code moment} trains, each with its share; a track listed twice is paid twice. Empty for a
         * moment that trains none. World thread.
         */
        @Nonnull
        List<Routed> routes(@Nonnull Moment moment);
    }

    private static final Map<String, TrackRoute> ROUTES = new ConcurrentHashMap<>();

    private TrackRoutes() {
    }

    /** Register {@code route} under {@code id} (any case), replacing one registered before. Setup. */
    public static void register(@Nonnull String id, @Nonnull TrackRoute route) {
        String key = key(id);
        if (key == null) {
            throw new IllegalArgumentException("a track route needs an id");
        }
        ROUTES.put(key, route);
        TrackSources.invalidate();
    }

    /** Take the route {@code id} out (a test, a consumer shutting down). */
    public static void unregister(@Nonnull String id) {
        String key = key(id);
        if (key != null && ROUTES.remove(key) != null) {
            TrackSources.invalidate();
        }
    }

    /** Is a route registered under {@code id} (any case)? */
    public static boolean has(@Nullable String id) {
        String key = key(id);
        return key != null && ROUTES.containsKey(key);
    }

    /** What the route {@code id} answers for {@code moment}; empty when none is registered or it throws. */
    @Nonnull
    static List<Routed> routes(@Nonnull String id, @Nonnull Moment moment) {
        String key = key(id);
        TrackRoute route = key == null ? null : ROUTES.get(key);
        if (route == null) {
            return List.of();
        }
        try {
            List<Routed> out = route.routes(moment);
            return out == null ? List.of() : out;
        } catch (Throwable t) {
            SafeLog.fine("[track] the route '" + id + "' could not answer a " + moment.kindId() + ": "
                    + t.getMessage());
            return List.of();
        }
    }

    @Nullable
    private static String key(@Nullable String id) {
        return id == null || id.isBlank() ? null : id.trim().toLowerCase(Locale.ROOT);
    }
}
