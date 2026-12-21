package com.ziggfreed.common.track.command;

import java.util.UUID;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.i18n.Msg;

/**
 * The player a {@code /zigtrack} verb was pointed at: whose climb, and the name the answers speak (data,
 * never translated).
 */
record TrackTarget(@Nonnull UUID id, @Nonnull String name) {

    /** The name as a line about this player nests it ("Mira still needs ..."), so a refusal speaks of them. */
    @Nonnull
    Message who() {
        return Msg.raw(name);
    }
}
