package com.ziggfreed.common.inventory;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.InventoryUtils;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.SafeLog;

/**
 * The game's own hotbar refill after a use of the held stack: when a use leaves the hand's hotbar slot empty, the next
 * stack of the same item (the same id and metadata) moves in from the player's storage, then their backpack, unless
 * they turned the game's Auto-refill setting off. It is the engine's {@code InventoryUtils.refillEmptySlot}, the call
 * its own {@code ModifyInventory} (a held quantity spent: food or a potion eaten, a recipe read, a spawn egg used) and
 * its block placement make, held to the hotbar as theirs are. Its callers are uses of that kind: here a proc's
 * {@code TakeHeld} (a fish set free, refilled before its {@code Then} chain starts), and in the MMO an XP or boost
 * token used, the Reset Skills scroll read and a keepsake egg hatched. In-hand processing ({@code ProcessHeld}) and a
 * {@code HandUse} take do not call it. A spend picked on a page refills nothing, as the game's repair kit and portal
 * key pages refill nothing. Call it once the spend is final, before anything is handed to the player and before a chain
 * starts on the hand. World thread (a store, or the command buffer of the system the caller runs inside); never throws.
 */
public final class HeldRefill {

    private HeldRefill() {
    }

    /**
     * Refill {@code slot} of {@code container} after a use of {@code spent} left it empty, when that slot is in the
     * hotbar ({@code sectionId}, an {@code InventoryComponent} section id). Answers what the slot holds afterwards, or
     * null when it stays empty or nothing applies. A slot that still holds something is left as it is.
     */
    @Nullable
    public static ItemStack afterSpend(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nullable ItemContainer container, int sectionId, int slot,
            @Nullable ItemStack spent) {
        if (container == null || spent == null || spent.isEmpty() || slot < 0
                || sectionId != InventoryComponent.HOTBAR_SECTION_ID || !holder.isValid()) {
            return null;
        }
        try {
            return InventoryUtils.refillEmptySlot(holder, container, (short) slot, spent, accessor);
        } catch (Throwable t) {
            SafeLog.fine("[inventory] the emptied hotbar slot could not be refilled", t);
            return null;
        }
    }
}
