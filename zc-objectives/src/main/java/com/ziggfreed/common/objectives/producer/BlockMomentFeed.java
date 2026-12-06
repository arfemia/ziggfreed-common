package com.ziggfreed.common.objectives.producer;

import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.progress.runtime.Moment;
import com.ziggfreed.common.progress.runtime.MomentListener;
import com.ziggfreed.common.world.near.RecentBreaks;

/**
 * What a produced break tells the block memories, as a library-default {@link MomentListener}: zc-world's
 * {@link RecentBreaks} remembers it for the conditions that watch its block (a placed block, a cancelled break and a
 * refused one produce no moment, so none is remembered), and {@link HarvestWatch} notes it as the block of the harvest
 * that may follow, since a wild plant picked by hand is broken first and then given through the engine's pickup event.
 * Reads only the moment; never refuses one.
 */
public final class BlockMomentFeed implements MomentListener {

    /** The one instance; it holds no state. */
    public static final BlockMomentFeed INSTANCE = new BlockMomentFeed();

    private BlockMomentFeed() {
    }

    @Override
    public void react(@Nonnull Moment moment) {
        if (!ZigBlockBreakProducer.KIND.equals(moment.kindId())) {
            return;
        }
        BlockBreakPayload payload = moment.payload(BlockBreakPayload.class);
        if (payload == null) {
            return;
        }
        BreakBlockEvent event = payload.event();
        Vector3i pos = event.getTargetBlock();
        BlockType type = event.getBlockType();
        PlayerRef player = PlayerAccess.playerRef(moment.store(), moment.ref());
        UUID playerId = player == null ? null : player.getUuid();
        UUID worldId = worldOf(moment);
        if (pos == null || playerId == null || worldId == null) {
            return;
        }
        RecentBreaks.broke(playerId, worldId, type == null ? moment.target() : type.getId(), pos.x, pos.y, pos.z);
        HarvestWatch.note(playerId, worldId, type, pos);
    }

    @Nullable
    private static UUID worldOf(@Nonnull Moment moment) {
        try {
            World world = moment.store().getExternalData().getWorld();
            return world == null ? null : world.getWorldConfig().getUuid();
        } catch (Throwable t) {
            return null;
        }
    }
}
