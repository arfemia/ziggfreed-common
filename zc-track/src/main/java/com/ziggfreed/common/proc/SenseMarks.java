package com.ziggfreed.common.proc;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.universe.world.World;
import com.ziggfreed.common.i18n.ContentKeys;
import com.ziggfreed.common.worldmap.WaypointPosition;
import com.ziggfreed.common.worldmap.WaypointService;
import com.ziggfreed.common.worldmap.WaypointTarget;

/**
 * Personal map marks: a place one player alone sees on their compass and map, for a while, through zc-world's
 * {@link WaypointService} under the one provider {@value #PROVIDER_KEY}. A sense with a {@code Compass} group puts its
 * finds here (a portal near, a carved trail mark shared with the party), and any module may put a mark of its own with
 * {@link #put}. Marks are kept in memory only, per viewer and key, each with its world and its end: a mark whose time is
 * up stops showing at once and is swept on the viewer's next holder pass, and a viewer's marks go when they leave.
 *
 * <p>Threads: {@link #put}, {@link #sweep} and {@link #clear} run on the viewer's world thread; the provider reads the
 * concurrent map on the map tracker and never touches a store.
 */
public final class SenseMarks {

    /** The provider key every personal mark is drawn under, and the prefix of every marker id. */
    public static final String PROVIDER_KEY = "ziggfreedcommon:marks";

    /** One mark: where (its world, lower case, and its spot), what it is called, its picture, and when it ends. */
    record Mark(@Nonnull String world, double x, double y, double z, @Nullable String titleKey, @Nullable String icon,
            long untilMillis) {

        boolean liveAt(long nowMillis) {
            return nowMillis < untilMillis;
        }
    }

    private static final Map<UUID, Map<String, Mark>> MARKS = new ConcurrentHashMap<>();

    private static final WaypointService SERVICE = WaypointService.builder(PROVIDER_KEY)
            .positionResolver(SenseMarks::resolve)
            .build();

    static {
        SERVICE.addSource(SenseMarks::targetsFor);
    }

    private SenseMarks() {
    }

    /**
     * Put (or move, or keep up) the mark {@code key} on {@code viewer}'s compass and map in {@code world}, at
     * {@code x, y, z}, until {@code untilMillis} (wall-clock milliseconds), named by the lang key {@code titleKey} and
     * drawn with the client's map picture {@code icon} (null: the default). The viewer's world thread.
     */
    public static void put(@Nonnull World world, @Nonnull UUID viewer, @Nonnull String key, double x, double y,
            double z, @Nullable String titleKey, @Nullable String icon, long untilMillis) {
        SERVICE.registerForWorld(world);
        Map<String, Mark> marks = MARKS.computeIfAbsent(viewer, v -> new ConcurrentHashMap<>());
        Mark before = marks.put(key, new Mark(world.getName().toLowerCase(Locale.ROOT), x, y, z, titleKey, icon,
                untilMillis));
        if (before == null || !sameLook(before, titleKey, icon)) {
            SERVICE.refresh(viewer);
        }
    }

    /** Take the mark {@code key} off {@code viewer}'s compass. The viewer's world thread. */
    public static void remove(@Nonnull UUID viewer, @Nonnull String key) {
        Map<String, Mark> marks = MARKS.get(viewer);
        if (marks != null && marks.remove(key) != null) {
            SERVICE.refresh(viewer);
        }
    }

    /** Take off every mark of {@code viewer}'s whose time is up. The viewer's world thread; cheap with none. */
    static void sweep(@Nonnull UUID viewer, long nowMillis) {
        Map<String, Mark> marks = MARKS.get(viewer);
        if (marks == null || marks.isEmpty()) {
            return;
        }
        if (marks.values().removeIf(mark -> !mark.liveAt(nowMillis))) {
            SERVICE.refresh(viewer);
        }
    }

    /** Forget every mark of {@code viewer}'s (they left). */
    static void clear(@Nonnull UUID viewer) {
        if (MARKS.remove(viewer) != null) {
            SERVICE.clear(viewer);
        }
    }

    private static boolean sameLook(@Nonnull Mark mark, @Nullable String titleKey, @Nullable String icon) {
        return Objects.equals(mark.titleKey(), titleKey) && Objects.equals(mark.icon(), icon);
    }

    /** The service's source: one target per mark the viewer holds, its position key the viewer and the mark's key. */
    @Nonnull
    private static List<WaypointTarget> targetsFor(@Nonnull UUID viewer) {
        Map<String, Mark> marks = MARKS.get(viewer);
        if (marks == null || marks.isEmpty()) {
            return List.of();
        }
        List<WaypointTarget> out = new ArrayList<>(marks.size());
        marks.forEach((key, mark) -> out.add(new WaypointTarget(key, viewer + "|" + key,
                mark.titleKey() == null ? null : ContentKeys.tr(mark.titleKey()), mark.icon())));
        return out;
    }

    /** The service's resolver, on the map tracker: the live mark a position key names, in this world. */
    @Nonnull
    private static List<WaypointPosition> resolve(@Nonnull String worldName, @Nonnull String positionKey) {
        int bar = positionKey.indexOf('|');
        if (bar <= 0) {
            return List.of();
        }
        UUID viewer;
        try {
            viewer = UUID.fromString(positionKey.substring(0, bar));
        } catch (IllegalArgumentException e) {
            return List.of();
        }
        Map<String, Mark> marks = MARKS.get(viewer);
        Mark mark = marks == null ? null : marks.get(positionKey.substring(bar + 1));
        if (mark == null || !mark.liveAt(System.currentTimeMillis())
                || !mark.world().equals(worldName.toLowerCase(Locale.ROOT))) {
            return List.of();
        }
        return List.of(new WaypointPosition("0", mark.x(), mark.y(), mark.z()));
    }
}
