package com.ziggfreed.common.track.stance;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.protocol.FormattedMessage;
import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.i18n.LangCatalog;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.track.asset.SlotRow;
import com.ziggfreed.common.util.Internal;

/**
 * Every word the stances say: keys in {@code ziggfreedcommon.stance.lang}, and a stance or a kind called by its own
 * authored key, else its id. Why a hold or a release was refused reads through {@code TrackText.refusal}, the one
 * refusal wording every page shares. A stance that writes {@code Words} says any of these lines in its own words
 * ({@link #in}): the line under its prefix when its lang file has one, with the same arguments.
 */
@Internal
public final class StanceText {

    /** The key family every line here resolves under. */
    public static final String PREFIX = "ziggfreedcommon.stance.";

    private StanceText() {
    }

    /** One of the stances' lines, its arguments bound as given. */
    @Nonnull
    public static Message line(@Nonnull String key, @Nonnull Object... args) {
        return Msg.key(PREFIX + key, args);
    }

    /**
     * {@code line} as {@code stance} says it: a line of this family ({@link #PREFIX}) read under the stance's
     * {@code Words} prefix instead when the English catalogue has that key, its arguments kept; any other line, or one
     * the stance does not reword, as it is.
     */
    @Nonnull
    public static Message in(@Nonnull TrackStanceAsset stance, @Nonnull Message line) {
        String own = ownKey(stance, line.getFormattedMessage().messageId);
        if (own == null) {
            return line;
        }
        FormattedMessage copy = new FormattedMessage(line.getFormattedMessage());
        copy.messageId = own;
        return new Message(copy);
    }

    /**
     * A line only {@code stance}'s own words say (its {@code Words} prefix, then {@code key}), its arguments bound as
     * given; null when the stance writes no such line, so a page shows nothing in its place.
     */
    @Nullable
    public static Message optional(@Nonnull TrackStanceAsset stance, @Nonnull String key, @Nonnull Object... args) {
        String words = stance.wordsKey();
        String own = words == null ? null : words + "." + key;
        return own != null && LangCatalog.has(own) ? Msg.key(own, args) : null;
    }

    /** The stance's own key for the library's {@code messageId}, or null when it has none to say instead. */
    @Nullable
    private static String ownKey(@Nonnull TrackStanceAsset stance, @Nullable String messageId) {
        String words = stance.wordsKey();
        if (words == null || messageId == null || !messageId.startsWith(PREFIX)) {
            return null;
        }
        String own = words + "." + messageId.substring(PREFIX.length());
        return LangCatalog.has(own) ? own : null;
    }

    /** What {@code stance} is called: its {@code Text.TitleKey}, else its id. */
    @Nonnull
    public static Message name(@Nonnull TrackStanceAsset stance) {
        String key = stance.titleKey();
        return key != null ? Msg.key(key) : Msg.raw(stance.getId());
    }

    /** What the stance {@code stanceId} is called, or null when no switched-on stance has that id. */
    @Nullable
    public static Message nameOf(@Nullable String stanceId) {
        TrackStanceAsset stance = TrackStanceConfig.getInstance().live(stanceId);
        return stance == null ? null : name(stance);
    }

    /** What the kind {@code kind} of {@code stance} is called: its {@code Text.TitleKey}, else its word as written. */
    @Nonnull
    public static Message kindName(@Nonnull TrackStanceAsset stance, @Nullable String kind) {
        TrackStanceAsset.Kind declared = stance.kind(kind);
        String key = declared == null ? null : declared.titleKey();
        return key != null ? Msg.key(key) : Msg.raw(kind == null ? "" : kind.trim());
    }

    /**
     * What a slot is called: the slot line with its id as the stance writes it ({@code Slots[].Id}), in the stance's
     * own words.
     */
    @Nonnull
    public static Message slotName(@Nonnull TrackStanceAsset stance, @Nonnull String slotKey) {
        for (SlotRow row : stance.slots()) {
            if (row.key().equals(slotKey) && row.id() != null) {
                return in(stance, line("slot.name", row.id()));
            }
        }
        return in(stance, line("slot.name", slotKey));
    }
}
