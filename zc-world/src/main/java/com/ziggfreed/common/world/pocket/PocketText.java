package com.ziggfreed.common.world.pocket;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.i18n.ContentKeys;
import com.ziggfreed.common.i18n.Msg;

/** Every word a pocket says: a key of {@code ziggfreedcommon.pocket.lang}, and a pocket's own name. */
final class PocketText {

    /** The lang file's prefix. */
    static final String PREFIX = "ziggfreedcommon.pocket.";

    /** The item that pictures a pocket that names none. */
    static final String DEFAULT_ICON = "Furniture_Crude_Chest_Small";

    private PocketText() {
    }

    /** The library's line {@code key}, with {@code args}. */
    @Nonnull
    static Message line(@Nonnull String key, @Nonnull Object... args) {
        return Msg.key(PREFIX + key, args);
    }

    /** The pocket's own name when its {@code TitleKey} ships, else the library's word for a pocket. */
    @Nonnull
    static Message name(@Nullable PocketAsset pocket) {
        String key = pocket == null ? null : pocket.name();
        return key != null && ContentKeys.known(key) ? ContentKeys.tr(key) : line("name");
    }

    /** The item picturing the pocket. */
    @Nonnull
    static String icon(@Nullable PocketAsset pocket) {
        String icon = pocket == null ? null : pocket.icon();
        return icon == null ? DEFAULT_ICON : icon;
    }
}
