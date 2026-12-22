package com.ziggfreed.common.world.near;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.ziggfreed.common.util.Internal;

/**
 * Registers the block conditions at plugin {@code setup()}, before any asset decodes: {@link ZigBlocksNearCondition}
 * and {@link ZigAwayFromRecentBreaksCondition} into the engine's own entity condition map (R700), so a bound grant, a
 * held effect, a proc, a bonus row and an effect's {@code ApplyConditions} may all name them, and the forgetting of a
 * departing player's remembered breaks ({@link RecentBreaks}). The breaks themselves are fed from the produced break
 * moment by zc-objectives. Registration only. A failed registration rethrows (R700): every file naming them would fail
 * to decode.
 */
@Internal
public final class NearBootstrap {

    private NearBootstrap() {
    }

    /** Call once from plugin {@code setup()}. */
    public static void install(@Nonnull PluginBase plugin) {
        try {
            var conditions = plugin.getCodecRegistry(Condition.CODEC);
            conditions.register(ZigBlocksNearCondition.TYPE_NAME, ZigBlocksNearCondition.class,
                    ZigBlocksNearCondition.codec());
            conditions.register(ZigAwayFromRecentBreaksCondition.TYPE_NAME, ZigAwayFromRecentBreaksCondition.class,
                    ZigAwayFromRecentBreaksCondition.codec());
            conditions.register(ZigRoomCondition.TYPE_NAME, ZigRoomCondition.class, ZigRoomCondition.codec());
            plugin.getEventRegistry().register(PlayerDisconnectEvent.class, RecentBreaks::onDisconnect);
        } catch (Throwable t) {
            throw new IllegalStateException("[near] could not register the block conditions", t);
        }
    }
}
