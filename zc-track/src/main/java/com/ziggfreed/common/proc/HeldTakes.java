package com.ziggfreed.common.proc;

import java.util.List;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector3i;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.ziggfreed.common.interaction.NativeChainFire;
import com.ziggfreed.common.inventory.HeldRefill;
import com.ziggfreed.common.loot.reward.LootRewardKinds;
import com.ziggfreed.common.stats.condition.Nearby;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.track.source.ZigCreatureReleasedEvent;
import com.ziggfreed.common.world.TickingSections;
import com.ziggfreed.common.util.SafeLog;

/**
 * A proc's {@code TakeHeld}: some of the stack in a player holder's hand taken, all or nothing. The action notes the
 * item and slot the hand holds as the proc runs, and the take waits for a world task (the stack changes outside any
 * system's tick, as {@code ProcessHeld}'s does), where it is refused, nothing taken, unless the same slot is still the
 * active one and still holds that item, at least {@code Count} of it. With {@code Release} the item must stand up a
 * creature through its own spawn step ({@link CatchItems#roleFor}, a live fish its fish, read off the items, never a
 * list). A {@code Then} the server lacks refuses the take too. Only once the take landed does {@code Then} start on the
 * holder (through the engine's own chain start, as a {@code RunInteraction} does), so its pay never comes without the
 * take; a chain that cannot start hands what was taken back through the library's one hand-over and sets nothing free.
 * A take that empties the hand refills it the game's own way ({@code HeldRefill}) before its {@code Then} starts. Then
 * the creature is set free with no body ({@link ZigCreatureReleasedEvent}, no creature id, at the holder's feet),
 * which a {@code Release} proc answers. When the moment names a place (a crouch in water names the water cell at the
 * holder's feet) the creature is also stood there as a body, unsaved, so the setting free shows; no block is touched.
 * World thread; never throws.
 */
final class HeldTakes {

    /** What a handed-back take is labelled in the line a lost pile leaves. */
    private static final String SOURCE = "proc:take_held";

    private HeldTakes() {
    }

    /** Note what the holder's hand holds now and take from it in a world task. Nothing for an empty hand. */
    static void run(@Nonnull ProcMoment moment, @Nonnull ProcAction.TakeHeld group) {
        Ref<EntityStore> holder = moment.holder();
        ComponentAccessor<EntityStore> accessor = moment.accessor();
        if (!holder.isValid() || accessor.getComponent(holder, PlayerRef.getComponentType()) == null) {
            return;
        }
        InventoryComponent.Hotbar hotbar = accessor.getComponent(holder, InventoryComponent.Hotbar.getComponentType());
        ItemStack held = hotbar == null ? null : hotbar.getActiveItem();
        World world = accessor.getExternalData().getWorld();
        if (held == null || held.isEmpty() || world == null) {
            return;
        }
        String itemId = held.getItemId();
        byte slot = hotbar.getActiveSlot();
        Vector3i spot = moment.spot() == null ? null : new Vector3i(moment.spot());
        world.execute(() -> {
            try {
                if (holder.isValid()) {
                    take(world, world.getEntityStore().getStore(), holder, itemId, slot, group, spot);
                }
            } catch (Throwable t) {
                Procs.failed("a proc's TakeHeld", t);
            }
        });
    }

    /** The take itself, refused with nothing taken unless the hand is as the moment saw it. */
    private static void take(@Nonnull World world, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> holder,
            @Nonnull String itemId, byte slot, @Nonnull ProcAction.TakeHeld group, @Nullable Vector3i spot) {
        PlayerRef player = store.getComponent(holder, PlayerRef.getComponentType());
        InventoryComponent.Hotbar hotbar = store.getComponent(holder, InventoryComponent.Hotbar.getComponentType());
        if (player == null || hotbar == null || hotbar.getActiveSlot() != slot) {
            return;
        }
        ItemStack now = hotbar.getActiveItem();
        int count = group.count();
        if (now == null || now.isEmpty() || !itemId.equals(now.getItemId()) || now.getQuantity() < count) {
            return;
        }
        String role = group.releases() ? CatchItems.roleFor(itemId) : null;
        if (group.releases() && role == null) {
            return;
        }
        // A Then this server lacks (the boot audit's error) takes nothing, rather than take and pay nothing.
        String then = group.then();
        if (then != null && RootInteraction.getAssetMap().getAsset(then) == null) {
            return;
        }
        ItemStack taken = now.withQuantity(count);
        if (!hotbar.getInventory().removeItemStackFromSlot(slot, count, true, true).succeeded()) {
            return;
        }
        // An emptied hand is refilled the game's own way, as its own use of the item is, and before the Then starts:
        // a chain holds what the hand held at its start and is cancelled when the hand changes under it.
        HeldRefill.afterSpend(store, holder, hotbar.getInventory(), InventoryComponent.HOTBAR_SECTION_ID, slot, now);
        if (then != null && !NativeChainFire.fire(store, holder, then, ProcActions.CHAIN_TYPE, context -> { })) {
            giveBack(store, holder, player, taken);
            return;
        }
        if (role != null) {
            released(world, store, holder, player.getUuid(), role, itemId);
            if (spot != null) {
                swimOff(world, store, role, spot);
            }
        }
    }

    /**
     * The fish set free, standing in the water cell the moment was about (the holder's feet): spawned there as the
     * creature its item stands up, kept out of the save (it is a sight, not a catch). Nothing when the cell is no
     * water now, the role is unknown or its chunk is not ticking. World thread; never throws.
     */
    private static void swimOff(@Nonnull World world, @Nonnull Store<EntityStore> store, @Nonnull String role,
            @Nonnull Vector3i spot) {
        try {
            Vector3d at = new Vector3d(spot.x + 0.5, spot.y + 0.1, spot.z + 0.5);
            NPCPlugin npc = NPCPlugin.get();
            if (npc == null || !npc.hasRoleName(role) || !ProjectileMisses.inWater(store, at)
                    || !TickingSections.ensureTicking(world, at.x, at.y, at.z)) {
                return;
            }
            int index = npc.getIndex(role);
            if (index < 0) {
                return;
            }
            npc.spawnEntity(store, index, at, new Rotation3f(0f, 0f, 0f), null,
                    (entity, holder, st) -> holder.ensureComponent(EntityStore.REGISTRY.getNonSerializedComponentType()),
                    null);
        } catch (Throwable t) {
            Procs.failed("a freed fish", t);
        }
    }

    /** What a take whose {@code Then} could not start took, handed back through the library's one hand-over. */
    private static void giveBack(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> holder,
            @Nonnull PlayerRef player, @Nonnull ItemStack taken) {
        SafeLog.warn("[proc] a TakeHeld's Then could not start, so what it took goes back to the player");
        Subject subject = Subject.of(player, store.getComponent(holder, Player.getComponentType()));
        if (subject != null) {
            LootRewardKinds.handToPlayer(subject, SOURCE, SafeLog::warn).build().spill(List.of(taken));
        }
    }

    /** The creature the item stands up, set free with no body where the holder stands. */
    private static void released(@Nonnull World world, @Nonnull Store<EntityStore> store,
            @Nonnull Ref<EntityStore> holder, @Nonnull UUID playerId, @Nonnull String role, @Nullable String itemId) {
        Vector3d at = Nearby.positionOf(store, holder);
        if (at == null) {
            return;
        }
        ZigCreatureReleasedEvent.fire(new ZigCreatureReleasedEvent(world, playerId, null, role, itemId, at));
    }
}
