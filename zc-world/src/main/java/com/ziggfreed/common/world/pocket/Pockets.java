package com.ziggfreed.common.world.pocket;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.event.EventRegistration;
import com.hypixel.hytale.protocol.packets.interface_.Page;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.windows.ContainerWindow;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterType;
import com.hypixel.hytale.server.core.inventory.container.filter.SlotFilter;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.entity.CombatState;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.inventory.InventorySnapshotStore;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.inventory.ZigInventoryHeldEvent;
import com.ziggfreed.common.playerdata.PlayerRecords;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.util.SafeLog;

/**
 * Opening a player's pocket ({@link PocketAsset}): the engine's own container window ({@link ContainerWindow}, as the
 * game's {@code /inventory} commands open one) over the pocket's container in the player's saved record ({@link
 * PocketsComponent}), beside their bag. It is reached through the {@code Pocket} destination ({@link
 * PocketDestinations}), so a consumer opens one from any chain with {@code ZigOpen} (a spell, an item, a block, a
 * conversation's answer) and the Claims tab opens a pocket its player can only take out of.
 *
 * <p><b>Two ways it opens.</b> A player who meets the pocket's {@code Requires}, with the pocket on, gets it whole: every
 * slot up to its {@code Size} takes and gives (a slot past a smaller size only gives). Anyone else gets it for taking
 * out only, and only while it holds something: nothing they owned is ever kept from them. Which way is decided at each
 * open, from the gate as it stands then; a window already open keeps its way until it closes.
 *
 * <p><b>One place for every item.</b> The window shows the record's own container, never a copy, so an item is either
 * in the bag or in the pocket and a move between them is the engine's own move between two containers. The engine saves
 * the bag and the record in the one save of the player's entity, so a crash, a disconnect or a closed window can never
 * leave an item in both or in neither. One pocket window a player: opening one closes the player's earlier one first,
 * so no container is ever grown under an open window. Every change is announced through {@link PlayerRecords#changed},
 * so a consumer keeping player data elsewhere hears it.
 *
 * <p>Inert on a server that ships no pocket: nothing opens and every record stays empty. World thread.
 */
public final class Pockets {

    /** How an open went. */
    public enum Opened {
        /** Opened whole: the player may put things in and take them out. */
        WHOLE,
        /** Opened for taking out only: the player no longer meets its gate, or it is off, and it holds something. */
        TAKE_ONLY,
        /** Not opened: the player may not put things in and it holds nothing. */
        NOTHING_TO_TAKE,
        /** Not opened: no pocket of that id is loaded and the player holds nothing under it. */
        UNKNOWN_POCKET,
        /**
         * Not opened: the player's own bag is held for a mode that took it or handed out a kit (zc-core's {@code
         * InventorySnapshotStore.holds}), so no item may ride into or out of that mode through a pocket.
         */
        HELD,
        /**
         * Not opened: the player is in a fight (zc-entity's {@code CombatState}, a duel's bout included) and the pocket
         * does not open in one ({@code OpensInFights}).
         */
        IN_FIGHT,
        /** Not opened: not a player, no record, or the window was refused. */
        FAILED;

        /** Would a window open: whole or for taking out? */
        public boolean opens() {
            return this == WHOLE || this == TAKE_ONLY;
        }
    }

    /**
     * Player id to the one pocket window open for them; dropped when it closes. Transient and single-process by nature:
     * a window lives only as long as its connection, and the engine closes every window on removal.
     */
    private static final Map<UUID, OpenPocket> OPEN = new ConcurrentHashMap<>();

    /** One open pocket: its window, its container and its change listener; retired once. */
    private record OpenPocket(@Nonnull ContainerWindow window, @Nonnull PocketContainer container,
                              @Nonnull EventRegistration<Void, ItemContainer.ItemContainerChangeEvent> changes,
                              @Nonnull AtomicBoolean retired) {
    }

    private Pockets() {
    }

    /** May the player at {@code ref} use {@code pocket} whole: it is on, and they meet its {@code Requires}? */
    public static boolean mayUse(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nullable PocketAsset pocket) {
        if (pocket == null || !pocket.enabled()) {
            return false;
        }
        try {
            return StoreGates.passes(pocket.liveRequires(), GateQuery.of(FactorContext.about(store, ref)));
        } catch (Throwable t) {
            SafeLog.fine("[pocket] the gate of pocket '" + pocket.getId() + "' could not be read: " + t.getMessage());
            return false;
        }
    }

    /**
     * How pocket {@code pocketId} would open for the player at {@code ref} now, without opening it: the one rule {@link
     * #open} follows and the {@value PocketFactors#OPENS} reading answers, so a spell that opens a pocket is refused
     * before its price when nothing would open. {@link Opened#HELD} while the player's own bag is held for a mode that
     * took it; {@link Opened#IN_FIGHT} while they fight, unless the pocket opens in fights; else whole for a player who
     * may use it, for taking out while it holds something, or not at all. On the
     * player's world thread. Never throws.
     */
    @Nonnull
    public static Opened check(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull String pocketId) {
        try {
            PlayerRef playerRef = PlayerAccess.playerRef(store, ref);
            PocketsComponent record = PocketsComponent.of(store, ref);
            if (playerRef == null || record == null || store.getComponent(ref, Player.getComponentType()) == null) {
                return Opened.FAILED;
            }
            if (InventorySnapshotStore.holds(playerRef.getUuid())) {
                return Opened.HELD;
            }
            PocketAsset pocket = PocketConfig.getInstance().get(pocketId);
            if ((pocket == null || !pocket.opensInFights()) && CombatState.inCombat(store, ref)) {
                return Opened.IN_FIGHT;
            }
            if (mayUse(store, ref, pocket)) {
                return Opened.WHOLE;
            }
            SimpleItemContainer held = record.get(pocketId);
            if (held != null && !held.isEmpty()) {
                return Opened.TAKE_ONLY;
            }
            return pocket == null ? Opened.UNKNOWN_POCKET : Opened.NOTHING_TO_TAKE;
        } catch (Throwable t) {
            SafeLog.fine("[pocket] whether pocket '" + pocketId + "' opens could not be read: " + t.getMessage());
            return Opened.FAILED;
        }
    }

    /**
     * A player's own bag just put away for a mode that took it: their open pocket window, if any, shuts at once, before
     * the bag is captured, so nothing in the pocket rides into the mode.
     */
    public static void onInventoryHeld(@Nonnull ZigInventoryHeldEvent event) {
        if (!event.held()) {
            return;
        }
        OpenPocket open = OPEN.remove(event.player());
        if (open == null) {
            return;
        }
        try {
            open.window().close(event.ref(), event.store());
        } catch (Throwable t) {
            SafeLog.fine("[pocket] a pocket window was already gone as its player's bag was held: " + t.getMessage());
        }
        retire(event.player(), open);
    }

    /**
     * Open pocket {@code pocketId} for the player at {@code ref}: whole if they may use it, else for taking out while it
     * holds something; never while their own bag is held ({@link #check}). On the player's world thread. Never throws.
     */
    @Nonnull
    public static Opened open(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull String pocketId) {
        try {
            Opened way = check(store, ref, pocketId);
            if (!way.opens()) {
                return way;
            }
            PlayerRef playerRef = PlayerAccess.playerRef(store, ref);
            Player player = store.getComponent(ref, Player.getComponentType());
            PocketsComponent record = PocketsComponent.of(store, ref);
            if (playerRef == null || player == null || record == null) {
                return Opened.FAILED;
            }
            UUID playerId = playerRef.getUuid();
            PocketAsset pocket = PocketConfig.getInstance().get(pocketId);
            boolean whole = way == Opened.WHOLE && pocket != null;
            closeEarlier(playerId, ref, store);
            PocketContainer container = whole ? record.sized(pocket.getId(), pocket.size()) : record.pocket(pocketId);
            if (container == null || (!whole && container.isEmpty())) {
                return pocket == null ? Opened.UNKNOWN_POCKET : Opened.NOTHING_TO_TAKE;
            }
            applyFilters(container, whole ? pocket.size() : 0);
            ContainerWindow window = new ContainerWindow(container);
            container.onRefused = () -> resync(ref, store, player, window);
            EventRegistration<Void, ItemContainer.ItemContainerChangeEvent> changes =
                    container.registerChangeEvent(event -> PlayerRecords.changed(store, ref, PocketsComponent.REGISTRY_ID));
            OpenPocket open = new OpenPocket(window, container, changes, new AtomicBoolean());
            window.registerCloseEvent(event -> retire(playerId, open));
            boolean opened;
            try {
                opened = player.getPageManager().setPageWithWindows(ref, store, Page.Bench, true, window);
            } catch (Throwable t) {
                SafeLog.warn("[pocket] pocket '" + pocketId + "' failed to open", t);
                opened = false;
            }
            if (!opened) {
                retire(playerId, open);
                return Opened.FAILED;
            }
            OPEN.put(playerId, open);
            return whole ? Opened.WHOLE : Opened.TAKE_ONLY;
        } catch (Throwable t) {
            SafeLog.warn("[pocket] pocket '" + pocketId + "' could not be opened", t);
            return Opened.FAILED;
        }
    }

    /**
     * The engine's own filters for this open, never saved: whole up to {@code size} (every slot takes and gives, a slot
     * past it only gives), or with a size of 0 every slot only gives.
     */
    static void applyFilters(@Nonnull PocketContainer container, int size) {
        container.setGlobalFilter(size > 0 ? FilterType.ALLOW_ALL : FilterType.ALLOW_OUTPUT_ONLY);
        for (short slot = 0; slot < container.getCapacity(); slot++) {
            container.setSlotFilter(FilterActionType.ADD, slot, slot < size ? null : SlotFilter.DENY);
        }
    }

    /**
     * A player leaving: their open pocket window, if any, is retired (the engine closes every window of a removed
     * player; this drops the bookkeeping even when that close never reaches us). Nothing is moved: the container is the
     * record, saved with the player.
     */
    public static void onPlayerDisconnect(@Nonnull PlayerDisconnectEvent event) {
        PlayerRef playerRef = event.getPlayerRef();
        UUID playerId = playerRef == null ? null : playerRef.getUuid();
        OpenPocket open = playerId == null ? null : OPEN.remove(playerId);
        if (open != null) {
            retire(playerId, open);
        }
    }

    /** Close the player's earlier pocket window, if one is open, and retire it whatever the close did. */
    private static void closeEarlier(@Nonnull UUID playerId, @Nonnull Ref<EntityStore> ref,
            @Nonnull Store<EntityStore> store) {
        OpenPocket earlier = OPEN.remove(playerId);
        if (earlier == null) {
            return;
        }
        try {
            earlier.window().close(ref, store);
        } catch (Throwable t) {
            SafeLog.fine("[pocket] the earlier pocket window was already gone: " + t.getMessage());
        }
        retire(playerId, earlier);
    }

    /** Once per window: stop listening to its container and drop it from the open windows. */
    private static void retire(@Nonnull UUID playerId, @Nonnull OpenPocket open) {
        if (!open.retired().compareAndSet(false, true)) {
            return;
        }
        open.changes().unregister();
        open.container().onRefused = null;
        OPEN.remove(playerId, open);
    }

    /** The player's sections a move into or out of the pocket can touch, sent again after a refused one. */
    @Nonnull
    private static List<ComponentType<EntityStore, ? extends InventoryComponent>> resyncedSections() {
        return List.of(InventoryComponent.Hotbar.getComponentType(), InventoryComponent.Storage.getComponentType(),
                InventoryComponent.Backpack.getComponentType());
    }

    /** Send the pocket window and the player's own sections again, so a move the client predicted snaps back. */
    private static void resync(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull Player player, @Nonnull ContainerWindow window) {
        try {
            player.getWindowManager().markWindowChanged(window.getId());
            for (ComponentType<EntityStore, ? extends InventoryComponent> type : resyncedSections()) {
                InventoryComponent section = store.getComponent(ref, type);
                if (section != null) {
                    section.markDirty();
                }
            }
        } catch (Throwable t) {
            SafeLog.fine("[pocket] a refused pocket move could not resync the client: " + t.getMessage());
        }
    }
}
