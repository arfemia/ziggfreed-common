package com.ziggfreed.common.world.temp;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.universe.world.World;

/**
 * The temporary blocks one placing has put down, so a set that cannot stand all stands none (a bench set, a row of
 * stations): every wall of the placing records the cells it placed here, and the first one that finds its
 * blocks cannot stand (no solid ground or wall for the game's support physics, no room) refuses the whole set, takes
 * back what the others put down and speaks once. It also keeps the footprints the set's blocks have laid claim to (so
 * no block's box overlaps a sibling's, from any facing) and the roots a step asked to run if the set is refused. Shared
 * by every part of one placing (a caller keeps one for its whole cast), touched from the interaction thread and the world
 * thread, so every method locks.
 */
public final class StandSet {

    /** One placed cell, with its world. */
    public record Placed(@Nonnull World world, int x, int y, int z) {
    }

    private final List<Placed> placed = new ArrayList<>();
    private final List<int[]> reserved = new ArrayList<>();
    private final List<String> onRefused = new ArrayList<>();
    private boolean refused;

    /** Has this cast's set been refused already (its blocks are taken back and nothing more is to be put down)? */
    public synchronized boolean refused() {
        return refused;
    }

    /** Does any of these world cells lie in a footprint a block of this set has laid claim to? */
    public synchronized boolean overlaps(@Nonnull List<int[]> cells) {
        for (int[] cell : cells) {
            for (int[] claimed : reserved) {
                if (claimed[0] == cell[0] && claimed[1] == cell[1] && claimed[2] == cell[2]) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Lay claim to these world cells for one block of the set. */
    public synchronized void reserve(@Nonnull List<int[]> cells) {
        reserved.addAll(cells);
    }

    /** Roots to run, once, if this set is refused (for a step of a set that took something up front to give it back). */
    public synchronized void onRefused(@Nullable String[] rootIds) {
        if (rootIds != null) {
            for (String id : rootIds) {
                if (id != null && !id.isBlank() && !onRefused.contains(id)) {
                    onRefused.add(id);
                }
            }
        }
    }

    /** Record a cell a wall of this cast put down. A cell recorded after the refusal is handed straight back. */
    @Nullable
    public synchronized Placed placed(@Nonnull World world, int x, int y, int z) {
        Placed cell = new Placed(world, x, y, z);
        if (refused) {
            return cell;
        }
        placed.add(cell);
        return null;
    }

    /**
     * Refuse the set. True for the first call only, which owns the refusal (the take-back, the one line to the player and
     * the roots to run); the cells recorded so far go to {@code takeBack} and the roots to {@code roots}, and any later
     * call gets false.
     */
    public synchronized boolean refuse(@Nonnull List<Placed> takeBack, @Nonnull List<String> roots) {
        if (refused) {
            return false;
        }
        refused = true;
        takeBack.addAll(placed);
        placed.clear();
        roots.addAll(onRefused);
        onRefused.clear();
        return true;
    }
}
