package com.ziggfreed.common.stats.page;

import java.util.List;

import javax.annotation.Nonnull;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.util.SafeLog;

/** The way in to the Your Stats page, for the menu, a file's destination and another page's link. World thread. */
public final class StatPages {

    private StatPages() {
    }

    /**
     * Open the page for {@code player} on the stats {@code first} names (a skill's), listed before the rest and the
     * first of them the player has read at once, health, stamina and mana included, or, when they have none, the first
     * the page may show, with nothing giving it yet; none opens it as the menu does. A retired id names the stat that
     * took its place. One alone that the page never shows (no words, or hidden by its own file) reads as nothing gives
     * it. True when the screen was taken.
     */
    public static boolean open(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull Player player, @Nonnull List<String> first) {
        PlayerRef playerRef = PlayerAccess.playerRef(player);
        if (playerRef == null) {
            SafeLog.fine("[stats] the Your Stats page was asked for by an entity that is not a player");
            return false;
        }
        try {
            player.getPageManager().openCustomPage(ref, store, new StatsPage(playerRef, first));
            return true;
        } catch (Throwable t) {
            SafeLog.warn("[stats] the Your Stats page failed to open", t);
            return false;
        }
    }
}
