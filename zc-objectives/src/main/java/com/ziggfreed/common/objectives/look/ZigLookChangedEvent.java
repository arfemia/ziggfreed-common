package com.ziggfreed.common.objectives.look;

import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.event.IEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;

/**
 * A player's looks really changed: one was given or taken away, or the one they wear changed.
 *
 * <p>Synchronous {@code IEvent<Void>} POJO on the shared engine event bus, fired from the one write path
 * ({@link LookUnlocks}: the {@code Look} reward kind, the {@code /ziglook} verbs, the login pass and the picker all go
 * through it) and NEVER for a write that changed nothing. A listener persisting player data elsewhere needs none of it:
 * the same write fires {@code ZigPlayerRecordChangedEvent} naming {@code ZiggfreedCommon:Looks}, the record family's one
 * persistence event. This one is for a mod that reacts to a look itself.
 */
public final class ZigLookChangedEvent implements IEvent<Void> {

    private final UUID playerId;
    private final PlayerRef playerRef;
    private final String lookId;
    private final LookUnlocks.Outcome change;
    @Nullable private final String wornLook;

    public ZigLookChangedEvent(@Nonnull UUID playerId, @Nonnull PlayerRef playerRef, @Nonnull String lookId,
            @Nonnull LookUnlocks.Outcome change, @Nullable String wornLook) {
        this.playerId = playerId;
        this.playerRef = playerRef;
        this.lookId = lookId;
        this.change = change;
        this.wornLook = wornLook;
    }

    @Nonnull
    public UUID playerId() {
        return playerId;
    }

    /** The player's live reference; every library write path resolves one before it writes. */
    @Nonnull
    public PlayerRef playerRef() {
        return playerRef;
    }

    /** The look the write was about, lower-cased (for a take-off, the one taken off). */
    @Nonnull
    public String lookId() {
        return lookId;
    }

    /** What happened: {@code UNLOCKED}, {@code REVOKED}, {@code WORN} or {@code TAKEN_OFF}. */
    @Nonnull
    public LookUnlocks.Outcome change() {
        return change;
    }

    /** The look the player wears after the write, lower-cased, or null for none. */
    @Nullable
    public String wornLook() {
        return wornLook;
    }
}
