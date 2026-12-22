package com.ziggfreed.common.world.placed;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.world.PlaceProbe;
import com.ziggfreed.common.world.BuildPermission;

/**
 * The one WRITER into {@link PlacedBlockLedger}: every block a player puts down is recorded here,
 * once, for everybody who later asks about it.
 *
 * <p>Writing belongs to the library rather than to whichever mod happens to read, because two mods
 * each recording the same placement would double-count the placed ITEM half and neither could tell
 * which of them was authoritative. A consumer READS the ledger; it never records.
 *
 * <p><b>A CANCELLED placement is not recorded either</b>, for the plain reason that no block was
 * put down: something else in the chain refused it, and remembering a placement that never happened
 * would refuse the player credit for breaking whatever is genuinely there.
 *
 * <p><b>Nor is a placement the world was never going to accept.</b> The native event is dispatched
 * before the engine checks whether building is allowed at all, so a world with block placement
 * turned off and a protected environment both let the event through and refuse the block a moment
 * later, handing the item back. {@link BuildPermission} asks those two questions here, which is what
 * stops a player standing in such a place from clicking a stack of stone into free credit forever.
 *
 * <p><b>Every placement that lands is recorded with its placer</b>, whatever the policy says, so
 * "who built this" has one answer ({@link PlacedBlockLedger#placedBy}) with the guard off or the
 * builder exempt. What the policy and the game mode decide is only whether the guard holds the
 * placement, which is all credit reads:
 *
 * <p><b>A CREATIVE-mode placement is not guarded.</b> An admin walling in an ore vein for survival
 * players to mine is doing the opposite of the exploit this guards against, and the block carries
 * no signal at break time about who put it there, so the decision has to be made now.
 *
 * <p><b>Nor is a placement by anyone the policy exempts.</b> Same case, for a builder who is in
 * survival rather than creative: {@link PlacedBlockLedger.Policy#guardsPlacementsBy} lets the
 * consumer name them (typically by permission). An exempt placement is recorded outside the guard,
 * so whoever breaks it later earns from it as they would from any other block. It still counts as a
 * placement for everything else, including whatever the placer earns for making it.
 */
@Internal
public final class PlacedBlockRecorder extends EntityEventSystem<EntityStore, PlaceBlockEvent> {

    /** The id the engine uses for "there is nothing here", which nobody placed. */
    private static final String EMPTY_ITEM_ID = "Empty";

    public PlacedBlockRecorder() {
        super(PlaceBlockEvent.class);
    }

    @Nullable
    @Override
    public Query<EntityStore> getQuery() {
        return PlayerRef.getComponentType();
    }

    @Override
    public void handle(final int index, @Nonnull final ArchetypeChunk<EntityStore> archetypeChunk,
            @Nonnull final Store<EntityStore> store,
            @Nonnull final CommandBuffer<EntityStore> commandBuffer,
            @Nonnull final PlaceBlockEvent event) {
        if (PlaceProbe.active()) {
            // A probe asks a claim mod a question and places nothing: no mark, no count, no payment.
            return;
        }
        var placed = event.getItemInHand();
        String itemId = placed == null ? null : placed.getItemId();
        Ref<EntityStore> ref = archetypeChunk.getReferenceTo(index);
        GameMode gameMode = gameModeOf(store, ref);
        if (!placementLands(store, event, gameMode)) {
            return;
        }
        PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
        if (playerRef == null) {
            return;
        }
        PlacedBlockLedger ledger = PlacedBlockLedger.getInstance();
        // Somebody building FOR other players to work (exempt, or in creative): what they put down is meant to pay
        // out, so the guard leaves it alone and it earns as an ordinary block does. It is still recorded with its
        // placer, and they still earn for placing it: this decides only credit.
        boolean guarded = gameMode != GameMode.Creative && ledger.policy().guardsPlacementsBy(playerRef);
        var position = event.getTargetBlock();
        ledger.trackPlacement(playerRef.getUuid(), playerRef.getWorldUuid(),
                position.x, position.y, position.z, guarded);
        if (guarded) {
            ledger.trackPlacedItem(playerRef.getUuid(), itemId);
        }
    }

    /**
     * The whole question for one native placement event, and the ONE reading of it shared with the
     * library's own {@code PLACE_BLOCK} producer, so what the guard holds here and what is produced as
     * a moment can never drift apart: a placement one of them counts is a placement the other
     * counts. It is the three filters in the class javadoc PLUS the engine's own build permission
     * for the spot ({@link BuildPermission}), because the native event is dispatched BEFORE the
     * engine refuses a placement in a world with building turned off or in a protected environment,
     * and neither of those put a block down.
     *
     * @param store the entity store the event is being handled on, which also names the world
     * @param ref   the placing entity
     * @param event the native placement event, read for the held item, the target and the cancel
     */
    public static boolean placementCounts(@Nonnull Store<EntityStore> store,
            @Nonnull Ref<EntityStore> ref, @Nonnull PlaceBlockEvent event) {
        GameMode gameMode = gameModeOf(store, ref);
        return gameMode != GameMode.Creative && placementLands(store, event, gameMode);
    }

    /**
     * Whether one native placement event puts a block down at all, whoever places it and in whatever game mode: not
     * cancelled, something in hand, and a spot the world lets them build on ({@link BuildPermission}). Every such
     * placement is recorded with its placer.
     */
    private static boolean placementLands(@Nonnull Store<EntityStore> store, @Nonnull PlaceBlockEvent event,
            @Nullable GameMode gameMode) {
        var placed = event.getItemInHand();
        String itemId = placed == null ? null : placed.getItemId();
        if (!placementCounts(event.isCancelled(), itemId, null)) {
            return false;
        }
        var position = event.getTargetBlock();
        return BuildPermission.allowsPlacement(store.getExternalData().getWorld(), gameMode,
                position.x(), position.y(), position.z());
    }

    @Nullable
    private static GameMode gameModeOf(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        Player player = store.getComponent(ref, Player.getComponentType());
        return player == null ? null : player.getGameMode();
    }

    /**
     * The three filters that answer whether a block was put down at all: a cancelled placement never
     * happened, an empty or blank item is nothing, and a creative-mode placement is exempt. Whether
     * the world and the spot ALLOW building is the other half of the question, asked together with
     * these in {@link #placementCounts(Store, Ref, PlaceBlockEvent)}.
     *
     * @param cancelled whether something in the chain refused the placement
     * @param itemId    the placed item's id, or null when nothing was in hand
     * @param gameMode  the placer's game mode, or null when it could not be read
     */
    public static boolean placementCounts(boolean cancelled, @Nullable String itemId,
            @Nullable GameMode gameMode) {
        if (cancelled) {
            return false;
        }
        if (itemId == null || itemId.isBlank() || EMPTY_ITEM_ID.equals(itemId)) {
            return false;
        }
        return gameMode != GameMode.Creative;
    }
}
