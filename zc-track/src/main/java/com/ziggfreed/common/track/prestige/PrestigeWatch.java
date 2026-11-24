package com.ziggfreed.common.track.prestige;

import java.util.Map;
import java.util.UUID;

import javax.annotation.Nonnull;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.feedback.moment.FeedbackEngine;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.playerdata.ZigPlayerRecordsRestoredEvent;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.track.TrackComponent;
import com.ziggfreed.common.track.TrackText;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.asset.TrackConfig;
import com.ziggfreed.common.track.event.ZigTrackChangedEvent;
import com.ziggfreed.common.util.SafeLog;

/**
 * The library's own watch on prestige, needing no consumer (M513): when a climb reaches the level its next prestige
 * needs, the {@value #READY_MOMENT} notice tells the player what a prestige gives and where to take it (M527); when a
 * prestige lands, and at every ready, the player's highest mark is read again ({@link PrestigeMarks}) and written on
 * their nameplate ({@link PrestigeNameplates}); when they leave, the marks are written down.
 */
public final class PrestigeWatch {

    /** The notice a climb reaching the level of its next prestige raises; the library ships a neutral file. */
    public static final String READY_MOMENT = "Track_Prestige_Ready";

    /** The moment value carrying the track's name, in the reader's language. */
    public static final String NAME_ARG = "name";

    /** The moment value carrying the rank the next prestige takes the track to, as its numeral. */
    public static final String RANK_ARG = "rank";

    /** The moment value carrying the track's id. */
    public static final String TRACK_ARG = "track";

    private PrestigeWatch() {
    }

    /** {@code ZigTrackChangedEvent}'s listener: a prestige landed, or the climb reached the next one's level. */
    public static void onChanged(@Nonnull ZigTrackChangedEvent event) {
        UUID playerId = event.playerId();
        if (playerId == null || !event.isDefaultClimb()) {
            return;
        }
        try {
            if (event.prestigeAfter() != event.prestigeBefore()) {
                if (PrestigeMarks.refresh(playerId)) {
                    Ref<EntityStore> ref = PlayerAccess.liveRef(playerId);
                    if (ref != null) {
                        PrestigeNameplates.apply(ref.getStore(), ref);
                    }
                }
                return;
            }
            // A move onto a fresh climb (a one-time import of an older system's levels) announces nothing: a player
            // joining with several skills past it would get one notice each at once.
            TrackAsset track = event.startedEmpty() ? null : TrackConfig.getInstance().live(event.trackId());
            if (track != null && reachedNext(track, event.prestigeAfter(), event.levelBefore(), event.levelAfter())) {
                announceReady(playerId, track, event.prestigeAfter() + 1);
            }
        } catch (Throwable t) {
            SafeLog.warn("[track] the prestige watch failed on " + event.trackId() + ": " + t.getMessage());
        }
    }

    /**
     * Did a climb that prestiged {@code done} times just reach the level its next prestige needs, moving from
     * {@code levelBefore} to {@code levelAfter}, on a track with a prestige left? Pure.
     */
    public static boolean reachedNext(@Nonnull TrackAsset track, int done, int levelBefore, int levelAfter) {
        if (track.isDerived() || !track.prestigeOpen() || done >= track.prestigeRanks()) {
            return false;
        }
        int needed = track.prestigeLevel(done + 1);
        return levelBefore < needed && levelAfter >= needed;
    }

    /** The ready handler: on the player's world thread, read their mark again and write their nameplate. */
    public static void onPlayerReady(@Nonnull PlayerReadyEvent event) {
        try {
            Player player = event.getPlayer();
            Ref<EntityStore> ref = event.getPlayerRef();
            World world = player == null ? null : player.getWorld();
            if (world == null || ref == null) {
                return;
            }
            world.execute(() -> settle(ref));
        } catch (Throwable t) {
            SafeLog.warn("[track] the prestige settle could not be queued: " + t.getMessage());
        }
    }

    /** A leaving player's mark stays; the record is written down now. */
    public static void onDisconnect(@Nonnull PlayerDisconnectEvent event) {
        PrestigeMarks.flush();
    }

    /**
     * A store outside the engine's save put the player's climbs in place after their ready (a consumer's database at a
     * world entry): read their mark again from the climbs as restored and write their nameplate. On the player's world
     * thread.
     */
    public static void onRecordsRestored(@Nonnull ZigPlayerRecordsRestoredEvent event) {
        try {
            if (!event.restored(TrackComponent.REGISTRY_ID)) {
                return;
            }
            Ref<EntityStore> ref = PlayerAccess.liveRef(event.playerId());
            if (ref != null) {
                settle(ref);
            }
        } catch (Throwable t) {
            SafeLog.warn("[track] the prestige mark could not follow a restored record: " + t.getMessage());
        }
    }

    private static void settle(@Nonnull Ref<EntityStore> ref) {
        try {
            if (!ref.isValid()) {
                return;
            }
            Store<EntityStore> store = ref.getStore();
            PlayerRef player = store.getComponent(ref, PlayerRef.getComponentType());
            if (player == null || player.getUuid() == null) {
                return;
            }
            PrestigeMarks.refresh(player.getUuid());
            PrestigeNameplates.apply(store, ref);
        } catch (Throwable t) {
            SafeLog.warn("[track] the prestige settle failed: " + t.getMessage());
        }
    }

    /** Raise the ready notice for {@code playerId}, guarded whole: a notice never undoes the move. */
    private static void announceReady(@Nonnull UUID playerId, @Nonnull TrackAsset track, int rank) {
        if (!FeedbackEngine.answers(READY_MOMENT)) {
            return;
        }
        Ref<EntityStore> ref = PlayerAccess.liveRef(playerId);
        if (ref == null || !ref.isValid()) {
            return;
        }
        Store<EntityStore> store = ref.getStore();
        Player player = store.getComponent(ref, Player.getComponentType());
        PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
        Subject subject = Subject.of(playerRef, player);
        if (subject == null) {
            return;
        }
        FeedbackEngine.fire(READY_MOMENT, subject, Map.of(NAME_ARG, TrackText.name(track),
                RANK_ARG, PrestigeLook.numeral(rank), TRACK_ARG, track.getId()));
    }
}
