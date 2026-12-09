package com.ziggfreed.common.ui;

import java.util.regex.Pattern;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;

/**
 * Fills a key cap with the key or button a player has bound to an input action: {@code Pages/ZigKeyCap.ui}'s
 * {@code @ZigKeyCapBox}, for a host that learns its action's id only at run time (one cap per entry of a list no
 * document fixes). A document that knows its action instances {@code @ZigKeyCap} with {@code @Action} instead and
 * needs no Java.
 *
 * <p>The server never learns a player's binding (an input packet carries only the action and the trigger), so the cap
 * is a client {@code HotkeyLabel} naming the action, which draws the key from the player's own Controls. Its
 * {@code InputBindingKey} is written into markup, the one form vanilla's documents use
 * ({@code Hud/ToolsLegends/ToolsLegendsCommon.ui}), never set as a property afterwards: the label is appended inline,
 * which is why the id must be markup-safe ({@link #isActionId}).
 *
 * <p>Call {@link #fill} once per build of the box (each fresh append of its document): a second call adds a second
 * label beside the first.
 */
public final class KeyCap {

    /** The document holding the key cap templates, under {@code Common/UI/Custom/}. */
    public static final String DOCUMENT = "Pages/ZigKeyCap.ui";

    /** An input action id that can be written into markup as it is: letters, digits, {@code _}, {@code .}, {@code -}. */
    private static final Pattern ACTION_ID = Pattern.compile("[A-Za-z0-9_.\\-]+");

    private KeyCap() {
    }

    /**
     * Put the key bound to {@code actionId} into the empty cap at {@code boxSelector}. Returns whether it did: an id
     * that is not markup-safe ({@link #isActionId}) puts nothing, so the cap shows empty rather than breaking the
     * document.
     */
    public static boolean fill(@Nonnull UICommandBuilder cmd, @Nonnull String boxSelector, @Nullable String actionId) {
        if (!isActionId(actionId)) {
            return false;
        }
        cmd.appendInline(boxSelector, markup(actionId));
        return true;
    }

    /** Whether {@code id} can be written into a cap's markup as it is. Pure. */
    public static boolean isActionId(@Nullable String id) {
        return id != null && ACTION_ID.matcher(id).matches();
    }

    /** The one label a filled cap holds: vanilla's bare {@code HotkeyLabel} naming the action. Pure. */
    @Nonnull
    static String markup(@Nonnull String actionId) {
        return "HotkeyLabel { InputBindingKey: \"" + actionId + "\"; }";
    }
}
