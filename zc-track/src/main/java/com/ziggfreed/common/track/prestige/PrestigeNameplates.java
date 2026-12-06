package com.ziggfreed.common.track.prestige;

import javax.annotation.Nonnull;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.ui.name.PlayerNameplates;

/**
 * A prestiged player's highest rank beside their name above their head (R637). The nameplate has one writer,
 * zc-presentation's {@link PlayerNameplates}, which composes it from the display name and every contribution's plain
 * text; prestige's own is {@link PrestigeMarks#CONTRIBUTION}'s ({@code "Name [III]"}, {@link PrestigeLook#plainMark},
 * while the track settings' {@code Prestige.Nameplate} is on). This runs that writer at every ready and after every
 * prestige. On the player's world thread.
 */
public final class PrestigeNameplates {

    private PrestigeNameplates() {
    }

    /** Write {@code ref}'s nameplate through the one writer. On the player's world thread. */
    public static void apply(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        PlayerNameplates.apply(store, ref);
    }
}
