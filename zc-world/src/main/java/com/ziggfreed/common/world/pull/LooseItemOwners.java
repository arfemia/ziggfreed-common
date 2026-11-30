package com.ziggfreed.common.world.pull;

import java.util.Deque;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.event.events.ecs.DropItemEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathSystems;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.SafeLog;

/**
 * Whose a loose item is, where the engine keeps no such mark: an item a player threw or dropped is theirs, and so is
 * every item their death spilled. The engine gives a dropped item entity no owner and no thrower (only a longer pickup
 * delay for a throw, {@code ItemComponent.PICKUP_DELAY_DROPPED}), so the library notes each player's drop as the engine
 * asks it ({@code DropItemEvent.Drop}, fired on the dropping player just before the item is put in the world) and each
 * player's death ({@code DeathComponent} added; the engine spills the dead player's items a block above where they fell
 * through the same tick's command buffer), and marks the item entity that appears beside the note: a drop's item of
 * the same id within {@value #DROP_REACH} blocks of the player, a death's items within {@value #DEATH_REACH} blocks of
 * where they fell, within {@value #NOTE_MILLIS} ms. A mark is a {@link ZigItemOwnerComponent} on the item entity, saved
 * with it, so it lasts as long as the item lies there: through its chunk unloading and loading again, a world change
 * and a restart. The notes are transient (a second at most).
 *
 * <p>{@link #mayTake} is the one rule every pull asks ({@link ItemPulls}, which a held effect's {@code Fetch} and a
 * proc's or a held effect's {@code PullItems} both go through): a player's pull never brings another player's thrown
 * item or death spill. The game's own pickup is untouched: anyone may still walk over and pick an item up.
 */
public final class LooseItemOwners {

    /** How long a noted drop or death waits for its item, in milliseconds. */
    static final long NOTE_MILLIS = 1500L;

    /** How far from the dropping player its item may appear, in blocks (eye height plus the throw's first step). */
    static final double DROP_REACH = 4.0;

    /** How far from where a player fell their spilled items may appear, in blocks. */
    static final double DEATH_REACH = 3.0;

    /** One noted drop or death: whose, where, which item (null for a death's every item), and when. */
    private record Note(@Nonnull Store<EntityStore> store, @Nonnull UUID owner, @Nonnull Vector3d at,
            @Nullable String itemId, long nanos) {
    }

    private static final Deque<Note> NOTES = new ConcurrentLinkedDeque<>();

    /**
     * Each item marked while it stays loaded, read first (its saved mark lands through the command buffer a moment
     * later, and answers once the item loads again); the one record of marks while the saved mark's type could not be
     * registered.
     */
    private static final Map<Ref<EntityStore>, UUID> OWNERS = new ConcurrentHashMap<>();

    private LooseItemOwners() {
    }

    /**
     * May the player {@code taker} have the loose item {@code item} brought to them by a pull? False only for an item
     * another player threw, dropped or spilled at their death; true for their own, an unmarked one, or a null taker
     * (a pull that names no player asks nothing here).
     */
    public static boolean mayTake(@Nullable Ref<EntityStore> item, @Nullable UUID taker) {
        if (item == null || taker == null) {
            return true;
        }
        UUID owner = ownerOf(item);
        return owner == null || owner.equals(taker);
    }

    /** The player a loose item is marked as theirs, or null. World thread. */
    @Nullable
    public static UUID ownerOf(@Nullable Ref<EntityStore> item) {
        if (item == null) {
            return null;
        }
        UUID fresh = OWNERS.get(item);
        if (fresh != null) {
            return fresh;
        }
        ComponentType<EntityStore, ZigItemOwnerComponent> type = ZigItemOwnerComponent.TYPE;
        if (type == null || !item.isValid()) {
            return null;
        }
        try {
            ZigItemOwnerComponent mark = item.getStore().getComponent(item, type);
            return mark == null ? null : mark.owner();
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * A mod is about to put {@code itemId} in the world at {@code at} as {@code owner}'s (a drop it makes for them):
     * the item appearing there is marked theirs, as a player's own drop is. World thread, just before the add.
     */
    public static void noteDrop(@Nonnull Store<EntityStore> store, @Nonnull UUID owner, @Nonnull Vector3d at,
            @Nonnull String itemId) {
        note(store, owner, at, itemId);
    }

    static void note(@Nonnull Store<EntityStore> store, @Nonnull UUID owner, @Nonnull Vector3d at,
            @Nullable String itemId) {
        long now = System.nanoTime();
        trim(now);
        NOTES.addLast(new Note(store, owner, new Vector3d(at), itemId, now));
    }

    private static void trim(long now) {
        Iterator<Note> it = NOTES.iterator();
        while (it.hasNext()) {
            if (now - it.next().nanos() > NOTE_MILLIS * 1_000_000L) {
                it.remove();
            }
        }
    }

    /**
     * A loose item appeared: the newest note it answers marks it, saved on the item through {@code commandBuffer}
     * (null in a test, which keeps the mark in memory alone). World thread.
     */
    static void appeared(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nullable CommandBuffer<EntityStore> commandBuffer, @Nonnull String itemId, @Nonnull Vector3d at) {
        long now = System.nanoTime();
        trim(now);
        Iterator<Note> it = NOTES.descendingIterator();
        while (it.hasNext()) {
            Note note = it.next();
            if (note.store() != store) {
                continue;
            }
            boolean death = note.itemId() == null;
            double reach = death ? DEATH_REACH : DROP_REACH;
            if ((death || note.itemId().equals(itemId)) && note.at().distanceSquared(at) <= reach * reach) {
                OWNERS.put(ref, note.owner());
                ComponentType<EntityStore, ZigItemOwnerComponent> type = ZigItemOwnerComponent.TYPE;
                if (commandBuffer != null && type != null) {
                    commandBuffer.putComponent(ref, type, new ZigItemOwnerComponent(note.owner()));
                }
                if (!death) {
                    it.remove();
                }
                return;
            }
        }
    }

    /** Forget every mark and note (a test). */
    static void clear() {
        NOTES.clear();
        OWNERS.clear();
    }

    @Nullable
    private static UUID playerOf(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        PlayerRef player = store.getComponent(ref, PlayerRef.getComponentType());
        return player == null ? null : player.getUuid();
    }

    /** A player is about to drop an item: note it, with where they stand. */
    public static final class Dropping extends EntityEventSystem<EntityStore, DropItemEvent.Drop> {

        public Dropping() {
            super(DropItemEvent.Drop.class);
        }

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return PlayerRef.getComponentType();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull DropItemEvent.Drop event) {
            try {
                if (event.isCancelled()) {
                    return;
                }
                Ref<EntityStore> ref = chunk.getReferenceTo(index);
                ItemStack stack = event.getItemStack();
                UUID owner = playerOf(store, ref);
                TransformComponent transform = store.getComponent(ref, TransformComponent.getComponentType());
                if (owner == null || transform == null || ItemStack.isEmpty(stack)) {
                    return;
                }
                note(store, owner, transform.getPosition(), stack.getItemId());
            } catch (Throwable t) {
                SafeLog.fine("[world] a player's drop could not be noted: " + t);
            }
        }
    }

    /**
     * A player died: their spilled items, put in the world through this tick's command buffer, are theirs. Runs before
     * the engine's spill, so the note stands when the items appear.
     */
    public static final class Died extends DeathSystems.OnDeathSystem {

        private static final Set<Dependency<EntityStore>> DEPENDENCIES = Set.of(
                new SystemDependency<>(Order.BEFORE, DeathSystems.DropPlayerDeathItems.class));

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return PlayerRef.getComponentType();
        }

        @Nonnull
        @Override
        public Set<Dependency<EntityStore>> getDependencies() {
            return DEPENDENCIES;
        }

        @Override
        public void onComponentAdded(@Nonnull Ref<EntityStore> ref, @Nonnull DeathComponent death,
                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
            try {
                UUID owner = playerOf(store, ref);
                TransformComponent transform = store.getComponent(ref, TransformComponent.getComponentType());
                if (owner == null || transform == null) {
                    return;
                }
                note(store, owner, new Vector3d(transform.getPosition()).add(0, 1, 0), null);
            } catch (Throwable t) {
                SafeLog.fine("[world] a player's death spill could not be noted: " + t);
            }
        }
    }

    /** Marks a loose item as it appears beside a note, and forgets it as it leaves. */
    public static final class Marks extends RefSystem<EntityStore> {

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return ItemComponent.getComponentType();
        }

        @Override
        public void onEntityAdded(@Nonnull Ref<EntityStore> ref, @Nonnull AddReason reason,
                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
            if (reason != AddReason.SPAWN || NOTES.isEmpty()) {
                return;
            }
            try {
                ItemComponent loose = store.getComponent(ref, ItemComponent.getComponentType());
                TransformComponent transform = store.getComponent(ref, TransformComponent.getComponentType());
                ItemStack stack = loose == null ? null : loose.getItemStack();
                if (ItemStack.isEmpty(stack) || transform == null) {
                    return;
                }
                appeared(ref, store, commandBuffer, stack.getItemId(), transform.getPosition());
            } catch (Throwable t) {
                SafeLog.fine("[world] a loose item's owner could not be marked: " + t);
            }
        }

        @Override
        public void onEntityRemove(@Nonnull Ref<EntityStore> ref, @Nonnull RemoveReason reason,
                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
            OWNERS.remove(ref);
        }
    }
}
