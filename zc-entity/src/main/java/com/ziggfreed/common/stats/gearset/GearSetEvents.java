package com.ziggfreed.common.stats.gearset;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.ziggfreed.common.event.NativeEventSeam;
import com.ziggfreed.common.i18n.ContentKeys;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.stats.gearset.GearSetDecision.SlotCounts;
import com.ziggfreed.common.util.Internal;

/**
 * Fires the gear-set family's native events on the shared engine event bus, under the library-wide
 * contract ({@link NativeEventSeam}): built only when somebody is listening, dispatched
 * synchronously on the calling (world) thread, and never able to take the recompute that caused
 * it down with it.
 *
 * <p>The two events are fired by {@link GearSets} alone, and only for a live change:
 * {@link ZigGearSetTierChangedEvent} for a REAL flip, {@link ZigGearSetPiecesChangedEvent} for a set
 * whose piece count rose with no flip. A third party listens on the bus with no compile-time
 * dependency beyond the event class; a host running without a bus (a harness, a unit JVM)
 * redirects the family through {@link #publishTo}.
 */
@Internal
public final class GearSetEvents {

    private static final NativeEventSeam SEAM = new NativeEventSeam("[gearset]");

    private GearSetEvents() {
    }

    /**
     * Route every fire through {@code publisher} instead of the engine bus; null restores the bus.
     * For a host outside a Hytale server and for a test observing what the engine fires. Not for a
     * mod: on a live server the bus is the one place a listener looks.
     */
    public static void publishTo(@Nullable NativeEventSeam.Publisher publisher) {
        SEAM.publishTo(publisher);
    }

    /**
     * Tier {@code tierIndex} of {@code set} really flipped for the player, who now has {@code counts}
     * of it on. The event carries the player's live {@link PlayerRef}; a player without one cannot
     * be announced on the bus and the seam logs the refusal instead of dispatching a half-built event.
     */
    static void fireTierChanged(@Nonnull UUID playerId, @Nullable PlayerRef playerRef, @Nonnull GearSetAsset set,
            int tierIndex, boolean active, @Nonnull SlotCounts counts) {
        SEAM.fire("ZigGearSetTierChanged", ZigGearSetTierChangedEvent.class, () -> {
            GearSetAsset.Tier tier = tierIndex >= 0 && tierIndex < set.tiers().size() ? set.tiers().get(tierIndex) : null;
            int full = GearSetDecision.fullCount(set);
            return new ZigGearSetTierChangedEvent(playerId, liveRef(playerRef, set.getId()),
                    GearSetKeys.setId(set.getId()), tierIndex, tier == null ? 0 : GearSetDecision.size(tier), active,
                    GearSetDecision.shownPieces(GearSetDecision.progress(set, counts), full),
                    set.memberIds().size(), full,
                    set.titleKey(), tier == null ? List.of() : tier.titleKeys(), nextTierTitleKeys(set, counts));
        });
    }

    /**
     * The player put on another piece of {@code set}, now {@code counts} of it, and no tier of it
     * flipped. Same contract as {@link #fireTierChanged}.
     */
    static void firePiecesChanged(@Nonnull UUID playerId, @Nullable PlayerRef playerRef, @Nonnull GearSetAsset set,
            @Nonnull SlotCounts counts) {
        SEAM.fire("ZigGearSetPiecesChanged", ZigGearSetPiecesChangedEvent.class, () -> {
            int full = GearSetDecision.fullCount(set);
            return new ZigGearSetPiecesChangedEvent(playerId, liveRef(playerRef, set.getId()),
                    GearSetKeys.setId(set.getId()), GearSetDecision.shownPieces(GearSetDecision.progress(set, counts), full),
                    full,
                    set.titleKey(), nextTierTitleKeys(set, counts));
        });
    }

    /** The set's name for a notice: its title key resolved, else its id as plain text. */
    @Nonnull
    static Message setName(@Nullable String setTitleKey, @Nonnull String setId) {
        return setTitleKey == null ? Msg.raw(setId) : ContentKeys.tr(setTitleKey);
    }

    /**
     * The set's name for a surface that knows it only by id (a quest step's target): the folded set's
     * title key resolved as its notice resolves it ({@link #setName}), matched without regard to case.
     * Null when no set answers to the id, the set names no title, or no loaded lang file ships that
     * title, so the caller keeps its own fallback rather than painting a raw id or key.
     */
    @Nullable
    public static Message nameOf(@Nullable String setId) {
        GearSetAsset set = setId == null || setId.isBlank() ? null : GearSetConfig.getInstance().index().set(setId);
        String titleKey = set == null ? null : set.titleKey();
        return titleKey == null || !ContentKeys.known(titleKey) ? null : setName(titleKey, set.getId());
    }

    /**
     * A tier's line keys ({@link GearSetAsset.Tier#titleKeys()}) resolved as one line for a notice or
     * a page: each in turn, a space between, so a tier a layer joined reads its own line then the
     * layer's; one key reads as that key alone. Null when there is none.
     */
    @Nullable
    public static Message lines(@Nonnull List<String> keys) {
        if (keys.isEmpty()) {
            return null;
        }
        List<Message> parts = new ArrayList<>(keys.size() * 2);
        for (String key : keys) {
            if (!parts.isEmpty()) {
                parts.add(Msg.raw(" "));
            }
            parts.add(ContentKeys.tr(key));
        }
        return Msg.cat(parts.toArray(Message[]::new));
    }

    @Nonnull
    private static List<String> nextTierTitleKeys(@Nonnull GearSetAsset set, @Nonnull SlotCounts counts) {
        GearSetAsset.Tier next = GearSetDecision.nextTier(set, counts);
        return next == null ? List.of() : next.titleKeys();
    }

    @Nonnull
    private static PlayerRef liveRef(@Nullable PlayerRef playerRef, @Nonnull String setId) {
        if (playerRef == null) {
            throw new IllegalStateException("the player carries no live reference, so the '" + setId
                    + "' set change cannot be announced");
        }
        return playerRef;
    }
}
