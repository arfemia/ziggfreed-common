package com.ziggfreed.common.world.temp;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathSystems;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * A block a player stands for a while that is theirs alone: at most one per player and key, put down as a
 * {@link TempBlocks temporary block} (the engine's own place path, into air or over a natural soft plant, nothing handed back) and taken
 * away again when its time is up, when the same player stands another under the same key, when they die, when they
 * leave the server (a stop sends every player out first), or on request. A rally banner, a marker post, a camp flag.
 * Never into a cell a creature or player stands in; a block that hangs on a wall goes only beside one.
 *
 * <p>The record of which cell belongs to whom is in memory only; the block itself carries its own end time in its
 * chunk (the temporary block's record), so a block this class forgot (a crash, a restart) is crumbled by the sweep
 * the first time its chunk is read once its time has passed. World-thread only for {@link #stand}; {@link #clear}
 * and {@link #clearAll} defer their removals onto the block's world.
 */
@Internal
public final class TempBlockSets {

    private static final Map<String, Cell> CELLS = new ConcurrentHashMap<>();

    private record Cell(@Nonnull World world, int x, int y, int z) {
    }

    private TempBlockSets() {
    }

    private static String keyOf(@Nonnull UUID player, @Nonnull String key) {
        return player + "|" + key.toLowerCase(Locale.ROOT);
    }

    /**
     * Stand {@code block} at the cell for {@code player}, under {@code key}, for {@code lifeMs}, first taking away the
     * block this player stood under the same key. Returns the outcome of the placing ({@link TempBlocks.Outcome#PLACED}
     * when it stands); nothing stands, and nothing is remembered, for any other. World-thread, outside any system's
     * tick.
     */
    @Nonnull
    public static TempBlocks.Outcome stand(@Nullable World world, @Nonnull Ref<EntityStore> placer,
            @Nonnull ComponentAccessor<EntityStore> entities, @Nonnull UUID player, @Nonnull String key,
            @Nonnull String block, int x, int y, int z, long lifeMs, boolean allowInInstance) {
        // The one path ({@link TempStand#raise}): a creature or a player standing in the cell never takes a block; the
        // new block is asked whole (the instance and permission asks, its cells, its support, a claim's place event)
        // BEFORE the old one goes, the old block's own cell reading as air, so a refusal never costs the holder the
        // block that stands.
        Cell standing = CELLS.get(keyOf(player, key));
        int[] ignore = standing != null && standing.world() == world
                ? new int[] {standing.x(), standing.y(), standing.z()} : null;
        TempStand.Result result = TempStand.raise(world, placer, entities, List.<int[]>of(new int[] {x, y, z}),
                new int[] {RotationTuple.NONE_INDEX}, block, lifeMs, allowInInstance, null,
                (cx, cy, cz) -> BlockSwaps.occupied(entities, cx, cy, cz, false), ignore, () -> {
                    Cell old = CELLS.remove(keyOf(player, key));
                    if (old != null) {
                        // The old block goes before the new one is put down, so a block in the same cell is gone
                        // first; on its own world's thread when the holder has changed world since.
                        if (old.world() == world) {
                            TempBlocks.crumble(old.world(), old.x(), old.y(), old.z());
                        } else {
                            crumble(old);
                        }
                    }
                });
        if (result.outcome() == TempBlocks.Outcome.PLACED && world != null) {
            CELLS.put(keyOf(player, key), new Cell(world, x, y, z));
        }
        return result.outcome();
    }

    /**
     * What the world alone says of standing {@code block} at the cell for {@code player} under {@code key}
     * ({@link TempBlocks#preview}: the cells of its box and its support), the block this player stands under the same
     * key reading as air, as {@link #stand} reads it. Asks nothing of the placer, so a caller can refuse before it
     * spends; {@link #stand} still asks everything. Reads only; world thread.
     */
    @Nonnull
    public static TempBlocks.Outcome preview(@Nullable World world, @Nonnull UUID player, @Nonnull String key,
            @Nonnull String block, int x, int y, int z) {
        Cell standing = CELLS.get(keyOf(player, key));
        int[] ignore = standing != null && standing.world() == world
                ? new int[] {standing.x(), standing.y(), standing.z()} : null;
        return TempBlocks.preview(world, block, RotationTuple.NONE_INDEX, x, y, z, ignore);
    }

    /** Take away the block {@code player} stands under {@code key}, if any. True when there was one. */
    public static boolean clear(@Nonnull UUID player, @Nonnull String key) {
        Cell cell = CELLS.remove(keyOf(player, key));
        if (cell == null) {
            return false;
        }
        crumble(cell);
        return true;
    }

    /** Take away every block {@code player} stands, under any key. How many there were. */
    public static int clearAll(@Nonnull UUID player) {
        String prefix = player + "|";
        List<String> mine = new ArrayList<>();
        for (String k : CELLS.keySet()) {
            if (k.startsWith(prefix)) {
                mine.add(k);
            }
        }
        int cleared = 0;
        for (String k : mine) {
            Cell cell = CELLS.remove(k);
            if (cell != null) {
                crumble(cell);
                cleared++;
            }
        }
        return cleared;
    }

    /** Does {@code player} stand a block under {@code key} now? */
    public static boolean stands(@Nonnull UUID player, @Nonnull String key) {
        return CELLS.containsKey(keyOf(player, key));
    }

    /** The cell of the block {@code player} stands under {@code key}, or null. */
    @Nullable
    public static Vector3i cellOf(@Nonnull UUID player, @Nonnull String key) {
        Cell cell = CELLS.get(keyOf(player, key));
        return cell == null ? null : new Vector3i(cell.x(), cell.y(), cell.z());
    }

    /** A player left the server: every block they stood goes. */
    static void onDisconnect(@Nonnull PlayerDisconnectEvent event) {
        try {
            PlayerRef player = event.getPlayerRef();
            UUID id = player == null ? null : player.getUuid();
            if (id != null) {
                clearAll(id);
            }
        } catch (Throwable t) {
            SafeLog.warn("[temp] a player's standing blocks could not be taken away at a disconnect", t);
        }
    }

    private static void crumble(@Nonnull Cell cell) {
        try {
            cell.world().execute(() -> TempBlocks.crumble(cell.world(), cell.x(), cell.y(), cell.z()));
        } catch (Throwable t) {
            SafeLog.fine("[temp] a standing block could not be sent to crumble: " + t.getMessage());
        }
    }

    /** A player died: every block they stood goes. */
    public static final class Died extends DeathSystems.OnDeathSystem {

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return PlayerRef.getComponentType();
        }

        @Override
        public void onComponentAdded(@Nonnull Ref<EntityStore> ref, @Nonnull DeathComponent death,
                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
            try {
                UUIDComponent id = store.getComponent(ref, UUIDComponent.getComponentType());
                if (id != null) {
                    clearAll(id.getUuid());
                }
            } catch (Throwable t) {
                SafeLog.warn("[temp] a dead player's standing blocks could not be taken away", t);
            }
        }
    }
}
