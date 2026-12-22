package com.ziggfreed.common.stats.page;

import com.ziggfreed.common.ui.menu.MenuSlot;
import com.ziggfreed.common.ui.menu.ZigMenu;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * The Your Stats page's place in the library, called once from the wiring root's {@code setup()}: its destination
 * (before any asset decodes), its tab on the shared rail, and the player's stats as its first source. Registration only
 * ({@code RootRegistrationOnlyTest}).
 */
@Internal
public final class StatsPageBootstrap {

    private StatsPageBootstrap() {
    }

    public static void registerPage() {
        try {
            StatsDestinations.register();
            ZigMenu.fill(MenuSlot.STATS, StatsDestinations.entry());
            StatPageSources.register(StatsDestinations.OWNER, new SheetEntries());
        } catch (Throwable t) {
            SafeLog.warn("[stats] the Your Stats page could not be registered", t);
        }
    }
}
