package com.ziggfreed.common.objectives.title;

import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.entity.title.ActiveTitles;
import com.ziggfreed.common.ui.name.PlayerDisplayNames;

/**
 * What marks put into the display-name seam, the one place a displayed name is built: the mark a player shows, after
 * the name, on each surface the owner's {@code $Show} switches leave it on ({@link MarkOwnerLayers}): in a menu or a
 * chat line its {@code Symbol} in its {@code Colour}, above the head its plain {@code Plate}. It reads the process-wide
 * record ({@link ActiveTitles}) and the fold only, never an entity store, so it answers the same online or not; a player
 * showing none, and one whose mark is switched off, gated off or no longer defined, reads plain (never a raw id).
 *
 * <p><b>The order.</b> The plain name; then the mark ({@link #ORDER} 40); then a prestige rank ({@code [III]}, 50); then
 * the title around all of it (100, menus and chat only): "Ziggfreed ¤ [III], the Bold" in a menu,
 * "Ziggfreed ¤ [III]" above the head.
 */
public final class MarkDisplay {

    /** The owner marks contribute under. */
    public static final String OWNER = "ziggfreedcommon:marks";

    /** Where marks wrap: right after the name, inside a prestige rank (50) and a title (100). */
    public static final int ORDER = 40;

    /** The contribution the bootstrap adds to the seam. */
    public static final PlayerDisplayNames.Contribution CONTRIBUTION = new PlayerDisplayNames.Contribution() {
        @Override
        @Nullable
        public Message wrap(@Nonnull UUID playerId, @Nonnull Message name) {
            return wrap(PlayerDisplayNames.Surface.MENU, playerId, name);
        }

        @Override
        @Nullable
        public Message wrap(@Nonnull PlayerDisplayNames.Surface surface, @Nonnull UUID playerId,
                @Nonnull Message name) {
            return MarkDisplay.wrap(surface, playerId, name);
        }

        @Override
        @Nullable
        public String plate(@Nonnull UUID playerId, @Nonnull String name) {
            return MarkDisplay.plate(playerId, name);
        }
    };

    private MarkDisplay() {
    }

    /** {@code name} with the mark {@code playerId} shows after it on {@code surface}, or null to leave it. */
    @Nullable
    static Message wrap(@Nonnull PlayerDisplayNames.Surface surface, @Nonnull UUID playerId, @Nonnull Message name) {
        boolean on = surface == PlayerDisplayNames.Surface.CHAT ? MarkOwnerLayers.chat() : MarkOwnerLayers.menus();
        if (!on) {
            return null;
        }
        Message sign = MarkText.sign(shownMark(playerId));
        return sign == null ? null : MarkText.beside(name, sign);
    }

    /** The nameplate {@code name} with the mark's plain text after it, or null to leave it. */
    @Nullable
    static String plate(@Nonnull UUID playerId, @Nonnull String name) {
        if (!MarkOwnerLayers.nameplate()) {
            return null;
        }
        String plate = MarkText.plate(shownMark(playerId));
        return plate == null ? null : name + " " + plate;
    }

    /** The mark {@code playerId} shows when it is on offer, else null. */
    @Nullable
    private static MarkAsset shownMark(@Nonnull UUID playerId) {
        String shown = ActiveTitles.markOf(playerId);
        return shown == null ? null : MarkConfig.getInstance().shown(shown);
    }
}
