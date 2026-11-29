package com.ziggfreed.common.stats.condition;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatsSystems;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.stats.StatCarriers;
import com.ziggfreed.common.util.SafeLog;

/**
 * The five systems behind {@link ConditionalStats} and {@link BoundGrants}, registered once by
 * {@link ConditionBootstrap} (the system registry is class-keyed): the holder pass, the first-hit record, the
 * swing-order note, the hit's target note and the forgetting of an entity that left its store.
 * The five systems behind {@link ConditionalStats}, registered once by {@link ConditionBootstrap} (the system
 * registry is class-keyed): the holder pass, the first-hit record, the swing-order note, the hit's target note and the
 * forgetting of an entity that left its store.
 */
public final class ConditionalStatSystems {

    private ConditionalStatSystems() {
    }

    /**
     * Reads every living carrier's conditional stats again when their time has come: a player every tick past
     * {@link ConditionalStats#EVALUATE_EVERY_NANOS}, a creature on its turn of the carrier cadence
     * ({@link StatCarriers#due}), kept as a holder only once it holds one above 0. Ordered after the engine's
     * stat-modifier recompute, where gear and effects reach a stat's maximum, so a reading never lags a swap.
     */
    public static final class HolderPass extends EntityTickingSystem<EntityStore> {

        @Nonnull
        private final Query<EntityStore> query = StatCarriers.livingWithStats();

        @Nonnull
        private final Set<Dependency<EntityStore>> dependencies = Set.of(
                new SystemDependency<>(Order.AFTER, EntityStatsSystems.Recalculate.class));

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return query;
        }

        @Nonnull
        @Override
        public Set<Dependency<EntityStore>> getDependencies() {
            return dependencies;
        }

        @Override
        public boolean isParallel(int archetypeChunkSize, int taskCount) {
            return false;
        }

        @Override
        public void tick(float dt, int index, @Nonnull ArchetypeChunk<EntityStore> archetypeChunk,
                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
            EntityStatMap stats = archetypeChunk.getComponent(index, EntityStatMap.getComponentType());
            if (stats == null || !StatCarriers.due(store, archetypeChunk, index)) {
                return;
            }
            Ref<EntityStore> ref = archetypeChunk.getReferenceTo(index);
            boolean player = StatCarriers.isPlayer(archetypeChunk);
            Instant now = ConditionalStats.now(store);
            long nanos = System.nanoTime();
            ConditionalStats.evaluate(store, ref, stats, now, nanos, player);
            // A player's bound grants (a talent counting while its weapon is held), and its first pass's sweep.
            if (player || BoundGrants.has(ref)) {
                BoundGrants.evaluate(store, ref, stats, now, nanos);
            }
        }
    }

    /**
     * Notes every landed direct hit of a holder's (a player, or a creature holding a conditional stat) for
     * {@code Hit.FirstHit} ({@link FirstHits}), in the Inspect damage group, so every read of the hit in the Filter
     * group saw it as it was before.
     */
    public static final class FirstHitRecord extends DamageEventSystem {

        @Nonnull
        @Override
        public SystemGroup<EntityStore> getGroup() {
            return DamageModule.get().getInspectDamageGroup();
        }

        @Nullable
        @Override
        public Query<EntityStore> getQuery() {
            return Query.any();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull Damage damage) {
            try {
                if (damage.isCancelled() || HitReads.isOverTime(damage)
                        || !(damage.getSource() instanceof Damage.EntitySource source)) {
                    return;
                }
                Ref<EntityStore> attacker = source.getRef();
                if (attacker == null || !attacker.isValid() || (!ConditionalStats.isHolder(attacker)
                        && store.getComponent(attacker, PlayerRef.getComponentType()) == null)) {
                    return;
                }
                UUID id = FirstHits.idOf(store, attacker);
                if (id != null) {
                    FirstHits.record(id, chunk.getReferenceTo(index));
                }
            } catch (Throwable t) {
                SafeLog.fine("[condition] recording a hit failed: " + t.getMessage());
            }
        }
    }

    /**
     * Notes each hit's place in its swing ({@link HitReads#stampSwingOrder}) in the Filter damage group, which runs
     * before the engine counts the hit into its swing, so a read of {@code Hit.LaterTarget} in a later group (a proc's
     * hit, an Inspect step) sees the same answer a Filter step does.
     */
    public static final class SwingOrderStamp extends DamageEventSystem {

        @Nonnull
        @Override
        public SystemGroup<EntityStore> getGroup() {
            return DamageModule.get().getFilterDamageGroup();
        }

        @Nullable
        @Override
        public Query<EntityStore> getQuery() {
            return Query.any();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull Damage damage) {
            HitReads.stampSwingOrder(damage);
        }
    }

    /**
     * Notes on each damage the entity it lands on ({@link HitReads#noteTarget}) in the Gather damage group, which runs
     * before every Filter and Inspect step, so a reader handed only the damage (a bound grant's hit term asking
     * {@code ZigOnHit}'s target conditions, at the route step, the crit, weak-spot and lifesteal steps or a proc) reads
     * the target the step itself is handed. One meta write a damage.
     * Notes on each damage the entity it is applied to ({@link HitTargets#stamp}) in the engine's Gather damage group,
     * which runs before every Filter and Inspect step, so a hit-aware condition asked about the damage later
     * ({@code ZigHitTarget}, {@code ZigBlast}) reads its target, which the attacker-side read never names.
     */
    public static final class HitTargetStamp extends DamageEventSystem {

        @Nonnull
        @Override
        public SystemGroup<EntityStore> getGroup() {
            return DamageModule.get().getGatherDamageGroup();
        }

        @Nullable
        @Override
        public Query<EntityStore> getQuery() {
            return Query.any();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull Damage damage) {
            HitReads.noteTarget(damage, chunk.getReferenceTo(index));
            HitTargets.stamp(damage, chunk.getReferenceTo(index));
        }
    }

    /**
     * A living entity left its store (a death, an unload, a world change): forget it as a hit target and as a holder.
     */
    public static final class Left extends RefSystem<EntityStore> {

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return EntityStatMap.getComponentType();
        }

        @Override
        public void onEntityAdded(@Nonnull Ref<EntityStore> ref, @Nonnull AddReason reason,
                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        }

        @Override
        public void onEntityRemove(@Nonnull Ref<EntityStore> ref, @Nonnull RemoveReason reason,
                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
            FirstHits.forget(ref);
            ConditionalStats.forget(ref);
            BoundGrants.forget(ref);
            StationWork.forget(ref);
        }
    }
}
