package com.ziggfreed.common.world.gather;

import java.util.Locale;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.i18n.LangCatalog;
import com.ziggfreed.common.i18n.Msg;

/**
 * The words the gather steps say: lines in {@code ziggfreedcommon.gather.lang}, a block family called by its own line
 * ({@code family.<id>}, lower-cased) when one ships, else its id, so a mod names its own family by shipping that one
 * key.
 */
public final class GatherText {

    /** The key family every line here resolves under. */
    public static final String PREFIX = "ziggfreedcommon.gather.";

    private GatherText() {
    }

    /** One of this module's lines, its arguments bound as given. */
    @Nonnull
    public static Message line(@Nonnull String key, @Nonnull Object... args) {
        return Msg.key(PREFIX + key, args);
    }

    /** What the block family {@code familyId} is called: its own line, else its id as written. */
    @Nonnull
    public static Message familyName(@Nonnull String familyId) {
        String id = familyId.trim();
        String key = PREFIX + "family." + id.toLowerCase(Locale.ROOT);
        return LangCatalog.has(key) ? Msg.key(key) : Msg.raw(id);
    }
}
