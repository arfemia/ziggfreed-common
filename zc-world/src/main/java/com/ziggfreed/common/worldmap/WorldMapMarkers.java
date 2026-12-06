package com.ziggfreed.common.worldmap;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.protocol.packets.worldmap.MapMarker;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.WorldMapTracker;
import com.hypixel.hytale.server.core.universe.world.worldmap.WorldMapManager;
import com.hypixel.hytale.server.core.universe.world.worldmap.markers.MapMarkerBuilder;
import com.hypixel.hytale.server.core.universe.world.worldmap.markers.MarkersCollector;
import com.ziggfreed.common.entity.PlayerIdentityCache;
import com.ziggfreed.common.util.SafeLog;

/**
 * A thin, reusable wrapper over Hytale's native {@code WorldMapManager} POI / marker
 * API for placing markers on the in-game world map + compass. Two flavors:
 *
 * <ul>
 *   <li><b>Global POI</b> ({@link #place}/{@link #remove}/{@link #clearAll}) - a marker
 *       written into {@code WorldMapManager.getPointsOfInterest()}, which the engine's
 *       built-in {@code POIMarkerProvider} broadcasts to EVERY player in the world. The
 *       backing map is a {@code ConcurrentHashMap}, so these ops are thread-safe.</li>
 *   <li><b>Per-player</b> ({@link #registerProvider}/{@link #unregisterProvider}) - a
 *       {@link PlayerMarkerProvider} the consumer implements to return the markers a
 *       GIVEN player should see (e.g. their own active-quest waypoints). Adapted onto
 *       the native per-player {@code MarkerProvider} and try-guarded.</li>
 * </ul>
 *
 * <p>Build a marker via {@link #marker} (hides the {@code MapMarkerBuilder} +
 * {@code Transform} plumbing). {@code icon} is a client map-marker texture id (e.g.
 * {@code "Portal.png"} / {@code "Home.png"}); {@code name} is an optional {@link Message}
 * shown on hover (a translation key resolves per-locale client-side). Every engine call
 * is try-guarded so a missing world / manager degrades to a no-op, never a throw.
 *
 * <p><b>Rendering precondition:</b> the {@code WorldMapManager} only delivers markers
 * while the world has its compass or world map enabled
 * ({@code World.isCompassUpdating() || isWorldMapEnabled()}); a bespoke instance world
 * with both off shows nothing until {@code World.setCompassUpdating(true)} is set.
 *
 * <p><b>Key collisions:</b> the engine pre-registers providers under {@code "poi"},
 * {@code "spawn"}, {@code "respawn"}, {@code "death"}, {@code "personal"},
 * {@code "shared"}, {@code "playerIcons"} - a consumer provider/marker id must avoid
 * those. Prefer a mod-prefixed key.
 */
public final class WorldMapMarkers {

    private WorldMapMarkers() {
    }

    /**
     * A per-player marker source: return the markers {@code player} should see this
     * update (empty for none). Build each via {@link WorldMapMarkers#marker}. Runs on
     * the world-map tracker thread; keep it allocation-light and exception-free (it is
     * try-guarded regardless).
     *
     * <p>{@code viewerId} is the viewing player's UUID, already resolved by
     * {@link #registerProvider} through {@link PlayerIdentityCache} - so a provider keying
     * per-player state by uuid (the usual shape) never has to derive an identity from the bare
     * {@link Player} itself, which off this thread has no supported accessor at all. A provider
     * is only ever invoked once that id is known.
     */
    @FunctionalInterface
    public interface PlayerMarkerProvider {
        @Nonnull
        List<MapMarker> markersFor(@Nonnull World world, @Nonnull Player player, @Nonnull UUID viewerId);
    }

    /**
     * Build a {@link MapMarker} at explicit world coordinates. The on-map position uses
     * only X/Z; Y is carried but not displayed on the minimap.
     *
     * @param id   unique marker id (used to place/remove it)
     * @param icon client map-marker texture id (e.g. {@code "Portal.png"})
     * @param name optional hover name ({@code null} = no name)
     */
    @Nonnull
    public static MapMarker marker(@Nonnull String id, @Nonnull String icon,
                                   double x, double y, double z, @Nullable Message name) {
        MapMarkerBuilder b = new MapMarkerBuilder(id, icon, new Transform(x, y, z));
        if (name != null) {
            b.withName(name);
        }
        return b.build();
    }

    /**
     * Where {@code player} stands, as the engine's own map tracker last read it, or null when it cannot
     * tell. Safe on the map tracker thread: it is the transform {@code WorldMapTracker} caches and reads
     * there before it asks any provider, never an entity-store lookup.
     */
    @Nullable
    public static WaypointViewer viewerOf(@Nullable Player player) {
        return player == null ? null : viewerOf(PlayerIdentityCache.uuidOf(player));
    }

    /**
     * Where the player {@code viewerId} names stands, as the engine's own map tracker last read it, or
     * null when it cannot tell. Update 8 keeps the tracker on the player's {@code PlayerRef}, found
     * through the universe's own player map, so this too is safe on the map tracker thread.
     */
    @Nullable
    public static WaypointViewer viewerOf(@Nullable UUID viewerId) {
        try {
            PlayerRef ref = viewerId == null ? null : Universe.get().getPlayer(viewerId);
            WorldMapTracker tracker = ref == null ? null : ref.getWorldMapTracker();
            TransformComponent transform = tracker == null ? null : tracker.getTransformComponent();
            Vector3d position = transform == null ? null : transform.getPosition();
            return position == null ? null : new WaypointViewer(position.x, position.z);
        } catch (Throwable t) {
            return null;
        }
    }

    // ---- global POI markers (world-wide, all players) ----

    /**
     * Place a world-wide POI marker at explicit coordinates. Overwrites any existing
     * marker with the same id.
     *
     * @return {@code true} if placed, {@code false} on failure (no manager / threw)
     */
    public static boolean place(@Nonnull World world, @Nonnull String id,
                                double x, double y, double z,
                                @Nonnull String icon, @Nullable Message name) {
        return place(world, marker(id, icon, x, y, z, name));
    }

    /**
     * Place a pre-built world-wide POI marker (keyed by its own {@code id}). Overwrites
     * any existing marker with the same id.
     *
     * @return {@code true} if placed, {@code false} on failure
     */
    public static boolean place(@Nonnull World world, @Nonnull MapMarker marker) {
        try {
            WorldMapManager manager = world.getWorldMapManager();
            if (manager == null) {
                return false;
            }
            manager.getPointsOfInterest().put(marker.id, marker);
            return true;
        } catch (Throwable t) {
            warn("place", marker.id, t);
            return false;
        }
    }

    /**
     * Remove a world-wide POI marker by id.
     *
     * @return {@code true} if a marker was removed, {@code false} if absent / on failure
     */
    public static boolean remove(@Nonnull World world, @Nonnull String id) {
        try {
            WorldMapManager manager = world.getWorldMapManager();
            if (manager == null) {
                return false;
            }
            return manager.getPointsOfInterest().remove(id) != null;
        } catch (Throwable t) {
            warn("remove", id, t);
            return false;
        }
    }

    /**
     * Clear every world-wide POI marker (does NOT touch the per-player providers or the
     * engine's built-in markers).
     *
     * @return {@code true} on success, {@code false} on failure
     */
    public static boolean clearAll(@Nonnull World world) {
        try {
            WorldMapManager manager = world.getWorldMapManager();
            if (manager == null) {
                return false;
            }
            manager.getPointsOfInterest().clear();
            return true;
        } catch (Throwable t) {
            warn("clearAll", "*", t);
            return false;
        }
    }

    // ---- per-player marker providers ----

    /**
     * Register a per-player marker provider (markers respect each player's map view
     * distance). Use a unique, mod-prefixed {@code key}; registering the same key again
     * replaces the prior provider.
     *
     * @return {@code true} if registered, {@code false} on failure
     */
    public static boolean registerProvider(@Nonnull World world, @Nonnull String key,
                                           @Nonnull PlayerMarkerProvider provider) {
        return registerProvider(world, key, false, provider);
    }

    /**
     * Register a per-player marker provider.
     *
     * <p>This is the ONE place a viewing player's identity is resolved: the engine hands the
     * callback a bare {@link Player} on the world-map tracker thread, and this method turns that
     * into the {@code viewerId} every {@link PlayerMarkerProvider} receives, via
     * {@link PlayerIdentityCache}. When the identity is not cached yet the registration FAILS
     * CLOSED - that update contributes no markers, and the miss is logged once per registration
     * (an off-thread miss would otherwise log every tick). Nothing downstream ever sees a player
     * whose id could not be resolved.
     *
     * @param ignoreViewDistance {@code true} to show the markers regardless of the map
     *                           view radius (like respawn-home markers); {@code false}
     *                           to only show those within view distance
     * @return {@code true} if registered, {@code false} on failure
     */
    public static boolean registerProvider(@Nonnull World world, @Nonnull String key,
                                           boolean ignoreViewDistance,
                                           @Nonnull PlayerMarkerProvider provider) {
        try {
            WorldMapManager manager = world.getWorldMapManager();
            if (manager == null) {
                return false;
            }
            AtomicBoolean identityMissLogged = new AtomicBoolean(false);
            manager.addMarkerProvider(key, (w, player, collector) -> {
                try {
                    UUID viewerId = PlayerIdentityCache.uuidOf(player);
                    if (viewerId == null) {
                        if (identityMissLogged.compareAndSet(false, true)) {
                            SafeLog.warn("[worldmap] provider '" + key + "' saw a viewer whose identity is"
                                    + " not cached yet; no markers delivered for them this update"
                                    + " (logged once per registration).");
                        }
                        return;
                    }
                    List<MapMarker> markers = provider.markersFor(w, player, viewerId);
                    if (markers == null || markers.isEmpty()) {
                        return;
                    }
                    for (MapMarker m : markers) {
                        if (m == null) {
                            continue;
                        }
                        addTo(collector, m, ignoreViewDistance);
                    }
                } catch (Throwable t) {
                    warn("provider:" + key, "update", t);
                }
            });
            return true;
        } catch (Throwable t) {
            warn("registerProvider", key, t);
            return false;
        }
    }

    /**
     * Remove a previously-registered per-player provider by key. Avoid the engine's
     * built-in keys (see the class doc).
     *
     * @return {@code true} if a provider was removed, {@code false} if absent / on failure
     */
    public static boolean unregisterProvider(@Nonnull World world, @Nonnull String key) {
        try {
            WorldMapManager manager = world.getWorldMapManager();
            if (manager == null) {
                return false;
            }
            return manager.getMarkerProviders().remove(key) != null;
        } catch (Throwable t) {
            warn("unregisterProvider", key, t);
            return false;
        }
    }

    private static void addTo(@Nonnull MarkersCollector collector, @Nonnull MapMarker marker,
                              boolean ignoreViewDistance) {
        if (ignoreViewDistance) {
            collector.addIgnoreViewDistance(marker);
        } else {
            collector.add(marker);
        }
    }

    private static void warn(@Nonnull String op, @Nonnull String id, @Nonnull Throwable t) {
        SafeLog.fine("WorldMapMarkers." + op + "(" + id + ") failed: " + t.getMessage());
    }
}
