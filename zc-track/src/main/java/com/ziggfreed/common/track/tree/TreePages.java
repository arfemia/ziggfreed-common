package com.ziggfreed.common.track.tree;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntFunction;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.track.TrackDef;
import com.ziggfreed.common.track.TrackService;
import com.ziggfreed.common.track.pick.PickService;
import com.ziggfreed.common.track.pick.TrackTree;
import com.ziggfreed.common.ui.kit.Pill;
import com.ziggfreed.common.ui.route.Destination;
import com.ziggfreed.common.ui.route.DestinationContext;
import com.ziggfreed.common.util.SafeLog;

/**
 * The one way a track's page opens (its Road and its Talent tree, R566's one page for any track), and the seams a
 * consumer fills it through. The {@code Track_Tree} destination ({@link TreeDestinations}: the Claims tab's choices
 * waiting, a link, a conversation) and a consumer's own door (a tile on its menu) both land here, naming the view to open on
 * ({@link View}; none reads the Road, or the Talent tree while points wait to be spent) and a way back for the banner
 * ({@link Back}; none reads the host's). A consumer asks {@link #shows} before it offers the way in. World thread.
 *
 * <p>The page is the library's and works for any track on a server running the library alone. A consumer adds only what
 * is its own, through a {@link Host} it registers for the tracks it hosts: the tab its menu selects for the page, the way
 * back to its own menu, and buttons of its own beside the view tabs (a breakdown of where a track's numbers come from).
 * A prestige rank's badge on the banner is read through {@link #prestigeLook}, which the library's prestige fills.
 */
public final class TreePages {

    /** The view a track's page shows: the level-by-level Road, or the Talent tree. */
    public enum View {
        ROAD,
        TREE
    }

    /** The banner's way back: its words, and where it goes. */
    public record Back(@Nonnull Message label, @Nonnull Destination to) {
    }

    /** Opens what a consumer's button on a track's page leads to; false when nothing took the screen. */
    @FunctionalInterface
    public interface Opener {

        boolean open(@Nonnull DestinationContext viewer, @Nonnull String trackId);
    }

    /**
     * A consumer's button on a track's page, in the row beside the view tabs: its id (unique among the host's), its
     * words, an optional tooltip, and what it opens. Leaving the page this way ends its undo window, as any page opened
     * over it does.
     */
    public record Button(@Nonnull String id, @Nonnull Message label, @Nullable Message tooltip, @Nonnull Opener open) {
    }

    /** What a consumer adds to the pages of the tracks it hosts; every answer but {@link #hosts} has a default. */
    public interface Host {

        /** Does this host speak for {@code trackId} (lower-cased)? */
        boolean hosts(@Nonnull String trackId);

        /** The tab of the shared menu's rail the page selects (a menu entry's id); null selects none. */
        @Nullable
        default String railTab(@Nonnull String trackId) {
            return null;
        }

        /** The banner's way back when the opener names none; null shows none. */
        @Nullable
        default Back back(@Nonnull String trackId) {
            return null;
        }

        /** The buttons beside the view tabs, for this viewer, in order; empty for none. */
        @Nonnull
        default List<Button> buttons(@Nonnull String trackId, @Nonnull DestinationContext viewer) {
            return List.of();
        }
    }

    /** No host: no tab selected, no way back, no button. */
    static final Host NONE = trackId -> false;

    private static final Map<String, Host> HOSTS = new ConcurrentHashMap<>();

    @Nullable private static volatile IntFunction<Pill> prestigeLook;

    private TreePages() {
    }

    // ==================== the seams ====================

    /** Register {@code owner}'s host (once, at setup; a second registration by one owner replaces its first). */
    public static void host(@Nonnull String owner, @Nonnull Host host) {
        HOSTS.put(owner, host);
    }

    /** The host that speaks for {@code trackId}, else {@link #NONE}; a host whose answer throws is passed over. */
    @Nonnull
    static Host hostOf(@Nonnull String trackId) {
        for (Host host : HOSTS.values()) {
            try {
                if (host.hosts(trackId)) {
                    return host;
                }
            } catch (Throwable t) {
                SafeLog.fine("[tree] a track page host could not say whether it hosts '" + trackId + "'");
            }
        }
        return NONE;
    }

    /**
     * How a prestige rank looks on a track's banner (a pill naming the rank in its colour), read for a climb started
     * again at least once; null takes the badge away. The library's prestige installs it.
     */
    public static void prestigeLook(@Nullable IntFunction<Pill> look) {
        prestigeLook = look;
    }

    /** The badge for a climb started again {@code prestige} times, or null for none or no look installed. */
    @Nullable
    static Pill prestigeBadge(int prestige) {
        IntFunction<Pill> look = prestigeLook;
        if (look == null || prestige <= 0) {
            return null;
        }
        try {
            return look.apply(prestige);
        } catch (Throwable t) {
            SafeLog.fine("[tree] a prestige badge could not be read: " + t.getMessage());
            return null;
        }
    }

    // ==================== opening it ====================

    /** Does {@code trackId} (any case) carry a tree the page can show (a pick bought outright with a Branch)? */
    public static boolean has(@Nullable String trackId) {
        return TrackTree.has(trackId);
    }

    /**
     * Has a track's page something to show for {@code trackId} (any case): a tree, talent points to earn, or rewards
     * along its levels. False for an unknown or switched-off track.
     */
    public static boolean shows(@Nullable String trackId) {
        TrackDef def = trackId == null ? null : TrackService.def(trackId);
        if (def == null) {
            return false;
        }
        return has(trackId) || def.asset().pointsPerLevel() > 0 || !def.asset().unlocks().isEmpty();
    }

    /** {@link #open(String, View, Back, Store, Ref, Player)} on its own view and the host's way back. */
    public static boolean open(@Nullable String trackId, @Nonnull Store<EntityStore> store,
            @Nonnull Ref<EntityStore> ref, @Nonnull Player player) {
        return open(trackId, null, null, store, ref, player);
    }

    /**
     * Open {@code trackId}'s page for {@code player}, on their own entity {@code ref}, on {@code view} (null: the Road,
     * or the Talent tree while points wait to be spent there) with {@code back} as the banner's way back (null: the
     * host's). A track with nothing to show opens nothing and tells the player so.
     *
     * @return whether the screen was taken
     */
    public static boolean open(@Nullable String trackId, @Nullable View view, @Nullable Back back,
            @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull Player player) {
        return open(trackId, view, back, store, ref, player, null);
    }

    /**
     * {@link #open(String, View, Back, Store, Ref, Player)} as a page of {@code joining}, the undo window of the page it
     * is opened from (a menu that spends a suggested build, itself a {@link PickPage}): the opener runs this inside its
     * window's {@link PickWindow#hop}, so its own dismiss keeps the window open and the picks made there stay undoable
     * on the track's page (Undo last) until the player leaves it. Null opens a window of its own.
     *
     * @return whether the screen was taken
     */
    public static boolean open(@Nullable String trackId, @Nullable View view, @Nullable Back back,
            @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull Player player,
            @Nullable PickWindow joining) {
        PlayerRef playerRef = PlayerAccess.playerRef(player);
        if (playerRef == null) {
            SafeLog.fine("[tree] a track page was asked for by an entity that is not a player");
            return false;
        }
        if (!shows(trackId)) {
            playerRef.sendMessage(TreeText.line("page.empty"));
            return false;
        }
        try {
            String id = TrackService.def(trackId).id();
            player.getPageManager().openCustomPage(ref, store,
                    new TreePage(playerRef, id, view != null ? view : openingView(playerRef.getUuid(), id), back,
                            joining));
            return true;
        } catch (Throwable t) {
            SafeLog.warn("[tree] the track page failed to open", t);
            return false;
        }
    }

    /**
     * The view a page opens on when its opener names none (R621, R1203): the Talent tree while points wait to be spent
     * there, else the Road.
     */
    @Nonnull
    static View openingView(@Nullable UUID player, @Nonnull String trackId) {
        if (player == null || !has(trackId)) {
            return View.ROAD;
        }
        try {
            return PickService.waiting(player, trackId).pointsLeft() > 0 ? View.TREE : View.ROAD;
        } catch (Throwable t) {
            return View.ROAD;
        }
    }
}
