package com.ziggfreed.common.proc;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;

import org.joml.Vector3d;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.stats.condition.Nearby;
import com.ziggfreed.common.world.pull.ItemPulls;

/**
 * A held effect's {@code Fetch}: while the file is on, every {@code Every} seconds each creature its {@code Reach}
 * reaches brings the holder the loose items lying within {@code Radius} of it, through the library's one item pull
 * ({@link ItemPulls#pull}, centred on the creature): each set down at the holder's feet so the game's own pickup takes
 * it (a full bag leaves it lying there, never lost), only an item the game's pickup would take once its delay is out,
 * and never one another player threw, dropped or spilled at their death. The last fetch per holder and file is kept
 * in memory only (transient, single-process). World thread.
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
        if (!(radius > 0.0)) {
            return;
        }
        for (Ref<EntityStore> creature : reached) {
            Vector3d at = creature == null || !creature.isValid() ? null : Nearby.positionOf(accessor, creature);
            if (at != null) {
                ItemPulls.pull(accessor, holder, at, radius, ITEMS_PER_FETCH, null);
            }
        }
    }

    /** Forget a holder that left its store. */
    static void forget(@Nonnull Ref<EntityStore> ref) {
        LAST.remove(ref);
    }
}
