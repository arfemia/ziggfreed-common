package com.ziggfreed.common.stats.page;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.i18n.Msg;

/** Every line the Your Stats page says itself ({@code ziggfreedcommon.statpage.lang}). */
final class StatPageText {

    private static final String PREFIX = "ziggfreedcommon.statpage.";

    private StatPageText() {
    }

    @Nonnull
    static Message line(@Nonnull String key, @Nonnull Object... args) {
        return Msg.tr(PREFIX, key, args);
    }

    /** {@code value} with no sign, as a percent where asked. */
    @Nonnull
    static Message amount(double value, boolean percent) {
        return percent ? line("percent", value) : Msg.num(value);
    }
}
