package com.ziggfreed.common.world.ignite;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.BlockAsk;
import com.ziggfreed.common.world.BlockOps;
import com.ziggfreed.common.world.BuildPermission;
import com.ziggfreed.common.world.ChunkSections;

/**
 * Block ignite: a light that is out (a block whose own state is the game's {@code Off}, as a torch, a candle or a
 * brazier turned off with the use key is) set back to its lit {@code default} state, the move the game's own
 * {@code ChangeState} on that block makes, read off the block's own state family, never a list of ours, so a pack's own
 * lamp with an {@code Off} state counts unasked. Asked of the world's build rules for the cell as a placement is
 * ({@link BuildPermission}), so a protected cell stays dark. World thread, outside any system's tick.
 */
public final class BlockIgnites {

    /** The state a light that is out shows, as the game's light blocks name it. */
    public static final String OFF_STATE = "Off";

    /** The state a lit light shows. */
    public static final String LIT_STATE = "default";

    /** The farthest an ignite reaches from its centre, in blocks, whatever a caller asks. */
    public static final double RADIUS_CAP = 6.0;

    private BlockIgnites() {
    }

    /**
     * Light every light that is out within {@code radius} of {@code centre} (0 or less: the cell it is in alone), as
     * {@code igniter} would turn it on. Returns how many were lit; 0 for no world, nothing to light, or a throw.
     */
    public static int around(@Nullable World world, @Nullable Ref<EntityStore> igniter, @Nonnull Vector3d centre,
            double radius) {
        return around(world, igniter, centre, radius, false);
    }

    /**
     * As {@link #around(World, Ref, Vector3d, double)}, leaving the centre's own cell as it is when {@code skipCentre}
     * (the block a hand just touched, which the game's own use turns on or off).
     */
    public static int around(@Nullable World world, @Nullable Ref<EntityStore> igniter, @Nonnull Vector3d centre,
            double radius, boolean skipCentre) {
        if (world == null) {
            return 0;
        }
        try {
            double r = Math.max(0.0, Math.min(RADIUS_CAP, Double.isFinite(radius) ? radius : 0.0));
            int cx = (int) Math.floor(centre.x);
            int cy = (int) Math.floor(centre.y);
            int cz = (int) Math.floor(centre.z);
            int reach = (int) Math.ceil(r);
            GameMode mode = gameModeOf(igniter);
            ChunkStore chunks = world.getChunkStore();
            int lit = 0;
            for (int dx = -reach; dx <= reach; dx++) {
                for (int dy = -reach; dy <= reach; dy++) {
                    for (int dz = -reach; dz <= reach; dz++) {
                        if (dx * dx + dy * dy + dz * dz > r * r + 0.75 || (skipCentre && dx == 0 && dy == 0
                                && dz == 0)) {
                            continue;
                        }
                        int x = cx + dx;
                        int y = cy + dy;
                        int z = cz + dz;
                        if (isOut(chunks, x, y, z) && mayChange(world, igniter, mode, x, y, z)
                                && BlockOps.setInteractionState(chunks, x, y, z, LIT_STATE, false)) {
                            lit++;
                        }
                    }
                }
            }
            return lit;
        } catch (Throwable t) {
            SafeLog.warn("[ignite] the lights around a point could not be lit", t);
            return 0;
        }
    }

    /**
     * The family's one check ({@link BlockAsk}) for one light: the world's building rule (the Forgotten Temple's config
     * forbids it), then, with an igniter, a claim the igniter may not build in.
     */
    private static boolean mayChange(@Nonnull World world, @Nullable Ref<EntityStore> igniter, @Nullable GameMode mode,
            int x, int y, int z) {
        if (igniter == null || !igniter.isValid()) {
            return !BlockAsk.world(world, mode, BlockAsk.Act.PLACE, null, x, y, z, true).refuses();
        }
        return !BlockAsk.ask(world, igniter, world.getEntityStore().getStore(), BlockAsk.Act.PLACE, null, x, y, z, true)
                .refuses();
    }

    /** Is the block at the cell a light that is out: its own state the game's {@value #OFF_STATE}? */
    static boolean isOut(@Nonnull ChunkStore chunks, int x, int y, int z) {
        Ref<ChunkStore> section = ChunkSections.at(chunks, x, y, z);
        BlockSection blocks = section == null ? null : chunks.getStore().getComponent(section,
                BlockSection.getComponentType());
        BlockType type = blocks == null ? null : BlockType.getAssetMap().getAsset(blocks.get(x, y, z));
        if (type == null) {
            return false;
        }
        String state = type.getStateForBlock(type);
        return OFF_STATE.equalsIgnoreCase(state) && type.getBlockKeyForState(LIT_STATE) != null;
    }

    @Nullable
    private static GameMode gameModeOf(@Nullable Ref<EntityStore> igniter) {
        try {
            if (igniter == null || !igniter.isValid()) {
                return null;
            }
            Player player = igniter.getStore().getComponent(igniter, Player.getComponentType());
            return player == null ? null : player.getGameMode();
        } catch (Throwable t) {
            return null;
        }
    }
}
