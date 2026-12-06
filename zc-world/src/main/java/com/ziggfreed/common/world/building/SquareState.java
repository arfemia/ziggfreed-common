package com.ziggfreed.common.world.building;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.ziggfreed.common.util.SafeLog;

/**
 * What a player has set with a builder's square, in memory per player and forgotten when they leave: two marks (the
 * corners a measure reads and a blueprint saves between) and up to two mirror lines, or one mirror point where a rule
 * makes the mirror a point. A mirror line runs level through
 * its block along X or along Z; a placement mirrored across it flips the other axis about the block's centre, so a
 * line along Z through x = 4 sends x = 6 to x = 2. Each player's state is touched by their own world thread.
 */
public final class SquareState {

    /** A mark: the world it sits in and its block. */
    public record Mark(@Nonnull UUID world, @Nonnull Vector3i at) {
    }

    /** A mirror line: its world, the block it runs through, and whether it runs along X (else along Z). */
    public record Line(@Nonnull UUID world, @Nonnull Vector3i at, boolean alongX) {

        /** How far {@code cell} is from the line, in blocks, level. */
        public int distance(@Nonnull Vector3i cell) {
            return alongX ? Math.abs(cell.z - at.z) : Math.abs(cell.x - at.x);
        }

        /** {@code cell} mirrored across the line. Pure. */
        @Nonnull
        public Vector3i mirror(@Nonnull Vector3i cell) {
            return alongX ? new Vector3i(cell.x, cell.y, 2 * at.z - cell.z) : new Vector3i(2 * at.x - cell.x, cell.y,
                    cell.z);
        }
    }

    /** One player's marks and lines. */
    static final class Held {
        @Nullable Mark first;
        @Nullable Mark second;
        boolean nextIsFirst = true;
        final List<Line> lines = new ArrayList<>(2);
        @Nullable Mark point;
    }

    private static final Map<UUID, Held> HELD = new ConcurrentHashMap<>();

    private SquareState() {
    }

    @Nonnull
    private static Held of(@Nonnull UUID player) {
        return HELD.computeIfAbsent(player, id -> new Held());
    }

    /** Set the player's next mark (the first, then the second, then the first again); answers which was set. */
    public static int mark(@Nonnull UUID player, @Nonnull UUID world, @Nonnull Vector3i at) {
        Held held = of(player);
        Mark mark = new Mark(world, new Vector3i(at));
        if (held.nextIsFirst || held.first == null || !held.first.world().equals(world)) {
            held.first = mark;
            held.second = null;
            held.nextIsFirst = false;
            return 1;
        }
        held.second = mark;
        held.nextIsFirst = true;
        return 2;
    }

    /** The player's two marks in one world, or null when they have not set both there. */
    @Nullable
    public static Mark[] marks(@Nonnull UUID player, @Nonnull UUID world) {
        Held held = HELD.get(player);
        if (held == null || held.first == null || held.second == null || !held.first.world().equals(world)
                || !held.second.world().equals(world)) {
            return null;
        }
        return new Mark[] {held.first, held.second};
    }

    /**
     * Set or clear a mirror line at {@code at}, the player allowed {@code max} lines: a line already through that block
     * is cleared; else a first line runs along {@code alongX}, a second (only while {@code max} is 2 or more) square to
     * the first, and past the allowed count the oldest goes. Answers the lines held now.
     */
    @Nonnull
    public static List<Line> toggleLine(@Nonnull UUID player, @Nonnull UUID world, @Nonnull Vector3i at,
            boolean alongX, int max) {
        Held held = of(player);
        held.lines.removeIf(line -> !line.world().equals(world));
        for (int i = 0; i < held.lines.size(); i++) {
            if (held.lines.get(i).at().equals(at)) {
                held.lines.remove(i);
                return List.copyOf(held.lines);
            }
        }
        int allowed = Math.max(1, Math.min(2, max));
        boolean along = held.lines.isEmpty() || allowed < 2 ? alongX : !held.lines.get(0).alongX();
        while (held.lines.size() >= allowed) {
            held.lines.remove(0);
        }
        held.lines.add(new Line(world, new Vector3i(at), along));
        return List.copyOf(held.lines);
    }

    /**
     * Set the player's mirror point at {@code at}, or clear it when it is already there (a point set in another world is
     * replaced). Answers true when the point is set now, false when it was cleared.
     */
    public static boolean togglePoint(@Nonnull UUID player, @Nonnull UUID world, @Nonnull Vector3i at) {
        Held held = of(player);
        Mark now = held.point;
        if (now != null && now.world().equals(world) && now.at().equals(at)) {
            held.point = null;
            return false;
        }
        held.point = new Mark(world, new Vector3i(at));
        return true;
    }

    /** The player's mirror point in {@code world}, or null when they have none set there. */
    @Nullable
    public static Vector3i point(@Nonnull UUID player, @Nonnull UUID world) {
        Held held = HELD.get(player);
        Mark point = held == null ? null : held.point;
        return point != null && point.world().equals(world) ? new Vector3i(point.at()) : null;
    }

    /**
     * The cells {@code cell} is mirrored to round {@code centre}, a point: eight-way symmetry, each of the (up to) seven
     * other places the offset from the centre takes when turned a quarter at a time and flipped, at the same height.
     * Only for a cell within {@code reach} blocks of the centre along each axis; {@code cell} itself is left out, and a
     * place two of them share is listed once. Pure.
     */
    @Nonnull
    public static List<Vector3i> pointMirrored(@Nonnull Vector3i cell, @Nonnull Vector3i centre, int reach) {
        int dx = cell.x - centre.x;
        int dz = cell.z - centre.z;
        List<Vector3i> out = new ArrayList<>(7);
        if (Math.max(Math.abs(dx), Math.abs(dz)) > reach) {
            return out;
        }
        int[][] offsets = {{dx, -dz}, {-dx, dz}, {-dx, -dz}, {dz, dx}, {dz, -dx}, {-dz, dx}, {-dz, -dx}};
        for (int[] offset : offsets) {
            addDistinct(out, cell, new Vector3i(centre.x + offset[0], cell.y, centre.z + offset[1]));
        }
        return out;
    }

    /** The player's mirror lines in {@code world}, at most {@code max} (the oldest first). Empty, never null. */
    @Nonnull
    public static List<Line> lines(@Nonnull UUID player, @Nonnull UUID world, int max) {
        Held held = HELD.get(player);
        if (held == null || held.lines.isEmpty()) {
            return List.of();
        }
        List<Line> out = new ArrayList<>(2);
        for (Line line : held.lines) {
            if (line.world().equals(world) && out.size() < Math.max(0, max)) {
                out.add(line);
            }
        }
        return out;
    }

    /**
     * The cells {@code cell} is mirrored to across {@code lines} within {@code reach} of each: across one line, two
     * ways; across two square lines, four ways (each line alone and both). {@code cell} itself is left out. Pure.
     */
    @Nonnull
    public static List<Vector3i> mirrored(@Nonnull Vector3i cell, @Nonnull List<Line> lines, int reach) {
        List<Line> near = new ArrayList<>(2);
        for (Line line : lines) {
            if (line.distance(cell) <= reach) {
                near.add(line);
            }
        }
        List<Vector3i> out = new ArrayList<>(3);
        if (near.isEmpty()) {
            return out;
        }
        Vector3i first = near.get(0).mirror(cell);
        addDistinct(out, cell, first);
        if (near.size() > 1) {
            Line second = near.get(1);
            addDistinct(out, cell, second.mirror(cell));
            addDistinct(out, cell, second.mirror(first));
        }
        return out;
    }

    private static void addDistinct(@Nonnull List<Vector3i> out, @Nonnull Vector3i origin, @Nonnull Vector3i cell) {
        if (!cell.equals(origin) && !out.contains(cell)) {
            out.add(cell);
        }
    }

    /** Forget a player's marks and lines (they left). */
    public static void clear(@Nullable UUID player) {
        if (player != null) {
            HELD.remove(player);
        }
    }

    /** A player left the server: their marks and lines go. */
    public static void onDisconnect(@Nonnull PlayerDisconnectEvent event) {
        try {
            PlayerRef player = event.getPlayerRef();
            if (player != null) {
                clear(player.getUuid());
            }
        } catch (Throwable t) {
            SafeLog.fine("[build] a departing player's square marks could not be forgotten: " + t.getMessage());
        }
    }
}
