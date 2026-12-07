package com.ziggfreed.common.proc;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.InteractionChainData;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionChain;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.event.events.ecs.InventoryChangeEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.transaction.SlotTransaction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.role.support.StateSupport;
import com.hypixel.hytale.server.npc.storage.AlarmStore;
import com.hypixel.hytale.server.npc.util.Alarm;

/**
 * The game's own livestock care, heard for {@link ProcTrigger#ANIMAL_CARE}. A player's Use, Primary or Secondary chain
 * that starts aimed at a creature offering that player an interaction (its {@code StateSupport} will interact with
 * them, which the game's livestock template sets only while a feed, a harvest or a pet is open to them) is noted: the
 * creature, its role, the stack in hand and its slot, and whether its harvest and pet waits stood set. The game answers
 * on the creature's own next ticks, never through an event, so the answer is read there (the shared source's
 * {@code Template_Livestock}): a feeding takes one of the held food from that slot ({@code Inventory RemoveHeldItem},
 * heard on the player's {@code InventoryChangeEvent}) and puts the creature in {@value #FED_STATE}.{@value #FED_SUBSTATE}
 * (a wild one taming on the food changes role instead, which is a Feed and then a Tame), and both must be seen for a
 * Feed; a harvest (milk, shears)
 * sets the creature's {@value #HARVEST_ALARM} wait; a pet, with an empty hand, its {@value #PET_ALARM} wait. Within
 * {@value #WINDOW_MILLIS} ms of the use, the first proven is the care ({@link Procs#animalCare}); a creature that turns
 * the use down answers nothing, and a stack spent another way (thrown, eaten, broken) proves no feeding. Milking takes
 * the empty bucket from the hand as it sets the harvest wait, so a take with the harvest wait newly set is a harvest.
 * One use waits per player, the newest. Breeding the game has none of: a mod that keeps animals says it through the
 * seam. A proven harvest is also handed to {@link AnimalYields}, which may pay it once more.
 */
final class AnimalCares {

    /** How long after the use the creature's answer counts, in milliseconds. */
    static final long WINDOW_MILLIS = 2000L;

    /** The wait the game's livestock template sets on a harvest. */
    static final String HARVEST_ALARM = "Harvest_Ready";

    /** The wait the game's livestock template sets on a pet. */
    static final String PET_ALARM = "Pet_Ready";

    /** The state and sub-state the game's livestock template puts a creature in as it eats from a hand. */
    static final String FED_STATE = "SeekFood";
    static final String FED_SUBSTATE = "Ate";

    /** One use waiting for the creature's answer; touched by the holder's world thread alone. */
    private static final class Used {
        @Nonnull final Ref<EntityStore> animal;
        @Nullable final String role;
        @Nullable final ItemContainer container;
        final int slot;
        @Nullable final String itemId;
        final boolean harvestWasSet;
        final boolean petWasSet;
        /** The creature already stood in the fed state at the use (the template feeds only one that does not). */
        final boolean fedAlready;
        final long nanos;
        /** The held food left the noted slot (a feeding's take), waiting for the creature's own sign. */
        volatile boolean took;

        Used(@Nonnull Ref<EntityStore> animal, @Nullable String role, @Nullable ItemContainer container, int slot,
                @Nullable String itemId, boolean harvestWasSet, boolean petWasSet, boolean fedAlready, long nanos) {
            this.animal = animal;
            this.role = role;
            this.container = container;
            this.slot = slot;
            this.itemId = itemId;
            this.harvestWasSet = harvestWasSet;
            this.petWasSet = petWasSet;
            this.fedAlready = fedAlready;
            this.nanos = nanos;
        }
    }

    private static final Map<Ref<EntityStore>, Used> WAITING = new ConcurrentHashMap<>();

    private AnimalCares() {
    }

    /** Is any use waiting for its answer? One read, asked before the per-event work. */
    static boolean waiting() {
        return !WAITING.isEmpty();
    }

    /**
     * The player {@code holder} started {@code chain}: a Use, Primary or Secondary chain aimed at a creature that will
     * interact with them is noted. The chain names its target by network id ({@code InteractionChainData.entityId})
     * before the engine puts it on the context, so the id is read first.
     */
    static void chainStarted(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> holder,
            @Nonnull InteractionChain chain, @Nullable InteractionContext context, long nanos) {
        InteractionType type = chain.getType();
        if (type != InteractionType.Use && type != InteractionType.Primary && type != InteractionType.Secondary) {
            return;
        }
        Ref<EntityStore> animal = targetOf(store, chain, context);
        if (animal == null || !animal.isValid() || animal.equals(holder)
                || store.getComponent(animal, PlayerRef.getComponentType()) != null) {
            return;
        }
        StateSupport states = store.getComponent(animal, StateSupport.getComponentType());
        if (states == null || !states.willInteractWith(holder)) {
            return;
        }
        AlarmStore alarms = store.getComponent(animal, AlarmStore.getComponentType());
        if (alarms == null) {
            return;
        }
        ItemStack held = context == null ? null : context.getHeldItem();
        boolean empty = held == null || held.isEmpty();
        WAITING.put(holder, new Used(animal, roleOf(store, animal),
                empty || context == null ? null : context.getHeldItemContainer(),
                empty || context == null ? -1 : context.getHeldItemSlot(), empty ? null : held.getItemId(),
                isSet(alarms, HARVEST_ALARM), isSet(alarms, PET_ALARM), states.inState(FED_STATE, FED_SUBSTATE),
                nanos));
    }

    /** The creature {@code chain} is aimed at: its data's network id, else its context's target; null for none. */
    @Nullable
    private static Ref<EntityStore> targetOf(@Nonnull Store<EntityStore> store, @Nonnull InteractionChain chain,
            @Nullable InteractionContext context) {
        InteractionChainData data = chain.getChainData();
        if (data != null && data.entityId >= 0) {
            Ref<EntityStore> ref = store.getExternalData().getRefFromNetworkId(data.entityId);
            if (ref != null) {
                return ref;
            }
        }
        return context == null ? null : context.getTargetEntity();
    }

    /**
     * The player {@code holder}'s inventory changed: one of the item they used a creature with leaving that slot,
     * soon after the use, is that creature eating it once the creature shows it (a Feed, answered here or by the
     * holder pass), or, when the creature's harvest wait was set meanwhile, the milking that took the empty bucket (a
     * Harvest).
     */
    static void inventoryChanged(@Nonnull Store<EntityStore> store, @Nullable CommandBuffer<EntityStore> commandBuffer,
            @Nonnull Ref<EntityStore> holder, @Nonnull InventoryChangeEvent event) {
        Used used = WAITING.get(holder);
        if (used == null || used.itemId == null || used.container == null || used.took) {
            return;
        }
        if (System.nanoTime() - used.nanos > WINDOW_MILLIS * 1_000_000L) {
            WAITING.remove(holder, used);
            return;
        }
        if (event.getItemContainer() != used.container
                || !(event.getTransaction() instanceof SlotTransaction slot) || !slot.succeeded()
                || slot.getSlot() != used.slot) {
            return;
        }
        ItemStack before = slot.getSlotBefore();
        if (before == null || before.isEmpty() || !before.getItemId().equals(used.itemId)
                || !used.animal.isValid()) {
            return;
        }
        ComponentAccessor<EntityStore> accessor = commandBuffer != null ? commandBuffer : store;
        AlarmStore alarms = accessor.getComponent(used.animal, AlarmStore.getComponentType());
        boolean harvested = alarms != null && !used.harvestWasSet && isSet(alarms, HARVEST_ALARM);
        ItemStack after = slot.getSlotAfter();
        int left;
        if (after == null || after.isEmpty()) {
            left = 0;
        } else if (after.getItemId().equals(before.getItemId())) {
            left = after.getQuantity();
        } else if (harvested) {
            left = 0;
        } else {
            // Another item in the slot is a swap the player made, no creature's take.
            return;
        }
        if (before.getQuantity() - left <= 0) {
            return;
        }
        if (harvested) {
            WAITING.remove(holder, used);
            Procs.animalCare(store, commandBuffer, holder, used.animal, AnimalCare.HARVEST);
            AnimalYields.harvested(accessor, holder, used.animal, used.itemId);
            return;
        }
        used.took = true;
        if (fed(accessor, used)) {
            WAITING.remove(holder, used);
            answerFeed(store, commandBuffer, accessor, holder, used);
        }
    }

    /** A feeding proven: its Feed (naming the food), then its Tame when the food turned a wild one to another role. */
    private static void answerFeed(@Nonnull Store<EntityStore> store, @Nullable CommandBuffer<EntityStore> commandBuffer,
            @Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder, @Nonnull Used used) {
        boolean tamed = tamed(accessor, used);
        Procs.animalCare(store, commandBuffer, holder, used.animal, AnimalCare.FEED, used.itemId);
        if (tamed) {
            Procs.animalCare(store, commandBuffer, holder, used.animal, AnimalCare.TAME);
        }
    }

    /**
     * The holder pass, every tick: a waiting use whose creature's harvest or pet wait was set since is that care, and
     * one whose food was taken is a Feed once the creature shows it ate; one past its window is dropped. Cheap while
     * nothing waits.
     */
    static void check(@Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer,
            @Nonnull Ref<EntityStore> holder, long nanos) {
        if (WAITING.isEmpty()) {
            return;
        }
        Used used = WAITING.get(holder);
        if (used == null) {
            return;
        }
        if (nanos - used.nanos > WINDOW_MILLIS * 1_000_000L || !used.animal.isValid()) {
            WAITING.remove(holder, used);
            return;
        }
        AnimalCare care = null;
        if (used.took) {
            if (fed(commandBuffer, used)) {
                WAITING.remove(holder, used);
                answerFeed(store, commandBuffer, commandBuffer, holder, used);
            }
            return;
        } else {
            AlarmStore alarms = commandBuffer.getComponent(used.animal, AlarmStore.getComponentType());
            if (alarms == null) {
                WAITING.remove(holder, used);
                return;
            }
            if (!used.harvestWasSet && isSet(alarms, HARVEST_ALARM)) {
                care = AnimalCare.HARVEST;
            } else if (!used.petWasSet && isSet(alarms, PET_ALARM)) {
                care = AnimalCare.PET;
            }
        }
        if (care == null) {
            return;
        }
        WAITING.remove(holder, used);
        Procs.animalCare(store, commandBuffer, holder, used.animal, care);
        if (care == AnimalCare.HARVEST) {
            AnimalYields.harvested(commandBuffer, holder, used.animal, used.itemId);
        }
    }

    /**
     * Does the creature show it ate the food it took: in the template's fed state, newly since the use (one already
     * fed then was never offered the food, so food spent another way is no feeding of it), or (a wild one tamed by the
     * food) gone over to another role since the use?
     */
    private static boolean fed(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Used used) {
        StateSupport states = accessor.getComponent(used.animal, StateSupport.getComponentType());
        if (!used.fedAlready && states != null && states.inState(FED_STATE, FED_SUBSTATE)) {
            return true;
        }
        return tamed(accessor, used);
    }

    /** Has the creature gone over to another role since the use (a wild one the food tamed)? */
    private static boolean tamed(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Used used) {
        String role = roleOf(accessor, used.animal);
        return used.role != null && role != null && !Objects.equals(role, used.role);
    }

    /** The creature's role id, or null for none. */
    @Nullable
    private static String roleOf(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref) {
        NPCComponent npc = accessor.getComponent(ref, NPCComponent.getComponentType());
        return npc == null ? null : npc.getRoleName();
    }

    /** Is the creature's wait {@code name} set (running, or passed and not yet cleared)? */
    private static boolean isSet(@Nonnull AlarmStore alarms, @Nonnull String name) {
        Alarm alarm = alarms.get(name);
        return alarm != null && alarm.isSet();
    }

    /** Forget a use the player at {@code ref} left waiting (they left their store). */
    static void forget(@Nonnull Ref<EntityStore> ref) {
        WAITING.remove(ref);
    }

    /** Forget everything (a test). */
    static void clear() {
        WAITING.clear();
    }
}
