package com.ziggfreed.common.proc;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.entity.ItemUtils;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.item.ItemModule;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.util.InventoryHelper;
import com.ziggfreed.common.cast.WorldTasks;
import com.ziggfreed.common.entity.CreatureOwners;
import com.ziggfreed.common.inventory.InventoryUtil;
import com.ziggfreed.common.util.SafeLog;

/**
 * A chance that the game's own livestock pays once more, for the creatures that act for a player: a harvest the player
 * makes of one of theirs (milking, shearing, plucking: {@link AnimalCares}' Harvest, proven) and each thing one of
 * theirs lays ({@link AnimalPaces}' newly set {@value AnimalPaces#PRODUCE_ALARM} wait, a chicken's egg). A mod registers
 * a {@link Source} that answers the chance in percent (its talents); the sources' sum is rolled once per harvest or lay,
 * and on a hit it pays again exactly what the game pays, read off the creature's own role file
 * ({@link LivestockRoles}, the shared source's {@code Template_Livestock} parameters): a harvest's
 * {@code HarvestDropList} rolled once more and dropped from the creature, and for a milking beside it the filled bucket
 * ({@code HarvestAddItemBucket}, or {@code HarvestAddItemDecoBucket} for the decorative bucket) for one more empty
 * bucket of the same kind taken from the player's bag (none in the bag, no bucket paid: a second milk is never a free
 * bucket), and a lay's {@code ProduceItem} dropped from the creature. Paid half a second later as a world task, never
 * inside a system's tick.
 *
 * <p>With no source registered nothing is read or rolled, so a server running the library alone pays nothing for it.
 * World thread; never throws past its own guard.
 */
public final class AnimalYields {

    /** The empty buckets the game's livestock template fills, each to its own parameter. */
    static final String BUCKET = "Container_Bucket";
    static final String DECO_BUCKET = "Deco_Bucket";

    /** How long after the harvest or the lay the extra is paid, in milliseconds: after the game's own. */
    static final long PAY_AFTER_MILLIS = 500L;

    /** One mod's answer: the chance in percent that {@code animal}'s harvest or lay pays once more for {@code owner}. */
    @FunctionalInterface
    public interface Source {

        /** World thread; cheap; never throws past the seam. 0 for none. */
        double percent(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> owner,
                @Nonnull Ref<EntityStore> animal);
    }

    private static final Map<String, Source> SOURCES = new ConcurrentHashMap<>();

    private AnimalYields() {
    }

    /** Register a mod's source under {@code id} (a later one of the same id replaces it). */
    public static void register(@Nonnull String id, @Nonnull Source source) {
        SOURCES.put(id, source);
    }

    /** Take the source registered under {@code id} away. */
    public static void unregister(@Nonnull String id) {
        SOURCES.remove(id);
    }

    /** Is any source registered (else nothing here reads or rolls)? */
    static boolean any() {
        return !SOURCES.isEmpty();
    }

    /**
     * The player {@code holder} harvested {@code animal} holding {@code heldItemId} (the bucket of a milking, the
     * shears; null for an empty hand): roll its extra when it acts for them. World thread.
     */
    static void harvested(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            @Nonnull Ref<EntityStore> animal, @Nullable String heldItemId) {
        if (SOURCES.isEmpty() || !rolls(accessor, holder, animal)) {
            return;
        }
        String role = roleOf(accessor, animal);
        String filled = BUCKET.equals(heldItemId) ? LivestockRoles.parameter(role, LivestockRoles.HARVEST_BUCKET)
                : DECO_BUCKET.equals(heldItemId) ? LivestockRoles.parameter(role, LivestockRoles.HARVEST_DECO_BUCKET)
                : null;
        String dropList = LivestockRoles.parameter(role, LivestockRoles.HARVEST_DROP_LIST);
        WorldTasks.later(animal, PAY_AFTER_MILLIS, store -> {
            try {
                // What the game's harvest pays, once more: its drop list, and a milking's bucket beside it.
                if (dropList != null) {
                    for (ItemStack stack : ItemModule.get().getRandomItemDrops(dropList)) {
                        ItemUtils.dropItem(animal, stack, store);
                    }
                }
                if (filled != null && holder.isValid() && holder.getStore() == store) {
                    fillAnother(store, holder, heldItemId, filled);
                }
            } catch (Throwable t) {
                Procs.failed("an animal's harvest paying once more", t);
            }
        });
    }

    /** {@code animal}, acting for {@code owner}, just laid what it lays: roll its extra. World thread. */
    static void laid(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> owner,
            @Nonnull Ref<EntityStore> animal) {
        if (SOURCES.isEmpty() || !rolls(store, owner, animal)) {
            return;
        }
        String item = LivestockRoles.parameter(roleOf(store, animal), LivestockRoles.PRODUCE_ITEM);
        if (item == null) {
            return;
        }
        WorldTasks.later(animal, PAY_AFTER_MILLIS, live -> {
            try {
                ItemStack stack = InventoryHelper.createItem(item);
                if (stack != null) {
                    ItemUtils.dropItem(animal, stack, live);
                }
            } catch (Throwable t) {
                Procs.failed("an animal's lay paying once more", t);
            }
        });
    }

    /**
     * One more empty bucket of {@code bucket}'s kind taken from {@code holder}'s bag and {@code filled} given for it;
     * nothing when none is there. A filled bucket the bag cannot hold drops at their feet.
     */
    private static void fillAnother(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> holder,
            @Nonnull String bucket, @Nonnull String filled) {
        if (InventoryUtil.take(store, holder, bucket, 1) < 1) {
            return;
        }
        if (InventoryUtil.give(store, holder, filled, 1) > 0) {
            ItemStack stack = InventoryHelper.createItem(filled);
            if (stack != null) {
                ItemUtils.dropItem(holder, stack, store);
            }
        }
    }

    /** Does {@code animal} act for {@code owner}, and does the sources' chance come up? */
    private static boolean rolls(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> owner,
            @Nonnull Ref<EntityStore> animal) {
        if (!animal.isValid() || !CreatureOwners.ownedBy(accessor, animal, owner)) {
            return false;
        }
        double percent = percent(animal.getStore(), owner, animal);
        return percent > 0.0 && ThreadLocalRandom.current().nextDouble() * 100.0 < percent;
    }

    /** The sum of every source's answer, 0 or more. */
    static double percent(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> owner,
            @Nonnull Ref<EntityStore> animal) {
        double sum = 0.0;
        for (Source source : SOURCES.values()) {
            try {
                double v = source.percent(store, owner, animal);
                sum += Double.isFinite(v) ? v : 0.0;
            } catch (Throwable t) {
                SafeLog.fine("[procs] an animal yield source failed: " + t.getMessage());
            }
        }
        return Math.max(0.0, sum);
    }

    @Nullable
    private static String roleOf(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> animal) {
        NPCComponent npc = accessor.getComponent(animal, NPCComponent.getComponentType());
        return npc == null ? null : npc.getRoleName();
    }
}
