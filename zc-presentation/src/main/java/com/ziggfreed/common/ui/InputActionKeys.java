package com.ziggfreed.common.ui;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.protocol.InputKey;
import com.hypixel.hytale.server.core.asset.type.inputaction.InputActionDefinition;

/**
 * The DEFAULT keyboard key of a pack's input action ({@code Server/InputActions/<Id>.json}), as the short label a key
 * cap prints ("Z", "Ctrl+Z", "F5", "1"): what a server can say about the key, since the client never tells it the
 * player's own binding (a client draws that through {@code HotkeyLabel}, the {@code ZigKeyCap.ui} template). A label
 * is data, like a number: a consumer passes it as a param of its own lang line, never as a sentence.
 *
 * <p>Read from the loaded asset, so an owner or pack that overrides the action's file changes what is said, and the
 * key is spelt once, in the JSON. A key the asset names on the physical layout ({@code Scancode}) reads the same as
 * one on the player's layout ({@code Keycode}).
 */
public final class InputActionKeys {

    /** What a modifier puts before the key ("Ctrl+"); the labels keys carry on a keyboard. */
    private static final String CTRL = "Ctrl+";
    private static final String ALT = "Alt+";
    private static final String SHIFT = "Shift+";

    /** The enum's spelling of a digit key before its digit ({@code Number1}). */
    private static final String NUMBER = "Number";

    private InputActionKeys() {
    }

    /**
     * Whether the action {@code actionId} is loaded, which tells {@link #defaultKey}'s two nulls apart: a loaded action
     * answering null names no keyboard key, and one that is not loaded says nothing about a key.
     */
    public static boolean isLoaded(@Nullable String actionId) {
        return loaded(actionId) != null;
    }

    /**
     * The default keyboard key of the action {@code actionId} as a cap's label, modifiers first ("Ctrl+Z"), or null
     * when no such action is loaded ({@link #isLoaded}) or it names no keyboard key (left for the player to bind in
     * Controls).
     */
    @Nullable
    public static String defaultKey(@Nullable String actionId) {
        InputActionDefinition action = loaded(actionId);
        if (action == null) {
            return null;
        }
        InputKey key = action.getKeycode() != null ? action.getKeycode() : action.getScancode();
        if (key == null) {
            return null;
        }
        return (action.isCtrl() ? CTRL : "") + (action.isAlt() ? ALT : "") + (action.isShift() ? SHIFT : "")
                + label(key);
    }

    /** The loaded action {@code actionId}, or null when the id is blank or no known action of that id is loaded. */
    @Nullable
    private static InputActionDefinition loaded(@Nullable String actionId) {
        if (actionId == null || actionId.isBlank()) {
            return null;
        }
        InputActionDefinition action = InputActionDefinition.getAssetMap().getAsset(actionId);
        return action == null || action.isUnknown() ? null : action;
    }

    /** One key's cap label: a digit key as its digit, every other key as the protocol names it. */
    @Nonnull
    static String label(@Nonnull InputKey key) {
        String name = key.name();
        return name.startsWith(NUMBER) && name.length() == NUMBER.length() + 1 ? name.substring(NUMBER.length()) : name;
    }
}
