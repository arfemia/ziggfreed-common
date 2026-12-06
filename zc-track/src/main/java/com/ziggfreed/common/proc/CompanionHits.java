package com.ziggfreed.common.proc;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.dependency.SystemGroupDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.ziggfreed.common.entity.CreatureOwners;
import com.ziggfreed.common.stats.condition.ConditionalStats;
import com.ziggfreed.common.stats.condition.Nearby;

/**
 * The procs' moments about creatures that act for a player (zc-core's {@link CreatureOwners}): a hit such a creature
 * lands is its owner's CompanionHit ({@link Landed}), and a hit about to land on a creature is AllyHitIncoming for its
 * owner and, where a live proc counts tamed creatures, for every player near a tamed one ({@link Coming}). Each is its
 * moment's one producer for creatures; the player-side moments stay {@code ProcSystems}'.
 */
final class CompanionHits {

    /** The most players one creature's coming hit asks. */
    static final int PLAYER_LIMIT = 16;

    private CompanionHits() {
    }

    /**
     * A hit a creature acting for a player landed, heard once the engine applied it (the Inspect group): the owner's
     * CompanionHit, about the one it struck, its amount the damage. Only a hit that landed (not cancelled, above 0),
     * never one a proc dealt, never one on the owner, and only while the owner stands in the creature's world.
     */
    static final class Landed extends DamageEventSystem {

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
                if (!Procs.listens(ProcTrigger.COMPANION_HIT) || damage.isCancelled() || !(damage.getAmount() > 0f)
                        || ProcMarks.fromProc(damage)
                        || !(damage.getSource() instanceof Damage.EntitySource source)) {
                    return;
                }
                Ref<EntityStore> striker = source.getRef();
                Ref<EntityStore> victim = chunk.getReferenceTo(index);
                if (striker == null || !striker.isValid() || Nearby.same(striker, victim)
                        || commandBuffer.getComponent(striker, NPCComponent.getComponentType()) == null) {
                    return;
                }
                Ref<EntityStore> owner = CreatureOwners.ownerIn(commandBuffer, striker);
                if (owner == null || Nearby.same(owner, victim)) {
                    return;
                }
                Procs.fire(new ProcMoment(ProcTrigger.COMPANION_HIT, store, commandBuffer, owner, victim, damage,
                        damage.getAmount(), null));
            } catch (Throwable t) {
                Procs.failed("a companion's hit", t);
            }
        }
    }

    /**
     * A hit about to land on a creature, asked as {@code ProcSystems.Incoming} asks one on a player (after every
     * Filter-group step, before the engine's {@code ApplyDamage}): AllyHitIncoming for the creature's owner, and,
     * while a live proc counts tamed creatures, for each player near a tamed one; each proc then holds its own
     * {@code Ally} kinds and {@code AllyRadius}. A cancelled hit (the Forgotten Temple's), a hit of nothing and a hit
     * on the dead are passed over.
     */
    static final class Coming extends DamageEventSystem {

        @Nonnull
        private final Set<Dependency<EntityStore>> dependencies = Set.of(
                new SystemGroupDependency<>(Order.AFTER, DamageModule.get().getGatherDamageGroup()),
                new SystemGroupDependency<>(Order.AFTER, DamageModule.get().getFilterDamageGroup()),
                new SystemDependency<>(Order.BEFORE, DamageSystems.ApplyDamage.class));

        @Nonnull
        @Override
        public Set<Dependency<EntityStore>> getDependencies() {
            return dependencies;
        }

        @Nullable
        @Override
        public Query<EntityStore> getQuery() {
            return NPCComponent.getComponentType();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull Damage damage) {
            try {
                double reach = ProcConfig.getInstance().creatureReach();
                if (!(reach > 0.0) || !Procs.listens(ProcTrigger.ALLY_HIT_INCOMING) || damage.isCancelled()
                        || !(damage.getAmount() > 0f)
                        || chunk.getArchetype().contains(DeathComponent.getComponentType())) {
                    return;
                }
                Ref<EntityStore> victim = chunk.getReferenceTo(index);
                List<Ref<EntityStore>> asked = new ArrayList<>();
                Ref<EntityStore> owner = CreatureOwners.ownerIn(commandBuffer, victim);
                if (owner != null) {
                    asked.add(owner);
                }
                if (Nearby.isTamed(commandBuffer, victim)) {
                    for (Ref<EntityStore> player : Nearby.playersAround(commandBuffer, victim,
                            Nearby.positionOf(commandBuffer, victim), reach, null, ConditionalStats.now(commandBuffer),
                            PLAYER_LIMIT)) {
                        if (!containsSame(asked, player)) {
                            asked.add(player);
                        }
                    }
                }
                for (Ref<EntityStore> holder : asked) {
                    if (damage.isCancelled() || !(damage.getAmount() > 0f)) {
                        return;
                    }
                    if (commandBuffer.getComponent(holder, PlayerRef.getComponentType()) == null) {
                        continue;
                    }
                    Procs.fire(new ProcMoment(ProcTrigger.ALLY_HIT_INCOMING, store, commandBuffer, holder, victim,
                            damage, damage.getAmount(), null));
                }
            } catch (Throwable t) {
                Procs.failed("a coming hit on a creature", t);
            }
        }

        private static boolean containsSame(@Nonnull List<Ref<EntityStore>> refs, @Nonnull Ref<EntityStore> one) {
            for (Ref<EntityStore> ref : refs) {
                if (Nearby.same(ref, one)) {
                    return true;
                }
            }
            return false;
        }
    }
}
