package com.ziggfreed.common.proc;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.ItemResourceType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.event.events.ecs.InventoryChangeEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.transaction.SlotTransaction;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.inventory.ItemLineage;

/**
 * The item-care moments and what an answer does to the item: a piece of the holder's losing durability
 * ({@link ProcTrigger#ITEM_WORE}, its amount the durability left as a percent of its maximum, 0 once it broke) and the
 * stack in their hand running out ({@link ProcTrigger#HAND_EMPTIED}: used up or placed, never one they asked to drop),
 * both read off the engine's own {@code InventoryChangeEvent} through {@link ProjectileMisses.Spent}, the one system on
 * that event, against what the slot held before; and the {@code ItemCare} action's two answers, acting on the slot the
 * moment names ({@link #answering}): hold a piece at a few points of durability instead of letting it break, at most
 * once a day per piece with {@code Daily} ({@link #hold}), and fill the slot from the holder's bag with the next stack
 * like the one it held ({@link #refill}: the same item, else with {@code Kind} one of its kind, with {@code Family} one of
 * its family). World thread for every read and write; nothing here throws.
 */
final class ItemCares {

    /**
     * The item metadata key a held piece is stamped with: the day (UTC, days since the epoch) {@link #hold} last saved
     * it, so a {@code Daily} hold saves each piece once a day.
     */
    static final String HOLD_DAY_KEY = "ZigHoldDay";

    /** How long after a drop request a hand emptying counts as that drop, in nanoseconds. */
    static final long DROP_WINDOW_NANOS = 400_000_000L;

    /** The one change a care proc is answering on this thread, so its action acts on that slot; null outside one. */
    record Change(@Nonnull ItemContainer container, short slot, @Nonnull ItemStack before, @Nullable ItemStack after) {
    }

    private static final ThreadLocal<Change> ANSWERING = new ThreadLocal<>();

    /** The last drop each player asked for from their hotbar: the slot and when. World thread; held weakly. */
    private static final Map<Ref<EntityStore>, long[]> LAST_DROP = new WeakHashMap<>();

    private ItemCares() {
    }

    /** Does any live proc answer an item-care moment? */
    static boolean listening() {
        return Procs.listens(ProcTrigger.ITEM_WORE) || Procs.listens(ProcTrigger.HAND_EMPTIED);
    }

    /** The change a care proc is answering on this thread, or null outside one. */
    @Nullable
    static Change answering() {
        return ANSWERING.get();
    }

    // ==================== the moments ====================

    /**
     * One change of one slot of {@code holder}'s, read for the care moments: a piece of the same item losing durability
     * fires ItemWore, and the hotbar's active slot left empty (not a drop the holder asked for) fires HandEmptied. Only a
     * plain slot change counts: the engine reports a move or a swap between slots as a {@code MoveTransaction} (and a
     * bench's draw as a list of them), so a stack the holder moves out of their hand never reads as used up.
     */
    static void inventoryChanged(@Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer,
            @Nonnull Ref<EntityStore> holder, @Nonnull InventoryChangeEvent event) {
        if (!(event.getTransaction() instanceof SlotTransaction change) || !change.succeeded()
                || event.getItemContainer() == null) {
            return;
        }
        ItemStack before = change.getSlotBefore();
        ItemStack after = change.getSlotAfter();
        if (before == null || before.isEmpty()) {
            return;
        }
        short slot = change.getSlot();
        if (after != null && !after.isEmpty()) {
            if (wore(before, after) && Procs.listens(ProcTrigger.ITEM_WORE)) {
                fire(store, commandBuffer, holder, ProcTrigger.ITEM_WORE, Math.max(0.0, share(after)),
                        new Change(event.getItemContainer(), slot, before, after));
            }
            return;
        }
        if (event.getInventory() instanceof InventoryComponent.Hotbar hotbar && hotbar.getActiveSlot() == slot
                && !droppedFrom(holder, slot) && Procs.listens(ProcTrigger.HAND_EMPTIED)) {
            fire(store, commandBuffer, holder, ProcTrigger.HAND_EMPTIED, before.getQuantity(),
                    new Change(event.getItemContainer(), slot, before, null));
        }
    }

    /**
     * On the ItemWore being answered: did this wear take the piece from above {@code percent} of its durability to it or
     * under? False outside one. Pure over the change's two stacks.
     */
    static boolean fellUnder(double percent) {
        Change change = ANSWERING.get();
        if (change == null || change.after() == null) {
            return false;
        }
        return crossed(share(change.before()), share(change.after()), percent);
    }

    /** PURE: from above {@code percent} before to it or under after? */
    static boolean crossed(double before, double after, double percent) {
        return before > percent && after <= percent;
    }

    /** {@code holder} asked to drop from {@code sectionId}'s {@code slot}: remembered for the hotbar. */
    static void dropAsked(@Nonnull Ref<EntityStore> holder, int sectionId, int slot) {
        if (sectionId == InventoryComponent.HOTBAR_SECTION_ID && listening()) {
            LAST_DROP.put(holder, new long[] {slot, System.nanoTime()});
        }
    }

    private static void fire(@Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer,
            @Nonnull Ref<EntityStore> holder, @Nonnull ProcTrigger trigger, double amount, @Nonnull Change change) {
        Change outer = ANSWERING.get();
        ANSWERING.set(change);
        try {
            String itemId = change.before().getItemId();
            Procs.fire(new ProcMoment(trigger, store, commandBuffer, holder, null, null, amount, null, null, null,
                    null, 0.0, null, null, null, itemId, null));
        } finally {
            if (outer == null) {
                ANSWERING.remove();
            } else {
                ANSWERING.set(outer);
            }
        }
    }

    /** Did {@code holder} ask to drop from hotbar slot {@code slot} a moment ago? */
    private static boolean droppedFrom(@Nonnull Ref<EntityStore> holder, short slot) {
        long[] drop = LAST_DROP.get(holder);
        return drop != null && drop[0] == slot && System.nanoTime() - drop[1] <= DROP_WINDOW_NANOS;
    }

    // ==================== readings ====================

    /** Is a change from {@code before} to {@code after} the same piece losing durability? Pure. */
    static boolean wore(@Nonnull ItemStack before, @Nonnull ItemStack after) {
        return before.getItemId().equals(after.getItemId()) && before.getMaxDurability() > 0.0
                && !before.isUnbreakable() && after.getDurability() < before.getDurability();
    }

    /** {@code stack}'s durability as a percent of its maximum (0 to 100), or -1 for a stack that wears nothing. */
    static double share(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty() || stack.isUnbreakable() || !(stack.getMaxDurability() > 0.0)) {
            return -1.0;
        }
        return Math.max(0.0, Math.min(100.0, stack.getDurability() * 100.0 / stack.getMaxDurability()));
    }

    /**
     * Are {@code a} and {@code b} the same kind of item: the same item, or two whose {@code Parent} lines end at the
     * same template (every pickaxe the game ships descends from one, every sword from the sword template), neither of
     * them that template alone? Pure over the lineages it reads.
     */
    static boolean sameKind(@Nullable String a, @Nullable String b) {
        if (a == null || b == null) {
            return false;
        }
        return a.equalsIgnoreCase(b) || sameRoot(ItemLineage.of(a), ItemLineage.of(b));
    }

    /** {@link #sameKind}'s rule over two lineages (an item first, its root last). Pure. */
    static boolean sameRoot(@Nonnull List<String> a, @Nonnull List<String> b) {
        if (a.size() < 2 && b.size() < 2) {
            return false;
        }
        String rootA = a.isEmpty() ? null : a.get(a.size() - 1);
        String rootB = b.isEmpty() ? null : b.get(b.size() - 1);
        return rootA != null && rootA.equalsIgnoreCase(rootB);
    }

    /**
     * Are {@code a} and {@code b} of one family: they share one of the game's own resource types (every wood's planks
     * are {@code Wood_Planks}), so a builder short of one gets another of the same shape? Read off each item's own
     * file, so a mod's block joins by naming the type.
     */
    static boolean sameFamily(@Nullable Item a, @Nullable Item b) {
        if (a == null || b == null) {
            return false;
        }
        if (a.getId().equalsIgnoreCase(b.getId())) {
            return true;
        }
        for (String x : resourceTypes(a)) {
            for (String y : resourceTypes(b)) {
                if (x.equalsIgnoreCase(y)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Nonnull
    private static List<String> resourceTypes(@Nonnull Item item) {
        List<String> out = new ArrayList<>();
        ItemResourceType[] types = item.getResourceTypes();
        if (types != null) {
            for (ItemResourceType type : types) {
                if (type != null && type.id != null && !type.id.isBlank()) {
                    out.add(type.id.trim());
                }
            }
        }
        return out;
    }

    /** Today's day number (UTC, days since the epoch), what {@link #HOLD_DAY_KEY} holds. */
    static int today() {
        return (int) LocalDate.now(ZoneOffset.UTC).toEpochDay();
    }

    // ==================== the answers ====================

    /**
     * Hold the piece the change names at {@code points} of durability (at least 1, never above its maximum) when it
     * holds fewer, while its slot still holds that item; with {@code daily}, only when it was not held already today,
     * stamping it today. Whether it held. The game's own word that the piece broke may already have played; the piece
     * stays usable.
     */
    static boolean hold(@Nonnull Change change, double points, boolean daily) {
        try {
            ItemContainer container = change.container();
            ItemStack now = container.getItemStack(change.slot());
            if (now == null || now.isEmpty() || !now.getItemId().equals(change.before().getItemId())
                    || now.isUnbreakable() || !(now.getMaxDurability() > 0.0)) {
                return false;
            }
            double keep = Math.min(now.getMaxDurability(), Math.max(1.0, points));
            if (now.getDurability() >= keep) {
                return false;
            }
            int day = today();
            if (daily) {
                Integer last = now.getFromMetadataOrNull(HOLD_DAY_KEY, Codec.INTEGER);
                if (last != null && last == day) {
                    return false;
                }
            }
            ItemStack held = now.withDurability(keep);
            if (daily) {
                held = held.withMetadata(HOLD_DAY_KEY, Codec.INTEGER, day);
            }
            return container.replaceItemStackInSlot(change.slot(), now, held).succeeded();
        } catch (Throwable t) {
            Procs.failed("holding an item's durability", t);
            return false;
        }
    }

    /**
     * Fill the slot the change names from {@code holder}'s bag (their storage and backpack, then the rest of their
     * hotbar) with the next stack like the one it held: the same item first, then with {@code kind} one of its kind,
     * with {@code family} one of its family; with {@code blocks}, only for a stack of blocks. A piece that wears must
     * hold more than {@code aboveShare} percent of its durability. What the slot holds now (a broken tool, a worn one)
     * goes where the new stack came from. Whether it filled the slot.
     */
    static boolean refill(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            @Nonnull Change change, boolean kind, boolean family, boolean blocks, double aboveShare) {
        try {
            ItemStack like = change.before();
            if (blocks && (like.getItem() == null || !like.getItem().hasBlockType())) {
                return false;
            }
            ItemContainer container = change.container();
            short slot = change.slot();
            List<ItemContainer> bag = bagOf(accessor, holder);
            Found found = find(bag, container, slot, like, false, false, aboveShare);
            if (found == null && (kind || family)) {
                found = find(bag, container, slot, like, kind, family, aboveShare);
            }
            if (found == null) {
                return false;
            }
            ItemStack current = container.getItemStack(slot);
            if (current == null || current.isEmpty()) {
                return found.from().moveItemStackFromSlotToSlot(found.slot(), found.stack().getQuantity(), container,
                        slot).succeeded();
            }
            found.from().setItemStackForSlot(found.slot(), current);
            container.setItemStackForSlot(slot, found.stack());
            return true;
        } catch (Throwable t) {
            Procs.failed("refilling a hand", t);
            return false;
        }
    }

    /** A stack found in the bag: its container, its slot and itself. */
    private record Found(@Nonnull ItemContainer from, short slot, @Nonnull ItemStack stack) {
    }

    @Nullable
    private static Found find(@Nonnull List<ItemContainer> bag, @Nonnull ItemContainer target, short targetSlot,
            @Nonnull ItemStack like, boolean kind, boolean family, double aboveShare) {
        for (ItemContainer from : bag) {
            short capacity = from.getCapacity();
            for (short i = 0; i < capacity; i++) {
                if (from == target && i == targetSlot) {
                    continue;
                }
                ItemStack candidate = from.getItemStack(i);
                if (candidate != null && !candidate.isEmpty() && fits(like, candidate, kind, family, aboveShare)) {
                    return new Found(from, i, candidate);
                }
            }
        }
        return null;
    }

    /** Is {@code candidate} a stack to fill a slot that held {@code like}, under the knobs? */
    static boolean fits(@Nonnull ItemStack like, @Nonnull ItemStack candidate, boolean kind, boolean family,
            double aboveShare) {
        boolean same = candidate.getItemId().equals(like.getItemId());
        if (!same && !(kind && sameKind(like.getItemId(), candidate.getItemId()))
                && !(family && sameFamily(like.getItem(), candidate.getItem()))) {
            return false;
        }
        double share = share(candidate);
        return share < 0.0 || (!candidate.isBroken() && share > Math.max(0.0, aboveShare));
    }

    /** The containers a refill draws from, in order: storage, backpack, hotbar. */
    @Nonnull
    private static List<ItemContainer> bagOf(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder) {
        List<ItemContainer> out = new ArrayList<>(3);
        add(out, accessor.getComponent(holder, InventoryComponent.Storage.getComponentType()));
        add(out, accessor.getComponent(holder, InventoryComponent.Backpack.getComponentType()));
        add(out, accessor.getComponent(holder, InventoryComponent.Hotbar.getComponentType()));
        return out;
    }

    private static void add(@Nonnull List<ItemContainer> out, @Nullable InventoryComponent section) {
        ItemContainer inventory = section != null ? section.getInventory() : null;
        if (inventory != null) {
            out.add(inventory);
        }
    }
}
