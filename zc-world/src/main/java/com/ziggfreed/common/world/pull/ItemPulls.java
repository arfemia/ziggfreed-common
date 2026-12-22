package com.ziggfreed.common.world.pull;

import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.spatial.SpatialResource;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
import com.hypixel.hytale.server.core.modules.entity.component.Interactable;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PickupItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * The item pull: loose items lying near a point come to a player, who then picks them up through the game's own
 * pickup (its delay, its full-bag rule, its pickup notice), so nothing here gives an item. An item counts only where
 * the game's own pickup would take it (no {@code PreventPickup}, no {@code Interactable} or prop, not already being
 * picked up), once its pickup delay has run out (so a stack the player just threw is never yanked back at once), and
 * never one another player threw, dropped or spilled at their death ({@link LooseItemOwners#mayTake}, the one rule
 * every pull asks); one already within {@value #NEAR} blocks of them is left where it is. The item is moved to the
 * player's feet through the engine's own teleport of its transform, so it is never left inside a wall between. Every
 * pull in the library goes through here (a proc's or a held effect's {@code PullItems}, a held effect's
 * {@code Fetch}). World thread.
 */
@Internal
public final class ItemPulls {

    /** The farthest a pull reaches from its centre, in blocks, whatever a caller asks. */
    public static final double RADIUS_CAP = 24.0;

    /** The most items one pull moves, whatever a caller asks. */
    public static final int MAX_CAP = 64;

    /** An item this close to the player is left for the game's own pickup. */
    static final double NEAR = 1.5;

    private static volatile boolean failureNamed;

    private ItemPulls() {
    }

    /**
     * Bring the loose items within {@code radius} of {@code centre} (nearest first, at most {@code max}) to
     * {@code player}'s feet, those {@code accepts} takes by item id (null: every item). Returns how many moved; 0 for
     * an unreadable player, no item spatial index, or a throw (named once). Never throws.
     */
    public static int pull(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> player,
            @Nonnull Vector3d centre, double radius, int max, @Nullable Predicate<String> accepts) {
        try {
            if (!player.isValid() || !(radius > 0.0) || max <= 0) {
                return 0;
            }
            TransformComponent own = accessor.getComponent(player, TransformComponent.getComponentType());
            if (own == null) {
                return 0;
            }
            Vector3d feet = new Vector3d(own.getPosition());
            SpatialResource<Ref<EntityStore>, EntityStore> items = accessor.getResource(
                    EntityModule.get().getItemSpatialResourceType());
            if (items == null) {
                return 0;
            }
            PlayerRef taker = accessor.getComponent(player, PlayerRef.getComponentType());
            UUID takerId = taker == null ? null : taker.getUuid();
            List<Ref<EntityStore>> found = SpatialResource.getThreadLocalReferenceList();
            items.getSpatialStructure().ordered(centre, Math.min(RADIUS_CAP, radius), found);
            int moved = 0;
            int cap = Math.min(MAX_CAP, max);
            for (Ref<EntityStore> item : found) {
                if (moved >= cap) {
                    break;
                }
                if (LooseItemOwners.mayTake(item, takerId) && pullOne(accessor, item, feet, accepts)) {
                    moved++;
                }
            }
            return moved;
        } catch (Throwable t) {
            if (!failureNamed) {
                failureNamed = true;
                SafeLog.warn("[world] an item pull failed, so it moved nothing (named once a boot)", t);
            }
            return 0;
        }
    }

    /** Move one item to {@code feet} when the game's pickup would take it; true when it moved. */
    private static boolean pullOne(@Nonnull ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> item,
            @Nonnull Vector3d feet, @Nullable Predicate<String> accepts) {
        if (item == null || !item.isValid()) {
            return false;
        }
        ItemComponent loose = accessor.getComponent(item, ItemComponent.getComponentType());
        TransformComponent at = accessor.getComponent(item, TransformComponent.getComponentType());
        if (loose == null || at == null || !loose.canPickUp()
                || accessor.getComponent(item, PreventPickup.getComponentType()) != null
                || accessor.getComponent(item, PickupItemComponent.getComponentType()) != null
                || accessor.getComponent(item, Interactable.getComponentType()) != null
                || accessor.getComponent(item, PropComponent.getComponentType()) != null) {
            return false;
        }
        ItemStack stack = loose.getItemStack();
        if (ItemStack.isEmpty(stack) || (accepts != null && !accepts.test(stack.getItemId()))) {
            return false;
        }
        if (at.getPosition().distanceSquared(feet) <= NEAR * NEAR) {
            return false;
        }
        at.teleportPosition(new Vector3d(feet.x, feet.y + 0.25, feet.z));
        return true;
    }
}
