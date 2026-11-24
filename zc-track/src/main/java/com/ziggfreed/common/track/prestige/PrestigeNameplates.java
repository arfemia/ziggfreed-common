package com.ziggfreed.common.track.prestige;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;
import com.hypixel.hytale.server.core.modules.entity.component.DisplayNameComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.track.gain.TrackSettingsAsset;
import com.ziggfreed.common.util.SafeLog;

/**
 * A prestiged player's highest rank beside their name above their head (R637): the engine's own {@code Nameplate}, its
 * text the player's display name and the plain mark ({@code "Name [III]"}, {@link PrestigeLook#plainMark}), since the
 * game renders a nameplate once, in one colour and in English, for every viewer. The engine writes the nameplate from
 * the display name whenever that changes, a join and a world entry among them, so this runs at every ready and after
 * every prestige, always from the display name, never from the nameplate's own text, so a mark never stacks. A player
 * with no prestige, or a server whose track settings switch {@code Prestige.Nameplate} off, gets the display name back
 * the next time it runs. On the player's world thread.
 */
public final class PrestigeNameplates {

    private PrestigeNameplates() {
    }

    /** Write {@code ref}'s nameplate from their display name and their mark. On the player's world thread. */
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
            PrestigeMarks.Mark mark = TrackSettingsAsset.Config.getInstance().settings().prestigeNameplate()
                    ? PrestigeMarks.top(player.getUuid()) : null;
            String text = mark == null ? name : name + " " + PrestigeLook.plainMark(mark.rank());
            Nameplate plate = store.getComponent(ref, Nameplate.getComponentType());
            if (plate == null) {
                if (mark == null) {
                    return;
                }
                store.ensureAndGetComponent(ref, Nameplate.getComponentType()).setText(text);
            } else if (!text.equals(plate.getText())) {
                plate.setText(text);
            }
        } catch (Throwable t) {
            SafeLog.warn("[track] a nameplate could not be written: " + t.getMessage());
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
