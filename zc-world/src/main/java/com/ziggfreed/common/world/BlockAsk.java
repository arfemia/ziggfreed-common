package com.ziggfreed.common.world;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.hypixel.hytale.builtin.instances.config.InstanceWorldConfig;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.gameplay.WorldConfig;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.feedback.Notify;
import com.ziggfreed.common.util.SafeLog;

/**
 * The one question every block a mod puts down, breaks, harvests or changes for a player asks first: may THIS player
 * change THIS cell? A talent's gather shape (every further block, a bomb's or a slam's whole shape), a wall or a set of
 * benches raised for a few seconds, a block laid from the bag, a swap, a standing banner: each asks here, so the
 * Forgotten Temple and a claim refuse every one of them the same way.
 *
 * <p><b>What it asks, in order</b> (the questions the temporary blocks have asked since they first went down):
 * <ol>
 * <li>an instance world (a dungeon, an event run), unless the caller allows one ({@link Refusal#INSTANCE});
 * <li>the world's own rule ({@link Refusal#WORLD}): its gameplay config's building, breaking or gathering permission
 * (the Forgotten Temple's config, and the hub built on it, forbid all three, so nothing a talent does changes a block
 * there), and the environment's block-modification permission at the cell for a non-creative player
 * ({@link BuildPermission}, {@link BreakPermission}, the library's creative-only breaking rule);
 * <li>a claim ({@link Refusal#CLAIM}): the native place event asked for the player at the cell, empty-handed, as a
 * probe ({@link PlaceProbe}), which a claim or protection mod cancels for a player who may not build there. A break
 * asks the same question: a player who may not build on a claim may not have a talent take its blocks either.
 * </ol>
 * The world half reads only ({@link #world}); the claim half fires an event, so it runs on the world thread, through
 * the caller's accessor (a system's {@code CommandBuffer} inside a tick, which dispatches inline as the engine's own
 * placement does, or the live store outside one).
 *
 * <p><b>Cannot tell reads as allowed</b>, as {@link BuildPermission} reads it: the engine still has the last word on
 * the change itself (its own place event, its break event, a claim mod's own listeners).
 *
 * <p><b>Said once, in plain words.</b> {@link #tell} sends the refusal's line ({@link Refusal#line}) to the player, at
 * most once every {@link #TELL_GAP_MS} ms per player, so a shape that meets a claim's edge on every swing says it once.
 */
public final class BlockAsk {

    /** The least time between two refusal lines to one player (a shape at a claim's edge, swing after swing). */
    static final long TELL_GAP_MS = 3000L;

    /** When each player was last told a refusal: transient, in memory, one process; a stale entry only delays a line. */
    private static final Map<UUID, Long> TOLD = new ConcurrentHashMap<>();

    /** Past this many entries the told map drops every one older than {@link #TELL_GAP_MS}. */
    private static final int TOLD_KEEP = 256;

    /** What the change is, for the world's rule: building, breaking, or gathering (a harvest). */
    public enum Act {
        /** A block put down, or a block turned into another (a till, a swap). */
        PLACE,
        /** A block broken. */
        BREAK,
        /** A farming block harvested. */
        GATHER
    }

    /** Why the cell may not be changed for the player, or {@link #NONE}. */
    public enum Refusal {
        /** Nothing refuses: the change may go ahead (the engine still decides the change itself). */
        NONE(null),
        /** An instance world (a dungeon, an event run) the caller did not allow. */
        INSTANCE("ziggfreedcommon.build.refused.instance"),
        /**
         * The world's own rule: its gameplay config forbids the change (the Forgotten Temple, the hub built on it), or the
         * environment at the cell is protected.
         */
        WORLD("ziggfreedcommon.build.refused.world"),
        /** A claim or protection mod refused the place event asked for the player at the cell. */
        CLAIM("ziggfreedcommon.build.refused.claim");

        @Nullable
        private final String key;

        Refusal(@Nullable String key) {
            this.key = key;
        }

        /** Does it refuse? */
        public boolean refuses() {
            return this != NONE;
        }

        /** The lang key of the line the player reads, null for {@link #NONE}. */
        @Nullable
        public String key() {
            return key;
        }

        /** The line the player reads, in plain words; null for {@link #NONE}. */
        @Nullable
        public Message line() {
            return key == null ? null : Message.translation(key);
        }
    }

    private BlockAsk() {
    }

    /**
     * The whole question for {@code player} at the cell: the instance, the world's rule, then the claim probe. {@code type}
     * is the block a break or a harvest takes (null when unknown: a blast's point in the air), read for the world's
     * breaking bypass tag. World thread; {@code entities} is the accessor the caller holds (inside a system's tick its
     * {@code CommandBuffer}).
     */
    @Nonnull
    public static Refusal ask(@Nullable World world, @Nonnull Ref<EntityStore> player,
            @Nonnull ComponentAccessor<EntityStore> entities, @Nonnull Act act, @Nullable BlockType type, int x, int y,
            int z, boolean allowInInstance) {
        Refusal own = world(world, gameModeOf(entities, player), act, type, x, y, z, allowInInstance);
        if (own.refuses()) {
            return own;
        }
        return claimRefuses(entities, player, x, y, z, RotationTuple.NONE) ? Refusal.CLAIM : Refusal.NONE;
    }

    /**
     * The world half alone, with no event: an instance world the caller did not allow, then the world's own rule and the
     * environment's ({@link Refusal#WORLD}). For a caller whose own engine call fires the place event right after (the
     * engine's placement as the player), and for a read before anything is spent.
     */
    @Nonnull
    public static Refusal world(@Nullable World world, @Nullable GameMode mode, @Nonnull Act act,
            @Nullable BlockType type, int x, int y, int z, boolean allowInInstance) {
        if (world == null) {
            return Refusal.NONE;
        }
        if (!allowInInstance && isInstance(world)) {
            return Refusal.INSTANCE;
        }
        try {
            boolean allowed = switch (act) {
                case PLACE -> BuildPermission.allowsPlacement(world, mode, x, y, z);
                case BREAK -> untypedBreakAllowed(world, type) && BreakPermission.allowsBreaking(world, mode, type, x, y, z);
                case GATHER -> gatheringAllowed(world) && untypedBreakAllowed(world, type)
                        && BreakPermission.allowsBreaking(world, mode, type, x, y, z);
            };
            return allowed ? Refusal.NONE : Refusal.WORLD;
        } catch (Throwable t) {
            SafeLog.fine("[build] could not ask whether a block may change at (" + x + ", " + y + ", " + z
                    + "); leaving the answer to the engine: " + t.getMessage());
            return Refusal.NONE;
        }
    }

    /**
     * The claim half alone: does a claim or protection mod (or a world rule listening there) cancel the native place
     * event asked for {@code player} at the cell, empty-handed ({@link PlaceProbe})? World thread.
     */
    public static boolean claimRefuses(@Nonnull ComponentAccessor<EntityStore> entities, @Nonnull Ref<EntityStore> player,
            int x, int y, int z, @Nonnull RotationTuple rotation) {
        try {
            return PlaceProbe.refused(entities, player, new Vector3i(x, y, z), rotation);
        } catch (Throwable t) {
            SafeLog.fine("[build] could not ask a claim about (" + x + ", " + y + ", " + z + "): " + t.getMessage());
            return false;
        }
    }

    /** Is {@code world} an instance (a dungeon, an event run)? False for no world, and when it cannot be told. */
    public static boolean isInstance(@Nullable World world) {
        if (world == null) {
            return false;
        }
        try {
            return InstanceWorldConfig.get(world.getWorldConfig()) != null;
        } catch (Throwable t) {
            SafeLog.fine("[build] could not tell whether a world is an instance: " + t.getMessage());
            return false;
        }
    }

    /**
     * The world's breaking rule for a break whose block is not known (a blast's point in the air, a slam's): the rule
     * with no block to bypass it ({@code isBlockBreakingAllowed(null)}, false wherever the world forbids breaking, the
     * Forgotten Temple included), which {@link BreakPermission} asks only of a typed block. True for a typed block (that
     * permission asks it, the bypass tag included) and when it cannot be read.
     */
    private static boolean untypedBreakAllowed(@Nonnull World world, @Nullable BlockType type) {
        if (type != null) {
            return true;
        }
        WorldConfig config = world.getGameplayConfig().getWorldConfig();
        return config == null || config.isBlockBreakingAllowed(null);
    }

    /** The world's gathering permission (a harvest); true when it cannot be read. */
    private static boolean gatheringAllowed(@Nonnull World world) {
        WorldConfig config = world.getGameplayConfig().getWorldConfig();
        return config == null || config.isBlockGatheringAllowed();
    }

    /** The player's game mode, or null when it cannot be read (read as an ordinary, non-creative player). */
    @Nullable
    public static GameMode gameModeOf(@Nonnull ComponentAccessor<EntityStore> entities, @Nonnull Ref<EntityStore> ref) {
        try {
            Player player = entities.getComponent(ref, Player.getComponentType());
            return player != null ? player.getGameMode() : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Tell {@code player} why, in the refusal's plain line, at most once every {@link #TELL_GAP_MS} ms. Nothing for
     * {@link Refusal#NONE} or an entity that is no player. World thread.
     */
    public static void tell(@Nonnull ComponentAccessor<EntityStore> entities, @Nonnull Ref<EntityStore> player,
            @Nonnull Refusal refusal) {
        Message line = refusal.line();
        if (line == null || !player.isValid()) {
            return;
        }
        try {
            PlayerRef told = entities.getComponent(player, PlayerRef.getComponentType());
            if (told == null) {
                return;
            }
            long now = System.currentTimeMillis();
            Long last = TOLD.get(told.getUuid());
            if (last != null && now - last < TELL_GAP_MS) {
                return;
            }
            if (TOLD.size() > TOLD_KEEP) {
                // Only the last few seconds matter: an older entry would never hold a line back again.
                TOLD.values().removeIf(at -> now - at >= TELL_GAP_MS);
            }
            TOLD.put(told.getUuid(), now);
            Notify.warning(told, line);
        } catch (Throwable t) {
            SafeLog.fine("[build] a refusal could not be told: " + t.getMessage());
        }
    }
}
