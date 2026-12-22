package com.ziggfreed.common.track.prestige;

import javax.annotation.Nonnull;

import com.hypixel.hytale.event.EventRegistry;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.ziggfreed.common.playerdata.ZigPlayerRecordsRestoredEvent;
import com.ziggfreed.common.track.event.ZigTrackChangedEvent;
import com.ziggfreed.common.track.tree.TreePages;
import com.ziggfreed.common.ui.name.PlayerDisplayNames;
import com.ziggfreed.common.util.Internal;

/**
 * Registers the library's prestige surfaces at setup (R637, M513: each works on a server running the library alone):
 * the record of each player's highest mark read back from its file, the watch on every climb's move (the ready notice,
 * a prestige landing), the settle at every ready and after a consumer restores the climbs, the write-down at a
 * departure, the mark beside a name in every
 * menu and leaderboard (the display-name seam), and the rank's badge on a track page's banner. Registration only ({@code RootRegistrationOnlyTest}); not guarded, so a
 * failed registration throws here, at setup.
 */
@Internal
public final class PrestigeBootstrap {

    private PrestigeBootstrap() {
    }

    /** Everything the prestige surfaces register, in order. */
    public static void install(@Nonnull JavaPlugin plugin) {
        PrestigeMarks.persistByDefault();
        EventRegistry events = plugin.getEventRegistry();
        events.registerGlobal(ZigTrackChangedEvent.class, PrestigeWatch::onChanged);
        events.registerGlobal(PlayerReadyEvent.class, PrestigeWatch::onPlayerReady);
        events.register(PlayerDisconnectEvent.class, PrestigeWatch::onDisconnect);
        events.registerGlobal(ZigPlayerRecordsRestoredEvent.class, PrestigeWatch::onRecordsRestored);
        PlayerDisplayNames.contribute(PrestigeMarks.NAME_OWNER, PrestigeMarks.NAME_ORDER, PrestigeMarks.CONTRIBUTION);
        TreePages.prestigeLook(PrestigeLook::pill);
    }
}
