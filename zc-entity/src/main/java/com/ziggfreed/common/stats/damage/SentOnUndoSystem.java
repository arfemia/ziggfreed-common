package com.ziggfreed.common.stats.damage;

import java.util.Set;

import javax.annotation.Nonnull;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.OrderPriority;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.modules.entity.AllLegacyLivingEntityTypesQuery;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * Takes the engine's outgoing step back off a hit sent on from another ({@link SentOnHits}), straight after that step
 * and on exactly the entities it runs on. An ordinary hit costs one meta read (a tick, one map read more) and is left as
 * it is.
 *
 * <p><b>Its place.</b> The system stands in no group: its one edge is the engine's step, at the closest priority, so the
 * engine's sort picks it the moment that step is placed, ahead of anything else that waited on it (armor, where another
 * mod's filter holds armor back), and no other system's order depends on it. Never give it the Filter group: every
 * system of that group carries a second, normal-priority edge, and the sort then places others before it. Never pin it
 * before armor either, which would move armor after the engine's step for every ordinary hit.
 */
@Internal
public final class SentOnUndoSystem extends DamageEventSystem {

    @Nonnull
    private final Set<Dependency<EntityStore>> dependencies = Set.of(
            // DEPRECATION-KEPT: the engine's outgoing step is the only applier of effect OutgoingDamage in both lines (no successor yet); this step undoes it and must run straight after it.
            new SystemDependency<>(Order.AFTER, DamageSystems.ScaleOutgoingDamageFromEntityEffects.class, OrderPriority.CLOSEST));

    @Nonnull
    @Override
    public Set<Dependency<EntityStore>> getDependencies() {
        return dependencies;
    }

    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        // DEPRECATION-KEPT: the engine's outgoing step asks this very query, and what it skipped must not be undone.
        return AllLegacyLivingEntityTypesQuery.INSTANCE;
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull Damage damage) {
        try {
            if (!SentOnHits.carried(damage) || !(damage.getSource() instanceof Damage.EntitySource source)) {
                return;
            }
            Ref<EntityStore> attacker = source.getRef();
            DamageCause cause = DamageCause.getAssetMap().getAsset(damage.getDamageCauseIndex());
            if (attacker != null && attacker.isValid() && cause != null) {
                SentOnHits.undoOutgoing(damage, NativeOutgoing.of(store, attacker, cause));
            }
        } catch (Throwable t) {
            SafeLog.warn("[damage-bonus] undoing the outgoing step on a hit sent on failed: " + t.getMessage());
        }
    }
}
