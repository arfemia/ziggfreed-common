package com.ziggfreed.common.proc;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.spatial.SpatialResource;
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.stats.condition.Nearby;

/**
 * A held effect's {@code Fetch}: while the file is on, every {@code Every} seconds each creature its {@code Reach}
 * reaches brings the holder the loose items lying within {@code Radius} of it, each set down at the holder's feet so
 * the game's own pickup takes it (a full bag leaves it lying there, never lost). Only an item the game lets a player
 * pick up moves. The last fetch per holder and file is kept in memory only (transient, single-process). World thread.
 */
final class HeldFetch {

    /** The most items one creature brings in one fetch. */
    static final int ITEMS_PER_FETCH = 16;

    /** Each holder's last fetch per file id, in nanos. */
    private static final Map<Ref<EntityStore>, Map<String, Long>> LAST = new ConcurrentHashMap<>();

    private HeldFetch() {
    }

    /** Fetch for {@code holder} through {@code reached}, when {@code file}'s wait has run. */
    static void fetch(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            @Nonnull FactorContext context, @Nonnull HeldEffectAsset file, @Nonnull List<Ref<EntityStore>> reached,
            long nanos) {
        HeldEffectAsset.Fetch fetch = file.fetch();
        if (fetch == null || reached.isEmpty() || fetch.radius() == null) {
            return;
        }
        String key = file.getId() == null ? "" : file.getId().toLowerCase(Locale.ROOT);
        Map<String, Long> last = LAST.computeIfAbsent(holder, h -> new ConcurrentHashMap<>());
        Long before = last.get(key);
        if (before != null && nanos - before < (long) (fetch.every() * 1_000_000_000.0)) {
            return;
        }
        last.put(key, nanos);
        double radius = Math.min(HeldEffectAsset.Fetch.RADIUS_CAP, Procs.evaluate(fetch.radius(), context));
        Vector3d feet = Nearby.positionOf(accessor, holder);
        if (!(radius > 0.0) || feet == null) {
            return;
        }
        try {
            SpatialResource<Ref<EntityStore>, EntityStore> items = accessor.getResource(
                    EntityModule.get().getItemSpatialResourceType());
            if (items == null) {
                return;
            }
            for (Ref<EntityStore> creature : reached) {
                Vector3d at = creature == null || !creature.isValid() ? null : Nearby.positionOf(accessor, creature);
                if (at == null) {
                    continue;
                }
                List<Ref<EntityStore>> found = new ArrayList<>();
                items.getSpatialStructure().collect(at, radius, found);
                int brought = 0;
                for (Ref<EntityStore> item : found) {
                    if (brought >= ITEMS_PER_FETCH) {
                        break;
                    }
                    if (bring(accessor, item, feet)) {
                        brought++;
                    }
                }
            }
        } catch (Throwable t) {
            Procs.failed("a creature fetching items", t);
        }
    }

    /** Set a loose item the game lets a player pick up down at {@code feet}; false for one that is no such item. */
    private static boolean bring(@Nonnull ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> item,
            @Nonnull Vector3d feet) {
        if (item == null || !item.isValid()) {
            return false;
        }
        ItemComponent loose = accessor.getComponent(item, ItemComponent.getComponentType());
        TransformComponent transform = accessor.getComponent(item, TransformComponent.getComponentType());
        if (loose == null || transform == null || !loose.canPickUp() || loose.isRemovedByPlayerPickup()) {
            return false;
        }
        Vector3d there = transform.getPosition();
        if (there != null && there.distanceSquared(feet) < 1.0) {
            return false;
        }
        transform.teleportPosition(new Vector3d(feet.x, feet.y + 0.5, feet.z));
        return true;
    }

    /** Forget a holder that left its store. */
    static void forget(@Nonnull Ref<EntityStore> ref) {
        LAST.remove(ref);
    }
}
