package com.ziggfreed.common.objectives.producer;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockGathering;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.BlockOps;
import com.ziggfreed.common.world.growth.ZigFarmBlockReadyEvent;

/**
 * Which block a hand harvest is of. The engine's pickup event names only the stack it hands over, so the harvest
 * moment learns its block here: the engine announces the block on the same player just before it gives the harvest
 * (a farming block's use, {@code UseBlockEvent.Pre}, heard by {@link HarvestUseSystem}, which a harvest gather shape
 * fires for each further block as well; a wild plant picked by hand, the produced break of it, heard by
 * {@link BlockMomentFeed}), and {@link ZigPickupProducer} reads that note, at most {@value #WINDOW_MILLIS} ms old,
 * onto every stack the harvest gives ({@link #pendingFor}). A note is only taken for a block that can be harvested
 * (its gathering names a harvest), and the newest replaces the last, so a use that harvested nothing is overwritten by
 * the next harvest's own.
 *
 * <p>How long a block sat full: a farming block a player placed (every trap, every planted crop) tells when it came
 * ready ({@link ZigFarmBlockReadyEvent}, zc-world's growth watch), kept here per cell with the block type it showed;
 * a harvest of that same block type at that cell reads the seconds since, and spends the note, so a later harvest
 * never reads an old one. A wild block, or one whose readiness was never heard (it came ready before a restart),
 * reads 0. Wall-clock seconds.
 *
 * <p>In memory only. A player's pending note goes when they leave; ready times are swept once they are a day old.
 * Thread-safe: each world's thread writes its own cells and players.
 */
public final class HarvestWatch {

    /** How long a noted block stays the one a pickup is of. */
    public static final long WINDOW_MILLIS = 2_000L;

    private static final long WINDOW_NANOS = WINDOW_MILLIS * 1_000_000L;

    /** How many ready times are kept before the day-old ones are swept. */
    private static final int SWEEP_ABOVE = 20_000;

    private static final long SWEEP_AGE_MS = 24L * 60L * 60L * 1000L;

    /** One player's noted block, the world it is in and when it was noted. */
    private record Pending(@Nonnull HarvestedBlock block, @Nonnull UUID world, long atNanos) {
    }

    /** A cell in a world. */
    private record Cell(@Nonnull UUID world, int x, int y, int z) {
    }

    /** When the block at a cell came ready, and which block type it showed then. */
    private record Ready(@Nonnull String type, long atMs) {
    }

    private static final Map<UUID, Pending> PENDING = new ConcurrentHashMap<>();
    private static final Map<Cell, Ready> READY = new ConcurrentHashMap<>();

    private HarvestWatch() {
    }

    /**
     * {@code player} is about to harvest {@code type} at {@code pos} in {@code world}: note it, with how long it sat
     * full, when its gathering names a harvest (anything else is no harvest).
     */
    public static void note(@Nullable UUID player, @Nullable UUID world, @Nullable BlockType type,
            @Nullable Vector3i pos) {
        if (player == null || world == null || type == null || pos == null || !harvestable(type)) {
            return;
        }
        String typeId = type.getId();
        if (typeId == null || typeId.isBlank()) {
            return;
        }
        String state = null;
        try {
            state = type.getCurrentInteractionState();
        } catch (Throwable ignored) {
            // A block whose state data cannot be read reads as having none.
        }
        Ready ready = READY.get(new Cell(world, pos.x, pos.y, pos.z));
        double full = ready != null && ready.type().equalsIgnoreCase(typeId)
                ? (System.currentTimeMillis() - ready.atMs()) / 1000.0 : 0.0;
        HarvestedBlock block = new HarvestedBlock(BlockOps.baseItemIdOf(typeId), typeId, blankToNull(state), pos,
                full);
        PENDING.put(player, new Pending(block, world, System.nanoTime()));
    }

    /**
     * The block {@code player}'s harvest in {@code world} is of: the newest note, if it is at most
     * {@value #WINDOW_MILLIS} ms old and in that world; null for none.
     */
    @Nullable
    public static HarvestedBlock pendingFor(@Nullable UUID player, @Nullable UUID world) {
        Pending pending = player == null ? null : PENDING.get(player);
        if (pending == null || world == null || !pending.world().equals(world)
                || System.nanoTime() - pending.atNanos() > WINDOW_NANOS) {
            return null;
        }
        return pending.block();
    }

    /** The harvest of {@code block} in {@code world} landed: its cell's ready time is spent. */
    public static void harvested(@Nullable UUID world, @Nullable HarvestedBlock block) {
        if (world != null && block != null) {
            READY.remove(new Cell(world, block.spot().x, block.spot().y, block.spot().z));
        }
    }

    /** A placed farming block came ready: remember when, with the block type it shows. */
    public static void onReady(@Nonnull ZigFarmBlockReadyEvent event) {
        try {
            World world = event.world();
            UUID worldId = world.getWorldConfig().getUuid();
            Vector3i pos = event.position();
            if (worldId == null) {
                return;
            }
            long now = System.currentTimeMillis();
            READY.put(new Cell(worldId, pos.x, pos.y, pos.z), new Ready(event.blockId(), now));
            if (READY.size() > SWEEP_ABOVE) {
                READY.values().removeIf(ready -> now - ready.atMs() > SWEEP_AGE_MS);
            }
        } catch (Throwable t) {
            SafeLog.fine("[harvest] a farming block's readiness could not be noted: " + t.getMessage());
        }
    }

    /** A player left the server: their pending note goes. */
    public static void onDisconnect(@Nonnull PlayerDisconnectEvent event) {
        try {
            PlayerRef player = event.getPlayerRef();
            if (player != null) {
                PENDING.remove(player.getUuid());
            }
        } catch (Throwable t) {
            SafeLog.fine("[harvest] a departing player's harvest note could not be forgotten: " + t.getMessage());
        }
    }

    /** Can {@code type} be harvested by hand at all: its gathering names a harvest? */
    static boolean harvestable(@Nonnull BlockType type) {
        BlockGathering gathering = type.getGathering();
        return gathering != null && gathering.getHarvest() != null;
    }

    @Nullable
    private static String blankToNull(@Nullable String text) {
        return text == null || text.isBlank() ? null : text.trim();
    }

    /** Forget every note and ready time; for a test starting from nothing. */
    public static void resetForTests() {
        PENDING.clear();
        READY.clear();
    }
}
