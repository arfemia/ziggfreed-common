package com.ziggfreed.common.objectives.title;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.i18n.NativeNames;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.playerdata.ZigPlayerRecordsRestoredEvent;
import com.ziggfreed.common.text.ContentTextAsset;
import com.ziggfreed.common.track.TrackComponent;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.track.TrackReading;
import com.ziggfreed.common.track.TrackService;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.asset.TrackConfig;
import com.ziggfreed.common.track.event.ZigTrackChangedEvent;
import com.ziggfreed.common.track.gain.TrackSettingsAsset;
import com.ziggfreed.common.track.prestige.PrestigeLook;
import com.ziggfreed.common.util.SafeLog;

/**
 * A title per prestige rank of each track (R637), derived from the tracks themselves, never a file per track and rank:
 * every switched-on track that prestiges and whose {@code Prestige.Titles} is on has a title for each rank up to the
 * smaller of its own ranks and the track settings' {@code Prestige.TitleRanks}, id {@code prestige_<track>_<rank>},
 * named by one key through its {@code TextArgs} ("Mining Prestige III"), {@code Hidden} so the picker never lists
 * hundreds of titles nobody holds yet. They sit in the titles' defaults layer, under every pack file and the owner's
 * {@code titles.json}, which retunes or switches off any one of them by its id.
 *
 * <p>A title lands with the prestige that earns it, as an achievement's title lands on unlock, and every rank's title
 * the climb has reached is handed over again at each ready (a prestige made before the title existed, a rank whose
 * title an owner switched back on). The derived set is read again at every ready and every prestige, so a track or a
 * setting changed since shows at the next of either.
 */
public final class PrestigeTitles {

    /** Every derived title's id starts so. */
    public static final String ID_PREFIX = "prestige_";

    /** The one key naming every rank's title: {0} the track, {1} the rank's numeral. */
    static final String NAME_KEY = TitleText.PREFIX + "prestige.name";

    /** The one key describing every rank's title: {0} the track, {1} the rank's numeral. */
    static final String FLAVOR_KEY = TitleText.PREFIX + "prestige.flavor";

    /** Where the derived titles sort in the picker: after the hand-written ones, a track's ranks in order. */
    static final int ORDER = 5000;

    /** The set last handed to the titles' defaults layer. */
    @Nonnull
    private static volatile Map<String, TitleAsset> provided = Map.of();

    private PrestigeTitles() {
    }

    /** The id of rank {@code rank}'s title on {@code trackId}: {@code prestige_<track>_<rank>}, lower-cased. */
    @Nonnull
    public static String titleId(@Nonnull String trackId, int rank) {
        return ID_PREFIX + TrackKey.normalize(trackId) + "_" + Math.max(1, rank);
    }

    /** How many ranks of {@code track} earn a title of their own right now: 0 for a track paying none. */
    public static int titledRanks(@Nonnull TrackAsset track) {
        if (track.isDerived() || !track.prestigeTitles()) {
            return 0;
        }
        return Math.min(track.prestigeRanks(),
                TrackSettingsAsset.Config.getInstance().settings().prestigeTitleRanks());
    }

    /** Read the derived set again and hand it to the titles' defaults layer when it moved. Any thread. */
    public static void sync() {
        Map<String, TitleAsset> next = derive(TrackConfig.getInstance().liveTracks());
        if (!sameIds(next, provided)) {
            provided = Map.copyOf(next);
            TitleConfig.getInstance().provide(ID_PREFIX, next);
        }
    }

    /** Every derived title for {@code tracks}, by id, in track and rank order. Pure but for the settings read. */
    @Nonnull
    static Map<String, TitleAsset> derive(@Nonnull List<TrackAsset> tracks) {
        Map<String, TitleAsset> out = new LinkedHashMap<>();
        for (TrackAsset track : tracks) {
            int ranks = titledRanks(track);
            for (int rank = 1; rank <= ranks; rank++) {
                String id = titleId(track.getId(), rank);
                out.put(id, TitleAsset.of(id, text(track, rank), ORDER + rank, true));
            }
        }
        return out;
    }

    /** What names rank {@code rank}'s title of {@code track}: the one key, the track's name and the rank's numeral. */
    @Nonnull
    private static ContentTextAsset text(@Nonnull TrackAsset track, int rank) {
        String key = track.titleKey();
        String name = key != null ? "@key:" + key : NativeNames.prettify(TrackKey.normalize(track.getId()));
        String[] args = {name, PrestigeLook.numeral(rank)};
        return ContentTextAsset.of(NAME_KEY, FLAVOR_KEY, null, ContentTextAsset.TextArgs.of(args, args));
    }

    /** The derived titles a climb that prestiged {@code count} times on {@code track} has earned, in rank order. */
    @Nonnull
    static List<String> owed(@Nonnull TrackAsset track, int count) {
        int ranks = Math.min(count, titledRanks(track));
        List<String> out = new ArrayList<>(Math.max(0, ranks));
        for (int rank = 1; rank <= ranks; rank++) {
            out.add(titleId(track.getId(), rank));
        }
        return out;
    }

    /** {@code ZigTrackChangedEvent}'s listener: a prestige landed, so its rank's title lands with it. */
    public static void onTrackChanged(@Nonnull ZigTrackChangedEvent event) {
        UUID playerId = event.playerId();
        if (playerId == null || !event.isDefaultClimb() || event.prestigeAfter() <= event.prestigeBefore()) {
            return;
        }
        try {
            sync();
            TrackAsset track = TrackConfig.getInstance().live(event.trackId());
            Ref<EntityStore> ref = PlayerAccess.liveRef(playerId);
            if (track != null && ref != null && ref.isValid()) {
                unlockAll(ref.getStore(), ref, owed(track, event.prestigeAfter()));
            }
        } catch (Throwable t) {
            SafeLog.warn("[title] a prestige's title could not land: " + t.getMessage());
        }
    }

    /** The ready handler: on the player's world thread, every rank's title their climbs have reached. */
    public static void onPlayerReady(@Nonnull PlayerReadyEvent event) {
        try {
            Player player = event.getPlayer();
            World world = player == null ? null : player.getWorld();
            Ref<EntityStore> ref = event.getPlayerRef();
            if (world == null || ref == null) {
                return;
            }
            world.execute(() -> backfill(ref));
        } catch (Throwable t) {
            SafeLog.warn("[title] the prestige title pass could not be queued: " + t.getMessage());
        }
    }

    /**
     * A store outside the engine's save put the player's climbs in place after their ready (a consumer's database at
     * a world entry): hand over what the climbs as restored have earned. On the player's world thread.
     */
    public static void onRecordsRestored(@Nonnull ZigPlayerRecordsRestoredEvent event) {
        try {
            if (!event.restored(TrackComponent.REGISTRY_ID)) {
                return;
            }
            Ref<EntityStore> ref = PlayerAccess.liveRef(event.playerId());
            if (ref != null) {
                backfill(ref);
            }
        } catch (Throwable t) {
            SafeLog.warn("[title] the prestige titles could not follow a restored record: " + t.getMessage());
        }
    }

    private static void backfill(@Nonnull Ref<EntityStore> ref) {
        try {
            if (!ref.isValid()) {
                return;
            }
            sync();
            Store<EntityStore> store = ref.getStore();
            PlayerRef player = store.getComponent(ref, PlayerRef.getComponentType());
            UUID playerId = player == null ? null : player.getUuid();
            if (playerId == null) {
                return;
            }
            List<String> owed = new ArrayList<>();
            for (TrackAsset track : TrackConfig.getInstance().liveTracks()) {
                if (titledRanks(track) <= 0) {
                    continue;
                }
                TrackReading reading = TrackService.read(TrackKey.player(playerId, track.getId()));
                if (reading != null && reading.prestige() > 0) {
                    owed.addAll(owed(track, reading.prestige()));
                }
            }
            unlockAll(store, ref, owed);
        } catch (Throwable t) {
            SafeLog.warn("[title] the prestige title pass failed: " + t.getMessage());
        }
    }

    /** Unlock each of {@code titleIds}, each on its own guard; a title already held is a no-op that says nothing. */
    private static void unlockAll(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull List<String> titleIds) {
        if (titleIds.isEmpty() || TitleUnlocks.peek(store, ref) == null) {
            return;
        }
        PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
        if (playerRef == null) {
            return;
        }
        for (String titleId : titleIds) {
            try {
                TitleUnlocks.unlock(store, ref, playerRef, titleId);
            } catch (Throwable t) {
                SafeLog.warn("[title] the prestige title '" + titleId + "' could not be unlocked: " + t.getMessage());
            }
        }
    }

    /** Do {@code a} and {@code b} hold the same ids with the same text? */
    private static boolean sameIds(@Nonnull Map<String, TitleAsset> a, @Nullable Map<String, TitleAsset> b) {
        if (b == null || a.size() != b.size() || !a.keySet().equals(b.keySet())) {
            return false;
        }
        for (Map.Entry<String, TitleAsset> entry : a.entrySet()) {
            TitleAsset other = b.get(entry.getKey());
            if (other == null || !sameText(entry.getValue().text(), other.text())) {
                return false;
            }
        }
        return true;
    }

    private static boolean sameText(@Nullable ContentTextAsset a, @Nullable ContentTextAsset b) {
        if (a == null || b == null) {
            return a == b;
        }
        return a.titleArgs().equals(b.titleArgs());
    }
}
