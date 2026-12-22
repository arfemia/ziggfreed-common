package com.ziggfreed.common.ui.name;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;
import com.hypixel.hytale.server.core.modules.entity.component.DisplayNameComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.cast.WorldEvictors;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * The ONE writer of a player's nameplate above their head: the engine's own {@code Nameplate}, its text the player's
 * display name with every contribution's plain text added ({@link PlayerDisplayNames#plateName}: a prestige rank
 * {@code [III]}, a chosen mark). The engine keeps a nameplate as one plain string sent unchanged to every viewer and
 * copies it from the display name in the server's own language whenever that changes (a join, a world entry), so a
 * contribution adds plain text, never a key, and this runs again at every ready and after any change a contribution
 * makes, always from the display name, never from the nameplate's own text, so nothing stacks. A player whose
 * contributions add nothing gets the display name back the next time it runs. On the player's world thread, except
 * {@link #refreshOnline}, which hops there.
 */
@Internal
public final class PlayerNameplates {

    private PlayerNameplates() {
    }

    /** Write {@code ref}'s nameplate from their display name and every contribution's plain text. World thread. */
    public static void apply(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        try {
            if (!ref.isValid()) {
                return;
            }
            PlayerRef player = store.getComponent(ref, PlayerRef.getComponentType());
            if (player == null || player.getUuid() == null) {
                return;
            }
            String name = baseName(store, ref, player);
            if (name == null) {
                return;
            }
            String text = PlayerDisplayNames.plateName(player.getUuid(), name);
            Nameplate plate = store.getComponent(ref, Nameplate.getComponentType());
            if (plate == null) {
                if (text.equals(name)) {
                    return;
                }
                store.ensureAndGetComponent(ref, Nameplate.getComponentType()).setText(text);
            } else if (!text.equals(plate.getText())) {
                plate.setText(text);
            }
        } catch (Throwable t) {
            SafeLog.warn("[names] a nameplate could not be written: " + t.getMessage());
        }
    }

    /**
     * Write every online player's nameplate again, each on their own world thread: after a server owner changes where
     * a contribution shows, or what it shows, so the heads follow without a rejoin. Any thread.
     */
    public static void refreshOnline() {
        try {
            Universe universe = Universe.get();
            if (universe == null) {
                return;
            }
            for (PlayerRef player : universe.getPlayers()) {
                refreshOnWorldThread(player);
            }
        } catch (Throwable t) {
            SafeLog.warn("[names] the nameplates could not be written again: " + t.getMessage());
        }
    }

    /** Queue one online player's nameplate on their world thread; a dead or stopping world costs only them. */
    private static void refreshOnWorldThread(@Nullable PlayerRef player) {
        try {
            Ref<EntityStore> ref = player == null ? null : player.getReference();
            if (ref == null || !ref.isValid()) {
                return;
            }
            World world = WorldEvictors.worldOf(ref);
            if (world == null || !world.isAlive()) {
                return;
            }
            world.execute(() -> apply(ref.getStore(), ref));
        } catch (Throwable t) {
            SafeLog.warn("[names] a nameplate could not be queued: " + t.getMessage());
        }
    }

    /** The name the engine writes on the nameplate: the display name's plain text, else the username. */
    @Nullable
    private static String baseName(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef player) {
        DisplayNameComponent display = store.getComponent(ref, DisplayNameComponent.getComponentType());
        Message message = display == null ? null : display.getDisplayName();
        String text = message == null ? null : message.getAnsiMessage();
        if (text != null && !text.isBlank()) {
            return text;
        }
        String username = player.getUsername();
        return username == null || username.isBlank() ? null : username;
    }
}
