package com.ziggfreed.common.objectives.title;

import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.event.IEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;

/**
 * A player's marks really changed: one was unlocked or taken away, or the one they show changed.
 *
 * <p>Synchronous {@code IEvent<Void>} POJO on the shared engine event bus, fired through {@link TitleEvents} from the
 * one write path ({@link MarkUnlocks}: the {@code Mark} reward kind, the {@code /zigmark} verbs and the picker all go
 * through it) and NEVER for a write that changed nothing. A listener persisting player data elsewhere marks the player
 * dirty off it, and off {@code ZigPlayerRecordChangedEvent} naming {@code ZiggfreedCommon:Marks}, which a Show none
 * fires alone when it changed only the saved choice; a renderer refreshes what it shows.
 */
public final class ZigMarkChangedEvent implements IEvent<Void> {

    private final UUID playerId;
    private final PlayerRef playerRef;
    private final String markId;
    private final MarkUnlocks.Outcome change;
    @Nullable private final String shownMark;

    public ZigMarkChangedEvent(@Nonnull UUID playerId, @Nonnull PlayerRef playerRef, @Nonnull String markId,
            @Nonnull MarkUnlocks.Outcome change, @Nullable String shownMark) {
        this.playerId = playerId;
        this.playerRef = playerRef;
        this.markId = markId;
        this.change = change;
        this.shownMark = shownMark;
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

    /** The mark the write was about, lower-cased (for a take-off, the one taken off). */
    @Nonnull
    public String markId() {
        return markId;
    }

    /** What happened: {@code UNLOCKED}, {@code REVOKED}, {@code SHOWN} or {@code HIDDEN}. */
    @Nonnull
    public MarkUnlocks.Outcome change() {
        return change;
    }

    /** The mark the player shows after the write, lower-cased, or null for none. */
    @Nullable
    public String shownMark() {
        return shownMark;
    }
}
