package com.ziggfreed.common.objectives.title;

import java.nio.file.Path;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.ui.name.PlayerNameplates;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.OwnerFiles;
import com.ziggfreed.common.util.SafeLog;

/**
 * The SERVER OWNER's last word on marks, at {@code mods/ziggfreedcommon/marks.json}: the {@value #SHOW_KEY} group
 * (where marks show, and whether a new one shows itself), plus a map from a mark id to the leaves it should read
 * differently, decoded against the packs' own answer through the same codec, like every owner file this library reads.
 *
 * <pre>{@code
 * { "$Show": { "Nameplate": true, "Menus": true, "Chat": false, "AutoShow": true },
 *   "Example_Mark": { "Enabled": false, "Order": 15 } }
 * }</pre>
 *
 * <p>{@code Nameplate} (on unless written false): a mark shows after the name above a player's head. {@code Menus} (on):
 * in every menu, leaderboard, party row and Almanac roll. {@code Chat} (off unless written true, as a title in chat is):
 * in a chat line naming its sender. {@code AutoShow} (on): a mark a player earns shows itself when they show none and
 * never chose to show none. A missing file, a file that is not JSON, a switch that is not true or false, and a file from
 * a newer schema all leave each switch as unwritten. {@value #SHOW_KEY} is the file's one reserved setting, the one
 * {@code $} key the Marks screen writes ({@link #binding}). Read from the store's own load event and after every save on
 * that screen; each switch is then a volatile read, and every online player's nameplate is written again.
 */
@Internal
public final class MarkOwnerLayers {

    /** Where a server owner's files live. */
    public static final Path DEFAULT_DIRECTORY = OwnerFiles.DIRECTORY;

    /** The owner file over the marks. */
    public static final String FILE = "marks.json";

    /** The owner form's handle on the file ({@code File} in {@code OwnerForms/Marks.json}). */
    public static final String BINDING = "ziggfreedcommon/marks.json";

    /** The file's one reserved setting: where marks show. */
    public static final String SHOW_KEY = "$Show";

    static final String NAMEPLATE = "Nameplate";

    static final String MENUS = "Menus";

    static final String CHAT = "Chat";

    static final String AUTO_SHOW = "AutoShow";

    private static final String LOG_TAG = "mark";

    @Nonnull
    private static volatile Path directory = DEFAULT_DIRECTORY;

    private static volatile boolean nameplate = true;

    private static volatile boolean menus = true;

    private static volatile boolean chat = false;

    private static volatile boolean autoShow = true;

    private MarkOwnerLayers() {
    }

    /** Point the owner file at another directory (a test, or a consumer with its own data dir). */
    public static void setDirectory(@Nonnull Path dir) {
        directory = dir;
    }

    /** Where the owner file is read from. */
    @Nonnull
    public static Path directory() {
        return directory;
    }

    /** Whether a mark shows after the name above a player's head; on by default. */
    public static boolean nameplate() {
        return nameplate;
    }

    /** Whether a mark shows beside a name in menus, leaderboards, party rows and Almanac rolls; on by default. */
    public static boolean menus() {
        return menus;
    }

    /** Whether a mark shows beside a sender's name in chat; off by default. */
    public static boolean chat() {
        return chat;
    }

    /** Whether a new mark shows itself for a player showing none; on by default. */
    public static boolean autoShow() {
        return autoShow;
    }

    /** (Re)read {@code marks.json}: the switches, then the fold's owner layer, then every online nameplate. */
    public static void reload() {
        Path file = directory.resolve(FILE);
        JsonObject root = OwnerLayerReader.readObject(LOG_TAG, file);
        JsonObject readable = root != null && OwnerFiles.schemaReadable(root, LOG_TAG, file) ? root : null;
        applySwitches(readable, file);
        OwnerLayerReader.apply(LOG_TAG, file, MarkAsset.class, MarkAsset.CODEC, MarkConfig.getInstance(), "mark",
                m -> GateSpec.missingMod(m.requires()));
        PlayerNameplates.refreshOnline();
    }

    /** Put in force what {@code root} (a readable file, or null for none) says in its {@value #SHOW_KEY} group. */
    static void applySwitches(@Nullable JsonObject root, @Nonnull Path file) {
        JsonObject show = showGroup(root, file);
        nameplate = switchIn(show, NAMEPLATE, true, file);
        menus = switchIn(show, MENUS, true, file);
        chat = switchIn(show, CHAT, false, file);
        autoShow = switchIn(show, AUTO_SHOW, true, file);
    }

    /**
     * The Marks screen's handle on {@code marks.json}: each mark's leaves through the store's own entry writer, the
     * Default under the owner's word the packs' answer, and {@value #SHOW_KEY} the one reserved setting, its Default
     * each switch's unwritten value.
     */
    @Nonnull
    public static OwnerFileBinding binding() {
        OwnerFileBinding.Below marks = OwnerFileBinding.belowFrom(MarkConfig.getInstance(), MarkAsset.CODEC);
        return OwnerFileBinding.builder(BINDING, () -> directory.resolve(FILE))
                .reserved(SHOW_KEY)
                .below((entry, path) -> entry != null ? marks.read(entry, path) : showDefault(path))
                .entries(OwnerFileBinding.entriesOf(MarkConfig.getInstance(), MarkAsset.CODEC))
                .reload(MarkOwnerLayers::reload)
                .build();
    }

    /** The switch {@code path} names ({@code $Show.Chat}) as it reads unwritten, or null for any other path. */
    @Nullable
    static Boolean showDefault(@Nonnull String path) {
        String prefix = SHOW_KEY + ".";
        if (!path.startsWith(prefix)) {
            return null;
        }
        return switch (path.substring(prefix.length())) {
            case NAMEPLATE, MENUS, AUTO_SHOW -> Boolean.TRUE;
            case CHAT -> Boolean.FALSE;
            default -> null;
        };
    }

    /** The {@value #SHOW_KEY} object of a readable file, or null; one warning when it is no object. */
    @Nullable
    static JsonObject showGroup(@Nullable JsonObject root, @Nonnull Path file) {
        JsonElement value = root == null ? null : root.get(SHOW_KEY);
        if (value == null || value.isJsonNull()) {
            return null;
        }
        if (!value.isJsonObject()) {
            SafeLog.warn("[" + LOG_TAG + "] " + file + ": " + SHOW_KEY
                    + " must be an object of switches, so marks show where they show unwritten");
            return null;
        }
        return value.getAsJsonObject();
    }

    /** {@code key} of the {@value #SHOW_KEY} group as written, else {@code unwritten}; one warning for a non-boolean. */
    static boolean switchIn(@Nullable JsonObject show, @Nonnull String key, boolean unwritten, @Nonnull Path file) {
        JsonElement value = show == null ? null : show.get(key);
        if (value == null || value.isJsonNull()) {
            return unwritten;
        }
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
            SafeLog.warn("[" + LOG_TAG + "] " + file + ": " + SHOW_KEY + "." + key + " must be true or false, so it"
                    + " reads as " + unwritten);
            return unwritten;
        }
        return value.getAsBoolean();
    }
}
