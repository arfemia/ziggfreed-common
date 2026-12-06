package com.ziggfreed.common.world.mend;

import javax.annotation.Nonnull;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.ItemUtils;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * The one durability write a mend makes: the item in the active hotbar slot given back durability through the
 * engine's own {@code ItemUtils.updateItemStackDurability} (the write a tool's wear takes, so the client and the
 * game's broken-item rules follow), never past its full durability. World thread.
 */
public final class MendHeld {

    private MendHeld() {
    }

    /**
     * Give the held item {@code share} of its full durability plus {@code amount} points, never past full. Returns the
     * points given back: 0 for an empty hand, an item with no durability or an unbreakable one, one already whole, or
     * nothing asked.
     */
    public static double mend(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            double share, double amount) {
        InventoryComponent.Hotbar hotbar = accessor.getComponent(holder, InventoryComponent.Hotbar.getComponentType());
        ItemStack held = hotbar == null ? null : hotbar.getActiveItem();
        if (held == null || held.isEmpty() || held.isUnbreakable()) {
            return 0.0;
        }
        double full = held.getMaxDurability();
        double now = held.getDurability();
        if (!(full > 0.0) || now >= full) {
            return 0.0;
        }
        double ask = Math.max(0.0, Double.isFinite(share) ? share : 0.0) * full
                + Math.max(0.0, Double.isFinite(amount) ? amount : 0.0);
        double give = Math.min(full - now, ask);
        if (!(give > 0.0)) {
            return 0.0;
        }
        ItemUtils.updateItemStackDurability(holder, held, hotbar.getInventory(), hotbar.getActiveSlot(), give, accessor);
        return give;
    }
}
